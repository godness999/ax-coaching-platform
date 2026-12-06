import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation, useSearchParams } from 'react-router-dom'
import AuthProvider from './app/AuthProvider.jsx'
import { useAuth } from './app/authState.js'
import { sessionRoute } from './app/authRoutes.js'
import AuthPage, { AuthSurface } from './pages/auth/AuthPage.jsx'
import Button from './components/common/Button.jsx'
import AppLayout from './components/layout/AppLayout'
import ServerEntry from './components/layout/ServerEntry'
import WorkDraftProvider from './app/WorkDraftProvider'
import WorkLibraryPage from './pages/WorkLibraryPage'
import WorkNewPage from './pages/work/WorkNewPage'
import WorkProjectPage from './pages/work/WorkProjectPage'
import ResultsPage from './pages/management/ResultsPage'
import QuestionLayout from './components/layout/QuestionLayout'
import WorkPage from './pages/WorkPage'
import HomePage from './pages/HomePage'
import PublishingPage from './pages/management/PublishingPage'
import ApprovalsPage from './pages/management/ApprovalsPage'
import SalesPage, { ChannelsPage } from './pages/management/SalesPage'
import GrowthReportPage from './pages/management/GrowthReportPage'
import OpportunitiesPage, { DocumentsPage, NewDocumentPage } from './pages/management/OpportunitiesPage'
import WorkshopPage from './pages/management/WorkshopPage'
import WorkshopProfilePage from './pages/management/WorkshopProfilePage'
import { BillingPage, BrandChangesPage, BrandDocumentPage, WorkshopDesignPage } from './pages/management/WorkshopManagementPages'
import SupportPage, { SupportDetailPage } from './pages/management/SupportPage'
import AssetProductsPage from './pages/management/AssetProductsPage'
import ProductQuestionPage from './pages/questions/ProductQuestionPage'
import StudioPreparationPage, { MessagePreparationPage } from './pages/management/StudioPreparationPage'
import NotFoundPage from './pages/NotFoundPage'
import WelcomePage from './pages/questions/WelcomePage'
import QuestionPage from './pages/questions/QuestionPage'
import OnboardingProvider from './app/OnboardingProvider'
import { useOnboarding } from './app/onboardingState'
import { isRecoverySearch, resolveQuestionLocation } from './app/questionRoutes'
import { getQuestionCheckpointPath, managementAliases, preparationPages, questionCompletePath, questionDetailPages, questionStages, questionWelcomePath, workLibraryPath, workNewPath, workProjectPattern, workshopPath } from './app/navigation'

// 루트 진입: 서버 판정이 완료면 항상 홈(/home), 아니면 저장된 문답 위치(없으면 소개). 저장된 managementPath는 쓰지 않는다.
function EntryRoute() {
  const { entryPath } = useOnboarding()
  return <Navigate to={entryPath} replace />
}

function RecoveryBoundary({ children }) {
  const { search } = useLocation()
  return isRecoverySearch(search) ? <EntryRoute /> : children
}

// 문답을 모두 마치고 다섯 정리를 확인하기 전에는 관리 화면 대신 필요한 문답으로 돌려보낸다(로그인 가드 아님).
// 관리 화면을 열거나 옮겨 다니는 것만으로는 아무것도 저장하지 않는다.
function ManagementGuard() {
  const { complete, data, resumePath } = useOnboarding()
  if (!complete) {
    // 신규 방문은 소개로, 진행 중이면 완료 조건 중 처음으로 막힌 문답(미입력 단계 또는 다시 확인할 정리)으로 보낸다.
    if (resumePath === questionWelcomePath) return <Navigate to={questionWelcomePath} replace />
    const required = resolveQuestionLocation(questionCompletePath, '', data)
    return <Navigate to={required.to} replace state={{ questionNotice: '문답을 모두 마치면 관리 화면으로 이동할 수 있어요. ' + (required.notice || '이어서 진행해 주세요.') }} />
  }
  return <WorkDraftProvider><Outlet /></WorkDraftProvider>
}

// 편집 없는 문서 주소와 이전 프로필 패널 주소를 이어 준다.
function BrandDocumentRoute() {
  const [params] = useSearchParams()
  if (params.get('edit') === '1') return <BrandDocumentPage />
  return <Navigate to={params.get('panel') === 'profile' ? '/account/settings/profile' : workshopPath} replace />
}

