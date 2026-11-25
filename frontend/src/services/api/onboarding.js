import { getJson, invalidResponse } from './client'

const stageKeys = ['ABOUT', 'START', 'BRAND', 'PRODUCTS', 'DESIGN']
const itemKeys = ['DIRECTION', 'BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL',
  'DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE']
const checkpointStates = ['NOT_BUILT', 'STALE', 'READY', 'ACCEPTED', 'NEEDS_RECHECK']
export const storyKeys = ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL']
const string = (value) => typeof value === 'string'
const nullableString = (value) => value === null || string(value)
const boolean = (value) => typeof value === 'boolean'
const decimal = (value) => string(value) && /^(0|[1-9]\d*)$/.test(value)
const validLong = (value) => decimal(value) && (value.length < 19 || value.length === 19 && value <= '9223372036854775807')
const id = (value) => validLong(value) && value !== '0'
const nullableId = (value) => value === null || id(value)

function validCandidate(candidate) {
  return id(candidate?.choiceCandidateId) && string(candidate.title) && string(candidate.originalText) && nullableString(candidate.editedText) &&
    (candidate.attributes?.swatches === undefined || Array.isArray(candidate.attributes.swatches) && candidate.attributes.swatches.every(string))
}

export function validChoice(item) {
  return id(item.choiceItemId) && validLong(item.version) && boolean(item.approved) && string(item.text) &&
    nullableId(item.selectedCandidateId) && Array.isArray(item.candidates) && item.candidates.every(validCandidate) &&
    (item.selectedCandidateId === null || item.candidates.some(c => c.choiceCandidateId === item.selectedCandidateId))
}

function validProduct(product) {
  return id(product?.productId) && validLong(product.version) && boolean(product.basicReady) &&
    [product.name, product.material, product.description, product.sizeDescription, product.productionMethod].every(nullableString) &&
    (product.price === null || decimal(product.price) && product.price.length <= 12) &&
    Array.isArray(product.images) && product.images.every(image => id(image?.productImageId) &&
      image.productId === product.productId && validLong(image.version) && string(image.originalFilename))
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
  requireField(ordered(checkpoints, 'stageKey', stageKeys) && checkpoints.every((c, i) => validLong(c.version) &&
    c.status === status.stages[i].checkpointStatus && (c.sections === null || Array.isArray(c.sections) && c.sections.every(s => string(s?.heading) && string(s.body)))))
  requireField(Array.isArray(products) && products.every(validProduct))
  requireField(primaryProductId === null ? products.length === 0 : products.some(p => p.productId === primaryProductId))
  requireField(Array.isArray(resultHeads) && resultHeads.every(h => id(h?.latestResultId) && string(h.resultSource) && Number.isInteger(h.latestVersion)))

  const items = choiceItems.map(item => ({
    ...item,
    selected: item.selectedCandidateId === null ? null : item.candidates.findIndex(c => c.choiceCandidateId === item.selectedCandidateId),
    candidates: item.candidates.map(c => ({ ...c, text: c.editedText ?? c.originalText, swatches: c.attributes?.swatches })),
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
      products: { items: products.map(p => ({ ...p, id: p.productId, photos: p.images })) },
      design: { items: items.slice(8) },
    },
  }
}

export async function getOnboarding() {
  const { data } = await getJson('/api/onboarding')
  return onboardingView(data)
}
