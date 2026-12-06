import { useState } from 'react'
import { Navigate, useLocation, useNavigate, useParams } from 'react-router-dom'
import { getQuestionCheckpointPath } from '../../app/navigation'
import { isPositivePrice } from '../../app/onboardingModel'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { moneyPattern } from '../../app/productWrites'
import { parseQuestionLocation, resolveQuestionLocation } from '../../app/questionRoutes'
import { cutLabel, photoLimits, productDetailSteps } from '../../app/questionContent'
import Button from '../../components/common/Button'
import FormField from '../../components/common/FormField'
import { GridFieldStack, GridForm } from '../../components/grid/GridCanvas'
import { GridButton, GridField } from '../../components/grid/GridParts'
import LinkButton from '../../components/common/LinkButton'
import PhotoImage from '../../components/questions/PhotoImage'
import SaveStatus from '../../components/questions/SaveStatus'
import { ContextDetails, Notice, QuestionTools } from '../../components/questions/QuestionParts'
import { Summary } from '../../components/work/WorkFocusParts'
import WorkIcon from '../../components/work/WorkIcons'
import ProductPhotoPage from './ProductPhotoPage'
import ProductSurface from './ProductSurface'
import storyStyles from './StoryQuestionPage.module.css'
import styles from './ProductQuestionPage.module.css'

const base = '/questions/products'
const managementBase = '/assets/products'
const maxPhotos = 10

const formatProductValue = (field, value) => field === 'price' && value ? Number(value).toLocaleString('ko-KR') + '원' : value

// 새 상품의 이름·소재는 작가 소개의 ‘만드는 작품’ 첫 줄과 ‘재료와 기법’으로 미리 채운다. 서버 길이 상한을 넘으면 비워 둔다(조용히 자르지 않음).
function creationBody(profile) {
  const name = (profile.representativeWorks ?? '').split(/[,\n]/)[0].trim()
  const material = (profile.productionMethod ?? '').trim()
  return { name: name && name.length <= 200 ? name : null, material: material && material.length <= 500 ? material : null }
}

// 문답 안(non-managed)은 원본 입력 칸 묶음, 관리 집중 화면(managed)은 기존 FormField 배치를 그대로 쓴다.
function Fields({ managed, stack, children }) {
  return managed ? children : <GridFieldStack stack={stack}>{children}</GridFieldStack>
}

function ProductStart({ flow }) {
  const { store, data } = useOnboarding()
  const creator = store.productCreator()
  const state = useExternal(creator)
  async function create() {
    const productId = await creator.create(flow.managed ? { name: null, material: null } : creationBody(data.profile))
    if (productId) flow.go(flow.base + '/' + productId + (flow.managed ? '/edit' : ''))
  }
  const action = { onClick: create, disabled: state.phase === 'creating',
    label: state.phase === 'creating' ? '상품을 만드는 중…' : state.phase === 'unknown' ? '같은 요청으로 다시 확인하기' : '새 상품 준비하기' }
  return <ProductSurface flow={flow} total={1} title="어떤 작품을 먼저 소개할까요?" use="이름·소재·가격부터 정리해요. 사진은 나중에 올려도 됩니다." label="상품 시작"
    back={flow.managed ? { label: '상품 목록으로', onClick: () => flow.go(flow.base) } : undefined} next={flow.managed ? action : undefined}>
    {!flow.managed && data.products.length > 0 && <ul className={styles.list}>
      {data.products.map((product) => <li key={product.productId} className={styles.row}>
        <div><strong>{product.name || '이름 없는 상품'}</strong><span>{product.basicReady ? '기본 정보 준비됨' : '기본 정보 작성 중'} · 사진 {product.images.length}장</span></div>
        <LinkButton to={base + '/' + product.productId}>상품 이어서 준비</LinkButton>
      </li>)}
    </ul>}
    {state.message && <Notice tone="error" role="alert">{state.message}</Notice>}
    {!flow.managed && <GridButton variant="primary" disabled={action.disabled} onClick={create}>{action.label}</GridButton>}
  </ProductSurface>
}

