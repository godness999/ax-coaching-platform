import { cancelAiJob, getAiJob, reviewPurposes, validAccepted } from './aiJobs.js'
import { id, requireField, validLong } from './onboarding.js'
import { validDocument, validRevision } from './productDescriptions.js'

// 상품 소개글 AI 검토·개선 제안(API.md B14, EP-RV-01~05). ID·version은 10진 문자열 그대로 다룬다.
// 검토 원문은 서버에 저장된 현재 글뿐이며 요청 본문에 제목·본문을 넣지 않는다(B14.3 EP-RV-01).

const string = (value) => typeof value === 'string'
const nullableString = (value) => value === null || string(value)
const time = (value) => string(value) && Number.isFinite(Date.parse(value))
const decisions = ['PENDING', 'DEFERRED', 'APPLIED']

// B14.4 ContentReview. 파생값(isCurrentRevision·sourceChanged·simulated·suggestionCount)은 조회 시점의 서버 계산이다.
function validReview(r) {
  return id(r?.contentReviewId) && id(r.contentDocumentId) && id(r.contentRevisionId) && Number.isInteger(r.sourceRevisionNo) && r.sourceRevisionNo > 0 &&
    id(r.aiJobId) && string(r.summary) && nullableString(r.missingInformation) && nullableString(r.factsToVerify) &&
    Number.isInteger(r.suggestionCount) && r.suggestionCount >= 0 && r.suggestionCount <= 3 &&
    typeof r.simulated === 'boolean' && typeof r.isCurrentRevision === 'boolean' && typeof r.sourceChanged === 'boolean' && time(r.createdAt)
}

// B14.4 ContentReviewSuggestion. 결정별 필드: APPLIED만 반영 버전 ID가 있고, PENDING만 decidedAt이 null이다.
function validSuggestion(s, reviewId) {
  return id(s?.contentReviewSuggestionId) && s.contentReviewId === reviewId && Number.isInteger(s.sequenceNo) && s.sequenceNo >= 1 && s.sequenceNo <= 3 &&
    string(s.originalText) && string(s.replacementText) && string(s.reason) &&
    Number.isInteger(s.startOffset) && Number.isInteger(s.endOffset) && s.startOffset >= 0 && s.startOffset < s.endOffset &&
    decisions.includes(s.decision) && (s.decision === 'APPLIED' ? id(s.appliedRevisionId) : s.appliedRevisionId === null) &&
    (s.decision === 'PENDING' ? s.decidedAt === null : time(s.decidedAt)) && validLong(s.version) && time(s.createdAt) && time(s.updatedAt)
}

// 제안 목록은 sequenceNo 1부터 오름차순이다(서버가 위치 순으로 매김).
function validSuggestions(list, reviewId) {
  return Array.isArray(list) && list.length <= 3 && list.every((s, index) => validSuggestion(s, reviewId) && s.sequenceNo === index + 1)
}

function detailView(data, reviewId) {
  const review = data?.review
  requireField(validReview(review) && review.contentReviewId === reviewId)
  const source = data.sourceRevision
  requireField(validRevision(source, review.contentDocumentId) && source.contentRevisionId === review.contentRevisionId &&
    source.revisionNo === review.sourceRevisionNo && validSuggestions(data.suggestions, reviewId) && data.suggestions.length === review.suggestionCount)
  return { review, sourceRevision: source, suggestions: data.suggestions }
}

const documentPath = (documentId) => {
  requireField(id(documentId))
  return '/api/documents/' + documentId + '/reviews'
}
const reviewPath = (reviewId) => {
  requireField(id(reviewId))
  return '/api/reviews/' + reviewId
}

// EP-RV-01. 202는 접수일 뿐 검토 완료가 아니다. 같은 사용자 행동의 재전송만 같은 키·같은 본문이다(3.6절).
export async function requestReview(transport, documentId, body, idempotencyKey) {
  requireField(validLong(body?.expectedVersion) && id(body.contentRevisionId))
  const { data } = await transport.sendJson('POST', documentPath(documentId), { expectedVersion: body.expectedVersion, contentRevisionId: body.contentRevisionId },
    { accepted: [202], headers: { 'Idempotency-Key': idempotencyKey } })
  requireField(validAccepted(data, reviewPurposes))
  return data
}

// EP-RV-02. 정렬은 서버 고정(createdAt DESC). contentRevisionId를 주면 그 버전을 검토한 것만 온다. 조회 실패는 예외로 올려 빈 이력과 섞지 않는다.
export async function listReviews(transport, documentId, { page = 0, size = 20, contentRevisionId = null } = {}) {
  requireField(Number.isSafeInteger(page) && page >= 0 && Number.isInteger(size) && size >= 1 && size <= 100 && (contentRevisionId === null || id(contentRevisionId)))
  const query = '?page=' + page + '&size=' + size + (contentRevisionId ? '&contentRevisionId=' + contentRevisionId : '')
  const { data } = await transport.getJson(documentPath(documentId) + query)
  requireField(data?.page === page && data.size === size && validLong(data.totalElements) && Number.isSafeInteger(data.totalPages) &&
    typeof data.hasNext === 'boolean' && Array.isArray(data.items) && data.items.length <= size)
  requireField(data.items.every(r => validReview(r) && r.contentDocumentId === documentId && (contentRevisionId === null || r.contentRevisionId === contentRevisionId)))
  return { items: data.items, page, size, totalElements: data.totalElements, hasNext: data.hasNext }
}

