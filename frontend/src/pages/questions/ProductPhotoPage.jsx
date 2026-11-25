import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { imageActions } from '../../app/productWrites'
import { cutLabel, photoChecks, photoLimits } from '../../app/questionContent'
import { checkNames } from '../../services/api/onboarding'
import Button from '../../components/common/Button'
import LinkButton from '../../components/common/LinkButton'
import PhotoImage from '../../components/questions/PhotoImage'
import SaveStatus from '../../components/questions/SaveStatus'
import { Notice, QuestionNav, QuestionSurface, QuestionTools } from '../../components/questions/QuestionParts'
import FormField from '../../components/common/FormField'
import questionStyles from '../../components/questions/Question.module.css'
import styles from './ProductQuestionPage.module.css'

// 서버 요청(run) 결과를 사용자 안내로 바꾼다. 결과를 모르는 실패는 성공으로 보이지 않게 하고 자동으로 다시 보내지 않는다.
function requestMessage(result, what) {
  if (result.reason === 'save') return '입력을 먼저 저장하지 못해 요청하지 않았어요. 아래 저장 안내를 확인해 주세요.'
  if (result.reason === 'conflict') return '다른 곳에서 먼저 바뀌어 요청하지 않았어요. 최신 내용을 확인한 뒤 다시 요청해 주세요.'
  if (result.reason === 'rejected') return [result.error.message, ...result.error.error.fieldErrors.map((field) => field.message)].filter(Boolean).join(' ')
  if (result.reason === 'unknown') return `${what} 결과를 확인하지 못했어요. 연결을 확인한 뒤 화면을 새로 열어 서버 상태를 확인해 주세요.`
  return `${what}이(가) 서버에 반영되지 않았어요. 기존 내용은 그대로예요. 다시 요청해 주세요.`
}

// 사진 원본은 서버에 그대로 보관한다. 배경 분리·합성은 요청 기록과 요청안까지만 서버가 만들며 실제 합성 이미지는 만들지 않는다.
export default function ProductPhotoPage({ product, photoId, view }) {
  const navigate = useNavigate()
  const { store } = useOnboarding()
  const image = product.images.find((row) => row.productImageId === photoId)
  const [message, setMessage] = useState(null)
  const [busy, setBusy] = useState('')
  const listPath = '/questions/products/' + product.productId + '/photos'
  const photoPath = listPath + '/' + photoId

  if (!image) return <QuestionSurface title="사진을 찾을 수 없어요." use="서버에 없는 사진이거나 주소가 바뀌었어요. 제품 사진으로 돌아가 주세요.">
    <QuestionNav endOnly><LinkButton to={listPath} variant="primary">제품 사진으로</LinkButton></QuestionNav>
  </QuestionSurface>

  return <PhotoBody key={photoId} {...{ store, product, image, view, navigate, listPath, photoPath, message, setMessage, busy, setBusy }} />
}

