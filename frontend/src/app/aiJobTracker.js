import { terminal } from '../services/api/aiJobs.js'

// 서버 AI 작업(D-AI-01·02)의 조회 상태. 작업 ID마다 폴러 하나만 둔다(같은 작업 중복 폴링 없음).
// - 서버가 알려준 pollAfterMs(진행 중 2초) 간격으로 종료 상태까지 조회하고, 종료되면 멈춘다.
// - 조회 통신 오류(네트워크·5xx·형식 오류)는 작업 실패가 아니다. 간격을 늘려 다시 조회하고 그동안 '확인 중'으로만 표시한다.
// - 응답 순서가 뒤바뀌어도 작업 version이 더 낮은 응답이나 종료 뒤의 응답은 반영하지 않는다.
// - 화면을 떠나도 조회는 이어진다(화면 이탈은 취소가 아님, API 4.3). 종료·취소 요청 뒤에는 onSettled로 D-ON-01을 한 번 다시 읽는다.
// entry: { id, job(서버 AiJob 또는 null), phase('polling'|'done'|'missing'), pollError, cancel{phase, message}, refresh }
const backoff = [2000, 4000, 8000, 15000, 30000]

export function createAiJobTracker({ getJob, cancelJob, onSettled, signal, schedule = setTimeout, clear = clearTimeout }) {
  const entries = new Map()
  const listeners = new Set()

  function set(entry, patch) {
    if (signal?.aborted) return
    const next = { ...entry.snapshot, ...patch }
    entry.snapshot = next
    listeners.forEach((notify) => notify(entry.id))
  }

  function settle(entry) {
    if (signal?.aborted) return Promise.resolve()
    set(entry, { refresh: 'pending' })
    return Promise.resolve(onSettled(entry.id)).then(
      () => set(entry, { refresh: 'done' }),
      () => set(entry, { refresh: 'failed' }))
  }

  // 서버 AiJob 반영. 더 오래된 version이나 이미 끝난 작업에 대한 응답은 버린다.
  function apply(entry, job) {
    const current = entry.snapshot.job
    if (entry.snapshot.phase !== 'polling') return false
    if (current && BigInt(job.version) < BigInt(current.version)) return false
    const cancel = job.cancelRequestedAt && entry.snapshot.cancel.phase !== 'sending' ? { phase: 'requested', message: '' } : entry.snapshot.cancel
    if (terminal(job.status)) {
      clear(entry.timer)
      entry.timer = null
      set(entry, { job, phase: 'done', pollError: '', cancel })
      settle(entry)
    } else {
      set(entry, { job, pollError: '', cancel })
    }
    return true
  }

  function plan(entry, ms) {
    clear(entry.timer)
    if (!signal?.aborted) entry.timer = schedule(() => poll(entry), ms)
  }

  async function poll(entry) {
    entry.timer = null
    if (signal?.aborted || entry.snapshot.phase !== 'polling') return
    const seq = ++entry.seq
    let job
    try {
      job = await getJob(entry.id)
    } catch (error) {
      if (entry.snapshot.phase !== 'polling' || seq !== entry.seq) return
      if (error?.kind === 'http' && error.status === 404) {
        set(entry, { phase: 'missing', pollError: '' })
        settle(entry)
        return
      }
      entry.failures++
      const status = error?.kind === 'http' ? ` (HTTP ${error.status})` : ''
      set(entry, { pollError: `진행 상태를 확인하지 못했어요${status}. 잠시 뒤 다시 확인할게요. 작업은 서버에서 계속 진행돼요.` })
      plan(entry, backoff[Math.min(entry.failures, backoff.length) - 1])
      return
    }
    if (seq !== entry.seq) return
    entry.failures = 0
    apply(entry, job)
    if (entry.snapshot.phase === 'polling') plan(entry, job.pollAfterMs || 2000)
  }

  const tracker = {
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    get: (jobId) => entries.get(jobId)?.snapshot ?? null,
    // 확인된 작업 ID만 추적한다(접수 응답·D-ON-01 pendingAiJobId·AI_JOB_IN_PROGRESS의 details.aiJobId).
    // initial: 접수 응답처럼 이미 받은 상태. 첫 조회는 그 pollAfterMs 뒤, 없으면 바로 한다.
    track(jobId, initial) {
      if (signal?.aborted) return null
      if (entries.has(jobId)) return entries.get(jobId).snapshot
      const entry = { id: jobId, seq: 0, failures: 0, timer: null,
        snapshot: { id: jobId, job: null, accepted: initial ?? null, phase: 'polling', pollError: '', cancel: { phase: 'idle', message: '' }, refresh: 'idle' } }
      entries.set(jobId, entry)
      listeners.forEach((notify) => notify(jobId))
      plan(entry, initial && !terminal(initial.status) ? initial.pollAfterMs || 2000 : 0)
      return entry.snapshot
    },
    // 결과 적용 중단 요청. 응답이 CANCELLED면 끝, RUNNING이면 cancelRequestedAt만 기록되므로 종료까지 계속 조회한다.
    // 실패해도 작업 상태를 바꾸지 않고(취소 완료로 표시하지 않음) 다시 요청할 수 있게 둔다.
    async cancel(jobId) {
      const entry = entries.get(jobId)
      if (!entry || entry.snapshot.phase !== 'polling' || entry.snapshot.cancel.phase === 'sending') return false
      set(entry, { cancel: { phase: 'sending', message: '' } })
      let job
      try {
        job = await cancelJob(jobId)
      } catch (error) {
        const status = error?.kind === 'http' ? ` (HTTP ${error.status})` : ''
        const unknown = !(error?.kind === 'http' && error.status < 500)
        set(entry, { cancel: { phase: 'failed', message: unknown
          ? `중단 요청이 전달됐는지 확인하지 못했어요${status}. 작업 상태를 계속 확인하고 있어요. 다시 요청할 수 있어요.`
          : `중단을 요청하지 못했어요${status}. ${error.message}` } })
        return false
      }
      set(entry, { cancel: { phase: job.status === 'CANCELLED' || job.cancelRequestedAt ? 'requested' : 'idle', message: '' } })
      const wasPolling = entry.snapshot.phase === 'polling'
      apply(entry, job)
      // RUNNING 취소 요청도 항목의 진행 중 작업 표시를 비우고 version을 올리므로 D-ON-01을 다시 읽는다(종료는 apply가 읽음).
      if (wasPolling && entry.snapshot.phase === 'polling') settle(entry)
      return true
    },
    // 종료 뒤 다시 읽기가 실패했을 때 사용자가 다시 시도한다.
    retryRefresh(jobId) {
      const entry = entries.get(jobId)
      if (entry && entry.snapshot.refresh === 'failed') return settle(entry)
      return Promise.resolve()
    },
    stopAll() {
      for (const entry of entries.values()) clear(entry.timer)
    },
  }
  signal?.addEventListener('abort', tracker.stopAll, { once: true })
  return tracker
}
