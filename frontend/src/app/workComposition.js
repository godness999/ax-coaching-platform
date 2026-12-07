import { useEffect, useSyncExternalStore } from 'react'
import { outcomeUnknown } from '../services/api/client'
import { useSession } from './authState.js'
import { createAiJobTracker } from './aiJobTracker'
import { generationFailureMessages } from './workDocumentGeneration'

// 제작 3단계 AI 구성 제안(API.md B15, EP-WC-01·02, D-AI-01·02). 상품 소개글 초안 받기(workDocumentGeneration.js)와 같은 방식이다.
// - 작업 조회는 공통 aiJobTracker를 쓰되 인스턴스는 따로 둔다(WORK_COMPOSITION만 받고, 끝나면 EP-WC-02를 다시 읽음).
// - 작업에는 진행 중 포인터가 없다(B15.1). 이 탭이 접수한 작업 ID와 응답을 모르는 접수의 키·version만 작업별 sessionStorage에 남겨
//   새로고침 뒤 이어서 조회·같은 요청 재전송을 한다. 화면 이탈은 취소가 아니며 조회도 이어진다.
// - ‘구성 제안 받기’·‘다른 방향 제안 받기’마다 새 Idempotency-Key, 응답을 모르는 접수의 재전송만 같은 키·같은 expectedVersion이다. 자동 재전송은 없다.
// - 후보는 서버 값(EP-WC-02)만 보여준다. 늦게 온 조회 응답은 버린다.

const storagePrefix = 'ax-coaching-platform:depth:work-composition-generation:'
const recordVersion = 1
const validId = (value) => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
const validVersion = (value) => typeof value === 'string' && /^(0|[1-9]\d{0,18})$/.test(value)
const validKey = (value) => typeof value === 'string' && /^[A-Za-z0-9_-]{16,64}$/.test(value)
const isRecord = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

function newKey() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

function readRecord(storage, workId) {
  try {
    const value = JSON.parse(storage.getItem(storagePrefix + workId) ?? 'null')
    const pending = value?.pending
    if (isRecord(value) && value.version === recordVersion && value.workId === workId && (value.jobId === null || validId(value.jobId)) &&
      (pending === null || isRecord(pending) && validKey(pending.key) && validVersion(pending.expectedVersion))) return value
  } catch {
    // 추적 정보일 뿐이므로 읽을 수 없으면 무시한다.
  }
  return null
}

function writeRecord(storage, workId, { jobId = null, pending = null } = {}) {
  try {
    if (!jobId && !pending) storage.removeItem(storagePrefix + workId)
    else storage.setItem(storagePrefix + workId, JSON.stringify({ version: recordVersion, workId, jobId, pending }))
    return false
  } catch {
    return true
  }
}

const groups = new WeakMap()
function groupFor(session) {
  if (groups.has(session)) return groups.get(session)
  const expectations = new Map()
  const { getCompositionJob, cancelCompositionJob } = session.api
  const tracker = createAiJobTracker({
    signal: session.signal,
    getJob: (jobId) => getCompositionJob(jobId, expectations.get(jobId)),
    cancelJob: (jobId) => cancelCompositionJob(jobId, expectations.get(jobId)),
    onSettled: () => {},
  })
  const group = { expectations, tracker, controllers: new Map() }
  groups.set(session, group)
  return group
}

export const compositionFailureMessages = {
  ...generationFailureMessages,
  INVALID_AI_OUTPUT: '만든 구성 제안의 형식이 맞지 않아 저장하지 않았어요.',
  RESULT_SAVE_FAILED: '만든 구성 제안을 저장하지 못했어요.',
}

const incompleteLabels = { title: '작업 이름', context: '전하고 싶은 이야기', productId: '사용할 상품' }

