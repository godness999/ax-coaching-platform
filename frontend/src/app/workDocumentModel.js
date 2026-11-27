// 제작 4단계 상품 소개글(W1)의 화면 모델. 서버 계약은 API.md B13장 EP-WR-08 RevisionCreate다.
// 작업 이름(work_project.title)과 소개글 제목(content_revision.title)은 서로 다른 값이다. 빈 문서의 제목 칸만 작업 이름으로 시작한다.

// B13.4 EP-WR-08: 제목 300, 본문 50,000 UTF-16 코드 단위(입력 칸 maxLength·String.length와 같은 단위), 본문 UTF-8 200,000바이트.
export const documentTitleMax = 300
export const documentBodyMax = 50000
export const documentBodyMaxBytes = 200000
export const documentFieldKeys = ['title', 'body']

const loneSurrogate = /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/
const utf8Bytes = (text) => new TextEncoder().encode(text).length

// 화면이 기준으로 삼는 저장본의 입력값. 현재 글이 있으면 그 제목·본문, 빈 문서(EMPTY)면 작업 이름과 빈 본문이다.
export function documentFields(detail, workTitle) {
  const current = detail.currentRevision
  return current ? { title: current.title, body: current.body } : { title: workTitle, body: '' }
}

export function sameDocumentFields(a, b) {
  return documentFieldKeys.every((key) => a[key] === b[key])
}

// 서버(RevisionCreateRequest)와 같은 검사. 앞뒤 공백·줄바꿈은 바꾸지 않고, 비었는지만 trim()으로 본다(API 3.7 공백 정의와 같음).
// 상한은 저장될 값(자르지 않은 원문)에 적용한다. 칸의 maxLength가 붙여넣기를 잘라 서로게이트 쌍이 갈라진 경우도 여기서 막는다.
export function documentFieldErrors({ title, body }) {
  const errors = {}
  if (!title.trim()) errors.title = '소개글 제목을 적어 주세요.'
  else if (title.length > documentTitleMax) errors.title = '제목은 ' + documentTitleMax + '자 이하로 적어 주세요. 지금 ' + title.length.toLocaleString('ko-KR') + '자예요.'
  else if (loneSurrogate.test(title)) errors.title = '제목에 저장할 수 없는 깨진 문자가 있어요. 그 문자를 지우고 다시 저장해 주세요.'
  if (!body.trim()) errors.body = '본문을 입력해 주세요.'
  else if (body.length > documentBodyMax) errors.body = '본문은 ' + documentBodyMax.toLocaleString('ko-KR') + '자 이하로 적어 주세요. 지금 ' + body.length.toLocaleString('ko-KR') + '자예요.'
  else if (loneSurrogate.test(body)) errors.body = '본문에 저장할 수 없는 깨진 문자가 있어요. 그 문자를 지우고 다시 저장해 주세요.'
  else if (utf8Bytes(body) > documentBodyMaxBytes) errors.body = '본문이 저장할 수 있는 크기(' + documentBodyMaxBytes.toLocaleString('ko-KR') + '바이트)를 넘어요. 내용을 줄여 주세요.'
  return errors
}

// 6·7단계 내보내기의 원본: 서버가 확정한 confirmedRevision만 exportService 입력으로 옮긴다(W1-4-4).
// 현재 글(currentRevision)·편집 칸 입력·이력의 미확정 초안은 쓰지 않으며, 제목·본문·번호·확정 시각은 서버 값 그대로다(자르거나 고치지 않음).
// 문답 결과물(D-RS-01 resultSource·resultHeads)이 아니므로 그 필드를 만들지 않는다. 확정본이 없으면 null(내보내기 차단).
export const descriptionResultType = '상품 소개글'
export function confirmedExportOf(detail) {
  const confirmed = detail?.confirmedRevision
  if (!confirmed?.confirmedAt) return null
  return {
    id: confirmed.contentRevisionId,
    documentId: detail.document.contentDocumentId,
    workProjectId: detail.document.workProjectId,
    title: confirmed.title,
    text: confirmed.body,
    version: confirmed.revisionNo,
    type: descriptionResultType,
    at: confirmed.confirmedAt,
  }
}

// EP-WR-08 응답(DocumentRevisionMutation)을 화면의 DocumentDetail로 합친다. 확정본은 응답에 다시 오지 않으므로
// 기준으로 삼던 확정본을 그대로 쓰되, 이제 현재 글이 아니므로 isCurrent만 내린다. 확정 포인터는 이 저장으로 바뀌지 않는다(B13.4).
// 기준 문서 version으로 저장이 받아들여졌으므로 포인터가 다르면 응답이 어긋난 것이다: null을 돌려 재조회로 확인하게 한다.
export function detailAfterSave(base, { document, revision }) {
  if (document.contentDocumentId !== base.document.contentDocumentId || document.confirmedRevisionId !== base.document.confirmedRevisionId) return null
  if (document.confirmedRevisionId === null) return { document, currentRevision: revision, confirmedRevision: null }
  if (document.confirmedRevisionId === revision.contentRevisionId) return { document, currentRevision: revision, confirmedRevision: revision }
  const confirmed = base.confirmedRevision
  if (confirmed?.contentRevisionId !== document.confirmedRevisionId) return null
  return { document, currentRevision: revision, confirmedRevision: { ...confirmed, isCurrent: false } }
}
