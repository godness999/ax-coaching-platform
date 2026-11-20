import { useLayoutEffect } from 'react'
import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import AppLayout from './components/layout/AppLayout'
import QuestionLayout from './components/layout/QuestionLayout'
import HomePage from './pages/HomePage'
import WorkPage from './pages/WorkPage'
import ProductsPage from './pages/ProductsPage'
import FundingPage from './pages/FundingPage'
import ProfilePage from './pages/ProfilePage'
import NotFoundPage from './pages/NotFoundPage'
import ManagementPage from './pages/ManagementPage'
import WelcomePage from './pages/questions/WelcomePage'
import QuestionPage from './pages/questions/QuestionPage'
import OnboardingProvider from './app/OnboardingProvider'
import MockJobProvider from './app/MockJobProvider'
import { useOnboarding } from './app/onboardingState'
import { resolveQuestionLocation } from './app/questionRoutes'
import { auxiliaryPages, detailPages, getQuestionCheckpointPath, managementGroups, questionCompletePath, questionDetailPages, questionStages, questionWelcomePath } from './app/navigation'

function EntryRoute() {
  const { entryPath } = useOnboarding()
  return <Navigate to={entryPath} replace />
}

function RecoveryBoundary({ children }) {
  const { search } = useLocation()
  const params = new URLSearchParams(search)
  const recovery = params.has('recovery') || params.get('panel') === 'recovery'
  return recovery ? <EntryRoute /> : children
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
  return <AppLayout />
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
          <Route path="/home" element={<HomePage />} />
          <Route path="/work" element={<WorkPage />} />
          {managementGroups.flatMap(({ items }) => items).filter(({ path }) => path !== '/home' && path !== '/work').map(({ path, title }) =>
            <Route key={path} path={path} element={<ManagementPage title={title} />} />)}
          {[...auxiliaryPages, ...detailPages].map(({ path, title, parent }) =>
            <Route key={path} path={path} element={<ManagementPage title={title} parent={parent} />} />)}
          <Route path="/funding" element={<FundingPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Routes>
    </RecoveryBoundary>
  )
}

export default function App() {
  return <BrowserRouter>
    <OnboardingProvider>
      <MockJobProvider>
        <AppRoutes />
      </MockJobProvider>
    </OnboardingProvider>
  </BrowserRouter>
}
