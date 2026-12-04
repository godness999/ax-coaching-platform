import { useEffect, useSyncExternalStore } from 'react'
import { outcomeUnknown } from '../services/api/client'
import { useSession } from './authState.js'
import { createAiJobTracker } from './aiJobTracker'

// 제작 4단계 상품 소개글의 AI 초안 받기(API.md B13.4 EP-WR-05, D-AI-01·02, B13.6).
// - 작업 조회는 문답 후보와 같은 추적기(aiJobTracker: 작업 ID당 폴러 하나, pollAfterMs, 조회 오류 backoff, 오래된 version 무시)를 쓴다.
//   다만 추적기 인스턴스는 문답 스토어의 것과 따로 둔다. 문답 추적기는 작업이 끝나면 D-ON-01을 다시 읽고 문답 목적만 받지만,
//   상품 소개글은 그 문서(EP-WR-03)를 다시 읽어야 하고 PRODUCT_DESCRIPTION만 받아야 하기 때문이다(목적이 섞이지 않음).
//   이 탭에서 하나만 만들어 화면을 옮겨 다녀도 같은 작업을 두 번 조회하지 않는다. 화면 이탈은 취소가 아니며 조회도 이어진다(4.3절).
// - 문서에는 진행 중 작업 포인터가 없다(B13.6). 그래서 이 탭이 접수한 작업 ID와, 응답을 받지 못한 접수의 키·version만
//   문서별로 sessionStorage에 남겨 새로고침 뒤 이어서 조회·같은 요청 재전송을 한다. 결과(초안 본문)는 저장하지 않는다(서버가 원본).
//   탭을 닫으면 함께 사라지며, 그때도 서버 작업은 끝까지 진행된다. 작업 목록 API는 계약에 없으므로 부르지 않는다.
// - 사용자가 ‘초안 받기’·‘다시 받기’를 누를 때마다 새 Idempotency-Key, 응답을 모르는 접수의 재전송만 같은 키·같은 expectedVersion이다(3.6절).
//   자동으로 다시 보내지 않는다.
// - 성공하면 EP-WR-03으로 그 문서를 다시 읽어 문서 화면(편집 상태, workDocumentEditor.js applyGenerated)에 알린다. 새 초안이 현재 글이 됐는지는
//   결과 버전 ID와 다시 읽은 문서의 currentRevisionId로만 판단한다(B13.6). 편집 칸 반영·이력 초안 안내는 편집 상태가 정한다.
//   화면이 처리를 끝냈다고 알리면(acknowledge) 같은 결과를 다시 알리지 않는다. 화면을 다시 열면 아직 처리하지 않은 결과만 한 번 더 알린다.

const storagePrefix = 'ax-coaching-platform:depth:work-document-generation:'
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

// { version, documentId, jobId: 접수가 확인된 작업 ID 또는 null, pending: 응답을 모르는 접수 { key, expectedVersion, at } 또는 null }
// 읽을 수 없는 기록은 추적 정보일 뿐 작가의 입력이 아니므로 무시하고, 다음 접수 때 새로 쓴다.
function readRecord(storage, documentId) {
  let raw
  try {
    raw = storage.getItem(storagePrefix + documentId)
  } catch {
    return null
  }
  if (raw === null) return null
  try {
    const value = JSON.parse(raw)
    const pending = value?.pending
    if (isRecord(value) && value.version === recordVersion && value.documentId === documentId &&
      (value.jobId === null || validId(value.jobId)) &&
      (pending === null || isRecord(pending) && validKey(pending.key) && validVersion(pending.expectedVersion))) return value
  } catch {
    // 아래로
  }
  return null
}

// 실패하면 true. 화면은 ‘새로고침하면 진행 상황을 이어서 볼 수 없어요’로 알린다.
function writeRecord(storage, documentId, { jobId = null, pending = null } = {}) {
  try {
    if (!jobId && !pending) storage.removeItem(storagePrefix + documentId)
    else storage.setItem(storagePrefix + documentId, JSON.stringify({ version: recordVersion, documentId, jobId, pending }))
    return false
  } catch {
    return true
  }
}

