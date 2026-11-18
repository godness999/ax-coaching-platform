// 모의 생성 결과. 실제 AI가 아니며 사용자가 입력한 내용만 엮는다. 사실(수상·경력·효능 등)을 만들어 넣지 않는다.
import { aboutAnswer, choiceText, primaryProduct, storyEvidence, workshopName } from '../../app/onboardingModel'
import { brandFriendly, brandLayerNames, designFriendly, storyQuestions } from '../../app/questionContent'

const missing = '아직 적지 않으셨어요.'
// 받침에 맞는 주격 조사(이/가)
const subject = (word) => { const code = word.charCodeAt(word.length - 1) - 0xac00; return word + (code >= 0 && code <= 11171 && code % 28 ? '이' : '가') }
const short = (value) => value.replace(/\s+/g, ' ').trim().slice(0, 100)

export function buildCheckpointSections(key, data) {
  const a = (name) => aboutAnswer(data, name).trim()
  const { start, brand, design } = data.stages
  if (key === 'about') return [
    ['작가님과 작업', `작가님: ${a('artistName') || missing}\n작업 분야: ${a('workField') || missing}\n주요 작품: ${a('mainWorks') || missing}`],
    ['재료와 활동', `재료·기법: ${a('materials') || missing}\n작업 기간: ${a('career') || missing}`],
    ['공방과 작업 장소', `공방·브랜드: ${a('brandName') || '아직 정하지 않으셨어요.'}\n작업 지역: ${a('region') || missing}\n작품을 볼 수 있는 곳: ${a('reference') || missing}`],
  ]
  if (key === 'start') return [
    ['작가님이 들려주신 이야기', storyQuestions.map(({ summaryLabel }, i) => {
      const answer = (start.answers[i] || '').trim()
      return `${summaryLabel}: ${start.skipped[i] ? '나중에 답하기' : answer ? (i === 4 ? answer + '점' : answer) : missing}`
    }).join('\n')],
    ['함께 고른 첫 방향', choiceText(start.direction) || missing],
  ]
  if (key === 'brand') {
    const line = (i) => `${brandFriendly[i]} (${brandLayerNames[i]}): ${choiceText(brand.items[i]) || missing}`
    return [
      ['브랜드의 중심', [0, 1, 2].map(line).join('\n')],
      ['고객과 작품', [3, 4].map(line).join('\n')],
      ['말과 이미지의 기준', [5, 6].map(line).join('\n')],
    ]
  }
  if (key === 'products') {
    const p = primaryProduct(data)
    const photos = p?.photos.filter((ph) => ph.assetId).length || 0
    return [
      ['첫 상품', `${p?.name || missing} · ${p?.material || missing} · ${p?.price ? Number(p.price).toLocaleString('ko-KR') + '원' : missing}`],
      ['제작과 소개', [p?.size && `크기: ${p.size}`, p?.method && `만드는 방식: ${p.method}`, p?.description && `소개: ${p.description}`].filter(Boolean).join('\n') || '상세 설명은 나중에 보태셔도 돼요.'],
      ['사진', `${photos}장 등록했어요.${photos ? ' 원본 사진을 기준으로 확인해 주세요.' : ' 사진은 나중에 올려도 돼요.'}`],
    ]
  }
  if (key === 'design') return [
    ['선택한 시각 기준', design.items.map((item, i) => `${designFriendly[i]}: ${item.candidates[item.selected]?.title || missing}\n  ${choiceText(item) || missing}`).join('\n')],
    ['다음에 쓸 곳', '정한 색과 타이포그래피, 이름 표시와 판형을 상품 소개와 게시물에 다시 사용할 수 있어요.'],
  ]
  return []
}

export function storyFollowup(index) {
  return storyQuestions[index]?.followup || ''
}

export function storySummary(start, index) {
  return [start.answers[index], start.details[index]].filter((v) => v && v.trim()).join('\n').trim()
}

// 처음 이야기의 첫 방향 3안 (questions.js templateChoices '브랜드 첫 초안')
export function firstDirections(data) {
  const evidence = storyEvidence(data.stages.start)
  const shop = workshopName(data) || '우리 공방'
  const known = (i) => short(evidence[i])
  return [
    { title: '시작한 이유를 먼저', text: evidence[0] ? `${shop}의 시작: ${known(0)}` : '작업을 시작한 이야기를 중심으로 소개해요.', reason: '작가의 출발점부터 전하기', evidence: evidence[0] },
    { title: '만나는 사람을 먼저', text: evidence[2] ? `${subject(shop)} 만날 사람: ${known(2)}` : '이 작품을 만나는 사람과 장면을 중심으로 소개해요.', reason: '고객이 작품을 만나는 장면부터 전하기', evidence: evidence[2] },
    { title: '지키는 기준을 먼저', text: evidence[1] ? `${subject(shop)} 지킬 기준: ${known(1)}` : '작품을 만들며 지키고 싶은 기준부터 소개해요.', reason: '제작의 약속부터 전하기', evidence: evidence[1] },
  ]
}
export function firstDirectionBasis(data) {
  return JSON.stringify([storyEvidence(data.stages.start), workshopName(data)])
}

