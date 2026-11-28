import { requireField, validProgress } from './onboarding.js'

// D-ON-02. 버전 없이 마지막 쓰기가 이긴다. 관리 주소·mode·managementPath는 보내지 않는다.
export async function putProgress(transport, update) {
  const { data } = await transport.sendJson('PUT', '/api/onboarding/progress', update)
  requireField(validProgress(data))
  return data
}
