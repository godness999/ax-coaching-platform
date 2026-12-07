import { useCallback, useEffect, useEffectEvent, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { findProduct, productPhoto, workshopName } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { useServerPhoto } from '../../app/serverPhoto'
import { bodyStep, doneStep, formatPrice, formatSavedAt, lastPreparedStep, needsWorkDocument, opensDocument, reviewStep, sameWorkFields, serverWorkStep, useChoices, useStep, workEntryStep, workFields, workStepError, workStepTotal } from '../../app/workDraftModel'
import { readWorkRecovery, writeWorkRecovery } from '../../app/workDraftRecovery'
import { useWorkQuery, useWorkStore } from '../../app/workDraftState'
import { documentStopKinds, useWorkDocumentEditor } from '../../app/workDocumentEditor'
import { generationActive, useDocumentGeneration } from '../../app/workDocumentGeneration'
import { compositionActive, useWorkComposition } from '../../app/workComposition'
import { appliedRanges, applyBlock, reviewActive, useDocumentReview } from '../../app/workDocumentAiReview'
import ContentReviewPanel from '../../components/work/ContentReviewPanel'
import ReviewGenerationDialog from '../../components/work/ReviewGenerationDialog'
import { useServerRead } from '../../app/serverRead'
import Button from '../../components/common/Button'
import LinkButton from '../../components/common/LinkButton'
import Dialog from '../../components/questions/Dialog'
import DocumentGenerationDialog from '../../components/work/DocumentGenerationDialog'
import CompositionGenerationDialog from '../../components/work/CompositionGenerationDialog'
import GeneratedDraftDialog from '../../components/work/GeneratedDraftDialog'
import RevisionHistory from '../../components/work/RevisionHistory'
import { ConfirmNotice, DoneStep, ReviewStep, UseStep } from '../../components/work/WorkConfirmSteps'
import DescriptionExportDialog from '../../components/work/DescriptionExportDialog'
import { DocumentAlerts, DocumentStep } from '../../components/work/WorkDocumentEditor'
import { More, Summary } from '../../components/work/WorkFocusParts'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import WorkIcon from '../../components/work/WorkIcons'
import { id } from '../../services/api/onboarding'
import focus from '../../components/work/WorkFocus.module.css'

// 첨부본 task-flows.js focusProjectView의 단계 문구. 작가가 입력하는 준비 정보(0~3단계)와 상품 소개글(4~7단계)이다.
// 7단계 설명은 확정 소개글을 결과물 화면에 넣지 않으므로(API WU-03) 원본 ‘결과물에 모아두었어요’ 대신 이 작업에 저장됐다고 적는다.
// 5단계는 화면에 보이는 상품 정보(소재·크기·가격)와 확정 동작(EP-WR-10)에 맞춰 설명과 버튼(‘이 버전으로 확정하기’, DESIGN.md)을 바꿨다
// (원본 ‘소재·가격·제작 기간을 확인해 주세요. 확인한 뒤 이 버전을 저장해요.’·‘확인한 내용으로 저장’; 제작 기간은 상품 자료에 없다).
const stepCopy = [
  { title: '어떤 상품을 소개할까요?', description: '상품을 고르면 소재·가격·사진을 다시 입력하지 않아도 돼요.', next: '다음으로' },
  { title: '이 작업을 뭐라고 부를까요?', description: '나중에 작업 목록에서 쉽게 찾을 수 있는 이름이면 돼요.', next: '다음으로' },
  { title: '누구에게, 어떤 점을 전하고 싶나요?', description: '읽는 사람과 가장 알리고 싶은 특징을 짧게 알려주세요.', next: '구성 정하기' },
  { title: '이야기를 어떤 순서로 풀어볼까요?', description: '직접 적거나, 앞에서 알려주신 이야기로 제안을 받아보세요.', next: '본문 작성하기' },
  { title: '본문을 작성해 볼까요?', description: '확인한 상품 자료와 선택한 구성을 바탕으로 내용을 다듬어요.', next: '내용 확인하기' },
  { title: '내용이 실제 상품과 맞나요?', description: '소재·크기·가격을 확인해 주세요. 확인한 뒤 이 버전을 확정해요.', next: '이 버전으로 확정하기' },
  { title: '어떻게 활용할까요?', description: '확정한 결과물은 저장되어 있어요. 필요한 다음 행동을 골라주세요.', next: '계속하기' },
  { title: '작업을 저장했어요.', description: '확정한 상품 소개글은 이 작업에 저장되어 있어요. 필요할 때 다시 이어가세요.', next: '작업 목록으로' },
]
// AI 초안 결과를 편집 칸에 어떻게 반영했는지(진행 대화상자의 성공 안내에 덧붙인다)
const resultNotes = {
  applied: '편집 칸에 새 초안을 채웠어요. 고치던 입력이 있었다면 ‘이전 본문’으로 남겼어요.',
  kept: '편집 칸에는 저장하지 않은 입력을 그대로 두었어요. 본문 단계의 안내를 확인해 주세요.',
  waiting: '본문 단계의 안내를 먼저 확인한 뒤 최신 본문을 불러오면 편집 칸에 보여요.',
}
// EP-WR-12 WORK_STEP_INCOMPLETE의 fieldErrors[].field → 채워야 할 단계와 이름
const incompleteFields = { step: [3, '저장된 진행 단계'], title: [1, '작업 이름'], context: [2, '전하고 싶은 이야기'], concept: [3, '구성 방향'] }
const stepNames = ['상품', '작업 이름', '이야기', '구성']
const recoveryIssueMessages = {
  quota: '저장하지 않은 입력을 이 탭에 임시 보관하지 못했어요(브라우저 저장 공간 부족). 지금 저장하지 않으면 뒤로 가기·새로고침 때 입력이 사라질 수 있어요.',
  failed: '저장하지 않은 입력을 이 탭에 임시 보관하지 못했어요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 입력이 사라질 수 있어요.',
  unavailable: '이 탭의 임시 보관 공간을 열 수 없어 저장하지 않은 입력을 보관하지 못해요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 입력이 사라질 수 있어요.',
  unreadable: '이 탭에 임시 보관한 입력을 읽을 수 없어 채우지 않았어요. 지우기 전까지는 새 입력도 임시 보관하지 않아요.',
}

function TextField({ id, label, value, onChange, multiline = false, placeholder, error, errorId, inputRef }) {
  const Control = multiline ? 'textarea' : 'input'
  return <div className={focus.field}>
    <label htmlFor={id}>{label}</label>
    <Control ref={inputRef} id={id} maxLength={multiline ? 5000 : 200} className={multiline ? focus.textarea : focus.input} value={value} placeholder={placeholder}
      onChange={(event) => onChange(event.target.value)} aria-invalid={error ? true : undefined} aria-describedby={error ? errorId : undefined} />
  </div>
}

// 원본 designOptionArt: 상품 사진(검수한 원본 우선)이 있으면 사진, 없으면 작업 아이콘
function ProductOption({ product, pressed, onSelect }) {
  const photo = useServerPhoto(productPhoto(product))
  const name = product.name.trim() || '이름 없는 작품'
  const caption = { none: '등록한 사진 없음', loading: '사진 불러오는 중', error: '사진을 불러오지 못했어요.' }
  return <div className={focus.choiceItem}>
    <button type="button" className={focus.option + ' ' + focus.productOption} aria-pressed={pressed} onClick={onSelect}>
      <span className={focus.optionMain}>
        <span className={focus.productPhoto}>
          {photo.url ? <img src={photo.url} alt="" /> : <WorkIcon kind="photo" />}
        </span>
        <span className={focus.optionCopy}>
          <strong>{name}</strong>
          <small>{[product.material.trim(), formatPrice(product.price)].filter(Boolean).join(' · ')}</small>
          {!photo.url && <small>{caption[photo.status]}</small>}
        </span>
        <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
      </span>
    </button>
    {photo.status === 'error' && <button type="button" className={focus.inlineButton} onClick={photo.retry}>
      사진 다시 불러오기<span className="sr-only"> · {name}</span>
    </button>}
  </div>
}

// 이 탭에 임시 보관한 미저장 입력을 읽어 화면의 시작 상태를 정한다.
// 같은 저장본(revision)에서 시작한 입력만 다시 채우고, 그 뒤 저장본이 바뀌었으면 자동으로 채우지 않고 '이전 입력'으로 둔다.
function bootFromRecovery(storage, initial) {
  const savedFields = workFields(initial)
  const recovery = readWorkRecovery(storage, initial.id)
  if (recovery.kind !== 'entry') return { form: savedFields, recovered: null, stale: null, issue: recovery.kind === 'none' ? null : recovery.kind }
  let { input, stale } = recovery
  if (input && input.baseVersion !== initial.version) {
    if (!stale || input.at >= stale.at) stale = input
    input = null
  }
  if (input && !input.fields.productSelected && sameWorkFields(input.fields, savedFields)) input = null
  if (stale && !stale.fields.productSelected && sameWorkFields(stale.fields, savedFields)) stale = null
  return { form: input ? input.fields : savedFields, recovered: input ? input.at : null, stale, issue: null }
}

// 3→4단계 문서 준비(EP-WR-12) 실패를 화면 안내로 나눈다. 반영 여부를 모르는 실패(통신·5xx·응답 형식)만 같은 요청의 재시도를 권한다.
// 서버가 작업당 문서 하나(UNIQUE)를 지키므로 재시도해도 문서가 둘이 되지 않는다.
function entryErrorOf(err) {
  if (err?.kind === 'http') {
    const code = err.error?.code
    if (err.status === 404) return { kind: 'missing' }
    if (err.status === 409 && code === 'WORK_PRODUCT_CHANGED') return { kind: 'productChanged', documentProductId: err.error.details?.documentProductId ?? null }
    if (err.status === 422 && code === 'PRODUCT_NOT_READY') return { kind: 'product', message: err.message, target: 0 }
    if (err.status === 422 && code === 'WORK_STEP_INCOMPLETE') {
      const missing = (err.error.fieldErrors ?? []).map(f => incompleteFields[f.field]).filter(Boolean)
      return { kind: 'incomplete', labels: [...new Set(missing.map(([, label]) => label))], target: missing.length ? Math.min(...missing.map(([step]) => step)) : lastPreparedStep }
    }
    if (err.status === 422 && code === 'VALIDATION_FAILED') return { kind: 'type' }
    if (err.status === 400) return { kind: 'request' }
    if (err.status >= 500) return { kind: 'unknown', message: '서버 오류로 상품 소개글 문서를 준비했는지 확인하지 못했어요.' }
    return { kind: 'failed', message: err.message }
  }
  if (err?.kind === 'invalid') return { kind: 'unknown', message: '서버 응답의 형식을 확인할 수 없어 상품 소개글 문서를 준비했는지 알 수 없어요.' }
  return { kind: 'unknown', message: err?.message || '상품 소개글 문서를 준비하지 못했어요.' }
}

function WorkEditor({ initial, initialDocument, stored, readError, retryRead, store }) {
  const { storage, api: { getWork, getWorkDocument, prepareWorkDocument } } = store.session
  const navigate = useNavigate()
  const { data, store: onboardingStore } = useOnboarding()
  const [boot] = useState(() => bootFromRecovery(storage, initial))
  // saved: 이 화면이 기준으로 삼는 마지막 성공 저장본. form: 화면의 입력(저장 전일 수 있음).
  const [saved, setSaved] = useState(initial)
  const [form, setForm] = useState(boot.form)
  // step: 화면 위치(0~7). 서버 작업의 step(saved.step)은 0~3이며 4단계 이후는 화면에만 있다.
  const [step, setStep] = useState(() => workEntryStep(initial, initialDocument))
  // 이 작업의 상품 소개글 문서(DocumentDetail, 서버 응답)와 본문 편집 상태. 4단계 이후에만 쓴다. 제작 준비 정보(form)와 따로 저장·복구한다.
  const doc = useWorkDocumentEditor(initialDocument, initial.title)
  const descriptionDoc = doc.detail
  // 이 문서의 AI 초안 받기(EP-WR-05, D-AI-01·02). 진행 상태는 이 탭에서 문서별로 이어지며 화면을 떠나도 서버 작업은 계속된다.
  const generation = useDocumentGeneration(descriptionDoc?.document.contentDocumentId ?? null, descriptionDoc?.document.productId ?? null)
  const generationState = generation.state
  // 미저장 입력이 있을 때 초안 받기 전 확인 대화상자, 그 안의 ‘저장 후 초안 받기’ 진행 중
  const [draftPrompt, setDraftPrompt] = useState(false)
  // 3단계 AI 구성 제안(API B15). 진행 상태는 이 탭에서 작업별로 이어지며 화면을 떠나도 서버 작업은 계속된다.
  const composition = useWorkComposition(initial.id)
  const compositionState = composition.state
  // 5단계 AI 검토·개선 제안(API B14). 진행 상태는 이 탭에서 문서별로 이어지며 화면을 떠나도 서버 작업은 계속된다.
  const contentReview = useDocumentReview(descriptionDoc?.document.contentDocumentId ?? null, descriptionDoc?.document.productId ?? null)
  const reviewState = contentReview.state
  // 선택한 제안 반영(EP-RV-05)과 그 뒤 확인 대상 재고정 중. 그동안 확정·다른 저장을 보내지 않는다.
  const [applying, setApplying] = useState(false)
  const applyingRef = useRef(false)
  // 구성 제안 받기 전 저장(D-WK-04) 중, 후보 고르기(EP-WC-03) 중인 후보 ID와 그 실패 안내
  const [composing, setComposing] = useState(false)
  const composingRef = useRef(false)
  const [selecting, setSelecting] = useState(null)
  const selectingRef = useRef(false)
  const [selectError, setSelectError] = useState('')
  const [draftPromptError, setDraftPromptError] = useState('')
  const [drafting, setDrafting] = useState(false)
  const draftingRef = useRef(false)
  const [leaveError, setLeaveError] = useState('')
  // 4→5 ‘내용 확인하기’(저장 → 서버 글·상품 확인) 중과 그 결과 안내. 6단계 활용 선택(‘파일로 받기’·‘저장하고 마치기’).
  const [reviewing, setReviewing] = useState(false)
  const reviewingRef = useRef(false)
  const [reviewError, setReviewError] = useState('')
  const [useChoice, setUseChoice] = useState('later')
  // 6·7단계 확정본 내보내기 창. 창이 서버에서 읽은 문서가 화면 기준보다 새로우면 그 version을 남겨 최신 상태를 불러오도록 알린다(화면은 몰래 바꾸지 않음).
  const [exporting, setExporting] = useState(false)
  const [serverAhead, setServerAhead] = useState(null)
  const [entering, setEntering] = useState(false)
  const [entryError, setEntryError] = useState(null)
  const [stepError, setStepError] = useState('')
  const [saveError, setSaveError] = useState(null)
  const [notice, setNotice] = useState(null)
  const [leaving, setLeaving] = useState(false)
  const [inflight, setInflight] = useState(null)
  const [recovered, setRecovered] = useState(boot.recovered)
  const [stale, setStale] = useState(boot.stale)
  const [recoveryIssue, setRecoveryIssue] = useState(boot.issue)
  // 비동기 저장이 끝난 뒤에도 최신 값을 쓰기 위한 사본(이벤트 처리에서만 읽고 쓴다)
  const savedRef = useRef(initial)
  const formRef = useRef(boot.form)
  const staleRef = useRef(boot.stale)
  const savingRef = useRef(false)
  // 3→4단계 진입(저장 + 문서 준비) 중. 연속 클릭이 요청을 겹쳐 보내지 않게 한다.
  const enteringRef = useRef(false)
  const recoveryLock = useRef(boot.issue === 'unreadable')
  const fieldRef = useRef(null)
  const documentTitleRef = useRef(null)
  const documentBodyRef = useRef(null)

  const mounted = useRef(false)
  const productEdits = useRef(0)
  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])
  const dirty = !!form.productSelected || !sameWorkFields(form, saved)
  const external = readError?.kind === 'http' && readError.status === 404 ? 'missing'
    : stored && !inflight && BigInt(stored.version) > BigInt(saved.version) ? 'changed' : null
  const conflict = saveError === 'conflict' || external === 'changed' ? 'changed' : saveError === 'missing' || external === 'missing' ? 'missing' : null
  const unavailableId = (stored ?? saved).productAvailable ? null : (stored ?? saved).productId
  const products = data.stages.products.items.filter(p => p.id !== unavailableId)
  const product = form.productId && form.productId !== unavailableId ? findProduct(data, form.productId) : null
  const workshop = workshopName(data)
  const brandDocument = data.resultHeads.find(h => h.resultSource === 'BRAND_DOCUMENT')
  // 마지막 저장 시각: 작업과 문서 중 늦게 저장된 쪽(본문 저장은 작업이 아니라 문서의 updatedAt을 바꾼다)
  const lastSaved = descriptionDoc && Date.parse(descriptionDoc.document.updatedAt) > Date.parse(saved.updatedAt) ? descriptionDoc.document.updatedAt : saved.updatedAt
  const savedAt = formatSavedAt(lastSaved)
  const compositionSuggestions = compositionState.suggestions
  const candidates = compositionSuggestions?.candidates ?? []
  // 원본 task-flows.js 3단계: 받은 제안이 있으면 고르는 화면의 제목·설명을 쓴다.
  const copy = step === lastPreparedStep && candidates.length
    ? { ...stepCopy[step], title: '어떤 방향으로 구성할까요?', description: '마음에 드는 방향을 하나 골라주세요. 내용은 다음에 다듬을 수 있어요.' }
    : stepCopy[step]
  const saving = inflight !== null || doc.saving !== null
  const canOpenDocument = opensDocument(saved)
  const busy = () => savingRef.current || enteringRef.current || draftingRef.current || reviewingRef.current || composingRef.current || selectingRef.current || applyingRef.current || doc.isSaving()
  // 문서 응답의 productMatchesWork와, 그 뒤 이 화면에서 저장한 작업 상품, 본문 저장의 409 WORK_PRODUCT_CHANGED를 함께 본다(WU-02).
  const productMismatch = !!descriptionDoc && (!descriptionDoc.document.productMatchesWork || descriptionDoc.document.productId !== saved.productId ||
    doc.error?.kind === 'productChanged')
  // 본문을 저장할 수 있는지. 상품이 바뀐 문서는 편집도 막는다. 충돌·문서 없음·반영 여부 미확인은 저장만 막고 입력은 그대로 둔다.
  const documentSavable = !!descriptionDoc && !productMismatch && !documentStopKinds.includes(doc.error?.kind)
  const anyDirty = dirty || doc.dirty
  const generating = generationActive(generationState)
  // 초안을 새로 요청할 수 있는지. 본문을 저장할 수 없는 멈춤(충돌·상품 변경 등)이나 생성 진행 중·응답을 모르는 접수가 있으면 막는다.
  const draftReady = step === bodyStep && documentSavable && !saving && !entering && !drafting
  const canDraft = draftReady && !generating && !generationState.acceptance

  // 성공한 작업 뒤 다시 읽은 문서로 새 초안이 현재 글인지 판정해 편집 칸에 채우거나(고친 입력은 이전 본문으로) 기록에만 남은 초안으로 안내한다.
  // 편집 상태가 처리를 끝내면 같은 결과를 다시 받지 않도록 생성 상태에 알린다(기록에만 남은 초안은 사용자가 닫거나 고를 때).
  const onGenerated = useEffectEvent((outcome) => doc.applyGenerated(outcome, () => generation.controller.acknowledge(outcome.jobId)))
  useEffect(() => generation.controller.watch((outcome) => onGenerated(outcome)), [generation.controller])
  // 기록에만 남은 초안을 볼 수 있는지(읽기만 하므로 저장 중이 아니면 된다)와, 고를 수 없으면 그 이유
  const canViewDraft = !!descriptionDoc && !saving && !reviewing
  const selectBlocked = productMismatch ? '상품이 바뀐 작업이라 초안을 고를 수 없어요. 상품 단계를 확인해 주세요.'
    : documentStopKinds.includes(doc.error?.kind) ? '본문 저장을 멈춘 상태라 초안을 고를 수 없어요. 본문 단계의 안내를 먼저 확인해 주세요.'
      : entering || drafting || reviewing ? '다른 저장을 처리하는 중이에요.'
        : step !== bodyStep ? '초안은 본문 단계(4단계)에서 고를 수 있어요.' : ''

  // 3단계에 들어올 때마다 서버의 최신 구성 제안 묶음(EP-WC-02)과 선택 상태를 다시 읽는다.
  const compositionController = composition.controller
  useEffect(() => {
    if (step === lastPreparedStep) compositionController.load()
  }, [step, compositionController])

  // 5단계에 확인 대상이 고정될 때마다(진입·반영 뒤 재고정) 그 버전의 최신 검토를 서버에서 읽는다(API B14.13 결과 확인 경로 2).
  // 5단계에 있으면 끝난 검토 안내는 결과 영역으로 대신하므로 내려놓는다.
  const reviewController = contentReview.controller
  const reviewTargetId = step === reviewStep ? doc.review?.revisionId ?? null : null
  useEffect(() => {
    if (reviewTargetId) reviewController.loadFor(reviewTargetId)
  }, [reviewTargetId, reviewController])
  const finishedReviewJob = reviewState.finished?.jobId ?? null
  useEffect(() => {
    if (step === reviewStep && finishedReviewJob) reviewController.acknowledge()
  }, [step, finishedReviewJob, reviewController])

  // 저장하지 않은 변경이 있으면 새로고침·창 닫기 전에 브라우저 확인을 띄운다(탭을 닫으면 임시 보관 입력도 사라진다).
  useEffect(() => {
    if (!anyDirty && !saving) return undefined
    const warn = (event) => {
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [anyDirty, saving])

  function applyForm(next) {
    formRef.current = next
    setForm(next)
  }

  function applyStale(next) {
    staleRef.current = next
    setStale(next)
  }

  // 화면의 입력이 기준 저장본과 다르면 이 탭에 임시 보관하고, 같으면 지운다. 실패는 화면에 알린다.
  function keepRecovery(nextForm = formRef.current, base = savedRef.current) {
    if (recoveryLock.current) return
    const input = !nextForm.productSelected && sameWorkFields(nextForm, workFields(base)) ? null : { baseVersion: base.version, fields: nextForm, at: new Date().toISOString() }
    setRecoveryIssue(writeWorkRecovery(storage, base.id, { input, stale: staleRef.current }))
  }

  // 커밋이 끝났을 때만 화면의 기준 저장본을 바꾼다. 실패하면 입력·임시 보관·기존 저장본을 그대로 둔다.
  async function persist(changes) {
    if (savingRef.current || conflict) return null
    savingRef.current = true
    const base = savedRef.current
    const sentProductEdits = productEdits.current
    const sent = formRef.current
    const fields = {}
    for (const key of Object.keys(workFields(base))) {
      if (sent[key] !== base[key] || (key === 'productId' && sent.productSelected)) {
        fields[key] = typeof sent[key] === 'string' && !sent[key].trim() ? null : sent[key]
      }
    }
    // D-WK-04는 0~3만 받는다. 화면이 4단계 이후여도 서버 작업 단계는 3으로 둔다.
    const serverStep = serverWorkStep(changes.step)
    if (serverStep !== base.step) fields.step = serverStep
    setInflight(base.version)
    const result = await store.save(base, fields)
    savingRef.current = false
    if (!mounted.current) return null
    setInflight(null)
    if (result.error) {
      setSaveError(result.error)
      setNotice(null)
      return null
    }
    savedRef.current = result.work
    setSaved(result.work)
    setSaveError(null)
    setRecovered(null)
    const next = { ...formRef.current }
    for (const key of Object.keys(workFields(base))) {
      if (next[key] === sent[key]) next[key] = result.work[key]
    }
    if (productEdits.current === sentProductEdits) delete next.productSelected
    applyForm(next)
    keepRecovery(next, result.work)
    return result.work
  }

  function setField(key, value) {
    const next = { ...formRef.current, [key]: value }
    if (key === 'productId') { productEdits.current++; next.productSelected = true }
    applyForm(next)
    keepRecovery(next)
    setNotice(null)
    setStepError('')
    setSelectError('')
    setEntryError(null)
  }

  // 본문(EP-WR-08) 저장. 칸 오류면 4단계에서 그 칸에 초점을 둔다(다른 단계에서는 본문 안내로 알린다).
  async function saveDocument() {
    const result = await doc.save()
    if (!result.ok && result.field && mounted.current && step === bodyStep) (result.field === 'title' ? documentTitleRef : documentBodyRef).current?.focus()
    return result.ok
  }

  // 초안 받기 접수가 거절됐을 때, 본문 저장도 같은 이유로 막아야 하는 경우(문서 충돌·없음·상품 변경)는 편집 상태에 알린다.
  function applyGenerationResult(result) {
    const rejection = result?.rejection
    if (!mounted.current || !rejection) return
    if (rejection.kind === 'conflict') doc.hold({ kind: 'conflict' })
    else if (rejection.kind === 'missing') doc.hold({ kind: 'missing' })
    else if (rejection.kind === 'productChanged') doc.hold({ kind: 'productChanged', documentProductId: rejection.documentProductId ?? descriptionDoc?.document.productId })
  }

  // 화면이 기준으로 삼는 서버 문서 version으로 접수한다(작업 version이 아님). 새 키는 생성 상태가 만든다.
  async function startDraft() {
    const detail = doc.currentDetail()
    if (!detail || doc.stopped()) return
    setNotice(null)
    const result = await generation.controller.start(detail.document.version)
    // 새 작업이 접수되면 앞 작업의 결과 안내는 닫는다(기록에만 남은 앞 초안은 서버 버전 기록에 그대로 있다).
    if (result?.ok && mounted.current) doc.dismissGenerated()
    applyGenerationResult(result)
  }

  // ‘초안 받기’·‘다시 받기’. 저장하지 않은 입력이 있으면 먼저 저장할지 묻는다.
  function requestDraft() {
    if (busy() || !canDraft) return
    if (dirty || doc.isDirty()) {
      setDraftPromptError('')
      setDraftPrompt(true)
      return
    }
    startDraft()
  }

  // 저장 후 초안 받기: 바뀐 쪽을 저장하고, 둘 다 저장됐을 때만 저장 응답의 최신 문서 version으로 접수한다. 저장 실패·충돌이면 요청하지 않는다.
  async function saveThenDraft() {
    if (busy()) return
    draftingRef.current = true
    setDrafting(true)
    try {
      if (dirty || saveError) {
        if (!(await persist({ ...formRef.current, step }))) {
          if (mounted.current) setDraftPrompt(false)
          return
        }
      }
      if (doc.isDirty()) {
        const result = await doc.save()
        if (!mounted.current) return
        if (!result.ok) {
          if (result.field) setDraftPromptError('상품 소개글 ' + (result.field === 'title' ? '제목' : '본문') + '을 저장할 수 없어 초안을 요청하지 않았어요. ' + (result.message ?? '본문 단계에서 입력을 확인해 주세요.'))
          else setDraftPrompt(false)
          return
        }
      }
      if (!mounted.current) return
      setDraftPrompt(false)
      if (doc.isDirty() || doc.stopped()) return
      await startDraft()
    } finally {
      draftingRef.current = false
      if (mounted.current) setDrafting(false)
    }
  }

  // 저장하지 않고 초안 받기: 입력과 이 탭의 임시 보관은 그대로 두고, 서버에 저장된 현재 문서 version으로 접수한다.
  function draftWithoutSave() {
    if (busy()) return
    setDraftPrompt(false)
    startDraft()
  }

  // 지금 저장하기: 제작 준비 정보(D-WK-04)와 본문(EP-WR-08) 중 바뀐 쪽을 저장한다. 본문만 바뀌었으면 작업 요청은 보내지 않는다.
  async function saveNow() {
    if (busy()) return
    const documentPending = documentSavable && doc.isDirty()
    if (dirty || saveError || !documentPending) {
      if (!(await persist({ ...formRef.current, step }))) return
    }
    if (documentPending && !(await saveDocument())) return
    setNotice('saved')
  }

  // 5단계에 함께 보일 상품 정보. 화면에 이미 읽어 둔 값이 아니라 D-ON-01을 다시 읽은 서버 값이다(그 사이 상품이 고쳐졌을 수 있음).
  async function readReviewProduct(productId) {
    const latest = await onboardingStore.refresh()
    const found = findProduct(latest, productId)
    if (!found) throw new Error('이 소개글의 상품을 서버의 상품 목록에서 찾지 못했어요.')
    return { name: found.name, material: found.material, size: found.size, price: found.price }
  }

  // 4→5 ‘내용 확인하기’: (바뀐 작업 준비 정보가 있으면 D-WK-04) → 본문 검사·저장(EP-WR-08, 바뀐 것이 없으면 생략) → EP-WR-03·D-ON-01 확인 → 5단계.
  // 저장 실패·충돌·조회 실패·상품 변경·저장 중 추가 입력이면 4단계에 남는다. 서버 작업 step은 3 그대로다(D-WK-04에 5를 보내지 않음).
  async function enterReview() {
    if (busy() || !descriptionDoc || productMismatch) return
    reviewingRef.current = true
    setReviewing(true)
    setReviewError('')
    setStepError('')
    try {
      if (dirty || saveError) {
        if (!(await persist({ ...formRef.current, step }))) return
      }
      const result = await doc.prepareReview(saved.title, readReviewProduct)
      if (!mounted.current) return
      if (result.ok) {
        setNotice(null)
        setStep(reviewStep)
        return
      }
      if (result.field) (result.field === 'title' ? documentTitleRef : documentBodyRef).current?.focus()
      if (result.changed) setNotice('reviewChanged')
      else if (result.message && !result.field) setReviewError(result.message)
    } finally {
      reviewingRef.current = false
      if (mounted.current) setReviewing(false)
    }
  }

  // 5단계 ‘이 버전으로 확정하기’(EP-WR-10). 성공을 확인했을 때만 6단계로 간다. 서버 글이 바뀐 거절은 4단계에서 최신 글을 다시 보게 한다.
  async function confirmReviewed() {
    if (busy() || !doc.reviewValid || productMismatch) return
    const result = await doc.confirmReview(saved.title)
    if (!mounted.current) return
    if (result.ok) {
      setUseChoice('later')
      setNotice('confirmed')
      setStep(useStep)
    } else if (result.back) {
      setNotice(null)
      setStep(bodyStep)
    }
  }

  async function recheckConfirm() {
    if (busy()) return
    const result = await doc.recheckConfirm(saved.title)
    if (!mounted.current) return
    if (result.ok) {
      setUseChoice('later')
      setNotice('confirmed')
      setStep(useStep)
    } else if (result.back) {
      setNotice(null)
      setStep(bodyStep)
    }
  }

  // 5단계 ‘문맥 검토 받기’(EP-RV-01). 확인 대상(서버에 저장된 현재 글의 문서 version·버전 ID)만 보낸다. 미저장 입력은 4→5 ‘내용 확인하기’에서 이미 저장됐다.
  function startReview() {
    const r = doc.review
    if (busy() || !r || !doc.reviewValid || productMismatch) return
    contentReview.controller.start({ documentId: r.documentId, version: r.version, revisionId: r.revisionId, revisionNo: r.revision.revisionNo }).then(applyReviewResult)
  }

  // 접수 거절 중 서버 글이 바뀐 경우(확인 대상 무효)는 최신 글을 읽어 5단계의 무효 안내로 보이고, 상품 변경은 기존 상품 변경 멈춤을 쓴다.
  function applyReviewResult(result) {
    const kind = result?.rejection?.kind
    if (!mounted.current) return
    if (kind === 'changed') doc.reload(saved.title)
    else if (kind === 'productChanged') doc.hold({ kind: 'productChanged', documentProductId: descriptionDoc?.document.productId })
  }

  // ‘선택한 제안 반영하기’(EP-RV-05). 성공하면 5단계에 머물며 새 현재 글을 다시 읽어 확인 대상으로 고정한다(RU-01, 자동 확정 없음).
  // 반복 200의 반영 버전이 지금 현재 글이 아니면 최신 글을 읽어 4단계에 보인다(B14.3 4번). 실패는 서버 상태를 그대로 두고 이유를 보인다.
  async function applySuggestions(picked) {
    const r = doc.review
    if (busy() || !r || !doc.reviewValid || productMismatch || !descriptionDoc) return { ok: false }
    applyingRef.current = true
    setApplying(true)
    try {
      const before = descriptionDoc
      const out = await contentReview.controller.apply(r.version, picked)
      if (!mounted.current) return out
      if (out.ok) {
        const result = out.result
        if (result && !result.revision.isCurrent) {
          await doc.reload(saved.title)
          doc.clearReview()
          setNotice('appliedThenChanged')
          setStep(bodyStep)
          return out
        }
        const suggestions = result ? result.suggestions : out.verified.suggestions
        const revisionId = result ? result.revision.contentRevisionId : out.verified.revisionId
        // 반영 응답의 문서로 기준 저장본을 먼저 바꾼다. 확정 포인터가 요청 전과 다르면(그 사이 다른 확정) 응답을 쓰지 않고 재조회로만 판단한다.
        const confirmed = before.confirmedRevision
        const hint = result && result.document.confirmedRevisionId === before.document.confirmedRevisionId
          ? { document: result.document, currentRevision: result.revision, confirmedRevision: confirmed ? { ...confirmed, isCurrent: false } : null } : null
        await doc.refixAfterApply({ revisionId, revisionNo: result?.revision.revisionNo ?? null, count: suggestions.length, ranges: appliedRanges(suggestions) },
          hint, saved.title, readReviewProduct)
        return out
      }
      if (out.kind === 'documentChanged') await doc.reload(saved.title)
      else if (out.kind === 'productChanged') doc.hold({ kind: 'productChanged', documentProductId: before.document.productId })
      return out
    } finally {
      applyingRef.current = false
      if (mounted.current) setApplying(false)
    }
  }

  // 구성 제안 접수가 거절됐을 때, 작업 저장도 같은 이유로 멈춰야 하는 경우(작업 충돌·없음)는 기존 저장 멈춤 안내를 쓴다.
  function applyCompositionResult(result) {
    const kind = result?.rejection?.kind
    if (!mounted.current) return
    if (kind === 'conflict') setSaveError('conflict')
    else if (kind === 'missing') setSaveError('missing')
  }

  // ‘구성 제안 받기’·‘다른 방향 제안 받기’: 0~2단계 입력 확인 → 미저장 입력이 있으면 D-WK-04로 먼저 저장 → 그 응답의 version으로 EP-WC-01(새 키).
  // 저장 실패·충돌이면 요청하지 않는다. 진행 중인 제안이 있으면 새로 보내지 않고 진행 창을 다시 연다.
  async function requestComposition() {
    if (busy() || conflict) return
    if (compositionActive(compositionState)) return composition.controller.show()
    for (let index = 0; index < lastPreparedStep; index++) {
      const error = workStepError(index, formRef.current, product)
      if (error) return setSelectError(stepNames[index] + ' 단계: ' + error + ' 채운 뒤 구성 제안을 받을 수 있어요.')
    }
    composingRef.current = true
    setComposing(true)
    setStepError('')
    setSelectError('')
    setNotice(null)
    try {
      let work = savedRef.current
      if (formRef.current.productSelected || !sameWorkFields(formRef.current, work) || saveError || work.step !== lastPreparedStep) {
        work = await persist({ ...formRef.current, step: lastPreparedStep })
        if (!work || !mounted.current) return
      }
      applyCompositionResult(await composition.controller.start(work.version))
    } finally {
      composingRef.current = false
      if (mounted.current) setComposing(false)
    }
  }

  // 후보 고르기(EP-WC-03): 미저장 입력이 있으면 먼저 저장한 뒤, 화면이 아는 최신 작업 version으로 보낸다. 성공 응답(WorkProject)만 기준 저장본으로 삼는다.
  // 같은 작업의 저장(D-WK-04)과 같은 순서 큐를 쓰므로 앞선 저장 응답이 고른 결과를 덮지 않는다. 실패하면 저장된 구성 방향을 그대로 둔다.
  async function chooseCandidate(candidate) {
    if (busy() || conflict) return
    if (savedRef.current.concept === candidate.text && sameWorkFields(formRef.current, savedRef.current) && !formRef.current.productSelected) return
    selectingRef.current = true
    setSelecting(candidate.candidateId)
    setSelectError('')
    setStepError('')
    setNotice(null)
    try {
      if (formRef.current.productSelected || !sameWorkFields(formRef.current, savedRef.current) || saveError) {
        if (!(await persist({ ...formRef.current, step }))) return
      }
      const base = savedRef.current
      const sent = formRef.current
      savingRef.current = true
      setInflight(base.version)
      const result = await store.select(base, candidate)
      savingRef.current = false
      if (!mounted.current) return
      setInflight(null)
      if (result.error) {
        if (result.error === 'conflict' || result.error === 'missing') return setSaveError(result.error)
        if (result.error === 'notCurrent' || result.error === 'notFound') {
          setSelectError((result.error === 'notCurrent' ? '그 사이 더 최근의 구성 제안이 저장돼 이 후보는 고를 수 없어요.' : '이 후보를 서버에서 찾을 수 없어요.') +
            ' 최신 구성 제안을 다시 불러왔으니 확인한 뒤 골라 주세요. 저장된 구성 방향은 그대로예요.')
          composition.controller.load()
          return
        }
        return setSelectError(result.error + ' 저장된 구성 방향은 그대로예요.')
      }
      savedRef.current = result.work
      setSaved(result.work)
      setSaveError(null)
      setRecovered(null)
      // 요청 중에 고치지 않은 칸만 서버 값으로 맞춘다(고른 후보 본문이 구성 방향 칸에 들어간다).
      const next = { ...formRef.current }
      for (const key of Object.keys(workFields(base))) {
        if (next[key] === sent[key]) next[key] = result.work[key]
      }
      applyForm(next)
      keepRecovery(next, result.work)
      setNotice('composed')
    } finally {
      savingRef.current = false
      selectingRef.current = false
      if (mounted.current) {
        setInflight(null)
        setSelecting(null)
      }
    }
  }

  async function goNext() {
    if (busy()) return
    if (step === lastPreparedStep) return enterBody()
    if (step === bodyStep) return enterReview()
    if (step === reviewStep) return confirmReviewed()
    // 6단계: 저장 요청 없이 7단계로 간다(확정본은 이미 서버에 있다). ‘파일로 받기’면 원본처럼 7단계에서 내보내기 창을 연다
    // (7단계 제목에 초점이 간 뒤 창이 열려, 창을 닫으면 초점이 7단계 제목으로 돌아온다).
    if (step === useStep) {
      if (!descriptionDoc?.confirmedRevision || !useChoices.includes(useChoice)) return
      moveTo(doneStep)
      if (useChoice === 'download') setExporting(true)
      return
    }
    if (step === doneStep) return requestExit()
    if (step > lastPreparedStep) return
    const error = workStepError(step, form, product)
    if (error) {
      setStepError(error)
      fieldRef.current?.focus()
      return
    }
    if (!(await persist({ ...formRef.current, step: step + 1 }))) return
    setStep(step + 1)
    setStepError('')
    setNotice('saved')
  }

  // 3→4단계: 구성 방향 확인 → 바뀐 준비 정보만 D-WK-04(같은 3단계, 바뀐 것이 없으면 보내지 않음) → EP-WR-12 → 둘 다 커밋된 뒤 4단계.
  async function enterBody() {
    if (busy() || !canOpenDocument || conflict) return
    const error = workStepError(lastPreparedStep, formRef.current, product)
    if (error) {
      setStepError(error)
      fieldRef.current?.focus()
      return
    }
    enteringRef.current = true
    setEntering(true)
    setEntryError(null)
    setStepError('')
    try {
      const base = savedRef.current
      const needsSave = !!formRef.current.productSelected || !sameWorkFields(formRef.current, base) || base.step !== lastPreparedStep
      const work = needsSave ? await persist({ ...formRef.current, step: lastPreparedStep }) : base
      if (!work || !mounted.current) return
      let prepared
      try {
        prepared = await prepareWorkDocument(work.id)
      } catch (err) {
        if (!mounted.current) return
        const next = entryErrorOf(err)
        if (next.kind === 'missing') setSaveError('missing')
        else setEntryError(next)
        setNotice(null)
        return
      }
      if (!mounted.current) return
      // 같은 문서·같은 version이면 본문 입력을 그대로 이어 쓰고, 바뀌었으면 입력을 '이전 본문'으로 남긴다.
      doc.adopt(prepared.detail, work.title)
      setStep(bodyStep)
      setNotice('prepared')
    } finally {
      enteringRef.current = false
      if (mounted.current) setEntering(false)
    }
  }

  // 0~3단계로 옮길 때는 지금처럼 그 단계를 서버에 저장한다. 4단계 이후끼리·4단계에서 3단계로는 화면 위치만 바꾼다(서버 step은 이미 3).
  async function moveTo(target) {
    if (busy()) return
    // 5단계를 떠나면 그 확인은 끝난다(다시 들어오려면 ‘내용 확인하기’로 서버 글을 다시 확인한다).
    if (step === reviewStep && target !== reviewStep) doc.clearReview()
    setReviewError('')
    if (step >= lastPreparedStep && target >= lastPreparedStep) {
      setStep(target)
      setStepError('')
      setEntryError(null)
      return
    }
    if (!(await persist({ ...formRef.current, step: target }))) return
    setStep(target)
    setStepError('')
    setEntryError(null)
    setNotice('saved')
  }

  function goBack() {
    if (busy()) return
    if (step === 0) return requestExit()
    // 5·6·7단계의 이전은 4단계다(화면 위치만 바꾸며 저장·확정 요청을 보내지 않는다). 확정 뒤 6·7단계에서 5단계로 되돌아가지 않는다.
    return moveTo(step >= reviewStep ? bodyStep : step - 1)
  }

  function requestExit() {
    if (busy()) return
    setLeaveError('')
    if (dirty || doc.isDirty()) setLeaving(true)
    else navigate('/work')
  }

  // 저장하고 나가기: 바뀐 쪽만 저장하고, 둘 다 저장본과 같아졌을 때만 나간다. 본문 칸 오류는 대화상자 안에 알린다.
  async function saveAndExit() {
    if (busy()) return
    const workPending = dirty || !!saveError
    if (workPending) {
      const work = await persist({ step })
      if (!work) return setLeaving(false)
    }
    if (doc.isDirty()) {
      const result = await doc.save()
      if (!mounted.current) return
      if (!result.ok) {
        if (result.field) setLeaveError('상품 소개글 ' + (result.field === 'title' ? '제목' : '본문') + '을 저장할 수 없어 나가지 않았어요. ' + (result.message ?? '본문 단계에서 입력을 확인해 주세요.'))
        else setLeaving(false)
        return
      }
    }
    if (!formRef.current.productSelected && sameWorkFields(formRef.current, savedRef.current) && !doc.isDirty()) navigate('/work')
    else setLeaving(false)
  }

  // 명시적으로 변경을 버리고 나갈 때만 이 작업·이 문서의 임시 보관 입력을 지운다(보류 중인 이전 입력과 서버 저장본은 남긴다).
  function discardAndExit() {
    if (!recoveryLock.current) writeWorkRecovery(storage, saved.id, { input: null, stale: staleRef.current })
    doc.discardInput()
    navigate('/work')
  }

  // 최신 저장본을 다시 읽는다. 화면에서 고친 내용은 버리지 않고 '이전 입력'으로 남겨 다시 적용하거나 버릴 수 있게 한다.
  // 화면 위치는 처음 열 때와 같은 규칙(작업 step + 문서 상태)으로 다시 정한다. 문서 조회가 실패하면 아무것도 바꾸지 않는다.
  async function reload() {
    if (busy()) return
    let latest
    let detail = null
    try {
      latest = await getWork(saved.id)
      if (needsWorkDocument(latest)) detail = await getWorkDocument(latest.id)
    } catch (err) { setStepError(err.message); return }
    if (!mounted.current) return
    if (dirty) applyStale({ baseVersion: savedRef.current.version, fields: formRef.current, at: new Date().toISOString() })
    savedRef.current = latest
    setSaved(latest)
    applyForm(workFields(latest))
    doc.adopt(detail, latest.title)
    // 화면 위치는 실제로 화면 기준이 된 문서로 정한다(늦게 온 오래된 문서는 adopt가 무시한다).
    setStep(workEntryStep(latest, doc.currentDetail()))
    setSaveError(null)
    setEntryError(null)
    setStepError('')
    setRecovered(null)
    keepRecovery(workFields(latest), latest)
    setNotice('reloaded')
    setSelectError('')
    composition.controller.load()
  }

  // 7단계 ‘파일 내보내기’: 서버 확정본을 내보내기 창이 다시 확인한다(읽기만 함).
  function openExport() {
    if (busy() || !descriptionDoc?.confirmedRevision) return
    setExporting(true)
  }

  // 내보내기 창이 읽은 문서(EP-WR-03)가 화면 기준보다 새로우면(다른 탭의 수정·확정, AI 초안 작업) 알리기만 한다.
  // 편집 칸·기준 저장본은 바꾸지 않는다(늦게 온 조회가 화면의 최신 상태를 덮지 않음). 사용자가 ‘최신 상태 불러오기’를 누를 때만 다시 읽는다.
  function noteServerRead(latest) {
    const current = doc.currentDetail()
    if (!current || latest.document.contentDocumentId !== current.document.contentDocumentId) return
    if (BigInt(latest.document.version) > BigInt(current.document.version)) setServerAhead(prev => prev && BigInt(prev) >= BigInt(latest.document.version) ? prev : latest.document.version)
  }

  // 본문 충돌 뒤 '최신 본문 불러오기'(EP-WR-03). 화면에서 고친 본문은 '이전 본문'으로 남는다.
  async function reloadDocument() {
    if (busy()) return
    if (await doc.reload(saved.title)) setNotice('reloaded')
  }

  // 반영 여부를 모르는 본문 저장을 다시 보내지 않고 재조회로만 확인한다.
  async function recheckDocument() {
    if (busy()) return
    if ((await doc.recheck()).ok) setNotice('saved')
  }

  // 기록에만 남은 초안 보기(EP-WR-07). 진행 대화상자에서 열었으면 그 대화상자는 닫는다(서버 작업에는 영향 없음).
  function viewDraft(jobId, revisionId) {
    if (busy()) return
    generation.controller.dismiss()
    doc.openDraft(jobId, revisionId)
  }

  // 버전 기록의 ‘내용 보기’(EP-WR-07). AI 초안은 그 작업 ID로 열어 기존 ‘이 초안 쓰기’(EP-WR-09)를 쓰고,
  // 직접 작성본(MANUAL_EDIT)·검토 반영본(REVIEW_APPLIED)은 작업 ID 없이 목록의 출처를 넘겨 읽기만 한다(상세 응답의 출처와 같아야 보인다).
  function viewRevision(row) {
    if (busy()) return
    const ai = row.sourceType === 'AI_GENERATED'
    doc.openDraft(ai ? row.aiJobId : null, row.contentRevisionId, 'history', ai ? undefined : row.sourceType)
  }

  // ‘이 초안 쓰기’(EP-WR-09). 고친 본문을 먼저 저장하는 경우 기존 저장 함수(EP-WR-08)를 쓴다. 고르면 그 작업의 결과는 처리가 끝난 것이다.
  async function selectDraft(mode) {
    if (busy() || selectBlocked) return
    const jobId = doc.draftView?.jobId
    if (await doc.selectDraft(mode, saved.title)) {
      if (mounted.current) setNotice('selected')
      generation.controller.acknowledge(jobId)
    }
  }

  async function recheckSelect() {
    if (busy()) return
    const jobId = doc.draftView?.jobId
    if (await doc.recheckSelect(saved.title)) {
      if (mounted.current) setNotice('selected')
      generation.controller.acknowledge(jobId)
    }
  }

  // 결과 안내 닫기. 기록에만 남은 초안 안내를 닫으면 같은 결과를 다시 알리지 않는다(초안은 서버 버전 기록에 그대로 있다).
  function dismissGenerated() {
    const jobId = doc.generated?.jobId
    doc.dismissGenerated()
    if (jobId) generation.controller.acknowledge(jobId)
  }

  function setDocumentField(key, value) {
    doc.setField(key, value)
    setNotice(null)
    setReviewError('')
    // 4단계로 돌아온 확정 결과 안내(서버 글이 바뀌어 확정하지 않음 등)는 다시 고치기 시작하면 닫는다.
    if (doc.confirmIssue) doc.clearReview()
  }

  function discardRecovered() {
    applyForm(workFields(savedRef.current))
    setRecovered(null)
    keepRecovery(workFields(savedRef.current))
  }

  function applyStaleInput() {
    const previous = staleRef.current
    applyStale(null)
    applyForm(previous.fields)
    setRecovered(previous.at)
    keepRecovery(previous.fields)
    setStepError('')
    setNotice(null)
  }

  function discardStale() {
    applyStale(null)
    keepRecovery()
  }

  function clearUnreadableRecovery() {
    recoveryLock.current = false
    const error = writeWorkRecovery(storage, saved.id, {})
    setRecoveryIssue(error)
    if (!error) keepRecovery()
  }

  const productLabel = (fields) => fields.productId ? findProduct(data, fields.productId)?.name.trim() || '상품 기록 없음' : '선택 안 함'

  const productName = (productId) => productId ? findProduct(data, productId)?.name.trim() || '' : ''
  const productChangedText = (documentProductId) => {
    const name = productName(documentProductId)
    return '이 소개글은 이전에 고른 상품' + (name ? '(‘' + name + '’)' : '') + '으로 작성했어요. 0단계에서 상품을 되돌리거나 새 작업을 만들어 주세요. 기존 소개글은 지우거나 바꾸지 않았어요.'
  }
  const documentError = doc.error?.kind
  let status
  let statusAction = null
  if (doc.saving === 'check') status = '서버의 상품 소개글을 확인하는 중이에요'
  else if (doc.saving === 'select') status = '기록에 남은 초안을 현재 글로 고르는 중이에요'
  else if (doc.saving === 'confirm') status = '이 버전을 확정하는 중이에요'
  else if (applying) status = '선택한 제안을 반영하는 중이에요'
  else if (reviewing && !saving) status = '확인할 글과 상품 정보를 서버에서 확인하는 중이에요'
  else if (saving) status = '저장하는 중이에요'
  else if (entering) status = '상품 소개글 문서를 준비하는 중이에요'
  else if (conflict) status = '저장을 멈췄어요 · 화면의 입력은 그대로예요'
  else if (documentError && documentError !== 'productChanged' && documentStopKinds.includes(documentError)) status = '본문 저장을 멈췄어요 · 화면의 입력은 그대로예요'
  else if (saveError) {
    status = '저장하지 못했어요 · 마지막 저장본은 ' + savedAt
    statusAction = <button type="button" className={focus.saveAction} onClick={saveNow}>다시 저장하기</button>
  } else if (documentError && documentError !== 'productChanged') {
    status = '본문을 저장하지 못했어요 · 화면의 입력은 그대로예요'
    statusAction = <button type="button" className={focus.saveAction} onClick={saveNow}>지금 저장하기</button>
  } else if (anyDirty) {
    status = (dirty ? '저장하지 않은 변경이 있어요' : '저장하지 않은 본문 변경이 있어요') + ' · ' +
      ((dirty && recoveryIssue) || (doc.dirty && doc.issue) ? '임시 보관도 하지 못했어요' : '이 탭에만 임시 보관 중이며 저장된 것은 아니에요')
    if (dirty || documentSavable) statusAction = <button type="button" className={focus.saveAction} onClick={saveNow}>지금 저장하기</button>
  } else if (notice === 'saved') status = '저장했어요 · ' + savedAt + ' · 서버에 저장'
  else if (notice === 'reloaded') status = '최신 저장본을 불러왔어요 · ' + savedAt
  else if (notice === 'prepared') status = '상품 소개글 문서를 준비했어요 · 서버에 저장'
  else if (notice === 'selected') status = '기록에 남은 초안을 현재 글로 골랐어요 · ' + savedAt + ' · 서버에 저장'
  else if (notice === 'confirmed') status = '확정했어요 · ' + savedAt + ' · 서버에 저장'
  else if (notice === 'composed') status = '구성을 골랐어요 · ' + savedAt + ' · 서버에 저장'
  else if (notice === 'reviewChanged') status = '서버의 최신 글을 불러왔어요 · 다시 확인해 주세요'
  else if (notice === 'appliedThenChanged') status = '서버의 최신 글을 불러왔어요 · 다시 확인해 주세요'
  else status = '마지막 저장 · ' + savedAt + ' · 서버에 저장'

  const alerts = <>
    {conflict === 'changed' && <div className={focus.alert} role="alert">
      <p>다른 탭에서 이 작업이 저장됐어요. 그 변경을 덮어쓰지 않도록 이 화면에서는 저장을 멈췄어요.{dirty && ' 최신 저장본을 불러와도 이 화면에서 고친 내용은 ‘이전 입력’으로 남아 다시 적용하거나 버릴 수 있어요.'}</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={reload} disabled={saving}>최신 저장본 불러오기</button></div>
    </div>}
    {conflict === 'missing' && <div className={focus.alert} role="alert">
      <p>이 작업의 저장본을 서버에서 찾을 수 없어 저장을 멈췄어요. 화면의 입력은 그대로이니 필요한 내용은 복사해 두세요. 잘못된 주소로 새 작업을 만들지는 않아요.</p>
    </div>}
    {readError && !conflict && <div className={focus.alert} role="alert">{readError.message} <Button onClick={retryRead}>다시 불러오기</Button></div>}
    {saveError && !conflict && <div className={focus.alert} role="alert">
      <p>{saveError} 화면 입력은 그대로예요.</p>
      <button type="button" className={focus.saveAction} onClick={saveNow}>다시 저장하기</button>
    </div>}
    {recoveryIssue && <div className={focus.alert} role="alert">
      <p>{recoveryIssueMessages[recoveryIssue]}</p>
      {recoveryIssue === 'unreadable' && <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={clearUnreadableRecovery}>읽을 수 없는 임시 보관 입력 지우기</button></div>}
    </div>}
    {stale && <div className={focus.recovery} role="status">
      <p>이 탭에 임시 보관한 이전 입력이 있어요({formatSavedAt(stale.at)}). 그 뒤 최신 저장본이 바뀌어 자동으로 채우지 않았어요. 바꾸면 화면의 입력만 바뀌고, 저장해야 최신 저장본을 대신해요.</p>
      <Summary rows={[['작업 이름', stale.fields.title], ['사용할 상품', productLabel(stale.fields)], ['전하고 싶은 이야기', stale.fields.context], ['구성 방향', stale.fields.concept]]} />
      <div className={focus.alertActions}>
        <button type="button" className={focus.saveAction} onClick={applyStaleInput}>이전 입력으로 바꾸기</button>
        <button type="button" className={focus.saveAction} onClick={discardStale}>이전 입력 버리기</button>
      </div>
    </div>}
    {recovered && dirty && <div className={focus.recovery} role="status">
      <p>이 탭에 임시 보관한 미저장 입력({formatSavedAt(recovered)})을 다시 채웠어요. 아직 저장하지 않았어요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={discardRecovered}>복구한 입력 버리기</button></div>
    </div>}
    {descriptionDoc && <DocumentAlerts doc={doc} showFieldSummary={step !== bodyStep} onReload={reloadDocument} onRecheck={recheckDocument} onRetry={saveNow}
      generation={{ onView: viewDraft, onDismiss: dismissGenerated, canView: canViewDraft, canSelect: canViewDraft && !selectBlocked }} />}
    {entryError && !conflict && <div className={focus.alert} role="alert">
      {entryError.kind === 'unknown' && <>
        <p>{entryError.message} 다시 시도하면 이미 준비된 문서가 있을 때 그 문서를 그대로 받아요. 문서를 여러 개 만들지 않아요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={enterBody} disabled={saving || entering}>다시 시도</button></div>
      </>}
      {entryError.kind === 'productChanged' && <>
        <p>{productChangedText(entryError.documentProductId)}</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => moveTo(0)} disabled={saving || entering}>상품 단계로 돌아가기</button></div>
      </>}
      {entryError.kind === 'product' && <>
        <p>{entryError.message} 상품 단계에서 소개할 상품과 소재·가격을 확인해 주세요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => moveTo(0)} disabled={saving || entering}>상품 단계로 돌아가기</button></div>
      </>}
      {entryError.kind === 'incomplete' && <>
        <p>서버에 저장된 작업에 앞 단계의 필수 항목이 비어 있어요{entryError.labels.length ? '(' + entryError.labels.join(', ') + ')' : ''}. 해당 단계에서 채운 뒤 다시 시도해 주세요.</p>
        {entryError.target < step && <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => moveTo(entryError.target)} disabled={saving || entering}>{stepNames[entryError.target]} 단계로 돌아가기</button></div>}
      </>}
      {entryError.kind === 'type' && <p>이 결과물 유형은 아직 본문 단계를 열 수 없어요. 상품 소개 페이지 작업에서 본문을 작성할 수 있어요.</p>}
      {entryError.kind === 'request' && <p>서버가 문서 준비 요청의 형식이 올바르지 않다고 답했어요. 문서는 만들어지지 않았어요. 화면을 새로고침한 뒤 다시 시도해 주세요.</p>}
      {entryError.kind === 'failed' && <p>{entryError.message} 문서는 만들어지지 않았어요.</p>}
    </div>}
    {stepError && <p id="work-step-error" className={focus.alert} role="alert">{stepError}</p>}
    {notice === 'reviewChanged' && step === bodyStep && <div className={focus.alert} role="alert">
      <p>확인 화면을 열기 전에 다른 곳(다른 탭이나 AI 초안 작업)에서 이 상품 소개글이 바뀌었어요. 서버의 최신 글을 편집 칸에 불러왔으니 내용을 보고 다시 ‘내용 확인하기’를 눌러 주세요.</p>
    </div>}
    {notice === 'appliedThenChanged' && step === bodyStep && <div className={focus.alert} role="alert">
      <p>선택한 제안은 이미 반영됐고, 그 뒤 다른 곳에서 이 상품 소개글이 바뀌었어요. 서버의 최신 글을 편집 칸에 불러왔으니 내용을 보고 다시 ‘내용 확인하기’를 눌러 주세요.</p>
    </div>}
    {reviewState.finished && step !== reviewStep && <p className={focus.recovery} role="status">
      v{reviewState.finished.revisionNo} 검토가 끝났어요. 내용 확인 단계에서 볼 수 있어요.</p>}
    {reviewError && step === bodyStep && <p className={focus.alert} role="alert">{reviewError}</p>}
    {descriptionDoc && <ConfirmNotice issue={doc.confirmIssue} step={step} handlers={{ onRecheck: recheckConfirm, busy: saving }} />}
    {descriptionDoc && serverAhead && BigInt(serverAhead) > BigInt(descriptionDoc.document.version) && <div className={focus.alert} role="alert">
      <p>다른 곳(다른 탭이나 AI 초안 작업)에서 이 상품 소개글이 바뀌었어요. 이 화면의 확정본·현재 글 정보는 그 전 상태이며, 몰래 바꾸지 않았어요. ‘최신 상태 불러오기’로 서버의 최신 상태를 확인해 주세요.{doc.dirty ? ' 편집 칸에서 고친 내용은 지우지 않고 ‘이전 본문’으로 남겨요.' : ''}</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={reloadDocument} disabled={saving}>최신 상태 불러오기</button></div>
    </div>}
  </>

  // 4단계 ‘초안 받기’ 버튼과 곁의 안내. 진행 중인 작업의 대화상자를 닫았으면 다시 볼 수 있게 한다.
  const jobTag = generationState.entry?.job ? (generationState.entry.job.simulated ? '모의 생성' : 'AI 생성') : '접수됨'
  const draftButton = {
    disabled: !canDraft,
    onClick: requestDraft,
    note: productMismatch ? '상품이 바뀐 작업이라 초안을 받을 수 없어요. 상품 단계를 확인해 주세요.'
      : documentError && documentStopKinds.includes(documentError) ? '본문 저장을 멈춘 상태라 초안을 받을 수 없어요. 위 안내를 먼저 확인해 주세요.'
        : generating || generationState.acceptance ? '초안을 만드는 중이라 새로 받을 수 없어요.'
          : '서버가 저장된 상품 정보·작업 내용으로 초안을 만들어 새 버전으로 저장해요. 그 초안이 현재 글이 되면 편집 칸에 채우고, 고치던 입력은 지우지 않고 ‘이전 본문’으로 남겨요. 확정본은 바꾸지 않아요.',
    active: generating && generationState.dismissed ? '초안을 만드는 중이에요(' + jobTag + '). 화면을 떠나도 서버에서 계속돼요.' : '',
    onShow: generation.controller.show,
  }

  // 5단계 ‘문맥 검토 받기’ 버튼 상태와 꺼진 이유(DESIGN.md). 검토 진행 중에도 확정·이전으로는 막지 않는다(RU-06).
  const activeReview = reviewActive(reviewState)
  const refixing = doc.reviewApplied?.phase === 'refixing'
  const reviewBusy = saving || reviewing || applying || refixing
  const reviewTargetInvalid = !doc.review || !doc.reviewValid
  const reviewRequest = {
    label: reviewState.shown && doc.review && reviewState.shown.review.contentRevisionId === doc.review.revisionId ? '다시 검토 받기' : '문맥 검토 받기',
    disabled: reviewTargetInvalid || productMismatch || activeReview || reviewBusy,
    reason: reviewTargetInvalid && !refixing ? '확인한 글이 바뀌어 검토할 수 없어요. 본문 단계에서 다시 확인해 주세요.'
      : productMismatch ? '상품이 바뀐 작업이라 검토할 수 없어요.'
        : activeReview ? '검토를 진행하고 있어요. 검토가 끝나기 전에 확정해도 돼요. 결과는 검토 기록에 남아요.'
          : reviewBusy ? '다른 저장을 처리하는 중이에요.' : '',
  }

  let body
  if (step === 0) {
    body = <>
      {!products.length && <p className={focus.notice}>소개할 상품의 이름과 소재를 등록해 주세요.</p>}
      <div className={focus.choiceGrid} role="group" aria-label="소개할 상품 선택" aria-describedby={stepError ? 'work-step-error' : undefined}>
        {products.map((item) => <ProductOption key={item.id} product={item} pressed={form.productId === item.id} onSelect={() => setField('productId', item.id)} />)}
        <div className={focus.choiceItem}>
          <button type="button" className={focus.option + ' ' + focus.productOption} aria-pressed={form.productId === null} onClick={() => {
            if (form.productId !== null) setField('productId', null)
          }}>
            <span className={focus.optionMain}>
              <span className={focus.productPhoto}><WorkIcon kind="work" /></span>
              <span className={focus.optionCopy}><strong>상품 없이 임시 저장</strong><small>나중에 상품을 선택하고 다음 단계로 갈 수 있어요.</small></span>
              <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
            </span>
          </button>
        </div>
      </div>
      {form.productId && !product && <p className={focus.notice}>선택했던 상품을 문답 자료에서 찾을 수 없어요. 소개할 상품을 다시 골라 주세요.</p>}
      <div className={focus.productLinks}>
        <LinkButton to="/questions/products" target="_blank" rel="noopener" variant="secondary">상품 등록하기 <small>(새 탭)</small></LinkButton>
        {product && <LinkButton to={'/questions/products/' + encodeURIComponent(product.id)} target="_blank" rel="noopener" variant="secondary">상품 정보 보완하기 <small>(새 탭)</small></LinkButton>}
      </div>
      <p className={focus.actionNote}>새 탭에서 상품을 저장했다면 이 작업을 새로고침해 주세요.</p>
      <More label="불러오는 브랜드 기준">
        <Summary rows={[['공방', workshop || '공방 이름 없음'], ['브랜드 버전', brandDocument ? 'v' + brandDocument.latestVersion : '확정본 없음']]} />
      </More>
    </>
  } else if (step === 1) {
    body = <>
      <TextField id="work-title" label="작업 이름" value={form.title} onChange={(value) => setField('title', value)} placeholder="예: 칠보 팔찌, 겨울 선물 소개" error={stepError} errorId="work-step-error" inputRef={fieldRef} />
      <Summary rows={[['결과물', saved.type], ['사용할 상품', product?.name.trim() || (form.productId ? '상품 기록 없음' : '브랜드 자료')], ['공방', workshop]]} />
    </>
  } else if (step === 2) {
    body = <>
      <TextField id="work-context" label="전하고 싶은 이야기" multiline value={form.context} onChange={(value) => setField('context', value)} placeholder="예: 작은 선물을 찾는 분께 직접 구운 칠보의 색과 제작 과정을 소개하고 싶어요." error={stepError} errorId="work-step-error" inputRef={fieldRef} />
      <More label="입력한 자료 확인"><Summary rows={[['상품', product?.name.trim() || workshop], ['소재', product?.material.trim() || '상품 미연결']]} /></More>
    </>
  } else if (step === lastPreparedStep) {
    const composingNow = composing || compositionActive(compositionState)
    const compositionNote = composingNow ? '구성 제안을 만드는 중이라 새로 받을 수 없어요.'
      : conflict ? '저장을 멈춘 상태라 구성 제안을 받을 수 없어요. 위 안내를 먼저 확인해 주세요.'
        : '지금까지의 입력을 먼저 저장하고, 서버가 저장된 상품 정보와 작업 내용으로 구성 제안 3개를 만들어요. 고르기 전에는 구성 방향을 바꾸지 않아요.'
    body = <>
      {compositionState.load === 'failed' && <div className={focus.alert} role="alert">
        <p>{compositionState.loadError?.missing ? '이 작업을 서버에서 찾을 수 없어 구성 제안을 불러오지 못했어요.' : '저장된 구성 제안을 불러오지 못했어요.'} 직접 적은 구성 방향은 그대로 저장할 수 있어요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => composition.controller.load()}>다시 불러오기</button></div>
      </div>}
      {selectError && <p className={focus.alert} role="alert">{selectError}</p>}
      {candidates.length > 0 && <>
        <p className={focus.notice} id="work-composition-note">
          {(compositionSuggestions.simulated ? '모의 생성 · ' : 'AI 생성 · ') + formatSavedAt(compositionSuggestions.createdAt) + '에 받은 구성 제안이에요.'}
          {compositionSuggestions.sourceChanged && ' 제안을 받은 뒤 상품 정보나 작업 내용이 바뀌었어요. 지금 입력에 맞는 제안이 필요하면 다른 방향 제안을 받아 주세요.'}
          {!compositionSuggestions.simulated && ' AI가 만든 제안이니 내용을 확인해 주세요.'}
        </p>
        <div className={focus.options} role="group" aria-label="구성 제안" aria-describedby="work-composition-note">
          {candidates.map((candidate) => <button key={candidate.candidateId} type="button" className={focus.option} aria-pressed={saved.concept === candidate.text}
            aria-busy={selecting === candidate.candidateId || undefined} disabled={saving || entering || composing || !!selecting || !!conflict} onClick={() => chooseCandidate(candidate)}>
            <span className={focus.optionMain}>
              <span className={focus.optionCopy}>
                <strong>{candidate.title}</strong>
                <small className={focus.candidateText}>{candidate.text}</small>
                {candidate.reason && <small>{candidate.reason}</small>}
              </span>
              <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
            </span>
          </button>)}
        </div>
      </>}
      <TextField id="work-concept" label="구성 방향" multiline value={form.concept} onChange={(value) => setField('concept', value)} placeholder="예: 소재의 특징 → 만드는 과정 → 선물로 쓰는 장면" error={stepError} errorId="work-step-error" inputRef={fieldRef} />
      <section className={focus.conceptExample} aria-labelledby="work-concept-example">
        <h2 id="work-concept-example"><WorkIcon kind="document" />{candidates.length ? '다른 방향' : '구성 예시'}</h2>
        {!candidates.length && <ol><li>소재의 특징</li><li>만드는 과정</li><li>사용하는 장면</li></ol>}
        <div>
          <button type="button" className={focus.inlineButton} onClick={requestComposition} disabled={saving || entering || composingNow || !!selecting || !!conflict}
            aria-busy={composingNow || undefined} aria-describedby="work-suggest-note">{candidates.length ? '다른 방향 제안 받기' : '구성 제안 받기'}</button>
          <p id="work-suggest-note">{compositionNote}</p>
          {compositionActive(compositionState) && compositionState.dismissed &&
            <button type="button" className={focus.inlineButton} onClick={composition.controller.show}>진행 상황 보기</button>}
        </div>
      </section>
      {canOpenDocument
        ? <p id="work-next-note" className={focus.notice}>‘본문 작성하기’를 누르면 지금까지의 준비 정보를 저장하고, 이 작업의 상품 소개글 문서를 서버에 준비한 뒤 본문 단계로 넘어가요.</p>
        : <p id="work-next-note" className={focus.notice}>본문 작성은 지금은 ‘상품 소개 페이지’ 작업에서만 열려요. 지금까지 입력한 준비 정보는 ‘지금 저장하기’나 ‘나중에 이어하기’로 저장해 두세요.</p>}
    </>
  } else if (step === doneStep) {
    body = <>
      {productMismatch && <p className={focus.alert} role="alert">{productChangedText(descriptionDoc.document.productId)}</p>}
      <DoneStep work={saved} detail={descriptionDoc} actions={{ onEdit: () => moveTo(bodyStep), onExport: openExport, busy: saving }}
        history={descriptionDoc && <RevisionHistory key={descriptionDoc.document.contentDocumentId} documentId={descriptionDoc.document.contentDocumentId} detail={descriptionDoc}
          tick={doc.revisionsTick} onView={viewRevision} viewDisabled={!canViewDraft} />} />
    </>
  } else if (step === reviewStep) {
    body = <>
      {productMismatch && <div className={focus.alert} role="alert">
        <p>{productChangedText(documentError === 'productChanged' ? doc.error.documentProductId : descriptionDoc.document.productId)} 그동안 이 소개글은 확정할 수 없어요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => moveTo(0)} disabled={saving}>상품 단계로 돌아가기</button></div>
      </div>}
      <ReviewStep review={doc.review} valid={doc.reviewValid} current={descriptionDoc?.currentRevision ?? null} confirmed={descriptionDoc?.confirmedRevision ?? null}
        generating={generating} onBack={() => moveTo(bodyStep)} busy={saving || applying} applied={doc.reviewApplied}
        panel={descriptionDoc && doc.review && <ContentReviewPanel state={reviewState} target={doc.review} request={reviewRequest}
          applyBlocked={applyBlock(reviewState.shown, doc.review, { valid: doc.reviewValid, productMismatch })} busy={reviewBusy} active={activeReview}
          handlers={{
            onStart: startReview,
            onShowDialog: contentReview.controller.showDialog,
            onRetryLoad: () => (reviewState.shown ? contentReview.controller.reloadShown() : contentReview.controller.loadFor(doc.review.revisionId)),
            onDecide: (suggestion, decision) => contentReview.controller.decide(suggestion, decision),
            onApply: applySuggestions,
            onLoadHistory: (page) => contentReview.controller.loadHistory(page),
            onOpen: (reviewId) => contentReview.controller.open(reviewId),
          }} />} />
    </>
  } else if (step === useStep) {
    body = <UseStep confirmed={descriptionDoc?.confirmedRevision ?? null} choice={useChoice} onChoose={setUseChoice} />
  } else {
    // 4단계. 서버 문서의 현재 글을 편집하고 EP-WR-08로 저장한다. 확정본은 따로 보이고, 전체 버전 기록(EP-WR-06)을 펼쳐 볼 수 있다.
    body = <>
      {productMismatch && <div className={focus.alert} role="alert">
        <p>{productChangedText(documentError === 'productChanged' ? doc.error.documentProductId : descriptionDoc.document.productId)} 그동안 본문은 고치거나 저장할 수 없어요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => moveTo(0)} disabled={saving}>상품 단계로 돌아가기</button></div>
      </div>}
      {descriptionDoc
        ? <>
          <DocumentStep doc={doc} locked={productMismatch} onField={setDocumentField} titleRef={documentTitleRef} bodyRef={documentBodyRef} draft={draftButton} />
          <RevisionHistory key={descriptionDoc.document.contentDocumentId} documentId={descriptionDoc.document.contentDocumentId} detail={descriptionDoc}
            tick={doc.revisionsTick} onView={viewRevision} viewDisabled={!canViewDraft} />
        </>
        : <p className={focus.notice}>이 작업의 상품 소개글 문서를 불러오지 못했어요. 이전 단계에서 ‘본문 작성하기’를 다시 눌러 주세요.</p>}
    </>
  }

  let nextState
  if (step < lastPreparedStep) nextState = { disabled: saving || !!conflict }
  else if (step === lastPreparedStep) nextState = { disabled: saving || entering || !!conflict || !canOpenDocument, describedBy: 'work-next-note' }
  else if (step === doneStep) nextState = { disabled: saving }
  else if (step === reviewStep) nextState = { disabled: saving || reviewing || applying || refixing || !doc.reviewValid || productMismatch || documentStopKinds.includes(documentError),
    describedBy: doc.review ? 'work-confirm-note' : undefined }
  else if (step === useStep) nextState = { disabled: saving || !useChoices.includes(useChoice) || !descriptionDoc?.confirmedRevision,
    describedBy: descriptionDoc?.confirmedRevision ? 'work-use-next-note' : undefined }
  else nextState = { disabled: saving || reviewing || !descriptionDoc || productMismatch || documentStopKinds.includes(documentError),
    describedBy: descriptionDoc ? 'work-body-note' : undefined }

  // 대화상자(초안 진행·확인·버전 보기·내보내기·나가기)는 셸의 형제로 그려지므로, 셸과 같은 MAIN 테마를 상속하도록 상자 없는 범위(display: contents)로 감싼다.
  return <div className={focus.scope} data-depth-theme="main">
    <WorkFocusShell name={saved.type + ' 만들기'} workTitle={saved.title.trim()} step={step} total={workStepTotal} title={copy.title} description={copy.description}
      screen={step === 0 || step === useStep ? 'choices' : step === doneStep ? 'complete' : 'writing'} focusKey={saved.id + ':' + step} alert={alerts} onExit={requestExit}
      back={{ label: step ? '이전으로' : '목록으로', onClick: goBack, busy: saving }}
      next={{ label: copy.next, onClick: goNext, busy: saving || entering || reviewing, ...nextState }}
      status={status} statusAction={statusAction}>
      {body}
    </WorkFocusShell>
    {step === lastPreparedStep && <CompositionGenerationDialog state={compositionState} handlers={{
      onRetrySame: () => composition.controller.retrySame().then(applyCompositionResult),
      onDrop: composition.controller.dropAcceptance,
      onAgain: () => { composition.controller.dismiss(); requestComposition() },
      onCancel: () => composition.controller.cancel(),
      onHide: composition.controller.dismiss,
      onRetryRefresh: () => composition.controller.retryRefresh(),
      onMove: (target) => { composition.controller.dismiss(); moveTo(target) },
      againDisabled: saving || entering || !!conflict,
    }} />}
    {descriptionDoc && <DocumentGenerationDialog state={generationState} handlers={{
      onRetrySame: () => generation.controller.retrySame().then(applyGenerationResult),
      onDrop: generation.controller.dropAcceptance,
      onAgain: () => { generation.controller.dismiss(); requestDraft() },
      onCancel: () => generation.controller.cancel(),
      onHide: generation.controller.dismiss,
      onRetryRefresh: () => generation.controller.retryRefresh(),
      againDisabled: !draftReady,
      onViewDraft: viewDraft,
      viewDisabled: !canViewDraft,
      resultNote: resultNotes[doc.generated?.jobId === generationState.jobId ? (doc.behind ? 'kept' : doc.generated?.kind) : ''] ?? '',
    }} />}
    {descriptionDoc && <ReviewGenerationDialog state={reviewState} handlers={{
      onRetrySame: () => contentReview.controller.retrySame().then(applyReviewResult),
      onDrop: contentReview.controller.dropAcceptance,
      onAgain: () => { contentReview.controller.dismiss(); startReview() },
      onCancel: () => contentReview.controller.cancel(),
      onHide: contentReview.controller.dismiss,
      onRetryRefresh: () => contentReview.controller.retryRefresh(),
      onBack: () => { contentReview.controller.dismiss(); moveTo(bodyStep) },
      onProduct: () => { contentReview.controller.dismiss(); moveTo(0) },
      againDisabled: step !== reviewStep || reviewTargetInvalid || productMismatch || reviewBusy,
      atReview: step === reviewStep,
    }} />}
    {descriptionDoc && doc.draftView && <GeneratedDraftDialog view={doc.draftView} dirty={doc.dirty} staleBlocks={doc.staleBlocks}
      busy={doc.saving !== null || saving} blocked={selectBlocked} onSelect={selectDraft} onRecheck={recheckSelect}
      onRetry={() => doc.openDraft(doc.draftView.jobId, doc.draftView.revisionId, doc.draftView.origin, doc.draftView.expectedType)} onClose={doc.closeDraft} />}
    {exporting && descriptionDoc?.confirmedRevision && <DescriptionExportDialog documentId={descriptionDoc.document.contentDocumentId} workId={saved.id}
      shown={descriptionDoc.confirmedRevision} onServerRead={noteServerRead} onClose={() => setExporting(false)} />}
    {draftPrompt && <Dialog title="초안을 받기 전에 확인해 주세요" onClose={() => { if (!drafting) setDraftPrompt(false) }}
      actions={<>
        <Button variant="quiet" disabled={drafting} onClick={() => setDraftPrompt(false)}>돌아가기</Button>
        <Button variant="secondary" disabled={drafting} onClick={draftWithoutSave}>저장하지 않고 초안 받기</Button>
        <Button disabled={drafting} onClick={saveThenDraft} aria-busy={drafting || undefined}>저장 후 초안 받기</Button>
      </>}>
      <p>저장하지 않은 변경이 있어요. 초안은 서버에 저장된 상품 정보와 작업 내용으로 만들고, 서버에 새 버전으로 저장해요.</p>
      {doc.dirty && <p>고친 상품 소개글 제목·본문을 먼저 저장하면 그 글이 버전 기록에 남아요. 저장하지 않고 받으면 고친 내용은 지우지 않고 이 탭에 임시 보관해요. 새 초안이 현재 글이 되면 편집 칸에는 초안을 채우고, 고친 내용은 ‘이전 본문’으로 남겨 다시 바꾸거나 버릴 수 있어요.</p>}
      {dirty && <p>고친 작업 준비 정보(작업 이름·이야기·구성 방향 등)는 저장해야 초안에 쓰여요. 저장하지 않으면 마지막 저장본({savedAt})으로 만들어요.</p>}
      {draftPromptError && <p className={focus.alert} role="alert">{draftPromptError}</p>}
    </Dialog>}
    {leaving && <Dialog title="저장하지 않은 변경이 있어요" onClose={() => setLeaving(false)}
      actions={<>
        <Button variant="quiet" onClick={() => setLeaving(false)}>계속 작성하기</Button>
        <Button variant="secondary" disabled={saving} onClick={discardAndExit}>저장하지 않고 나가기</Button>
        {!conflict && !(doc.dirty && !documentSavable) && <Button disabled={saving} onClick={saveAndExit} aria-busy={saving || undefined}>저장하고 나가기</Button>}
      </>}>
      <p>지금 나가면 이 화면에서 고친 {dirty && doc.dirty ? '작업 준비 정보와 상품 소개글' : doc.dirty ? '상품 소개글 제목·본문' : '내용'}은 저장되지 않고, 서버에 저장한 마지막 저장본({savedAt})이 남아요.</p>
      {leaveError && <p className={focus.alert} role="alert">{leaveError}</p>}
    </Dialog>}
  </div>
}