// 브랜드 영역별 근거: 건너뛴 답은 제외. 근거가 없으면 빈 문자열(사실을 지어내지 않음).
export function brandBrief(index, data) {
  const e = storyEvidence(data.stages.start)
  const works = [aboutAnswer(data, 'mainWorks').trim(), aboutAnswer(data, 'materials').trim()].filter(Boolean).join(' · ')
  return ([e[1], e[3], e[0], e[2], works, '', e[3]][index] || '').trim()
}

const brandSets = [
  [['제작의 약속', '작품을 만들 때 지키는 기준을 먼저 전합니다.'], ['고객과의 약속', '고객이 작품을 이해할 수 있게 제작 과정을 설명합니다.'], ['오래 지킬 기준', '어떤 작품에도 같은 제작 기준을 적용합니다.']],
  [['차분한 성격', '차분하게 작품의 이야기를 들려줍니다.'], ['가까운 성격', '가까운 말로 작업과 사용법을 전합니다.'], ['진솔한 성격', '과장 없이 작가의 말로 설명합니다.']],
  [['시작의 순간', '작업을 시작한 계기부터 이야기합니다.'], ['계속한 이유', '지금도 작업을 이어가는 이유를 전합니다.'], ['처음과 지금', '처음의 생각이 지금의 작품으로 이어집니다.']],
  [['고객을 먼저', '작품이 필요한 사람에게 쓰임을 설명합니다.'], ['사용할 때를 먼저', '작품을 만나는 생활 장면을 보여줍니다.'], ['관계를 먼저', '고객과 이어가고 싶은 관계를 이야기합니다.']],
  [['소재와 기법', '소재와 만드는 방식을 먼저 보여줍니다.'], ['사용 경험', '사용하는 동안 느낄 점을 구체적으로 설명합니다.'], ['제작 기준', '작품의 형태와 제작 기준을 확인할 수 있게 합니다.']],
  [['간결한 말투', '핵심을 짧고 분명하게 말합니다.'], ['친근한 말투', '편안한 존댓말로 답합니다.'], ['작가의 말투', '작가가 직접 말하듯 전합니다.']],
  [['여백 있는 인상', '여백과 차분한 색으로 작품을 보여줍니다.'], ['소재의 인상', '재료의 색과 질감을 앞에 둡니다.'], ['작품 중심 인상', '사진과 간결한 글을 중심에 둡니다.']],
]
const brandReasons = ['핵심을 먼저 전하는 방향', '사용할 장면을 생각한 방향', '만드는 사람의 시선을 담은 방향']

export function brandCandidates(index, data) {
  const brief = short(brandBrief(index, data))
  return brandSets[index].map(([title, summary], j) => ({ title, summary, text: brief ? summary + '\n' + brief : summary, evidence: brief, reason: brandReasons[j] }))
}

