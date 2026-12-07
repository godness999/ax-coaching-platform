import { useEffect, useSyncExternalStore } from 'react'
import { outcomeUnknown } from '../services/api/client'
import { useSession } from './authState.js'
import { createAiJobTracker } from './aiJobTracker'

// 제작 5단계 상품 소개글 AI 검토·개선 제안(API.md B14, EP-RV-01~05, D-AI-01·02; DESIGN.md ‘제작 5단계 AI 검토·개선 제안’).
// 이름: 편집 상태(workDocumentEditor.js)의 review는 5단계 *확인 대상*이다. AI 검토 상태는 섞이지 않게 여기(contentReview)에 둔다.
// - 작업 조회는 공통 aiJobTracker를 쓰되 검토 전용 인스턴스를 세션에 하나 둔다(CONTENT_REVIEW만 받음). 화면 이탈은 취소가 아니며 조회도 이어진다.
//   로그아웃·세션 종료(session.signal)면 추적기가 모든 조회를 멈춘다.
// - 문서에는 진행 중 검토 포인터가 없다(B14.6). 이 탭이 접수한 작업 ID와 응답을 모르는 접수의 키·본문만 문서별 sessionStorage에 남겨
//   새로고침 뒤 이어서 조회·같은 요청 재전송을 한다(계정 범위 저장소). 결과 본문은 저장하지 않는다(서버 검토 기록이 원본).
// - ‘문맥 검토 받기’·‘다시 검토 받기’마다 새 Idempotency-Key, 응답을 모르는 접수의 재전송만 같은 키·같은 본문이다. 자동 재전송은 없다.
// - 보류(EP-RV-04)·반영(EP-RV-05)은 멱등 키가 없다. 응답을 모르면 다시 보내지 않고 EP-RV-03으로 서버 상태를 확인한다.
// - 화면 값은 서버 응답(또는 재조회)으로만 바꾼다. 늦게 온 조회 응답은 버린다.

const storagePrefix = 'ax-coaching-platform:depth:work-document-review:'
const recordVersion = 1
const validId = (value) => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value)
const validVersion = (value) => typeof value === 'string' && /^(0|[1-9]\d{0,18})$/.test(value)
const validKey = (value) => typeof value === 'string' && /^[A-Za-z0-9_-]{16,64}$/.test(value)
const isRecord = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)
const validBody = (body) => isRecord(body) && validVersion(body.expectedVersion) && validId(body.contentRevisionId)

function newKey() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  const bytes = new Uint8Array(16)
  globalThis.crypto.getRandomValues(bytes)
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

// { version, documentId, jobId, revisionId(검토 원문 버전), revisionNo, pending: 응답을 모르는 접수 { key, body, revisionNo } 또는 null }
function readRecord(storage, documentId) {
  try {
    const value = JSON.parse(storage.getItem(storagePrefix + documentId) ?? 'null')
    const pending = value?.pending
    if (isRecord(value) && value.version === recordVersion && value.documentId === documentId && (value.jobId === null || validId(value.jobId)) &&
      (value.revisionId === null || validId(value.revisionId)) &&
      (pending === null || isRecord(pending) && validKey(pending.key) && validBody(pending.body))) return value
  } catch {
    // 추적 정보일 뿐이므로 읽을 수 없으면 무시한다.
  }
  return null
}

function writeRecord(storage, documentId, { jobId = null, revisionId = null, revisionNo = null, pending = null } = {}) {
  try {
    if (!jobId && !pending) storage.removeItem(storagePrefix + documentId)
    else storage.setItem(storagePrefix + documentId, JSON.stringify({ version: recordVersion, documentId, jobId, revisionId, revisionNo, pending }))
    return false
  } catch {
    return true
  }
}

