import { useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { getQuestionCheckpointPath } from '../../app/navigation'
import { aboutAnswer, findProduct, isPositivePrice, productBasicReady } from '../../app/onboardingModel'
import { useOnboardingStage } from '../../app/onboardingState'
import { newId, storePhotoFiles } from '../../app/photoAssetStorage'
import { parseQuestionLocation } from '../../app/questionRoutes'
import { photoLimits, productCuts, productDetailSteps } from '../../app/questionContent'
import Button from '../../components/common/Button'
import FormField from '../../components/common/FormField'
import LinkButton from '../../components/common/LinkButton'
import PhotoImage from '../../components/questions/PhotoImage'
import { ContextDetails, Notice, QuestionNav, QuestionSurface, QuestionTools } from '../../components/questions/QuestionParts'
import ProductPhotoPage from './ProductPhotoPage'
import storyStyles from './StoryQuestionPage.module.css'
import styles from './ProductQuestionPage.module.css'

const base = '/questions/products'

export function MissingRecord({ title, description, to, label }) {
  return <QuestionSurface title={title} use={description}>
    <QuestionNav endOnly><LinkButton to={to} variant="primary">{label}</LinkButton></QuestionNav>
  </QuestionSurface>
}

function ProductStart({ products, onCreate }) {
  return <QuestionSurface title="어떤 작품을 먼저 소개할까요?" use="이름·소재·가격부터 정리해요. 사진은 나중에 올려도 됩니다." label="상품 시작">
    {products.length > 0 && <ul className={styles.list}>
      {products.map((p) => <li key={p.id} className={styles.row}>
        <div><strong>{p.name || '이름 없는 상품'}</strong><span>{productBasicReady(p) ? '기본 정보 준비됨' : '기본 정보 작성 중'} · 사진 {p.photos.filter((ph) => ph.assetId).length}장</span></div>
        <LinkButton to={base + '/' + p.id}>상품 이어서 준비</LinkButton>
      </li>)}
    </ul>}
    <QuestionTools><Button onClick={onCreate}>새 상품 준비하기</Button></QuestionTools>
  </QuestionSurface>
}

function ProductBasic({ product, setProduct }) {
  const navigate = useNavigate()
  const [submitted, setSubmitted] = useState(false)
  const errors = {
    name: product.name.trim() ? '' : '상품명을 입력해 주세요.',
    material: product.material.trim() ? '' : '소재를 입력해 주세요.',
    price: isPositivePrice(product.price) ? '' : '0보다 큰 가격을 숫자로 입력해 주세요.',
  }
  const price = isPositivePrice(product.price) ? Number(product.price) : 0
  function submit(event) {
    event.preventDefault()
    const first = Object.keys(errors).find((key) => errors[key])
    if (first) { setSubmitted(true); event.currentTarget.elements.namedItem(first)?.focus(); return }
    navigate(base + '/' + product.id + '/details/0')
  }
  const show = (key) => submitted && errors[key] ? errors[key] : undefined
  return <form onSubmit={submit} noValidate>
    <QuestionSurface title="이 브랜드의 어떤 작품을 소개할까요?" use="상품의 이름·소재·가격을 알려주세요. 나머지는 필요할 때 덧붙일 수 있어요." label="상품 기본 정보">
      <FormField name="name" label="상품 이름" placeholder="예: 칠보 팔찌" required value={product.name} error={show('name')} onChange={(e) => setProduct({ name: e.target.value })} />
      <FormField name="material" label="소재" placeholder="예: 순동 칠보와 끈" required value={product.material} error={show('material')} onChange={(e) => setProduct({ material: e.target.value })} />
      <div className={styles.price}>
        <FormField name="price" label="판매 가격 (원)" inputMode="numeric" placeholder="예: 38000" required value={product.price} error={show('price')}
          help="숫자만 적어주세요. 이 가격은 시연용 기록이며 실제 판매가로 등록되지 않아요." onChange={(e) => setProduct({ price: e.target.value.replace(/[^\d]/g, '') })} />
        <label className={storyStyles.hint} htmlFor="product-price-range">대략적인 가격 가늠하기</label>
        <input id="product-price-range" className={storyStyles.range} type="range" min="0" max="300000" step="1000" value={Math.min(300000, price)}
          onChange={(e) => setProduct({ price: e.target.value === '0' ? '' : e.target.value })} />
        <output className={styles.priceOutput} htmlFor="product-price-range" aria-live="polite">{price ? price.toLocaleString('ko-KR') + '원' : '가격을 정해 주세요'}</output>
      </div>
      <QuestionNav>
        <Button variant="secondary" onClick={() => navigate(base)}>이전으로</Button>
        <Button type="submit">다음으로</Button>
      </QuestionNav>
    </QuestionSurface>
  </form>
}

function ProductDetail({ product, step, setProduct }) {
  const navigate = useNavigate()
  const detail = productDetailSteps[step]
  const next = () => navigate(base + '/' + product.id + (step === 2 ? '/photos' : '/details/' + (step + 1)))
  return <QuestionSurface title={detail.title} use={detail.use} label={'상품 상세 ' + (step + 1) + ' / 3'}
    top={<Button variant="quiet" size="small" onClick={next}>이건 나중에 적을게요</Button>}>
    <FormField label={detail.label} multiline={detail.multiline} placeholder={detail.placeholder} help="선택 사항이에요." value={product[detail.name]} onChange={(e) => setProduct({ [detail.name]: e.target.value })} />
    <QuestionNav>
      <Button variant="secondary" onClick={() => navigate(base + '/' + product.id + (step ? '/details/' + (step - 1) : ''))}>이전으로</Button>
      <Button onClick={next}>{step === 2 ? '제품 사진으로' : '다음으로'}</Button>
    </QuestionNav>
  </QuestionSurface>
}

function ProductPhotos({ product, setProduct }) {
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState(null)
  const uploaded = product.photos.filter((ph) => ph.assetId)

  async function upload(event) {
    const files = event.target.files
    if (!files?.length) return
    setBusy(true)
    const { saved, problems } = await storePhotoFiles(files)
    event.target.value = ''
    if (saved.length) setProduct((p) => {
      const free = productCuts.filter((cut) => !p.photos.some((ph) => ph.cut === cut))
      const addedAt = new Date().toISOString()
      const photos = saved.map((asset, i) => ({ id: newId('photo'), ...asset, cut: free[i] || productCuts[(p.photos.length + i) % productCuts.length], prompt: '', checks: {}, candidates: [], selected: null, approved: false, addedAt }))
      return { ...p, photos: [...p.photos, ...photos] }
    })
    setMessage({ saved: saved.length, problems })
    setBusy(false)
  }

  function finish() {
    if (!productBasicReady(product)) { navigate(base + '/' + product.id); return }
    navigate(getQuestionCheckpointPath('products'))
  }

  return <QuestionSurface title="지금 있는 제품 사진을 올려주세요." use="지금 가진 사진을 한 번에 올려주세요. 아직 없다면 다음으로 넘어가도 돼요." label="제품 사진 5 / 5" wide>
    <label className={styles.upload}>
      <strong>{uploaded.length ? '사진 더 올리기' : '제품 사진 올리기'}</strong>
      <span>한 번에 최대 5장 · JPG, PNG, WebP · 장당 5MB · 원본은 이 브라우저에만 보관돼요</span>
      <input type="file" accept={photoLimits.types.join(',')} multiple onChange={upload} disabled={busy} />
    </label>
    {busy && <Notice role="status">사진을 이 브라우저에 보관하고 있어요.</Notice>}
    {message && <div role="status" className={styles.messages}>
      {message.saved > 0 && <Notice tone="status">{message.saved}장을 이 브라우저에 시연용으로 보관했어요.</Notice>}
      {message.problems.map((problem) => <Notice key={problem} tone="error">{problem}</Notice>)}
    </div>}
    {uploaded.length > 0 && <ul className={styles.photos} aria-label="올린 제품 사진">
      {uploaded.map((photo) => <li key={photo.id}>
        <button type="button" className={styles.photo} onClick={() => navigate(base + '/' + product.id + '/photos/' + photo.id)}>
          <PhotoImage assetId={photo.assetId} alt={photo.cut + ' 원본'} compact />
          <span className={styles.photoName}>{photo.filename || '제품 사진'}</span>
          <span className={styles.photoState}>{photo.cut} · {photo.approved ? '원본 검수 완료' : '검수 전'}</span>
        </button>
      </li>)}
    </ul>}
    <ContextDetails summary="사진을 더 찍는다면">정면·윗면·옆면·45도·디테일처럼 작품의 다른 면을 보여주면 좋아요. 지금 모두 준비할 필요는 없어요.</ContextDetails>
    <QuestionNav>
      <Button variant="secondary" onClick={() => navigate(base + '/' + product.id + '/details/2')}>이전으로</Button>
      <Button onClick={finish}>디자인으로 이어가기</Button>
    </QuestionNav>
  </QuestionSurface>
}

export default function ProductQuestionPage() {
  const { pathname } = useLocation()
  const navigate = useNavigate()
  const stage = useOnboardingStage('products')
  const location = parseQuestionLocation(pathname)
  const product = location.productId ? findProduct(stage.data, location.productId) : null
  const setProduct = (patch) => stage.update((s) => ({ ...s, items: s.items.map((p) => p.id === product.id ? (typeof patch === 'function' ? patch(p) : { ...p, ...patch }) : p) }))

  if (!location.productId) return <ProductStart products={stage.items} onCreate={() => {
    const id = newId('product')
    const name = aboutAnswer(stage.data, 'mainWorks').split(/[,\n]/)[0].trim()
    stage.update((s) => ({ ...s, items: [...s.items, { id, name, material: aboutAnswer(stage.data, 'materials').trim(), price: '', size: '', method: '', description: '', photos: [], createdAt: new Date().toISOString() }] }))
    navigate(base + '/' + id)
  }} />
  if (!product) return <MissingRecord title="상품을 찾을 수 없어요." description="주소가 바뀌었거나 이 브라우저에 없는 상품이에요. 상품 목록에서 다시 골라주세요." to={base} label="상품 목록으로" />
  if (location.section === 'details') return <ProductDetail key={location.part} product={product} step={Number(location.part)} setProduct={setProduct} />
  if (location.section === 'photos' && location.part) return <ProductPhotoPage product={product} photoId={location.part} view={location.view?.toLowerCase() || 'photo'} setProduct={setProduct} />
  if (location.section === 'photos') return <ProductPhotos product={product} setProduct={setProduct} />
  return <ProductBasic product={product} setProduct={setProduct} />
}
