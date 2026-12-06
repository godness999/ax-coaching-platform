import { useEffect, useRef, useState } from 'react'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { imageActions } from '../../app/productWrites'
import { cutLabel, photoChecks, photoLimits } from '../../app/questionContent'
import { checkNames } from '../../services/api/onboarding'
import Button from '../../components/common/Button'
import FormField from '../../components/common/FormField'
import { GridFieldStack } from '../../components/grid/GridCanvas'
import { GridField } from '../../components/grid/GridParts'
import PhotoImage from '../../components/questions/PhotoImage'
import SaveStatus from '../../components/questions/SaveStatus'
import { Notice, QuestionTools } from '../../components/questions/QuestionParts'
import { Summary } from '../../components/work/WorkFocusParts'
import WorkIcon from '../../components/work/WorkIcons'
import ProductSurface from './ProductSurface'
import questionStyles from '../../components/questions/Question.module.css'
import styles from './ProductQuestionPage.module.css'

function requestMessage(result, what) {
  if (result.reason === 'save') return '입력을 먼저 저장하지 못해 요청하지 않았어요. 아래 저장 안내를 확인해 주세요.'
  if (result.reason === 'conflict') return '다른 곳에서 먼저 바뀌어 요청하지 않았어요. 최신 내용을 확인한 뒤 다시 요청해 주세요.'
  if (result.reason === 'rejected') return [result.error.message, ...result.error.error.fieldErrors.map((field) => field.message)].filter(Boolean).join(' ')
  if (result.reason === 'unknown') return what + ' 결과를 확인하지 못했어요. 연결을 확인한 뒤 화면을 새로 열어 서버 상태를 확인해 주세요.'
  return what + '이(가) 서버에 반영되지 않았어요. 다시 요청해 주세요.'
}

export default function ProductPhotoPage({ product, photoId, view, flow }) {
  const { store } = useOnboarding()
  const image = product.images.find((row) => row.productImageId === photoId)
  const listPath = flow.own + '/photos'
  if (!image) return <ProductSurface flow={flow} total={4} title="사진을 찾을 수 없어요." use="서버에 없는 사진이거나 주소가 바뀌었어요."
    next={{ label: '제품 사진으로', onClick: () => flow.go(listPath) }} />

  return <PhotoBody store={store} product={product} image={image} view={view} flow={flow} listPath={listPath} />
}