// 서버가 접수하지 않았다고 답한 실패. null이면 접수됐는지 모르는 실패다(통신·시간 초과·응답 형식·그 밖의 5xx).
function rejectionOf(error) {
  const status = error?.kind === 'http' ? error.status : null
  const code = error?.error?.code
  const fieldErrors = error?.error?.fieldErrors ?? []
  if (status === 429) {
    const wait = error.retryAfter ?? 60
    return { kind: 'limited', code, retryAt: Date.now() + wait * 1000, message: `구성 제안 요청이 잠시 많아 접수하지 않았어요. ${wait}초 뒤에 다시 받을 수 있어요.` }
  }
  if (status === 503 && code === 'AI_NOT_CONFIGURED') return { kind: 'notConfigured', code, message: '서버에 AI 생성 기능이 설정되지 않아 접수하지 않았어요. 서버 설정을 확인한 뒤 다시 받아 주세요.' }
  if (status === 503 && code === 'AI_QUEUE_FULL') return { kind: 'queueFull', code, message: '준비 중인 생성 작업이 많아 지금은 접수하지 않았어요. 잠시 뒤 다시 받아 주세요.' }
  if (outcomeUnknown(error)) return null
  if (status === 409 && code === 'VERSION_CONFLICT') return { kind: 'conflict', code, message: '다른 곳에서 이 작업이 먼저 저장돼 구성 제안을 요청하지 않았어요. 최신 저장본을 불러온 뒤 다시 받아 주세요.' }
  if (status === 409 && code === 'IDEMPOTENCY_KEY_REUSED') return { kind: 'keyReused', code, message: '이 요청의 키가 다른 요청에 이미 쓰여 접수하지 않았어요. ‘다시 받기’는 새 요청으로 보내요.' }
  if (status === 422 && code === 'PRODUCT_NOT_READY') return { kind: 'product', code, target: 0, message: '소개할 상품이 준비되지 않아 접수하지 않았어요. 상품 단계에서 상품과 소재·가격을 확인해 주세요.' }
  if (status === 422 && code === 'WORK_STEP_INCOMPLETE') {
    const labels = [...new Set(fieldErrors.map((f) => incompleteLabels[f.field]).filter(Boolean))]
    const target = fieldErrors.some((f) => f.field === 'productId') ? 0 : fieldErrors.some((f) => f.field === 'title') ? 1 : 2
    return { kind: 'incomplete', code, target, message: '앞 단계의 필수 항목이 비어 있어 접수하지 않았어요' + (labels.length ? '(' + labels.join(', ') + ')' : '') + '. 채운 뒤 다시 받아 주세요.' }
  }
  if (status === 422 && code === 'INPUT_TOO_LARGE') return { kind: 'tooLarge', code, message: '구성 제안에 쓸 입력 자료가 너무 커서 접수하지 않았어요. 작업 이야기나 상품 설명을 줄인 뒤 다시 받아 주세요.' }
  if (status === 404) return { kind: 'missing', code, message: '이 작업을 서버에서 찾을 수 없어 구성 제안을 요청하지 않았어요.' }
  if (status === 400) return { kind: 'request', code, message: '서버가 요청 형식이 올바르지 않다고 답했어요. 화면을 새로고침한 뒤 다시 받아 주세요.' }
  return { kind: 'failed', code, message: ['구성 제안을 요청하지 못했어요.', error.message, ...fieldErrors.map((f) => f.message)].filter(Boolean).join(' ') }
}

function unknownMessage(error) {
  const reason = error?.kind === 'http' ? `서버가 요청을 끝까지 처리하지 못했어요 (HTTP ${error.status}).`
    : error?.kind === 'invalid' ? '서버 응답의 형식을 확인할 수 없어요.'
      : error?.timedOut ? '서버 응답이 오지 않아 기다리기를 멈췄어요.' : '서버에 연결할 수 없었어요.'
  return reason + ' 구성 제안 요청이 접수됐는지 알 수 없어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.'
}

// 진행 중인 제안이 있는지(새로 받기를 막는다). 중단을 요청한 작업은 결과를 적용하지 않으므로 막지 않는다.
export function compositionActive(state) {
  const entry = state.entry
  return state.acceptance?.phase === 'sending' || state.acceptance?.phase === 'unknown' ||
    (!!entry && entry.phase === 'polling' && entry.cancel.phase !== 'requested' && !entry.job?.cancelRequestedAt)
}

const idleState = { load: 'idle', loadError: null, suggestions: null, acceptance: null, rejection: null, jobId: null, entry: null,
  dismissed: true, refresh: 'idle', mismatch: false, storeIssue: false }