const groups = new WeakMap()
function groupFor(session) {
  if (groups.has(session)) return groups.get(session)
  const expectations = new Map()
  const { getReviewJob, cancelReviewJob } = session.api
  const tracker = createAiJobTracker({
    signal: session.signal,
    getJob: (jobId) => getReviewJob(jobId, expectations.get(jobId)),
    cancelJob: (jobId) => cancelReviewJob(jobId, expectations.get(jobId)),
    onSettled: () => {},
  })
  const group = { expectations, tracker, controllers: new Map() }
  groups.set(session, group)
  return group
}

export const reviewFailureMessages = {
  PROVIDER_TIMEOUT: '검토 서비스가 제때 응답하지 않아 검토하지 못했어요.',
  PROVIDER_RATE_LIMITED: '검토 서비스의 요청 한도에 걸려 검토하지 못했어요. 잠시 뒤 다시 검토를 받아 주세요.',
  PROVIDER_UNAVAILABLE: '검토 서비스를 쓸 수 없어 검토하지 못했어요.',
  INVALID_AI_OUTPUT: '검토 결과의 형식이 맞지 않아 저장하지 않았어요.',
  WORKER_INTERRUPTED: '서버 작업이 중간에 멈춰 검토 결과를 저장하지 않았어요.',
  QUEUE_EXPIRED: '대기 시간이 지나 검토를 시작하지 못했어요.',
  RESULT_SAVE_FAILED: '검토 결과를 저장하지 못했어요.',
}

// EP-RV-01 접수 거절(서버가 작업을 만들지 않았다고 답함). null이면 접수됐는지 모르는 실패다(통신·시간 초과·응답 형식·그 밖의 5xx).
function rejectionOf(error) {
  const status = error?.kind === 'http' ? error.status : null
  const code = error?.error?.code
  if (status === 429) {
    const wait = error.retryAfter ?? 60
    return { kind: 'limited', code, retryAt: Date.now() + wait * 1000, message: `검토 요청이 잠시 많아 접수하지 않았어요. ${wait}초 뒤에 다시 받을 수 있어요.` }
  }
  if (status === 503 && code === 'AI_NOT_CONFIGURED') return { kind: 'notConfigured', code, message: '서버에 AI 기능이 설정되지 않아 접수하지 않았어요. 서버 설정을 확인한 뒤 다시 받아 주세요.' }
  if (status === 503 && code === 'AI_QUEUE_FULL') return { kind: 'queueFull', code, message: '준비 중인 AI 작업이 많아 지금은 접수하지 않았어요. 잠시 뒤 다시 받아 주세요.' }
  if (outcomeUnknown(error)) return null
  if (status === 409 && ['VERSION_CONFLICT', 'CURRENT_REVISION_CHANGED', 'DOCUMENT_EMPTY'].includes(code)) return { kind: 'changed', code,
    message: '확인한 글이 서버의 현재 글과 달라져 검토를 요청하지 않았어요. 본문 단계에서 최신 글을 보고 다시 확인해 주세요.' }
  if (status === 409 && code === 'WORK_PRODUCT_CHANGED') return { kind: 'productChanged', code, message: '작업에 고른 상품이 이 소개글의 상품과 달라 검토를 요청하지 않았어요.' }
  if (status === 409 && code === 'IDEMPOTENCY_KEY_REUSED') return { kind: 'keyReused', code, message: '이 요청의 키가 다른 요청에 이미 쓰여 접수하지 않았어요. ‘다시 검토 받기’는 새 요청으로 보내요.' }
  if (status === 422 && code === 'INPUT_TOO_LARGE') return { kind: 'tooLarge', code, message: '본문이 길어 검토할 수 없어요. 본문을 줄인 뒤 다시 받아 주세요.' }
  if (status === 404) return { kind: 'missing', code, message: '이 상품 소개글을 서버에서 찾을 수 없어 검토를 요청하지 않았어요.' }
  if (status === 400) return { kind: 'request', code, message: '서버가 요청 형식이 올바르지 않다고 답했어요. 화면을 새로고침한 뒤 다시 받아 주세요.' }
  return { kind: 'failed', code, message: ['검토를 요청하지 못했어요.', error?.message].filter(Boolean).join(' ') }
}

