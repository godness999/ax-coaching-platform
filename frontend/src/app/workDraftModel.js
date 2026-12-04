import { isPositivePrice } from './onboardingModel.js'

// 제작 작업 초안(브라우저 시연용 모델). AI가 쓴 글이 아니라 작가가 입력한 작업 준비 정보다.
// 저장해도 결과물 생성·확정 상태가 되지 않으며, 서버 계약(API.md·ERD.md)이 아니다.

// 첨부본 task-flows.js focusNewView의 결과물 선택지(값·이름·설명)
export const workTypes = [
  { code: 'DETAIL_PAGE', value: '상세페이지', label: '상품 소개 페이지', note: '소재와 제작 이야기를 구매 안내로 연결해요.', caption: 'DETAIL PAGE' },
  { code: 'SNS_IMAGE', value: 'SNS 한 장', label: 'SNS 이미지', note: '한 장의 이미지에 핵심 이야기를 담아요.', caption: 'SOCIAL POST' },
  { code: 'WEB_LAYOUT', value: '웹 시안', label: '웹 시안', note: '브랜드와 상품을 웹 화면으로 정리해요.', caption: 'WEB LAYOUT' },
  { code: 'PRINT', value: '인쇄물', label: '인쇄물', note: '명함·배너 등 오프라인 자료를 만들어요.', caption: 'PRINT MATERIAL' },
]
export const defaultWorkType = workTypes[0].value

// 원본 집중 작업은 8단계(상품·이름·이야기·구성·본문·확인·활용·완료)다. 이번에 연결한 단계는 준비 정보 0~3이다.
export const workStepTotal = 8
export const lastPreparedStep = 3

// 서버 연동 4~7단계(상품 소개글, API.md B13장). 서버 작업의 step(D-WK-04)은 0~3만 허용하므로 4단계 이후는 화면 위치일 뿐이며
// 저장하지 않는다. 재개 위치는 작업 step과 작업의 문서(EP-WR-13) 상태로 정한다(DESIGN.md ‘제작 4~7단계 상품 소개글’).
export const bodyStep = 4
// 5단계(내용 확인·확정)·6단계(활용)는 화면 안에서만 쓰는 단계다. 서버에 저장하지 않으므로 새로고침하면 문서 상태로 4단계 또는 7단계가 된다.
export const reviewStep = 5
export const useStep = 6
export const doneStep = 7
// 6단계에서 ‘계속하기’로 고를 수 있는 활용(파일로 받기 → 7단계에서 내보내기 창, 저장하고 마치기 → 7단계). 판매 채널 활용은 아직 없다.
export const useChoices = ['download', 'later']
// API WU-01(결정 전 기본): 상품 소개 페이지 작업만 상품 소개글 4단계를 연다.
export const documentWorkType = 'DETAIL_PAGE'

export const opensDocument = (work) => work.workType === documentWorkType

// 서버에 보내는 작업 단계. 화면이 4단계 이후여도 서버 작업은 3단계(준비 완료)에 머문다.
export const serverWorkStep = (screenStep) => Math.min(screenStep, lastPreparedStep)

// work.step 0~2 → 그 단계, 3이고 문서 없음 → 3, 문서 EMPTY·DRAFT·DRAFT_WITH_CONFIRMED_VERSION → 4, CONFIRMED → 7.
export function workEntryStep(work, detail) {
  if (work.step !== lastPreparedStep || !detail) return work.step
  return detail.document.state === 'CONFIRMED' ? doneStep : bodyStep
}

// 재개 위치를 정하는 데 문서 조회(EP-WR-13)가 필요한 작업인지. 0~2단계는 문서가 있어도 저장한 단계로 연다.
export const needsWorkDocument = (work) => opensDocument(work) && work.step === lastPreparedStep
export const draftStatusLabel = { draft: '작성 중' }

const text = (value) => typeof value === 'string' ? value : ''
const isRecord = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

