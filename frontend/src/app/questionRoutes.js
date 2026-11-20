import { matchPath } from 'react-router-dom'
import { auxiliaryPages, detailPages, getQuestionCheckpointPath, managementDefaultPath, managementGroups, questionCompletePath, questionStages, questionWelcomePath, workPages } from './navigation'
import { checkpointAccepted, checkpointKeys, findProduct, flowComplete, productBasicReady, stageReady, storyFirstOpen, isStoryAnswerValid } from './onboardingModel'
import { checkpointMeta, stageBlockedNotice } from './questionContent'

const stagePaths = Object.fromEntries(questionStages.map(({ id, path }) => [id, path]))
const positionKeys = { about: ['step'], start: ['q', 'pane', 'view'], brand: ['intro', 'item', 'view'], design: ['item', 'view'] }
const photoViews = ['request', 'review']

function int(value, fallback) {
  return /^\d+$/.test(value ?? '') ? Number(value) : fallback
}
const clamp = (value, min, max) => Math.min(max, Math.max(min, value))

export function parseQuestionLocation(pathname) {
  if (typeof pathname !== 'string' || /[\\]/.test(pathname)) return null
  const path = pathname.replace(/\/+$/, '')
  const lower = path.toLowerCase()
  if (lower === questionWelcomePath) return { kind: 'welcome' }
  if (lower === questionCompletePath) return { kind: 'complete' }
  const checkpoint = lower.match(/^\/questions\/checkpoint\/([a-z]+)$/)
  if (checkpoint) return checkpointKeys.includes(checkpoint[1]) ? { kind: 'checkpoint', stageId: checkpoint[1] } : null
  const stage = questionStages.find((s) => s.path === lower)
  if (stage) return { kind: 'stage', stageId: stage.id }
  const product = path.match(/^\/questions\/products\/([^/]+)(?:\/(details|photos)(?:\/([^/]+)(?:\/([^/]+))?)?)?$/i)
  if (!product) return null
  const [, productId, section, part, view] = product
  if (section?.toLowerCase() === 'details' && view) return null
  return { kind: 'stage', stageId: 'products', productId, section: section?.toLowerCase() || 'basic', part, view }
}

function viewFor(item, view) {
  if (view === 'review' && item.selected !== null) return '&view=review'
  if ((view === 'choose' || view === 'review') && item.candidates.length) return '&view=choose'
  if (view) return ''
  return item.selected !== null ? '&view=review' : item.candidates.length ? '&view=choose' : ''
}

// 각 단계 안의 세부 위치(query)를 현재 자료로 갈 수 있는 위치로 맞춘다.
export function canonicalStageSearch(stageId, search, data, useStored = true) {
  const params = new URLSearchParams(search)
  const keys = positionKeys[stageId]
  if (!keys) return ''
  if (useStored && !keys.some((key) => params.has(key)) && data.positions[stageId]) return canonicalStageSearch(stageId, data.positions[stageId], data, false)

  if (stageId === 'about') {
    const step = clamp(int(params.get('step'), 0), 0, 6)
    // 첫 화면도 ?step=0으로 명시해 '위치 미지정(저장 위치로 재개)'과 구분한다.
    return '?step=' + (stageReady('about', data) ? step : 0)
  }
  if (stageId === 'start') {
    const start = data.stages.start
    const direction = start.direction
    const view = params.get('view')
    const reachable = Math.min(storyFirstOpen(start), 4)
    if (view === 'review' && direction.selected !== null) return '?view=review'
    if ((view === 'choose' || view === 'review') && direction.candidates.length) return '?view=choose'
    if (params.has('q')) {
      const q = Math.min(clamp(int(params.get('q'), 0), 0, 4), reachable)
      const pane = params.get('pane')
      return '?q=' + q + (['detail', 'summary'].includes(pane) && isStoryAnswerValid(q, start.answers[q]) ? '&pane=' + pane : '')
    }
    if (direction.selected !== null) return '?view=review'
    if (direction.candidates.length) return '?view=choose'
    return '?q=' + reachable
  }
  const items = data.stages[stageId].items
  if (stageId === 'brand' && (params.has('intro') || !data.stages.brand.introSeen)) return '?intro=' + clamp(int(params.get('intro'), 0), 0, 2)
  const firstOpen = items.findIndex((item) => !item.approved)
  const reachable = firstOpen < 0 ? items.length - 1 : firstOpen
  const index = Math.min(params.has('item') ? clamp(int(params.get('item'), 0), 0, items.length - 1) : reachable, reachable)
  return '?item=' + index + viewFor(items[index], params.get('view'))
}

function stageEntry(stageId, data) {
  return stagePaths[stageId] + canonicalStageSearch(stageId, '', data)
}

function findBlock(data, upto) {
  for (const key of checkpointKeys.slice(0, upto)) {
    if (!stageReady(key, data)) return { to: stageEntry(key, data), notice: stageBlockedNotice[key] }
    if (!checkpointAccepted(key, data)) return { to: getQuestionCheckpointPath(key), notice: checkpointMeta[key].label + ' 정리를 먼저 확인해 주세요.' }
  }
  return null
}

