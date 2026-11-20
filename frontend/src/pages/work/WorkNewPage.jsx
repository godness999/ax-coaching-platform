import { useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { primaryProduct, productPhoto, workshopName } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { usePhotoUrl } from '../../app/photoAssetStorage'
import { workProjectPath } from '../../app/navigation'
import { createWorkDraft, createWorkId, defaultWorkType, workTypes } from '../../app/workDraftModel'
import { useWorkDrafts, workStorageMessages } from '../../app/workDraftState'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import WorkIcon from '../../components/work/WorkIcons'
import WorkStorageAlert from '../../components/work/WorkStorageAlert'
import focus from '../../components/work/WorkFocus.module.css'
import styles from './WorkNewPage.module.css'

// 첨부본 task-design.js designFormatArt의 결과물 미리보기. 예시 사진 대신 대표 상품 사진(없으면 빈 칸)을 쓴다.
function FormatArt({ type, image, brand }) {
  const picture = image ? <img src={image} alt="" /> : <span className={styles.emptyImage} />
  const caption = workTypes.find(({ value }) => value === type)?.caption
  return <span className={[styles.art, styles['art-' + workTypes.findIndex(({ value }) => value === type)]].join(' ')} aria-hidden="true">
    {type === '상세페이지' && <span className={styles.paper}><span className={styles.paperEyebrow}>작품 이야기</span>{picture}<span className={styles.rule} /><span className={[styles.rule, styles.short].join(' ')} /></span>}
    {type === 'SNS 한 장' && <span className={styles.social}>{picture}<span>작은 색, 깊은 이야기.</span></span>}
    {type === '웹 시안' && <span className={styles.window}>
      <span className={styles.browser}><i /><i /><i /></span>
      <span className={styles.webCopy}>{brand}<b>손끝에서 시작된<br />브랜드의 이야기</b></span>
      <span className={styles.webImage}>{picture}</span>
    </span>}
    {type === '인쇄물' && <>
      <span className={[styles.card, styles.cardBack].join(' ')} />
      <span className={styles.card}><span>{brand}</span><small>오래 곁에 두는 작은 작품</small></span>
    </>}
    <span className={styles.caption}>{caption}</span>
  </span>
}

// /work/new — 원본 focusNewView. 화면을 여는 것만으로는 아무것도 저장하지 않고, '이 작업 시작하기'에서 처음 저장한다.
export default function WorkNewPage() {
  const navigate = useNavigate()
  const { data } = useOnboarding()
  const { store, status, blocked, source } = useWorkDrafts()
  const loading = status === 'loading'
  const [type, setType] = useState(defaultWorkType)
  const [error, setError] = useState(null)
  const [busy, setBusy] = useState(false)
  // 최초 저장 요청(ID·생성 시각 포함). 같은 선택으로 다시 시도하면 같은 요청을 보내 중복 작업이 생기지 않고,
  // 선택이 바뀌면 새 ID로 만든다. 화면을 다시 열면(새로 마운트) 새 요청이 된다.
  const pending = useRef(null)
  const creating = useRef(false)
  const product = primaryProduct(data)
  const { url } = usePhotoUrl(productPhoto(product)?.assetId || null)
  const brand = workshopName(data) || '나의 브랜드'

  async function start() {
    if (blocked || loading || creating.current) return
    const workshop = workshopName(data)
    const basis = createWorkDraft({ id: '', type, product, workshop })
    const same = pending.current && ['type', 'productId', 'title'].every((key) => pending.current[key] === basis[key])
    if (!same) pending.current = createWorkDraft({ id: createWorkId(), type, product, workshop })
    creating.current = true
    setBusy(true)
    setError(null)
    const result = await store.create(pending.current)
    creating.current = false
    setBusy(false)
    if (result.error) {
      if (result.error === 'id-taken') pending.current = null
      setError(result.error)
      return
    }
    // 처음 저장한 뒤에는 이 화면을 기록에서 바꿔, 뒤로 가기로 같은 새 작업 화면에 돌아오지 않게 한다.
    navigate(workProjectPath(result.work.id), { replace: true })
  }

  const alert = blocked
    ? <WorkStorageAlert blocked={blocked} source={source} store={store} />
    : error && <div className={focus.alert} role="alert">
      <p>{workStorageMessages[error]} 고른 결과물은 그대로예요. 다시 시도해 주세요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={start}>다시 시도</button></div>
    </div>

  return <WorkFocusShell name="새 작업" title="무엇을 만들고 싶나요?" description="결과물 하나를 고르면 필요한 질문만 차례로 안내할게요."
    screen="gallery" focusKey="new" alert={alert}
    back={{ label: '목록으로', onClick: () => navigate('/work') }}
    next={{ label: '이 작업 시작하기', onClick: start, disabled: !!blocked || loading, busy, describedBy: 'work-new-status' }}
    status={<span id="work-new-status">{blocked ? '제작 작업 저장소를 쓸 수 없어 시작할 수 없어요.' : loading ? '저장한 작업을 확인하고 있어요.' : busy ? '작업을 저장하고 있어요.' : '‘이 작업 시작하기’를 누르면 이 브라우저에 시연용으로 저장돼요.'}</span>}>
    <div className={[focus.options, styles.gallery].join(' ')} role="group" aria-label="만들 결과물 선택">
      {workTypes.map(({ value, label, note }) => <button key={value} type="button" className={[focus.option, styles.galleryOption].join(' ')} aria-pressed={type === value}
        onClick={() => { setType(value); setError(null) }}>
        <FormatArt type={value} image={url} brand={brand} />
        <span className={[focus.optionMain, styles.galleryMain].join(' ')}>
          <span className={focus.optionCopy}><strong>{label}</strong><small>{note}</small></span>
          <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
        </span>
      </button>)}
    </div>
  </WorkFocusShell>
}
