import { createContext, useContext, useSyncExternalStore } from 'react'
import { matchPath } from 'react-router-dom'
import { managementDefaultPath, workProjectPattern } from './navigation'
import { normalizeWorkDraft, sameWorkCreation } from './workDraftModel'
import { preserveLegacyWorkDrafts, readLegacyWorkDrafts, transactWorkDrafts, workChannelName, workRecordKey, workStorageVersion } from './workDraftStorage'

// 저장소 차단·저장 실패 안내. 문답 저장 안내와 섞이지 않도록 '제작 작업'을 밝힌다.
export const workStorageMessages = {
  unreadable: '제작 작업 저장 기록을 읽을 수 없어 저장을 멈췄어요. 기존 기록은 지우지 않고 그대로 두었어요.',
  newer: '더 새로운 버전에서 저장한 제작 작업 기록이 있어 저장을 멈췄어요. 기존 기록은 덮어쓰지 않고 그대로 두었어요.',
  unavailable: '이 브라우저의 저장소를 열 수 없어 제작 작업을 불러오거나 저장할 수 없어요.',
  quota: '브라우저 저장 공간이 부족해 제작 작업을 저장하지 못했어요.',
  failed: '이 브라우저에 제작 작업을 저장하지 못했어요.',
  missing: '이 작업의 저장본을 찾을 수 없어 저장하지 않았어요.',
  conflict: '다른 탭에서 이 작업을 먼저 저장했어요. 그 변경을 덮어쓰지 않도록 이 화면의 입력은 저장하지 않았어요.',
  'id-taken': '같은 작업 번호로 다른 내용이 이미 저장돼 있어 새로 만들지 않았어요. 다시 시도하면 새 번호로 만들어요.',
}

const emptyValue = () => ({ version: workStorageVersion, works: [] })

// IndexedDB 기록이 없으면 이전 localStorage 기록을 같은 트랜잭션에서 옮긴다(원문은 그대로 둔다).
// 이전 기록이 손상·신버전이면 옮기지도 새로 만들지도 않고 차단한다.
function resolveState(state, write) {
  if (state.kind !== 'missing') return { ...state, source: 'db' }
  const legacy = readLegacyWorkDrafts()
  if (legacy.kind === 'empty' || legacy.kind === 'current') {
    const value = legacy.kind === 'current' ? legacy.value : emptyValue()
    write(value)
    return { kind: 'current', value, source: 'db' }
  }
  return { kind: legacy.kind, source: 'legacy' }
}

function snapshotFrom(state) {
  if (state.kind !== 'current') return { status: 'blocked', blocked: state.kind, source: state.source, works: [] }
  return { status: 'ready', blocked: null, source: 'db', works: state.value.works.map(normalizeWorkDraft) }
}

