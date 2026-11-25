const storageKeys = ['ax-coaching-platform:depth:onboarding', 'ax-coaching-platform:depth:work-drafts']
const databases = ['ax-coaching-platform-depth', 'ax-coaching-platform-depth-work']

// Enumerate names only. Opening an unknown IndexedDB, even for a read, could create it.
export async function browserDemoPresence() {
  let unknown = false
  try {
    for (let i = 0; i < localStorage.length; i++) {
      const key = localStorage.key(i)
      if (storageKeys.some(base => key === base || key?.startsWith(base + ':'))) return 'present'
    }
  } catch {
    unknown = true
  }
  try {
    if ((await indexedDB.databases()).some(db => databases.includes(db.name))) return 'present'
  } catch {
    unknown = true
  }
  return unknown ? 'unknown' : 'absent'
}
