import { useEffect, useState } from 'react'
import { matchPath, useLocation } from 'react-router-dom'
import { browserDemoPresence } from '../../app/browserDemoPresence'
import { workProjectPattern } from '../../app/navigation'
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
  const { pathname } = useLocation()
  const [presence, setPresence] = useState(null)
  useEffect(() => {
    let active = true
    browserDemoPresence().then(value => { if (active) setPresence(value) })
    return () => { active = false }
  }, [])
  // UI-3A: 문답 주소와 문답을 불러오는 동안의 대기·오류 화면은 온보딩 테마(단색)를 쓴다.
  // UI-4A: 관리 셸(AppLayout) 화면의 안내는 MAIN 테마로 이어 붙이고, 아직 MAIN 테마를 쓰지 않는 집중 작업 화면은 기존 값을 유지한다.
  // UI-5A: 새 작업 화면(/work/new)은 MAIN 테마라 안내도 MAIN으로 잇는다. 제작 프로젝트 화면(UI-5B)만 기존 값이다.
  const onboarding = phase !== 'ready' || /^\/questions(\/|$)/i.test(pathname)
  const focusWork = Boolean(matchPath(workProjectPattern, pathname))
  // 안내와 화면을 세로 흐름 하나로 묶어, 안내 줄 때문에 문답 화면이 한 화면보다 길어지지 않게 한다.
  return <div className={styles.entry}>
    <aside className={styles.serverNotice} aria-label="서버 연동 안내" data-depth-theme={onboarding ? 'onboarding' : focusWork ? undefined : 'main'}>
      {presence === 'present' && '기존 시연용 저장소가 있어요. '}
      {presence === 'unknown' && '기존 저장소의 유무를 확인할 수 없어요. '}
      이 브라우저의 시연 자료는 서버로 자동 이전되지 않아요.
    </aside>
    {phase === 'ready' ? children : <div className={styles.shell} data-depth-theme="onboarding">
      <main className={styles.main}>
        {phase === 'loading'
          ? <div role="status"><QuestionSurface title="문답을 불러오고 있어요." /></div>
          : <QuestionSurface title="서버 문답을 열 수 없어요.">
            <p role="alert" className={styles.waitError}>{errorMessage(error)}</p>
            <Button onClick={retry}>다시 시도</Button>
          </QuestionSurface>}
      </main>
    </div>}
  </div>
}