function resolveProductPath(location, data) {
  const base = '/questions/products'
  if (!location.productId) return { to: base }
  const product = findProduct(data, location.productId)
  const own = base + '/' + location.productId
  if (!product) return { to: own + (location.section === 'basic' ? '' : '/' + location.section + (location.part ? '/' + location.part : '') + (location.view ? '/' + location.view : '')), missing: 'product' }
  if (location.section === 'basic') return { to: own }
  if (!productBasicReady(product)) return { to: own, notice: stageBlockedNotice.products }
  if (location.section === 'details') return { to: own + '/details/' + clamp(int(location.part, 0), 0, 2) }
  if (!location.part) return { to: own + '/photos' }
  const photo = product.photos.find(({ id }) => id === location.part)
  const photoPath = own + '/photos/' + location.part
  if (!photo) return { to: photoPath + (location.view ? '/' + location.view : ''), missing: 'photo' }
  if (!location.view) return { to: photoPath }
  if (!photoViews.includes(location.view.toLowerCase()) || !photo.assetId) return { to: photoPath }
  return { to: photoPath + '/' + location.view.toLowerCase() }
}

// 요청한 문답 위치를 선행 조건·확인 상태에 맞춰 이동할 위치로 바꾼다. null은 등록되지 않은 경로다.
export function resolveQuestionLocation(pathname, search, data) {
  const location = parseQuestionLocation(pathname)
  if (!location) return null
  if (location.kind === 'welcome') return { to: questionWelcomePath }
  const stageIndex = location.kind === 'complete' ? checkpointKeys.length : checkpointKeys.indexOf(location.stageId)
  const block = findBlock(data, stageIndex)
  if (block) return block
  if (location.kind === 'complete') return { to: questionCompletePath }
  if (location.kind === 'checkpoint') {
    return stageReady(location.stageId, data)
      ? { to: getQuestionCheckpointPath(location.stageId) }
      : { to: stageEntry(location.stageId, data), notice: stageBlockedNotice[location.stageId] }
  }
  if (location.stageId === 'products') return resolveProductPath(location, data)
  return { to: stagePaths[location.stageId] + canonicalStageSearch(location.stageId, search, data) }
}

function splitPath(value) {
  const index = value.indexOf('?')
  return index < 0 ? [value, ''] : [value.slice(0, index), value.slice(index)]
}

export function getResumePath(data) {
  if (!data.lastPath) return questionWelcomePath
  const [pathname, search] = splitPath(data.lastPath)
  const resolved = resolveQuestionLocation(pathname, search, data)
  return resolved && !resolved.missing ? resolved.to : questionWelcomePath
}

const managementPatterns = [
  ...managementGroups.flatMap(({ items }) => items).map(({ path }) => path),
  ...auxiliaryPages.map(({ path }) => path),
  ...workPages.map(({ path }) => path),
  ...detailPages.map(({ path }) => path),
  '/funding',
]
export function isManagementPath(pathname) {
  return managementPatterns.some((pattern) => matchPath(pattern, pathname))
}

// 복구용 query가 있는 주소는 진입 판단으로 되돌린다(App의 RecoveryBoundary).
export function isRecoverySearch(search) {
  const params = new URLSearchParams(search)
  return params.has('recovery') || params.get('panel') === 'recovery'
}

// 완료 후 관리 모드면 마지막 관리 주소와 query를 복원한다. 등록된 관리 경로가 아니거나
// 복구 query 때문에 다시 진입 판단으로 돌아오는 주소는 복원하지 않고 기본 관리 화면을 연다.
export function getEntryPath(data) {
  if (data.mode === 'management' && flowComplete(data)) {
    const [pathname, search] = splitPath(data.managementPath || '')
    return isManagementPath(pathname) && !isRecoverySearch(search) ? data.managementPath : managementDefaultPath
  }
  return getResumePath(data)
}

// 문답 상단의 현재 세부 위치 표시
export function describeQuestionPosition(pathname, search) {
  const location = parseQuestionLocation(pathname)
  if (!location || location.kind === 'welcome') return ''
  if (location.kind === 'complete') return '다섯 단계 확인'
  if (location.kind === 'checkpoint') return '정리 · ' + (checkpointKeys.indexOf(location.stageId) + 1) + ' / 5'
  const params = new URLSearchParams(search)
  if (location.stageId === 'about') return (int(params.get('step'), 0) + 1) + ' / 7'
  if (location.stageId === 'start') return params.get('view') === 'choose' ? '방향 고르기' : params.get('view') === 'review' ? '방향 확인' : (int(params.get('q'), 0) + 1) + ' / 5'
  if (location.stageId === 'brand') return params.has('intro') ? '시작 전' : (int(params.get('item'), 0) + 1) + ' / 7'
  if (location.stageId === 'design') return (int(params.get('item'), 0) + 1) + ' / 5'
  if (!location.productId) return '시작'
  if (location.section === 'basic') return '1 / 5'
  if (location.section === 'details') return (int(location.part, 0) + 2) + ' / 5'
  return location.part ? '제품 사진' : '5 / 5'
}