function PhotoBody({ store, product, image, view, flow, listPath }) {
  const [message, setMessage] = useState(null)
  const [busy, setBusy] = useState('')
  const active = useRef(false)
  useEffect(() => {
    active.current = true
    return () => { active.current = false }
  }, [])
  const { productId } = product
  const { productImageId } = image
  const photoPath = listPath + '/' + productImageId
  const draft = store.imageDraft(productId, productImageId)
  const productDraft = store.productDraft(productId)
  const draftState = useExternal(draft)
  const label = '제품 사진 · ' + cutLabel(image.cutCode)
  const alt = (product.name || '제품') + ' ' + cutLabel(image.cutCode) + ' 원본 사진'
  const primary = product.primaryImageId === productImageId
  const reviewState = image.reviewApprovedAt ? '원본 검수 완료' : '검수 전'
  const feedback = message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>

  async function act(name, what, run, success) {
    setBusy(name)
    setMessage(null)
    const result = await run()
    if (result.ok) {
      setMessage({ tone: 'status', text: success })
      try { await store.refresh() } catch { /* 다음 저장에서 서버 상태를 다시 읽는다 */ }
    } else setMessage({ tone: 'error', text: requestMessage(result, what) })
    setBusy('')
    return result
  }

  async function nextReview() {
    if ((!flow.managed || await draft.flush()) && active.current) flow.go(photoPath + '/review')
  }

  if (view === 'done' && image.reviewApprovedAt) {
    return <ProductSurface flow={flow} total={4} step={3} screen="complete" title="사진을 상품에 저장했어요."
      use="검수한 원본 사진을 상품 자료에서 확인할 수 있어요."
      back={{ label: '원본 확인으로', onClick: () => flow.go(photoPath + '/review') }}
      next={{ label: '상품 상세로 돌아가기', onClick: () => flow.go(flow.own) }}>
      <span className={styles.completeIcon}><WorkIcon kind="check" /></span>
      <Summary rows={[['상품', product.name || '이름 없는 작품'], ['사진', image.originalFilename], ['촬영 목적', cutLabel(image.cutCode)], ['상태', reviewState]]} />
    </ProductSurface>
  }

  if (view === 'request') {
    return <ProductSurface flow={flow} total={4} step={1} screen="writing" title="사진의 배경이나 빛을 바꿔볼까요?"
      use="실제 배경 분리와 합성 서비스는 아직 연결되어 있지 않아요." label={label}
      skip={flow.managed ? undefined : { label: '이건 나중에 할게요', onClick: nextReview }} kind="review"
      back={{ label: '이전으로', onClick: () => flow.go(photoPath) }}
      next={{ label: flow.managed ? '원본 확인하기' : '원본 검수로', disabled: !!busy, onClick: nextReview }}>
      {flow.managed && <details className={styles.original}><summary>등록한 원본 사진 보기</summary><PhotoImage image={image} alt={alt} large /></details>}
      {flow.managed
        ? <FormField label="바꾸고 싶은 분위기" multiline placeholder="예: 밝은 배경에 자연스러운 그림자" error={draftState.fieldErrors.requestPrompt}
          value={draft.value('requestPrompt') ?? ''} onChange={(e) => draft.edit({ requestPrompt: e.target.value })} />
        : <GridFieldStack><GridField label="바꾸고 싶은 분위기" multiline fit={false} placeholder="예: 밝은 배경에 자연스러운 그림자" error={draftState.fieldErrors.requestPrompt}
          value={draft.value('requestPrompt') ?? ''} onChange={(e) => draft.edit({ requestPrompt: e.target.value })} /></GridFieldStack>}
      <SaveStatus draft={draft} title="사진 요청 문구" />
      <QuestionTools>
        <Button variant="secondary" disabled={!!busy} onClick={() => act('cutout', '배경 분리 요청 기록', () => imageActions.cutout(store, draft, productId, productImageId), '배경 분리 요청을 기록했어요.')}>
          {busy === 'cutout' ? '기록하는 중…' : '배경 분리 요청'}
        </Button>
        <Button variant="secondary" disabled={!!busy} onClick={() => act('compose', '합성 요청안 만들기', () => imageActions.compose(store, draft, productId, productImageId), '합성 요청안 3개를 만들었어요.')}>
          {busy === 'compose' ? '만드는 중…' : flow.managed ? '합성 요청안 3개 보기' : 'AI 합성 요청안 3개 보기'}
        </Button>
      </QuestionTools>
      {feedback}
      {image.cutoutRequestedAt && <Notice role="status">배경 분리 요청 기록 · {image.cutoutNote}</Notice>}
      {image.compositionRequests && <div className={flow.managed ? styles.requestGrid : questionStyles.choiceGrid} role="group" aria-label="합성 요청안 중 선택">
        {image.compositionRequests.map((request, i) => <button key={i} type="button" className={flow.managed ? styles.requestCard : questionStyles.choice} aria-pressed={image.selectedRequestNo === i} disabled={!!busy}
          onClick={() => act('select', '요청안 선택', () => imageActions.select(store, draft, productId, productImageId, i), '요청안을 골랐어요. 검수 항목은 다시 확인해 주세요.')}>
          {flow.managed && <WorkIcon kind="document" />}
          <span className={questionStyles.choiceNumber}>요청안 {i + 1}{image.selectedRequestNo === i ? ' · 선택함' : ''}</span>
          <span className={questionStyles.choiceHeading}>{request.title}</span>
          <span className={questionStyles.textPreview}>{request.text}</span>
          <span className={questionStyles.choiceReason}>{request.reason}</span>
        </button>)}
      </div>}
    </ProductSurface>
  }

  if (view === 'review' || view === 'done') {
    const allChecked = checkNames.every((name) => draft.value(name) === true)
    async function approve() {
      if (!allChecked) { setMessage({ tone: 'error', fixChecks: true, text: '형태·문양·고유 색상·디테일·빛을 원본과 비교해 확인해 주세요.' }); return }
      const result = await act('approve', '검수 확정', () => imageActions.approve(store, draft, productId, productImageId), '검수한 원본을 이 상품에 확정했어요.')
      if (flow.managed && result.ok && active.current) flow.go(photoPath + '/done')
    }
    const approveLabel = busy === 'approve' ? '확정하는 중…' : flow.managed ? '확인한 원본 저장' : '검수한 원본 저장'
    return <ProductSurface flow={flow} total={4} step={2} screen="upload" kind="review" title="원본 사진을 확인해 볼까요?" use="형태와 색이 실제 작품과 같은지 확인해 주세요." label={label}
      back={{ label: '이전으로', onClick: () => flow.go(photoPath + '/request') }}
      next={flow.managed ? { label: approveLabel, disabled: !!busy, onClick: approve } : { label: '다른 컷 준비', onClick: () => flow.go(listPath) }}>
      <PhotoImage image={image} alt={alt} large={flow.managed} />
      <fieldset className={styles.checks}>
        <legend>원본과 비교해 확인할 항목</legend>
        {checkNames.map((name, i) => <label key={name} className={styles.check}>
          <input type="checkbox" checked={draft.value(name) === true} onChange={(e) => draft.edit({ [name]: e.target.checked })} />
          <span>{photoChecks[i]}을 원본과 비교했습니다.</span>
        </label>)}
      </fieldset>
      <SaveStatus draft={draft} title="검수 항목" />
      {(!message?.fixChecks || !allChecked) && feedback}
      {image.reviewApprovedAt && !message && <Notice tone="status">검수한 원본을 이 상품에 확정했어요.{primary ? ' 이 사진이 대표 사진이에요.' : ''}</Notice>}
      {!flow.managed && <QuestionTools><Button disabled={!!busy} onClick={approve}>{approveLabel}</Button></QuestionTools>}
    </ProductSurface>
  }

  async function replace(event) {
    const file = event.target.files?.[0]
    event.target.value = ''
    if (!file) return
    const problem = !photoLimits.types.includes(file.type) ? 'JPG·PNG·WebP만 올릴 수 있어요.' : file.size === 0 ? '비어 있는 파일이에요.' : file.size > photoLimits.maxBytes ? '5 MiB보다 커요.' : null
    if (problem) { setMessage({ tone: 'error', text: file.name + ': ' + problem }); return }
    await act('replace', '사진 교체', () => imageActions.replace(store, draft, productDraft, productId, productImageId, file), '새 사진으로 바꿨어요. 검수를 다시 해 주세요.')
  }

  return <ProductSurface flow={flow} total={4} screen="upload" kind="review" title="올린 사진을 확인해 볼까요?" use="작품의 형태와 색이 잘 보이는 원본을 골라주세요." label={label}
    back={{ label: flow.managed ? '상품 상세로' : '사진 목록으로', onClick: () => flow.go(flow.managed ? flow.own : listPath) }}
    next={{ label: '사진 작업으로', disabled: !!busy, onClick: () => flow.go(photoPath + '/request') }}>
    <PhotoImage image={image} alt={alt} large={flow.managed} />
    <p className={styles.photoState}>{image.originalFilename} · {reviewState}{primary ? ' · 대표 사진' : ''}{image.fileReplacedAt ? ' · 바꾼 사진' : ''}</p>
    <label className={styles.upload}>
      {flow.managed && <span className={styles.uploadIcon}><WorkIcon kind="photo" /></span>}
      <strong>{busy === 'replace' ? '사진을 바꾸는 중…' : '이 사진 바꾸기'}</strong>
      <span>JPG·PNG·WebP · 5 MiB 이하 · 바꾸기 전 원본은 서버에 따로 보관돼요</span>
      <input type="file" accept={photoLimits.types.join(',')} onChange={replace} disabled={!!busy} aria-label="사진 바꾸기 파일 선택" />
    </label>
    {feedback}
    <SaveStatus draft={productDraft} title="상품 정보" />
  </ProductSurface>
}