// EP-RV-03. 응답은 요청한 검토여야 하며 원문 버전·제안의 소속·순번을 확인한다.
export async function getReview(transport, reviewId) {
  return detailView((await transport.getJson(reviewPath(reviewId))).data, reviewId)
}

// EP-RV-04. 보류(DEFERRED)·미결정(PENDING)만 보낸다. 응답은 같은 제안의 요청한 결정이어야 한다(no-op 200도 같은 모양).
// 멱등 키가 없으므로 응답을 모르면 다시 보내지 않고 EP-RV-03으로 결정을 확인한다.
export async function decideSuggestion(transport, reviewId, suggestionId, expectedVersion, decision) {
  requireField(id(suggestionId) && validLong(expectedVersion) && ['PENDING', 'DEFERRED'].includes(decision))
  const { data } = await transport.sendJson('PATCH', reviewPath(reviewId) + '/suggestions/' + suggestionId, { expectedVersion, decision })
  requireField(validSuggestion(data, reviewId) && data.contentReviewSuggestionId === suggestionId && data.decision === decision)
  return data
}

// EP-RV-05. 201은 새 REVIEW_APPLIED 버전(문서 version +1), 200은 최초 반영과 같은 제안 집합의 반복(쓰기 없음)이다.
// 반복 200의 반영 버전은 그 뒤 다른 저장으로 현재 글이 아닐 수 있다(revision.isCurrent=false). 호출부가 isCurrent로 나눠 다룬다.
// 멱등 키가 없으므로 응답을 모르면 자동으로 다시 보내지 않고 EP-RV-03·EP-WR-03으로 확인한다(B14.3 끝 항목).
export async function applySuggestions(transport, reviewId, expectedDocumentVersion, picked) {
  requireField(validLong(expectedDocumentVersion) && Array.isArray(picked) && picked.length >= 1 && picked.length <= 3 &&
    picked.every(p => id(p?.contentReviewSuggestionId) && validLong(p.expectedVersion)) &&
    new Set(picked.map(p => p.contentReviewSuggestionId)).size === picked.length)
  const suggestions = picked.map(p => ({ contentReviewSuggestionId: p.contentReviewSuggestionId, expectedVersion: p.expectedVersion }))
  const { data, status } = await transport.sendJson('POST', reviewPath(reviewId) + '/apply', { expectedDocumentVersion, suggestions }, { accepted: [200, 201] })
  const document = data?.document
  const revision = data?.revision
  requireField(validDocument(document) && validRevision(revision, document.contentDocumentId) && revision.sourceType === 'REVIEW_APPLIED' &&
    revision.isCurrent === (document.currentRevisionId === revision.contentRevisionId) &&
    revision.isLatestConfirmed === (document.confirmedRevisionId === revision.contentRevisionId) &&
    Array.isArray(data.suggestions) && data.suggestions.length === picked.length &&
    data.suggestions.every((s, index) => validSuggestion(s, reviewId) && s.decision === 'APPLIED' && s.appliedRevisionId === revision.contentRevisionId &&
      (index === 0 || s.sequenceNo > data.suggestions[index - 1].sequenceNo)) &&
    picked.every(p => data.suggestions.some(s => s.contentReviewSuggestionId === p.contentReviewSuggestionId)))
  if (status === 201) {
    requireField(revision.isCurrent && document.version === String(BigInt(expectedDocumentVersion) + 1n))
  }
  return { document, revision, suggestions: data.suggestions, created: status === 201 }
}

// D-AI-01·02를 검토 작업으로만 읽는다. 다른 상품의 작업이거나 성공 결과가 이 문서·이 원문 버전이 아니면 응답 형식 오류로 본다.
// expected: { documentId, productId, revisionId } — 이 작업을 접수한 문서와 상품, 검토 원문 버전.
function reviewJob(job, expected) {
  requireField(!!expected && job.productId === expected.productId &&
    (job.status !== 'SUCCEEDED' || job.result.resourceIds.contentDocumentId === expected.documentId &&
      (!expected.revisionId || job.result.resourceIds.contentRevisionId === expected.revisionId)))
  return job
}

export async function getReviewJob(transport, jobId, expected) {
  return reviewJob(await getAiJob(transport, jobId, reviewPurposes), expected)
}

export async function cancelReviewJob(transport, jobId, expected) {
  return reviewJob(await cancelAiJob(transport, jobId, reviewPurposes), expected)
}