function ProductBasic({ product, flow }) {
  const { store } = useOnboarding()
  const draft = store.productDraft(product.productId)
  const saveState = useExternal(draft)
  const [submitted, setSubmitted] = useState(false)
  const value = (field) => draft.value(field) ?? ''
  const price = value('price')
  const errors = {
    name: value('name').trim() ? '' : '상품명을 입력해 주세요.',
    material: value('material').trim() ? '' : '소재를 입력해 주세요.',
    price: isPositivePrice(price) && moneyPattern.test(price.replace(/^0+(?=\d)/, '')) ? '' : '0보다 큰 가격을 숫자로 입력해 주세요.',
  }
  const amount = isPositivePrice(price) ? Number(price) : 0
  async function submit(event) {
    event.preventDefault()
    const form = event.currentTarget
    const first = Object.keys(errors).find((key) => errors[key])
    if (first) { setSubmitted(true); form.elements.namedItem(first)?.focus(); return }
    // 이동 전에 입력을 서버에 저장한다. 저장하지 못하면 이 화면에 머물며 사유를 보인다.
    if (await draft.flush()) flow.go(flow.own + '/details/0')
  }
  const show = (key) => (submitted && errors[key]) || saveState.fieldErrors[key] || undefined
  const Form = flow.managed ? 'form' : GridForm
  const Field = flow.managed ? FormField : GridField
  return <Form onSubmit={submit} noValidate>
    <ProductSurface flow={flow} screen="writing" title={flow.managed ? '작품의 기본 정보를 적어볼까요?' : '이 브랜드의 어떤 작품을 소개할까요?'}
      use="상품의 이름·소재·가격을 알려주세요. 나머지는 필요할 때 덧붙일 수 있어요." label="상품 기본 정보"
      back={{ label: flow.managed ? '상품 상세로' : '이전으로', onClick: () => flow.go(flow.managed ? flow.own : base) }}
      next={{ type: 'submit', label: '다음으로', disabled: saveState.phase === 'saving' || saveState.phase === 'checking' }}>
      <Fields managed={flow.managed} stack="product">
      <Field name="name" label="상품 이름" placeholder="예: 칠보 팔찌" required value={value('name')} error={show('name')} onChange={(e) => draft.edit({ name: e.target.value })} />
      <Field name="material" label="소재" placeholder="예: 순동 칠보와 끈" required value={value('material')} error={show('material')} onChange={(e) => draft.edit({ material: e.target.value })} />
      <div className={styles.price}>
        <Field name="price" label="판매 가격 (원)" inputMode="numeric" placeholder="예: 38000" required value={price} error={show('price')}
          help="숫자만 적어주세요. 서버에 저장되는 기준 가격이며 실제 판매가로 등록되지는 않아요." onChange={(e) => draft.edit({ price: e.target.value.replace(/[^\d]/g, '') })} />
        <label className={storyStyles.hint} htmlFor="product-price-range">대략적인 가격 가늠하기</label>
        <input id="product-price-range" className={storyStyles.range} type="range" min="0" max="300000" step="1000" value={Math.min(300000, amount)}
          onChange={(e) => draft.edit({ price: e.target.value === '0' ? '' : e.target.value })} />
        <output className={styles.priceOutput} htmlFor="product-price-range" aria-live="polite">{amount ? amount.toLocaleString('ko-KR') + '원' : '가격을 정해 주세요'}</output>
      </div>
      </Fields>
      <SaveStatus draft={draft} format={formatProductValue} title="상품 정보" />
    </ProductSurface>
  </Form>
}

