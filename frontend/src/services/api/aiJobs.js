import { getJson, sendJson } from './client'
import { requireField } from './onboarding'

const statuses = ['PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']
const purposes = ['ONBOARDING_DIRECTION', 'BRAND_LAYER', 'DESIGN_ITEM']
export const terminal = (status) => status === 'SUCCEEDED' || status === 'FAILED' || status === 'CANCELLED'

const string = (value) => typeof value === 'string'
const nullableString = (value) => value === null || string(value)
const id = (value) => string(value) && /^[1-9]\d{0,18}$/.test(value) && (value.length < 19 || value <= '9223372036854775807')
const version = (value) => string(value) && /^(0|[1-9]\d{0,18})$/.test(value)
const pollHint = (status, ms) => ms === (terminal(status) ? 0 : 2000)

// API 4.4 AiJobAccepted. statusUrl은 같은 서버의 D-AI-01 경로여야 한다.
export function validAccepted(data) {
  return id(data?.aiJobId) && purposes.includes(data.purpose) && statuses.includes(data.status) &&
    data.statusUrl === '/api/ai-jobs/' + data.aiJobId && pollHint(data.status, data.pollAfterMs) && typeof data.replayed === 'boolean'
}

// 성공한 후보 생성의 result는 {type: CHOICE_CANDIDATES, resourceIds: {choiceItemId, generationNo}, url: /api/onboarding}.
// 다른 경로(외부 주소 포함)는 따르지 않는다.
function validResult(job) {
  if (job.status !== 'SUCCEEDED') return job.result === null
  const r = job.result
  return r?.type === 'CHOICE_CANDIDATES' && id(r.resourceIds?.choiceItemId) && Number.isInteger(r.resourceIds.generationNo) &&
    r.resourceIds.generationNo > 0 && r.url === '/api/onboarding'
}

function aiJob(data, jobId) {
  requireField(id(data?.aiJobId) && data.aiJobId === jobId && purposes.includes(data.purpose) && statuses.includes(data.status) &&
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
export async function getAiJob(jobId) {
  return aiJob((await getJson(jobPath(jobId))).data, jobId)
}

// D-AI-02. 결과 적용 중단 요청. PENDING은 바로 CANCELLED, RUNNING은 cancelRequestedAt만 기록되고 끝날 때 CANCELLED가 된다.
export async function cancelAiJob(jobId) {
  return aiJob((await sendJson('POST', jobPath(jobId) + '/cancellation')).data, jobId)
}
