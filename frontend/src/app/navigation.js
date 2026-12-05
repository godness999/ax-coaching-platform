import { matchPath } from 'react-router-dom'

export const questionWelcomePath = '/questions/welcome'
export const questionCompletePath = '/questions/complete'
// 문답을 마친 작가님이 루트(/)·완료 화면·소개 화면에서 여는 관리 시작점(홈). 로고도 이 주소로 간다.
// 제작(/work)은 홈과 별개의 독립 화면이며 홈에서 리다이렉트하지 않는다.
export const managementDefaultPath = '/home'
export const workshopPath = '/workshop'

// 첨부본 최종 관리 메뉴(views.js mainGroupNames·groupNav, workshop.js shell). 사이드바·하단 메뉴는 첫 주소로 이동하고,
// 하위 주소는 화면 안의 링크·탭으로 오간다(원본 studioPage에는 하위 메뉴 줄이 없다).
// 홈은 첫 메뉴이고 하위 화면이 없다(원본 mxHome). 나머지 메뉴보다 앞에 두어 데스크톱·모바일이 같은 목록을 쓴다.
export const homeMenu = { id: 'home', title: '홈', path: '/home' }
export const managementMenus = [
  { id: 'create', title: '제작', path: '/work', items: [
    { path: '/work', title: '새 작업·제작' },
    { path: '/work/exports', title: '결과물 내보내기' },
  ] },
  { id: 'publish', title: '발행', path: '/work/publishing', items: [
    { path: '/work/publishing', title: '발행 운영' },
    { path: '/work/messages', title: '단골 문자' },
    { path: '/work/approvals', title: '승인함' },
    { path: '/work/calendar', title: '캘린더' },
  ] },
  { id: 'sales', title: '판매', path: '/growth/sales', items: [
    { path: '/growth/sales', title: '판매 현황' },
    { path: '/settings/channels', title: '채널 연결' },
  ] },
  { id: 'opportunity', title: '기회', path: '/growth/opportunities', items: [
    { path: '/growth/opportunities', title: '기회 찾기' },
    { path: '/growth/documents', title: '사업·제안 서류' },
  ] },
]
// 사이드바 아래·하단 메뉴 마지막의 공방 진입. 브랜드 기준·도움 화면도 공방에 속한다(요금 화면은 원본처럼 제작).
export const workshopMenu = { id: 'workshop', title: '공방', path: workshopPath }
// 왼쪽 메뉴·하단 메뉴가 공유하는 메뉴 목록(홈·제작·발행·판매·기회·공방).
export const mainMenus = [homeMenu, ...managementMenus, workshopMenu]

// MAIN 메뉴 분기(v28 기준 700/701px). 701px 이상은 가장자리 트리거로 여는 왼쪽 메뉴, 700px 이하는 하단 메뉴다.
// CSS 미디어 쿼리는 같은 경계를 리터럴로 쓰므로(Sidebar·MobileNavigation·AppLayout 모듈) 바꿀 때 함께 바꾼다.
export const managementWideQuery = '(min-width: 701px)'

// 상단 현재 위치 표시용 메뉴 이름. 등록되지 않은 주소(404 등)는 null.
export function getManagementMenuTitle(menuId) {
  return mainMenus.find(({ id }) => id === menuId)?.title ?? null
}

// 제작 작업 화면. 등록한 정적·동적 경로만 관리 주소로 인정한다(임의의 /work/* 아님).
export const workNewPath = '/work/new'
export const workLibraryPath = '/work/library'
export const workProjectPattern = '/work/projects/:projectId'
export function workProjectPath(projectId) {
  return '/work/projects/' + encodeURIComponent(projectId)
}

