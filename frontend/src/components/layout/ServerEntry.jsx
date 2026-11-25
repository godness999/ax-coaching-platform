import { useEffect, useState } from 'react'
import { browserDemoPresence } from '../../app/browserDemoPresence'
import { useOnboarding } from '../../app/onboardingState'
import Button from '../common/Button'
import { QuestionSurface } from '../questions/QuestionParts'
import styles from './QuestionLayout.module.css'

function errorMessage(error) {
  if (error.status === 503 && error.error?.code === 'INITIALIZATION_REQUIRED') return '서버에 문답 기본 자료가 준비되지 않았어요.'
  if (error.kind === 'http') return `문답을 불러오지 못했어요 (HTTP ${error.status}). ${error.message}`
  return error.message
}

export default function ServerEntry({ children }) {
  const { phase, error, retry } = useOnboarding()
  const [presence, setPresence] = useState(null)
  useEffect(() => {
    let active = true
    browserDemoPresence().then(value => { if (active) setPresence(value) })
    return () => { active = false }
  }, [])
  return <>
    <aside className={styles.serverNotice} aria-label="서버 연동 안내">
      {presence === 'present' && '기존 시연용 저장소가 있어요. '}
      {presence === 'unknown' && '기존 저장소의 유무를 확인할 수 없어요. '}
      이 브라우저의 시연 자료는 서버로 자동 이전되지 않아요.
    </aside>
    {phase === 'ready' ? children : <main className={styles.main}>
      {phase === 'loading'
        ? <div role="status"><QuestionSurface title="문답을 불러오고 있어요." /></div>
        : <QuestionSurface title="서버 문답을 열 수 없어요.">
          <p role="alert">{errorMessage(error)}</p>
          <Button onClick={retry}>다시 시도</Button>
        </QuestionSurface>}
    </main>}
  </>
}
