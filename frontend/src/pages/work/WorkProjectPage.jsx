import { useEffect, useRef, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { findProduct, latestResult, productPhoto, workshopName } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { usePhotoUrl } from '../../app/photoAssetStorage'
import { formatPrice, formatSavedAt, lastPreparedStep, sameWorkFields, workFields, workStepError, workStepTotal } from '../../app/workDraftModel'
import { readWorkRecovery, writeWorkRecovery } from '../../app/workDraftRecovery'
import { useWorkDrafts, workStorageMessages } from '../../app/workDraftState'
import Button from '../../components/common/Button'
import Dialog from '../../components/questions/Dialog'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import WorkIcon from '../../components/work/WorkIcons'
import WorkStorageAlert from '../../components/work/WorkStorageAlert'
import focus from '../../components/work/WorkFocus.module.css'

// 첨부본 task-flows.js focusProjectView의 단계 문구. 이번에는 작가가 입력하는 준비 정보(0~3단계)까지 연결한다.
const stepCopy = [
  { title: '어떤 상품을 소개할까요?', description: '상품을 고르면 소재·가격·사진을 다시 입력하지 않아도 돼요.', next: '다음으로' },
  { title: '이 작업을 뭐라고 부를까요?', description: '나중에 작업 목록에서 쉽게 찾을 수 있는 이름이면 돼요.', next: '다음으로' },
  { title: '누구에게, 어떤 점을 전하고 싶나요?', description: '읽는 사람과 가장 알리고 싶은 특징을 짧게 알려주세요.', next: '구성 정하기' },
  { title: '이야기를 어떤 순서로 풀어볼까요?', description: '직접 적거나, 앞에서 알려주신 이야기로 제안을 받아보세요.', next: '본문 작성하기' },
]
const recoveryIssueMessages = {
  quota: '저장하지 않은 입력을 이 탭에 임시 보관하지 못했어요(브라우저 저장 공간 부족). 지금 저장하지 않으면 뒤로 가기·새로고침 때 입력이 사라질 수 있어요.',
  failed: '저장하지 않은 입력을 이 탭에 임시 보관하지 못했어요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 입력이 사라질 수 있어요.',
  unavailable: '이 탭의 임시 보관 공간을 열 수 없어 저장하지 않은 입력을 보관하지 못해요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 입력이 사라질 수 있어요.',
  unreadable: '이 탭에 임시 보관한 입력을 읽을 수 없어 채우지 않았어요. 지우기 전까지는 새 입력도 임시 보관하지 않아요.',
}

function Summary({ rows }) {
  return <dl className={focus.summary}>
    {rows.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || '아직 없어요'}</dd></div>)}
  </dl>
}

function More({ label, children }) {
  return <details className={focus.more}><summary>{label}</summary><div>{children}</div></details>
}

function TextField({ id, label, value, onChange, multiline = false, placeholder, error, errorId, inputRef }) {
  const Control = multiline ? 'textarea' : 'input'
  return <div className={focus.field}>
    <label htmlFor={id}>{label}</label>
    <Control ref={inputRef} id={id} className={multiline ? focus.textarea : focus.input} value={value} placeholder={placeholder}
      onChange={(event) => onChange(event.target.value)} aria-invalid={error ? true : undefined} aria-describedby={error ? errorId : undefined} />
  </div>
}

// 원본 designOptionArt: 상품 사진(검수한 원본 우선)이 있으면 사진, 없으면 작업 아이콘
function ProductOption({ product, pressed, onSelect }) {
  const { url } = usePhotoUrl(productPhoto(product)?.assetId || null)
  return <button type="button" className={focus.option} aria-pressed={pressed} onClick={onSelect}>
    <span className={focus.optionMain}>
      {url ? <span className={focus.productPhoto}><img src={url} alt="" /></span> : <span className={focus.optionIcon}><WorkIcon kind="work" /></span>}
      <span className={focus.optionCopy}>
        <strong>{product.name.trim() || '이름 없는 작품'}</strong>
        <small>{[product.material.trim(), formatPrice(product.price)].filter(Boolean).join(' · ')}</small>
      </span>
      <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
    </span>
  </button>
}

