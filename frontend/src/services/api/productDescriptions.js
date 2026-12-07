import { cancelAiJob, descriptionPurposes, getAiJob, validAccepted } from './aiJobs.js'
import { id, requireField, validLong } from './onboarding.js'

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
export function validDocument(d) {
  return id(d?.contentDocumentId) && id(d.productId) && id(d.workProjectId) && d.documentType === 'PRODUCT_DESCRIPTION' &&
    d.fundingPlanId === null && d.archivedAt === null && nullableId(d.currentRevisionId) && nullableId(d.confirmedRevisionId) &&
    states.includes(d.state) && d.state === stateOf(d.currentRevisionId, d.confirmedRevisionId) &&
    typeof d.productMatchesWork === 'boolean' && validLong(d.version) && time(d.createdAt) && time(d.updatedAt)
}

// B13.7·B14.9 ContentRevision의 출처(sourceType)별 aiJobId·sourceChanged 계약. 표에 없는 유형은 모두 거절한다.
// - AI_GENERATED: 그 버전을 만든 AI 초안 작업 ID와, 그 작업의 입력 스냅샷과 지금 입력의 비교 결과(boolean)가 있다.
// - MANUAL_EDIT: 작가가 직접 저장한 글이라 작업도 생성 스냅샷도 없어 둘 다 null이다.
// - REVIEW_APPLIED(W2): AI 검토 제안을 반영한 버전이다. 서버는 검토 작업 ID를 aiJobId에 넣지 않고(null), 자기 생성 스냅샷이 없어 sourceChanged도 null이다.
//   aiJobId는 ‘이 버전 = 그 작업의 AI 초안’을 가리키는 값이라(EP-WR-09 선택·AI 초안 결과 반영 판정이 이 값을 쓴다) 검토 반영본을 AI 초안으로 섞지 않으려면
//   REVIEW_APPLIED에서 null이 아닌 값이 오면 형식 오류로 막아야 한다. 필드 누락(undefined)은 null로 보지 않는다(=== null로만 비교).
const revisionSources = {
  AI_GENERATED: (r) => id(r.aiJobId) && typeof r.sourceChanged === 'boolean',
  MANUAL_EDIT: (r) => r.aiJobId === null && r.sourceChanged === null,
  REVIEW_APPLIED: (r) => r.aiJobId === null && r.sourceChanged === null,
}

// 버전 기록의 ‘저장된 버전 보기’에서 읽기만 할 수 있는 출처. EP-WR-09(이 초안 쓰기)는 AI_GENERATED에만 있고 범용 복원 API가 아니다(B14.9).
export const readOnlyRevisionSources = ['MANUAL_EDIT', 'REVIEW_APPLIED']

// 출처 계약 검사. Object.hasOwn으로 표의 키만 받는다('toString' 같은 상속 속성 이름을 유형으로 받아들이지 않기 위함).
function validSource(r) {
  return typeof r.sourceType === 'string' && Object.hasOwn(revisionSources, r.sourceType) && revisionSources[r.sourceType](r)
}

