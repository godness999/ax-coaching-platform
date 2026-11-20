import { matchPath } from 'react-router-dom'

export const questionWelcomePath = '/questions/welcome'
export const questionCompletePath = '/questions/complete'
// 문답 완료 후 관리 진입과, 복원할 관리 주소가 없거나 유효하지 않을 때 여는 기본 관리 화면(제작)
export const managementDefaultPath = '/work'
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

// 제작 작업 화면. 관리 메뉴에는 넣지 않고, 등록한 정적·동적 경로만 관리 주소로 인정한다(임의의 /work/* 아님).
export const workNewPath = '/work/new'
export const workLibraryPath = '/work/library'
export const workProjectPattern = '/work/projects/:projectId'
export function workProjectPath(projectId) {
  return '/work/projects/' + encodeURIComponent(projectId)
}
export const workPages = [
  { path: workNewPath, title: '새 작업' },
  { path: workLibraryPath, title: '모든 작업', parent: '/work' },
]

export const detailPages = [
  { path: workProjectPattern, title: '제작 작업실', parent: '/work' },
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

export function getManagementGroup(pathname) {
  return managementGroups.find(({ id }) => pathname === '/' + id || pathname.startsWith('/' + id + '/'))
}

export function getQuestionStage(pathname) {
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  return questionStages.findIndex(({ id, path: stagePath }) => path === stagePath || path.startsWith(stagePath + '/') || path === getQuestionCheckpointPath(id))
}
