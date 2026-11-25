import { aboutAnswer, choiceText, workshopName } from './onboardingModel'
import { brandLayerNames } from './questionContent'

// 관리 화면(첨부본 studio.js·workshop.js)이 읽는 문답 자료. 모두 읽기 전용이며 저장소를 바꾸지 않는다.
const hexColor = /^#[0-9a-f]{6}$/i

// 공방 정보(원본 state.shop). 공방 이름을 적지 않았으면 앱이 이름을 지어내지 않고 '나의 공방'으로 부른다.
export function workshopProfile(data) {
  const name = workshopName(data)
  const creator = aboutAnswer(data, 'artistName').trim()
  return {
    name,
    displayName: name || '나의 공방',
    creator,
    field: aboutAnswer(data, 'workField').trim(),
    region: aboutAnswer(data, 'region').trim(),
    initial: Array.from(creator || name || '공')[0],
  }
}

// 확정한 컬러 팔레트만 보여준다. 원본처럼 확정 문장의 색 코드를 먼저 읽고, 없으면 고른 후보의 색을 쓴다.
export function confirmedPalette(data) {
  const item = data.stages.design.items[0]
  if (!item?.approved) return []
  const swatches = item.candidates[item.selected]?.swatches
  const codes = choiceText(item).match(/#[0-9a-f]{6}\b/gi) || (Array.isArray(swatches) ? swatches : [])
  return [...new Set(codes.filter((c) => typeof c === 'string' && hexColor.test(c)).map((c) => c.toUpperCase()))].slice(0, 5)
}

export function confirmedText(item) {
  return item?.approved ? choiceText(item).trim() : ''
}

export function brandLayerText(data, index) {
  return confirmedText(data.stages.brand.items[index])
}

// 말투·슬로건 영역에서 '슬로건:' 줄을 먼저, 없으면 마지막 줄을 쓴다(원본 studioBrandPreview·wsPoster).
export function brandSlogan(data) {
  const lines = brandLayerText(data, 5).split('\n').map((line) => line.trim()).filter(Boolean)
  const slogan = lines.find((line) => line.startsWith('슬로건:')) || lines.at(-1) || ''
  return slogan.replace(/^슬로건:\s*/, '')
}

export function brandStatus(data) {
  const document = data.resultHeads.find(h => h.resultSource === 'BRAND_DOCUMENT')
  return {
    document,
    version: document ? 'v' + document.latestVersion : '확정본 없음',
    approved: data.stages.brand.items.filter((item) => item.approved).length,
    total: brandLayerNames.length,
    designApproved: data.stages.design.items.filter((item) => item.approved).length,
    designTotal: data.stages.design.items.length,
  }
}

export function firstLine(text, max = 60) {
  const line = String(text || '').split('\n').map((l) => l.trim()).find(Boolean) || ''
  return line.length > max ? line.slice(0, max - 1) + '…' : line
}

// 오늘 날짜(Asia/Seoul). 캘린더의 오늘 표시와 첫 달에 쓴다.
export function seoulToday() {
  const parts = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date())
  return parts
}
