import { sendJson } from './client'
import { requireField, storyKeys, validChoice, validStoryAnswer } from './onboarding'

const path = (questionKey) => {
  if (!storyKeys.includes(questionKey)) throw new Error('알 수 없는 질문이에요: ' + questionKey)
  return '/api/onboarding/story-answers/' + questionKey
}

function answer(data, questionKey) {
  requireField(validStoryAnswer(data) && data.questionKey === questionKey)
  return data
}

// D-ST-01. directionItem은 이 저장이 DIRECTION 확정을 해제했을 때만 온다.
export async function patchStoryAnswer(questionKey, expectedVersion, changes) {
  const { data } = await sendJson('PATCH', path(questionKey), { expectedVersion, ...changes })
  requireField(data && (data.directionItem === null || validChoice(data.directionItem ?? {}) && data.directionItem.itemKey === 'DIRECTION'))
  return { storyAnswer: answer(data.storyAnswer, questionKey), directionItem: data.directionItem }
}

// D-ST-02. 서버의 결정적 정리(AI 호출 없음).
export async function summarizeStoryAnswer(questionKey, expectedVersion) {
  return answer((await sendJson('POST', path(questionKey) + '/summary', { expectedVersion })).data, questionKey)
}

// D-ST-03. ORIGIN·PRINCIPLE·CUSTOMER만, 서버 고정 문구.
export async function requestStoryFollowup(questionKey, expectedVersion) {
  return answer((await sendJson('POST', path(questionKey) + '/followup', { expectedVersion })).data, questionKey)
}
