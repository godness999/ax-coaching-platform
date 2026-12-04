import { itemKeys, requireField, validChoice, validResultVersion } from './onboarding.js'
import { validAccepted } from './aiJobs.js'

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
export async function requestGeneration(transport, itemKey, expectedVersion, idempotencyKey) {
  const { data } = await transport.sendJson('POST', path(itemKey) + '/generations', { expectedVersion },
    { accepted: [202], headers: { 'Idempotency-Key': idempotencyKey } })
  requireField(validAccepted(data) && data.purpose === purposeOf(itemKey))
  return data
}

// D-CH-03. 현재 묶음의 서버 후보 ID로만 고른다(표시 순서를 ID로 쓰지 않음).
export async function selectCandidate(transport, itemKey, expectedVersion, candidateId) {
  return choiceResult((await transport.sendJson('PUT', path(itemKey) + '/selection', { expectedVersion, candidateId })).data, itemKey)
}

// D-CH-04. editedText는 문자열만(""=모두 지운 편집, null 불가). 정규화하지 않고 그대로 보낸다(API 3.7).
export async function editCandidate(transport, itemKey, candidateId, expectedVersion, editedText) {
  if (typeof editedText !== 'string') throw new Error('편집문은 문자열이어야 해요.')
  return choiceResult((await transport.sendJson('PUT', path(itemKey) + '/candidates/' + candidateId + '/edit', { expectedVersion, editedText })).data, itemKey)
}

// 항목이 새로 기록할 수 있는 결과 출처(API 6.4·8.5): 첫 방향 확정은 첫 브랜드 문서, 그룹 전체가 확정이 되는 확정은 브랜드 문서·디자인 자산.
const resultSources = { DIRECTION: ['BRAND_FIRST_DOCUMENT'], BRAND: ['BRAND_DOCUMENT'], DESIGN: ['DESIGN_SYSTEM'] }

// D-CH-05. 서버가 고른 후보의 현재 문장을 확정한다(후보 ID는 보내지 않음). results는 이번 확정이 새로 기록한 결과 버전만이며
// 비어 있어도 확정은 성공이다(이미 확정이거나 직전 확정본과 본문이 같음). 응답에는 OnboardingStatus가 없으므로 호출부가 D-ON-01을 다시 읽는다.
export async function approveChoice(transport, itemKey, expectedVersion) {
  const { data } = await transport.sendJson('POST', path(itemKey) + '/approval', { expectedVersion })
  const allowed = resultSources[itemKey.split('_')[0]]
  requireField(data && validChoice(data.choiceItem) && data.choiceItem.itemKey === itemKey && data.choiceItem.approved === true &&
    data.choiceItem.selectedCandidateId !== null && Array.isArray(data.results) && data.results.length <= allowed.length &&
    data.results.every(result => validResultVersion(result) && allowed.includes(result.resultSource)))
  return data
}
