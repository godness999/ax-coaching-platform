import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { parseQuestionLocation } from '../../app/questionRoutes'
import { brandIntroSlides, checkpointMeta } from '../../app/questionContent'
import { getQuestionCheckpointPath, managementDefaultPath, questionStages } from '../../app/navigation'
import Button from '../../components/common/Button'
import LinkButton from '../../components/common/LinkButton'
import { QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import AboutQuestionPage from './AboutQuestionPage'
import ChoiceItemsPage from './ChoiceItemsPage'
import CompletePage from './CompletePage'
import StoryQuestionPage from './StoryQuestionPage'

const checkpointLabels = {
  NOT_BUILT: '아직 정리를 만들지 않았어요.', STALE: '원답이 바뀌어 정리를 다시 만들어야 해요.',
  READY: '정리 확인 대기', ACCEPTED: '확인 완료', NEEDS_RECHECK: '원답이 바뀌어 다시 확인해야 해요.',
}

function ReadOnlyFields({ fields }) {
  return <dl>{fields.map(([label, value], index) => <div key={index}><dt>{label}</dt><dd>{value ?? '미입력'}</dd></div>)}</dl>
}

function stageContent(location, params, data) {
  const { stageId } = location
  if (location.kind === 'checkpoint') {
    const record = data.checkpoints.find(c => c.stageKey.toLowerCase() === stageId)
    return [checkpointMeta[stageId].title, <>
      <p>{checkpointLabels[record.status]}</p>
      {record.sections && <ReadOnlyFields fields={record.sections.map(s => [s.heading, s.body])} />}
    </>]
  }
  if (stageId === 'products') {
    const product = data.products.find(p => p.productId === location.productId)
    if (!location.productId) return ['어떤 작품을 먼저 소개할까요?', data.products.map(p => <p key={p.productId}>
      <LinkButton to={'/questions/products/' + p.productId}>{p.name || '이름 없는 작품'}</LinkButton></p>)]
    if (!product) return ['상품을 찾을 수 없어요.', null]
    if (location.section === 'photos') {
      const photos = product.images.filter(image => !location.part || image.productImageId === location.part)
      return ['제품 사진', photos.length ? photos.map(image => <p key={image.productImageId}>{image.originalFilename}</p>)
        : <p>{location.part ? '사진을 찾을 수 없어요.' : '등록된 사진이 없어요.'}</p>]
    }
    return [product.name || '상품 정보', <ReadOnlyFields fields={[['소재', product.material], ['가격', product.price === null ? null : product.price + '원'],
      ['크기', product.sizeDescription], ['제작 방식', product.productionMethod], ['설명', product.description]]} />]
  }
  return ['', null]
}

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

// 작가 소개·처음 이야기·후보(생성 접수·작업 조회·취소·선택·편집)는 서버로 연결했다. 후보 확정(D-CH-05)은 다음 단위다.
// 단계 정리·상품·사진 화면은 쓰기 API를 연결하기 전까지 서버 자료를 읽기만 한다.
export default function QuestionPage() {
  const { pathname, search } = useLocation()
  const { data, complete } = useOnboarding()
  const location = parseQuestionLocation(pathname)
  const params = new URLSearchParams(search)
  if (location.kind === 'complete') return <CompletePage />
  if (location.kind === 'stage' && location.stageId === 'about') return <AboutQuestionPage />
  if (location.kind === 'stage' && location.stageId === 'start' && !params.has('view')) return <StoryQuestionPage key={params.get('q') + ':' + params.get('pane')} />
  if (location.kind === 'stage' && location.stageId === 'start') return <ChoiceItemsPage key="start" stageId="start" />
  if (location.kind === 'stage' && location.stageId === 'brand' && params.has('intro')) return <BrandIntro key={search} page={Number(params.get('intro'))} />
  if (location.kind === 'stage' && (location.stageId === 'brand' || location.stageId === 'design')) return <ChoiceItemsPage key={location.stageId} stageId={location.stageId} />
  const [title, content] = stageContent(location, params, data)
  const stage = data.stageStatus[location.stageId]
  return <QuestionSurface title={title} use="서버에 저장된 내용이에요. 이 화면의 생성·확정·저장은 다음 연결 단계에서 열려요.">
    {content}
    <QuestionNav>
      {location.kind !== 'checkpoint' && stage.ready && <LinkButton to={getQuestionCheckpointPath(location.stageId)}>단계 정리 보기</LinkButton>}
      {location.kind === 'checkpoint' && <LinkButton to={questionStages.find(s => s.id === location.stageId).path}>문답 보기</LinkButton>}
      {complete && <LinkButton to={managementDefaultPath}>관리 화면으로</LinkButton>}
    </QuestionNav>
  </QuestionSurface>
}
