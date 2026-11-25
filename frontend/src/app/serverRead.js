import { useCallback, useEffect, useState } from 'react'

// 읽기 전용 화면 요청. 경로 변경·재조회·StrictMode 재마운트 전의 응답은 무시한다.
export function useServerRead(read, key, generation = 0) {
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState(null)
  const retry = useCallback(() => setAttempt(n => n + 1), [])
  useEffect(() => {
    let active = true
    read(key).then(value => {
      if (active) setState({ read, key, generation, attempt, value })
    }, error => {
      if (active) setState({ read, key, generation, attempt, error })
    })
    return () => { active = false }
  }, [read, key, generation, attempt])
  if (state?.read !== read || state.key !== key || state.generation !== generation || state.attempt !== attempt) return { loading: true, retry }
  return { ...state, retry }
}
