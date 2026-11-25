import { createContext, useContext, useSyncExternalStore } from 'react'
import { cancelAiJob, getAiJob } from '../services/api/aiJobs'
import { getOnboarding, onboardingView } from '../services/api/onboarding'
import { putProgress } from '../services/api/progress'
import { createAiJobTracker } from './aiJobTracker'
import { createChoiceSync } from './choiceSync'
import { createCheckpointSync } from './checkpointSync'
import { createProfileDraft, createStoryDraft } from './onboardingWrites'
import { createImageDraft, createPhotoUploader, createProductCreator, createProductDraft } from './productWrites'
import { createProgressSync } from './progressSync'
import { getEntryPath, getResumePath } from './questionRoutes'

const newer = (a, b) => BigInt(a.version) > BigInt(b.version)
const findImage = (data, imageId) => data.products.flatMap(product => product.images).find(image => image.productImageId === imageId)

const byOrder = (a, b) => a.sortOrder - b.sortOrder || (BigInt(a.productImageId) > BigInt(b.productImageId) ? 1 : -1)

// 상품은 상품 version과 사진별 version이 따로 올라간다(사진 메타데이터 저장은 상품 version을 올리지 않음). 상품은 더 새 version의 것을,
// 사진은 사진마다 더 새 version의 것을 남긴다. 같은 version이면 theirs(나중에 받은 서버 값)가 이긴다. mine에서 가져온 것이 없으면 theirs 그대로다.
export function mergeProduct(mine, theirs) {
  if (!mine) return theirs
  const mineNewer = newer(mine, theirs)
  const images = new Map(theirs.images.map(image => [image.productImageId, image]))
  let usedMine = mineNewer
  for (const image of mine.images) {
    const other = images.get(image.productImageId)
    if (!other || newer(image, other)) { images.set(image.productImageId, image); usedMine = true }
  }
  if (!usedMine) return theirs
  return { ...(mineNewer ? mine : theirs), images: [...images.values()].sort(byOrder) }
}

// 대표 상품(API 8.7)의 임시 계산: 쓰기 응답을 반영하는 동안 D-ON-01의 primaryProductId가 목록과 어긋나지 않게 한다. 재조회가 서버 값으로 바로잡는다.
const primaryOf = (products) => (products.find(product => product.basicReady) ?? products[0])?.productId ?? null

// 쓰기 응답과 동시에 진행된 재조회가 엇갈려도 행마다 더 새 version을 남긴다.
function mergeRows(current, fetched) {
  let kept = false
  const pickNewer = (mine, theirs) => {
    if (mine && newer(mine, theirs)) { kept = true; return mine }
    return theirs
  }
  const known = new Set(fetched.products.map(product => product.productId))
  const extra = current.products.filter(product => !known.has(product.productId))
  if (extra.length) kept = true
  const products = [...fetched.products.map(theirs => {
    const merged = mergeProduct(current.products.find(row => row.productId === theirs.productId), theirs)
    if (merged !== theirs) kept = true
    return merged
  }), ...extra]
  const data = {
    ...fetched,
    profile: pickNewer(current.profile, fetched.profile),
    storyAnswers: fetched.storyAnswers.map((row, i) => pickNewer(current.storyAnswers[i], row)),
    choiceItems: fetched.choiceItems.map((row, i) => pickNewer(current.choiceItems[i], row)),
    products,
    primaryProductId: extra.length ? primaryOf(products) : fetched.primaryProductId,
  }
  return { data: kept ? onboardingView(data) : fetched, kept }
}

