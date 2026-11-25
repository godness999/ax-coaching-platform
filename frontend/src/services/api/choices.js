import { sendJson } from './client'
import { itemKeys, requireField, validChoice } from './onboarding'
import { validAccepted } from './aiJobs'

const path = (itemKey) => {
  if (!itemKeys.includes(itemKey)) throw new Error('알 수 없는 후보 항목이에요: ' + itemKey)
  return '/api/onboarding/choice-items/' + itemKey
}
const purposes = { DIRECTION: 'ONBOARDING_DIRECTION', BRAND: 'BRAND_LAYER', DESIGN: 'DESIGN_ITEM' }
export const purposeOf = (itemKey) => purposes[itemKey.split('_')[0]]

function choiceResult(data, itemKey) {
  requireField(data && validChoice(data.choiceItem) && data.choiceItem.itemKey === itemKey && Array.isArray(data.results) && data.results.length === 0)
  return data.choiceItem
}

// D-CH-02. 접수(202)는 생성 성공이 아니다. 같은 사용자 행동의 재전송은 같은 키·같은 expectedVersion을 보낸다(API 3.6).
// 응답에는 항목 version이 없으므로 호출부가 D-ON-01을 다시 읽는다(API 4.2).
export async function requestGeneration(itemKey, expectedVersion, idempotencyKey) {
  const { data } = await sendJson('POST', path(itemKey) + '/generations', { expectedVersion },
    { accepted: [202], headers: { 'Idempotency-Key': idempotencyKey } })
  requireField(validAccepted(data) && data.purpose === purposeOf(itemKey))
  return data
}

// D-CH-03. 현재 묶음의 서버 후보 ID로만 고른다(표시 순서를 ID로 쓰지 않음).
export async function selectCandidate(itemKey, expectedVersion, candidateId) {
  return choiceResult((await sendJson('PUT', path(itemKey) + '/selection', { expectedVersion, candidateId })).data, itemKey)
}

// D-CH-04. editedText는 문자열만(""=모두 지운 편집, null 불가). 정규화하지 않고 그대로 보낸다(API 3.7).
export async function editCandidate(itemKey, candidateId, expectedVersion, editedText) {
  if (typeof editedText !== 'string') throw new Error('편집문은 문자열이어야 해요.')
  return choiceResult((await sendJson('PUT', path(itemKey) + '/candidates/' + candidateId + '/edit', { expectedVersion, editedText })).data, itemKey)
}