function unknownMessage(error) {
  const reason = error?.kind === 'http' ? `서버가 요청을 끝까지 처리하지 못했어요 (HTTP ${error.status}).`
    : error?.kind === 'invalid' ? '서버 응답의 형식을 확인할 수 없어요.'
      : error?.timedOut ? '서버 응답이 오지 않아 기다리기를 멈췄어요.' : '서버에 연결할 수 없었어요.'
  return reason + ' 검토 요청이 접수됐는지 알 수 없어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.'
}

// 진행 중인 검토가 있는지(새로 받기를 막는다). 결과 적용 중단을 요청한 작업은 결과를 저장하지 않으므로 막지 않는다.
export function reviewActive(state) {
  const entry = state.entry
  return state.acceptance?.phase === 'sending' || state.acceptance?.phase === 'unknown' ||
    (!!entry && entry.phase === 'polling' && entry.cancel.phase !== 'requested' && !entry.job?.cancelRequestedAt)
}

// 반영할 수 있는 검토인지와 그 이유(B14.4 끝 문단, DESIGN.md). 서버가 EP-RV-05에서 다시 판정한다.
export function applyBlock(detail, target, { valid, productMismatch }) {
  if (!detail) return ''
  const { review } = detail
  if (productMismatch) return '상품이 바뀐 작업이라 반영할 수 없어요.'
  if (!review.isCurrentRevision || !target || review.contentRevisionId !== target.revisionId) return '이전 버전(v' + review.sourceRevisionNo + ')을 검토한 결과라 반영할 수 없어요. 지금 글로 다시 검토를 받아 주세요.'
  if (review.sourceChanged) return '검토한 뒤 상품·공방 정보가 바뀌었어요. 다시 검토를 받아 주세요.'
  if (!valid) return '확인한 글이 바뀌어 반영할 수 없어요. 본문 단계에서 다시 확인해 주세요.'
  return ''
}

// 반영한 제안의 새 본문 위치(UTF-16). 서버는 원문 위치가 큰 제안부터 치환하므로, 앞에서부터 길이 차이를 더하면 새 본문의 범위가 된다.
// 화면 강조에만 쓰며, 새 본문과 맞지 않으면 화면이 강조하지 않는다(WorkConfirmSteps markedBody).
export function appliedRanges(suggestions) {
  let shift = 0
  return [...suggestions].sort((a, b) => a.startOffset - b.startOffset).map(s => {
    const start = s.startOffset + shift
    shift += s.replacementText.length - (s.endOffset - s.startOffset)
    return { start, end: start + s.replacementText.length, text: s.replacementText }
  })
}

const idleState = { acceptance: null, rejection: null, jobId: null, revisionNo: null, entry: null, dismissed: true, refresh: 'idle',
  finished: null, shown: null, appliedInto: null, load: 'idle', loadError: '', deciding: null, decisionError: '',
  applying: null, applyError: null, history: null, storeIssue: false }

