import { useEffect, useRef, useState } from 'react'
import { invalidResponse, outcomeUnknown } from '../services/api/client'
import { readOnlyRevisionSources } from '../services/api/productDescriptions'
import { useSession } from './authState.js'
import { detailAfterSave, documentFieldErrors, documentFieldKeys, documentFields, sameDocumentFields } from './workDocumentModel'
import { readDocumentRecovery, writeDocumentRecovery } from './workDocumentRecovery'

// 제작 4·5단계 상품 소개글의 편집·확인·확정 상태(DESIGN.md ‘제작 4~7단계 상품 소개글’, API.md B13.4 EP-WR-03·07·08·09·10).
// base: 화면이 기준으로 삼는 서버 저장본 { detail: DocumentDetail, fields: { title, body } }. form: 화면의 입력(저장 전일 수 있음).
// 제작 준비 정보(작업 0~3단계)의 편집 상태와 따로 두며, 저장 완료는 서버 응답(또는 재조회)으로만 표시한다.
// inputBase: 지금 화면의 미저장 입력을 시작한 문서 version. 보통 기준 저장본의 version과 같고, 서버 글이 바뀌었는데
// 입력을 ‘이전 본문’ 자리로 옮기지 못했을 때(그 자리에 이미 다른 이전 본문이 있음)만 더 오래된 version으로 남는다(behind).
// 이전 본문 자리는 하나다(workDocumentRecovery.js 구조 그대로). 어떤 경우에도 그 자리의 입력을 다른 입력으로 덮어 지우지 않는다.

// 다시 저장하기로 풀리지 않는 멈춤: 충돌(최신 본문 불러오기), 문서 없음, 반영 여부 미확인(다시 확인하기), 상품 변경,
// AI 초안 생성 뒤 서버 글이 화면 기준보다 새로운데 편집 칸에 넣을 수 없음(generated: 최신 본문 불러오기)
export const documentStopKinds = ['conflict', 'missing', 'unverified', 'productChanged', 'generated']

const blank = { base: null, form: null, recovered: null, stale: null, issue: null, inputBase: null }
const pick = (fields) => ({ title: fields.title, body: fields.body })
const versionOf = (detail) => detail.document.version

// 이 탭의 임시 보관 입력은 같은 문서 version에서 시작한 것만 다시 채우고, 그 뒤 version이 바뀌었으면 '이전 입력'으로 둔다.
// 이전 입력 자리에 이미 다른 입력이 있으면 둘 중 하나를 버리지 않고, 이어 쓰던 입력을 편집 칸에 채운 채 서버 글이 바뀌었다고 알린다(behind).
function bootDocument(storage, detail, workTitle) {
  const base = { detail, fields: documentFields(detail, workTitle) }
  const version = versionOf(detail)
  const recovery = readDocumentRecovery(storage, detail.document.contentDocumentId)
  if (recovery.kind !== 'entry') return { base, form: base.fields, recovered: null, stale: null, issue: recovery.kind === 'none' ? null : recovery.kind, inputBase: version }
  let { input, stale } = recovery
  if (input && input.baseVersion !== version && (!stale || sameDocumentFields(stale.fields, input.fields))) {
    stale = input
    input = null
  }
  if (input && sameDocumentFields(input.fields, base.fields)) input = null
  if (stale && sameDocumentFields(stale.fields, base.fields)) stale = null
  return { base, form: input ? pick(input.fields) : base.fields, recovered: input?.at ?? null, stale, issue: null, inputBase: input ? input.baseVersion : version }
}

function unknownReason(error) {
  if (error?.kind === 'http') return '서버 오류로 본문 저장 결과를 받지 못했어요.'
  if (error?.kind === 'invalid') return '서버 응답의 형식을 확인할 수 없어 본문이 저장됐는지 알 수 없어요.'
  return error?.message || '서버 응답을 받지 못했어요.'
}

function confirmUnknownReason(error) {
  if (error?.kind === 'http') return `서버 오류로 확정 결과를 받지 못했어요 (HTTP ${error.status}).`
  if (error?.kind === 'invalid') return '서버 응답의 형식을 확인할 수 없어 확정됐는지 알 수 없어요.'
  return error?.message || '서버 응답을 받지 못했어요.'
}

// 4→5 ‘내용 확인하기’에서 본문이 비었을 때(원본 focusNextProject 4단계 문구)
export const emptyBodyMessage = '직접 본문을 작성하거나 초안을 받아주세요.'

// 5단계 확인 대상이 지금 화면 기준 문서의 현재 글과 같은지(같은 문서·같은 version·같은 현재 버전). 다르면 그 확인은 무효다.
export const reviewMatches = (review, detail) => !!review && !!detail && review.documentId === detail.document.contentDocumentId &&
  review.version === detail.document.version && review.revisionId === detail.document.currentRevisionId

function selectUnknownReason(error) {
  if (error?.kind === 'http') return `서버 오류로 초안 선택 결과를 받지 못했어요 (HTTP ${error.status}).`
  if (error?.kind === 'invalid') return '서버 응답의 형식을 확인할 수 없어 초안을 골랐는지 알 수 없어요.'
  return error?.message || '서버 응답을 받지 못했어요.'
}

// 생성 결과의 현재 글이 그 작업의 AI 초안인지(다른 작업·직접 수정본·검토 반영본이 아님)
const draftOf = (revision, jobId) => revision?.sourceType === 'AI_GENERATED' && revision.aiJobId === jobId

// 미리보기(draftView)가 EP-WR-09로 고를 수 있는 AI 초안인지. ‘MANUAL_EDIT가 아니면 AI 초안’ 같은 부정 조건을 쓰지 않는다:
// W2의 REVIEW_APPLIED도 MANUAL_EDIT가 아니지만 AI 초안이 아니며 서버도 422로 거절한다(B14.9). 작업 ID로 연 AI 초안이고
// 받은 버전이 그 작업의 AI_GENERATED일 때만 true다.
const selectableDraft = (view) => view?.jobId != null && view.expectedType === 'AI_GENERATED' && draftOf(view.revision, view.jobId)