function PhotoBody({ store, product, image, view, navigate, listPath, photoPath, message, setMessage, busy, setBusy }) {
  const { productId } = product
  const draft = store.imageDraft(productId, image.productImageId)
  const productDraft = store.productDraft(productId)
  const draftState = useExternal(draft)
  const label = '제품 사진 · ' + cutLabel(image.cutCode)
  const alt = (product.name || '제품') + ' ' + cutLabel(image.cutCode) + ' 원본 사진'
  const primary = product.primaryImageId === image.productImageId
  const refresh = async () => { try { await store.refresh() } catch { /* 다음 이동·저장 때 다시 읽는다 */ } }

  async function act(name, what, run, success) {
    setBusy(name)
    setMessage(null)
    const result = await run()
    setBusy('')
    if (result.ok) {
      setMessage({ tone: 'status', text: success })
      await refresh()
    } else setMessage({ tone: 'error', text: requestMessage(result, what) })
    return result
  }

  if (view === 'request') {
    const requests = image.compositionRequests
    return <QuestionSurface title="사진의 배경이나 빛을 바꿔볼까요?" use="원본은 보관해요. 실제 합성 이미지는 이미지 서비스 연결 후 확인할 수 있어요." label={label}
      top={<Button variant="quiet" size="small" onClick={() => navigate(photoPath + '/review')}>이건 나중에 할게요</Button>}>
      <FormField label="바꾸고 싶은 분위기" multiline placeholder="예: 밝은 배경에 자연스러운 그림자" error={draftState.fieldErrors.requestPrompt}
        value={draft.value('requestPrompt') ?? ''} onChange={(e) => draft.edit({ requestPrompt: e.target.value })} />
      <SaveStatus draft={draft} title="사진 요청 문구" />
      <QuestionTools>
        <Button variant="secondary" disabled={!!busy} onClick={() => act('cutout', '배경 분리 요청 기록', () => imageActions.cutout(store, draft, productId, image.productImageId), '배경 분리 요청을 기록했어요.')}>
          {busy === 'cutout' ? '기록하는 중…' : '배경 분리 요청'}
        </Button>
        <Button variant="secondary" disabled={!!busy} onClick={() => act('compose', '합성 요청안 만들기', () => imageActions.compose(store, draft, productId, image.productImageId), '합성 요청안 3개를 만들었어요. 이미지가 아닌 요청안이에요.')}>
          {busy === 'compose' ? '만드는 중…' : 'AI 합성 요청안 3개 보기'}
        </Button>
      </QuestionTools>
      {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
      {image.cutoutRequestedAt && <Notice role="status">{image.cutoutNote}</Notice>}
      {requests && <>
        <Notice>아래는 이미지가 아닌 합성 요청안이에요. 실제 합성 결과로 표시하지 않아요.</Notice>
        <div className={questionStyles.choiceGrid} role="group" aria-label="합성 요청안 중 선택">
          {requests.map((request, i) => <button key={i} type="button" className={questionStyles.choice} aria-pressed={image.selectedRequestNo === i} disabled={!!busy}
            onClick={() => act('select', '요청안 선택', () => imageActions.select(store, draft, productId, image.productImageId, i), `요청안 ${i + 1}을 골랐어요. 검수 항목은 다시 확인해 주세요.`)}>
            <span className={questionStyles.choiceNumber}>요청안 {i + 1}{image.selectedRequestNo === i ? ' · 선택함' : ''}</span>
            <span className={questionStyles.choiceHeading}>{request.title}</span>
            <span className={questionStyles.textPreview}>{request.text}</span>
            <span className={questionStyles.choiceReason}>{request.reason}</span>
          </button>)}
        </div>
      </>}
      <QuestionNav label="사진 이동">
        <Button variant="secondary" onClick={() => navigate(photoPath)}>이전으로</Button>
        <Button onClick={() => navigate(photoPath + '/review')}>원본 검수로</Button>
      </QuestionNav>
    </QuestionSurface>
  }

  if (view === 'review') {
    const allChecked = checkNames.every((name) => draft.value(name) === true)
    return <QuestionSurface title="원본 사진을 확인해 볼까요?" use="형태와 색이 실제 작품과 같은지 확인해 주세요." label={label}>
      <PhotoImage image={image} alt={alt} />
      <fieldset className={styles.checks}>
        <legend>원본과 비교해 확인할 항목</legend>
        {checkNames.map((name, i) => <label key={name} className={styles.check}>
          <input type="checkbox" checked={draft.value(name) === true} onChange={(e) => draft.edit({ [name]: e.target.checked })} />
          <span>{photoChecks[i]}을 원본과 비교했습니다.</span>
        </label>)}
      </fieldset>
      <SaveStatus draft={draft} title="검수 항목" />
      {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
      {image.reviewApprovedAt && !message && <Notice tone="status">검수한 원본을 이 상품에 확정했어요. 실제 AI 합성본은 아직 없어요.{primary ? ' 이 사진이 대표 사진이에요.' : ''}</Notice>}
      <QuestionTools>
        <Button disabled={!!busy} onClick={() => {
          if (!allChecked) { setMessage({ tone: 'error', text: '형태·문양·고유 색상·디테일·빛을 원본과 비교해 확인해 주세요.' }); return }
          act('approve', '검수 확정', () => imageActions.approve(store, draft, productId, image.productImageId), '검수한 원본을 이 상품에 확정했어요. 실제 AI 합성본은 아직 없어요.')
        }}>{busy === 'approve' ? '확정하는 중…' : '검수한 원본 저장'}</Button>
      </QuestionTools>
      <QuestionNav label="사진 이동">
        <Button variant="secondary" onClick={() => navigate(photoPath + '/request')}>이전으로</Button>
        <Button onClick={() => navigate(listPath)}>다른 컷 준비</Button>
      </QuestionNav>
    </QuestionSurface>
  }

  async function replace(event) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    const problem = !photoLimits.types.includes(file.type) ? 'JPG·PNG·WebP만 올릴 수 있어요.' : file.size === 0 ? '비어 있는 파일이에요.' : file.size > photoLimits.maxBytes ? '5MB보다 커요.' : null
    if (problem) { setMessage({ tone: 'error', text: file.name + ': ' + problem }); return }
    await act('replace', '사진 교체', () => imageActions.replace(store, draft, productDraft, productId, image.productImageId, file), '새 사진으로 바꿨어요. 검수를 다시 해 주세요.')
  }

  return <QuestionSurface title="올린 사진을 확인해 볼까요?" use="지금 가진 제품 사진을 올려주세요. 사진은 언제든 바꿀 수 있어요." label={label}>
    <PhotoImage image={image} alt={alt} />
    <p className={styles.photoState}>{image.originalFilename}{primary ? ' · 대표 사진' : ''}{image.fileReplacedAt ? ' · 바꾼 사진' : ''}</p>
    <label className={styles.upload}>
      <strong>{busy === 'replace' ? '사진을 바꾸는 중…' : '이 사진 바꾸기'}</strong>
      <span>JPG·PNG·WebP · 최대 5MB · 바꾸기 전 원본은 서버에 따로 보관돼요</span>
      <input type="file" accept={photoLimits.types.join(',')} onChange={replace} disabled={!!busy} aria-label="사진 바꾸기 파일 선택" />
    </label>
    {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
    <SaveStatus draft={productDraft} title="상품 정보" />
    <QuestionNav label="사진 이동">
      <Button variant="secondary" onClick={() => navigate(listPath)}>사진 목록으로</Button>
      <Button onClick={() => navigate(photoPath + '/request')}>사진 작업으로</Button>
    </QuestionNav>
  </QuestionSurface>
}
