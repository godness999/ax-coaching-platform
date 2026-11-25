import { getJson, sendJson } from './client'
import { requireField, validProfile } from './onboarding'

function profile(data) {
  requireField(validProfile(data))
  return data
}

// D-PF-01. 409·응답 유실 뒤 최신 저장본을 다시 읽을 때 쓴다.
export async function getCreatorProfile() {
  return profile((await getJson('/api/creator-profile')).data)
}

// D-PF-02. changes에는 바뀐 필드만 담는다(생략=유지, null=비우기). 응답에는 완료 판정이 없다(API 5장).
export async function patchCreatorProfile(expectedVersion, changes) {
  return profile((await sendJson('PATCH', '/api/creator-profile', { expectedVersion, ...changes })).data)
}
