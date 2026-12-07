import { createContext, useContext, useSyncExternalStore } from 'react'
import { isConflict, outcomeUnknown } from '../services/api/client'
import { createServerQueue } from './serverQueue'
import { useServerRead } from './serverRead'

export const WorkDraftContext = createContext(null)

export function createWorkDraftStore(session) {
  const { createWork, getWork, patchWork } = session.api
  const queues = new Map()
  const listeners = new Set()
  let generation = 0
  let channel
  function refresh() {
    generation++
    listeners.forEach(notify => notify())
  }
  function announce() {
    refresh()
    try { channel?.postMessage('changed') } catch { /* 저장은 서버에서 완료됐다. */ }
  }
  async function save(base, fields) {
    if (!Object.keys(fields).length) {
      const work = await getWork(base.id)
      return work.version === base.version ? { work } : { error: 'conflict' }
    }
    try {
      const work = await patchWork(base.id, base.version, fields)
      announce()
      return { work }
    } catch (err) {
      if (isConflict(err)) { refresh(); return { error: 'conflict' } }
      if (!outcomeUnknown(err)) throw err
      const work = await getWork(base.id)
      // 같은 상품 재선택은 유효성 검사 요청이다. 값이 같다는 사실만으로
      // 유실된 no-op의 성공을 증명할 수 없으므로 명시적인 재시도를 받는다.
      const changed = Object.entries(fields).some(([k, v]) => (v ?? '') !== (base[k] ?? ''))
      if (changed && work.version !== base.version &&
          Object.entries(fields).every(([k, v]) => (v ?? '') === (work[k] ?? '')) &&
          (!fields.productId || work.productAvailable)) {
        announce()
        return { work }
      }
      refresh()
      return { error: work.version !== base.version ? 'conflict' : '저장 반영을 확인하지 못했어요. 다시 저장해 주세요.' }
    }
  }
  // EP-WC-03 구성 후보 고르기. 반영 여부를 모르는 실패는 다시 보내지 않고 작업을 다시 읽어, 그 후보 본문이 새 version으로 저장됐을 때만 성공으로 본다.
  async function select(base, candidate) {
    try {
      const work = await session.api.selectComposition(base.id, base.version, candidate.candidateId)
      announce()
      return { work }
    } catch (err) {
      if (err.kind === 'http' && err.status === 409) {
        refresh()
        return { error: err.error?.code === 'CANDIDATE_NOT_CURRENT' ? 'notCurrent' : 'conflict' }
      }
      if (err.kind === 'http' && err.status === 404) return { error: 'notFound' }
      if (!outcomeUnknown(err)) throw err
      const work = await getWork(base.id)
      if (work.concept === candidate.text && (work.version !== base.version || base.concept === candidate.text)) {
        announce()
        return { work }
      }
      refresh()
      return { error: work.version !== base.version ? 'conflict' : '구성을 골랐는지 확인하지 못했어요. 다시 골라 주세요.' }
    }
  }
  const queueFor = (workId) => {
    if (!queues.has(workId)) queues.set(workId, createServerQueue())
    return queues.get(workId)
  }
  const failure = (err) => ({ error: err.kind === 'http' && err.status === 404 ? 'missing' : err.error?.fieldErrors?.map(f => f.message).join(' ') || err.message })
  return {
    session,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => generation,
    connect() {
      channel = typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel('ax-coaching-server-work:' + session.accountId)
      if (channel) channel.onmessage = refresh
      window.addEventListener('focus', refresh)
      return () => { channel?.close(); channel = null; window.removeEventListener('focus', refresh) }
    },
    async create(body, key) {
      const work = await createWork(body, key)
      announce()
      return work
    },
    save(base, fields) {
      return queueFor(base.id)(() => save(base, fields)).catch(failure)
    },
    select(base, candidate) {
      return queueFor(base.id)(() => select(base, candidate)).catch(failure)
    },
  }
}

export function useWorkStore() {
  return useContext(WorkDraftContext)
}

export function useWorkQuery(id) {
  const store = useWorkStore()
  const generation = useSyncExternalStore(store.subscribe, store.getSnapshot)
  const { listWorks, getWork } = store.session.api
  return useServerRead(id === undefined ? listWorks : getWork, id, generation)
}