function createReview(session, documentId, productId) {
  const { storage, api: { requestReview, listReviews, getReview, decideSuggestion, applySuggestions } } = session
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
    const failed = writeRecord(storage, documentId, record)
    if (failed !== state.storeIssue) set({ storeIssue: failed })
  }
  const loadError = (error) => error?.kind === 'http' && error.status === 404 ? '검토 기록을 서버에서 찾을 수 없어요.' : '검토 결과를 불러오지 못했어요. ' + (error?.message ?? '')

  // EP-RV-03 하나를 읽어 보이는 검토로 삼는다. 이 문서의 검토가 아니면 형식 오류로 본다. 늦게 온 응답은 버린다.
  async function show(reviewId, extra = {}) {
    const seq = ++loadSeq
    set({ load: 'loading', loadError: '' })
    try {
      const detail = await getReview(reviewId)
      if (seq !== loadSeq) return null
      if (detail.review.contentDocumentId !== documentId) throw new Error('다른 문서의 검토 결과라 보이지 않았어요.')
      set({ load: 'done', shown: detail, ...extra })
      return detail
    } catch (error) {
      if (seq !== loadSeq) return null
      set({ load: 'failed', loadError: loadError(error) })
      return null
    }
  }

  // 5단계 진입·확인 대상 변경: 그 버전의 최신 검토(EP-RV-02 contentRevisionId, size=1) → EP-RV-03(B14.13 ‘화면 이동·재접속 뒤 결과 확인’ 2).
  // 그 버전의 검토가 없으면, 방금 그 버전으로 반영한 검토(appliedInto)는 참고로 계속 보이고 그 밖에는 비운다.
  async function loadFor(revisionId) {
    const seq = ++loadSeq
    set({ load: 'loading', loadError: '' })
    let page
    try {
      page = await listReviews(documentId, { page: 0, size: 1, contentRevisionId: revisionId })
    } catch (error) {
      if (seq !== loadSeq) return
      set({ load: 'failed', loadError: loadError(error) })
      return
    }
    if (seq !== loadSeq) return
    const latest = page.items[0]
    if (!latest) {
      set({ load: 'done', shown: state.appliedInto === revisionId ? state.shown : null })
      return
    }
    await show(latest.contentReviewId)
  }

  // 성공한 작업의 결과(B14.6 결과 링크)를 읽는다. 추적한 요청의 문서·원문 버전과 다르면 보이지 않는다.
  async function receive(jobId) {
    const entry = t.get(jobId)
    const ids = entry?.job?.result?.resourceIds
    const expected = expectations.get(jobId)
    set({ refresh: 'pending' })
    if (!ids || ids.contentDocumentId !== documentId || (expected?.revisionId && ids.contentRevisionId !== expected.revisionId)) {
      set({ refresh: 'failed' })
      return
    }
    const detail = await show(ids.contentReviewId, { appliedInto: null })
    if (state.jobId !== jobId) return
    if (!detail) set({ refresh: 'failed' })
    else set({ refresh: 'done', finished: { jobId, revisionNo: detail.review.sourceRevisionNo } })
  }

  function onEntry(jobId) {
    if (jobId !== state.jobId) return
    const entry = t.get(jobId)
    if (!entry) return
    set({ entry })
    if (entry.phase === 'polling' || handled === jobId) return
    handled = jobId
    if (entry.phase === 'done' && entry.job.status === 'SUCCEEDED') receive(jobId)
  }

  function follow(jobId, initial, revisionId, revisionNo) {
    expectations.set(jobId, { documentId, productId, revisionId })
    handled = null
    set({ jobId, revisionNo, entry: null, refresh: 'idle', finished: null })
    t.track(jobId, initial)
    onEntry(jobId)
  }

  t.subscribe(onEntry)

  async function send(key, body, revisionNo) {
    set({ acceptance: { key, body, revisionNo, phase: 'sending' }, rejection: null, dismissed: false })
    remember({ pending: { key, body, revisionNo, at: new Date().toISOString() } })
    let accepted
    try {
      accepted = await requestReview(documentId, body, key)
    } catch (error) {
      const rejection = rejectionOf(error)
      if (!rejection) {
        set({ acceptance: { key, body, revisionNo, phase: 'unknown', message: unknownMessage(error) } })
        return { ok: false, reason: 'unknown' }
      }
      remember({})
      set({ acceptance: null, rejection })
      return { ok: false, reason: rejection.kind, rejection }
    }
    remember({ jobId: accepted.aiJobId, revisionId: body.contentRevisionId, revisionNo })
    set({ acceptance: null })
    follow(accepted.aiJobId, accepted, body.contentRevisionId, revisionNo)
    return { ok: true, jobId: accepted.aiJobId, replayed: accepted.replayed }
  }

  function run(key, body, revisionNo) {
    sending = send(key, body, revisionNo).finally(() => { sending = null })
    return sending
  }

  function replaceSuggestions(list) {
    const shown = state.shown
    if (!shown) return
    const byId = new Map(list.map(s => [s.contentReviewSuggestionId, s]))
    if (!shown.suggestions.some(s => byId.has(s.contentReviewSuggestionId))) return
    set({ shown: { ...shown, suggestions: shown.suggestions.map(s => byId.get(s.contentReviewSuggestionId) ?? s) } })
  }

  const reloadShown = () => state.shown ? show(state.shown.review.contentReviewId) : Promise.resolve(null)

  // 반영 여부를 모르는 EP-RV-05 뒤: 다시 보내지 않고 EP-RV-03으로 고른 제안이 모두 같은 버전에 반영됐는지 확인한다.
  async function verifyApply(reviewId, ids) {
    const detail = await show(reviewId)
    if (!detail) return null
    const picked = detail.suggestions.filter(s => ids.includes(s.contentReviewSuggestionId))
    const revisionId = picked[0]?.appliedRevisionId
    if (picked.length === ids.length && revisionId && picked.every(s => s.decision === 'APPLIED' && s.appliedRevisionId === revisionId)) return { revisionId, suggestions: picked }
    return { notApplied: true }
  }

  return {
    documentId,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    resume() {
      if (resumed) return
      resumed = true
      const record = readRecord(storage, documentId)
      if (record?.jobId) {
        set({ dismissed: true })
        follow(record.jobId, undefined, record.revisionId, record.revisionNo)
      } else if (record?.pending) set({ dismissed: false, acceptance: { key: record.pending.key, body: record.pending.body, revisionNo: record.pending.revisionNo ?? null, phase: 'unknown',
        message: '새로고침 전에 보낸 검토 요청이 접수됐는지 확인하지 못했어요. 같은 요청을 다시 보내면 이미 접수된 작업이 있어도 하나만 남아요.' } })
    },
    loadFor,
    // 새 사용자 행동: 새 키. 확인 대상(문서 version·버전 ID)만 보낸다. 진행 중이거나 보내는 중이면 새로 보내지 않는다(연속 클릭 포함).
    start(target) {
      if (sending) return sending
      if (reviewActive(state)) { set({ dismissed: false }); return Promise.resolve({ ok: false, reason: 'active' }) }
      if (!target || target.documentId !== documentId || !validVersion(target.version) || !validId(target.revisionId)) return Promise.resolve({ ok: false, reason: 'target' })
      return run(newKey(), { expectedVersion: target.version, contentRevisionId: target.revisionId }, target.revisionNo ?? null)
    },
    retrySame() {
      const acceptance = state.acceptance
      if (sending || acceptance?.phase !== 'unknown') return sending ?? Promise.resolve({ ok: false })
      return run(acceptance.key, acceptance.body, acceptance.revisionNo)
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
      return state.refresh === 'failed' && state.jobId ? receive(state.jobId) : Promise.resolve()
    },
    // 대화상자를 닫는다. 진행 중 작업은 계속 조회한다(취소 아님). 끝난 작업을 닫으면 추적 기록을 지운다.
    dismiss() {
      const entry = state.entry
      if (state.rejection) set({ rejection: null })
      if (entry && entry.phase !== 'polling' && !state.acceptance) remember({})
      set({ dismissed: true })
    },
    showDialog() { set({ dismissed: false }) },
    // 5단계 밖에서 끝난 검토 안내를 내려놓는다(5단계에 들어오면 결과를 보이므로).
    acknowledge() {
      if (!state.finished) return
      const entry = state.entry
      if (entry && entry.phase !== 'polling' && state.dismissed && !state.acceptance) remember({})
      set({ finished: null })
    },
    reloadShown,
    open(reviewId) { return show(reviewId) },
    // ‘검토 기록 보기’(EP-RV-02 전체 이력). 실패는 빈 이력으로 보이지 않는다.
    async loadHistory(page = 0) {
      set({ history: { phase: 'loading', items: state.history?.items ?? [], hasNext: false, page, error: '' } })
      try {
        const result = await listReviews(documentId, { page, size: 20 })
        const items = page === 0 ? result.items : [...(state.history?.items ?? []), ...result.items.filter(r => !state.history?.items.some(o => o.contentReviewId === r.contentReviewId))]
        set({ history: { phase: 'done', items, hasNext: result.hasNext, page, error: '' } })
      } catch (error) {
        set({ history: { ...state.history, phase: 'failed', error: '검토 기록을 불러오지 못했어요. ' + (error?.message ?? '') } })
      }
    },
    // EP-RV-04 보류·보류 해제. 성공 응답으로만 상태를 바꾸고, 충돌·응답 불명은 EP-RV-03을 다시 읽어 서버 결정을 보인다.
    async decide(suggestion, decision) {
      const shown = state.shown
      if (!shown || state.deciding || state.applying) return false
      set({ deciding: suggestion.contentReviewSuggestionId, decisionError: '' })
      try {
        const next = await decideSuggestion(shown.review.contentReviewId, suggestion.contentReviewSuggestionId, suggestion.version, decision)
        set({ deciding: null })
        replaceSuggestions([next])
        return true
      } catch (error) {
        const code = error?.error?.code
        let message
        if (outcomeUnknown(error)) message = '보류 표시가 저장됐는지 확인하지 못했어요. 서버의 검토 결과를 다시 읽어 지금 상태를 보여드려요.'
        else if (error.status === 409 && code === 'SUGGESTION_ALREADY_APPLIED') message = '이미 반영한 제안이라 보류 표시를 바꾸지 않았어요. 검토 내용을 다시 불러왔어요.'
        else if (error.status === 409) message = '다른 곳에서 이 제안의 결정이 먼저 바뀌어 저장하지 않았어요. 검토 내용을 다시 불러왔어요.'
        else if (error.status === 404) message = '이 제안을 서버에서 찾을 수 없어 저장하지 않았어요.'
        else message = '보류 표시를 저장하지 못했어요. ' + error.message
        set({ deciding: null, decisionError: message })
        if (outcomeUnknown(error) || error.status === 409) await reloadShown()
        return false
      }
    },
    // EP-RV-05 선택 반영. 반환: { ok: true, created, result? | verified? } | { ok: false, kind, message }
    //   kind: documentChanged(문서 version·현재 글이 바뀜 → 호출부가 최신 글을 읽음) · productChanged · unknown(확인도 못 함) · failed
    async apply(expectedDocumentVersion, picked) {
      const shown = state.shown
      if (!shown || state.applying || state.deciding || !picked.length) return { ok: false, kind: 'busy' }
      const reviewId = shown.review.contentReviewId
      const ids = picked.map(s => s.contentReviewSuggestionId)
      set({ applying: { phase: 'sending', ids }, applyError: null })
      try {
        const result = await applySuggestions(reviewId, expectedDocumentVersion, picked.map(s => ({ contentReviewSuggestionId: s.contentReviewSuggestionId, expectedVersion: s.version })))
        set({ applying: null, appliedInto: result.revision.contentRevisionId })
        replaceSuggestions(result.suggestions)
        // 반영 뒤 검토의 파생값(isCurrentRevision)이 바뀌므로 다시 읽는다(실패해도 반영 결과는 그대로).
        reloadShown()
        return { ok: true, created: result.created, result }
      } catch (error) {
        const code = error?.error?.code
        if (outcomeUnknown(error)) {
          set({ applying: { phase: 'checking', ids } })
          const verified = await verifyApply(reviewId, ids)
          if (verified?.revisionId) {
            set({ applying: null, appliedInto: verified.revisionId })
            return { ok: true, created: false, verified }
          }
          const message = verified?.notApplied
            ? '반영 요청의 응답을 받지 못했어요. 서버의 검토 결과를 확인해 보니 고른 제안은 반영되지 않았어요. 다시 반영할 수 있어요.'
            : '반영 요청의 응답을 받지 못했고 서버의 검토 결과도 확인하지 못했어요. 같은 요청을 자동으로 다시 보내지 않았어요. 다시 누르면 같은 제안으로 요청하며, 이미 반영됐다면 서버가 그대로 돌려줘요.'
          set({ applying: null, applyError: { kind: 'unknown', message } })
          return { ok: false, kind: 'unknown', message }
        }
        let kind = 'failed'
        let message
        const resource = error.error?.details?.resourceType
        if (error.status === 409 && code === 'VERSION_CONFLICT' && resource === 'CONTENT_REVIEW_SUGGESTION') message = '다른 곳에서 제안의 결정이 먼저 바뀌어 반영하지 않았어요. 검토 내용을 다시 불러왔어요.'
        else if (error.status === 409 && (code === 'VERSION_CONFLICT' || code === 'CURRENT_REVISION_CHANGED')) {
          kind = 'documentChanged'
          message = '검토한 뒤 이 상품 소개글이 바뀌어 반영하지 않았어요. 지금 글로 다시 검토를 받아 주세요.'
        } else if (error.status === 409 && code === 'REVIEW_SOURCE_CHANGED') message = '검토한 뒤 상품·공방 정보가 바뀌어 반영하지 않았어요. 다시 검토를 받아 주세요.'
        else if (error.status === 409 && code === 'SUGGESTION_ALREADY_APPLIED') message = '이미 반영한 제안이 있어 반영하지 않았어요. 반영된 제안과 남은 제안을 다시 불러왔어요.'
        else if (error.status === 409 && code === 'WORK_PRODUCT_CHANGED') {
          kind = 'productChanged'
          message = '작업에 고른 상품이 이 소개글의 상품과 달라 반영하지 않았어요.'
        } else if (error.status === 422 && code === 'SUGGESTION_RANGE_INVALID') message = '제안이 원문과 맞지 않아 반영하지 못했어요.'
        else if (error.status === 422) message = '반영한 본문이 저장 조건에 맞지 않아 반영하지 못했어요. ' + error.message
        else if (error.status === 404) message = '이 검토나 제안을 서버에서 찾을 수 없어 반영하지 않았어요.'
        else message = '제안을 반영하지 못했어요. ' + error.message
        set({ applying: null, applyError: { kind, message } })
        if (error.status === 409) await reloadShown()
        return { ok: false, kind, message }
      }
    },
    clearApplyError() { if (state.applyError) set({ applyError: null }) },
  }
}

