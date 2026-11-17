import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom'
import AppLayout from './components/layout/AppLayout'
import QuestionLayout from './components/layout/QuestionLayout'
import HomePage from './pages/HomePage'
import ProductsPage from './pages/ProductsPage'
import FundingPage from './pages/FundingPage'
import ProfilePage from './pages/ProfilePage'
import NotFoundPage from './pages/NotFoundPage'
import ManagementPage from './pages/ManagementPage'
import WelcomePage from './pages/questions/WelcomePage'
import QuestionPage from './pages/questions/QuestionPage'
import { auxiliaryPages, detailPages, managementGroups, questionStages } from './app/navigation'

// This shell deliberately has no completion state. Replace the entry decision and
// add a data-based management guard when persistence/checkpoints are implemented.
function EntryRoute() {
  return <Navigate to="/questions/welcome" replace />
}

function RecoveryBoundary({ children }) {
  const { search } = useLocation()
  const params = new URLSearchParams(search)
  const recovery = params.has('recovery') || params.get('panel') === 'recovery'
  return recovery ? <EntryRoute /> : children
}

export default function App() {
  return <BrowserRouter>
    <RecoveryBoundary>
      <Routes>
        <Route path="/" element={<EntryRoute />} />
        <Route path="/login" element={<EntryRoute />} />
        <Route path="/signup" element={<EntryRoute />} />
        <Route path="/start/brand" element={<Navigate to="/questions/start" replace />} />
        <Route path="/products" element={<ProductsPage />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/questions" element={<QuestionLayout />}>
          <Route index element={<Navigate to="welcome" replace />} />
          <Route path="welcome" element={<WelcomePage />} />
          {questionStages.map(({ id }) => <Route key={id} path={id} element={<QuestionPage />} />)}
          {questionStages.map(({ id }) => <Route key={'checkpoint-' + id} path={'checkpoint/' + id} element={<QuestionPage kind="checkpoint" />} />)}
          <Route path="products/:productId" element={<QuestionPage kind="detail" title="상품 기본 정보" />} />
          <Route path="products/:productId/details" element={<QuestionPage kind="detail" title="상품 상세 정보" />} />
          <Route path="products/:productId/details/:step" element={<QuestionPage kind="detail" title="상품 상세 정보" />} />
          <Route path="products/:productId/photos" element={<QuestionPage kind="detail" title="제품 사진" />} />
          <Route path="products/:productId/photos/:photoId" element={<QuestionPage kind="detail" title="제품 사진 준비" />} />
          <Route path="products/:productId/photos/:photoId/:view" element={<QuestionPage kind="detail" title="제품 사진 검토" />} />
          <Route path="complete" element={<QuestionPage kind="complete" />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
        <Route element={<AppLayout />}>
          <Route path="/home" element={<HomePage />} />
          {managementGroups.flatMap(({ items }) => items).filter(({ path }) => path !== '/home').map(({ path, title }) =>
            <Route key={path} path={path} element={<ManagementPage title={title} />} />)}
          {[...auxiliaryPages, ...detailPages].map(({ path, title, parent }) =>
            <Route key={path} path={path} element={<ManagementPage title={title} parent={parent} />} />)}
          <Route path="/funding" element={<FundingPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Routes>
    </RecoveryBoundary>
  </BrowserRouter>
}