function MessageScreen({ title, description, children }) {
  const navigate = useNavigate()
  return <WorkFocusShell name="제작 작업" title={title} description={description} screen="summary" focusKey={title}
    back={{ label: '목록으로', onClick: () => navigate('/work') }} status="제작 작업은 서버에 저장돼요.">
    {children}
  </WorkFocusShell>
}

// 문서 조회가 필요 없는 작업(0~2단계, 상품 소개 페이지가 아닌 유형)은 요청하지 않는다.

// 작업을 연 뒤 재개 위치를 정하려고 작업의 문서(EP-WR-13)를 한 번 읽는다. 조회 실패는 ‘문서 없음’으로 보지 않고,
// 작업·문서·임시 보관 입력을 건드리지 않은 채 다시 불러오기를 안내한다(새 문서를 만들지 않는다).
function OpenedWork({ work, query, store }) {
  const { getWorkDocument } = store.session.api
  const readOpenedDocument = useCallback(workId => workId ? getWorkDocument(workId) : Promise.resolve(null), [getWorkDocument])
  const documentQuery = useServerRead(readOpenedDocument, needsWorkDocument(work) ? work.id : null)
  const [entry, setEntry] = useState(() => needsWorkDocument(work) ? null : { document: null })
  const loaded = !documentQuery.loading && !documentQuery.error
  if (loaded && !entry) setEntry({ document: documentQuery.value })
  if (entry) return <WorkEditor initial={work} initialDocument={entry.document} stored={query.value} store={store}
    readError={query.error} retryRead={query.retry} />
  if (documentQuery.loading) return <MessageScreen title="작업을 불러오고 있어요." description="이 작업의 상품 소개글 문서를 확인하고 있어요." />
  if (documentQuery.error?.kind === 'http' && documentQuery.error.status === 404) return <MessageScreen title="작업을 찾을 수 없어요." description="작업 목록에서 다시 선택해 주세요." />
  return <MessageScreen title="상품 소개글 문서를 확인하지 못했어요." description={documentQuery.error?.message + ' 작업과 문서는 그대로예요. 문서가 없다고 보고 새로 만들지 않아요.'}>
    <Button onClick={documentQuery.retry}>다시 불러오기</Button>
  </MessageScreen>
}

// /work/projects/:projectId — 저장한 작업을 같은 ID로 다시 열고 고친다. 없는 ID로 새 작업을 만들지 않는다.
function ProjectDetail({ projectId }) {
  const store = useWorkStore()
  const query = useWorkQuery(projectId)
  const [opened, setOpened] = useState(null)
  if (query.value && !opened) setOpened(query.value)
  if (opened) return <OpenedWork work={opened} query={query} store={store} />
  if (query.loading) return <MessageScreen title="작업을 불러오고 있어요." description="서버에서 제작 작업을 확인하고 있어요." />
  if (query.error?.kind === 'http' && query.error.status === 404) return <MessageScreen title="작업을 찾을 수 없어요." description="작업 목록에서 다시 선택해 주세요." />
  return <MessageScreen title="작업을 열 수 없어요." description={query.error?.message}>
    <Button onClick={query.retry}>다시 불러오기</Button>
  </MessageScreen>
}

export default function WorkProjectPage() {
  const { projectId } = useParams()
  if (!id(projectId)) return <MessageScreen title="작업 주소를 확인해 주세요." description="작업 목록에서 다시 선택해 주세요." />
  return <ProjectDetail key={projectId} projectId={projectId} />
}
