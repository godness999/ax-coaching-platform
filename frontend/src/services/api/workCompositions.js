import { cancelAiJob, compositionPurposes, getAiJob, validAccepted } from './aiJobs.js'
import { id, requireField, validLong } from './onboarding.js'
import { view } from './workProjects.js'

// 제작 3단계 AI 구성 제안(API.md B15). ID·version은 10진 문자열 그대로 다룬다.
const base = (workId) => {
  requireField(id(workId))
  return '/api/work-projects/' + workId
}
const nullableString = (value) => value === null || typeof value === 'string'

function candidate(c) {
  requireField(id(c?.candidateId) && Number.isInteger(c.candidateNo) && c.candidateNo >= 0 && c.candidateNo <= 2 &&
    typeof c.title === 'string' && typeof c.text === 'string' && nullableString(c.reason) && typeof c.selected === 'boolean')
  return c
}

// EP-WC-02 CompositionSuggestions. 묶음이 없으면 aiJobId·createdAt null, candidates [](빈 상태), 있으면 정확히 3개(candidateNo 순).
function suggestions(data, workId) {
  requireField(data?.workProjectId === workId && validLong(data.workVersion) && (data.aiJobId === null || id(data.aiJobId)) &&
    typeof data.simulated === 'boolean' && typeof data.sourceChanged === 'boolean' && Array.isArray(data.candidates) &&
    (data.aiJobId === null ? data.createdAt === null && data.candidates.length === 0
      : typeof data.createdAt === 'string' && Number.isFinite(Date.parse(data.createdAt)) && data.candidates.length === 3))
  const candidates = data.candidates.map(candidate).sort((a, b) => a.candidateNo - b.candidateNo)
  requireField(candidates.every((c, index) => c.candidateNo === index))
  return { ...data, candidates }
}

// EP-WC-01. 202는 접수일 뿐이다. 같은 사용자 행동의 재전송만 같은 키·같은 expectedVersion(작업 version)이다.
export async function requestComposition(transport, workId, expectedVersion, idempotencyKey) {
  requireField(validLong(expectedVersion))
  const { data } = await transport.sendJson('POST', base(workId) + '/composition-generations', { expectedVersion },
    { accepted: [202], headers: { 'Idempotency-Key': idempotencyKey } })
  requireField(validAccepted(data, compositionPurposes))
  return data
}

export async function getCompositions(transport, workId) {
  return suggestions((await transport.getJson(base(workId) + '/composition-suggestions')).data, workId)
}

// EP-WC-03. 응답은 D-WK-03과 같은 WorkProject다.
export async function selectComposition(transport, workId, expectedVersion, candidateId) {
  requireField(validLong(expectedVersion) && id(candidateId))
  const { data } = await transport.sendJson('PUT', base(workId) + '/composition-selection', { expectedVersion, candidateId })
  return view(data, workId)
}

// D-AI-01·02를 구성 제안 작업으로만 읽는다. 다른 작업의 결과(다른 workProjectId)면 응답 형식 오류로 보고 반영하지 않는다.
function compositionJob(job, expected) {
  requireField(!!expected && (job.status !== 'SUCCEEDED' || job.result.resourceIds.workProjectId === expected.workId))
  return job
}

export async function getCompositionJob(transport, jobId, expected) {
  return compositionJob(await getAiJob(transport, jobId, compositionPurposes), expected)
}

export async function cancelCompositionJob(transport, jobId, expected) {
  return compositionJob(await cancelAiJob(transport, jobId, compositionPurposes), expected)
}
