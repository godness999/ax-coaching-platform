import { useEffect, useState } from 'react'
import { jobFailureMessages } from '../../app/choiceSync'
import { useExternal } from '../../app/onboardingState'
import JobDialog from './JobDialog'

const generic = '결과를 가져오지 못했어요. 지금 후보와 고친 문장·선택은 그대로 있어요.'

// 서버 작업 상태(접수·대기·실행·취소 요청·종료)를 진행 대화상자 표시로 바꾼다. 서버 상태와 화면 표시를 섞지 않는다.
function dialogFor(state, sync, limitReady) {
  const { acceptance } = state
  if (acceptance) {
    if (acceptance.phase === 'queued' || acceptance.phase === 'sending') return {
      job: { phase: 0, status: 'running', tag: '접수 중', mode: 'accepting', title: '새 후보를 요청하고 있어요.', detail: '접수되면 진행 상태를 보여드려요. 지금 후보와 고친 문장은 그대로예요.' },
      actions: [{ label: '요청을 보내는 중…', variant: 'quiet', disabled: true }], onEscape: () => {},
    }
    const actions = [{ label: '같은 요청 다시 보내기', onClick: () => sync.generate({ retrySame: true }), disabled: acceptance.phase === 'limited' && !limitReady },
      { label: '돌아가기', variant: 'quiet', onClick: sync.dropAcceptance }]
    return {
      job: { phase: 0, status: 'failed', tag: '접수 확인', mode: 'acceptance-' + acceptance.phase,
        title: acceptance.phase === 'limited' ? '잠시 뒤에 다시 요청해 주세요.' : '요청을 접수하지 못했거나 확인하지 못했어요.', detail: acceptance.message },
      actions, onEscape: sync.dropAcceptance,
    }
  }
  const entry = state.job
  if (state.dismissed || !entry) return null
  const job = entry.job
  const tag = job ? (job.simulated ? '모의 생성' : 'AI 생성') : '접수됨'
  const dismiss = { label: '돌아가기', variant: 'quiet', onClick: sync.dismiss }
  const again = { label: '다시 준비해볼게요', onClick: () => sync.generate() }
  if (entry.phase === 'missing') return {
    job: { phase: 0, status: 'failed', tag, mode: 'missing', title: '작업을 찾을 수 없어요.', detail: '서버에서 이 작업을 찾지 못했어요. 지금 후보와 고친 문장은 그대로예요. 필요하면 다시 준비해 주세요.' },
    actions: [again, dismiss], onEscape: sync.dismiss,
  }
  if (entry.phase === 'done') {
    if (entry.refresh === 'failed') return {
      job: { phase: 2, status: 'failed', tag, mode: 'refresh-failed', title: '최신 후보를 불러오지 못했어요.', detail: '작업은 끝났지만 서버의 최신 상태를 다시 읽지 못했어요. 연결을 확인한 뒤 다시 불러와 주세요.' },
      actions: [{ label: '다시 불러오기', onClick: sync.retryRefresh }, dismiss], onEscape: sync.dismiss,
    }
    if (job.status === 'FAILED' && entry.refresh === 'done') return {
      job: { phase: 0, status: 'failed', tag, mode: 'failed', detail: jobFailureMessages[job.errorCode] ?? generic },
      actions: [again, dismiss], onEscape: sync.dismiss,
    }
    return { job: { phase: 2, status: 'running', tag, mode: 'finishing', detail: '끝난 결과를 확인하고 있어요.' }, actions: [], onEscape: () => {} }
  }
  const cancel = entry.cancel
  if (cancel.phase === 'requested' || job?.cancelRequestedAt) return {
    job: { phase: 1, status: 'running', tag, mode: 'cancel-requested', title: '중단을 요청했어요.', note: entry.pollError || undefined,
      detail: '이미 시작한 준비는 끝날 때까지 기다린 뒤 결과를 적용하지 않아요. 지금 후보와 고친 문장은 그대로예요.' },
    actions: [{ label: '닫기', variant: 'quiet', onClick: sync.dismiss }], onEscape: sync.dismiss,
  }
  const running = job?.status === 'RUNNING'
  return {
    job: { phase: running ? 1 : 0, status: 'running', tag, mode: 'polling',
      detail: running ? '지금 검토할 내용을 정리하고 있어요.' : '요청을 접수했어요. 차례가 되면 준비를 시작해요.',
      note: (cancel.phase === 'failed' ? cancel.message : entry.pollError) || undefined },
    actions: [{ label: cancel.phase === 'sending' ? '멈추는 중…' : '잠깐 멈추기', variant: 'quiet', disabled: cancel.phase === 'sending', onClick: sync.cancel }],
    onEscape: () => { if (cancel.phase !== 'sending') sync.cancel() },
  }
}

// 후보 항목 하나의 서버 작업 진행 대화상자. 화면을 떠나도 작업 조회는 스토어에서 이어지며(취소 아님),
// 이 화면이 열려 있는 동안 결과가 적용되면 onApplied로 선택 단계로 옮긴다.
export default function ChoiceJob({ sync, label, kind, onApplied }) {
  const state = useExternal(sync)
  const [readyAt, setReadyAt] = useState(null)
  const retryAt = state.acceptance?.phase === 'limited' ? state.acceptance.retryAt : null

  // 이 대화상자를 보여주는 화면이 열리면(새로고침·재방문 포함) 서버의 진행 중 작업(pendingAiJobId)을 이어서 조회한다.
  useEffect(() => {
    sync.resume()
    return sync.watch()
  }, [sync])
  useEffect(() => {
    if (!retryAt) return
    const timer = setTimeout(() => setReadyAt(retryAt), Math.max(0, retryAt - Date.now()))
    return () => clearTimeout(timer)
  }, [retryAt])
  useEffect(() => {
    if (!state.applied) return
    sync.acknowledge()
    onApplied?.()
  }, [state.applied, sync, onApplied])

  const view = dialogFor(state, sync, readyAt === retryAt)
  if (!view) return null
  return <JobDialog job={{ kind, label, ...view.job }} actions={view.actions} onEscape={view.onEscape} />
}
