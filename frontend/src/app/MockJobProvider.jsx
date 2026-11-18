import { useCallback, useMemo, useRef, useState } from 'react'
import { MockJobContext, staleJobMessage } from './mockJobContext'
import { MockJobError, runMockJob } from '../services/mock/mockJobRunner'
import JobDialog from '../components/questions/JobDialog'

// 한 번에 하나의 모의 작업만 실행한다. 화면을 떠나도 작업은 끝까지 진행되며(서버 작업과 같은 의미),
// 시작할 때의 입력 키와 끝날 때의 입력 키가 다르면 결과를 적용하지 않는다.
export default function MockJobProvider({ children }) {
  const [job, setJob] = useState(null)
  const active = useRef(null)

  const start = useCallback(function startJob(request) {
    if (active.current) return false
    const token = Symbol(request.kind)
    const controller = new AbortController()
    const startKey = request.inputKey?.()
    active.current = { token, controller, request, startJob }
    setJob({ token, kind: request.kind, label: request.label, phase: 0, status: 'running' })

    const fail = (message) => {
      if (active.current?.token !== token) return
      active.current.failed = true
      setJob((current) => current?.token === token ? { ...current, status: 'failed', message } : current)
    }

    runMockJob({
      produce: request.produce,
      signal: controller.signal,
      onPhase: (phase) => setJob((current) => current?.token === token ? { ...current, phase } : current),
    }).then((result) => {
      if (active.current?.token !== token) return
      if (request.inputKey && request.inputKey() !== startKey) return fail(staleJobMessage)
      active.current = null
      setJob(null)
      request.apply(result)
    }, (error) => {
      if (error?.name === 'AbortError') return
      fail(error instanceof MockJobError ? error.message : '결과를 가져오지 못했어요. 입력과 이전 결과는 그대로 있어요.')
    })
    return true
  }, [])

  const finish = useCallback((reason) => {
    const current = active.current
    if (!current) return
    current.controller.abort()
    active.current = null
    setJob(null)
    if (reason === 'retry') current.startJob(current.request)
    else if (reason === 'cancel') current.request.onCancel?.()
    else current.request.onDismiss?.()
  }, [])

  const value = useMemo(() => ({ job, start }), [job, start])
  return <MockJobContext value={value}>
    {children}
    {job && <JobDialog job={job} onCancel={() => finish('cancel')} onRetry={() => finish('retry')} onDismiss={() => finish('dismiss')} />}
  </MockJobContext>
}