// 작업 ID → 그 작업을 접수한 문서·상품. 조회 응답이 다른 문서·상품의 작업이면 반영하지 않는다(productDescriptions.js descriptionJob).
const generations = new WeakMap()
function jobsFor(session) {
  if (generations.has(session)) return generations.get(session)
  const expectations = new Map()
  const { getDescriptionJob, cancelDescriptionJob } = session.api
  const tracker = createAiJobTracker({
    signal: session.signal,
    getJob: (jobId) => getDescriptionJob(jobId, expectations.get(jobId)),
    cancelJob: (jobId) => cancelDescriptionJob(jobId, expectations.get(jobId)),
    // 끝난 뒤의 재조회는 문서별 상태(아래 refresh)가 맡는다. 문답 상태(D-ON-01)는 다시 읽지 않는다.
    onSettled: () => {},
  })
  const group = { expectations, tracker, controllers: new Map() }
  generations.set(session, group)
  return group
}

export const generationFailureMessages = {
  PROVIDER_TIMEOUT: '생성 서비스가 제때 응답하지 않아 초안을 만들지 못했어요.',
  PROVIDER_RATE_LIMITED: '생성 서비스의 요청 한도에 걸려 초안을 만들지 못했어요. 잠시 뒤 다시 받아 주세요.',
  PROVIDER_UNAVAILABLE: '생성 서비스를 쓸 수 없어 초안을 만들지 못했어요.',
  INVALID_AI_OUTPUT: '만든 초안의 형식이 맞지 않아 저장하지 않았어요.',
  WORKER_INTERRUPTED: '서버 작업이 중간에 멈춰 초안을 저장하지 않았어요.',
  QUEUE_EXPIRED: '대기 시간이 지나 초안을 만들기 시작하지 못했어요.',
  RESULT_SAVE_FAILED: '만든 초안을 저장하지 못했어요.',
  SOURCE_CHANGED: '생성 중에 입력이 바뀌어 초안을 저장하지 않았어요.',
}

const insufficientLabels = { productName: '상품 이름', productDetail: '소재·제작 방식·상품 설명 중 하나' }

// 서버가 접수하지 않았다고 답한 실패(작업 없음). null이면 접수됐는지 모르는 실패다(통신·시간 초과·응답 형식·그 밖의 5xx·SERVICE_UNAVAILABLE).
// 503이라도 AI_NOT_CONFIGURED·AI_QUEUE_FULL은 서버가 작업을 만들지 않았다고 밝힌 거절이다(4.1·4.2절).
function rejectionOf(error) {
  const status = error?.kind === 'http' ? error.status : null
  const code = error?.error?.code
  const fieldErrors = error?.error?.fieldErrors ?? []
  if (status === 429) {
    const wait = error.retryAfter ?? 60
    return { kind: 'limited', code, retryAt: Date.now() + wait * 1000, message: `초안 요청이 잠시 많아 접수하지 않았어요. ${wait}초 뒤에 다시 받을 수 있어요.` }
  }
  if (status === 503 && code === 'AI_NOT_CONFIGURED') return { kind: 'notConfigured', code, message: '서버에 초안 생성 기능이 설정되지 않아 접수하지 않았어요. 서버 설정을 확인한 뒤 다시 받아 주세요.' }
  if (status === 503 && code === 'AI_QUEUE_FULL') return { kind: 'queueFull', code, message: '준비 중인 생성 작업이 많아 지금은 접수하지 않았어요. 잠시 뒤 다시 받아 주세요.' }
  if (outcomeUnknown(error)) return null
  if (status === 409 && code === 'VERSION_CONFLICT') return { kind: 'conflict', code, message: '다른 곳에서 이 상품 소개글이 먼저 바뀌어 초안을 요청하지 않았어요. 최신 본문을 불러온 뒤 다시 받아 주세요.' }
  if (status === 409 && code === 'WORK_PRODUCT_CHANGED') return { kind: 'productChanged', code, documentProductId: error.error.details?.documentProductId ?? null,
    message: '작업에 고른 상품이 이 소개글의 상품과 달라 초안을 요청하지 않았어요.' }
  if (status === 409 && code === 'IDEMPOTENCY_KEY_REUSED') return { kind: 'keyReused', code, message: '이 요청의 키가 다른 요청에 이미 쓰여 접수하지 않았어요. ‘다시 받기’는 새 요청으로 보내요.' }
  if (status === 422 && code === 'INSUFFICIENT_INPUT') {
    const labels = [...new Set(fieldErrors.map((f) => insufficientLabels[f.field]).filter(Boolean))]
    return { kind: 'insufficient', code, message: '초안을 만들 상품 정보가 부족해 접수하지 않았어요. ' +
      '필요한 정보: ' + (labels.length ? labels.join(', ') : '상품 이름, 소재·제작 방식·상품 설명 중 하나') + '. 상품 정보를 채운 뒤 다시 받아 주세요.' }
  }
  if (status === 422 && code === 'INPUT_TOO_LARGE') return { kind: 'tooLarge', code, message: '초안을 만들 입력 자료가 너무 커서 접수하지 않았어요. 작업 이야기·구성 방향이나 상품 설명을 줄인 뒤 다시 받아 주세요.' }
  if (status === 404) return { kind: 'missing', code, message: '이 상품 소개글 문서를 서버에서 찾을 수 없어 초안을 요청하지 않았어요.' }
  if (status === 400) return { kind: 'request', code, message: '서버가 초안 요청의 형식이 올바르지 않다고 답했어요. 화면을 새로고침한 뒤 다시 받아 주세요.' }
  return { kind: 'failed', code, message: ['초안을 요청하지 못했어요.', error.message, ...fieldErrors.map((f) => f.message)].filter(Boolean).join(' ') }
}

