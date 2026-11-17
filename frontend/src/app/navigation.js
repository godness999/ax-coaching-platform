// Navigation metadata only. Completion, resume and stored answers belong to the next phase.
export const managementGroups = [
  { id: 'home', title: '홈', items: [{ path: '/home', title: '홈' }] },
  { id: 'brand', title: '브랜드', items: [
    { path: '/brand/document', title: '브랜드 문서' },
    { path: '/brand/design', title: '디자인 시스템' },
    { path: '/brand/changes', title: '수정과 이력' },
  ] },
  { id: 'work', title: '작업', items: [
    { path: '/work', title: '작업 목록' },
    { path: '/work/publishing', title: '정기 발행' },
    { path: '/work/messages', title: '단골 문자' },
    { path: '/work/approvals', title: '승인함' },
    { path: '/work/calendar', title: '캘린더' },
    { path: '/work/exports', title: '내보내기' },
  ] },
  { id: 'growth', title: '성장', items: [
    { path: '/growth/sales', title: '판매 분석' },
    { path: '/growth/opportunities', title: '지원사업·지역 행사' },
    { path: '/growth/documents', title: '사업계획서·IR' },
  ] },
  { id: 'assets', title: '자산함', items: [
    { path: '/assets/products', title: '상품·사진' },
    { path: '/assets/results', title: '완성 결과물' },
  ] },
]

export const auxiliaryPages = [
  { path: '/settings/channels', title: '채널 연결' },
  { path: '/settings/billing', title: '요금·문자 충전' },
  { path: '/help/inquiries', title: '운영팀 문의' },
]

export const detailPages = [
  { path: '/work/projects/:projectId', title: '제작 작업실', parent: '/work' },
  { path: '/work/messages/:messageId', title: '단골 문자 상세', parent: '/work/messages' },
  { path: '/growth/opportunities/:opportunityId', title: '지원사업·지역 행사 상세', parent: '/growth/opportunities' },
  { path: '/growth/documents/:documentId', title: '사업 문서 상세', parent: '/growth/documents' },
  { path: '/assets/products/:productId', title: '상품 상세', parent: '/assets/products' },
  { path: '/assets/products/:productId/photos/:photoId', title: '제품 사진', parent: '/assets/products' },
  { path: '/help/inquiries/:inquiryId', title: '운영팀 문의 상세', parent: '/help/inquiries' },
]

export const questionStages = [
  { id: 'about', title: '작가님 소개', path: '/questions/about' },
  { id: 'start', title: '처음 이야기', path: '/questions/start' },
  { id: 'brand', title: '브랜드 정리', path: '/questions/brand' },
  { id: 'products', title: '상품·사진', path: '/questions/products' },
  { id: 'design', title: '디자인', path: '/questions/design' },
]

export function getManagementGroup(pathname) {
  return managementGroups.find(({ id }) => pathname === '/' + id || pathname.startsWith('/' + id + '/'))
}

export function getQuestionStage(pathname) {
  const path = pathname.replace(/\/+$/, '')
  return questionStages.findIndex(({ id }) => path === '/questions/' + id || path.startsWith('/questions/' + id + '/') || path === '/questions/checkpoint/' + id)
}
