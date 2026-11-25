import { createContext, useContext, useSyncExternalStore } from 'react'
import { getOnboarding } from '../services/api/onboarding'
import { getEntryPath, getResumePath } from './questionRoutes'

export function createOnboardingStore(read = getOnboarding) {
  let snapshot = { phase: 'loading' }
  let generation = 0
  let pending = false
  const listeners = new Set()

  function publish(next) {
    snapshot = next
    listeners.forEach(notify => notify())
  }

  async function load() {
    if (pending) return
    pending = true
    const request = ++generation
    if (snapshot.phase !== 'loading') publish({ phase: 'loading' })
    // StrictMode disconnects and reconnects before this microtask. Only the live connection issues a GET.
    await Promise.resolve()
    if (request !== generation) return
    try {
      const data = await read()
      if (request === generation) publish({ phase: 'ready', data, complete: data.status.complete,
        entryPath: getEntryPath(data), resumePath: getResumePath(data) })
    } catch (error) {
      if (request === generation) publish({ phase: 'error', error })
    } finally {
      if (request === generation) pending = false
    }
  }

  return {
    getSnapshot: () => snapshot,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    load,
    disconnect() { generation++; pending = false },
  }
}

export const OnboardingContext = createContext(null)

export function useOnboarding() {
  const store = useContext(OnboardingContext)
  const state = useSyncExternalStore(store.subscribe, store.getSnapshot)
  return { ...state, retry: store.load }
}

// Legacy editor entry points stay closed until their server writes are connected.
export function useOnboardingStore() {
  throw new Error('문답 쓰기 API를 아직 연결하지 않았어요.')
}
export const useOnboardingStage = useOnboardingStore
