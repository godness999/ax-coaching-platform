import { createContext, useContext, useSyncExternalStore } from 'react'
import { aboutCheckpointPath, aboutStage, getMissingAboutFields } from './aboutQuestion'
import { getQuestionResumePath, questionWelcomePath } from './navigation'
import { readOnboarding, writeOnboarding } from './onboardingStorage'

const emptyStage = { answers: {}, confirmed: false }

function getStage(stages, stageId) {
  return Object.hasOwn(stages, stageId) ? stages[stageId] : emptyStage
}

function resolveQuestionPath(pathname, stages) {
  const path = getQuestionResumePath(pathname)
  if (path === aboutCheckpointPath && getMissingAboutFields(getStage(stages, aboutStage.id).answers).length) {
    return aboutStage.path
  }
  return path
}

export function createOnboardingStore() {
  let snapshot = readOnboarding()
  const readError = snapshot.error
  const listeners = new Set()

  function commit(data) {
    if (data === snapshot.data) return
    snapshot = { data, error: readError || writeOnboarding(data) }
    listeners.forEach((notify) => notify())
  }

  function updateStage(stageId, update, nextPath) {
    const data = snapshot.data
    const stage = getStage(data.stages, stageId)
    const nextStage = update(stage)
    const stages = nextStage === stage ? data.stages : { ...data.stages, [stageId]: nextStage }
    const lastPath = resolveQuestionPath(nextPath, stages) || data.lastPath
    if (stages !== data.stages || lastPath !== data.lastPath) commit({ ...data, stages, lastPath })
  }

  return {
    getSnapshot: () => snapshot,
    subscribe(notify) {
      listeners.add(notify)
      return () => listeners.delete(notify)
    },
    updateAnswers(stageId, patch) {
      updateStage(stageId, (stage) => {
        const changed = Object.entries(patch).some(([key, value]) => !Object.is(stage.answers[key], value))
        if (!changed) return stage
        return { ...stage, answers: { ...stage.answers, ...patch }, confirmed: false }
      })
    },
    confirmStage(stageId, nextPath) {
      updateStage(stageId, (stage) => stage.confirmed ? stage : { ...stage, confirmed: true }, nextPath)
    },
    rememberQuestionPath(pathname) {
      const data = snapshot.data
      const path = resolveQuestionPath(pathname, data.stages)
      if (path && path !== data.lastPath) commit({ ...data, lastPath: path })
    },
  }
}

export const OnboardingContext = createContext(null)

export function useOnboarding() {
  const store = useContext(OnboardingContext)
  const { data, error } = useSyncExternalStore(store.subscribe, store.getSnapshot)

  return {
    resumePath: resolveQuestionPath(data.lastPath, data.stages) || questionWelcomePath,
    storageError: error,
    rememberQuestionPath: store.rememberQuestionPath,
  }
}

export function useOnboardingStage(stageId) {
  const store = useContext(OnboardingContext)
  const { data } = useSyncExternalStore(store.subscribe, store.getSnapshot)

  return {
    ...getStage(data.stages, stageId),
    updateAnswers: (patch) => store.updateAnswers(stageId, patch),
    confirm: (nextPath) => store.confirmStage(stageId, nextPath),
  }
}
