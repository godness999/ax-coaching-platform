import { getJson, sendJson } from './client'
import { cancelAiJob, descriptionPurposes, getAiJob, validAccepted } from './aiJobs'
import { id, requireField, validLong } from './onboarding'

// API.md B13장(W1): 제작 작업 하나에 속한 상품 소개글 문서(documentType=PRODUCT_DESCRIPTION).
// 문답 결과 문서(D-RS-01·resultHeads, services/api/results.js)와 다른 자원이다. 서버도 서로의 경로에서 404로 거른다.

const string = (value) => typeof value === 'string'
const time = (value) => string(value) && Number.isFinite(Date.parse(value))
const nullableId = (value) => value === null || id(value)
const states = ['EMPTY', 'DRAFT', 'CONFIRMED', 'DRAFT_WITH_CONFIRMED_VERSION']

// B8.1 state는 두 포인터에서 파생된다. 확정 포인터만 있는 문서는 없다.
function stateOf(current, confirmed) {
  if (current === null) return confirmed === null ? 'EMPTY' : null
  if (confirmed === null) return 'DRAFT'
  return current === confirmed ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
}

// B13.7 ContentDocument(W1). W1은 펀딩 계획·보관(archivedAt)이 없다.
function validDocument(d) {
  return id(d?.contentDocumentId) && id(d.productId) && id(d.workProjectId) && d.documentType === 'PRODUCT_DESCRIPTION' &&
    d.fundingPlanId === null && d.archivedAt === null && nullableId(d.currentRevisionId) && nullableId(d.confirmedRevisionId) &&
    states.includes(d.state) && d.state === stateOf(d.currentRevisionId, d.confirmedRevisionId) &&
    typeof d.productMatchesWork === 'boolean' && validLong(d.version) && time(d.createdAt) && time(d.updatedAt)
}

// B13.7 ContentRevision(W1). AI 초안만 aiJobId·sourceChanged(boolean)가 있고, 직접 수정본은 둘 다 null이다.
function validRevision(r, documentId) {
  const ai = r?.sourceType === 'AI_GENERATED'
  return id(r?.contentRevisionId) && r.contentDocumentId === documentId && Number.isInteger(r.revisionNo) && r.revisionNo > 0 &&
    string(r.title) && string(r.body) && (ai || r.sourceType === 'MANUAL_EDIT') &&
    (ai ? id(r.aiJobId) && typeof r.sourceChanged === 'boolean' : r.aiJobId === null && r.sourceChanged === null) &&
    (r.confirmedAt === null || time(r.confirmedAt)) && time(r.createdAt) &&
    typeof r.isCurrent === 'boolean' && typeof r.isLatestConfirmed === 'boolean'
}

// DocumentDetail: 포인터가 null이면 그 버전도 null이고, 있으면 포인터가 가리키는 그 버전이다(같으면 같은 버전이 두 번 온다).
function validPointed(revision, pointer, documentId, flag) {
  if (pointer === null) return revision === null
  return validRevision(revision, documentId) && revision.contentRevisionId === pointer && revision[flag] === true
}

function detailView(data) {
  const document = data?.document
  requireField(validDocument(document))
  const documentId = document.contentDocumentId
  requireField(validPointed(data.currentRevision, document.currentRevisionId, documentId, 'isCurrent') &&
    validPointed(data.confirmedRevision, document.confirmedRevisionId, documentId, 'isLatestConfirmed') &&
    (data.confirmedRevision === null || data.confirmedRevision.confirmedAt !== null))
  return { document, currentRevision: data.currentRevision, confirmedRevision: data.confirmedRevision }
}

const workPath = (workProjectId) => {
  requireField(id(workProjectId))
  return '/api/work-projects/' + workProjectId + '/document'
}

// EP-WR-12. 본문·Idempotency-Key 없음: 작업당 1문서 UNIQUE가 자연 키라 연속 클릭·응답 유실 재전송이 같은 문서를 돌려받는다.
// 201(새로 만듦, EMPTY)과 200(기존 문서)이 모두 성공이다. 상품이 바뀐 작업의 기존 문서는 409 WORK_PRODUCT_CHANGED로 온다.
export async function prepareWorkDocument(workProjectId) {
  const { data, status } = await sendJson('POST', workPath(workProjectId), undefined, { accepted: [200, 201] })
  const detail = detailView(data)
  requireField(detail.document.workProjectId === workProjectId && detail.document.productMatchesWork &&
    (status === 200 || detail.document.state === 'EMPTY'))
  return { detail, created: status === 201 }
}

// EP-WR-13. document: null은 '아직 본문 단계에 들어가지 않음'(정상)이다. 조회 실패는 예외로 올려 문서 없음과 섞지 않는다.
export async function getWorkDocument(workProjectId) {
  const { data } = await getJson(workPath(workProjectId))
  requireField(data?.workProjectId === workProjectId && data.document !== undefined)
  if (data.document === null) return null
  const detail = detailView(data.document)
  requireField(detail.document.workProjectId === workProjectId)
  return detail
}

// EP-WR-03. 작업 경로가 아닌 문서 ID로 같은 DocumentDetail을 읽는다(W1 문서가 아니면 404).
export async function getDocumentDetail(documentId) {
  requireField(id(documentId))
  const detail = detailView((await getJson('/api/documents/' + documentId)).data)
  requireField(detail.document.contentDocumentId === documentId)
  return detail
}