function AppRoutes() {
  return (
    <RecoveryBoundary>
      <Routes>
        <Route path="/" element={<EntryRoute />} />
        <Route path="/start/brand" element={<Navigate to="/questions/start" replace />} />
        <Route path="/products" element={<Navigate to="/assets/products" replace />} />
        <Route path="/profile" element={<Navigate to="/account/settings/profile" replace />} />
        <Route path="/questions" element={<QuestionLayout />}>
          <Route index element={<Navigate to={questionWelcomePath} replace />} />
          <Route path={questionWelcomePath} element={<WelcomePage />} />
          {questionStages.map(({ path }) => <Route key={path} path={path} element={<QuestionPage />} />)}
          {questionStages.map(({ id }) => {
            const path = getQuestionCheckpointPath(id)
            return <Route key={path} path={path} element={<QuestionPage />} />
          })}
          {questionDetailPages.map(({ path }) => <Route key={path} path={path} element={<QuestionPage />} />)}
          <Route path={questionCompletePath} element={<QuestionPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
        {/* 관리에서 시작한 상품 준비도 기존 상품 문답의 선행 조건을 따른다. 저장으로 상품 정리가 갱신돼도 준비 화면에서 마칠 수 있다. */}
        {Object.entries({ new: 'start', ':productId': 'summary', ':productId/edit': 'edit', ':productId/details/:part': 'details',
          ':productId/photos': 'photos', ':productId/photos/:photoId': 'photos', ':productId/photos/:photoId/:view': 'photos' }).map(([path, screen]) =>
          <Route key={path} path={'/assets/products/' + path} element={<ProductQuestionPage managedScreen={screen} />} />)}
        <Route element={<ManagementGuard />}>
          {/* 집중 작업 화면은 관리 메뉴 없이 연다(첨부본 focusShell). */}
          <Route path={workNewPath} element={<WorkNewPage />} />
          <Route path={workProjectPattern} element={<WorkProjectPage />} />
          <Route path="/work/messages/new" element={<MessagePreparationPage />} />
          <Route path="/growth/report" element={<GrowthReportPage />} />
          <Route path="/growth/documents/new" element={<NewDocumentPage />} />
          {preparationPages.filter(({ steps }) => steps).map((page) => <Route key={page.path} path={page.path} element={<StudioPreparationPage page={page} />} />)}
          {managementAliases.map(({ path, to }) => <Route key={path} path={path} element={<Navigate to={to} replace />} />)}
          <Route element={<AppLayout />}>
            <Route path="/home" element={<HomePage />} />
            <Route path="/work" element={<WorkPage />} />
            <Route path={workLibraryPath} element={<WorkLibraryPage />} />
            <Route path="/work/exports" element={<ResultsPage />} />
            <Route path="/work/publishing" element={<PublishingPage />} />
            <Route path="/work/calendar" element={<PublishingPage />} />
            <Route path="/work/messages" element={<PublishingPage sms />} />
            <Route path="/work/approvals" element={<ApprovalsPage />} />
            <Route path="/growth/sales" element={<SalesPage />} />
            <Route path="/settings/channels" element={<ChannelsPage />} />
            <Route path="/growth/opportunities" element={<OpportunitiesPage />} />
            <Route path="/growth/documents" element={<DocumentsPage />} />
            <Route path={workshopPath} element={<WorkshopPage />} />
            <Route path="/brand/document" element={<BrandDocumentRoute />} />
            <Route path="/brand/design" element={<WorkshopDesignPage />} />
            <Route path="/brand/changes" element={<BrandChangesPage />} />
            <Route path="/account/settings/profile" element={<WorkshopProfilePage />} />
            <Route path="/settings/billing" element={<BillingPage />} />
            <Route path="/help/inquiries" element={<SupportPage />} />
            <Route path="/help/inquiries/:inquiryId" element={<SupportDetailPage />} />
            <Route path="/assets/products" element={<AssetProductsPage />} />
            <Route path="/assets/results" element={<ResultsPage />} />
            {preparationPages.filter(({ steps }) => !steps).map((page) => <Route key={page.path} path={page.path} element={<StudioPreparationPage page={page} />} />)}
            <Route path="*" element={<NotFoundPage />} />
          </Route>
        </Route>
      </Routes>
    </RecoveryBoundary>
  )
}

function SessionRoutes() {
  const { phase, revision, actions, error } = useAuth()
  const route = sessionRoute(phase, useLocation().pathname)
  if (route === 'checking') return <AuthSurface title="로그인 상태 확인"><p role="status">로그인 상태를 확인하고 있어요.</p></AuthSurface>
  if (route === 'error') return <AuthSurface title="로그인 상태를 확인하지 못했어요">
    <p role="alert">{error.message}</p>
    <Button onClick={actions.retry}>다시 확인하기</Button>
  </AuthSurface>
  if (route === 'login' || route === 'signup') return <AuthPage key={route} signup={route === 'signup'} />
  if (route === 'redirect-login') return <Navigate to="/login" replace />
  if (route === 'redirect-entry') return <Navigate to="/" replace />
  return <OnboardingProvider key={revision}>
    <ServerEntry><AppRoutes /></ServerEntry>
  </OnboardingProvider>
}

export default function App() {
  return <BrowserRouter>
    <AuthProvider><SessionRoutes /></AuthProvider>
  </BrowserRouter>
}
