import { useEffect, useState } from 'react'
import { compositionFailureMessages } from '../../app/workComposition'
import JobDialog from '../questions/JobDialog'

// 제작 3단계 구성 제안 받기의 진행 대화상자(JobDialog 재사용). 서버 상태(접수·대기·실행·중단 요청·종료)만 보여주며 진행률을 만들지 않는다.
// ‘닫기’는 화면만 닫으며 서버 작업은 계속된다(취소 아님). ‘결과 적용 중단’은 D-AI-02다.
const stages = ['요청 접수', '구성 제안', '결과 확인']
const steps = ['구성 제안 요청을 접수했어요. 차례가 되면 만들기 시작해요.', '서버가 구성 제안을 만들고 있어요.', '끝난 결과를 확인하고 있어요.']
const kept = '저장한 구성 방향과 입력은 그대로예요.'
const charged = 'AI 생성은 이미 시작한 호출을 멈추지 못해, 결과를 적용하지 않아도 비용이 발생할 수 있어요.'
const noop = () => {}

function viewOf(state, h, limitReady) {
  const { acceptance, rejection, entry } = state
  const back = { label: '돌아가기', variant: 'quiet', onClick: h.onHide }
  const storeNote = state.storeIssue ? '이 탭에 진행 정보를 남기지 못해 새로고침하면 이 작업을 이어서 볼 수 없어요.' : ''
  if (acceptance?.phase === 'sending') return {
    job: { phase: 0, status: 'running', tag: '접수 중', mode: 'accepting', title: '구성 제안을 요청하고 있어요.', detail: '접수되면 진행 상태를 보여드려요. ' + kept },
    actions: [{ label: '요청을 보내는 중…', variant: 'quiet', disabled: true }], onEscape: noop,
  }
  if (state.dismissed) return null
  if (acceptance?.phase === 'unknown') return {
    job: { phase: 0, status: 'failed', tag: '접수 확인', mode: 'acceptance-unknown', title: '구성 제안 요청이 접수됐는지 확인하지 못했어요.',
      detail: acceptance.message + ' ' + kept, note: '돌아가면 이미 접수된 작업이 있어도 이 화면에서 따라가지 않아요. 그 결과는 서버에 저장될 수 있어요.' },
    actions: [{ label: '같은 요청 다시 보내기', onClick: h.onRetrySame }, { label: '돌아가기', variant: 'quiet', onClick: h.onDrop }], onEscape: h.onDrop,
  }
  if (rejection) {
    const retryable = ['limited', 'queueFull', 'notConfigured', 'keyReused', 'failed', 'request'].includes(rejection.kind)
    const again = { label: '다시 받기', onClick: h.onAgain, disabled: h.againDisabled || (rejection.kind === 'limited' && !limitReady) }
    const move = ['product', 'incomplete'].includes(rejection.kind) ? [{ label: '해당 단계로 돌아가기', onClick: () => h.onMove(rejection.target) }] : []
    return {
      job: { phase: 0, status: 'failed', tag: '접수 안 됨', mode: 'rejected-' + rejection.kind, title: '구성 제안을 요청하지 않았어요.', detail: rejection.message + ' ' + kept },
      actions: [...(retryable ? [again] : move), back], onEscape: h.onHide,
    }
  }
  if (!entry) return null
  const job = entry.job
  const tag = job ? (job.simulated ? '모의 생성' : 'AI 생성') : '접수됨'
  const close = { label: '닫기', variant: 'quiet', onClick: h.onHide }
  const again = { label: '다시 받기', onClick: h.onAgain, disabled: h.againDisabled }
  if (entry.phase === 'missing') return {
    job: { phase: 0, status: 'failed', tag, mode: 'missing', title: '생성 작업을 찾을 수 없어요.', detail: '서버에서 이 작업을 찾지 못했어요. ' + kept },
    actions: [again, close], onEscape: h.onHide,
  }
  if (entry.phase === 'done') {
    if (job.status === 'SUCCEEDED') {
      if (state.refresh === 'failed') return {
        job: { phase: 2, status: 'failed', tag, mode: 'refresh-failed', title: '구성 제안은 만들었지만 불러오지 못했어요.', detail: '서버의 구성 제안을 다시 읽지 못했어요. 연결을 확인한 뒤 다시 불러와 주세요. ' + kept },
        actions: [{ label: '다시 불러오기', onClick: h.onRetryRefresh }, close], onEscape: h.onHide,
      }
      if (state.refresh !== 'done') return { job: { phase: 2, status: 'running', tag, mode: 'finishing', title: '구성 제안을 확인하고 있어요.', detail: '끝난 작업의 결과를 서버에서 다시 읽고 있어요.' }, actions: [], onEscape: noop }
      return {
        job: { phase: 3, status: 'running', tag, mode: state.mismatch ? 'succeeded-other' : 'succeeded', title: '구성 제안을 받았어요.',
          detail: state.mismatch
            ? '그 사이 다른 요청(다른 탭 등)의 구성 제안이 더 최근에 저장돼, 화면에는 가장 최근 묶음을 보여드려요. 이 요청의 제안은 서버 기록에만 남아요.'
            : '서버가 만든 구성 제안 3개를 보여드려요. 마음에 드는 방향을 하나 골라 주세요. 고르기 전에는 구성 방향을 바꾸지 않아요.',
          note: job.simulated ? undefined : 'AI가 만든 제안이에요. 사실을 확인한 글이 아니니 내용을 확인해 주세요.' },
        actions: [{ label: '제안 보기', onClick: h.onHide }], onEscape: h.onHide,
      }
    }
    if (job.status === 'FAILED') return {
      job: { phase: 0, status: 'failed', tag, mode: 'failed', title: '구성 제안을 만들지 못했어요.',
        detail: [compositionFailureMessages[job.errorCode] ?? '구성 제안을 만들지 못했어요.', job.errorMessage, kept, '다시 받으면 새 요청으로 보내요.'].filter(Boolean).join(' ') },
      actions: [again, close], onEscape: h.onHide,
    }
    return {
      job: { phase: 0, status: 'failed', tag, mode: 'cancelled', title: '결과 적용을 중단했어요.', detail: '이 작업의 구성 제안은 저장하지 않았어요. ' + kept },
      actions: [again, close], onEscape: h.onHide,
    }
  }
  const cancel = entry.cancel
  if (cancel.phase === 'requested' || job?.cancelRequestedAt) return {
    job: { phase: 1, status: 'running', tag, mode: 'cancel-requested', title: '결과 적용 중단을 요청했어요.',
      detail: '이미 시작한 생성은 끝날 때까지 기다린 뒤 그 결과를 적용하지 않아요. ' + kept,
      note: [job?.simulated ? '' : charged, entry.pollError, storeNote].filter(Boolean).join(' ') || undefined },
    actions: [close], onEscape: h.onHide,
  }
  const running = job?.status === 'RUNNING'
  return {
    job: { phase: running ? 1 : 0, status: 'running', tag, mode: 'polling', title: running ? '구성 제안을 만들고 있어요.' : '구성 제안 요청을 접수했어요.',
      detail: (running ? '서버가 저장된 상품 정보와 작업 내용으로 구성 제안을 만들고 있어요. ' : '차례가 되면 서버가 구성 제안을 만들기 시작해요. ') + '이 창을 닫거나 화면을 떠나도 작업은 서버에서 계속돼요.',
      note: [cancel.phase === 'failed' ? cancel.message : entry.pollError, running && !job.simulated ? '‘결과 적용 중단’은 ' + charged : '', storeNote].filter(Boolean).join(' ') || undefined },
    actions: [{ label: cancel.phase === 'sending' ? '중단 요청 중…' : '결과 적용 중단', variant: 'quiet', disabled: cancel.phase === 'sending', onClick: h.onCancel },
      { label: '닫기', variant: 'quiet', onClick: h.onHide }],
    onEscape: h.onHide,
  }
}

export default function CompositionGenerationDialog({ state, handlers }) {
  const [readyAt, setReadyAt] = useState(null)
  const retryAt = state.rejection?.kind === 'limited' ? state.rejection.retryAt : null
  useEffect(() => {
    if (!retryAt) return undefined
    const timer = setTimeout(() => setReadyAt(retryAt), Math.max(0, retryAt - Date.now()))
    return () => clearTimeout(timer)
  }, [retryAt])
  const view = viewOf(state, handlers, readyAt === retryAt)
  if (!view) return null
  return <JobDialog job={{ kind: 'composition', label: '구성 제안', stages, steps, ...view.job }} actions={view.actions} onEscape={view.onEscape} />
}