// EP-WR-08. 직접 수정 저장. 요청은 RevisionCreate {expectedVersion, title, body}뿐이다(expectedCurrentRevisionId 등은 서버가 400).
// 201: 새 MANUAL_EDIT 버전이 현재 글(version +1), 200: 현재 글과 제목·본문이 같아 아무것도 쓰지 않음(version 그대로).
// 두 경우 모두 revision은 저장 뒤의 현재 글이며, 보낸 제목·본문과 글자 그대로 같아야 한다(앞뒤 공백·줄바꿈 포함).
// 확정 포인터는 이 저장으로 바뀌지 않는다. 멱등 키가 없으므로 응답이 유실되면 다시 보내지 않고 EP-WR-03으로 확인한다(B13.4).
export async function saveDocumentRevision(documentId, expectedVersion, { title, body }) {
  requireField(id(documentId) && validLong(expectedVersion) && string(title) && string(body))
  const { data, status } = await sendJson('POST', '/api/documents/' + documentId + '/revisions', { expectedVersion, title, body }, { accepted: [200, 201] })
  const document = data?.document
  const revision = data?.revision
  requireField(validDocument(document) && document.contentDocumentId === documentId && validRevision(revision, documentId) &&
    revision.contentRevisionId === document.currentRevisionId && revision.isCurrent === true &&
    revision.isLatestConfirmed === (revision.contentRevisionId === document.confirmedRevisionId) &&
    revision.title === title && revision.body === body &&
    document.version === (status === 201 ? String(BigInt(expectedVersion) + 1n) : expectedVersion) &&
    (status === 200 || revision.sourceType === 'MANUAL_EDIT' && revision.confirmedAt === null))
  return { document, revision, created: status === 201 }
}

// EP-WR-07. 버전 하나. 경로는 검증한 문서 ID·버전 ID로만 만든다(작업 결과의 url을 그대로 부르지 않는다).
// 응답은 요청한 문서·버전이어야 하며, sourceChanged는 조회할 때마다 서버가 다시 계산한 값이다(B13.7, 초안 보기 때 최신 값을 쓴다).
// 작업과의 관계(aiJobId가 추적한 작업인지)는 호출부가 확인한다.
export async function getDocumentRevision(documentId, revisionId) {
  requireField(id(documentId) && id(revisionId))
  const { data } = await getJson('/api/documents/' + documentId + '/revisions/' + revisionId)
  requireField(validRevision(data, documentId) && data.contentRevisionId === revisionId)
  return data
}

// EP-WR-09. 이력의 AI 초안을 현재 글로 선택. 요청은 SelectGeneratedRevision {expectedVersion(문서 version), contentRevisionId}뿐이다.
// 200 DocumentDetail: 새 버전을 만들지 않고 current 포인터만 옮긴다(version +1). 이미 current였으면 no-op(version 그대로).
// 확정 포인터는 바뀌지 않으므로 호출부가 기준 문서와 비교한다. 멱등 키가 없으므로 응답을 모르면 다시 보내지 않고 EP-WR-03으로 확인한다.
export async function selectGeneratedRevision(documentId, expectedVersion, contentRevisionId) {
  requireField(id(documentId) && validLong(expectedVersion) && id(contentRevisionId))
  const { data } = await sendJson('PUT', '/api/documents/' + documentId + '/current-revision', { expectedVersion, contentRevisionId })
  const detail = detailView(data)
  const { document, currentRevision } = detail
  requireField(document.contentDocumentId === documentId && document.currentRevisionId === contentRevisionId &&
    currentRevision.sourceType === 'AI_GENERATED' &&
    (document.version === expectedVersion || document.version === String(BigInt(expectedVersion) + 1n)))
  return detail
}

// EP-WR-05. AI 초안 생성 접수. 요청은 GenerationRequest {expectedVersion}(문서 version)뿐이다(그 밖의 필드는 서버가 400).
// 202는 접수일 뿐 생성 완료가 아니다. 같은 사용자 행동의 재전송은 같은 키·같은 expectedVersion을 보낸다(3.6절). 응답에 문서 version이 없고
// 접수는 문서를 바꾸지 않는다(B13.4). 같은 키로 이미 접수된 작업은 그 작업의 현재 상태(종료 상태 포함)로 202 replayed=true다.
export async function requestDescriptionGeneration(documentId, expectedVersion, idempotencyKey) {
  requireField(id(documentId) && validLong(expectedVersion))
  const { data } = await sendJson('POST', '/api/documents/' + documentId + '/generations', { expectedVersion },
    { accepted: [202], headers: { 'Idempotency-Key': idempotencyKey } })
  requireField(validAccepted(data, descriptionPurposes))
  return data
}

// D-AI-01·02를 상품 소개글 작업으로만 읽는다. 목적이 다르거나, 다른 상품의 작업이거나, 성공 결과가 이 문서의 버전이 아니면 응답 형식 오류로 보고 반영하지 않는다.
// expected: { documentId, productId } — 이 작업을 접수한 문서와 그 문서의 상품(문서의 상품은 바뀌지 않는다).
function descriptionJob(job, expected) {
  requireField(!!expected && job.productId === expected.productId &&
    (job.status !== 'SUCCEEDED' || job.result.resourceIds.contentDocumentId === expected.documentId))
  return job
}

export async function getDescriptionJob(jobId, expected) {
  return descriptionJob(await getAiJob(jobId, descriptionPurposes), expected)
}

export async function cancelDescriptionJob(jobId, expected) {
  return descriptionJob(await cancelAiJob(jobId, descriptionPurposes), expected)
}