// B13.7 ContentRevision(W1, W2에서 REVIEW_APPLIED 추가). ID·문서 소속·번호·날짜·현재/확정 플래그 검사는 출처와 관계없이 그대로다.
export function validRevision(r, documentId) {
  return id(r?.contentRevisionId) && r.contentDocumentId === documentId && Number.isInteger(r.revisionNo) && r.revisionNo > 0 &&
    string(r.title) && string(r.body) && validSource(r) &&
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
export async function prepareWorkDocument(transport, workProjectId) {
  const { data, status } = await transport.sendJson('POST', workPath(workProjectId), undefined, { accepted: [200, 201] })
  const detail = detailView(data)
  requireField(detail.document.workProjectId === workProjectId && detail.document.productMatchesWork &&
    (status === 200 || detail.document.state === 'EMPTY'))
  return { detail, created: status === 201 }
}

// EP-WR-13. document: null은 '아직 본문 단계에 들어가지 않음'(정상)이다. 조회 실패는 예외로 올려 문서 없음과 섞지 않는다.
export async function getWorkDocument(transport, workProjectId) {
  const { data } = await transport.getJson(workPath(workProjectId))
  requireField(data?.workProjectId === workProjectId && data.document !== undefined)
  if (data.document === null) return null
  const detail = detailView(data.document)
  requireField(detail.document.workProjectId === workProjectId)
  return detail
}

// EP-WR-03. 작업 경로가 아닌 문서 ID로 같은 DocumentDetail을 읽는다(W1 문서가 아니면 404).
export async function getDocumentDetail(transport, documentId) {
  requireField(id(documentId))
  const detail = detailView((await transport.getJson('/api/documents/' + documentId)).data)
  requireField(detail.document.contentDocumentId === documentId)
  return detail
}

// EP-WR-08. 직접 수정 저장. 요청은 RevisionCreate {expectedVersion, title, body}뿐이다(expectedCurrentRevisionId 등은 서버가 400).
// 201: 새 MANUAL_EDIT 버전이 현재 글(version +1), 200: 현재 글과 제목·본문이 같아 아무것도 쓰지 않음(version 그대로).
// 두 경우 모두 revision은 저장 뒤의 현재 글이며, 보낸 제목·본문과 글자 그대로 같아야 한다(앞뒤 공백·줄바꿈 포함).
// 출처: 201은 이 요청이 새로 만든 MANUAL_EDIT만 받는다. 200 no-op은 쓰지 않고 기존 현재 글을 돌려주므로 그 글의 출처(AI_GENERATED·MANUAL_EDIT·
// W2의 REVIEW_APPLIED)를 그대로 받는다(B14.9: 현재 글이 검토 반영본이어도 제목·본문이 같으면 no-op 200).
// 확정 포인터는 이 저장으로 바뀌지 않는다. 멱등 키가 없으므로 응답이 유실되면 다시 보내지 않고 EP-WR-03으로 확인한다(B13.4).
export async function saveDocumentRevision(transport, documentId, expectedVersion, { title, body }) {
  requireField(id(documentId) && validLong(expectedVersion) && string(title) && string(body))
  const { data, status } = await transport.sendJson('POST', '/api/documents/' + documentId + '/revisions', { expectedVersion, title, body }, { accepted: [200, 201] })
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
export async function getDocumentRevision(transport, documentId, revisionId) {
  requireField(id(documentId) && id(revisionId))
  const { data } = await transport.getJson('/api/documents/' + documentId + '/revisions/' + revisionId)
  requireField(validRevision(data, documentId) && data.contentRevisionId === revisionId)
  return data
}

// EP-WR-06 query 범위(B13.4, 3.3절 목록 query 공통 규칙). 서버가 422로 거절할 값은 보내지 않는다.
export const revisionPageSizeDefault = 20
export const revisionPageSizeMax = 100
const maxOffset = 2147483647n

// EP-WR-06. 버전 목록 한 페이지. 정렬은 서버 고정(revisionNo DESC, contentRevisionId DESC)이라 정렬 파라미터를 보내지 않는다.
// confirmedOnly=true는 이 문서에서 한 번이라도 확정된 모든 버전(confirmedAt 있음, 과거 확정본 포함)이며 최신 확정본(isLatestConfirmed) 하나가 아니다.
// 조회 실패는 예외로 올려 빈 목록과 섞지 않는다. 각 항목이 이 문서의 버전인지·페이지 구조·정렬·플래그가 계약과 맞는지 확인한다.
// 목록의 isCurrent·isLatestConfirmed는 목록을 읽은 시점의 값이다(문서 상세와 다른 시점일 수 있어 호출부가 따로 비교한다).
export async function listDocumentRevisions(transport, documentId, { page = 0, size = revisionPageSizeDefault, confirmedOnly = false } = {}) {
  requireField(id(documentId) && Number.isSafeInteger(page) && page >= 0 && Number.isInteger(size) && size >= 1 && size <= revisionPageSizeMax &&
    BigInt(page) * BigInt(size) <= maxOffset && typeof confirmedOnly === 'boolean')
  const query = '?page=' + page + '&size=' + size + (confirmedOnly ? '&confirmedOnly=true' : '')
  const { data } = await transport.getJson('/api/documents/' + documentId + '/revisions' + query)
  requireField(data?.page === page && data.size === size && validLong(data.totalElements) && Number.isSafeInteger(data.totalPages) && data.totalPages >= 0 &&
    BigInt(data.totalPages) === (BigInt(data.totalElements) + BigInt(size) - 1n) / BigInt(size) && data.hasNext === (page + 1 < data.totalPages) &&
    Array.isArray(data.items) && data.items.length <= size)
  // 이 페이지에 와야 할 항목 수: 마지막 페이지 앞은 꽉 차고, 마지막 페이지는 나머지, 그 뒤는 0개다.
  const total = BigInt(data.totalElements)
  const start = BigInt(page) * BigInt(size)
  const expected = start >= total ? 0n : total - start < BigInt(size) ? total - start : BigInt(size)
  requireField(BigInt(data.items.length) === expected)
  const ids = new Set()
  let previous = null
  let current = 0
  let latest = 0
  for (const item of data.items) {
    requireField(validRevision(item, documentId) && !ids.has(item.contentRevisionId) && (previous === null || item.revisionNo < previous) &&
      (!item.isLatestConfirmed || item.confirmedAt !== null) && (!confirmedOnly || item.confirmedAt !== null))
    ids.add(item.contentRevisionId)
    previous = item.revisionNo
    if (item.isCurrent) current++
    if (item.isLatestConfirmed) latest++
  }
  requireField(current <= 1 && latest <= 1)
  return { items: data.items, page, size, totalElements: data.totalElements, totalPages: data.totalPages, hasNext: data.hasNext, confirmedOnly }
}

// EP-WR-10. 현재 글 최종 확정. 요청은 ConfirmRevision {expectedVersion, contentRevisionId}뿐이며, 둘 다 사용자가 5단계에서 실제로 본 값이다
// (요청 직전에 읽은 다른 version·버전 ID로 바꾸지 않는다). 200 DocumentDetail: 확정 포인터가 현재 글(요청한 버전)로 옮겨지고(version +1),
// 이미 같은 버전이 현재 글이자 확정본이면 반복 응답(기록 없음, version 그대로이며 오래된 expectedVersion이어도 200)이다.
// 확정은 새 버전을 만들지 않는다. 멱등 키가 없으므로 응답을 모르면 자동으로 다시 보내지 않고 EP-WR-03으로 확정 여부를 확인한다.
export async function confirmDocumentRevision(transport, documentId, expectedVersion, contentRevisionId) {
  requireField(id(documentId) && validLong(expectedVersion) && id(contentRevisionId))
  const { data } = await transport.sendJson('PUT', '/api/documents/' + documentId + '/confirmation', { expectedVersion, contentRevisionId })
  const detail = detailView(data)
  const { document, currentRevision, confirmedRevision } = detail
  requireField(document.contentDocumentId === documentId && document.state === 'CONFIRMED' &&
    document.currentRevisionId === contentRevisionId && document.confirmedRevisionId === contentRevisionId &&
    currentRevision.contentRevisionId === contentRevisionId && confirmedRevision.confirmedAt !== null &&
    BigInt(document.version) >= BigInt(expectedVersion))
  return detail
}

// EP-WR-09. 이력의 AI 초안을 현재 글로 선택. 요청은 SelectGeneratedRevision {expectedVersion(문서 version), contentRevisionId}뿐이다.
// 200 DocumentDetail: 새 버전을 만들지 않고 current 포인터만 옮긴다(version +1). 이미 current였으면 no-op(version 그대로).
// 확정 포인터는 바뀌지 않으므로 호출부가 기준 문서와 비교한다. 멱등 키가 없으므로 응답을 모르면 다시 보내지 않고 EP-WR-03으로 확인한다.
export async function selectGeneratedRevision(transport, documentId, expectedVersion, contentRevisionId) {
  requireField(id(documentId) && validLong(expectedVersion) && id(contentRevisionId))
  const { data } = await transport.sendJson('PUT', '/api/documents/' + documentId + '/current-revision', { expectedVersion, contentRevisionId })
  const detail = detailView(data)
  const { document, currentRevision } = detail
  // 선택 결과의 현재 글은 AI_GENERATED여야 한다. validRevision이 REVIEW_APPLIED를 받게 됐어도 이 검사는 넓히지 않는다(B14.9 EP-WR-09 변경 없음).
  requireField(document.contentDocumentId === documentId && document.currentRevisionId === contentRevisionId &&
    currentRevision.sourceType === 'AI_GENERATED' &&
    (document.version === expectedVersion || document.version === String(BigInt(expectedVersion) + 1n)))
  return detail
}

// EP-WR-05. AI 초안 생성 접수. 요청은 GenerationRequest {expectedVersion}(문서 version)뿐이다(그 밖의 필드는 서버가 400).
// 202는 접수일 뿐 생성 완료가 아니다. 같은 사용자 행동의 재전송은 같은 키·같은 expectedVersion을 보낸다(3.6절). 응답에 문서 version이 없고
// 접수는 문서를 바꾸지 않는다(B13.4). 같은 키로 이미 접수된 작업은 그 작업의 현재 상태(종료 상태 포함)로 202 replayed=true다.
export async function requestDescriptionGeneration(transport, documentId, expectedVersion, idempotencyKey) {
  requireField(id(documentId) && validLong(expectedVersion))
  const { data } = await transport.sendJson('POST', '/api/documents/' + documentId + '/generations', { expectedVersion },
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

export async function getDescriptionJob(transport, jobId, expected) {
  return descriptionJob(await getAiJob(transport, jobId, descriptionPurposes), expected)
}

export async function cancelDescriptionJob(transport, jobId, expected) {
  return descriptionJob(await cancelAiJob(transport, jobId, descriptionPurposes), expected)
}
