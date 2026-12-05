import { useEffect, useRef, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { primaryProduct, productPhoto, workshopName } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { useServerPhoto } from '../../app/serverPhoto'
import { workProjectPath } from '../../app/navigation'
import { defaultWorkType, workTypes } from '../../app/workDraftModel'
import { useWorkStore } from '../../app/workDraftState'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import WorkIcon from '../../components/work/WorkIcons'
import { outcomeUnknown } from '../../services/api/client'
import focus from '../../components/work/WorkFocus.module.css'
import styles from './WorkNewPage.module.css'

// 첨부본 task-design.js designFormatArt의 결과물 미리보기. 예시 사진 대신 대표 상품 사진(없으면 빈 칸)을 쓴다.
function FormatArt({ type, image, brand, productName }) {
  const picture = image ? <img src={image} alt="" /> : <span className={styles.emptyImage} />
  const caption = workTypes.find(({ value }) => value === type)?.caption
  return <span className={[styles.art, styles['art-' + workTypes.findIndex(({ value }) => value === type)]].join(' ')} aria-hidden="true">
    {type === '상세페이지' && <span className={styles.paper}><span className={styles.paperEyebrow}>{brand}</span><strong>{productName || '작품 이야기'}</strong>{picture}<span className={styles.rule} /><span className={[styles.rule, styles.short].join(' ')} /></span>}
    {type === 'SNS 한 장' && <span className={styles.social}>{picture}<span>{productName || '작품 이야기'}</span></span>}
    {type === '웹 시안' && <span className={styles.window}>
      <span className={styles.browser}><i /><i /><i /></span>
      <span className={styles.webCopy}>{brand}<b>{productName || '브랜드의 이야기'}</b></span>
      <span className={styles.webImage}>{picture}</span>
    </span>}
    {type === '인쇄물' && <>
      <span className={[styles.card, styles.cardBack].join(' ')} />
      <span className={styles.card}><span>{brand}</span><small>{productName || '공방 소개 카드'}</small></span>
    </>}
    <span className={styles.caption}>{caption}</span>
  </span>
}

const pendingKey = 'ax-coaching-platform:server-work:create'

function readPending(storage) {
  try {
    const raw = storage.getItem(pendingKey)
    if (raw === null) return null
    const request = JSON.parse(raw)
    if (typeof request?.key === 'string' && workTypes.some(t => t.code === request.body?.workType)
      && typeof request.body.title === 'string' && (request.body.productId === null || typeof request.body.productId === 'string')) return request
  } catch { /* 손상된 요청을 새 작업으로 바꾸지 않는다. */ }
  return { invalid: true }
}

// /work/new — 원본 focusNewView. 화면을 여는 것만으로는 아무것도 저장하지 않고, '이 작업 시작하기'에서 처음 저장한다.
export default function WorkNewPage() {
  const navigate = useNavigate()
  const { data } = useOnboarding()
  const store = useWorkStore()
  const { storage } = store.session
  const [pending, setPending] = useState(() => readPending(storage))
  // 이미 보낸 생성 요청의 유형이 먼저이고, 없으면 제작 화면의 유형 카드가 준 ?type= 값(유형만 미리 고르며 저장하지 않는다)을 쓴다.
  const [search] = useSearchParams()
  const [type, setType] = useState(() => (workTypes.find(t => t.code === pending?.body?.workType)
    ?? workTypes.find(t => t.code === search.get('type')))?.value ?? defaultWorkType)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const creating = useRef(false)
  const mounted = useRef(false)
  useEffect(() => {
    mounted.current = true
    return () => { mounted.current = false }
  }, [])
  const product = primaryProduct(data)
  const specimenProduct = productPhoto(product) ? product : data.stages.products.items.find(item => productPhoto(item)) ?? product
  const photo = useServerPhoto(productPhoto(specimenProduct))
  const productName = specimenProduct?.name.trim()
  const brand = workshopName(data) || '나의 브랜드'

  async function start() {
    if (creating.current || pending?.invalid) return
    creating.current = true
    setBusy(true)
    setError('')
    try {
      const request = pending ?? { key: crypto.randomUUID(), body: {
        workType: workTypes.find(t => t.value === type).code,
        productId: product?.id ?? null,
        title: [product?.name.trim() || workshopName(data), type].filter(Boolean).join(' '),
      } }
      storage.setItem(pendingKey, JSON.stringify(request))
      setPending(request)
      const work = await store.create(request.body, request.key)
      if (!mounted.current) return
      storage.removeItem(pendingKey)
      navigate(workProjectPath(work.id), { replace: true })
    } catch (err) {
      if (!mounted.current) return
      if (!outcomeUnknown(err)) {
        storage.removeItem(pendingKey)
        setPending(null)
      }
      setError(err.message)
    } finally {
      creating.current = false
      if (mounted.current) setBusy(false)
    }
  }
  function exit() {
    if (!creating.current) navigate('/work')
  }
  const alert = (error || pending) && <div className={focus.alert} role="alert">
    <p>{error || (pending.invalid ? '이 탭의 생성 요청을 읽을 수 없어요. 모든 작업에서 생성 여부를 확인해 주세요.' : '저장 결과를 확인하고 있어요. 같은 요청으로 다시 확인할 수 있어요.')}</p>
    {!busy && !pending?.invalid && <button type="button" className={focus.saveAction} onClick={start}>다시 시도</button>}
  </div>

  return <WorkFocusShell name="새 작업" title="무엇을 만들고 싶나요?" description="결과물 하나를 고르면 필요한 질문만 차례로 안내할게요."
    screen="gallery" focusKey="new" alert={alert}
    onExit={exit} back={{ label: '목록으로', onClick: exit }}
    next={{ label: '이 작업 시작하기', onClick: start, disabled: busy || pending?.invalid, busy, describedBy: 'work-new-status' }}
    status={<span id="work-new-status">{busy ? '작업을 저장하고 있어요.' : '‘이 작업 시작하기’를 누르면 서버에 저장돼요.'}</span>}>
    {!photo.url && <div className={styles.photoNote}>
      <p role={photo.status === 'none' ? undefined : 'status'}>{photo.status === 'error' ? '견본에 쓸 상품 사진을 불러오지 못했어요.'
        : photo.status === 'loading' ? '견본에 쓸 상품 사진을 불러오고 있어요.' : '등록한 상품 사진이 없어 빈 사진 칸으로 보여드려요.'}</p>
      {photo.status === 'error' && <button type="button" className={focus.saveAction} onClick={photo.retry}>사진 다시 불러오기</button>}
    </div>}
    {photo.url && specimenProduct !== product && <p className={styles.photoNote}>견본 사진 · {productName || '이름 없는 상품'}</p>}
    <div className={[focus.options, styles.gallery].join(' ')} role="group" aria-label="만들 결과물 선택">
      {workTypes.map(({ code, value, label, note }) => <button key={value} type="button" className={[focus.option, styles.galleryOption].join(' ')} disabled={busy || !!pending} aria-pressed={type === value}
        onClick={() => { setType(value); setError(null) }}>
        <FormatArt type={value} image={photo.url} brand={brand} productName={productName} />
        <span className={[focus.optionMain, styles.galleryMain].join(' ')}>
          <span className={styles.galleryIcon}><WorkIcon kind={code} /></span>
          <span className={[focus.optionCopy, styles.galleryCopy].join(' ')}><strong>{label}</strong><small>{note}</small></span>
          <span className={[focus.radio, styles.galleryRadio].join(' ')} aria-hidden="true"><WorkIcon kind="check" /></span>
        </span>
      </button>)}
    </div>
  </WorkFocusShell>
}
