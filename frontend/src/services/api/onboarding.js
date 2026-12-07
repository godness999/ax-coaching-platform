import { invalidResponse } from './client.js'

export const stageKeys = ['ABOUT', 'START', 'BRAND', 'PRODUCTS', 'DESIGN']
export const itemKeys = ['DIRECTION', 'BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL',
  'DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE']
const checkpointStates = ['NOT_BUILT', 'STALE', 'READY', 'ACCEPTED', 'NEEDS_RECHECK']
export const storyKeys = ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL']
const string = (value) => typeof value === 'string'
const nullableString = (value) => value === null || string(value)
const boolean = (value) => typeof value === 'boolean'
const decimal = (value) => string(value) && /^(0|[1-9]\d*)$/.test(value)
export const validLong = (value) => decimal(value) && (value.length < 19 || value.length === 19 && value <= '9223372036854775807')
export const id = (value) => validLong(value) && value !== '0'
const nullableId = (value) => value === null || id(value)

const plainObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

function validCandidate(candidate, i) {
  return id(candidate?.choiceCandidateId) && candidate.candidateNo === i && string(candidate.title) && string(candidate.originalText) &&
    nullableString(candidate.editedText) && [candidate.summary, candidate.reason, candidate.evidenceText].every(nullableString) &&
    (candidate.attributes === null || plainObject(candidate.attributes)) &&
    (candidate.attributes?.swatches === undefined || Array.isArray(candidate.attributes.swatches) && candidate.attributes.swatches.every(string))
}

// 현재 묶음은 후보 0개(아직 없음) 또는 3개이며, 선택 후보는 그 안에 있어야 한다(API 6.4). 이전 묶음은 응답에 오지 않는다.
export function validChoice(item) {
  return id(item?.choiceItemId) && itemKeys.includes(item.itemKey) && validLong(item.version) && boolean(item.approved) && string(item.text) &&
    boolean(item.candidatesStale) && nullableId(item.pendingAiJobId) && nullableId(item.selectedCandidateId) &&
    Array.isArray(item.candidates) && (item.generationNo === null ? item.candidates.length === 0 : Number.isInteger(item.generationNo) && item.generationNo > 0 && item.candidates.length === 3) &&
    item.candidates.every(validCandidate) && new Set(item.candidates.map(c => c.choiceCandidateId)).size === item.candidates.length &&
    (item.selectedCandidateId === null || item.candidates.some(c => c.choiceCandidateId === item.selectedCandidateId))
}

const hash = (value) => string(value) && /^[0-9a-f]{64}$/.test(value)

// D-ON-01의 Checkpoint와 D-CP-01·02 응답이 같이 쓴다(API 7.1). 정리를 만들었으면 sections와 inputHash가 함께 있고, 확인했으면 결과 버전이 연결돼 있다.
export function validCheckpoint(checkpoint) {
  const c = checkpoint
  return stageKeys.includes(c?.stageKey) && validLong(c.version) && checkpointStates.includes(c.status) && hash(c.currentInputHash) &&
    (c.sections === null ? c.inputHash === null && c.builtAt === null :
      Array.isArray(c.sections) && c.sections.length > 0 && c.sections.every(s => string(s?.heading) && string(s.body)) && hash(c.inputHash) && string(c.builtAt)) &&
    (c.acceptedAt === null ? c.acceptedResultId === null : string(c.acceptedAt) && id(c.acceptedResultId))
}

// 결과 버전(API 7.1 ResultVersion). resultHeads는 본문이 없으므로 이 형식이 아니다.
export function validResultVersion(result) {
  return id(result?.resultId) && id(result.documentId) && string(result.resultSource) && string(result.documentType) && string(result.title) &&
    Number.isInteger(result.version) && result.version > 0 && string(result.body) && string(result.confirmedAt)
}

