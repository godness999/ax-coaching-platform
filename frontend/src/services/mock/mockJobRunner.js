// 모의 생성 작업 실행기. 지연·단계·실패·취소만 흉내 내며 외부 요청을 보내지 않는다.
// 실제 연동 시 이 경계를 백엔드 작업 접수·폴링으로 교체한다.

const phaseDelays = [650, 1450]
const finishDelay = 2250
let failNext = false
const listeners = new Set()

export const mockFailure = {
  get: () => failNext,
  set(value) {
    failNext = !!value
    listeners.forEach((notify) => notify())
  },
  subscribe(notify) {
    listeners.add(notify)
    return () => listeners.delete(notify)
  },
}

export class MockJobError extends Error {}

export function runMockJob({ produce, onPhase, signal }) {
  return new Promise((resolve, reject) => {
    const timers = phaseDelays.map((ms, i) => setTimeout(() => onPhase?.(i + 1), ms))
    timers.push(setTimeout(() => {
      if (failNext) {
        mockFailure.set(false)
        reject(new MockJobError('결과를 가져오지 못했어요. 입력과 이전 결과는 그대로 있어요.'))
        return
      }
      try {
        resolve(produce())
      } catch {
        reject(new MockJobError('결과를 정리하지 못했어요. 입력을 확인하고 다시 시도해 주세요.'))
      }
    }, finishDelay))
    signal?.addEventListener('abort', () => {
      timers.forEach(clearTimeout)
      reject(new DOMException('중단', 'AbortError'))
    }, { once: true })
  })
}