// 관리 레이아웃 안의 '준비 중' 화면. 본문 업무 기능은 아직 없고, 쓸 수 있는 기존 기능으로 가는 링크를 둔다.
export const preparationPages = [
  { path: '/work/messages/:messageId', menu: 'publish', title: '소식 상세', eyebrow: 'PUBLISHING', parent: '/work/messages', parentLabel: '단골 문자로',
    body: '작성한 소식을 확인·편집하고 승인하는 화면이에요. 소식 작성과 승인은 아직 준비 중이라 열 수 있는 소식이 없어요.' },
  { path: '/growth/opportunities/:opportunityId', menu: 'opportunity', title: '공고 상세', eyebrow: 'OPPORTUNITIES', parent: '/growth/opportunities', parentLabel: '기회로',
    body: '공고의 자격·마감을 원문과 함께 확인하고 준비 작업을 고르는 화면이에요. 공고 수집은 아직 연결하지 않았어요.' },
  { path: '/growth/documents/:documentId', menu: 'opportunity', title: '사업 문서', eyebrow: 'OPPORTUNITIES', parent: '/growth/documents', parentLabel: '사업·제안 서류로',
    body: '사업계획서·제안 자료를 작성하고 검토하는 화면이에요. 문서 작성은 아직 준비 중이에요.' },
  { path: '/assets/products/:productId', menu: 'create', title: '상품 상세', eyebrow: 'PRODUCT & PHOTOGRAPHY', parent: '/assets/products', parentLabel: '상품과 사진으로', product: true,
    body: '상품 정보와 사진을 관리 화면에서 고치는 공간은 아직 준비 중이에요. 지금은 문답의 상품·사진 단계에서 이어서 고칠 수 있어요.' },
  { path: '/assets/products/:productId/photos/:photoId', menu: 'create', title: '제품 사진', eyebrow: 'PRODUCT & PHOTOGRAPHY', parent: '/assets/products', parentLabel: '상품과 사진으로', product: true,
    body: '사진별 요청안·검수 화면은 아직 관리 화면에 연결하지 않았어요. 지금은 문답의 상품·사진 단계에서 사진을 준비할 수 있어요.' },
  { path: '/brand/design', menu: 'workshop', title: '디자인 기준 다듬기', eyebrow: 'BRAND SYSTEM', parent: workshopPath, parentLabel: '공방으로',
    body: '컬러·서체·로고·판형·스타일을 관리 화면에서 다듬는 공간은 아직 준비 중이에요. 지금은 문답의 디자인 단계에서 고칠 수 있어요.', edit: { to: '/questions/design', label: '디자인 문답 열기' } },
  { path: '/brand/changes', menu: 'workshop', title: '수정과 이력', eyebrow: 'REFINE & CONNECT', parent: workshopPath, parentLabel: '공방으로',
    body: '고객 반응으로 브랜드 기준을 보완하고 버전 이력을 비교하는 화면이에요. 수정 제안과 이력 비교는 아직 준비 중이에요. 확정한 버전은 결과물에서 그대로 내보낼 수 있어요.', extra: { to: '/assets/results', label: '확정 결과물 보기' } },
  { path: '/settings/billing', menu: 'create', title: '요금제와 문자 잔액', eyebrow: 'MY WORKSHOP', parent: workshopPath, parentLabel: '공방으로',
    body: '요금제·문자 충전은 실제 결제와 연결하지 않았어요. 이 화면은 아직 준비 중이에요.' },
  { path: '/help/inquiries', menu: 'workshop', title: '문의와 답변', eyebrow: 'MY WORKSHOP', parent: workshopPath, parentLabel: '공방으로',
    body: '운영팀에 연결·결제 등 궁금한 내용을 남기는 화면이에요. 문의 접수는 아직 연결하지 않았어요.' },
  { path: '/help/inquiries/:inquiryId', menu: 'workshop', title: '문의 상세', eyebrow: 'MY WORKSHOP', parent: '/help/inquiries', parentLabel: '문의와 답변으로',
    body: '남긴 문의와 답변을 확인하는 화면이에요. 문의 접수는 아직 연결하지 않았어요.' },
  { path: '/funding', menu: 'opportunity', title: '펀딩 준비', eyebrow: 'OPPORTUNITIES', parent: '/growth/opportunities', parentLabel: '기회로',
    body: '이전 주소로 들어온 펀딩 준비 화면이에요. 펀딩의 메뉴 위치와 작업 흐름은 아직 정하지 않았어요. 지원사업·행사 등은 기회에서 살펴봐요.' },
]
// 편집 없는 /brand/document 와 아래 주소는 첨부본처럼 공방 보드의 별칭이다(replace 이동).
export const brandEditPage = { menu: 'workshop', title: '브랜드 기준 다듬기', eyebrow: 'BRAND SYSTEM', parent: workshopPath, parentLabel: '공방으로',
  body: '일곱 가지 브랜드 기준을 관리 화면에서 다듬는 공간은 아직 준비 중이에요. 지금은 문답의 브랜드 정리 단계에서 고칠 수 있어요.', edit: { to: '/questions/brand', label: '브랜드 정리 문답 열기' } }
