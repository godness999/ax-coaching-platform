import { sendJson } from './client'
import { requireField, validProgress } from './onboarding'

// D-ON-02. 버전 없이 마지막 쓰기가 이긴다. 관리 주소·mode·managementPath는 보내지 않는다.
export async function putProgress(update) {
  const { data } = await sendJson('PUT', '/api/onboarding/progress', update)
  requireField(validProgress(data))
  return data
}
