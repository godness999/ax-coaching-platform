import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { useExternal, useOnboarding, useOptionalExternal } from '../../app/onboardingState'
import { getQuestionCheckpointPath } from '../../app/navigation'
import { primaryProduct, productPhoto, workshopName } from '../../app/onboardingModel'
import { brandBenefits, brandFriendly, brandLayerNames, designBenefits, designFriendly, designLayerNames, storyQuestions } from '../../app/questionContent'
import { useServerPhoto } from '../../app/serverPhoto'
import Button from '../../components/common/Button'
import { GridToolButton } from '../../components/grid/GridParts'
import ChoiceJob from '../../components/questions/ChoiceJob'
import ChoiceStep from '../../components/questions/ChoiceStep'
import Dialog from '../../components/questions/Dialog'
import SaveStatus from '../../components/questions/SaveStatus'
import { Notice } from '../../components/questions/QuestionParts'
import styles from '../../components/questions/Question.module.css'

const object = (word) => {
  const code = word.charCodeAt(word.length - 1) - 0xac00
  return word + (code >= 0 && code <= 11171 && code % 28 ? '을' : '를')
}

const configs = {
  start: {
    title: '첫 브랜드 방향', label: '브랜드 초안 3안', kind: 'brand-drafts', base: '/questions/start', minLength: 1, auto: false,
    staleText: '앞의 답변이 바뀌었어요. 지금 후보는 이전 답변으로 준비한 것이에요. 고친 문장은 그대로 두었으니 필요하면 다시 준비해 주세요.',
  },
  brand: {
    title: '브랜드 정리', base: '/questions/brand', friendly: brandFriendly, names: brandLayerNames, benefits: brandBenefits, kind: 'brand-layer', minLength: 5, auto: true,
    confirm: (last) => last ? '브랜드 저장하고 상품으로' : '확정하고 다음 이야기', firstPrevious: '/questions/brand?intro=2',
    staleText: '앞의 답변이 바뀌었어요. 지금 후보는 이전 답변으로 준비한 것이에요. 고친 문장은 그대로 두었으니 필요하면 다시 준비해 주세요.',
  },
  design: {
    title: '디자인', base: '/questions/design', friendly: designFriendly, names: designLayerNames, benefits: designBenefits, kind: 'design', minLength: 1, auto: true,
    confirm: (last) => last ? '브랜드 준비 마치기' : '확정하고 다음 항목', firstPrevious: getQuestionCheckpointPath('products'),
    staleText: '공방 이름이 바뀌었어요. 지금 후보는 이전 이름으로 준비한 것이에요. 고친 문장은 그대로 두었으니 필요하면 다시 준비해 주세요.',
  },
}

function selectionMessage(result) {
  if (result.reason === 'save') return '고친 문장을 먼저 저장하지 못해 방향을 바꾸지 않았어요. 아래 저장 안내를 확인해 주세요.'
  if (result.reason === 'conflict') {
    const lead = result.error?.error?.code === 'CANDIDATE_NOT_CURRENT' ? '후보가 새로 바뀌어 고른 방향을 저장하지 않았어요.' : '다른 곳에서 이 항목이 먼저 바뀌어 고른 방향을 저장하지 않았어요.'
    return lead + (result.latestUnavailable ? ' 최신 상태도 불러오지 못했어요. 연결을 확인해 주세요.' : ' 최신 상태를 불러왔으니 다시 골라주세요.')
  }
  if (result.reason === 'rejected') return [result.error.message, ...result.error.error.fieldErrors.map((f) => f.message)].filter(Boolean).join(' ')
  if (result.reason === 'missing') return '고른 방향이 지금 후보에 없어요. 화면의 후보에서 다시 골라주세요.'
  if (result.reason === 'unknown') return '선택이 저장됐는지 확인하지 못했어요. 연결을 확인한 뒤 다시 골라주세요.'
  return '고른 방향을 저장하지 못했어요. 다시 골라주세요.'
}

