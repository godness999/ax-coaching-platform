import { useEffect, useState } from 'react'
import { reviewFailureMessages } from '../../app/workDocumentAiReview'
import JobDialog from '../questions/JobDialog'

// 제작 5단계 AI 검토(EP-RV-01, D-AI-01·02)의 진행 대화상자(JobDialog 재사용). 서버 상태(접수·대기·실행·중단 요청·종료)만 보여주며 진행률을 만들지 않는다.
// ‘닫기’는 화면만 닫으며 서버 작업은 계속된다(취소 아님). ‘검토 결과 받지 않기’는 D-AI-02다.
const stages = ['글 확인', '자료와 대조', '의견 정리']
const steps = ['검토 요청을 접수했어요. 차례가 되면 검토를 시작해요.', '서버가 저장된 글을 상품·공방 자료와 대조하고 있어요.', '검토 의견을 정리하고 있어요.']
const kept = '상품 소개글과 확정본은 그대로예요.'
const charged = '이미 시작한 검토는 멈추지 않고 비용이 들 수 있어요. 끝나도 결과를 저장하지 않아요.'
const noop = () => {}

function viewOf(state, h, limitReady) {
  const { acceptance, rejection, entry } = state
  const back = { label: '돌아가기', variant: 'quiet', onClick: h.onHide }
  const storeNote = state.storeIssue ? '이 탭에 진행 정보를 남기지 못해 새로고침하면 이 작업을 이어서 볼 수 없어요. 결과는 검토 기록에서 찾을 수 있어요.' : ''
  if (acceptance?.phase === 'sending') return {
    job: { phase: 0, status: 'running', tag: '접수 중', mode: 'accepting', title: '검토를 요청하고 있어요.', detail: '접수되면 진행 상태를 보여드려요. ' + kept },
    actions: [{ label: '요청을 보내는 중…', variant: 'quiet', disabled: true }], onEscape: noop,
  }
  if (state.dismissed) return null
  if (acceptance?.phase === 'unknown') return {
    job: { phase: 0, status: 'failed', tag: '접수 확인', mode: 'acceptance-unknown', title: '검토 요청이 접수됐는지 확인하지 못했어요.',
      detail: acceptance.message + ' ' + kept, note: '돌아가면 이미 접수된 작업이 있어도 이 화면에서 따라가지 않아요. 그 결과는 검토 기록에 남을 수 있어요.' },
    actions: [{ label: '같은 요청 다시 보내기', onClick: h.onRetrySame }, { label: '돌아가기', variant: 'quiet', onClick: h.onDrop }], onEscape: h.onDrop,
  }
  if (rejection) {
    const retryable = ['limited', 'queueFull', 'notConfigured', 'keyReused', 'failed', 'request'].includes(rejection.kind)
    const again = { label: '다시 검토 받기', onClick: h.onAgain, disabled: h.againDisabled || (rejection.kind === 'limited' && !limitReady) }
    const move = rejection.kind === 'changed' ? [{ label: '본문 단계로 돌아가기', onClick: h.onBack }]
      : rejection.kind === 'productChanged' ? [{ label: '상품 단계로 돌아가기', onClick: h.onProduct }] : []
    return {
      job: { phase: 0, status: 'failed', tag: '접수 안 됨', mode: 'rejected-' + rejection.kind, title: '검토를 요청하지 않았어요.', detail: rejection.message + ' ' + kept },
      actions: [...(retryable ? [again] : move), back], onEscape: h.onHide,
    }
  }
  if (!entry) return null
  const job = entry.job
  const tag = job ? (job.simulated ? '모의 검토' : 'AI 검토') : '접수됨'
  const close = { label: '닫기', variant: 'quiet', onClick: h.onHide }
  const again = { label: '다시 검토 받기', onClick: h.onAgain, disabled: h.againDisabled }
  if (entry.phase === 'missing') return {
    job: { phase: 0, status: 'failed', tag, mode: 'missing', title: '검토 작업을 찾을 수 없어요.', detail: '서버에서 이 작업을 찾지 못했어요. ' + kept },
    actions: [again, close], onEscape: h.onHide,
  }
  if (entry.phase === 'done') {
    if (job.status === 'SUCCEEDED') {
      if (state.refresh === 'failed') return {
        job: { phase: 2, status: 'failed', tag, mode: 'refresh-failed', title: '검토는 끝났지만 결과를 불러오지 못했어요.', detail: '서버의 검토 결과를 다시 읽지 못했어요. 결과는 검토 기록에 저장돼 있어요. ' + kept },
        actions: [{ label: '검토 결과 다시 불러오기', onClick: h.onRetryRefresh }, close], onEscape: h.onHide,
      }
      if (state.refresh !== 'done') return { job: { phase: 2, status: 'running', tag, mode: 'finishing', title: '검토 결과를 확인하고 있어요.', detail: '끝난 작업의 결과를 서버에서 읽고 있어요.' }, actions: [], onEscape: noop }
      return {
        job: { phase: 3, status: 'running', tag, mode: 'succeeded', title: '검토를 마쳤어요.',
          detail: h.atReview ? '검토 의견과 바꿀 문장 제안을 아래에 보여드려요. 글은 바뀌지 않았어요. 반영할 제안을 고르면 새 버전으로 저장해요.'
            : '검토 결과는 내용 확인 단계에서 볼 수 있어요. 글은 바뀌지 않았어요.',
          note: 'AI 검토는 사실을 확인하지 않아요. 제안을 반영해도 내용이 맞는지는 직접 확인해 주세요.' },
        actions: [{ label: '결과 보기', onClick: h.onHide }], onEscape: h.onHide,
      }
    }
    if (job.status === 'FAILED') return {
      job: { phase: 0, status: 'failed', tag, mode: 'failed', title: '검토하지 못했어요.',
        detail: [reviewFailureMessages[job.errorCode] ?? '검토하지 못했어요.', job.errorMessage, kept, '다시 검토를 받으면 새 요청으로 보내요.'].filter(Boolean).join(' ') },
      actions: [again, close], onEscape: h.onHide,
    }
    return {
      job: { phase: 0, status: 'failed', tag, mode: 'cancelled', title: '검토 결과를 받지 않기로 했어요.', detail: '이 작업의 검토 결과는 저장하지 않았어요. ' + kept },
      actions: [again, close], onEscape: h.onHide,
    }
  }
  const cancel = entry.cancel
  if (cancel.phase === 'requested' || job?.cancelRequestedAt) return {
    job: { phase: 1, status: 'running', tag, mode: 'cancel-requested', title: '검토 결과를 받지 않도록 요청했어요.',
      detail: '이미 시작한 검토는 끝날 때까지 기다린 뒤 그 결과를 저장하지 않아요. ' + kept,
      note: [job?.simulated ? '' : charged, entry.pollError, storeNote].filter(Boolean).join(' ') || undefined },
    actions: [close], onEscape: h.onHide,
  }
  const running = job?.status === 'RUNNING'
  return {
    job: { phase: running ? 1 : 0, status: 'running', tag, mode: 'polling', title: running ? '글을 검토하고 있어요.' : '검토 요청을 접수했어요.',
      detail: (running ? '서버가 저장된 글을 상품·공방 자료와 대조하고 있어요. ' : '차례가 되면 서버가 검토를 시작해요. ') +
        '이 창을 닫거나 화면을 떠나도 검토는 서버에서 계속되고, 결과는 검토 기록에 남아요. 검토가 끝나기 전에 확정해도 돼요.',
      note: [cancel.phase === 'failed' ? cancel.message : entry.pollError, running && !job.simulated ? charged : '', storeNote].filter(Boolean).join(' ') || undefined },
    actions: [{ label: cancel.phase === 'sending' ? '중단 요청 중…' : '검토 결과 받지 않기', variant: 'quiet', disabled: cancel.phase === 'sending', onClick: h.onCancel },
      { label: '닫기', variant: 'quiet', onClick: h.onHide }],
    onEscape: h.onHide,
  }
}

export default function ReviewGenerationDialog({ state, handlers }) {
  const [readyAt, setReadyAt] = useState(null)
  const retryAt = state.rejection?.kind === 'limited' ? state.rejection.retryAt : null
  useEffect(() => {
    if (!retryAt) return undefined
    const timer = setTimeout(() => setReadyAt(retryAt), Math.max(0, retryAt - Date.now()))
    return () => clearTimeout(timer)
  }, [retryAt])
  const view = viewOf(state, handlers, readyAt === retryAt)
  if (!view) return null
  return <JobDialog job={{ kind: 'review', label: '문맥 검토', stages, steps, ...view.job }} actions={view.actions} onEscape={view.onEscape} />
}
