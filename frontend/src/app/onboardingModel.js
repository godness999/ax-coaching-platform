import { aboutOptionalSteps, aboutRequiredFields, brandLayerNames, designLayerNames } from './questionContent.js'

// 저장 형식 v2. 화면 열림 상태(편집창 열림 등)는 담지 않고 업무 데이터와 진행 위치만 담는다.
export const checkpointKeys = ['about', 'start', 'brand', 'products', 'design']
export const aboutFieldNames = [...aboutRequiredFields, ...aboutOptionalSteps].map(({ name }) => name).concat('provinceCode')

export function isRecord(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
}

export function emptyChoice() {
  return { candidates: [], basis: null, selected: null, edits: {}, approved: false }
}

export function createEmptyData() {
  return {
    version: 2,
    lastPath: null,
    positions: {},
    mode: 'questions',
    managementPath: null,
    stages: {
      about: { answers: {} },
      start: { answers: {}, details: {}, skipped: {}, summaries: {}, followups: {}, direction: emptyChoice() },
      brand: { introSeen: false, items: brandLayerNames.map(emptyChoice) },
      products: { items: [] },
      design: { items: designLayerNames.map(emptyChoice) },
    },
    checkpoints: {},
    results: [],
  }
}

const text = (value) => typeof value === 'string' ? value : ''
const stringMap = (value) => isRecord(value) ? Object.fromEntries(Object.entries(value).filter(([, v]) => typeof v === 'string')) : {}

function normalizeChoice(value) {
  if (!isRecord(value)) return emptyChoice()
  const candidates = Array.isArray(value.candidates) ? value.candidates.filter((c) => isRecord(c) && typeof c.text === 'string') : []
  const selected = Number.isInteger(value.selected) && value.selected >= 0 && value.selected < candidates.length ? value.selected : null
  return { ...value, candidates, basis: typeof value.basis === 'string' ? value.basis : null, selected, edits: stringMap(value.edits), approved: value.approved === true && selected !== null }
}

function normalizeItems(value, length) {
  return Array.from({ length }, (_, i) => normalizeChoice(Array.isArray(value) ? value[i] : null))
}

function normalizePhoto(value) {
  if (!isRecord(value) || typeof value.id !== 'string') return null
  return {
    ...value, filename: text(value.filename), assetId: typeof value.assetId === 'string' ? value.assetId : null, prompt: text(value.prompt),
    checks: isRecord(value.checks) ? value.checks : {}, candidates: Array.isArray(value.candidates) ? value.candidates : [],
    selected: Number.isInteger(value.selected) ? value.selected : null, approved: value.approved === true
  }
}

function normalizeProduct(value) {
  if (!isRecord(value) || typeof value.id !== 'string') return null
  return {
    ...value, name: text(value.name), material: text(value.material), price: text(value.price), size: text(value.size), method: text(value.method),
    description: text(value.description), photos: Array.isArray(value.photos) ? value.photos.map(normalizePhoto).filter(Boolean) : []
  }
}

// 일부 항목이 빠지거나 형식이 다른 기록도 알 수 있는 값은 살리고 나머지는 기본값으로 채운다.
export function normalizeData(raw) {
  const empty = createEmptyData()
  const stages = isRecord(raw.stages) ? raw.stages : {}
  const about = isRecord(stages.about) ? stages.about : {}
  const start = isRecord(stages.start) ? stages.start : {}
  const brand = isRecord(stages.brand) ? stages.brand : {}
  const products = isRecord(stages.products) ? stages.products : {}
  const design = isRecord(stages.design) ? stages.design : {}
  return {
    ...raw,
    version: 2,
    lastPath: typeof raw.lastPath === 'string' ? raw.lastPath : null,
    positions: stringMap(raw.positions),
    mode: raw.mode === 'management' ? 'management' : 'questions',
    managementPath: typeof raw.managementPath === 'string' ? raw.managementPath : null,
    stages: {
      ...stages,
      about: { ...about, answers: stringMap(about.answers) },
      start: {
        ...start, answers: stringMap(start.answers), details: stringMap(start.details), skipped: isRecord(start.skipped) ? start.skipped : {},
        summaries: stringMap(start.summaries), followups: stringMap(start.followups), direction: normalizeChoice(start.direction)
      },
      brand: { ...brand, introSeen: brand.introSeen === true, items: normalizeItems(brand.items, brandLayerNames.length) },
      products: { ...products, items: Array.isArray(products.items) ? products.items.map(normalizeProduct).filter(Boolean) : [] },
      design: { ...design, items: normalizeItems(design.items, designLayerNames.length) },
    },
    checkpoints: isRecord(raw.checkpoints) ? raw.checkpoints : empty.checkpoints,
    results: Array.isArray(raw.results) ? raw.results.filter(isRecord) : [],
  }
}

/* 후보 선택·편집 — 후보마다 편집본을 따로 보관해 왕복해도 남는다. */
export function choiceText(item) {
  if (!item || item.selected === null) return ''
  const edit = item.edits?.[item.selected]
  return typeof edit === 'string' ? edit : item.candidates[item.selected]?.text || ''
}
export function selectChoice(item, index) {
  return item.selected === index ? item : { ...item, selected: index, approved: false }
}
export function editChoice(item, value) {
  return { ...item, edits: { ...item.edits, [item.selected]: value }, approved: false }
}
export function replaceCandidates(candidates, basis) {
  return { ...emptyChoice(), candidates, basis }
}