function approvalMessage(result) {
  if (result.reason === 'save') return '고친 문장을 먼저 저장하지 못해 확정하지 않았어요. 아래 저장 안내를 확인해 주세요.'
  if (result.reason === 'job') return '새 후보를 준비하는 중이라 확정하지 않았어요. 준비가 끝난 뒤 다시 확정해 주세요.'
  if (result.reason === 'missing') return '고른 방향이 지금 후보에 없어요. 화면의 후보에서 다시 골라주세요.'
  if (result.reason === 'changed') return '저장하는 사이 다른 곳에서 후보나 선택이 바뀌어 확정하지 않았어요. 최신 상태를 확인하고 다시 확정해 주세요.'
  if (result.reason === 'conflict') {
    return '다른 곳에서 이 항목이 먼저 바뀌어 확정하지 않았어요.' + (result.latestUnavailable ? ' 최신 상태도 불러오지 못했어요. 연결을 확인해 주세요.' : ' 최신 상태를 불러왔으니 내용을 확인하고 다시 확정해 주세요.')
  }
  if (result.reason === 'rejected') {
    const code = result.error.error?.code
    const lead = code === 'PREREQUISITE_NOT_READY' ? '앞 단계를 먼저 마쳐야 확정할 수 있어요.' : code === 'CHOICE_NOT_SELECTED' ? '서버에 고른 방향이 없어 확정하지 않았어요. 방향을 다시 골라주세요.' : '확정하지 못했어요.'
    return [lead, result.error.message, ...result.error.error.fieldErrors.map((f) => f.message)].filter(Boolean).join(' ')
  }
  if (result.reason === 'unknown') return '확정이 저장됐는지 확인하지 못했어요. 연결을 확인한 뒤 다시 확정해 주세요. 문장은 그대로예요.'
  return '확정하지 못했어요. 문장은 그대로예요. 다시 확정해 주세요.'
}

// 후보 카드의 표시: 저장하지 않은 문장(임시 보관·충돌·이전 입력 포함)과 서버에 저장된 고친 문장을 구분한다.
function DraftMark({ draft, candidate }) {
  const state = useExternal(draft)
  if (Object.keys(state.draft).length || state.previous || ['conflict', 'failed', 'invalid'].includes(state.phase)) return <span className={styles.choiceEdited}>저장하지 않은 문장이 있어요</span>
  if (candidate.editedText !== null) return <span className={styles.choiceEdited}>직접 고친 문장이 있어요</span>
  return null
}

// 지금 고른 방향이 아닌 후보에 저장하지 못한 문장이 남았을 때(예: 다른 탭이 선택을 바꿈). 그 방향을 다시 고르면 비교·저장할 수 있다.
function OtherUnsaved({ draft, number }) {
  const state = useExternal(draft)
  if (!Object.keys(state.draft).length && !['conflict', 'failed', 'invalid'].includes(state.phase)) return null
  return <Notice tone="attention" role="status">방향 {number}에 저장하지 않은 문장이 있어요. 그 방향을 다시 고르면 최신 저장본과 비교해 저장하거나 버릴 수 있어요.</Notice>
}

// 이전 후보 묶음에서 저장하지 못한 문장. 새 후보에 자동으로 옮기지 않고, 읽어 보거나 버릴 수 있게만 둔다.
function OrphanEdits({ sync }) {
  const orphans = sync.orphans()
  if (!orphans.length) return null
  return <div className={styles.context} role="status">
    <p>이전 후보에서 저장하지 못한 문장이 이 탭에 남아 있어요. 새 후보에는 자동으로 옮기지 않았어요. 필요하면 복사해 새 후보의 문장에 붙여 넣어 주세요.</p>
    {orphans.map(({ key, texts, unreadable }) => <div key={key}>
      {unreadable ? <p>읽을 수 없는 보관 입력이에요.</p> : texts.map((text, i) => <p key={i} style={{ whiteSpace: 'pre-wrap' }}>{text || '(비어 있음)'}</p>)}
      <Button variant="quiet" size="small" onClick={() => sync.discardOrphan(key)}>이 보관 문장 버리기</Button>
    </div>)}
  </div>
}

