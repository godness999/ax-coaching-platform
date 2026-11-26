import { useEffect, useRef, useState } from 'react'
import { invalidResponse } from '../services/api/client'
import { getDocumentDetail, saveDocumentRevision } from '../services/api/productDescriptions'
import { detailAfterSave, documentFieldErrors, documentFieldKeys, documentFields, sameDocumentFields } from './workDocumentModel'
import { readDocumentRecovery, writeDocumentRecovery } from './workDocumentRecovery'

// 제작 4단계 상품 소개글의 편집 상태(DESIGN.md ‘제작 4~7단계 상품 소개글’, API.md B13.4 EP-WR-03·08).
// base: 화면이 기준으로 삼는 서버 저장본 { detail: DocumentDetail, fields: { title, body } }. form: 화면의 입력(저장 전일 수 있음).
// 제작 준비 정보(작업 0~3단계)의 편집 상태와 따로 두며, 저장 완료는 서버 응답(또는 재조회)으로만 표시한다.

// 다시 저장하기로 풀리지 않는 멈춤: 충돌(최신 본문 불러오기), 문서 없음, 반영 여부 미확인(다시 확인하기), 상품 변경,
// AI 초안 생성 뒤 서버 글이 화면 기준보다 새로움(generated: 최신 본문 불러오기. 편집 칸에 자동으로 넣지 않는다)
export const documentStopKinds = ['conflict', 'missing', 'unverified', 'productChanged', 'generated']

const blank = { base: null, form: null, recovered: null, stale: null, issue: null }
const pick = (fields) => ({ title: fields.title, body: fields.body })

// 이 탭의 임시 보관 입력은 같은 문서 version에서 시작한 것만 다시 채우고, 그 뒤 version이 바뀌었으면 '이전 입력'으로 둔다.
function bootDocument(detail, workTitle) {
  const base = { detail, fields: documentFields(detail, workTitle) }
  const recovery = readDocumentRecovery(detail.document.contentDocumentId)
  if (recovery.kind !== 'entry') return { base, form: base.fields, recovered: null, stale: null, issue: recovery.kind === 'none' ? null : recovery.kind }
  let { input, stale } = recovery
  if (input && input.baseVersion !== detail.document.version) {
    if (!stale || input.at >= stale.at) stale = input
    input = null
  }
  if (input && sameDocumentFields(input.fields, base.fields)) input = null
  if (stale && sameDocumentFields(stale.fields, base.fields)) stale = null
  return { base, form: input ? pick(input.fields) : base.fields, recovered: input?.at ?? null, stale, issue: null }
}

function unknownReason(error) {
  if (error?.kind === 'http') return '서버 오류로 본문 저장 결과를 받지 못했어요.'
  if (error?.kind === 'invalid') return '서버 응답의 형식을 확인할 수 없어 본문이 저장됐는지 알 수 없어요.'
  return error?.message || '서버 응답을 받지 못했어요.'
}