export function createWorkDraftStore() {
  let snapshot = { status: 'loading', blocked: null, source: null, works: [] }
  let channel = null
  const listeners = new Set()

  function publish(next) {
    snapshot = next
    listeners.forEach((notify) => notify())
  }

  function announce() {
    try { channel?.postMessage({ type: 'changed' }) } catch { /* 알림 실패는 저장 결과와 무관하다 */ }
  }

  // 모든 쓰기 경로(최초 저장·수정 저장·기록 보관 후 재시작·이관)가 이 함수를 거친다.
  async function mutate(change) {
    const outcome = await transactWorkDrafts((state, write) => {
      const current = resolveState(state, write)
      if (current.kind !== 'current') return { state: current, result: { error: current.kind } }
      const step = change(current.value.works)
      if (step.error) return { state: current, result: { error: step.error } }
      if (step.unchanged) return { state: current, result: { ok: true, work: normalizeWorkDraft(step.work), existed: true } }
      const value = { ...current.value, version: workStorageVersion, works: step.works }
      write(value)
      return { state: { kind: 'current', value, source: 'db' }, result: { ok: true, work: normalizeWorkDraft(step.work), existed: false }, changed: true }
    })
    if (outcome.error) {
      // 커밋되지 않았으므로 화면 목록은 바꾸지 않는다. 저장소를 열 수 없는 경우만 차단 상태로 바꾼다.
      if (outcome.source === 'open') publish({ status: 'blocked', blocked: outcome.error, source: 'open', works: [] })
      return { error: outcome.error }
    }
    publish(snapshotFrom(outcome.state))
    if (outcome.changed) announce()
    return outcome.result
  }

  const store = {
    getSnapshot: () => snapshot,
    subscribe(notify) {
      listeners.add(notify)
      return () => listeners.delete(notify)
    },
    async load() {
      const outcome = await transactWorkDrafts((state, write) => ({ state: resolveState(state, write) }))
      if (outcome.error) publish({ status: 'blocked', blocked: outcome.source === 'open' ? outcome.error : 'unavailable', source: 'open', works: [] })
      else publish(snapshotFrom(outcome.state))
    },
    // 다른 탭의 변경 알림을 받고 다시 읽는다. 열린 화면의 입력은 바꾸지 않는다.
    connect() {
      if (typeof BroadcastChannel === 'undefined') return () => {}
      channel = new BroadcastChannel(workChannelName)
      channel.onmessage = () => { store.load() }
      return () => { channel?.close(); channel = null }
    },
    // 최초 저장. 같은 ID라도 같은 요청(유형·초기 입력·생성 시각 동일)의 재시도일 때만 기존 작업을 돌려준다.
    create(draft) {
      return mutate((works) => {
        const existing = works.find(({ id }) => id === draft.id)
        if (!existing) return { works: [...works, draft], work: draft }
        return sameWorkCreation(existing, draft) ? { unchanged: true, work: existing } : { error: 'id-taken' }
      })
    },
    // 수정 저장. 같은 트랜잭션 안에서 읽은 저장본의 revision이 화면의 기준과 다르면 덮어쓰지 않는다.
    save(id, baseRevision, changes) {
      return mutate((works) => {
        const index = works.findIndex((work) => work.id === id)
        if (index < 0) return { error: 'missing' }
        const current = works[index]
        if (current.revision !== baseRevision) return { error: 'conflict' }
        const next = { ...current, ...changes, revision: current.revision + 1, updatedAt: new Date().toISOString() }
        return { works: works.map((work, i) => (i === index ? next : work)), work: next }
      })
    },
    // 사용자가 요청할 때만: 손상·신버전 원문을 별도 키에 옮긴 뒤 빈 목록으로 다시 시작한다(한 트랜잭션).
    async preserveAndReset() {
      if (!['unreadable', 'newer'].includes(snapshot.blocked) || snapshot.source === 'open') return false
      const stamp = new Date().toISOString().replace(/[:.]/g, '-')
      const outcome = await transactWorkDrafts((state, write) => {
        if (state.kind === 'missing') {
          const legacy = readLegacyWorkDrafts()
          if (legacy.kind !== 'unreadable' && legacy.kind !== 'newer') return { state: resolveState(state, write) }
          preserveLegacyWorkDrafts(legacy.raw, stamp)
        } else if (state.kind === 'unreadable' || state.kind === 'newer') {
          write(state.value, workRecordKey + ':unreadable-' + stamp)
        } else {
          return { state: { ...state, source: 'db' } }
        }
        const value = emptyValue()
        write(value)
        return { state: { kind: 'current', value, source: 'db' }, changed: true }
      })
      if (outcome.error) return false
      publish(snapshotFrom(outcome.state))
      if (outcome.changed) announce()
      return true
    },
  }
  return store
}

export const WorkDraftContext = createContext(null)

export function useWorkDrafts() {
  const store = useContext(WorkDraftContext)
  const snapshot = useSyncExternalStore(store.subscribe, store.getSnapshot)
  return { store, ...snapshot }
}

// 루트 재접속 시 기억한 작업 상세 주소가 지금 없는 작업이면 기본 관리 화면을 연다.
// 아직 불러오는 중이면 null(판단 보류), 저장소를 읽지 못하면 그 주소를 열어 차단 안내를 보여준다.
export function resolveWorkEntryPath(entryPath, snapshot) {
  const match = matchPath(workProjectPattern, entryPath.split('?')[0])
  if (!match) return entryPath
  if (snapshot.status === 'loading') return null
  if (snapshot.blocked) return entryPath
  return snapshot.works.some(({ id }) => id === match.params.projectId) ? entryPath : managementDefaultPath
}