export function useWorkDocumentEditor(initialDetail, workTitle) {
  const { storage, api: { confirmDocumentRevision, getDocumentDetail, getDocumentRevision, saveDocumentRevision, selectGeneratedRevision } } = useSession()
  const [boot] = useState(() => initialDetail ? bootDocument(storage, initialDetail, workTitle) : blank)
  const [base, setBase] = useState(boot.base)
  const [form, setForm] = useState(boot.form)
  const [recovered, setRecovered] = useState(boot.recovered)
  const [stale, setStale] = useState(boot.stale)
  const [issue, setIssue] = useState(boot.issue)
  const [inputBase, setInputBase] = useState(boot.inputBase)
  // 'save'(저장 중) | 'check'(서버의 현재 글 확인 중) | 'select'(이력의 AI 초안을 현재 글로 고르는 중) | null
  const [saving, setSaving] = useState(null)
  const [error, setError] = useState(null)
  const [readError, setReadError] = useState('')
  const [fieldErrors, setFieldErrors] = useState({})
  // AI 초안 작업의 결과 안내 { kind, jobId, revisionId, revisionNo?, sourceChanged, moved? }
  //   applied(편집 칸에 채움) · kept(현재 글이 됐지만 편집 칸의 입력을 옮길 자리가 없어 그대로 둠) · history(기록에만 남음)
  //   · waiting(다른 멈춤이 먼저라 반영을 미룸) · unknown(재조회 실패) · invalid(결과의 문서·버전·작업 관계가 맞지 않음)
  const [generated, setGeneratedState] = useState(null)
  // 이력 초안·버전 보기와 고르기(EP-WR-07·09) { jobId, revisionId, origin: notice|history, phase: loading|ready|failed, revision, message, outcome }
  const [draftView, setDraftView] = useState(null)
  // 5단계 확인 대상: 사용자가 실제로 본 버전 { documentId, version, revisionId, revision, product, at }. 확정 요청은 이 값만 보낸다.
  // 화면 기준 문서가 그 뒤 바뀌면(다른 탭·AI 작업) 자동으로 새 글로 바꾸지 않고 reviewMatches로 무효를 알린다.
  const [review, setReviewState] = useState(null)
  // 확정 결과 안내 { kind: unknown|notConfirmed|failed|stopped|changed|confirmedThenChanged, code?, message?, revisionNo?, reloaded? }
  const [confirmIssue, setConfirmIssueState] = useState(null)
  // AI 검토 제안 반영(EP-RV-05) 뒤 확인 대상을 다시 고정하는 상태 { phase: refixing|done|failed, revisionId, revisionNo, count, ranges }(RU-01).
  // refixing·failed 동안 확인 대상은 무효이고 확정 요청을 보내지 않는다. done이면 새 현재 글(반영 버전)이 확인 대상이다.
  const [reviewApplied, setReviewApplied] = useState(null)
  // 버전 기록(EP-WR-06)을 다시 읽어야 할 때마다 오른다: 기준 저장본이 바뀌거나 AI 작업 결과를 받음(같은 version이어도 이력에 초안이 더해질 수 있음)
  const [revisionsTick, setRevisionsTick] = useState(0)
  // 비동기 저장이 끝난 뒤에도 최신 값을 쓰기 위한 사본(이벤트 처리에서만 읽고 쓴다)
  const baseRef = useRef(boot.base)
  const formRef = useRef(boot.form)
  const staleRef = useRef(boot.stale)
  const inputBaseRef = useRef(boot.inputBase)
  const errorRef = useRef(null)
  const savingRef = useRef(false)
  const draftViewRef = useRef(null)
  const reviewRef = useRef(null)
  const confirmIssueRef = useRef(null)
  const generatedRef = useRef(null)
  const viewSeq = useRef(0)
  // 저장 중에 도착한 생성 결과. 저장이 끝난 뒤(기준 저장본이 정해진 뒤) 처리한다.
  const deferredRef = useRef(null)
  // 반영 여부를 모르는 마지막 전송. '저장됐는지 다시 확인하기'가 같은 요청을 다시 보내지 않고 재조회로 확인할 때 쓴다.
  const pendingRef = useRef(null)
  const lockRef = useRef(boot.issue === 'unreadable')
  const mounted = useRef(false)
  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

  const isDirty = () => !!baseRef.current && !sameDocumentFields(formRef.current, baseRef.current.fields)
  function applyBase(next) { baseRef.current = next; setBase(next); setRevisionsTick(t => t + 1) }
  function applyForm(next) { formRef.current = next; setForm(next) }
  function applyStale(next) { staleRef.current = next; setStale(next) }
  function applyError(next) { errorRef.current = next; setError(next) }
  function applyInputBase(next) { inputBaseRef.current = next; setInputBase(next) }
  function applyDraftView(next) { draftViewRef.current = next; setDraftView(next) }
  function applyReview(next) { reviewRef.current = next; setReviewState(next) }
  function setConfirmIssue(next) { confirmIssueRef.current = next; setConfirmIssueState(next) }
  function setGenerated(next) {
    const value = typeof next === 'function' ? next(generatedRef.current) : next
    generatedRef.current = value
    setGeneratedState(value)
  }

  // 화면의 입력이 기준 저장본과 다르면 이 탭에 임시 보관하고, 같으면 지운다(보류 중인 이전 입력은 남긴다). 실패는 화면에 알린다.
  // 보관하는 baseVersion은 입력을 시작한 version이다(서버 글이 그 뒤 바뀌었으면 새로고침 뒤에도 그대로 알 수 있게).
  function keepRecovery(nextForm = formRef.current, b = baseRef.current) {
    if (lockRef.current || !b) return
    const input = sameDocumentFields(nextForm, b.fields) ? null : { baseVersion: inputBaseRef.current ?? versionOf(b.detail), fields: pick(nextForm), at: new Date().toISOString() }
    setIssue(writeDocumentRecovery(storage, b.detail.document.contentDocumentId, { input, stale: staleRef.current }))
  }

  function bootInto(detail, title) {
    const next = detail ? bootDocument(storage, detail, title) : blank
    applyBase(next.base)
    applyForm(next.form)
    applyStale(next.stale)
    applyInputBase(next.inputBase)
    setRecovered(next.recovered)
    setIssue(next.issue)
    setGenerated(null)
    applyDraftView(null)
    applyReview(null)
    setReviewApplied(null)
    setConfirmIssue(null)
    lockRef.current = next.issue === 'unreadable'
  }

  // 기준 저장본을 서버의 새 저장본으로 바꾼다. 화면에서 고친 내용은 버리지 않는다:
  // - 이전 본문 자리가 비어 있으면(또는 같은 입력이면) 그 자리로 옮기고 편집 칸은 새 저장본으로 채운다 → 'moved'
  // - 그 자리에 다른 입력이 있으면 어느 것도 지우지 않도록 입력을 편집 칸에 그대로 둔다(입력 시작 version은 그대로) → 'kept'
  // - 고친 내용이 없으면 편집 칸을 새 저장본으로 채운다 → 'clean'
  function replaceBase(detail, title) {
    const b = baseRef.current
    const next = { detail, fields: documentFields(detail, title) }
    let result = 'clean'
    if (b && isDirty() && !sameDocumentFields(formRef.current, next.fields)) {
      const previous = staleRef.current
      if (previous && !sameDocumentFields(previous.fields, formRef.current)) result = 'kept'
      else {
        applyStale({ baseVersion: inputBaseRef.current ?? versionOf(b.detail), fields: pick(formRef.current), at: new Date().toISOString() })
        result = 'moved'
      }
    }
    applyBase(next)
    if (result !== 'kept') {
      applyForm(next.fields)
      applyInputBase(versionOf(detail))
      setRecovered(null)
    }
    if (staleRef.current && sameDocumentFields(staleRef.current.fields, next.fields)) applyStale(null)
    keepRecovery(formRef.current, next)
    return result
  }

  function clearOutcome() {
    applyError(null)
    setReadError('')
    setFieldErrors({})
    pendingRef.current = null
  }

  // 서버가 돌려준 문서를 화면 기준으로 삼는다(3→4 진입의 EP-WR-12, 작업 다시 불러오기의 EP-WR-13). null이면 문서 단계가 아니다.
  // 같은 문서·같은 version이면 입력을 그대로 두고(상품 일치 여부만 새로), version이 바뀌었으면 입력을 '이전 입력'으로 옮긴다.
  // 같은 문서인데 화면 기준보다 오래된 version이면(요청을 보낸 뒤 AI 초안 반영 등으로 화면 기준이 먼저 새로워짐) 늦게 온 응답이므로 무시한다.
  function adopt(detail, title) {
    const b = baseRef.current
    if (!detail || !b || b.detail.document.contentDocumentId !== detail.document.contentDocumentId) {
      clearOutcome()
      return bootInto(detail, title)
    }
    if (BigInt(versionOf(detail)) < BigInt(versionOf(b.detail))) return
    const dirty = isDirty()
    clearOutcome()
    if (versionOf(b.detail) !== versionOf(detail)) return replaceBase(detail, title)
    const fields = dirty ? b.fields : documentFields(detail, title)
    applyBase({ detail, fields })
    if (!dirty) applyForm(fields)
  }

  function setField(key, value) {
    if (!baseRef.current) return
    // 깨끗한 편집 칸에서 처음 고치기 시작하면 그 입력은 지금 기준 저장본에서 시작한 것이다.
    if (!isDirty()) applyInputBase(versionOf(baseRef.current.detail))
    const next = { ...formRef.current, [key]: value }
    applyForm(next)
    keepRecovery(next)
    setFieldErrors(prev => {
      if (!prev[key]) return prev
      const rest = { ...prev }
      delete rest[key]
      return rest
    })
  }

  // 반영 여부를 모르는 실패 뒤: 같은 요청을 다시 보내지 않고 EP-WR-03으로 서버의 현재 글을 읽어, 보낸 제목·본문과 모두 같으면 저장된 것으로 본다.
  async function verify(b, sent, reason) {
    let latest
    try {
      latest = await getDocumentDetail(b.detail.document.contentDocumentId)
    } catch (err) {
      if (err?.kind === 'http' && err.status === 404) return { error: { kind: 'missing' } }
      return { error: { kind: 'unverified', message: reason }, pending: { base: b, sent, reason } }
    }
    const current = latest.currentRevision
    if (current && current.title === sent.title && current.body === sent.body) return { detail: latest }
    if (versionOf(latest) !== versionOf(b.detail)) return { error: { kind: 'conflict' } }
    return { error: { kind: 'notSaved', message: reason } }
  }

  async function failureOf(err, b, sent) {
    if (err?.kind === 'http' && err.status < 500) {
      const code = err.error?.code
      if (err.status === 409 && code === 'WORK_PRODUCT_CHANGED') return { error: { kind: 'productChanged', documentProductId: err.error.details?.documentProductId ?? b.detail.document.productId } }
      if (err.status === 409) return { error: { kind: 'conflict' } }
      if (err.status === 404) return { error: { kind: 'missing' } }
      if (err.status === 422) {
        const fields = {}
        for (const f of err.error.fieldErrors ?? []) if (documentFieldKeys.includes(f.field)) fields[f.field] = f.message
        return { error: { kind: 'invalid', message: err.message }, fieldErrors: fields }
      }
      return { error: { kind: 'failed', message: err.message } }
    }
    return verify(b, sent, unknownReason(err))
  }

  // 성공이면 기준 저장본을 바꾸고, 보낸 뒤에 고친 칸은 미저장 입력으로 남긴다(늦게 온 응답이 새 입력을 덮지 않음).
  function settle(outcome, b, sent) {
    if (outcome.detail) {
      clearOutcome()
      const next = { detail: outcome.detail, fields: documentFields(outcome.detail, b.fields.title) }
      applyBase(next)
      applyInputBase(versionOf(outcome.detail))
      setRecovered(null)
      const now = { ...formRef.current }
      for (const key of documentFieldKeys) if (now[key] === sent[key]) now[key] = next.fields[key]
      applyForm(now)
      keepRecovery(now, next)
      return { ok: true }
    }
    if (outcome.fieldErrors) setFieldErrors(outcome.fieldErrors)
    applyError(outcome.error)
    pendingRef.current = outcome.pending ?? null
    const field = outcome.fieldErrors ? documentFieldKeys.find(k => outcome.fieldErrors[k]) : undefined
    return { ok: false, field, message: field && outcome.fieldErrors[field] }
  }

  async function run(mode, task) {
    savingRef.current = true
    setSaving(mode)
    setReadError('')
    const outcome = await task()
    savingRef.current = false
    if (!mounted.current) return null
    setSaving(null)
    // 저장 중에 도착한 생성 결과는 이 결과가 화면 기준에 반영된 뒤(호출부의 settle 다음) 처리한다.
    if (deferredRef.current) setTimeout(flushDeferred, 0)
    return outcome
  }

  // 지금 입력을 EP-WR-08로 저장한다. 반환: { ok: true }(저장했거나 저장할 변경이 없음) | { ok: false, field, message }(field: 먼저 고칠 칸).
  // 현재 글과 같으면 요청을 보내지 않는다. 저장 중 연속 호출은 무시한다.
  async function save() {
    const b = baseRef.current
    if (!b || savingRef.current || documentStopKinds.includes(errorRef.current?.kind)) return { ok: false }
    const sent = formRef.current
    if (sameDocumentFields(sent, b.fields)) return { ok: true }
    const errors = documentFieldErrors(sent)
    setFieldErrors(errors)
    const field = documentFieldKeys.find(k => errors[k])
    if (field) return { ok: false, field, message: errors[field] }
    applyError(null)
    const outcome = await run('save', async () => {
      try {
        const detail = detailAfterSave(b.detail, await saveDocumentRevision(b.detail.document.contentDocumentId, versionOf(b.detail), sent))
        if (!detail) throw invalidResponse(201)
        return { detail }
      } catch (err) {
        return failureOf(err, b, sent)
      }
    })
    return outcome ? settle(outcome, b, sent) : { ok: false }
  }

  // '저장됐는지 다시 확인하기': 반영 여부를 모르는 저장을 재조회로만 확인한다.
  async function recheck() {
    const pending = pendingRef.current
    if (!pending || savingRef.current) return { ok: false }
    const outcome = await run('check', () => verify(pending.base, pending.sent, pending.reason))
    return outcome ? settle(outcome, pending.base, pending.sent) : { ok: false }
  }

  // '최신 본문 불러오기'(EP-WR-03). 조회 실패는 문서 없음으로 보지 않고 아무것도 바꾸지 않는다.
  async function reload(title) {
    const b = baseRef.current
    if (!b || savingRef.current) return false
    const outcome = await run('check', async () => {
      try {
        return { detail: await getDocumentDetail(b.detail.document.contentDocumentId) }
      } catch (err) {
        return { err }
      }
    })
    if (!outcome) return false
    if (outcome.err) {
      if (outcome.err.kind === 'http' && outcome.err.status === 404) applyError({ kind: 'missing' })
      else setReadError(outcome.err.message)
      return false
    }
    takeLatest(outcome.detail, title)
    return true
  }

  // 서버에서 다시 읽은 최신 문서를 화면 기준으로 삼는다(최신 본문 불러오기, 확인·확정 중 서버 글이 바뀐 경우). 고친 입력은 replaceBase 규칙대로 보존한다.
  function takeLatest(detail, title) {
    clearOutcome()
    const result = replaceBase(detail, title)
    // 결과를 아직 반영하지 못한 AI 초안 안내는 방금 읽은(작업이 끝난 뒤의) 서버 글로 다시 판정한다.
    const g = generatedRef.current
    const current = detail.currentRevision
    if (g && ['unknown', 'waiting', 'history'].includes(g.kind)) {
      if (detail.document.currentRevisionId === g.revisionId && draftOf(current, g.jobId)) {
        setGenerated({ ...g, kind: result === 'kept' ? 'kept' : 'applied', reason: 'reload', moved: result === 'moved', revisionNo: current.revisionNo, sourceChanged: current.sourceChanged === true })
      } else setGenerated({ ...g, kind: 'history' })
    } else if (result === 'kept') setGenerated({ kind: 'kept', reason: 'reload', revisionNo: current?.revisionNo ?? null })
    return result
  }

  function discardRecovered() {
    const b = baseRef.current
    if (!b) return
    applyForm(b.fields)
    applyInputBase(versionOf(b.detail))
    setRecovered(null)
    setFieldErrors({})
    keepRecovery(b.fields)
  }

  // ‘이전 본문으로 바꾸기’. 지금 편집 칸에도 미저장 입력이 있으면 지우지 않고 이전 본문 자리와 서로 바꾼다.
  function applyStaleInput() {
    const previous = staleRef.current
    const b = baseRef.current
    if (!previous || !b) return
    const current = isDirty() && !sameDocumentFields(formRef.current, previous.fields)
      ? { baseVersion: inputBaseRef.current ?? versionOf(b.detail), fields: pick(formRef.current), at: new Date().toISOString() } : null
    applyStale(current)
    const fields = pick(previous.fields)
    applyForm(fields)
    applyInputBase(versionOf(b.detail))
    setRecovered(previous.at)
    setFieldErrors({})
    keepRecovery(fields)
  }

  function discardStale() {
    applyStale(null)
    keepRecovery()
  }

  // 서버 글이 바뀐 뒤에도 편집 칸에 남겨 둔 입력(behind)을 이전 본문 자리로 옮기고 편집 칸을 서버의 현재 글로 채운다.
  // 이전 본문 자리가 비어 있을 때만 한다(아니면 둘 중 하나를 잃는다).
  function showServerText() {
    const b = baseRef.current
    if (!b || staleRef.current || !isDirty()) return false
    applyStale({ baseVersion: inputBaseRef.current ?? versionOf(b.detail), fields: pick(formRef.current), at: new Date().toISOString() })
    applyForm(b.fields)
    applyInputBase(versionOf(b.detail))
    setRecovered(null)
    setFieldErrors({})
    keepRecovery(b.fields)
    setGenerated(g => g?.kind === 'kept' ? { ...g, kind: 'applied', moved: true } : g)
    return true
  }

  // 초안 받기 접수가 서버 거절로 알려준 멈춤(충돌·문서 없음·상품 변경). 입력은 그대로 둔다.
  function hold(next) {
    if (baseRef.current) applyError(next)
  }

  // AI 초안 작업이 성공한 뒤 EP-WR-03으로 다시 읽은 문서(outcome.latest, 재조회 실패면 null)를 화면 기준과 비교해 반영한다(B13.6).
  // 새 초안이 현재 글인지는 결과 버전 ID와 currentRevisionId로만 판단한다(revisionNo가 가장 크다고 현재 글로 보지 않는다).
  // - 현재 글이 됐고 다시 읽은 문서가 화면 기준보다 새로우면: 기준 저장본을 바꾸고 편집 칸을 채운다. 고친 입력은 이전 본문으로(자리가 없으면 편집 칸에 그대로).
  //   서버가 이미 저장한 버전이므로 EP-WR-08을 보내지 않는다(같은 글을 MANUAL_EDIT로 복제하지 않음).
  // - 현재 글이 아니면: 기록에만 남은 초안으로 안내한다. 다시 읽은 문서가 다른 이유로 새로우면(다른 탭의 저장 등) 그 글을 편집 칸에 자동으로 넣지 않고
  //   오래된 version으로 저장하지 않도록 멈춘다(최신 본문 불러오기).
  // - 다시 읽은 문서가 화면 기준보다 오래됐으면(그 사이 이 화면이 저장함) 화면 기준으로 판단한다. 같은 결과를 여러 번 받아도 반복해서 옮기지 않는다.
  // acknowledge: 처리를 끝내 같은 결과를 다시 받지 않아도 될 때 부른다(기록에만 남은 초안은 사용자가 닫거나 고를 때까지 남긴다).
  function applyGenerated(outcome, acknowledge = () => {}) {
    const b = baseRef.current
    if (!b || !outcome || outcome.documentId !== b.detail.document.contentDocumentId) return
    if (savingRef.current) {
      deferredRef.current = { outcome, acknowledge }
      return
    }
    // 결과가 현재 글이 되지 않아도 이력에 초안이 더해졌으므로 버전 기록을 다시 읽는다(문서 version이 그대로일 수 있음).
    setRevisionsTick(t => t + 1)
    const { jobId, revisionId, latest } = outcome
    const notice = { jobId, revisionId, sourceChanged: outcome.sourceChanged === true }
    const kind = errorRef.current?.kind
    const otherStop = documentStopKinds.includes(kind) && kind !== 'generated'
    const baseCurrent = b.detail.document.currentRevisionId
    const releaseHold = () => { if (kind === 'generated') applyError(null) }
    const already = () => {
      if (!draftOf(b.detail.currentRevision, jobId)) return invalid()
      releaseHold()
      setGenerated(g => g?.jobId === jobId && ['applied', 'kept'].includes(g.kind) ? g : null)
      acknowledge()
    }
    const history = () => {
      releaseHold()
      setGenerated({ kind: 'history', ...notice })
    }
    function invalid() {
      setGenerated({ kind: 'invalid', ...notice })
      acknowledge()
    }
    if (!latest) {
      if (baseCurrent === revisionId) return already()
      if (!otherStop) applyError({ kind: 'generated', current: null })
      return setGenerated({ kind: 'unknown', ...notice })
    }
    if (latest.document.contentDocumentId !== b.detail.document.contentDocumentId) return invalid()
    const draftCurrent = latest.document.currentRevisionId === revisionId
    if (draftCurrent && !draftOf(latest.currentRevision, jobId)) return invalid()
    const latestVersion = BigInt(versionOf(latest))
    const baseVersion = BigInt(versionOf(b.detail))
    if (latestVersion < baseVersion) return baseCurrent === revisionId ? already() : history()
    if (latestVersion === baseVersion) {
      if (draftCurrent !== (baseCurrent === revisionId) || latest.document.currentRevisionId !== baseCurrent ||
        latest.document.confirmedRevisionId !== b.detail.document.confirmedRevisionId) return invalid()
      // 같은 version이면 포인터·글은 같다. 이력에 초안이 더해졌을 수 있으니 무시하지 않고, 파생값(상품 일치 여부 등)만 새 문서로 바꾼다(입력은 그대로).
      applyBase({ detail: latest, fields: b.fields })
      return draftCurrent ? already() : history()
    }
    if (otherStop) return setGenerated({ kind: draftCurrent ? 'waiting' : 'history', ...notice })
    if (!draftCurrent) {
      applyError({ kind: 'generated', current: false })
      return setGenerated({ kind: 'history', ...notice })
    }
    clearOutcome()
    const result = replaceBase(latest, b.fields.title)
    setGenerated({ kind: result === 'kept' ? 'kept' : 'applied', reason: 'generated', moved: result === 'moved', ...notice,
      revisionNo: latest.currentRevision.revisionNo, sourceChanged: latest.currentRevision.sourceChanged === true })
    acknowledge()
  }

  function flushDeferred() {
    const deferred = deferredRef.current
    if (!deferred || savingRef.current || !mounted.current) return
    deferredRef.current = null
    applyGenerated(deferred.outcome, deferred.acknowledge)
  }

  // 결과 안내를 닫는다(기록에만 남은 초안은 서버 버전 기록에 그대로 있다).
  function dismissGenerated() {
    setGenerated(null)
  }

  // ‘초안 보기’·버전 기록의 ‘내용 보기’(EP-WR-07). 미리보기는 읽기만 하며 문서 포인터·편집 칸·문서 version을 바꾸지 않는다.
  // jobId가 있으면(AI 초안) 응답이 그 작업의 AI 초안일 때만 보인다. jobId가 null이면 버전 기록에서 읽기 전용으로 여는 버전이며,
  // 목록에서 본 출처(sourceType: MANUAL_EDIT 또는 W2의 REVIEW_APPLIED)와 응답의 출처가 같을 때만 보인다(소속은 API가 확인).
  // REVIEW_APPLIED는 aiJobId가 null이라 jobId로 AI 초안과 구분된다. 출처 일치를 요구하는 이유: 목록과 다른 종류가 오면 화면이 그 버전을
  // 잘못 설명하게 되므로(예: 검토 반영본을 직접 작성본으로) 보여주지 않고 다시 불러오게 한다.
  // origin: 'notice'(AI 작업 결과 안내에서) | 'history'(버전 기록에서)
  // sourceType: jobId가 null일 때 목록에서 확인한 출처. 생략하면 이전 호출과 같이 MANUAL_EDIT로 본다. 읽기 전용 출처가 아니면 요청하지 않는다.
  async function openDraft(jobId, revisionId, origin = 'notice', sourceType = 'MANUAL_EDIT') {
    const b = baseRef.current
    if (!b) return
    const expectedType = jobId === null ? sourceType : 'AI_GENERATED'
    if (jobId === null && !readOnlyRevisionSources.includes(expectedType)) return
    const documentId = b.detail.document.contentDocumentId
    const token = ++viewSeq.current
    const view = { jobId, revisionId, documentId, origin, expectedType, phase: 'loading', revision: null, message: '', outcome: null }
    applyDraftView(view)
    let next
    try {
      const revision = await getDocumentRevision(documentId, revisionId)
      const fits = jobId === null ? revision.sourceType === expectedType : draftOf(revision, jobId)
      next = fits ? { ...view, phase: 'ready', revision }
        : { ...view, phase: 'failed', message: jobId === null ? '서버가 돌려준 버전의 종류가 버전 기록과 달라 보여드리지 않았어요. 버전 기록을 다시 불러와 주세요.'
          : '서버가 돌려준 버전이 이 초안 작업의 결과가 아니라 보여드리지 않았어요.' }
    } catch (err) {
      const what = jobId === null ? '이 버전을' : '이 초안을'
      next = { ...view, phase: 'failed', message: err?.kind === 'http' && err.status === 404 ? what + ' 서버의 버전 기록에서 찾을 수 없어요.'
        : (err?.message || what + ' 불러오지 못했어요.') + ' 다시 불러올 수 있어요.' }
    }
    if (!mounted.current || token !== viewSeq.current || baseRef.current?.detail.document.contentDocumentId !== documentId) return
    applyDraftView(next)
  }

  function closeDraft() {
    viewSeq.current++
    applyDraftView(null)
  }

  // EP-WR-09 실패를 나눈다. 반영 여부를 모르는 실패는 다시 보내지 않고 EP-WR-03으로 현재 글이 그 초안인지 확인한다.
  async function verifySelect(b, revisionId, reason) {
    let latest
    try {
      latest = await getDocumentDetail(b.detail.document.contentDocumentId)
    } catch (err) {
      if (err?.kind === 'http' && err.status === 404) return { stop: { kind: 'missing' }, message: '이 상품 소개글 문서를 서버에서 찾을 수 없어요.' }
      return { unknown: reason }
    }
    if (latest.document.currentRevisionId === revisionId) return { detail: latest }
    if (versionOf(latest) !== versionOf(b.detail)) return { stop: { kind: 'conflict' }, message: '다른 곳에서 이 상품 소개글이 먼저 바뀌어 초안을 고르지 않았어요.' }
    return { message: reason + ' 서버의 현재 글을 확인해 보니 이 초안은 고르지 않았어요. 다시 고를 수 있어요.' }
  }

  async function selectFailure(err, b, revisionId) {
    if (err?.kind === 'http' && err.status < 500) {
      const code = err.error?.code
      if (err.status === 409 && code === 'WORK_PRODUCT_CHANGED') return { stop: { kind: 'productChanged', documentProductId: err.error.details?.documentProductId ?? b.detail.document.productId },
        message: '작업에 고른 상품이 이 소개글의 상품과 달라 초안을 고르지 않았어요.' }
      if (err.status === 409) return { stop: { kind: 'conflict' }, message: '다른 곳에서 이 상품 소개글이 먼저 바뀌어 초안을 고르지 않았어요. 최신 본문을 불러온 뒤 다시 골라 주세요.' }
      if (err.status === 404) return { message: '이 초안을 서버의 버전 기록에서 찾을 수 없어 고르지 않았어요.' }
      if (err.status === 422 && code === 'REVISION_NOT_AI_GENERATED') return { message: '이 버전은 AI 초안이 아니라 고를 수 없어요.' }
      return { message: '초안을 고르지 못했어요. ' + err.message }
    }
    if (!outcomeUnknown(err)) return { message: '초안을 고르지 못했어요. ' + (err?.message ?? '') }
    return verifySelect(b, revisionId, selectUnknownReason(err))
  }

  // ‘이 초안 쓰기’(EP-WR-09). 화면이 기준으로 삼는 문서 version으로 보낸다(버전 ID와 섞지 않는다).
  // mode: 'save'(고친 본문을 EP-WR-08로 먼저 저장하고, 저장 응답의 최신 version으로 고른다) | 'keep'(고친 본문은 이전 본문으로 남긴다) | 'plain'(미저장 입력 없음)
  // recheck: 반영 여부를 모르는 선택을 같은 요청 없이 EP-WR-03으로만 확인한다.
  // 성공하면 새 버전을 만들지 않은 DocumentDetail을 기준으로 삼는다(확정 포인터는 그대로여야 한다). 실패하면 편집 칸·기준 저장본을 바꾸지 않는다.
  // 고를 수 있는 것은 AI_GENERATED 초안뿐이다. 화면 버튼이 숨겨져도 이 계층에서 한 번 더 막아, 직접 작성본·검토 반영본(REVIEW_APPLIED)으로는
  // 먼저 저장(EP-WR-08)하거나 EP-WR-09를 보내는 일이 없게 한다(요청 전 차단, 편집 칸·기준 저장본 불변).
  async function selectDraft(mode = 'plain', title) {
    const view = draftViewRef.current
    if (!view || view.phase !== 'ready' || savingRef.current || documentStopKinds.includes(errorRef.current?.kind)) return false
    if (!selectableDraft(view)) return false
    const revisionId = view.revisionId
    const update = (patch) => {
      if (mounted.current && draftViewRef.current?.revisionId === revisionId) applyDraftView({ ...draftViewRef.current, ...patch })
    }
    if (isDirty()) {
      if (mode === 'save') {
        const saved = await save()
        if (!mounted.current) return false
        if (!saved.ok) {
          update({ outcome: { message: saved.field ? '고친 ' + (saved.field === 'title' ? '제목' : '본문') + '을 저장할 수 없어 초안을 고르지 않았어요. ' + (saved.message ?? '')
            : '고친 본문을 저장하지 못해 초안을 고르지 않았어요. 본문 단계의 안내를 확인해 주세요.' } })
          return false
        }
        if (isDirty() || documentStopKinds.includes(errorRef.current?.kind)) return false
      } else if (mode !== 'keep' || (staleRef.current && !sameDocumentFields(staleRef.current.fields, formRef.current))) return false
    }
    const b = baseRef.current
    if (b.detail.document.currentRevisionId === revisionId) {
      closeDraft()
      return true
    }
    update({ outcome: null })
    const outcome = await run('select', async () => {
      try {
        const detail = await selectGeneratedRevision(b.detail.document.contentDocumentId, versionOf(b.detail), revisionId)
        if (detail.document.confirmedRevisionId !== b.detail.document.confirmedRevisionId) throw invalidResponse(200)
        return { detail }
      } catch (err) {
        return selectFailure(err, b, revisionId)
      }
    })
    return finishSelect(outcome, b, revisionId, title)
  }

  async function recheckSelect(title) {
    const view = draftViewRef.current
    const b = baseRef.current
    // 반영 여부 확인은 AI 초안 선택(EP-WR-09) 뒤에만 생긴다. 고를 수 없는 버전의 미리보기에서는 확인도 하지 않는다.
    if (!view?.outcome?.unknown || !b || savingRef.current || !selectableDraft(view)) return false
    const outcome = await run('select', () => verifySelect(b, view.revisionId, view.outcome.unknown))
    return finishSelect(outcome, b, view.revisionId, title)
  }

  function finishSelect(outcome, b, revisionId, title) {
    if (!outcome) return false
    if (outcome.detail) {
      clearOutcome()
      if (baseRef.current !== b) return false
      const result = replaceBase(outcome.detail, title ?? b.fields.title)
      const current = outcome.detail.currentRevision
      setGenerated({ kind: result === 'kept' ? 'kept' : 'applied', reason: 'selected', moved: result === 'moved', jobId: current.aiJobId, revisionId,
        revisionNo: current.revisionNo, sourceChanged: current.sourceChanged === true })
      closeDraft()
      return true
    }
    if (outcome.stop) applyError(outcome.stop)
    if (mounted.current && draftViewRef.current?.revisionId === revisionId) applyDraftView({ ...draftViewRef.current, outcome: { message: outcome.message ?? '', unknown: outcome.unknown ?? null } })
    return false
  }

  // 4→5 ‘내용 확인하기’. 칸 검사(빈 본문은 emptyBodyMessage) → 미저장 입력이 있으면 기존 저장 함수(EP-WR-08)로 저장 → EP-WR-03으로 서버의 최신 글 확인
  // → 사용자가 볼 현재 글을 확인 대상으로 고정한다. 현재 글과 입력이 같으면 저장하지 않는다(이미 저장된 AI 초안을 MANUAL_EDIT로 복제하지 않음).
  // readProduct(productId): 함께 보여줄 상품 정보를 서버에서 다시 읽는 함수(실패하면 진입하지 않는다).
  // 반환: { ok: true } | { ok: false, field?, message?, changed?, productChanged? }. changed: 서버 글이 바뀌어 최신 글을 편집 칸에 불러왔다(4단계에서 다시 보게 함).
  async function prepareReview(title, readProduct) {
    if (!baseRef.current || savingRef.current || documentStopKinds.includes(errorRef.current?.kind)) return { ok: false }
    applyReview(null)
    setReviewApplied(null)
    setConfirmIssue(null)
    const fields = formRef.current
    if (!fields.body.trim()) {
      setFieldErrors({ body: emptyBodyMessage })
      return { ok: false, field: 'body', message: emptyBodyMessage }
    }
    const errors = documentFieldErrors(fields)
    const field = documentFieldKeys.find(k => errors[k])
    if (field) {
      setFieldErrors(errors)
      return { ok: false, field, message: errors[field] }
    }
    if (isDirty()) {
      const saved = await save()
      if (!mounted.current) return { ok: false }
      if (!saved.ok) return saved
      // 저장하는 동안 고친 입력은 아직 서버에 없다. 그 입력이 빠진 글로 확인 화면을 열지 않는다.
      if (isDirty()) return { ok: false, message: '저장하는 동안 고친 내용이 있어 확인 화면으로 넘어가지 않았어요. 고친 내용까지 저장되도록 ‘내용 확인하기’를 다시 눌러 주세요.' }
    }
    if (documentStopKinds.includes(errorRef.current?.kind)) return { ok: false }
    const b = baseRef.current
    const documentId = b.detail.document.contentDocumentId
    const outcome = await run('check', async () => {
      const [read, product] = await Promise.allSettled([getDocumentDetail(documentId), readProduct(b.detail.document.productId)])
      return { read, product }
    })
    if (!outcome) return { ok: false }
    if (outcome.read.status === 'rejected') {
      const err = outcome.read.reason
      if (err?.kind === 'http' && err.status === 404) applyError({ kind: 'missing' })
      else setReadError(err?.message || '서버의 상품 소개글을 확인하지 못했어요.')
      return { ok: false }
    }
    const latest = outcome.read.value
    if (baseRef.current !== b || isDirty()) return { ok: false, message: '확인하는 동안 글이 바뀌어 확인 화면으로 넘어가지 않았어요. 지금 글을 보고 다시 눌러 주세요.' }
    if (versionOf(latest) !== versionOf(b.detail) || latest.document.currentRevisionId !== b.detail.document.currentRevisionId ||
      latest.document.confirmedRevisionId !== b.detail.document.confirmedRevisionId) {
      // 다른 탭·AI 작업으로 서버 글이 먼저 바뀌었다. 편집 칸은 저장본과 같으므로 최신 글로 바꾸고 4단계에서 다시 보게 한다(자동 확인 없음).
      takeLatest(latest, title)
      return { ok: false, changed: true }
    }
    applyBase({ detail: latest, fields: b.fields })
    if (!latest.document.productMatchesWork) return { ok: false, productChanged: true }
    const current = latest.currentRevision
    if (!current || current.title !== b.fields.title || current.body !== b.fields.body) {
      return { ok: false, message: '서버에 확인할 현재 글이 없어요. 본문을 저장한 뒤 다시 눌러 주세요.' }
    }
    if (outcome.product.status === 'rejected') {
      return { ok: false, message: '함께 보여드릴 상품 정보를 서버에서 다시 확인하지 못해 확인 화면을 열지 않았어요. ' + (outcome.product.reason?.message ?? '') }
    }
    applyReview({ documentId, version: versionOf(latest), revisionId: current.contentRevisionId, revision: current, product: outcome.product.value, at: new Date().toISOString() })
    return { ok: true }
  }

  // 5→4 ‘이전으로’. 확인 대상만 내려놓는다(요청 없음, 입력·서버 글 그대로).
  function clearReview() {
    applyReview(null)
    setReviewApplied(null)
    setConfirmIssue(null)
  }

  // AI 검토 제안 반영(EP-RV-05) 뒤(RU-01, API B14.13): 이전 확인 대상은 즉시 무효다. hint(반영 응답·확인 재조회로 만든 DocumentDetail)가 있으면
  // 기준 저장본을 먼저 그 문서로 바꾸고, EP-WR-03·D-ON-01을 다시 읽어 새 현재 글이 target.revisionId일 때만 확인 대상으로 다시 고정한다(저장 요청 없음).
  // 재조회 실패·그 사이 서버 글이 또 바뀜·상품 변경이면 확인 대상을 비우고(이전 대상으로 확정하지 않음) failed로 둔다. 자동 확정은 없다.
  // target: { revisionId, revisionNo, count, ranges }. 반환: { ok } (ok=false면 호출부가 4단계 안내를 보인다)
  async function refixAfterApply(target, hint, title, readProduct) {
    const b = baseRef.current
    if (!b) return { ok: false }
    const documentId = b.detail.document.contentDocumentId
    setConfirmIssue(null)
    setReviewApplied({ ...target, phase: 'refixing' })
    if (hint && hint.document.contentDocumentId === documentId && BigInt(versionOf(hint)) >= BigInt(versionOf(b.detail))) {
      clearOutcome()
      replaceBase(hint, title)
    }
    const outcome = await run('check', async () => {
      const [read, product] = await Promise.allSettled([getDocumentDetail(documentId), readProduct(b.detail.document.productId)])
      return { read, product }
    })
    if (!outcome) return { ok: false }
    const latest = outcome.read.status === 'fulfilled' ? outcome.read.value : null
    if (latest && BigInt(versionOf(latest)) >= BigInt(versionOf(baseRef.current.detail))) takeLatest(latest, title)
    const current = latest?.currentRevision
    if (!latest || latest.document.currentRevisionId !== target.revisionId || !current || !latest.document.productMatchesWork || outcome.product.status === 'rejected' ||
      versionOf(baseRef.current.detail) !== versionOf(latest)) {
      applyReview(null)
      setReviewApplied({ ...target, phase: 'failed' })
      return { ok: false }
    }
    applyReview({ documentId, version: versionOf(latest), revisionId: current.contentRevisionId, revision: current, product: outcome.product.value, at: new Date().toISOString() })
    setReviewApplied({ ...target, phase: 'done', revisionNo: current.revisionNo })
    return { ok: true }
  }

  // 반영 여부를 모르는 확정 뒤: 다시 보내지 않고 EP-WR-03으로 서버의 확정 포인터를 확인한다.
  // 확정 포인터와 현재 포인터가 모두 확인한 버전이고 confirmedAt이 있으면 확정된 것이다. 확정 포인터만 그 버전이면 확정 뒤 현재 글이 바뀐 것이다.
  async function verifyConfirm(r, reason) {
    let latest
    try {
      latest = await getDocumentDetail(r.documentId)
    } catch (err) {
      if (err?.kind === 'http' && err.status === 404) return { stop: { kind: 'missing' }, message: '이 상품 소개글 문서를 서버에서 찾을 수 없어요.' }
      return { unknown: reason }
    }
    const d = latest.document
    if (d.confirmedRevisionId === r.revisionId && latest.confirmedRevision?.confirmedAt) {
      return d.currentRevisionId === r.revisionId ? { detail: latest } : { confirmedThenChanged: latest }
    }
    if (versionOf(latest) === r.version) return { notConfirmed: reason + ' 서버의 상품 소개글을 확인해 보니 이 버전은 확정되지 않았어요. 다시 확정할 수 있어요.' }
    return { changed: 'VERSION_CONFLICT', latest }
  }

  async function confirmFailure(err, r) {
    if (err?.kind === 'http' && err.status < 500) {
      const code = err.error?.code
      if (err.status === 409 && code === 'WORK_PRODUCT_CHANGED') return { stop: { kind: 'productChanged', documentProductId: err.error.details?.documentProductId ?? baseRef.current?.detail.document.productId },
        message: '작업에 고른 상품이 이 소개글의 상품과 달라 확정하지 않았어요.' }
      if (err.status === 409) {
        // 거절 뒤 최신 글을 읽어 4단계에 보인다. 읽지 못하면 충돌 멈춤(최신 본문 불러오기)으로 둔다.
        const latest = await getDocumentDetail(r.documentId).catch(() => null)
        return { changed: code ?? 'VERSION_CONFLICT', latest }
      }
      if (err.status === 404) return { stop: { kind: 'missing' }, message: '이 상품 소개글 문서를 서버에서 찾을 수 없어 확정하지 않았어요.' }
      return { failed: '확정하지 못했어요. ' + err.message }
    }
    if (!outcomeUnknown(err)) return { failed: '확정하지 못했어요. ' + (err?.message ?? '') }
    return verifyConfirm(r, confirmUnknownReason(err))
  }

  // 반환: { ok: true } | { ok: false, back?: true }(back: 4단계로 돌아가 최신 글을 다시 보게 함)
  function finishConfirm(outcome, r, title) {
    if (!outcome) return { ok: false }
    if (outcome.detail) {
      takeLatest(outcome.detail, title)
      applyReview(null)
      setReviewApplied(null)
      setConfirmIssue(null)
      return { ok: true }
    }
    if (outcome.confirmedThenChanged) {
      takeLatest(outcome.confirmedThenChanged, title)
      applyReview(null)
      setConfirmIssue({ kind: 'confirmedThenChanged', revisionNo: r.revision.revisionNo })
      return { ok: false, back: true }
    }
    if (outcome.changed) {
      const reloaded = !!outcome.latest && outcome.latest.document.contentDocumentId === r.documentId
      if (reloaded) takeLatest(outcome.latest, title)
      else applyError({ kind: 'conflict' })
      applyReview(null)
      setConfirmIssue({ kind: 'changed', code: outcome.changed, revisionNo: r.revision.revisionNo, reloaded })
      return { ok: false, back: true }
    }
    if (outcome.stop) {
      applyError(outcome.stop)
      setConfirmIssue({ kind: 'stopped', message: outcome.message })
      return { ok: false }
    }
    if (outcome.unknown) setConfirmIssue({ kind: 'unknown', message: outcome.unknown })
    else if (outcome.notConfirmed) setConfirmIssue({ kind: 'notConfirmed', message: outcome.notConfirmed })
    else setConfirmIssue({ kind: 'failed', message: outcome.failed })
    return { ok: false }
  }

  // ‘이 버전으로 확정하기’(EP-WR-10). 사용자가 본 확인 대상의 version·버전 ID만 보낸다. 확인 대상이 지금 기준 문서의 현재 글이 아니면 보내지 않는다.
  // 응답을 모른 뒤 사용자가 다시 누르면 같은 값으로 다시 보낸다(이미 확정됐으면 서버가 반복 응답 200으로 돌려준다).
  async function confirmReview(title) {
    const r = reviewRef.current
    const b = baseRef.current
    if (!r || !b || savingRef.current || documentStopKinds.includes(errorRef.current?.kind) || !reviewMatches(r, b.detail)) return { ok: false }
    setConfirmIssue(null)
    const outcome = await run('confirm', async () => {
      try {
        return { detail: await confirmDocumentRevision(r.documentId, r.version, r.revisionId) }
      } catch (err) {
        return confirmFailure(err, r)
      }
    })
    if (outcome && reviewRef.current !== r) return { ok: false }
    return finishConfirm(outcome, r, title)
  }

  // ‘확정됐는지 다시 확인하기’: 반영 여부를 모르는 확정을 같은 요청 없이 EP-WR-03으로만 확인한다.
  async function recheckConfirm(title) {
    const r = reviewRef.current
    const issue = confirmIssueRef.current
    if (!r || issue?.kind !== 'unknown' || savingRef.current) return { ok: false }
    const outcome = await run('check', () => verifyConfirm(r, issue.message))
    if (outcome && reviewRef.current !== r) return { ok: false }
    return finishConfirm(outcome, r, title)
  }

  function clearUnreadable() {
    const b = baseRef.current
    if (!b) return
    lockRef.current = false
    const failure = writeDocumentRecovery(storage, b.detail.document.contentDocumentId, {})
    setIssue(failure)
    if (!failure) keepRecovery()
  }

  // '저장하지 않고 나가기': 이 문서의 임시 보관 입력만 지운다(보류 중인 이전 입력은 남긴다). 서버 저장본은 건드리지 않는다.
  function discardInput() {
    const b = baseRef.current
    if (b && !lockRef.current) writeDocumentRecovery(storage, b.detail.document.contentDocumentId, { input: null, stale: staleRef.current })
  }

  const dirty = !!base && !sameDocumentFields(form, base.fields)
  return {
    detail: base?.detail ?? null, form, dirty, saving, error, readError, fieldErrors, recovered, stale, issue,
    // 편집 칸의 미저장 입력이 지금 기준 저장본보다 오래된 version에서 시작했는지(서버 글이 그 뒤 바뀜)
    behind: dirty && inputBase !== null && inputBase !== base.detail.document.version,
    generated, draftView, review, confirmIssue, revisionsTick, reviewApplied,
    // 확인 대상이 지금 기준 문서의 현재 글과 같은지(아니면 그 확인으로 확정하지 않는다)
    reviewValid: reviewMatches(review, base?.detail ?? null),
    // 저장하지 않고 고를 수 없는지: 편집 칸의 미저장 입력을 옮길 이전 본문 자리에 다른 입력이 있음
    staleBlocks: dirty && !!stale && !sameDocumentFields(stale.fields, form),
    isDirty, isSaving: () => savingRef.current, currentDetail: () => baseRef.current?.detail ?? null, stopped: () => documentStopKinds.includes(errorRef.current?.kind),
    hold, applyGenerated, dismissGenerated, openDraft, closeDraft, selectDraft, recheckSelect, showServerText,
    prepareReview, clearReview, confirmReview, recheckConfirm, refixAfterApply,
    adopt, setField, save, recheck, reload, discardRecovered, applyStaleInput, discardStale, clearUnreadable, discardInput,
  }
}
