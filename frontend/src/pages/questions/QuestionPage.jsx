import { useLocation } from 'react-router-dom'
import { useOnboarding } from '../../app/onboardingState'
import { parseQuestionLocation } from '../../app/questionRoutes'
import { aboutOptionalSteps, aboutRequiredFields, brandIntroSlides, brandLayerNames, checkpointMeta, designLayerNames, storyQuestions } from '../../app/questionContent'
import { getQuestionCheckpointPath, managementDefaultPath, questionStages } from '../../app/navigation'
import FormField from '../../components/common/FormField'
import LinkButton from '../../components/common/LinkButton'
import { QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import CompletePage from './CompletePage'

const checkpointLabels = {
  NOT_BUILT: '아직 정리를 만들지 않았어요.', STALE: '원답이 바뀌어 정리를 다시 만들어야 해요.',
  READY: '정리 확인 대기', ACCEPTED: '확인 완료', NEEDS_RECHECK: '원답이 바뀌어 다시 확인해야 해요.',
}

const optionalProfileFields = ['representativeWorks', 'productionMethod', 'workshopName', 'activityYears', 'region', 'referenceLink']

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
  if (stageId === 'about') {
    const step = Number(params.get('step'))
    if (!step) return ['어떤 이름으로, 어떤 작업을 하고 계신가요?', aboutRequiredFields.map(f => <FormField key={f.name} name={f.name} label={f.label} value={data.stages.about.answers[f.name] ?? ''} readOnly />)]
    const field = aboutOptionalSteps[step - 1]
    const value = data.profile[optionalProfileFields[step - 1]]
    return [field.title, <p>{value === null ? '미입력' : field.kind === 'career' ? value + '년' : value}</p>]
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
  if (stageId === 'start' && !params.has('view')) {
    const q = Number(params.get('q'))
    const answer = data.storyAnswers[q]
    const question = storyQuestions[q]
    if (params.get('pane') === 'detail') return [question.more, <FormField label="추가 설명" multiline value={answer.detailText ?? ''} readOnly />]
    if (params.get('pane') === 'summary') return ['들려주신 이야기 정리', <p>{answer.summaryText ?? '아직 생성된 정리가 없어요.'}</p>]
    return [question.title(data.profile.workField), <FormField label={question.label} multiline value={answer.answerText ?? ''} readOnly />]
  }
  if (params.has('intro')) {
    const [title, a, b] = brandIntroSlides[Number(params.get('intro'))]
    return [title, <><p>{a}</p><p>{b}</p></>]
  }
  const index = Number(params.get('item'))
  const item = stageId === 'start' ? data.stages.start.direction : data.stages[stageId].items[index]
  const title = stageId === 'start' ? '첫 브랜드 방향' : (stageId === 'brand' ? brandLayerNames : designLayerNames)[index]
  return [title, params.get('view') === 'choose'
    ? <ReadOnlyFields fields={item.candidates.map(c => [c.title, c.text])} />
    : <p>{item.text || '아직 선택한 문장이 없어요.'}</p>]
}

// These routes previously started mock jobs and saved progress on mount. Until the writes are
// connected, render the same question shell with only the fields returned by the server.
export default function QuestionPage() {
  const { pathname, search } = useLocation()
  const { data, complete } = useOnboarding()
  const location = parseQuestionLocation(pathname)
  if (location.kind === 'complete') return <CompletePage />
  const [title, content] = stageContent(location, new URLSearchParams(search), data)
  const stage = data.stageStatus[location.stageId]
  return <QuestionSurface title={title} use="서버에 저장된 내용이에요. 입력·생성·저장은 연결 준비 중이에요.">
    {content}
    <QuestionNav>
      {location.kind !== 'checkpoint' && stage.ready && <LinkButton to={getQuestionCheckpointPath(location.stageId)}>단계 정리 보기</LinkButton>}
      {location.kind === 'checkpoint' && <LinkButton to={questionStages.find(s => s.id === location.stageId).path}>문답 보기</LinkButton>}
      {complete && <LinkButton to={managementDefaultPath}>관리 화면으로</LinkButton>}
    </QuestionNav>
  </QuestionSurface>
}
