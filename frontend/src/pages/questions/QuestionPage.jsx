import { useLocation } from 'react-router-dom'
import { parseQuestionLocation } from '../../app/questionRoutes'
import AboutQuestionPage from './AboutQuestionPage'
import CheckpointPage from './CheckpointPage'
import ChoiceItemsPage from './ChoiceItemsPage'
import CompletePage from './CompletePage'
import ProductQuestionPage from './ProductQuestionPage'
import StoryQuestionPage from './StoryQuestionPage'

// 경로에 맞는 단계 화면을 연결한다. 진입 가능 여부는 QuestionLayout의 가드가 먼저 판단한다.
export default function QuestionPage() {
  const { pathname } = useLocation()
  const location = parseQuestionLocation(pathname)
  if (!location) return null
  if (location.kind === 'complete') return <CompletePage />
  if (location.kind === 'checkpoint') return <CheckpointPage key={location.stageId} stageId={location.stageId} />
  if (location.stageId === 'about') return <AboutQuestionPage />
  if (location.stageId === 'start') return <StoryQuestionPage />
  if (location.stageId === 'products') return <ProductQuestionPage />
  return <ChoiceItemsPage key={location.stageId} stageId={location.stageId} />
}
