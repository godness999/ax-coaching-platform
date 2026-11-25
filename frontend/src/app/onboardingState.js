import { createContext, useContext, useSyncExternalStore } from 'react'
import { getOnboarding, onboardingView } from '../services/api/onboarding'
import { putProgress } from '../services/api/progress'
import { createProfileDraft, createStoryDraft } from './onboardingWrites'
import { createProgressSync } from './progressSync'
import { getEntryPath, getResumePath } from './questionRoutes'

const newer = (a, b) => BigInt(a.version) > BigInt(b.version)

// 쓰기 응답과 동시에 진행된 재조회가 엇갈려도 행마다 더 새 version을 남긴다.
function mergeRows(current, fetched) {
  let kept = false
  const pickNewer = (mine, theirs) => {
    if (mine && newer(mine, theirs)) { kept = true; return mine }
    return theirs
  }
  const data = {
    ...fetched,
    profile: pickNewer(current.profile, fetched.profile),
    storyAnswers: fetched.storyAnswers.map((row, i) => pickNewer(current.storyAnswers[i], row)),
    choiceItems: fetched.choiceItems.map((row, i) => pickNewer(current.choiceItems[i], row)),
  }
  return { data: kept ? onboardingView(data) : fetched, kept }
}

export function createOnboardingStore(read = getOnboarding, progressApi = putProgress) {
  let snapshot = { phase: 'loading' }
  let generation = 0
  let refreshGeneration = 0
  let latestRefresh = null
  let pending = false
  let progress = null
  const drafts = new Map()
  const listeners = new Set()

  function publish(next) {
    snapshot = next
    listeners.forEach(notify => notify())
  }

  // stale: 쓰기 응답을 반영했지만 서버 판정(status)은 아직 다시 읽지 않은 상태.
  function ready(data, stale = false) {
    publish({ phase: 'ready', data, complete: data.status.complete, entryPath: getEntryPath(data), resumePath: getResumePath(data), stale })
  }

  function syncWriters(data) {
    progress?.serverChanged(data.progress)
    for (const [key, draft] of drafts) {
      draft.serverChanged(key === 'profile' ? data.profile : data.storyAnswers.find(a => a.questionKey === key))
    }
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
      if (request === generation) {
        ready(data)
        syncWriters(data)
      }
    } catch (error) {
      if (request === generation) publish({ phase: 'error', error })
    } finally {
      if (request === generation) pending = false
    }
  }

  // 화면을 유지한 채 D-ON-01을 다시 읽는다(서버 판정이 필요한 때만). 실패하면 기존 화면 자료를 그대로 두고 오류를 던진다.
  function refresh() {
    const request = ++refreshGeneration
    const connection = generation
    const run = (async () => {
      const fetched = await read()
      if (request !== refreshGeneration) return latestRefresh
      if (connection !== generation || snapshot.phase !== 'ready') return fetched
      const { data, kept } = mergeRows(snapshot.data, fetched)
      ready(data, kept)
      syncWriters(data)
      return data
    })()
    latestRefresh = run
    return run
  }

  function applyWrite(recipe) {
    if (snapshot.phase !== 'ready') return
    ready(onboardingView(recipe(snapshot.data)), true)
  }

  const store = {
    getSnapshot: () => snapshot,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    load,
    refresh,
    disconnect() { generation++; pending = false },
    applyProfile(profile) {
      applyWrite(data => newer(data.profile, profile) ? data : { ...data, profile })
    },
    applyStoryAnswer(answer) {
      applyWrite(data => ({ ...data, storyAnswers: data.storyAnswers.map(row => row.questionKey === answer.questionKey && !newer(row, answer) ? answer : row) }))
    },
    applyChoiceItem(item) {
      applyWrite(data => ({ ...data, choiceItems: data.choiceItems.map(row => row.itemKey === item.itemKey && !newer(row, item) ? item : row) }))
    },
    // 저장 큐는 화면을 옮겨도 남아 디바운스 저장을 이어간다. 처음 쓸 때의 서버 자료로 만든다.
    profileDraft() {
      if (!drafts.has('profile')) drafts.set('profile', createProfileDraft(store, snapshot.data.profile))
      return drafts.get('profile')
    },
    storyDraft(questionKey) {
      if (!drafts.has(questionKey)) drafts.set(questionKey, createStoryDraft(store, questionKey, snapshot.data.storyAnswers.find(a => a.questionKey === questionKey)))
      return drafts.get(questionKey)
    },
    drafts: () => [...drafts.values()],
    progress() {
      if (!progress) progress = createProgressSync({
        progress: snapshot.data.progress, put: progressApi,
        onSaved: saved => { if (snapshot.phase === 'ready') ready(onboardingView({ ...snapshot.data, progress: saved }), snapshot.stale) },
      })
      return progress
    },
    hasUnsaved: () => [...drafts.values()].some(draft => draft.hasUnsaved()),
    // 열린 입력을 모두 저장한 뒤 서버 판정을 다시 읽는다. 저장이나 재조회가 실패하면 false.
    async settle() {
      const results = await Promise.all([...drafts.values()].map(draft => draft.flush()))
      if (results.some(ok => !ok)) return false
      try {
        await refresh()
        return true
      } catch {
        return false
      }
    },
  }
  return store
}

export const OnboardingContext = createContext(null)

export function useOnboarding() {
  const store = useContext(OnboardingContext)
  const state = useSyncExternalStore(store.subscribe, store.getSnapshot)
  return { ...state, retry: store.load, store }
}

export function useExternal(source) {
  return useSyncExternalStore(source.subscribe, source.getSnapshot)
}

// Legacy editor entry points (candidates, checkpoints, products) stay closed until their server writes are connected.
export function useOnboardingStore() {
  throw new Error('이 문답 쓰기 API는 아직 연결하지 않았어요.')
}
export const useOnboardingStage = useOnboardingStore