function createComposition(session, workId) {
  const { storage, api: { getCompositions, requestComposition } } = session
  const listeners = new Set()
  const { tracker: t, expectations } = groupFor(session)
  let state = idleState
  let sending = null
  let resumed = false
  let handled = null
  let loadSeq = 0

  function set(patch) {
    state = { ...state, ...patch }
    listeners.forEach((notify) => notify())
  }
  function remember(record) {
    const failed = writeRecord(storage, workId, record)
    if (failed !== state.storeIssue) set({ storeIssue: failed })
  }

  // EP-WC-02. 늦게 온 응답(그 뒤 다시 읽기 시작함)은 버린다. 실패해도 이전에 읽은 후보는 그대로 둔다.
  async function load() {
    const seq = ++loadSeq
    set({ load: 'loading', loadError: null })
    try {
      const suggestions = await getCompositions(workId)
      if (seq !== loadSeq) return null
      set({ load: 'done', suggestions })
      return suggestions
    } catch (error) {
      if (seq !== loadSeq) return null
      set({ load: 'failed', loadError: { missing: error?.kind === 'http' && error.status === 404, message: error?.message ?? '' } })
      return null
    }
  }

  // 성공한 작업 뒤 최신 묶음을 읽는다. 다른 탭·요청의 묶음이 더 최근이면 그 묶음을 보이되 이 요청의 결과라고 하지 않는다.
  async function refresh() {
    const jobId = state.jobId
    set({ refresh: 'pending', mismatch: false })
    const latest = await load()
    if (state.jobId !== jobId) return
    if (!latest) set({ refresh: 'failed' })
    else set({ refresh: 'done', mismatch: latest.aiJobId !== jobId })
  }

  function onEntry(jobId) {
    if (jobId !== state.jobId) return
    const entry = t.get(jobId)
    if (!entry) return
    set({ entry })
    if (entry.phase === 'polling' || handled === jobId) return
    handled = jobId
    set({ dismissed: false })
    if (entry.phase === 'done' && entry.job.status === 'SUCCEEDED') refresh()
  }

  function follow(jobId, initial) {
    expectations.set(jobId, { workId })
    handled = null
    set({ jobId, entry: null, dismissed: false, refresh: 'idle', mismatch: false })
    t.track(jobId, initial)
    onEntry(jobId)
  }

  t.subscribe(onEntry)

  async function send(key, expectedVersion) {
    set({ acceptance: { key, expectedVersion, phase: 'sending' }, rejection: null, dismissed: false })
    remember({ pending: { key, expectedVersion, at: new Date().toISOString() } })
    let accepted
    try {
      accepted = await requestComposition(workId, expectedVersion, key)
    } catch (error) {
      const rejection = rejectionOf(error)
      if (!rejection) {
        set({ acceptance: { key, expectedVersion, phase: 'unknown', message: unknownMessage(error) } })
        return { ok: false, reason: 'unknown' }
      }
      remember({})
      set({ acceptance: null, rejection })
      return { ok: false, reason: rejection.kind, rejection }
    }
    remember({ jobId: accepted.aiJobId })
    set({ acceptance: null })
    follow(accepted.aiJobId, accepted)
    return { ok: true, jobId: accepted.aiJobId, replayed: accepted.replayed }
  }

  function run(key, expectedVersion) {
    sending = send(key, expectedVersion).finally(() => { sending = null })
    return sending
  }

  return {
    workId,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    load,
    resume() {
      if (resumed) return
      resumed = true
      const record = readRecord(storage, workId)
      if (record?.jobId) follow(record.jobId)
      else if (record?.pending) set({ dismissed: false, acceptance: { key: record.pending.key, expectedVersion: record.pending.expectedVersion, phase: 'unknown',
        message: '새로고침 전에 보낸 구성 제안 요청이 접수됐는지 확인하지 못했어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.' } })
    },
    // 새 사용자 행동: 새 키. 진행 중이거나 보내는 중이면 새로 보내지 않는다(연속 클릭 포함).
    start(expectedVersion) {
      if (sending) return sending
      if (compositionActive(state)) { set({ dismissed: false }); return Promise.resolve({ ok: false, reason: 'active' }) }
      if (!validVersion(expectedVersion)) return Promise.resolve({ ok: false, reason: 'version' })
      return run(newKey(), expectedVersion)
    },
    retrySame() {
      const acceptance = state.acceptance
      if (sending || acceptance?.phase !== 'unknown') return sending ?? Promise.resolve({ ok: false })
      return run(acceptance.key, acceptance.expectedVersion)
    },
    dropAcceptance() {
      if (state.acceptance?.phase !== 'unknown') return
      remember({})
      set({ acceptance: null, dismissed: true })
    },
    cancel() {
      return state.jobId ? t.cancel(state.jobId) : Promise.resolve(false)
    },
    retryRefresh() {
      return state.refresh === 'failed' ? refresh() : Promise.resolve()
    },
    // 대화상자를 닫는다. 진행 중 작업은 계속 조회한다(취소 아님). 끝난 작업을 닫으면 추적 기록을 지운다.
    dismiss() {
      const entry = state.entry
      if (state.rejection) set({ rejection: null })
      if (entry && entry.phase !== 'polling' && !state.acceptance) remember({})
      set({ dismissed: true })
    },
    show() { set({ dismissed: false }) },
  }
}

const idle = { workId: null, subscribe: () => () => {}, getSnapshot: () => idleState, load: () => Promise.resolve(null), resume() {},
  start: () => Promise.resolve({ ok: false }), retrySame: () => Promise.resolve({ ok: false }), dropAcceptance() {}, cancel: () => Promise.resolve(false),
  retryRefresh: () => Promise.resolve(), dismiss() {}, show() {} }

// 작업 하나의 구성 제안 상태. 탭 안에서 작업마다 하나만 만들어 화면을 옮겨 다녀도 같은 작업을 두 번 조회하지 않는다.
export function useWorkComposition(workId) {
  const session = useSession()
  let controller = idle
  if (workId) {
    const { controllers } = groupFor(session)
    controller = controllers.get(workId)
    if (!controller) {
      controller = createComposition(session, workId)
      controllers.set(workId, controller)
    }
  }
  const state = useSyncExternalStore(controller.subscribe, controller.getSnapshot)
  useEffect(() => controller.resume(), [controller])
  return { controller, state }
}
