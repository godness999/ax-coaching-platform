// 이 브라우저에 시연용으로만 저장한다. 서버 저장이나 인증을 대체하지 않는다.
export const storageKey = 'ax-coaching-platform:depth:onboarding'
export const storageVersion = 2
const legacyBackupKey = storageKey + ':v1-backup'

function isRecord(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

function isLegacyV1(value) {
  return isRecord(value) && value.version === 1 &&
    (value.lastPath === null || typeof value.lastPath === 'string') &&
    isRecord(value.stages) && Object.values(value.stages).every((stage) =>
      isRecord(stage) && isRecord(stage.answers) && typeof stage.confirmed === 'boolean')
}

/**
 * 결과 kind
 * - empty: 저장 기록 없음
 * - current: v2 기록
 * - legacy: v1 기록. 첫 저장 전에 원문을 백업 키에 남긴다.
 * - unreadable/newer: 기존 기록을 덮어쓰지 않도록 쓰기를 막는다.
 * - unavailable: 저장소 접근 불가
 */
export function readOnboarding() {
  let stored
  try {
    stored = window.localStorage.getItem(storageKey)
  } catch {
    return { kind: 'unavailable' }
  }
  if (stored === null) return { kind: 'empty' }
  try {
    const value = JSON.parse(stored)
    if (isRecord(value) && value.version === storageVersion && isRecord(value.stages)) return { kind: 'current', value }
    if (isLegacyV1(value)) return { kind: 'legacy', value, raw: stored }
    if (isRecord(value) && typeof value.version === 'number' && value.version > storageVersion) return { kind: 'newer' }
  } catch {
    // 읽을 수 없는 기록은 그대로 둔다.
  }
  return { kind: 'unreadable' }
}

export function writeOnboarding(data, legacyRaw) {
  try {
    if (legacyRaw && window.localStorage.getItem(legacyBackupKey) === null) window.localStorage.setItem(legacyBackupKey, legacyRaw)
    window.localStorage.setItem(storageKey, JSON.stringify(data))
    return null
  } catch {
    return 'unavailable'
  }
}

// 손상된 기록을 지우지 않고 별도 키로 옮겨 보관한 뒤 새 기록을 쓸 수 있게 한다.
export function preserveUnreadableRecord() {
  try {
    const raw = window.localStorage.getItem(storageKey)
    if (raw !== null) window.localStorage.setItem(storageKey + ':unreadable-' + new Date().toISOString().replace(/[:.]/g, '-'), raw)
    return true
  } catch {
    return false
  }
}
