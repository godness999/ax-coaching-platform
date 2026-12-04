import { requireField, stageKeys, validCheckpoint, validResultVersion } from './onboarding.js'

const path = (stageKey) => {
  if (!stageKeys.includes(stageKey)) throw new Error('알 수 없는 단계예요: ' + stageKey)
  return '/api/onboarding/checkpoints/' + stageKey
}

// D-CP-01. 요청 본문이 없다(보내면 400). 서버가 입력으로 결정적 정리를 만들고, 입력이 그대로면 현재 정리를 그대로 돌려준다.
export async function buildCheckpoint(transport, stageKey) {
  const { data } = await transport.sendJson('POST', path(stageKey) + '/build')
  requireField(data && validCheckpoint(data.checkpoint) && data.checkpoint.stageKey === stageKey && data.checkpoint.sections !== null && data.result === null)
  return data.checkpoint
}

// D-CP-02. inputHash는 사용자가 화면에서 본 정리의 값이다(서버의 현재 값으로 바꾸지 않는다).
export async function acceptCheckpoint(transport, stageKey, expectedVersion, inputHash) {
  const { data } = await transport.sendJson('POST', path(stageKey) + '/acceptance', { expectedVersion, inputHash })
  requireField(data && validCheckpoint(data.checkpoint) && data.checkpoint.stageKey === stageKey && data.checkpoint.acceptedAt !== null &&
    validResultVersion(data.result) && data.result.resultId === data.checkpoint.acceptedResultId && data.checkpoint.inputHash === inputHash)
  return data
}
