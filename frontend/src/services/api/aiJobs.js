import { requireField } from './onboarding.js'

const statuses = ['PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']
// 호출부가 받을 목적을 정한다. 기본은 문답 후보 세 목적뿐이라 문답 화면이 상품 소개글 작업(PRODUCT_DESCRIPTION)을 받아들이지 않는다.
export const onboardingPurposes = ['ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM']
export const descriptionPurposes = ['PRODUCT_DESCRIPTION']
export const compositionPurposes = ['WORK_COMPOSITION']
export const reviewPurposes = ['CONTENT_REVIEW']
export const terminal = (status) => status === 'SUCCEEDED' || status === 'FAILED' || status === 'CANCELLED'

const string = (value) => typeof value === 'string'
const nullableString = (value) => value === null || string(value)
const id = (value) => string(value) && /^[1-9]\d{0,18}$/.test(value) && (value.length < 19 || value <= '9223372036854775807')
const version = (value) => string(value) && /^(0|[1-9]\d{0,18})$/.test(value)
const pollHint = (status, ms) => ms === (terminal(status) ? 0 : 2000)

// API 4.4 AiJobAccepted. statusUrl은 같은 서버의 D-AI-01 경로여야 한다.
export function validAccepted(data, purposes = onboardingPurposes) {
  return id(data?.aiJobId) && purposes.includes(data.purpose) && statuses.includes(data.status) &&
    data.statusUrl === '/api/ai-jobs/' + data.aiJobId && pollHint(data.status, data.pollAfterMs) && typeof data.replayed === 'boolean'
}

// 성공한 작업의 result는 목적마다 하나의 형식이다. 다른 형식·경로(외부 주소 포함)는 받지 않는다.
// - 문답 후보: {type: CHOICE_CANDIDATES, resourceIds: {choiceItemId, generationNo}, url: /api/onboarding}
// - 상품 소개글(B13.6): {type: CONTENT_REVISION, resourceIds: {contentDocumentId, contentRevisionId}, url: /api/documents/{문서}/revisions/{버전}}
function validResult(job) {
  if (job.status !== 'SUCCEEDED') return job.result === null
  const r = job.result
  if (job.purpose === 'PRODUCT_DESCRIPTION') {
    const ids = r?.resourceIds
    return r?.type === 'CONTENT_REVISION' && id(ids?.contentDocumentId) && id(ids.contentRevisionId) &&
      r.url === '/api/documents/' + ids.contentDocumentId + '/revisions/' + ids.contentRevisionId
  }
  // 구성 제안(B15.2): {type: WORK_COMPOSITION, resourceIds: {workProjectId, aiJobId}, url: /api/work-projects/{작업}/composition-suggestions}
  if (job.purpose === 'WORK_COMPOSITION') {
    const ids = r?.resourceIds
    return r?.type === 'WORK_COMPOSITION' && id(ids?.workProjectId) && ids.aiJobId === job.aiJobId &&
      r.url === '/api/work-projects/' + ids.workProjectId + '/composition-suggestions'
  }
  // 상품 소개글 검토(B14.6): {type: CONTENT_REVIEW, resourceIds: {contentReviewId, contentDocumentId, contentRevisionId}, url: /api/reviews/{검토}}
  if (job.purpose === 'CONTENT_REVIEW') {
    const ids = r?.resourceIds
    return r?.type === 'CONTENT_REVIEW' && id(ids?.contentReviewId) && id(ids.contentDocumentId) && id(ids.contentRevisionId) &&
      r.url === '/api/reviews/' + ids.contentReviewId
  }
  return r?.type === 'CHOICE_CANDIDATES' && id(r.resourceIds?.choiceItemId) && Number.isInteger(r.resourceIds.generationNo) &&
    r.resourceIds.generationNo > 0 && r.url === '/api/onboarding'
}

// 상품 소개글 작업의 productId는 문서의 상품 ID다(B13.7). 문답 작업의 productId는 기존처럼 검사하지 않는다.
function aiJob(data, jobId, purposes) {
  requireField(id(data?.aiJobId) && data.aiJobId === jobId && purposes.includes(data.purpose) && statuses.includes(data.status) &&
    (!['PRODUCT_DESCRIPTION', 'WORK_COMPOSITION', 'CONTENT_REVIEW'].includes(data.purpose) || id(data.productId)) &&
    typeof data.simulated === 'boolean' && typeof data.sourceChanged === 'boolean' && version(data.version) &&
    [data.errorCode, data.errorMessage, data.cancelRequestedAt, data.startedAt, data.finishedAt, data.modelName].every(nullableString) &&
    (data.status === 'FAILED' ? string(data.errorCode) : data.errorCode === null) &&
    pollHint(data.status, data.pollAfterMs) && validResult(data))
  return data
}

const jobPath = (jobId) => {
  if (!id(jobId)) throw new Error('잘못된 작업 ID예요.')
  return '/api/ai-jobs/' + jobId
}

// D-AI-01. 실패·취소된 작업도 200이다(작업 자체의 FAILED와 조회 통신 오류를 구분한다).
export async function getAiJob(transport, jobId, purposes = onboardingPurposes) {
  return aiJob((await transport.getJson(jobPath(jobId))).data, jobId, purposes)
}

// D-AI-02. 결과 적용 중단 요청. PENDING은 바로 CANCELLED, RUNNING은 cancelRequestedAt만 기록되고 끝날 때 CANCELLED가 된다.
export async function cancelAiJob(transport, jobId, purposes = onboardingPurposes) {
  return aiJob((await transport.sendJson('POST', jobPath(jobId) + '/cancellation')).data, jobId, purposes)
}
