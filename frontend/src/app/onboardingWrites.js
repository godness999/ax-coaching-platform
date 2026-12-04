import { storyKeys } from '../services/api/onboarding'
import { createServerDraft } from './serverDraft'

// 화면 입력 → 서버 필드(API 7.2 ProfilePatch, ERD 1.4). 길이는 UTF-16 코드 단위이며 공백만 있는 값은 null로 저장된다.
// careerDescription·introduction은 현재 화면에 입력이 없어 보내지 않는다.
export const profileFields = {
  creatorName: { label: '작가명 또는 호칭', max: 100 },
  workField: { label: '주로 하는 작업', max: 200 },
  representativeWorks: { label: '만드는 작품', max: 5000 },
  productionMethod: { label: '재료와 기법', max: 5000 },
  workshopName: { label: '공방·브랜드 이름', max: 150 },
  activityYears: { label: '활동 기간', kind: 'years' },
  region: { label: '작업하는 곳', max: 150 },
  regionCode: { label: '지도 지역', kind: 'region' },
  referenceLink: { label: '홈페이지 또는 SNS', max: 500 },
}

export const storyFields = {
  answerText: { label: '답', max: 5000 },
  detailText: { label: '추가 설명', max: 5000 },
  skipped: { label: '나중에 답하기', kind: 'boolean' },
}

export const regionCodes = 'ABCDEFGHIJKLMNOPQ'
export const goalPattern = /^[1-9][0-9]{0,5}$/

const blank = (value) => typeof value !== 'string' || value.trim() === ''
const hasLoneSurrogate = (value) => /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/.test(value)

function normalizeWith(fields) {
  return (field, raw) => {
    const kind = fields[field].kind
    if (kind === 'boolean') return raw === true
    if (kind === 'years') return Number.isInteger(raw) && raw > 0 ? raw : null
    return blank(raw) ? null : raw
  }
}

export function textError(field, value, max) {
  if (value === null) return null
  if (hasLoneSurrogate(value)) return '올바르지 않은 문자가 있어요. 해당 글자를 지우고 다시 입력해 주세요.'
  if (value.length > max) return `${max.toLocaleString('ko-KR')}자 이하로 입력해 주세요. (지금 ${value.length.toLocaleString('ko-KR')}자)`
  return null
}

function validateProfile(field, value) {
  const { kind, max } = profileFields[field]
  if (kind === 'years') return value === null || value >= 1 && value <= 99 ? null : '1~99년 사이로 골라주세요.'
  if (kind === 'region') return value === null || value.length === 1 && regionCodes.includes(value) ? null : '지도에 있는 지역을 골라주세요.'
  return textError(field, value, max)
}

function storyValidator(questionKey) {
  return (field, value) => {
    if (field === 'skipped') return null
    if (field === 'answerText' && questionKey === 'MONTHLY_GOAL' && value !== null && !goalPattern.test(value)) return '1~999,999 사이의 수량으로 골라주세요.'
    return textError(field, value, storyFields[field].max)
  }
}

const pickValues = (dto, fields) => Object.fromEntries(Object.keys(fields).map((field) => [field, dto[field] ?? null]))

export function createProfileDraft(store, dto) {
  const { getCreatorProfile, patchCreatorProfile } = store.session.api
  return createServerDraft({
    session: store.session,
    resource: 'creator-profile',
    fields: profileFields,
    dto,
    read: (profile) => ({ version: profile.version, values: pickValues(profile, profileFields) }),
    normalize: normalizeWith(profileFields),
    validate: validateProfile,
    send: (expectedVersion, changes) => patchCreatorProfile(expectedVersion, changes),
    fetchLatest: getCreatorProfile,
    onServer: (profile) => store.applyProfile(profile),
  })
}

export function createStoryDraft(store, questionKey, dto) {
  const { patchStoryAnswer } = store.session.api
  const index = storyKeys.indexOf(questionKey)
  // 이야기 답 하나만 읽는 API는 없으므로 최신 저장본 확인은 D-ON-01로 한다(409·응답 유실 때만).
  const fetchLatest = async () => (await store.refresh()).storyAnswers[index]
  return createServerDraft({
    session: store.session,
    resource: 'story-answer:' + questionKey,
    fields: storyFields,
    dto,
    read: (answer) => ({ version: answer.version, values: pickValues(answer, storyFields) }),
    normalize: normalizeWith(storyFields),
    validate: storyValidator(questionKey),
    send: async (expectedVersion, changes) => {
      const { storyAnswer, directionItem } = await patchStoryAnswer(questionKey, expectedVersion, changes)
      // 답이 바뀌어 서버가 DIRECTION 확정을 풀었으면 같은 응답의 항목을 그대로 반영한다(로컬 계산으로 확정 상태를 만들지 않음).
      if (directionItem) store.applyChoiceItem(directionItem)
      return storyAnswer
    },
    fetchLatest,
    onServer: (answer) => store.applyStoryAnswer(answer),
  })
}

export const summarize = (store, draft, questionKey) => draft.run(
  (version) => store.session.api.summarizeStoryAnswer(questionKey, version),
  (answer) => answer.summaryText !== null && answer.summaryCurrent)

export const followup = (store, draft, questionKey) => draft.run(
  (version) => store.session.api.requestStoryFollowup(questionKey, version),
  (answer) => answer.followupText !== null)
