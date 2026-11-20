import { useLayoutEffect } from 'react'
import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom'
import AppLayout from './components/layout/AppLayout'
import QuestionLayout from './components/layout/QuestionLayout'
import HomePage from './pages/HomePage'
import WorkPage from './pages/WorkPage'
import WorkLibraryPage from './pages/WorkLibraryPage'
import WorkNewPage from './pages/work/WorkNewPage'
import WorkProjectPage from './pages/work/WorkProjectPage'
import ProductsPage from './pages/ProductsPage'
import FundingPage from './pages/FundingPage'
import ProfilePage from './pages/ProfilePage'
import NotFoundPage from './pages/NotFoundPage'
import ManagementPage from './pages/ManagementPage'
import WelcomePage from './pages/questions/WelcomePage'
import QuestionPage from './pages/questions/QuestionPage'
import OnboardingProvider from './app/OnboardingProvider'
import MockJobProvider from './app/MockJobProvider'
import WorkDraftProvider from './app/WorkDraftProvider'
import { useOnboarding } from './app/onboardingState'
import { resolveWorkEntryPath, useWorkDrafts } from './app/workDraftState'
import { isRecoverySearch, resolveQuestionLocation } from './app/questionRoutes'
import { auxiliaryPages, detailPages, getQuestionCheckpointPath, managementGroups, questionCompletePath, questionDetailPages, questionStages, questionWelcomePath, workLibraryPath, workNewPath, workProjectPattern } from './app/navigation'

function EntryRoute() {
  const { entryPath } = useOnboarding()
  const workDrafts = useWorkDrafts()
  // 기억한 작업 상세 주소는 작업 목록을 읽은 뒤에 판단한다(그 전에는 이동을 잠시 미룬다).
  const target = resolveWorkEntryPath(entryPath, workDrafts)
  return target ? <Navigate to={target} replace /> : null
}

function RecoveryBoundary({ children }) {
  const { search } = useLocation()
  return isRecoverySearch(search) ? <EntryRoute /> : children
}

// 문답을 모두 마치고 다섯 정리를 확인하기 전에는 관리 화면 대신 필요한 문답으로 돌려보낸다(로그인 가드 아님).
function ManagementGuard() {
  const { pathname, search } = useLocation()
  const { complete, data, resumePath, rememberManagementPath } = useOnboarding()
  useLayoutEffect(() => {
    if (complete) rememberManagementPath(pathname, search)
  }, [complete, pathname, search, rememberManagementPath])
  if (!complete) {
    // 신규 방문은 소개로, 진행 중이면 완료 조건 중 처음으로 막힌 문답(미입력 단계 또는 다시 확인할 정리)으로 보낸다.
    if (resumePath === questionWelcomePath) return <Navigate to={questionWelcomePath} replace />
    const required = resolveQuestionLocation(questionCompletePath, '', data)
    return <Navigate to={required.to} replace state={{ questionNotice: '문답을 모두 마치면 관리 화면으로 이동할 수 있어요. ' + (required.notice || '이어서 진행해 주세요.') }} />
  }
  return <Outlet />
}

function AppRoutes() {
  return (
    <RecoveryBoundary>
      <Routes>
        <Route path="/" element={<EntryRoute />} />
        <Route path="/login" element={<EntryRoute />} />
        <Route path="/signup" element={<EntryRoute />} />
        <Route path="/start/brand" element={<Navigate to="/questions/start" replace />} />
        <Route path="/products" element={<ProductsPage />} />
        <Route path="/profile" element={<ProfilePage />} />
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
        <Route element={<ManagementGuard />}>
          {/* 집중 작업 화면은 관리 메뉴 없이 연다(첨부본 focusShell). */}
          <Route path={workNewPath} element={<WorkNewPage />} />
          <Route path={workProjectPattern} element={<WorkProjectPage />} />
          <Route element={<AppLayout />}>
            <Route path="/home" element={<HomePage />} />
            <Route path="/work" element={<WorkPage />} />
            <Route path={workLibraryPath} element={<WorkLibraryPage />} />
            {managementGroups.flatMap(({ items }) => items).filter(({ path }) => path !== '/home' && path !== '/work').map(({ path, title }) =>
              <Route key={path} path={path} element={<ManagementPage title={title} />} />)}
            {[...auxiliaryPages, ...detailPages].filter(({ path }) => path !== workProjectPattern).map(({ path, title, parent }) =>
              <Route key={path} path={path} element={<ManagementPage title={title} parent={parent} />} />)}
            <Route path="/funding" element={<FundingPage />} />
            <Route path="*" element={<NotFoundPage />} />
          </Route>
        </Route>
      </Routes>
    </RecoveryBoundary>
  )
}

export default function App() {
  return <BrowserRouter>
    <OnboardingProvider>
      <WorkDraftProvider>
        <MockJobProvider>
          <AppRoutes />
        </MockJobProvider>
      </WorkDraftProvider>
    </OnboardingProvider>
  </BrowserRouter>
}