export const managementAliases = [
  { path: '/brand', to: workshopPath },
  { path: '/account', to: workshopPath },
  { path: '/account/settings', to: workshopPath + '?panel=settings' },
  { path: '/account/help', to: workshopPath + '?panel=help' },
]

// 현재 주소가 속한 최상위 메뉴(첨부본 groupFor의 최종 재정의: views.js → account.js → studio.js → workshop.js, v28 MAIN의 홈 추가). 404 등 등록되지 않은 주소는 null.
// 원본은 그 밖의 주소를 모두 '제작'으로 보내므로 /settings/billing도 제작이다. /funding은 원본에 화면이 없는 이전 주소라
// 화면의 상위 링크(기회로)와 같은 기회에 둔다.
export function getManagementMenu(pathname) {
  const path = pathname.replace(/\/+$/, '') || '/'
  const under = (prefix) => path === prefix || path.startsWith(prefix + '/')
  if (path === homeMenu.path) return homeMenu.id
  if (['/work/publishing', '/work/messages', '/work/approvals', '/work/calendar'].some(under)) return 'publish'
  if (under('/work') || under('/assets') || path === '/settings/billing') return 'create'
  if (under('/growth/sales') || path === '/settings/channels') return 'sales'
  if (under('/growth') || path === '/funding') return 'opportunity'
  if (under(workshopPath) || under('/brand') || under('/help') || under('/account')) return 'workshop'
  return null
}

export function matchPreparationPage(pathname) {
  return preparationPages.find(({ path }) => matchPath(path, pathname)) || null
}

export const questionStages = [
  { id: 'about', title: '작가님 소개', path: '/questions/about' },
  { id: 'start', title: '처음 이야기', path: '/questions/start' },
  { id: 'brand', title: '브랜드 정리', path: '/questions/brand' },
  { id: 'products', title: '상품·사진', path: '/questions/products' },
  { id: 'design', title: '디자인', path: '/questions/design' },
]

export const questionDetailPages = [
  { path: 'products/:productId', title: '상품 기본 정보' },
  { path: 'products/:productId/details', title: '상품 상세 정보' },
  { path: 'products/:productId/details/:step', title: '상품 상세 정보' },
  { path: 'products/:productId/photos', title: '제품 사진' },
  { path: 'products/:productId/photos/:photoId', title: '제품 사진 준비' },
  { path: 'products/:productId/photos/:photoId/:view', title: '제품 사진 검토' },
]

export function getQuestionCheckpointPath(stageId) {
  return '/questions/checkpoint/' + stageId
}

const questionResumePaths = [
  ...questionStages.flatMap(({ id, path }) => [path, getQuestionCheckpointPath(id)]),
  questionCompletePath,
]

export function getQuestionResumePath(pathname) {
  if (typeof pathname !== 'string' || !pathname.startsWith('/questions/') || /[?#\\]/.test(pathname)) return null

  const path = pathname.replace(/\/+$/, '')
  const url = new URL(path, 'https://depth.invalid')
  if (url.pathname !== path) return null

  const staticPath = questionResumePaths.find((candidate) => candidate === path.toLowerCase())
  if (staticPath) return staticPath

  return questionDetailPages.some(({ path: pattern }) => matchPath('/questions/' + pattern, path)) ? path : null
}

export function getQuestionStage(pathname) {
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  return questionStages.findIndex(({ id, path: stagePath }) => path === stagePath || path.startsWith(stagePath + '/') || path === getQuestionCheckpointPath(id))
}