export default function ChoiceItemsPage({ stageId }) {
  const config = configs[stageId]
  const direction = stageId === 'start'
  const { store, data } = useOnboarding()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [outlineOpen, setOutlineOpen] = useState(false)
  const [outlineMessage, setOutlineMessage] = useState('')
  const [moveError, setMoveError] = useState('')
  const [moving, setMoving] = useState(false)
  const [afterConfirm, setAfterConfirm] = useState(null)
  const clicks = useRef(0)
  const items = direction ? [data.stages.start.direction] : data.stages[stageId].items
  const index = direction ? 0 : Number(params.get('item') || 0)
  const item = items[index]
  const view = params.get('view')
  const phase = view === 'choose' || view === 'review' ? view : 'prepare'
  const representativeProduct = item.itemKey === 'DESIGN_FORMAT' ? primaryProduct(data) : null
  const formatProduct = representativeProduct && (productPhoto(representativeProduct)
    ? representativeProduct : data.products.find(productPhoto) || representativeProduct)
  // 비교 후보와 확인 화면이 한 요청으로 받은 사진을 공유한다.
  const image = phase === 'prepare' ? null : productPhoto(formatProduct)
  const formatPhoto = useServerPhoto(image)
  const designItems = data.stages.design.items
  const designContext = stageId === 'design' ? {
    name: workshopName(data) || '작가의 공방',
    product: formatProduct,
    photo: { ...formatPhoto, alt: image?.altText },
    palette: designItems[0].approved ? designItems[0].candidates[designItems[0].selected] : null,
    typeface: designItems[1].approved ? designItems[1].candidates[designItems[1].selected] : null,
  } : undefined
  const sync = store.choice(item.itemKey)
  const state = useExternal(sync)
  const at = (v) => config.base + (direction ? (v ? '?view=' + v : '?q=4&pane=summary') : '?item=' + index + (v ? '&view=' + v : ''))

  // 처음 들어온 항목(후보 없음)은 세 방향 준비를 바로 요청한다. 이 탭에서 한 번만이며 중단·실패 뒤에는 다시 자동으로 하지 않는다.
  useEffect(() => {
    if (config.auto && phase === 'prepare') sync.generate({ auto: true })
  }, [config.auto, phase, sync])
  const choosePath = at('choose')
  const toChoose = useCallback(() => navigate(choosePath, { replace: phase === 'prepare' }), [navigate, choosePath, phase])

  const friendly = direction ? config.title : config.friendly[index]
  const last = index === items.length - 1
  const selected = item.selectedCandidateId
  const selectedDraft = selected ? sync.draftFor(selected) : null
  const draftState = useOptionalExternal(selectedDraft)
  const busy = moving || state.selecting > 0 || state.approving

  // 고른 후보의 입력을 저장한 뒤 이동한다(저장하지 못하면 이동하지 않음).
  async function moveTo(target) {
    setMoveError('')
    setMoving(true)
    const ok = await sync.flushSelected()
    setMoving(false)
    if (ok) navigate(target)
    else setMoveError('고친 문장을 저장하지 못해 이동하지 않았어요. 아래 저장 안내를 확인해 주세요.')
  }

  async function select(candidateId) {
    setMoveError('')
    sync.clearNotice()
    const click = ++clicks.current
    const result = await sync.select(candidateId)
    if (click !== clicks.current) return
    if (result.ok) navigate(at('review'))
    else setMoveError(selectionMessage(result))
  }

  // 서버가 확정을 받은 뒤: D-ON-01을 다시 읽은 최신 자료로 다음 위치를 정한다(결과 버전 안내는 서버가 기록한 것만).
  function afterApproved(results) {
    const latest = store.getSnapshot().data
    const open = direction ? -1 : latest.stages[stageId].items.findIndex((current) => !current.approved)
    const target = direction || open < 0 ? getQuestionCheckpointPath(stageId) : config.base + '?item=' + open
    const recorded = (results ?? []).map((result) => '‘' + result.title + '’ 버전 ' + result.version + '이 기록됐어요.')
    navigate(target, { state: recorded.length ? { questionNotice: recorded.join(' ') } : undefined })
  }

  async function confirm() {
    setMoveError('')
    sync.clearNotice()
    setMoving(true)
    const result = await sync.approve()
    setMoving(false)
    if (!result.ok) { setMoveError(approvalMessage(result)); return }
    if (!result.synced) { setAfterConfirm(result); return }
    afterApproved(result.results)
  }

  // 확정은 저장됐지만 진행 상태를 읽지 못했을 때: 확정을 다시 보내지 않고 상태만 다시 읽는다.
  async function recheck() {
    setMoving(true)
    try {
      await store.refresh()
      const result = afterConfirm
      setAfterConfirm(null)
      afterApproved(result.results)
    } catch {
      setMoveError('진행 상태를 아직 확인하지 못했어요. 연결을 확인한 뒤 다시 확인해 주세요.')
    } finally {
      setMoving(false)
    }
  }

  function previous() {
    if (direction) return moveTo(phase === 'review' ? at('choose') : config.base + '?q=4&pane=summary')
    return moveTo(index === 0 ? config.firstPrevious : config.base + '?item=' + (index - 1))
  }

  const reachable = (i) => items.slice(0, i).every((current) => current.approved)
  const top = direction ? null : <>
    {stageId === 'brand' && <GridToolButton onClick={() => moveTo('/questions/brand?intro=0')}>안내 다시 보기</GridToolButton>}
    <GridToolButton onClick={() => { setOutlineMessage(''); setOutlineOpen(true) }} aria-haspopup="dialog">
      <span className="sr-only">{config.title} </span>{index + 1} / {items.length} · 전체 항목 보기
    </GridToolButton>
  </>

  let evidence = ''
  if (direction) {
    evidence = data.storyAnswers.map((answer, i) => `${storyQuestions[i].summaryLabel}: ${answer.skipped ? '나중에 답하기로 남겨뒀어요.'
      : answer.valid ? [answer.answerText, answer.detailText].filter(Boolean).join('\n').trim() : '아직 적지 않으셨어요.'}`).join('\n')
  } else if (stageId === 'brand') {
    evidence = item.candidates.find((c) => c.evidenceText)?.evidenceText ?? ''
  } else if (data.choiceItems[7].approved) {
    evidence = '눈에 보이는 인상: ' + data.choiceItems[7].text
  }
  const copy = direction
    ? { choose: '작가님의 이야기를 세 방향으로 정리했어요.', review: '이 이야기가 작가님답게 느껴지나요?', use: phase === 'choose' ? '한 방향을 골라 뒤의 브랜드 기준으로 이어갈게요.' : '고른 방향을 브랜드의 첫 기준으로 쓸게요.', regenerate: '세 방향 다시 준비' }
    : { prepare: object(friendly) + ' 준비하고 있어요.', choose: friendly + '에 어울리는 방향을 골라볼까요?', review: object(friendly) + ' 이렇게 정할까요?', use: config.benefits[index] }
  const hasEdits = item.candidates.some((c) => c.editedText !== null || sync.draftFor(c.choiceCandidateId)?.hasUnsaved())
  const status = <>
    {state.notice && <Notice tone="status" role="status">{state.notice}</Notice>}
    {state.message && <Notice tone="error" role="alert">{state.message}</Notice>}
    {moveError && <Notice tone="error" role="alert">{moveError}</Notice>}
    {afterConfirm && <Notice tone="attention" role="alert">
      <span>확정은 서버에 저장됐지만 진행 상태를 다시 읽지 못했어요. 확정을 다시 보내지 않고 상태만 다시 확인해요.</span>{' '}
      <Button variant="secondary" size="small" disabled={busy} onClick={recheck}>진행 상태 다시 확인하기</Button>
    </Notice>}
    {phase === 'review' && selectedDraft && <SaveStatus draft={selectedDraft} format={(field, value) => value ?? '(고친 문장 없음, 원래 문장 사용)'} />}
    {phase === 'review' && item.candidates.filter((c) => c.choiceCandidateId !== selected).map((c) =>
      <OtherUnsaved key={c.choiceCandidateId} draft={sync.draftFor(c.choiceCandidateId)} number={c.candidateNo + 1} />)}
    <OrphanEdits sync={sync} />
  </>

  return <>
    <ChoiceStep key={item.itemKey + '-' + phase} item={item} phase={phase} top={top} copy={copy}
      evidence={evidence} evidenceSummary={direction ? '앞에서 적은 이야기 보기' : undefined}
      stale={item.candidatesStale ? config.staleText : ''} designContext={designContext} minLength={config.minLength}
      chooseHint={direction ? (data.storyAnswers.every((a) => a.skipped || !a.valid) ? '앞의 답을 모두 건너뛰어 사실을 담지 않은 표현 방향만 준비했어요.' : '한 방향을 골라주세요.') : undefined}
      textOf={sync.textOf} mark={(candidate) => <DraftMark draft={sync.draftFor(candidate.choiceCandidateId)} candidate={candidate} />}
      hasEdits={hasEdits} busy={busy} status={status} editError={draftState?.fieldErrors.editedText}
      onSelect={select}
      onEdit={(value) => sync.edit(selected, value)}
      onRegenerate={() => { setMoveError(''); sync.generate() }}
      onChoose={() => moveTo(at('choose'))}
      onPrevious={previous}
      onConfirm={afterConfirm ? undefined : confirm}
      confirmLabel={direction ? '이 방향으로 이어갈게요' : config.confirm(last)} confirmNote="진행 상태를 확인한 뒤 이어갈 수 있어요."
    />
    <ChoiceJob sync={sync} label={direction ? config.label : config.title + ' ' + friendly + ' 제안'} kind={config.kind} onApplied={toChoose} />
    {outlineOpen && <Dialog title={config.title + ' 항목'} onClose={() => setOutlineOpen(false)}>
      <ol className={styles.outline}>
        {config.friendly.map((name, i) => <li key={name}>
          <Button variant={i === index ? 'secondary' : 'quiet'} aria-current={i === index ? 'step' : undefined} onClick={() => {
            if (!reachable(i)) { setOutlineMessage('앞의 항목부터 확정해 주세요.'); return }
            setOutlineOpen(false)
            moveTo(config.base + '?item=' + i)
          }}>
            <span className={styles.outlineIndex} aria-hidden="true">{items[i].approved ? '✓' : i + 1}</span>
            <span>{name}<span className="sr-only">{items[i].approved ? ' (확정)' : reachable(i) ? '' : ' (앞 항목 확정 후 열림)'}</span></span>
          </Button>
        </li>)}
      </ol>
      {outlineMessage && <Notice tone="attention" role="alert">{outlineMessage}</Notice>}
    </Dialog>}
  </>
}