function unknownMessage(error) {
  const reason = error?.kind === 'http' ? `서버가 요청을 끝까지 처리하지 못했어요 (HTTP ${error.status}).`
    : error?.kind === 'invalid' ? '서버 응답의 형식을 확인할 수 없어요.'
      : error?.timedOut ? '서버 응답이 오지 않아 기다리기를 멈췄어요.' : '서버에 연결할 수 없었어요.'
  return reason + ' 초안 요청이 접수됐는지 알 수 없어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.'
}

// 진행 중인 생성이 있는지(새로 받기를 막는다, B13.6). 중단을 요청한 작업은 결과를 적용하지 않으므로 막지 않는다.
export function generationActive(state) {
  const entry = state.entry
  return state.acceptance?.phase === 'sending' || (!!entry && entry.phase === 'polling' && entry.cancel.phase !== 'requested' && !entry.job?.cancelRequestedAt)
}

const idleState = { acceptance: null, rejection: null, jobId: null, entry: null, dismissed: true, refresh: 'idle', latest: null, refreshError: null, storeIssue: false, acknowledged: null }

function createGeneration(session, documentId, productId) {
  const { storage, api: { getDocumentDetail, requestDescriptionGeneration } } = session
  const listeners = new Set()
  const watchers = new Set()
  const { tracker: t, expectations } = jobsFor(session)
  let state = idleState
  let sending = null
  let resumed = false
  let handled = null

  function set(patch) {
    state = { ...state, ...patch }
    listeners.forEach((notify) => notify())
  }
  function remember(record) {
    const failed = writeRecord(storage, documentId, record)
    if (failed !== state.storeIssue) set({ storeIssue: failed })
  }
  // 성공한 작업 뒤의 재조회 결과를 문서 화면에 알린다(latest: DocumentDetail, 재조회 실패면 null).
  // sourceChanged는 작업 응답(D-AI-01)의 값이며 안내에만 쓴다. 초안을 볼 때는 EP-WR-07의 최신 값을 다시 읽는다.
  function announce() {
    const job = state.entry?.job
    if (job?.status !== 'SUCCEEDED' || !['done', 'failed'].includes(state.refresh) || state.acknowledged === state.jobId) return
    const outcome = { documentId, jobId: state.jobId, revisionId: job.result.resourceIds.contentRevisionId, sourceChanged: job.sourceChanged, latest: state.latest }
    watchers.forEach((notify) => notify(outcome))
  }

  async function refresh() {
    const jobId = state.jobId
    set({ refresh: 'pending', refreshError: null })
    try {
      const latest = await getDocumentDetail(documentId)
      if (state.jobId !== jobId) return
      set({ refresh: 'done', latest })
    } catch (error) {
      if (state.jobId !== jobId) return
      set({ refresh: 'failed', latest: null, refreshError: { missing: error?.kind === 'http' && error.status === 404, message: error?.message ?? '' } })
    }
    announce()
  }

  // 추적기의 작업 상태가 바뀌었을 때(또는 이미 끝난 작업을 다시 따라갈 때) 이 문서가 따라가는 작업이면 반영한다.
  function onEntry(jobId) {
    if (jobId !== state.jobId) return
    const entry = t.get(jobId)
    if (!entry) return
    set({ entry })
    if (entry.phase === 'polling' || handled === jobId) return
    handled = jobId
    // 진행 중에 닫아 둔 대화상자도 끝나면 다시 열어 결과(성공·실패·중단)를 알린다.
    set({ dismissed: false })
    // 성공한 작업만 문서를 다시 읽는다. 실패·중단·작업 없음은 버전을 만들지 않으므로(B13.6) 문서를 다시 읽을 필요가 없다.
    if (entry.phase === 'done' && entry.job.status === 'SUCCEEDED') refresh()
  }

  function follow(jobId, initial) {
    expectations.set(jobId, { documentId, productId })
    handled = null
    set({ jobId, entry: null, dismissed: false, refresh: 'idle', latest: null, refreshError: null, acknowledged: null })
    // 이미 이 탭에서 따라가던 작업이면 추적기는 새로 조회하지 않고 지금 상태를 돌려준다(작업 ID당 폴러 하나).
    t.track(jobId, initial)
    onEntry(jobId)
  }

  t.subscribe(onEntry)

  async function send(key, expectedVersion) {
    set({ acceptance: { key, expectedVersion, phase: 'sending' }, rejection: null, dismissed: false })
    // 보내기 전에 남겨 둔다. 응답을 받기 전에 새로고침해도 같은 키·같은 version으로 다시 보낼 수 있다.
    remember({ pending: { key, expectedVersion, at: new Date().toISOString() } })
    let accepted
    try {
      accepted = await requestDescriptionGeneration(documentId, expectedVersion, key)
    } catch (error) {
      const rejection = rejectionOf(error)
      if (!rejection) {
        set({ acceptance: { key, expectedVersion, phase: 'unknown', message: unknownMessage(error) } })
        return { ok: false, reason: 'unknown' }
      }
      // 접수되지 않았다: 키를 버린다. 다음 ‘다시 받기’는 새 키다.
      remember({})
      set({ acceptance: null, rejection })
      return { ok: false, reason: rejection.kind, rejection }
    }
    // 202는 접수일 뿐이다. 작업 상태는 D-AI-01로 따로 확인한다.
    remember({ jobId: accepted.aiJobId })
    set({ acceptance: null })
    follow(accepted.aiJobId, accepted)
    return { ok: true, jobId: accepted.aiJobId, replayed: accepted.replayed }
  }

  function run(key, expectedVersion) {
    sending = send(key, expectedVersion).finally(() => { sending = null })
    return sending
  }

  const controller = {
    documentId,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    // 이 화면이 열릴 때 한 번: 이 탭이 접수한 작업을 이어서 조회하거나, 응답을 모르는 접수를 다시 보낼 수 있게 보여준다.
    resume() {
      if (resumed) return
      resumed = true
      const record = readRecord(storage, documentId)
      if (record?.jobId) follow(record.jobId)
      else if (record?.pending) set({ dismissed: false, acceptance: { key: record.pending.key, expectedVersion: record.pending.expectedVersion, phase: 'unknown',
        message: '새로고침 전에 보낸 초안 요청이 접수됐는지 확인하지 못했어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.' } })
    },
    // 성공 뒤 재조회 결과를 받는다. 이미 끝난 결과가 있으면 다음 차례에 한 번 알려준다(화면이 늦게 열린 경우).
    watch(notify) {
      watchers.add(notify)
      queueMicrotask(() => { if (watchers.has(notify)) announce() })
      return () => watchers.delete(notify)
    },
    // ‘초안 받기’·‘다시 받기’: 새 사용자 행동이므로 새 키. 진행 중이면 새로 보내지 않는다(연속 클릭 포함).
    start(expectedVersion) {
      if (sending) return sending
      if (generationActive(state)) { set({ dismissed: false }); return Promise.resolve({ ok: false, reason: 'active' }) }
      if (!validVersion(expectedVersion)) return Promise.resolve({ ok: false, reason: 'version' })
      return run(newKey(), expectedVersion)
    },
    // 응답을 모르는 접수의 재전송: 같은 키·같은 expectedVersion(3.6절). 그 사이 문서가 바뀌었으면 서버가 409로 답한다.
    retrySame() {
      const acceptance = state.acceptance
      if (sending || acceptance?.phase !== 'unknown') return sending ?? Promise.resolve({ ok: false })
      return run(acceptance.key, acceptance.expectedVersion)
    },
    // 응답을 모르는 접수를 그만 기다린다. 이미 접수됐다면 그 작업은 서버에서 끝까지 진행되지만 이 화면은 따라가지 않는다.
    dropAcceptance() {
      if (state.acceptance?.phase !== 'unknown') return
      remember({})
      set({ acceptance: null, dismissed: true })
    },
    // D-AI-02 결과 적용 중단. RUNNING이면 cancelRequestedAt만 기록되고, 끝날 때까지 계속 조회한다(추적기가 처리).
    cancel() {
      return state.jobId ? t.cancel(state.jobId) : Promise.resolve(false)
    },
    retryRefresh() {
      if (state.refresh === 'failed') return refresh()
      return Promise.resolve()
    },
    // 문서 화면이 이 작업의 결과를 처리했다(편집 칸 반영·이미 반영됨·이력 초안 안내를 닫거나 고름). 같은 결과를 다시 알리지 않는다.
    acknowledge(jobId) {
      if (jobId && state.jobId === jobId && state.acknowledged !== jobId) set({ acknowledged: jobId })
    },
    // 대화상자를 닫는다. 진행 중 작업은 계속 조회하고(취소 아님) 기록도 남긴다. 끝난 작업을 닫으면 기록을 지운다.
    dismiss() {
      const entry = state.entry
      if (state.rejection) set({ rejection: null })
      if (entry && entry.phase !== 'polling' && !state.acceptance) remember({})
      set({ dismissed: true })
    },
    show() { set({ dismissed: false }) },
  }
  return controller
}

function generationFor(session, documentId, productId) {
  const { controllers } = jobsFor(session)
  let controller = controllers.get(documentId)
  if (!controller) {
    controller = createGeneration(session, documentId, productId)
    controllers.set(documentId, controller)
  }
  return controller
}

const idle = { documentId: null, subscribe: () => () => {}, getSnapshot: () => idleState, resume() {}, watch: () => () => {},
  start: () => Promise.resolve({ ok: false }), retrySame: () => Promise.resolve({ ok: false }), dropAcceptance() {}, cancel: () => Promise.resolve(false),
  retryRefresh: () => Promise.resolve(), acknowledge() {}, dismiss() {}, show() {} }

// 문서 하나의 초안 생성 상태. documentId가 없으면(4단계 전) 아무것도 하지 않는다.
export function useDocumentGeneration(documentId, productId) {
  const session = useSession()
  const controller = documentId ? generationFor(session, documentId, productId) : idle
  const state = useSyncExternalStore(controller.subscribe, controller.getSnapshot)
  useEffect(() => controller.resume(), [controller])
  return { controller, state }
}