// 이 탭에 임시 보관한 미저장 입력을 읽어 화면의 시작 상태를 정한다.
// 같은 저장본(revision)에서 시작한 입력만 다시 채우고, 그 뒤 저장본이 바뀌었으면 자동으로 채우지 않고 '이전 입력'으로 둔다.
function bootFromRecovery(initial) {
  const savedFields = workFields(initial)
  const recovery = readWorkRecovery(initial.id)
  if (recovery.kind !== 'entry') return { form: savedFields, recovered: null, stale: null, issue: recovery.kind === 'none' ? null : recovery.kind }
  let { input, stale } = recovery
  if (input && input.baseRevision !== initial.revision) {
    if (!stale || input.at >= stale.at) stale = input
    input = null
  }
  if (input && sameWorkFields(input.fields, savedFields)) input = null
  if (stale && sameWorkFields(stale.fields, savedFields)) stale = null
  return { form: input ? input.fields : savedFields, recovered: input ? input.at : null, stale, issue: null }
}

function WorkEditor({ initial, stored, storeReady, store }) {
  const navigate = useNavigate()
  const { data } = useOnboarding()
  const [boot] = useState(() => bootFromRecovery(initial))
  // saved: 이 화면이 기준으로 삼는 마지막 성공 저장본. form: 화면의 입력(저장 전일 수 있음).
  const [saved, setSaved] = useState(initial)
  const [form, setForm] = useState(boot.form)
  const [step, setStep] = useState(initial.step)
  const [stepError, setStepError] = useState('')
  const [saveError, setSaveError] = useState(null)
  const [notice, setNotice] = useState(null)
  const [leaving, setLeaving] = useState(false)
  const [inflight, setInflight] = useState(null)
  const [recovered, setRecovered] = useState(boot.recovered)
  const [stale, setStale] = useState(boot.stale)
  const [recoveryIssue, setRecoveryIssue] = useState(boot.issue)
  // 비동기 저장이 끝난 뒤에도 최신 값을 쓰기 위한 사본(이벤트 처리에서만 읽고 쓴다)
  const savedRef = useRef(initial)
  const formRef = useRef(boot.form)
  const staleRef = useRef(boot.stale)
  const savingRef = useRef(false)
  const recoveryLock = useRef(boot.issue === 'unreadable')
  const fieldRef = useRef(null)

  const dirty = !sameWorkFields(form, saved)
  // 이 탭의 저장이 끝나기 직전(저장소 목록은 새 revision, 화면 기준은 아직 이전)에는 다른 탭 변경으로 보지 않는다.
  // 저장소를 읽을 수 없는 동안(차단)에는 목록이 비어 보여도 작업이 없어진 것으로 판단하지 않는다(저장 오류로 안내).
  const external = !storeReady ? null : !stored ? 'missing' : stored.revision !== saved.revision && !(inflight !== null && stored.revision === inflight + 1) ? 'changed' : null
  const conflict = saveError === 'conflict' || external === 'changed' ? 'changed' : saveError === 'missing' || external === 'missing' ? 'missing' : null
  const products = data.stages.products.items
  const product = form.productId ? findProduct(data, form.productId) : null
  const workshop = workshopName(data)
  const brandDocument = latestResult(data, 'brand-document')
  const savedAt = formatSavedAt(saved.updatedAt)
  const copy = stepCopy[step]
  const saving = inflight !== null

  // 저장하지 않은 변경이 있으면 새로고침·창 닫기 전에 브라우저 확인을 띄운다(탭을 닫으면 임시 보관 입력도 사라진다).
  useEffect(() => {
    if (!dirty) return undefined
    const warn = (event) => {
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [dirty])

  function applyForm(next) {
    formRef.current = next
    setForm(next)
  }

  function applyStale(next) {
    staleRef.current = next
    setStale(next)
  }

  // 화면의 입력이 기준 저장본과 다르면 이 탭에 임시 보관하고, 같으면 지운다. 실패는 화면에 알린다.
  function keepRecovery(nextForm = formRef.current, base = savedRef.current) {
    if (recoveryLock.current) return
    const input = sameWorkFields(nextForm, workFields(base)) ? null : { baseRevision: base.revision, fields: nextForm, at: new Date().toISOString() }
    setRecoveryIssue(writeWorkRecovery(base.id, { input, stale: staleRef.current }))
  }

  // 커밋이 끝났을 때만 화면의 기준 저장본을 바꾼다. 실패하면 입력·임시 보관·기존 저장본을 그대로 둔다.
  async function persist(changes) {
    if (savingRef.current) return null
    savingRef.current = true
    const base = savedRef.current
    setInflight(base.revision)
    const result = await store.save(base.id, base.revision, changes)
    savingRef.current = false
    setInflight(null)
    if (result.error) {
      setSaveError(result.error)
      setNotice(null)
      return null
    }
    savedRef.current = result.work
    setSaved(result.work)
    setSaveError(null)
    setRecovered(null)
    // 저장하는 동안 더 입력했다면 그 입력만 새 기준으로 다시 임시 보관한다.
    keepRecovery(formRef.current, result.work)
    return result.work
  }

  function setField(key, value) {
    const next = { ...formRef.current, [key]: value }
    applyForm(next)
    keepRecovery(next)
    setNotice(null)
    setStepError('')
  }

  async function saveNow() {
    if (await persist({ ...formRef.current, step })) setNotice('saved')
  }

  async function goNext() {
    if (step >= lastPreparedStep || savingRef.current) return
    const error = workStepError(step, form, product)
    if (error) {
      setStepError(error)
      fieldRef.current?.focus()
      return
    }
    if (!(await persist({ ...formRef.current, step: step + 1 }))) return
    setStep(step + 1)
    setStepError('')
    setNotice('saved')
  }

  async function goBack() {
    if (savingRef.current) return
    if (step === 0) return requestExit()
    if (!(await persist({ ...formRef.current, step: step - 1 }))) return
    setStep(step - 1)
    setStepError('')
    setNotice('saved')
  }

  function requestExit() {
    if (dirty) setLeaving(true)
    else navigate('/work')
  }

  async function saveAndExit() {
    if (await persist({ ...formRef.current, step })) navigate('/work')
    else setLeaving(false)
  }

  // 명시적으로 변경을 버리고 나갈 때만 이 작업의 임시 보관 입력을 지운다(보류 중인 이전 입력은 남긴다).
  function discardAndExit() {
    if (!recoveryLock.current) writeWorkRecovery(saved.id, { input: null, stale: staleRef.current })
    navigate('/work')
  }

  // 최신 저장본을 다시 읽는다. 화면에서 고친 내용은 버리지 않고 '이전 입력'으로 남겨 다시 적용하거나 버릴 수 있게 한다.
  function reload() {
    if (!stored) return
    if (dirty) applyStale({ baseRevision: savedRef.current.revision, fields: formRef.current, at: new Date().toISOString() })
    savedRef.current = stored
    setSaved(stored)
    applyForm(workFields(stored))
    setStep(stored.step)
    setSaveError(null)
    setStepError('')
    setRecovered(null)
    keepRecovery(workFields(stored), stored)
    setNotice('reloaded')
  }

  function discardRecovered() {
    applyForm(workFields(savedRef.current))
    setRecovered(null)
    keepRecovery(workFields(savedRef.current))
  }

  function applyStaleInput() {
    const previous = staleRef.current
    applyStale(null)
    applyForm(previous.fields)
    setRecovered(previous.at)
    keepRecovery(previous.fields)
    setStepError('')
    setNotice(null)
  }

  function discardStale() {
    applyStale(null)
    keepRecovery()
  }

  function clearUnreadableRecovery() {
    recoveryLock.current = false
    const error = writeWorkRecovery(saved.id, {})
    setRecoveryIssue(error)
    if (!error) keepRecovery()
  }

  const productLabel = (fields) => fields.productId ? findProduct(data, fields.productId)?.name.trim() || '상품 기록 없음' : '선택 안 함'

  let status
  let statusAction = null
  if (saving) status = '저장하는 중이에요'
  else if (conflict) status = '저장을 멈췄어요 · 화면의 입력은 그대로예요'
  else if (saveError) {
    status = '저장하지 못했어요 · 마지막 저장본은 ' + savedAt
    statusAction = <button type="button" className={focus.saveAction} onClick={saveNow}>다시 저장하기</button>
  } else if (dirty) {
    status = '저장하지 않은 변경이 있어요 · ' + (recoveryIssue ? '임시 보관도 하지 못했어요' : '이 탭에만 임시 보관 중이며 저장된 것은 아니에요')
    statusAction = <button type="button" className={focus.saveAction} onClick={saveNow}>지금 저장하기</button>
  } else if (notice === 'saved') status = '저장했어요 · ' + savedAt + ' · 이 브라우저에 시연용 저장'
  else if (notice === 'reloaded') status = '최신 저장본을 불러왔어요 · ' + savedAt
  else status = '마지막 저장 · ' + savedAt + ' · 이 브라우저에 시연용 저장'

  const alerts = <>
    {conflict === 'changed' && <div className={focus.alert} role="alert">
      <p>다른 탭에서 이 작업이 저장됐어요. 그 변경을 덮어쓰지 않도록 이 화면에서는 저장을 멈췄어요.{dirty && ' 최신 저장본을 불러와도 이 화면에서 고친 내용은 ‘이전 입력’으로 남아 다시 적용하거나 버릴 수 있어요.'}</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={reload} disabled={!stored}>최신 저장본 불러오기</button></div>
    </div>}
    {conflict === 'missing' && <div className={focus.alert} role="alert">
      <p>이 작업의 저장본을 이 브라우저에서 찾을 수 없어 저장을 멈췄어요. 화면의 입력은 그대로이니 필요한 내용은 복사해 두세요. 잘못된 주소로 새 작업을 만들지는 않아요.</p>
    </div>}
    {saveError && !conflict && (['unreadable', 'newer', 'unavailable'].includes(saveError)
      ? <WorkStorageAlert blocked={saveError} store={store} />
      : <div className={focus.alert} role="alert">
        <p>{workStorageMessages[saveError]} 화면의 입력과 마지막 저장본({savedAt})은 그대로예요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={saveNow}>다시 저장하기</button></div>
      </div>)}
    {recoveryIssue && <div className={focus.alert} role="alert">
      <p>{recoveryIssueMessages[recoveryIssue]}</p>
      {recoveryIssue === 'unreadable' && <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={clearUnreadableRecovery}>읽을 수 없는 임시 보관 입력 지우기</button></div>}
    </div>}
    {stale && <div className={focus.recovery} role="status">
      <p>이 탭에 임시 보관한 이전 입력이 있어요({formatSavedAt(stale.at)}). 그 뒤 최신 저장본이 바뀌어 자동으로 채우지 않았어요. 바꾸면 화면의 입력만 바뀌고, 저장해야 최신 저장본을 대신해요.</p>
      <Summary rows={[['작업 이름', stale.fields.title], ['사용할 상품', productLabel(stale.fields)], ['전하고 싶은 이야기', stale.fields.context], ['구성 방향', stale.fields.concept]]} />
      <div className={focus.alertActions}>
        <button type="button" className={focus.saveAction} onClick={applyStaleInput}>이전 입력으로 바꾸기</button>
        <button type="button" className={focus.saveAction} onClick={discardStale}>이전 입력 버리기</button>
      </div>
    </div>}
    {recovered && dirty && <div className={focus.recovery} role="status">
      <p>이 탭에 임시 보관한 미저장 입력({formatSavedAt(recovered)})을 다시 채웠어요. 아직 저장하지 않았어요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={discardRecovered}>복구한 입력 버리기</button></div>
    </div>}
    {stepError && <p id="work-step-error" className={focus.alert} role="alert">{stepError}</p>}
  </>

  let body
  if (step === 0) {
    body = <>
      {products.length
        ? <div className={focus.options} role="group" aria-label="소개할 상품 선택" aria-describedby={stepError ? 'work-step-error' : undefined}>
          {products.map((item) => <ProductOption key={item.id} product={item} pressed={form.productId === item.id} onSelect={() => setField('productId', item.id)} />)}
        </div>
        : <>
          <p className={focus.notice}>먼저 소개할 상품의 이름과 소재를 등록해 주세요.</p>
          <button type="button" className={focus.inlineButton} disabled aria-describedby="work-product-new-note">상품 등록하기</button>
          <p id="work-product-new-note" className={focus.actionNote}>상품 등록 화면은 아직 준비 중이에요.</p>
        </>}
      {form.productId && !product && <p className={focus.notice}>선택했던 상품을 문답 자료에서 찾을 수 없어요. 소개할 상품을 다시 골라 주세요.</p>}
      <More label="불러오는 브랜드 기준">
        <Summary rows={[['공방', workshop || '공방 이름 없음'], ['브랜드 버전', brandDocument ? 'v' + brandDocument.version : '확정본 없음']]} />
        <Button variant="quiet" disabled aria-describedby="work-product-fix-note">상품 정보 보완하기</Button>
        <p id="work-product-fix-note" className={focus.actionNote}>상품 정보 보완 화면은 아직 준비 중이에요.</p>
      </More>
    </>
  } else if (step === 1) {
    body = <>
      <TextField id="work-title" label="작업 이름" value={form.title} onChange={(value) => setField('title', value)} placeholder="예: 칠보 팔찌, 겨울 선물 소개" error={stepError} errorId="work-step-error" inputRef={fieldRef} />
      <Summary rows={[['결과물', saved.type], ['사용할 상품', product?.name.trim() || (form.productId ? '상품 기록 없음' : '브랜드 자료')]]} />
    </>
  } else if (step === 2) {
    body = <>
      <TextField id="work-context" label="전하고 싶은 이야기" multiline value={form.context} onChange={(value) => setField('context', value)} placeholder="예: 작은 선물을 찾는 분께 직접 구운 칠보의 색과 제작 과정을 소개하고 싶어요." error={stepError} errorId="work-step-error" inputRef={fieldRef} />
      <More label="입력한 자료 확인"><Summary rows={[['상품', product?.name.trim() || workshop], ['소재', product?.material.trim() || '상품 미연결']]} /></More>
    </>
  } else {
    body = <>
      <TextField id="work-concept" label="구성 방향" multiline value={form.concept} onChange={(value) => setField('concept', value)} placeholder="예: 소재의 특징 → 만드는 과정 → 선물로 쓰는 장면" error={stepError} errorId="work-step-error" inputRef={fieldRef} />
      <button type="button" className={focus.inlineButton} disabled aria-describedby="work-suggest-note">구성 제안 받기</button>
      <p id="work-suggest-note" className={focus.actionNote}>AI 구성 제안은 아직 연결하지 않았어요. 직접 적은 구성으로 저장할 수 있어요.</p>
      <p id="work-next-note" className={focus.notice}>본문 작성·검토·확정은 다음 단계에서 열려요. 지금까지 입력한 준비 정보는 ‘지금 저장하기’나 ‘나중에 이어하기’로 저장해 두세요.</p>
    </>
  }

  return <>
    <WorkFocusShell name={saved.type + ' 만들기'} step={step} total={workStepTotal} title={copy.title} description={copy.description}
      screen={step === 0 ? 'choices' : 'writing'} focusKey={saved.id + ':' + step} alert={alerts} onExit={requestExit}
      back={{ label: step ? '이전으로' : '목록으로', onClick: goBack, busy: saving }}
      next={{ label: copy.next, onClick: goNext, busy: saving, disabled: step >= lastPreparedStep, describedBy: step >= lastPreparedStep ? 'work-next-note' : undefined }}
      status={status} statusAction={statusAction}>
      {body}
    </WorkFocusShell>
    {leaving && <Dialog title="저장하지 않은 변경이 있어요" onClose={() => setLeaving(false)}
      actions={<>
        <Button variant="quiet" onClick={() => setLeaving(false)}>계속 작성하기</Button>
        <Button variant="secondary" onClick={discardAndExit}>저장하지 않고 나가기</Button>
        {!conflict && <Button onClick={saveAndExit} aria-busy={saving || undefined}>저장하고 나가기</Button>}
      </>}>
      <p>지금 나가면 이 화면에서 고친 내용은 저장되지 않고, 이 브라우저에 시연용으로 저장한 마지막 저장본({savedAt})이 남아요.</p>
    </Dialog>}
  </>
}

function MessageScreen({ title, description, children }) {
  const navigate = useNavigate()
  return <WorkFocusShell name="제작 작업" title={title} description={description} screen="summary" focusKey={title}
    back={{ label: '목록으로', onClick: () => navigate('/work') }} status="저장한 작업은 이 브라우저에 시연용으로 보관돼요.">
    {children}
  </WorkFocusShell>
}

// /work/projects/:projectId — 저장한 작업을 같은 ID로 다시 열고 고친다. 없는 ID로 새 작업을 만들지 않는다.
export default function WorkProjectPage() {
  const { projectId } = useParams()
  const { store, status, blocked, source, works } = useWorkDrafts()
  const stored = works.find(({ id }) => id === projectId) || null
  // 한 번 연 작업은 다른 탭에서 저장본이 사라져도 화면의 입력을 지우지 않도록 편집 화면을 유지한다.
  const [opened, setOpened] = useState(null)
  if (stored && opened?.id !== projectId) setOpened(stored)

  if (opened?.id === projectId) return <WorkEditor key={projectId} initial={opened} stored={stored} storeReady={status === 'ready'} store={store} />
  if (status === 'loading') return <MessageScreen title="작업을 불러오고 있어요." description="이 브라우저에 저장한 작업을 읽는 중이에요." />
  if (blocked) return <MessageScreen title="작업을 열 수 없어요." description="제작 작업 저장 기록을 읽지 못했어요.">
    <WorkStorageAlert blocked={blocked} source={source} store={store} />
  </MessageScreen>
  return <MessageScreen title="작업을 찾을 수 없어요." description="작업 목록에서 다시 선택해 주세요.">
    <p className={focus.notice}>이 주소의 작업이 이 브라우저에 저장돼 있지 않아요. 잘못된 주소로는 새 작업을 만들지 않아요.</p>
  </MessageScreen>
}