export function useWorkDocumentEditor(initialDetail, workTitle) {
  const [boot] = useState(() => initialDetail ? bootDocument(initialDetail, workTitle) : blank)
  const [base, setBase] = useState(boot.base)
  const [form, setForm] = useState(boot.form)
  const [recovered, setRecovered] = useState(boot.recovered)
  const [stale, setStale] = useState(boot.stale)
  const [issue, setIssue] = useState(boot.issue)
  // 'save'(저장 중) | 'check'(서버의 현재 글 확인 중) | null
  const [saving, setSaving] = useState(null)
  const [error, setError] = useState(null)
  const [readError, setReadError] = useState('')
  const [fieldErrors, setFieldErrors] = useState({})
  // 비동기 저장이 끝난 뒤에도 최신 값을 쓰기 위한 사본(이벤트 처리에서만 읽고 쓴다)
  const baseRef = useRef(boot.base)
  const formRef = useRef(boot.form)
  const staleRef = useRef(boot.stale)
  const errorRef = useRef(null)
  const savingRef = useRef(false)
  // 반영 여부를 모르는 마지막 전송. '저장됐는지 다시 확인하기'가 같은 요청을 다시 보내지 않고 재조회로 확인할 때 쓴다.
  const pendingRef = useRef(null)
  const lockRef = useRef(boot.issue === 'unreadable')
  const mounted = useRef(false)
  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])

  const isDirty = () => !!baseRef.current && !sameDocumentFields(formRef.current, baseRef.current.fields)
  function applyBase(next) { baseRef.current = next; setBase(next) }
  function applyForm(next) { formRef.current = next; setForm(next) }
  function applyStale(next) { staleRef.current = next; setStale(next) }
  function applyError(next) { errorRef.current = next; setError(next) }

  // 화면의 입력이 기준 저장본과 다르면 이 탭에 임시 보관하고, 같으면 지운다(보류 중인 이전 입력은 남긴다). 실패는 화면에 알린다.
  function keepRecovery(nextForm = formRef.current, b = baseRef.current) {
    if (lockRef.current || !b) return
    const input = sameDocumentFields(nextForm, b.fields) ? null : { baseVersion: b.detail.document.version, fields: pick(nextForm), at: new Date().toISOString() }
    setIssue(writeDocumentRecovery(b.detail.document.contentDocumentId, { input, stale: staleRef.current }))
  }

  function bootInto(detail, title) {
    const next = detail ? bootDocument(detail, title) : blank
    applyBase(next.base)
    applyForm(next.form)
    applyStale(next.stale)
    setRecovered(next.recovered)
    setIssue(next.issue)
    lockRef.current = next.issue === 'unreadable'
  }

  // 기준 저장본을 서버의 새 저장본으로 바꾼다. 화면에서 고친 내용은 버리지 않고 '이전 입력'으로 남긴다.
  function replaceBase(detail, title) {
    const b = baseRef.current
    if (isDirty()) applyStale({ baseVersion: b.detail.document.version, fields: pick(formRef.current), at: new Date().toISOString() })
    const next = { detail, fields: documentFields(detail, title) }
    applyBase(next)
    applyForm(next.fields)
    setRecovered(null)
    keepRecovery(next.fields, next)
  }

  function clearOutcome() {
    applyError(null)
    setReadError('')
    setFieldErrors({})
    pendingRef.current = null
  }

  // 서버가 돌려준 문서를 화면 기준으로 삼는다(3→4 진입의 EP-WR-12, 작업 다시 불러오기의 EP-WR-13). null이면 문서 단계가 아니다.
  // 같은 문서·같은 version이면 입력을 그대로 두고(상품 일치 여부만 새로), version이 바뀌었으면 입력을 '이전 입력'으로 옮긴다.
  function adopt(detail, title) {
    const b = baseRef.current
    if (!detail || !b || b.detail.document.contentDocumentId !== detail.document.contentDocumentId) {
      clearOutcome()
      return bootInto(detail, title)
    }
    const dirty = isDirty()
    clearOutcome()
    if (b.detail.document.version !== detail.document.version) return replaceBase(detail, title)
    const fields = dirty ? b.fields : documentFields(detail, title)
    applyBase({ detail, fields })
    if (!dirty) applyForm(fields)
  }

  function setField(key, value) {
    if (!baseRef.current) return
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
    if (latest.document.version !== b.detail.document.version) return { error: { kind: 'conflict' } }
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
        const detail = detailAfterSave(b.detail, await saveDocumentRevision(b.detail.document.contentDocumentId, b.detail.document.version, sent))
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
    clearOutcome()
    replaceBase(outcome.detail, title)
    return true
  }

  function discardRecovered() {
    const b = baseRef.current
    if (!b) return
    applyForm(b.fields)
    setRecovered(null)
    setFieldErrors({})
    keepRecovery(b.fields)
  }

  function applyStaleInput() {
    const previous = staleRef.current
    if (!previous || !baseRef.current) return
    applyStale(null)
    const fields = pick(previous.fields)
    applyForm(fields)
    setRecovered(previous.at)
    setFieldErrors({})
    keepRecovery(fields)
  }

  function discardStale() {
    applyStale(null)
    keepRecovery()
  }

  // 초안 받기 접수가 서버 거절로 알려준 멈춤(충돌·문서 없음·상품 변경). 입력은 그대로 둔다.
  function hold(next) {
    if (baseRef.current) applyError(next)
  }

  // AI 초안 작업이 성공한 뒤 EP-WR-03으로 다시 읽은 문서(latest, 재조회 실패면 null). 서버 글이 화면 기준보다 새로우면(또는 알 수 없으면)
  // 오래된 version으로 저장하지 않도록 본문 저장을 멈춘다. 편집 칸·기준 저장본은 바꾸지 않으며 ‘최신 본문 불러오기’(reload)가 풀어 준다.
  // current: 새 초안이 서버의 현재 글이 됐는지(알 수 없으면 null). 이미 다른 이유로 멈춰 있으면 그 안내를 그대로 둔다.
  function holdIfAhead({ latest, revisionId }) {
    const b = baseRef.current
    if (!b || documentStopKinds.includes(errorRef.current?.kind)) return
    if (latest && (latest.document.contentDocumentId !== b.detail.document.contentDocumentId || BigInt(latest.document.version) <= BigInt(b.detail.document.version))) return
    applyError({ kind: 'generated', current: latest ? latest.document.currentRevisionId === revisionId : null })
  }

  function clearUnreadable() {
    const b = baseRef.current
    if (!b) return
    lockRef.current = false
    const failure = writeDocumentRecovery(b.detail.document.contentDocumentId, {})
    setIssue(failure)
    if (!failure) keepRecovery()
  }

  // '저장하지 않고 나가기': 이 문서의 임시 보관 입력만 지운다(보류 중인 이전 입력은 남긴다). 서버 저장본은 건드리지 않는다.
  function discardInput() {
    const b = baseRef.current
    if (b && !lockRef.current) writeDocumentRecovery(b.detail.document.contentDocumentId, { input: null, stale: staleRef.current })
  }

  return {
    detail: base?.detail ?? null, form, dirty: !!base && !sameDocumentFields(form, base.fields), saving, error, readError, fieldErrors, recovered, stale, issue,
    isDirty, isSaving: () => savingRef.current, currentDetail: () => baseRef.current?.detail ?? null, stopped: () => documentStopKinds.includes(errorRef.current?.kind),
    hold, holdIfAhead, adopt, setField, save, recheck, reload, discardRecovered, applyStaleInput, discardStale, clearUnreadable, discardInput,
  }
}