export function createOnboardingStore(read = getOnboarding, progressApi = putProgress, jobApi = { getJob: getAiJob, cancelJob: cancelAiJob }) {
  let snapshot = { phase: 'loading' }
  let generation = 0
  let refreshGeneration = 0
  let latestRefresh = null
  let pending = false
  let progress = null
  const drafts = new Map()
  const choices = new Map()
  const checkpoints = new Map()
  const productDrafts = new Map()
  const imageDrafts = new Map()
  const productQueues = new Map()
  const uploaders = new Map()
  let creator = null
  let tracker = null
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
    for (const [itemKey, choice] of choices) choice.serverChanged(data.choiceItems.find(c => c.itemKey === itemKey))
    for (const [productId, draft] of productDrafts) draft.serverChanged(data.products.find(p => p.productId === productId))
    for (const [imageId, draft] of imageDrafts) draft.serverChanged(findImage(data, imageId))
  }

  // AI 작업 조회는 처음 필요할 때 만든다(스토어를 만들기만 해서는 타이머가 돌지 않음). 작업이 끝나거나 취소를 요청하면 D-ON-01을 한 번 다시 읽는다.
  function jobs() {
    if (!tracker) tracker = createAiJobTracker({ ...jobApi, onSettled: () => refresh() })
    return tracker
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
    // 상품(D-PD-02·04)·사진(D-IM-02~08). 서버가 준 상품 전체 또는 사진 결과를 받아 version이 더 새로울 때만 반영한다.
    applyProduct(product) {
      applyWrite(data => {
        const exists = data.products.some(row => row.productId === product.productId)
        const products = exists ? data.products.map(row => row.productId === product.productId ? mergeProduct(row, product) : row) : [...data.products, product]
        return { ...data, products, primaryProductId: exists ? data.primaryProductId : primaryOf(products) }
      })
    },
    applyImage(image) {
      applyWrite(data => ({ ...data, products: data.products.map(product => product.productId !== image.productId ? product : {
        ...product, images: product.images.map(row => row.productImageId === image.productImageId && !newer(row, image) ? image : row) }) }))
    },
    // ImageResult: 사진과 상품 머리(version·basicReady·primaryImageId)를 함께 반영한다. 교체·업로드는 상품 version을 올린다.
    applyImageResult({ image, product: head }) {
      applyWrite(data => ({ ...data, products: data.products.map(row => {
        if (row.productId !== head.productId) return row
        const images = row.images.some(item => item.productImageId === image.productImageId)
          ? row.images.map(item => item.productImageId === image.productImageId ? image : item) : [...row.images, image]
        return mergeProduct(row, { ...row, version: head.version, basicReady: head.basicReady, primaryImageId: head.primaryImageId, images: images.sort(byOrder) })
      }) }))
      const updated = snapshot.phase === 'ready' ? snapshot.data.products.find(row => row.productId === head.productId) : null
      if (updated) productDrafts.get(head.productId)?.serverChanged(updated)
    },
    product: (productId) => snapshot.phase === 'ready' ? snapshot.data.products.find(row => row.productId === productId) : undefined,
    image: (productId, imageId) => store.product(productId)?.images.find(row => row.productImageId === imageId),
    // 같은 상품의 상품 정보·사진 쓰기는 상품 version을 함께 쓰므로 한 줄로 직렬화한다.
    productQueue(productId) {
      if (!productQueues.has(productId)) {
        let chain = Promise.resolve()
        productQueues.set(productId, (task) => { const run = chain.then(task); chain = run.then(() => {}, () => {}); return run })
      }
      return productQueues.get(productId)
    },
    productDraft(productId) {
      if (!productDrafts.has(productId)) productDrafts.set(productId, createProductDraft(store, store.product(productId)))
      return productDrafts.get(productId)
    },
    imageDraft(productId, imageId) {
      if (!imageDrafts.has(imageId)) imageDrafts.set(imageId, createImageDraft(store, productId, store.image(productId, imageId)))
      return imageDrafts.get(imageId)
    },
    productCreator() {
      if (!creator) creator = createProductCreator(store)
      return creator
    },
    photoUploader(productId) {
      if (!uploaders.has(productId)) uploaders.set(productId, createPhotoUploader({ store, productId }))
      return uploaders.get(productId)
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
    // 후보 항목 하나의 선택·편집·생성 접수·작업 조회(D-CH-02~04, D-AI-01·02). 화면을 옮겨도 남는다.
    choice(itemKey) {
      if (!choices.has(itemKey)) choices.set(itemKey, createChoiceSync({ store, itemKey, tracker: jobs() }))
      return choices.get(itemKey)
    },
    choices: () => [...choices.values()],
    // 단계 정리 하나의 만들기·확인(D-CP-01·02). 화면을 옮겨도 진행 중인 요청과 큐가 남는다.
    checkpoint(stageKey) {
      if (!checkpoints.has(stageKey)) checkpoints.set(stageKey, createCheckpointSync({ store, stageKey }))
      return checkpoints.get(stageKey)
    },
    progress() {
      if (!progress) progress = createProgressSync({
        progress: snapshot.data.progress, put: progressApi,
        onSaved: saved => { if (snapshot.phase === 'ready') ready(onboardingView({ ...snapshot.data, progress: saved }), snapshot.stale) },
      })
      return progress
    },
    hasUnsaved: () => [...drafts.values(), ...productDrafts.values(), ...imageDrafts.values()].some(draft => draft.hasUnsaved()) ||
      [...choices.values()].some(choice => choice.hasUnsaved()) || [...uploaders.values()].some(uploader => uploader.busy()),
    // 열린 입력을 모두 저장한 뒤 서버 판정을 다시 읽는다. 저장이나 재조회가 실패하면 false.
    async settle() {
      const results = await Promise.all([...drafts.values(), ...productDrafts.values(), ...imageDrafts.values()].map(draft => draft.flush()))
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

const noSubscribe = () => () => {}
const noSnapshot = () => null
// 없을 수도 있는 원본(예: 아직 고르지 않은 후보의 입력)을 구독한다. 없으면 null.
export function useOptionalExternal(source) {
  return useSyncExternalStore(source?.subscribe ?? noSubscribe, source?.getSnapshot ?? noSnapshot)
}
