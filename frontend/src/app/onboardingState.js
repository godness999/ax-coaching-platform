import { createContext, useContext, useSyncExternalStore } from 'react'
import { checkpointSignature, createEmptyData, flowComplete, normalizeData } from './onboardingModel'
import { buildCheckpointSections } from '../services/mock/onboardingMockService'
import { getEntryPath, getResumePath, isManagementPath, parseQuestionLocation } from './questionRoutes'
import { preserveUnreadableRecord, readOnboarding, writeOnboarding } from './onboardingStorage'

// v1(작가 소개 두 항목과 확인 여부)을 v2로 옮긴다. 원문은 첫 저장 때 백업 키에 남는다.
function migrateLegacy(value) {
  const data = createEmptyData()
  const about = value.stages.about
  const answers = about && typeof about.answers === 'object' ? Object.fromEntries(Object.entries(about.answers).filter(([, v]) => typeof v === 'string')) : {}
  data.stages.about.answers = answers
  data.lastPath = value.lastPath
  if (about?.confirmed) {
    const signature = checkpointSignature('about', data)
    data.checkpoints.about = { signature, sections: buildCheckpointSections('about', data), accepted: true }
  }
  return data
}

function initialState() {
  const read = readOnboarding()
  if (read.kind === 'current') return { data: normalizeData(read.value), blocked: null, legacyRaw: null }
  if (read.kind === 'legacy') return { data: migrateLegacy(read.value), blocked: null, legacyRaw: read.raw }
  if (read.kind === 'unreadable' || read.kind === 'newer') return { data: createEmptyData(), blocked: read.kind, legacyRaw: null }
  return { data: createEmptyData(), blocked: null, legacyRaw: null, error: read.kind === 'unavailable' ? 'unavailable' : null }
}

export function createOnboardingStore() {
  const initial = initialState()
  let blocked = initial.blocked
  let legacyRaw = initial.legacyRaw
  let snapshot = { data: initial.data, error: blocked || initial.error || null }
  const listeners = new Set()

  function commit(data, force = false) {
    if (data === snapshot.data && !force) return
    let error = blocked
    if (!error) {
      error = writeOnboarding(data, legacyRaw)
      if (!error) legacyRaw = null
    }
    snapshot = { data, error }
    listeners.forEach((notify) => notify())
  }

  const store = {
    getSnapshot: () => snapshot,
    subscribe(notify) {
      listeners.add(notify)
      return () => listeners.delete(notify)
    },
    update(recipe) {
      commit(recipe(snapshot.data))
    },
    updateStage(stageId, recipe) {
      const data = snapshot.data
      const stage = data.stages[stageId]
      const next = recipe(stage, data)
      if (next !== stage) commit({ ...data, stages: { ...data.stages, [stageId]: next } })
    },
    rememberQuestionPath(pathname, search) {
      const location = parseQuestionLocation(pathname)
      if (!location || location.kind === 'welcome') return
      const data = snapshot.data
      const path = pathname + search
      // 브랜드 안내(intro)는 다시 보기용이라 단계의 재개 위치로 남기지 않는다.
      const positions = location.kind === 'stage' && location.stageId !== 'products' && !search.includes('intro=') && data.positions[location.stageId] !== search
        ? { ...data.positions, [location.stageId]: search } : data.positions
      if (path !== data.lastPath || positions !== data.positions || data.mode !== 'questions') commit({ ...data, lastPath: path, positions, mode: 'questions' })
    },
    rememberManagementPath(pathname, search) {
      const data = snapshot.data
      const path = pathname + search
      if (!isManagementPath(pathname) || (data.managementPath === path && data.mode === 'management')) return
      commit({ ...data, managementPath: path, mode: 'management' })
    },
    // 손상·신버전 기록은 지우지 않고 별도 키로 보관한 뒤에만 새 저장을 시작한다.
    preserveAndResume() {
      if (blocked !== 'unreadable' && blocked !== 'newer') return false
      if (!preserveUnreadableRecord()) return false
      blocked = null
      commit(snapshot.data, true)
      return !snapshot.error
    },
  }
  return store
}

export const OnboardingContext = createContext(null)

export function useOnboardingStore() {
  return useContext(OnboardingContext)
}

export function useOnboarding() {
  const store = useContext(OnboardingContext)
  const { data, error } = useSyncExternalStore(store.subscribe, store.getSnapshot)
  return {
    store,
    data,
    resumePath: getResumePath(data),
    entryPath: getEntryPath(data),
    complete: flowComplete(data),
    storageError: error,
    rememberQuestionPath: store.rememberQuestionPath,
    rememberManagementPath: store.rememberManagementPath,
  }
}

export function useOnboardingStage(stageId) {
  const store = useContext(OnboardingContext)
  const { data } = useSyncExternalStore(store.subscribe, store.getSnapshot)
  return {
    ...data.stages[stageId],
    data,
    store,
    update: (recipe) => store.updateStage(stageId, recipe),
    updateAnswers: (patch) => store.updateStage(stageId, (stage) => {
      const changed = Object.entries(patch).some(([key, value]) => !Object.is(stage.answers[key], value))
      if (!changed) return stage
      const next = { ...stage, answers: { ...stage.answers, ...patch } }
      // 처음 이야기의 원답이 바뀌면 고른 첫 방향의 확정만 풀고 후보·편집은 보존한다.
      return stageId === 'start' ? { ...next, direction: { ...next.direction, approved: false } } : next
    }),
  }
}