export function createWorkId() {
  const random = typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10)
  return 'work-' + random
}

// 원본 createProject처럼 대표 상품을 미리 고르고 '상품명(없으면 공방명) + 유형'을 기본 이름으로 둔다.
export function createWorkDraft({ id, type, product, workshop, now = new Date().toISOString() }) {
  return {
    id,
    type,
    title: [product?.name.trim() || workshop, type].filter(Boolean).join(' '),
    productId: product?.id || null,
    context: '',
    concept: '',
    status: 'draft',
    step: 0,
    revision: 1,
    createdAt: now,
    updatedAt: now,
  }
}

// 읽기 단계의 구조 검사. 통과하지 못한 항목이 하나라도 있으면 저장소 전체를 읽을 수 없는 기록으로 본다.
export function isStoredWorkDraft(value) {
  return isRecord(value) && typeof value.id === 'string' && value.id !== '' && Number.isInteger(value.revision) && value.revision >= 1
}

// 화면에 쓰는 값만 정규화한다. 저장할 때는 원래 객체를 펼쳐 알 수 없는 필드를 보존한다.
export function normalizeWorkDraft(raw) {
  const step = Number.isInteger(raw.step) ? Math.min(lastPreparedStep, Math.max(0, raw.step)) : 0
  return {
    id: raw.id,
    type: text(raw.type) || defaultWorkType,
    title: text(raw.title),
    productId: typeof raw.productId === 'string' && raw.productId ? raw.productId : null,
    context: text(raw.context),
    concept: text(raw.concept),
    status: 'draft',
    step,
    revision: raw.revision,
    createdAt: text(raw.createdAt),
    updatedAt: text(raw.updatedAt) || text(raw.createdAt),
  }
}

export const editableWorkFields = ['title', 'productId', 'context', 'concept']

export function workFields(work) {
  return Object.fromEntries(editableWorkFields.map((key) => [key, work[key]]))
}

export function sameWorkFields(a, b) {
  return editableWorkFields.every((key) => a[key] === b[key])
}

// 같은 ID의 최초 저장 재요청이 '같은 요청'인지. 유형·초기 입력·생성 시각이 모두 같을 때만 기존 작업을 돌려준다.
const creationFields = ['id', 'type', 'title', 'productId', 'context', 'concept', 'status', 'createdAt']
export function sameWorkCreation(stored, draft) {
  return creationFields.every((key) => stored[key] === draft[key])
}

// 원본 focusNextProject의 단계별 확인. 임시 저장('지금 저장하기')에는 적용하지 않는다.
export function workStepError(step, fields, product) {
  if (step === 0) {
    if (!product) return '소개할 상품을 하나 선택해 주세요.'
    if (!product.material.trim() || !isPositivePrice(product.price)) return '상품의 소재와 가격을 먼저 보완해 주세요.'
  }
  if (step === 1 && !fields.title.trim()) return '작업 이름을 적어 주세요.'
  if (step === 2 && !fields.context.trim()) return '가장 전하고 싶은 이야기를 한 문장만 알려주세요.'
  if (step === 3 && !fields.concept.trim()) return '구성을 하나 고르거나 직접 적어 주세요.'
  return ''
}

// 원본 /work 목록은 만든 순서의 역순(state.projects.slice().reverse())이다.
export function sortWorkDrafts(works) {
  return [...works].sort((a, b) => (b.createdAt > a.createdAt ? 1 : b.createdAt < a.createdAt ? -1 : a.id < b.id ? 1 : -1))
}

export function workTypeLabel(type) {
  return workTypes.find(({ value }) => value === type)?.label || type
}

const savedFormat = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit' })

// 저장 시각(UTC ISO)을 Asia/Seoul로 표시한다.
export function formatSavedAt(value) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '시각 정보 없음' : savedFormat.format(date)
}

export function formatPrice(value) {
  return isPositivePrice(value) ? Number(value).toLocaleString('ko-KR') + '원' : '가격 미입력'
}
