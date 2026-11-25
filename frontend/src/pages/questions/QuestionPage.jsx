import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { parseQuestionLocation } from '../../app/questionRoutes'
import { brandIntroSlides } from '../../app/questionContent'
import Button from '../../components/common/Button'
import { QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import AboutQuestionPage from './AboutQuestionPage'
import CheckpointPage from './CheckpointPage'
import ChoiceItemsPage from './ChoiceItemsPage'
import CompletePage from './CompletePage'
import ProductQuestionPage from './ProductQuestionPage'
import StoryQuestionPage from './StoryQuestionPage'

// 브랜드 안내 3장. 마지막 장에서 안내 확인(D-ON-02 brandIntroSeen)을 서버에 저장한 뒤 영역 화면으로 간다.
function BrandIntro({ page }) {
  const { store, data } = useOnboarding()
  const progress = store.progress()
  const { phase } = useExternal(progress)
  const navigate = useNavigate()
  const [error, setError] = useState('')
  const [title, a, b] = brandIntroSlides[page]
  const last = page === brandIntroSlides.length - 1
  const seen = data.progress.brandIntroSeen
  async function begin() {
    setError('')
    if (await progress.markBrandIntroSeen()) navigate('/questions/brand')
    else setError('안내 확인을 저장하지 못했어요. 연결을 확인한 뒤 다시 시도해 주세요.')
  }
  return <QuestionSurface title={title} use="브랜드 정리를 시작하기 전에 읽어보세요.">
    <p>{a}</p><p>{b}</p>
    {error && <p role="alert">{error}</p>}
    <QuestionNav>
      {page > 0 && <Button variant="secondary" onClick={() => navigate('/questions/brand?intro=' + (page - 1))}>이전 글</Button>}
      {last
        ? <Button disabled={phase === 'saving'} onClick={begin}>{seen ? '브랜드 정리로 돌아가기' : '브랜드 정리 시작하기'}</Button>
        : <Button onClick={() => navigate('/questions/brand?intro=' + (page + 1))}>다음 글 →</Button>}
    </QuestionNav>
  </QuestionSurface>
}

// 작가 소개·처음 이야기·후보(생성 접수·작업 조회·취소·선택·편집·확정)·단계 정리(만들기·확인)·상품·사진(만들기·저장·업로드·교체·검수)은 서버로 연결했다.
export default function QuestionPage() {
  const { pathname, search } = useLocation()
  const location = parseQuestionLocation(pathname)
  const params = new URLSearchParams(search)
  if (location.kind === 'complete') return <CompletePage />
  if (location.kind === 'checkpoint') return <CheckpointPage key={location.stageId} stageId={location.stageId} />
  if (location.kind === 'stage' && location.stageId === 'about') return <AboutQuestionPage />
  if (location.kind === 'stage' && location.stageId === 'start' && !params.has('view')) return <StoryQuestionPage key={params.get('q') + ':' + params.get('pane')} />
  if (location.kind === 'stage' && location.stageId === 'start') return <ChoiceItemsPage key="start" stageId="start" />
  if (location.kind === 'stage' && location.stageId === 'brand' && params.has('intro')) return <BrandIntro key={search} page={Number(params.get('intro'))} />
  if (location.kind === 'stage' && (location.stageId === 'brand' || location.stageId === 'design')) return <ChoiceItemsPage key={location.stageId} stageId={location.stageId} />
  if (location.kind === 'stage' && location.stageId === 'products') return <ProductQuestionPage />
  return null
}