const idle = { documentId: null, subscribe: () => () => {}, getSnapshot: () => idleState, resume() {}, loadFor: () => Promise.resolve(),
  start: () => Promise.resolve({ ok: false }), retrySame: () => Promise.resolve({ ok: false }), dropAcceptance() {}, cancel: () => Promise.resolve(false),
  retryRefresh: () => Promise.resolve(), dismiss() {}, showDialog() {}, acknowledge() {}, reloadShown: () => Promise.resolve(null), open: () => Promise.resolve(null),
  loadHistory: () => Promise.resolve(), decide: () => Promise.resolve(false), apply: () => Promise.resolve({ ok: false, kind: 'busy' }), clearApplyError() {} }

// 문서 하나의 AI 검토 상태. 탭 안에서 문서마다 하나만 만들어 화면을 옮겨 다녀도 같은 작업을 두 번 조회하지 않는다.
export function useDocumentReview(documentId, productId) {
  const session = useSession()
  let controller = idle
  if (documentId && productId) {
    const { controllers } = groupFor(session)
    controller = controllers.get(documentId)
    if (!controller) {
      controller = createReview(session, documentId, productId)
      controllers.set(documentId, controller)
    }
  }
  const state = useSyncExternalStore(controller.subscribe, controller.getSnapshot)
  useEffect(() => controller.resume(), [controller])
  return { controller, state }
}
