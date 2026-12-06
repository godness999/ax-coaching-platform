import { useEffect, useRef, useState } from 'react'
import { useLocation, useNavigate } from 'react-router-dom'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { questionCompletePath, questionStages } from '../../app/navigation'
import { checkpointMeta } from '../../app/questionContent'
import Button from '../../components/common/Button'
import { GridButton } from '../../components/grid/GridParts'
import StatusBadge from '../../components/common/StatusBadge'
import { Notice, QuestionSurface } from '../../components/questions/QuestionParts'
import styles from '../../components/questions/Question.module.css'

function backPathFor(stageId, data) {
  if (stageId === 'about') return '/questions/about?step=6'
  if (stageId === 'products') {
    return data.primaryProductId ? '/questions/products/' + data.primaryProductId + '/photos' : '/questions/products'
  }
  if (stageId === 'brand') return '/questions/brand?item=6&view=review'
  if (stageId === 'design') return '/questions/design?item=4&view=review'
  return '/questions/start?view=review'
}

// 서버가 입력으로 만든 정리(D-CP-01)를 읽기 전용으로 보여주고, 사용자가 읽은 그 정리를 확인한다(D-CP-02).
// 원답 수정은 이전 단계에서 한다. 오래된 정리(STALE·NEEDS_RECHECK)와 아직 없는 정리는 내용을 보여주지 않고 새로 만든다.
export default function CheckpointPage({ stageId }) {
  const { store } = useOnboarding()
  const navigate = useNavigate()
  const { state: routeState } = useLocation()
  const stageKey = stageId.toUpperCase()
  const sync = store.checkpoint(stageKey)
  const state = useExternal(sync)
  const started = useRef(false)
  const [moving, setMoving] = useState(false)
  const meta = checkpointMeta[stageId]
  const checkpoint = sync.current()
  const data = store.getSnapshot().data
  const backPath = backPathFor(stageId, data)
  const index = questionStages.findIndex(({ id }) => id === stageId)
  const nextPath = questionStages[index + 1]?.path || questionCompletePath
  const busy = ['preparing', 'building', 'accepting'].includes(state.phase) || moving
  const readable = (checkpoint.status === 'READY' || checkpoint.status === 'ACCEPTED') && Array.isArray(checkpoint.sections)
  const accepted = checkpoint.status === 'ACCEPTED'

  // 진입할 때 한 번: 입력 저장 → 서버 상태 확인 → 필요할 때만 정리 만들기. 같은 진입에서 자동으로 다시 만들지 않는다.
  useEffect(() => {
    if (started.current) return
    started.current = true
    sync.prepare()
  }, [sync])

  const notice = (result) => result?.title ? '‘' + result.title + '’ 버전 ' + result.version + '이 기록됐어요.' : undefined
  const returnTo = stageId === 'products' && ['/assets/products', '/work'].includes(routeState?.productReturnTo) ? routeState.productReturnTo : null
  const go = (result) => {
    if (returnTo && store.getSnapshot().complete) navigate(returnTo)
    else navigate(nextPath, { state: result?.title ? { questionNotice: notice(result) } : undefined })
  }

  async function accept() {
    if (accepted) { go(null); return }
    setMoving(true)
    const result = await sync.accept()
    setMoving(false)
    if (result.ok && result.synced) go(result.result)
  }

  // 확인은 저장됐지만 서버 상태를 읽지 못했을 때: 확인을 다시 보내지 않고 상태만 다시 읽는다.
  async function recheck() {
    setMoving(true)
    const ok = await sync.recheck()
    setMoving(false)
    if (ok && sync.current().status === 'ACCEPTED') go(state.accepted)
  }

  const retryBuild = () => sync.prepare({ force: true })
  const title = readable ? meta.title : '지금까지의 내용을 정리하고 있어요.'

  return <QuestionSurface title={title} label={meta.label + ' 정리·확인'} kind="review" navLabel="단계 정리 이동"
    use={readable ? '들려주신 내용을 한눈에 살펴보세요. 사실이 다르면 이전 단계로 돌아가 원래 답을 고쳐주세요.' : '잠시만 기다려주세요. 다음 단계에서 다시 쓸 내용을 모으고 있어요.'}
    previous={{ label: meta.back, onClick: () => navigate(backPath), disabled: busy }}
    next={readable ? { label: returnTo ? '확인하고 돌아가기' : meta.next, onClick: accept, disabled: busy || state.unsynced } : undefined}>
    {accepted && <StatusBadge>확인 완료</StatusBadge>}
    <p className={styles.eyebrow}>{meta.label} · 정리 (입력하신 내용만 엮었어요 · AI를 쓰지 않았어요)</p>
    {readable
      ? <div className={styles.document}>{checkpoint.sections.map(({ heading, body }, i) => <section key={i}><h2>{heading}</h2><p style={{ whiteSpace: 'pre-wrap' }}>{body}</p></section>)}</div>
      : busy || (!state.message && !state.failure)
        ? <Notice role="status">{state.phase === 'accepting' ? '확인하고 있어요.' : '답변을 확인하고 정리를 만들고 있어요.'}</Notice>
        : <Notice tone="attention" role="status">{checkpoint.status === 'NOT_BUILT' ? '아직 정리를 만들지 않았어요.'
          : '입력이 바뀌어 이전 정리는 보여드리지 않아요. 새 정리를 만들어야 해요.'}</Notice>}
    {state.message && <Notice tone="error" role="alert">{state.message}</Notice>}
    {state.unsynced && <Notice tone="attention" role="alert">
      <span>서버에는 저장됐지만 진행 상태를 다시 읽지 못했어요. 같은 요청을 다시 보내지 않고 상태만 다시 확인해요.</span>{' '}
      <Button variant="secondary" size="small" disabled={busy} onClick={recheck}>진행 상태 다시 확인하기</Button>
    </Notice>}
    {!readable && !busy && ['build', 'refresh', 'save'].includes(state.failure) && <GridButton variant="primary" onClick={retryBuild}>정리 다시 만들기</GridButton>}
  </QuestionSurface>
}