function ProductDetail({ product, step, flow }) {
  const { store } = useOnboarding()
  const draft = store.productDraft(product.productId)
  const saveState = useExternal(draft)
  const detail = productDetailSteps[step]
  const go = async (path) => { if (await draft.flush()) flow.go(path) }
  const next = () => go(flow.own + (step === 2 ? '/photos' : '/details/' + (step + 1)))
  const Field = flow.managed ? FormField : GridField
  return <ProductSurface flow={flow} step={step + 1} screen="writing" title={detail.title} use={detail.use} label={'상품 상세 ' + (step + 1) + ' / 3'}
    kind={detail.multiline ? 'textarea' : 'form'} skip={{ label: '이건 나중에 적을게요', onClick: next }}
    back={{ label: '이전으로', onClick: () => go(flow.own + (step ? '/details/' + (step - 1) : flow.managed ? '/edit' : '')) }}
    next={{ label: step === 2 ? '제품 사진으로' : '다음으로', onClick: next }}>
    <Fields managed={flow.managed}><Field label={detail.label} multiline={detail.multiline} placeholder={detail.placeholder} help="선택 사항이에요." error={saveState.fieldErrors[detail.name]}
      value={draft.value(detail.name) ?? ''} onChange={(e) => draft.edit({ [detail.name]: e.target.value })} /></Fields>
    <SaveStatus draft={draft} format={formatProductValue} title="상품 정보" />
  </ProductSurface>
}

const phaseText = { queued: '올릴 차례를 기다리고 있어요.', sending: '서버에 올리는 중…', saved: '서버에 저장했어요.', failed: '올리지 못했어요.', unknown: '결과를 확인하지 못했어요.' }

// 새로고침 전 결과 불명 기록: 서버 목록에 같은 이름·크기의 사진이 있으면 이미 저장됐을 수 있다고 알려준다(판단은 사용자가 목록을 보고 한다).
const onServer = (entry, images) => images.some((image) => image.originalFilename === entry.name && image.byteSize === String(entry.size))

function UploadList({ uploader, images }) {
  const entries = useExternal(uploader)
  if (!entries.length) return null
  return <ul className={styles.uploads} aria-label="사진 올리기 결과">
    {entries.map((entry) => <li key={entry.id} className={styles.uploadRow} data-phase={entry.phase}>
      <div>
        <strong>{entry.name}</strong>
        <span role={entry.phase === 'failed' || entry.phase === 'unknown' ? 'alert' : 'status'}>{phaseText[entry.phase]} {entry.message}</span>
        {entry.recovered && <span>{onServer(entry, images) ? '서버 사진 목록에 같은 이름·크기의 사진이 있어요. 이미 저장됐을 수 있어요.' : '서버 사진 목록에 같은 이름·크기의 사진은 아직 없어요.'}</span>}
      </div>
      {(entry.phase === 'failed' || entry.phase === 'unknown') && entry.retryable && <Button size="small" variant="secondary" onClick={() => uploader.retry(entry.id)}>
        {entry.phase === 'unknown' ? '같은 요청으로 다시 확인' : '다시 올리기'}
      </Button>}
      {(entry.phase === 'saved' || entry.phase === 'failed') && <Button size="small" variant="quiet" onClick={() => uploader.dismiss(entry.id)}>닫기</Button>}
      {entry.recovered && <Button size="small" variant="quiet" onClick={() => uploader.dismiss(entry.id)}>서버 목록을 확인했어요</Button>}
    </li>)}
  </ul>
}

