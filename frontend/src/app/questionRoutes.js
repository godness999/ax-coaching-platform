import { getQuestionCheckpointPath, managementDefaultPath, questionCompletePath, questionStages, questionWelcomePath } from './navigation'
import { checkpointKeys, findProduct } from './onboardingModel'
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
    return '?step=' + (data.stageStatus.about.ready ? step : 0)
  }
  if (stageId === 'start') {
    const start = data.stages.start
    const direction = start.direction
    const view = params.get('view')
    const open = data.storyAnswers.findIndex(a => !a.valid && !a.skipped)
    const reachable = open < 0 ? 4 : open
    if (view === 'review' && direction.selected !== null) return '?view=review'
    if ((view === 'choose' || view === 'review') && direction.candidates.length) return '?view=choose'
    if (params.has('q')) {
      const q = Math.min(clamp(int(params.get('q'), 0), 0, 4), reachable)
      const pane = params.get('pane')
      return '?q=' + q + (['detail', 'summary'].includes(pane) && data.storyAnswers[q].valid ? '&pane=' + pane : '')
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
  const block = data.status.firstBlocked
  if (!block) return null
  const key = block.stageKey.toLowerCase()
  if (checkpointKeys.indexOf(key) >= upto) return null
  return block.reason === 'NOT_READY'
    ? { to: stageEntry(key, data), notice: stageBlockedNotice[key] }
    : { to: getQuestionCheckpointPath(key), notice: checkpointMeta[key].label + ' 정리를 먼저 확인해 주세요.' }
}

function resolveProductPath(location, data) {
  const base = '/questions/products'
  if (!location.productId) return { to: base }
  const product = findProduct(data, location.productId)
  const own = base + '/' + location.productId
  if (!product) return { to: own + (location.section === 'basic' ? '' : '/' + location.section + (location.part ? '/' + location.part : '') + (location.view ? '/' + location.view : '')), missing: 'product' }
  if (location.section === 'basic') return { to: own }
  if (!product.basicReady) return { to: own, notice: stageBlockedNotice.products }
  if (location.section === 'details') return { to: own + '/details/' + clamp(int(location.part, 0), 0, 2) }
  if (!location.part) return { to: own + '/photos' }
  const photo = product.images.find(({ productImageId }) => productImageId === location.part)
  const photoPath = own + '/photos/' + location.part
  if (!photo) return { to: photoPath + (location.view ? '/' + location.view : ''), missing: 'photo' }
  if (!location.view) return { to: photoPath }
  if (!photoViews.includes(location.view.toLowerCase())) return { to: photoPath }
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
    return data.stageStatus[location.stageId].ready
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
  if (data.lastPath) {
    const [pathname, search] = splitPath(data.lastPath)
    const resolved = resolveQuestionLocation(pathname, search, data)
    if (resolved && !resolved.missing) return resolved.to
  }
  // 위치 저장 전에 업무 입력만 저장된 경우도 처음 막힌 단계에서 이어간다.
  const profile = data.profile
  const hasInput = data.lastPath || Object.values(data.positions).some(Boolean) || data.progress.brandIntroSeen ||
    [profile.creatorName, profile.workField, profile.workshopName, profile.representativeWorks, profile.productionMethod,
      profile.activityYears, profile.region, profile.referenceLink, profile.careerDescription, profile.introduction].some(v => v != null && v !== '') ||
    data.products.length || data.resultHeads.length || data.storyAnswers.some(a => a.answerText || a.detailText || a.skipped || a.followupText) ||
    data.choiceItems.some(c => c.candidates.length || c.pendingAiJobId) || data.status.stages.some(s => s.ready || s.checkpointStatus !== 'NOT_BUILT')
  return (hasInput && findBlock(data, checkpointKeys.length)?.to) || questionWelcomePath
}

// 복구용 query가 있는 주소는 진입 판단으로 되돌린다(App의 RecoveryBoundary).
export function isRecoverySearch(search) {
  const params = new URLSearchParams(search)
  return params.has('recovery') || params.get('panel') === 'recovery'
}

// 루트(/) 진입 목적지. 완료 조건을 실제로 모두 갖추었으면 저장된 mode·managementPath와 관계없이 항상 제작(/work)을 연다.
// 완료 전(완료 뒤 답을 바꿔 조건이 풀린 경우 포함)에는 저장된 위치를 재개한다. 위치만 없으면 처음 막힌 단계, 초기 행만 있으면 소개를 연다.
// 이전 단계가 남긴 managementPath 필드는 지우거나 바꾸지 않고 읽지도 않는다.
export function getEntryPath(data) {
  return data.status.complete ? managementDefaultPath : getResumePath(data)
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