export function designCandidates(index, data) {
  const name = workshopName(data) || '작가님의 공방'
  if (index === 0) return [
    { title: '차분한 Sage·Forest', text: '주색 #818E88 / 글자 #30302C / 깊은 강조 #000C00 / 면 #FFFFFF', swatches: ['#818E88', '#30302C', '#000C00', '#FFFFFF'], reason: '원본 색과 형태가 잘 보이는 조합' },
    { title: '따뜻한 Brown·White', text: '주색 #635043 / 글자 #30302C / 면 #FFFFFF / 보조 #F4F0EC', swatches: ['#635043', '#30302C', '#FFFFFF', '#F4F0EC'], reason: '재료의 온기를 살리는 조합' },
    { title: '작품에 집중한 Charcoal', text: '주색 #30302C / 면 #FFFFFF / 선택 #E7ECE9 / 보조 #818E88', swatches: ['#30302C', '#FFFFFF', '#E7ECE9', '#818E88'], reason: '사진과 정보를 선명하게 보여주는 조합' },
  ]
  if (index === 1) return [
    { title: '단정한 기본형', text: 'SUITE 산세리프 · 제목 600 · 본문 400 · 본문 16px · 행간 1.6. 제목은 한 단계 크게, 버튼은 500으로.', typeFamily: 'sans', typeDetail: 'SUITE · 제목 600 / 본문 400', reason: '읽기 쉬운 기본 위계' },
    { title: '선명한 강조형', text: 'SUITE 산세리프 · 제목 800 · 본문 400 · 본문 16px · 행간 1.5. 제목 대비를 키우고 나머지는 절제.', typeFamily: 'bold', typeDetail: 'SUITE · 제목 800 / 본문 400', reason: '제목을 먼저 보여주는 위계' },
    { title: '차분한 세리프형', text: '세리프 제목 · 산세리프 본문. 제목 500 · 본문 400 · 본문 16px · 행간 1.7. 한글 명조 계열 대체 서체 사용.', typeFamily: 'serif', typeDetail: '세리프 제목 500 / SUITE 본문 400', reason: '작품 이야기를 차분하게 전하는 조합' },
  ]
  if (index === 2) return [
    { title: '동심원 심벌', text: name + '의 심벌을 세 개의 동심원과 중심 점으로 구성합니다. 이름은 심벌 옆에 별도로 표기합니다.', symbol: 'orbit', symbolDetail: '원 세 개와 중심 점', reason: '작은 프로필에서도 형태가 남아요' },
    { title: '겹친 프레임 심벌', text: '같은 중심의 둥근 사각형을 겹쳐 ' + name + '의 손작업과 쌓이는 시간을 표현합니다.', symbol: 'frame', symbolDetail: '둥근 사각형 세 겹', reason: '라벨과 도장에 쓰기 좋아요' },
    { title: '포개진 원 심벌', text: '원을 세 줄로 포개어 만드는 과정의 층을 표현합니다. 단색에서도 사용할 수 있어요.', symbol: 'stack', symbolDetail: '원 세 개의 반복', reason: '작품 태그에 단순하게 적용해요' },
  ]
  if (index === 3) return [
    { title: 'SNS 먼저', text: '피드 1:1 · 스토리 9:16. 사진 → 제목 → 짧은 설명 순서.', ratioPreview: '피드 1:1 · 스토리 9:16', layout: 0, reason: '짧은 피드와 세로 화면에 맞는 배치' },
    { title: '상품 소개 먼저', text: '상품 대표 사진 1:1 · 상세 설명 연속 영역. 소재·규격·가격·사용 안내 포함.', ratioPreview: '사진 · 정보 · 설명', layout: 1, reason: '상품 상세 정보를 먼저 보여주는 배치' },
    { title: '인쇄와 행사 먼저', text: '소개 카드 A5 · 명함 90×50mm. 수령 일정과 인쇄 사양 확인.', ratioPreview: '소개 카드 · 명함', layout: 2, reason: '인쇄물에서 읽기 쉬운 배치' },
  ]
  return [
    { title: '단정하고 촘촘하게', text: '모서리 8px · 간격 12/20px · 여백 24px. 정보가 많은 영역에 맞는 규칙.', style: { radius: 8, gap: 12, padding: 24 }, reason: '작은 화면에서도 간결한 규칙' },
    { title: '균형 있게', text: '모서리 12px · 간격 16/24px · 여백 32px. 글과 이미지에 고르게 적용하는 규칙.', style: { radius: 12, gap: 16, padding: 32 }, reason: '정보와 여백을 균형 있게' },
    { title: '넉넉하고 부드럽게', text: '모서리 20px · 간격 20/32px · 여백 40px. 이야기와 작품에 숨 쉴 공간을 주는 규칙.', style: { radius: 20, gap: 20, padding: 40 }, reason: '작품과 문장을 여유 있게' },
  ]
}
export function designBasis(index, data) {
  return index === 2 ? workshopName(data) : ''
}

export function photoCutoutRequest() {
  return { requestedAt: new Date().toISOString(), note: '배경 분리 요청 단계를 확인했어요. 실제 이미지 AI는 연결 전이라 결과 이미지는 없어요.' }
}

export function photoComposeRequests(prompt) {
  const wish = prompt.trim() ? ` 요청: ${short(prompt)}.` : ''
  return [
    { title: '정면 스튜디오 · 요청안', text: '부드러운 정면 빛, 밝은 무채색 배경, 자연스러운 접촉 그림자. 원본 형태·문양·고유색 보존.' + wish, reason: '실제 AI 이미지 응답 연결 전의 요청 구성 예시' },
    { title: '브랜드 톤 · 요청안', text: '저채도 세이지 배경, 상품 색은 유지, 빛과 경계가 자연스럽게 이어지도록 합성.' + wish, reason: '기존 브랜드 색과 제품을 연결하는 요청' },
    { title: '상세 컷 · 요청안', text: '제품의 세부 문양과 경계를 선명하게. 비율·디테일·고유 색 보존.' + wish, reason: '세부 정보 확인을 위한 요청' },
  ]
}