function ProductPhotos({ product, flow }) {
  const { store } = useOnboarding()
  const uploader = store.photoUploader(product.productId)
  const entries = useExternal(uploader)
  const [selection, setSelection] = useState('')
  const [moving, setMoving] = useState(false)
  const [finishError, setFinishError] = useState('')
  const full = product.images.length >= maxPhotos
  const uploading = entries.some((entry) => entry.phase === 'queued' || entry.phase === 'sending')
  const unresolved = entries.some((entry) => entry.phase === 'unknown' || entry.phase === 'failed' && entry.retryable)

  function upload(event) {
    const files = event.target.files
    if (!files?.length) return
    setSelection(uploader.add(files).error ?? '')
    event.target.value = ''
  }

  async function finish() {
    setFinishError('')
    setMoving(true)
    const ok = await store.settle()
    setMoving(false)
    if (!ok) { setFinishError('상품 정보를 저장하거나 서버 상태를 확인하지 못했어요. 위 안내를 확인한 뒤 다시 눌러 주세요.'); return }
    const latest = store.product(product.productId)
    if (flow.managed) flow.go(latest?.basicReady ? flow.own : flow.own + '/edit', { productSaved: latest?.basicReady })
    else flow.go(latest?.basicReady ? getQuestionCheckpointPath('products') : flow.own)
  }

  return <ProductSurface flow={flow} step={4} screen="upload" title="지금 있는 제품 사진을 올려주세요." use="지금 가진 사진을 한 번에 올려주세요. 아직 없다면 다음으로 넘어가도 돼요." label="제품 사진 5 / 5" wide
    back={{ label: '이전으로', onClick: () => flow.go(flow.own + '/details/2') }}
    next={{ label: moving ? '저장을 확인하는 중…' : flow.managed ? '상품 정보 확인하기' : '디자인으로 이어가기', disabled: moving || uploading, onClick: finish }}>
    <label className={styles.upload}>
      {flow.managed && <span className={styles.uploadIcon}><WorkIcon kind="photo" /></span>}
      <strong>{product.images.length ? '사진 더 올리기' : '제품 사진 올리기'}</strong>
      <span>한 번에 최대 {photoLimits.perSelection}장 · 상품당 {maxPhotos}장 · JPG, PNG, WebP · 장당 5 MiB 이하</span>
      <input type="file" accept={photoLimits.types.join(',')} multiple onChange={upload} disabled={full} aria-label="제품 사진 파일 선택" />
    </label>
    {full && <Notice role="status">이 상품에는 사진을 {maxPhotos}장까지 올릴 수 있어요. 다른 사진으로 바꾸려면 사진을 열어 ‘이 사진 바꾸기’를 사용해 주세요.</Notice>}
    {selection && <Notice tone="error" role="alert">{selection}</Notice>}
    {(uploading || unresolved) && <Notice role="status">사진은 한 장씩 차례로 올려요. 새로고침하거나 창을 닫으면 아직 올리지 못한 파일은 다시 골라야 해요.</Notice>}
    <UploadList uploader={uploader} images={product.images} />
    <PhotoCards product={product} flow={flow} />
    <ContextDetails summary="사진을 더 찍는다면">정면·윗면·옆면·45도·디테일처럼 작품의 다른 면을 보여주면 좋아요. 지금 모두 준비할 필요는 없어요.</ContextDetails>
    {finishError && <Notice tone="error" role="alert">{finishError}</Notice>}
  </ProductSurface>
}

function PhotoCards({ product, flow }) {
  if (!product.images.length) return flow.managed ? <Notice>등록한 사진이 없어요.</Notice> : null
  return <ul className={styles.photos} aria-label="올린 제품 사진">
    {product.images.map((image) => <li key={image.productImageId} className={styles.photo}>
      <PhotoImage image={image} alt={cutLabel(image.cutCode) + ' 원본'} compact />
      <LinkButton to={flow.own + '/photos/' + image.productImageId} state={flow.state} variant="quiet" className={styles.photoLink}>
        <span className={styles.photoName}>{image.originalFilename}</span>
        <span className={styles.photoState}>{cutLabel(image.cutCode)} · {image.reviewApprovedAt ? '원본 검수 완료' : '검수 전'}{product.primaryImageId === image.productImageId ? ' · 대표 사진' : ''}</span>
      </LinkButton>
    </li>)}
  </ul>
}

function ProductSummary({ product, flow, saved, needsReview }) {
  const title = saved ? '상품 정보를 저장했어요.' : product.name || '이름 없는 작품'
  const rows = [
    ['상품 이름', product.name], ['소재', product.material], ['판매 가격', formatProductValue('price', product.price)],
    ['규격·크기', product.sizeDescription], ['제작 방식', product.productionMethod], ['상품 설명', product.description],
  ].map(([label, value]) => [label, value?.trim() || '미입력'])
  return <ProductSurface flow={flow} step={5} screen="complete" title={title}
    use={product.basicReady ? '저장한 상품 정보와 등록 사진을 확인해요.' : '이름·소재·가격을 입력해 상품을 준비해 주세요.'}
    back={{ label: '상품 목록으로', onClick: () => flow.leave(flow.base) }}
    next={{ label: '상품 정보 수정하기', onClick: () => flow.go(flow.own + '/edit') }}>
    {saved && <span className={styles.completeIcon}><WorkIcon kind="check" /></span>}
    <Summary rows={rows} />
    <div className={styles.photoHeader}>
      <h2>등록한 사진 {product.images.length}장</h2>
      {product.basicReady && <LinkButton to={flow.own + '/photos'} state={flow.state}>사진 등록하기</LinkButton>}
    </div>
    <PhotoCards product={product} flow={flow} />
    {needsReview && <Notice>상품 정리를 다시 확인하면 작업으로 돌아갈 수 있어요.</Notice>}
    {flow.state && <QuestionTools><Button variant="secondary" onClick={() => flow.leave(flow.state.returnTo)}>원래 작업으로 돌아가기</Button></QuestionTools>}
  </ProductSurface>
}

