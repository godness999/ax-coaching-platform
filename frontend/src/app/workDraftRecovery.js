// 저장하지 않은 입력을 이 탭(sessionStorage)에 작업별로 임시 보관한다. 브라우저 뒤로·앞으로, 다른 작업 열기,
// 새로고침 뒤 다시 들어왔을 때 복구하기 위한 것으로, 마지막 서버 저장본과 다르며 저장 완료가 아니다.
// 탭마다 따로 보관하므로 다른 탭의 입력과 섞이지 않고, 키에 작업 ID를 넣어 다른 작업과도 섞이지 않는다.
// 탭을 닫으면 함께 사라진다(닫기 전 미저장 확인은 beforeunload로 띄운다).
const keyPrefix = 'ax-coaching-platform:server-work:recovery:'
const recoveryVersion = 1

const isRecord = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

// { baseVersion: 입력을 시작한 저장본 version, fields: { title, productId, context, concept }, at: 보관 시각 }
function isInput(value) {
  return isRecord(value) && typeof value.baseVersion === 'string' && /^(0|[1-9]\d*)$/.test(value.baseVersion) && typeof value.at === 'string' && isRecord(value.fields)
    && ['title', 'context', 'concept'].every((key) => typeof value.fields[key] === 'string')
    && (value.fields.productId === null || typeof value.fields.productId === 'string')
}

/**
 * kind: none | entry | unreadable | unavailable
 * entry.input: 이어 쓰던 입력, entry.stale: 최신 저장본이 바뀌어 자동 적용하지 않은 이전 입력
 */
export function readWorkRecovery(workId) {
  let raw
  try {
    raw = window.sessionStorage.getItem(keyPrefix + workId)
  } catch {
    return { kind: 'unavailable' }
  }
  if (raw === null) return { kind: 'none' }
  try {
    const value = JSON.parse(raw)
    if (isRecord(value) && value.version === recoveryVersion && value.workId === workId
      && (value.input === null || isInput(value.input)) && (value.stale === null || isInput(value.stale))) {
      return { kind: 'entry', input: value.input, stale: value.stale }
    }
  } catch {
    // 읽을 수 없는 보관 입력은 자동으로 지우지 않는다.
  }
  return { kind: 'unreadable' }
}

// 실패하면 'quota' | 'failed'를 돌려준다. 화면은 이 실패를 숨기지 않는다.
export function writeWorkRecovery(workId, { input = null, stale = null }) {
  try {
    if (!input && !stale) window.sessionStorage.removeItem(keyPrefix + workId)
    else window.sessionStorage.setItem(keyPrefix + workId, JSON.stringify({ version: recoveryVersion, workId, input, stale }))
    return null
  } catch (error) {
    return error?.name === 'QuotaExceededError' ? 'quota' : 'failed'
  }
}