/* 작가 소개 */
export function aboutAnswer(data, name) {
  return text(data.stages.about.answers[name])
}
export function missingAboutFields(data) {
  return aboutRequiredFields.filter(({ name }) => !aboutAnswer(data, name).trim())
}
// 공방 이름을 적지 않았다면 앱이 이름을 지어내지 않는다.
export function workshopName(data) {
  return aboutAnswer(data, 'brandName').trim()
}

/* 처음 이야기 */
export function isStoryAnswerValid(index, value) {
  if (index === 4) return /^\d+$/.test(String(value ?? '').trim()) && Number(value) > 0
  return String(value ?? '').trim().length >= 5
}
export function storyFirstOpen(start) {
  const index = [0, 1, 2, 3, 4].findIndex((i) => !isStoryAnswerValid(i, start.answers[i]) && !start.skipped[i])
  return index < 0 ? 5 : index
}
// 건너뛴 답은 초안을 보존하되 제안 근거에서 뺀다.
export function storyEvidence(start) {
  return [0, 1, 2, 3, 4].map((i) => start.skipped[i] || !isStoryAnswerValid(i, start.answers[i]) ? '' : [start.answers[i], start.details[i]].filter((v) => v && v.trim()).join('\n').trim())
}

/* 상품 */
export function isPositivePrice(value) {
  return /^\d+$/.test(String(value ?? '').trim()) && Number(value) > 0
}
// 서버가 계산한 값(basicReady)을 쓴다. 서버 자료가 아닌 입력 중인 값만 넘어온 경우에만 직접 판단한다.
export function productBasicReady(product) {
  if (!product) return false
  if (typeof product.basicReady === 'boolean') return product.basicReady
  return !!product.name?.trim() && !!product.material?.trim() && isPositivePrice(product.price)
}
// 대표 상품은 서버가 정한 primaryProductId를 따른다(API 8.7).
export function primaryProduct(data) {
  const items = data.stages.products.items
  return items.find((item) => item.productId === data.primaryProductId) || items[0] || null
}
// 상품을 대표하는 사진: 서버가 정한 대표 사진(primaryImageId), 없으면 첫 사진. 서버 사진(ProductImage)을 돌려준다.
export function productPhoto(product) {
  return product?.images?.find((image) => image.productImageId === product.primaryImageId) || product?.images?.[0] || null
}
export function findProduct(data, productId) {
  return data.stages.products.items.find(({ id }) => id === productId) || null
}

/* 단계 준비 조건과 정리 확인 */
export function stageReady(key, data) {
  const { start, brand, design } = data.stages
  if (key === 'about') return missingAboutFields(data).length === 0
  if (key === 'start') return start.direction.approved && !!choiceText(start.direction).trim()
  if (key === 'brand') return brand.items.every((item) => item.approved && choiceText(item).trim().length >= 5)
  if (key === 'products') return data.stages.products.items.some(productBasicReady)
  if (key === 'design') return design.items.every((item) => item.approved && !!choiceText(item).trim())
  return false
}

export function checkpointSignature(key, data) {
  const { about, start, brand, design } = data.stages
  if (key === 'about') return JSON.stringify(aboutFieldNames.filter((n) => n !== 'provinceCode').map((n) => text(about.answers[n]).trim()))
  if (key === 'start') return JSON.stringify([0, 1, 2, 3, 4].map((i) => [text(start.answers[i]), text(start.details[i]), !!start.skipped[i]]).concat([choiceText(start.direction)]))
  if (key === 'brand') return JSON.stringify(brand.items.map((item) => [choiceText(item), item.approved]))
  if (key === 'products') {
    const p = primaryProduct(data)
    return JSON.stringify(p ? [p.id, p.name, p.material, p.price, p.size, p.method, p.description, p.photos.filter((ph) => ph.assetId).map((ph) => [ph.id, ph.filename])] : [])
  }
  if (key === 'design') return JSON.stringify(design.items.map((item) => [item.selected, item.candidates[item.selected]?.title || '', choiceText(item), item.approved]))
  return ''
}

export function checkpointRecord(key, data) {
  const record = data.checkpoints[key]
  return isRecord(record) ? record : null
}
export function checkpointAccepted(key, data) {
  const record = checkpointRecord(key, data)
  return !!record?.accepted && record.signature === checkpointSignature(key, data)
}
export function flowComplete(data) {
  return checkpointKeys.every((key) => stageReady(key, data) && checkpointAccepted(key, data))
}

/* 결과함 — 같은 출처의 글이 바뀌면 새 버전으로 남기고 과거 기록을 덮어쓰지 않는다. */
export function recordResult(data, { source, title, type, text: body }) {
  const last = data.results.filter((r) => r.source === source).at(-1)
  if (last && last.text === body) return data
  const version = (last?.version || 0) + 1
  return { ...data, results: [...data.results, { id: source + '-v' + version, source, title, type, text: body, version, at: new Date().toISOString() }] }
}
export function latestResult(data, source) {
  return data.results.filter((r) => r.source === source).at(-1) || null
}