export default function ProductQuestionPage({ managedScreen }) {
  const { pathname, state } = useLocation()
  const { productId, part, photoId, view } = useParams()
  const navigate = useNavigate()
  const { data, complete, stale, store } = useOnboarding()
  const managed = Boolean(managedScreen)
  const scope = managed ? managementBase : base
  const questionPath = productId ? base + '/' + encodeURIComponent(productId) + (managedScreen === 'details' ? '/details/' + encodeURIComponent(part)
    : managedScreen === 'photos' ? '/photos' + (photoId ? '/' + encodeURIComponent(photoId) : '') : '') : base
  const location = parseQuestionLocation(managed ? questionPath : pathname)
  const product = location.productId ? data.products.find((row) => row.productId === location.productId) : null
  const returnTo = managed && state?.returnTo === '/work' ? state.returnTo : null
  const returnState = returnTo ? { returnTo } : undefined
  const own = scope + '/' + location.productId
  async function leave(to) {
    const latest = stale ? await store.refresh().catch(() => data) : data
    const products = latest.stageStatus.products
    if (!latest.status.complete && products.ready && products.checkpointStatus !== 'ACCEPTED') {
      navigate(getQuestionCheckpointPath('products'), { state: { productReturnTo: to } })
    } else navigate(to, { state: returnState })
  }
  const flow = { managed, base: scope, own, path: pathname, state: returnState, exit: returnTo || scope,
    go: (to, nextState) => navigate(to, { state: { ...returnState, ...nextState } }), leave }

  if (managed) {
    const target = resolveQuestionLocation(questionPath, '', data)
    if (target.to !== base && !target.to.startsWith(base + '/')) {
      return <Navigate to={target.to} replace state={{ questionNotice: target.notice }} />
    }
    if (product && (location.section === 'details' || location.section === 'photos') && !product.basicReady) {
      return <Navigate to={own + '/edit'} replace state={returnState} />
    }
    if (!target.missing && location.section === 'details' && target.to !== questionPath) {
      return <Navigate to={target.to.replace(base, scope)} replace state={returnState} />
    }
    if (product && managedScreen === 'summary') {
      return <ProductSummary product={product} flow={flow} saved={state?.productSaved && product.basicReady}
        needsReview={!complete && data.stageStatus.products.checkpointStatus !== 'ACCEPTED'} />
    }
  }

  if (!location.productId) return <ProductStart flow={flow} />
  if (!product) return <ProductSurface flow={flow} total={1} title="상품을 찾을 수 없어요." use="주소가 바뀌었거나 서버에 없는 상품이에요. 상품 목록에서 다시 골라주세요."
    next={{ label: '상품 목록으로', onClick: () => flow.go(scope) }} />
  if (location.section === 'details') return <ProductDetail key={product.productId + ':' + location.part} product={product} step={Number(location.part)} flow={flow} />
  if (location.section === 'photos' && location.part) {
    const photoView = (managed ? view : location.view)?.toLowerCase() || 'photo'
    return <ProductPhotoPage key={product.productId + ':' + location.part + ':' + photoView} product={product} photoId={location.part} view={photoView} flow={flow} />
  }
  if (location.section === 'photos') return <ProductPhotos key={product.productId} product={product} flow={flow} />
  return <ProductBasic key={product.productId} product={product} flow={flow} />
}