// 상품 소개글의 확정 버전(W2-7, D-RS-01). 문답 결과와 같은 목록에 오지만 resultSource가 null이고 상품·제작 작업 ID와 버전 출처가 있다.
export const descriptionSourceTypes = ['MANUAL_EDIT', 'AI_GENERATED', 'REVIEW_APPLIED']
export function validDescriptionResult(result) {
  return id(result?.resultId) && id(result.documentId) && result.resultSource === null && result.documentType === 'PRODUCT_DESCRIPTION' &&
    id(result.productId) && id(result.workProjectId) && string(result.title) && Number.isInteger(result.version) && result.version > 0 &&
    string(result.body) && string(result.confirmedAt) && descriptionSourceTypes.includes(result.sourceType) && boolean(result.latestConfirmed)
}

export const cutCodes = ['FRONT', 'TOP', 'SIDE', 'ANGLE_45', 'DETAIL']
export const checkNames = ['shape', 'pattern', 'color', 'detail', 'lighting']

// 사진 한 장(API 7.1 ProductImage). 화면에서 쓰는 필드를 모두 확인한다(imageUrl은 D-IM-03 경로).
export function validImage(image) {
  const requests = image?.compositionRequests
  return id(image?.productImageId) && id(image.productId) && validLong(image.version) && string(image.originalFilename) && string(image.contentType) &&
    decimal(image.byteSize) && Number.isInteger(image.sortOrder) && cutCodes.includes(image.cutCode) &&
    string(image.imageUrl) && image.imageUrl === '/api/products/' + image.productId + '/images/' + image.productImageId + '/file' &&
    [image.requestPrompt, image.cutoutRequestedAt, image.cutoutNote, image.reviewApprovedAt, image.fileReplacedAt, image.altText].every(nullableString) &&
    (requests === null || Array.isArray(requests) && requests.length === 3 && requests.every(r => string(r?.title) && string(r.text) && string(r.reason))) &&
    (image.selectedRequestNo === null || requests !== null && Number.isInteger(image.selectedRequestNo) && image.selectedRequestNo >= 0 && image.selectedRequestNo <= 2) &&
    plainObject(image.reviewChecks) && checkNames.every(name => boolean(image.reviewChecks[name]))
}

export function validProductHead(head) {
  return id(head?.productId) && validLong(head.version) && boolean(head.basicReady) && nullableId(head.primaryImageId)
}

export function validProduct(product) {
  return id(product?.productId) && validLong(product.version) && boolean(product.basicReady) && nullableId(product.primaryImageId) &&
    [product.name, product.material, product.description, product.sizeDescription, product.productionMethod].every(nullableString) &&
    (product.price === null || decimal(product.price) && product.price.length <= 12) &&
    Array.isArray(product.images) && product.images.every(image => validImage(image) && image.productId === product.productId) &&
    new Set(product.images.map(image => image.productImageId)).size === product.images.length &&
    (product.primaryImageId === null || product.images.some(image => image.productImageId === product.primaryImageId))
}

const profileText = ['creatorName', 'workField', 'representativeWorks', 'productionMethod', 'workshopName', 'region', 'regionCode', 'referenceLink',
  'careerDescription', 'introduction']

export function validProfile(profile) {
  return id(profile?.creatorProfileId) && validLong(profile.version) && profileText.every(k => nullableString(profile[k])) &&
    (profile.activityYears === null || Number.isInteger(profile.activityYears))
}

export function validStoryAnswer(answer) {
  return id(answer?.storyAnswerId) && storyKeys.includes(answer.questionKey) && validLong(answer.version) && boolean(answer.skipped) &&
    boolean(answer.valid) && boolean(answer.summaryCurrent) && [answer.answerText, answer.detailText, answer.summaryText, answer.followupText].every(nullableString)
}

export function validProgress(progress) {
  return nullableString(progress?.lastQuestionPath) && boolean(progress.brandIntroSeen) &&
    ['ABOUT', 'START', 'BRAND', 'DESIGN'].every(k => nullableString(progress.positions?.[k]))
}

