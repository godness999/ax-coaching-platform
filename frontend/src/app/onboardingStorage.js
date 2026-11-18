const storageKey = 'ax-coaching-platform:depth:onboarding'
const storageVersion = 1

function isRecord(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

function isOnboardingData(value) {
  return isRecord(value) && value.version === storageVersion &&
    (value.lastPath === null || typeof value.lastPath === 'string') &&
    isRecord(value.stages) && Object.values(value.stages).every((stage) =>
      isRecord(stage) && isRecord(stage.answers) && typeof stage.confirmed === 'boolean')
}

export function readOnboarding() {
  const empty = { version: storageVersion, lastPath: null, stages: {} }
  let stored
  try {
    stored = window.localStorage.getItem(storageKey)
  } catch {
    return { data: empty, error: 'unavailable' }
  }

  if (stored === null) return { data: empty, error: null }

  try {
    const data = JSON.parse(stored)
    if (isOnboardingData(data)) return { data, error: null }
  } catch {
    // Keep an unreadable record intact so it can be recovered separately.
  }
  return { data: empty, error: 'unreadable' }
}

export function writeOnboarding(data) {
  try {
    window.localStorage.setItem(storageKey, JSON.stringify(data))
    return null
  } catch {
    return 'unavailable'
  }
}
