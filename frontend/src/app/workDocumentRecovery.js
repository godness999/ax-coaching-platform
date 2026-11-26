// 상품 소개글(제작 4단계)의 저장하지 않은 제목·본문을 이 탭(sessionStorage)에 문서별로 임시 보관한다(DESIGN.md ‘제작 4~7단계’).
// 제작 준비 정보의 임시 보관(workDraftRecovery.js, 작업 ID 키)과 키·구조가 다르며 서로의 기록을 읽거나 지우지 않는다.
// 서버 저장본과 다르며 저장 완료가 아니다. 키에 문서 ID를 넣어 다른 작업·문서와 섞이지 않고, 탭을 닫으면 함께 사라진다.
const keyPrefix = 'ax-coaching-platform:depth:work-document-recovery:'
const recoveryVersion = 1

const isRecord = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

// { baseVersion: 입력을 시작한 문서 version, fields: { title, body }, at: 보관 시각 }
function isInput(value) {
  return isRecord(value) && typeof value.baseVersion === 'string' && /^(0|[1-9]\d*)$/.test(value.baseVersion) && typeof value.at === 'string' &&
    isRecord(value.fields) && typeof value.fields.title === 'string' && typeof value.fields.body === 'string'
}

/**
 * kind: none | entry | unreadable | unavailable
 * entry.input: 이어 쓰던 입력, entry.stale: 문서 version이 바뀌어 자동 적용하지 않은 이전 입력
 */
export function readDocumentRecovery(documentId) {
  let raw
  try {
    raw = window.sessionStorage.getItem(keyPrefix + documentId)
  } catch {
    return { kind: 'unavailable' }
  }
  if (raw === null) return { kind: 'none' }
  try {
    const value = JSON.parse(raw)
    if (isRecord(value) && value.version === recoveryVersion && value.documentId === documentId &&
      (value.input === null || isInput(value.input)) && (value.stale === null || isInput(value.stale))) {
      return { kind: 'entry', input: value.input, stale: value.stale }
    }
  } catch {
    // 읽을 수 없는 보관 입력은 자동으로 지우지 않는다.
  }
  return { kind: 'unreadable' }
}

// 둘 다 없으면 키를 지운다. 실패하면 'quota' | 'failed'를 돌려준다. 화면은 이 실패를 숨기지 않는다.
export function writeDocumentRecovery(documentId, { input = null, stale = null }) {
  try {
    if (!input && !stale) window.sessionStorage.removeItem(keyPrefix + documentId)
    else window.sessionStorage.setItem(keyPrefix + documentId, JSON.stringify({ version: recoveryVersion, documentId, input, stale }))
    return null
  } catch (error) {
    return error?.name === 'QuotaExceededError' ? 'quota' : 'failed'
  }
}