export function requireField(condition) {
  if (!condition) throw invalidResponse(200)
}

function ordered(rows, field, keys) {
  return Array.isArray(rows) && rows.length === keys.length && rows.every((row, i) => row?.[field] === keys[i])
}

// Only adapt fields used by the screens. The original DTO (including versions and nullable fields)
// remains available; result heads are never promoted to full result versions, or image IDs to browser asset IDs.
export function onboardingView(dto) {
  const { profile, progress, storyAnswers, choiceItems, checkpoints, products, primaryProductId, resultHeads, status } = dto ?? {}
  requireField(validProfile(profile))
  requireField(validProgress(progress))
  requireField(boolean(status?.complete) && ordered(status.stages, 'stageKey', stageKeys) &&
    status.stages.every(s => boolean(s.ready) && checkpointStates.includes(s.checkpointStatus)))
  const first = status.stages.find(s => !s.ready || s.checkpointStatus !== 'ACCEPTED')
  requireField(first ? !status.complete && status.firstBlocked?.stageKey === first.stageKey &&
    status.firstBlocked.reason === (first.ready ? 'NOT_ACCEPTED' : 'NOT_READY') : status.complete && status.firstBlocked === null)

  requireField(ordered(storyAnswers, 'questionKey', storyKeys) && storyAnswers.every(validStoryAnswer))
  requireField(ordered(choiceItems, 'itemKey', itemKeys) && choiceItems.every(validChoice))
  requireField(ordered(checkpoints, 'stageKey', stageKeys) && checkpoints.every((c, i) => validCheckpoint(c) &&
    c.stageKey === stageKeys[i] && c.status === status.stages[i].checkpointStatus))
  requireField(Array.isArray(products) && products.every(validProduct))
  requireField(primaryProductId === null ? products.length === 0 : products.some(p => p.productId === primaryProductId))
  requireField(Array.isArray(resultHeads) && resultHeads.every(h => id(h?.latestResultId) && string(h.resultSource) && Number.isInteger(h.latestVersion)))

  const items = choiceItems.map(item => ({
    ...item,
    selected: item.selectedCandidateId === null ? null : item.candidates.findIndex(c => c.choiceCandidateId === item.selectedCandidateId),
    // 디자인 후보의 미리보기 속성(swatches·typeFamily·symbol·ratioPreview·style 등)을 화면 후보에 펼친다. 서버 필드가 우선한다.
    candidates: item.candidates.map(c => ({ ...(c.attributes ?? {}), ...c, text: c.editedText ?? c.originalText })),
  }))
  return {
    ...dto,
    lastPath: progress.lastQuestionPath,
    positions: Object.fromEntries(Object.entries(progress.positions).map(([k, v]) => [k.toLowerCase(), v])),
    stageStatus: Object.fromEntries(status.stages.map(s => [s.stageKey.toLowerCase(), s])),
    stages: {
      about: { answers: { artistName: profile.creatorName, workField: profile.workField, brandName: profile.workshopName, region: profile.region } },
      start: { direction: items[0] },
      brand: { items: items.slice(1, 8), introSeen: progress.brandIntroSeen },
      // 제작 화면(⑥ 전)이 읽는 목록 형태. 서버의 null 텍스트는 빈 문자열로 보여준다. 상품 문답 화면은 원본 DTO(data.products)를 쓴다.
      products: { items: products.map(p => ({ ...p, id: p.productId, photos: p.images, name: p.name ?? '', material: p.material ?? '', price: p.price ?? '',
        size: p.sizeDescription ?? '', method: p.productionMethod ?? '', description: p.description ?? '' })) },
      design: { items: items.slice(8) },
    },
  }
}

export async function getOnboarding(transport) {
  const { data } = await transport.getJson('/api/onboarding')
  return onboardingView(data)
}
