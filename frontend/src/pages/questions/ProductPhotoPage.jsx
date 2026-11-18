import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMockJob } from '../../app/mockJobContext'
import { useOnboardingStore } from '../../app/onboardingState'
import { storePhotoFiles } from '../../app/photoAssetStorage'
import { photoChecks, photoLimits } from '../../app/questionContent'
import { photoComposeRequests, photoCutoutRequest } from '../../services/mock/onboardingMockService'
import Button from '../../components/common/Button'
import LinkButton from '../../components/common/LinkButton'
import PhotoImage from '../../components/questions/PhotoImage'
import { Notice, QuestionNav, QuestionSurface, QuestionTools } from '../../components/questions/QuestionParts'
import FormField from '../../components/common/FormField'
import questionStyles from '../../components/questions/Question.module.css'
import styles from './ProductQuestionPage.module.css'

// 사진 원본은 그대로 보관한다. 배경 분리·합성은 요청안까지만 모의로 만들며 실제 합성 이미지를 만들지 않는다.
export default function ProductPhotoPage({ product, photoId, view, setProduct }) {
  const navigate = useNavigate()
  const store = useOnboardingStore()
  const { start } = useMockJob()
  const [message, setMessage] = useState(null)
  const [busy, setBusy] = useState(false)
  const photo = product.photos.find(({ id }) => id === photoId)
  const listPath = '/questions/products/' + product.id + '/photos'
  const photoPath = listPath + '/' + photoId

  if (!photo) return <QuestionSurface title="사진을 찾을 수 없어요." use="이 브라우저에 없는 사진이거나 주소가 바뀌었어요. 제품 사진으로 돌아가 주세요.">
    <QuestionNav endOnly><LinkButton to={listPath} variant="primary">제품 사진으로</LinkButton></QuestionNav>
  </QuestionSurface>

  const setPhoto = (patch) => setProduct((p) => ({ ...p, photos: p.photos.map((ph) => ph.id === photoId ? { ...ph, ...(typeof patch === 'function' ? patch(ph) : patch) } : ph) }))
  const currentPhoto = () => store.getSnapshot().data.stages.products.items.find(({ id }) => id === product.id)?.photos.find(({ id }) => id === photoId)
  const label = '제품 사진 · ' + photo.cut

  if (view === 'request') return <QuestionSurface title="사진의 배경이나 빛을 바꿔볼까요?" use="원본은 보관해요. 실제 합성 이미지는 이미지 서비스 연결 후 확인할 수 있어요." label={label}
    top={<Button variant="quiet" size="small" onClick={() => navigate(photoPath + '/review')}>이건 나중에 할게요</Button>}>
    <FormField label="바꾸고 싶은 분위기" multiline placeholder="예: 밝은 배경에 자연스러운 그림자" value={photo.prompt} onChange={(e) => setPhoto({ prompt: e.target.value })} />
    <QuestionTools>
      <Button variant="secondary" onClick={() => start({ kind: 'cutout', label: '배경 분리 요청 미리보기', produce: photoCutoutRequest, inputKey: () => currentPhoto()?.assetId, apply: (request) => setPhoto({ cutoutRequest: request }) })}>배경 분리 요청</Button>
      <Button variant="secondary" onClick={() => start({ kind: 'composite', label: 'AI 빛·색감·그림자 합성 요청 미리보기', produce: () => photoComposeRequests(currentPhoto()?.prompt || ''), inputKey: () => JSON.stringify([currentPhoto()?.assetId, currentPhoto()?.prompt]), apply: (candidates) => setPhoto({ candidates, selected: null }) })}>AI 합성 요청안 3개 보기</Button>
    </QuestionTools>
    {photo.cutoutRequest && <Notice role="status">{photo.cutoutRequest.note}</Notice>}
    {photo.candidates.length > 0 && <>
      <Notice>아래는 이미지가 아닌 합성 요청안이에요. 실제 합성 결과로 표시하지 않아요.</Notice>
      <div className={questionStyles.choiceGrid} role="group" aria-label="합성 요청안 중 선택">
        {photo.candidates.map((candidate, i) => <button key={i} type="button" className={questionStyles.choice} aria-pressed={photo.selected === i}
          onClick={() => setPhoto({ selected: i, approved: false, checks: {} })}>
          <span className={questionStyles.choiceNumber}>요청안 {i + 1}{photo.selected === i ? ' · 선택함' : ''}</span>
          <span className={questionStyles.choiceHeading}>{candidate.title}</span>
          <span className={questionStyles.textPreview}>{candidate.text}</span>
          <span className={questionStyles.choiceReason}>{candidate.reason}</span>
        </button>)}
      </div>
    </>}
    <QuestionNav label="사진 이동">
      <Button variant="secondary" onClick={() => navigate(photoPath)}>이전으로</Button>
      <Button onClick={() => navigate(photoPath + '/review')}>원본 검수로</Button>
    </QuestionNav>
  </QuestionSurface>

  if (view === 'review') {
    const allChecked = photoChecks.every((_, i) => photo.checks[i])
    return <QuestionSurface title="원본 사진을 확인해 볼까요?" use="형태와 색이 실제 작품과 같은지 확인해 주세요." label={label}>
      <PhotoImage assetId={photo.assetId} alt={product.name + ' ' + photo.cut + ' 원본 사진'} />
      <fieldset className={styles.checks}>
        <legend>원본과 비교해 확인할 항목</legend>
        {photoChecks.map((name, i) => <label key={name} className={styles.check}>
          <input type="checkbox" checked={!!photo.checks[i]} onChange={(e) => setPhoto((ph) => ({ checks: { ...ph.checks, [i]: e.target.checked }, approved: false }))} />
          <span>{name}을 원본과 비교했습니다.</span>
        </label>)}
      </fieldset>
      {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
      {photo.approved && !message && <Notice tone="status">검수한 원본을 이 상품에 확정했어요. 실제 AI 합성본은 아직 없어요.</Notice>}
      <QuestionTools>
        <Button onClick={() => {
          if (!allChecked) { setMessage({ tone: 'error', text: '형태·문양·고유 색상·디테일·빛을 원본과 비교해 확인해 주세요.' }); return }
          setPhoto({ approved: true, resultKind: '원본 확정 · AI 결과 미연결', approvedAt: new Date().toISOString() })
          setMessage({ tone: 'status', text: '검수한 원본을 이 상품에 확정했어요. 실제 AI 합성본은 아직 없어요.' })
        }}>검수한 원본 저장</Button>
      </QuestionTools>
      <QuestionNav label="사진 이동">
        <Button variant="secondary" onClick={() => navigate(photoPath + '/request')}>이전으로</Button>
        <Button onClick={() => navigate(listPath)}>다른 컷 준비</Button>
      </QuestionNav>
    </QuestionSurface>
  }

  async function replace(event) {
    const files = event.target.files
    if (!files?.length) return
    setBusy(true)
    const { saved, problems } = await storePhotoFiles([files[0]])
    event.target.value = ''
    setBusy(false)
    if (!saved.length) { setMessage({ tone: 'error', text: problems.join(' ') }); return }
    setPhoto({ ...saved[0], approved: false, checks: {}, candidates: [], selected: null, cutoutRequest: null })
    setMessage({ tone: 'status', text: '새 사진으로 바꿨어요. 검수를 다시 해 주세요.' })
  }

  return <QuestionSurface title="올린 사진을 확인해 볼까요?" use="지금 가진 제품 사진을 올려주세요. 사진은 언제든 바꿀 수 있어요." label={label}>
    <PhotoImage assetId={photo.assetId} alt={product.name + ' ' + photo.cut + ' 원본 사진'} />
    <label className={styles.upload}>
      <strong>{photo.assetId ? '이 사진 바꾸기' : '제품 사진 선택'}</strong>
      <span>JPG·PNG·WebP · 최대 5MB</span>
      <input type="file" accept={photoLimits.types.join(',')} onChange={replace} disabled={busy} />
    </label>
    {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
    <QuestionNav label="사진 이동">
      <Button variant="secondary" onClick={() => navigate(listPath)}>사진 목록으로</Button>
      {photo.assetId && <Button onClick={() => navigate(photoPath + '/request')}>사진 작업으로</Button>}
    </QuestionNav>
  </QuestionSurface>
}
