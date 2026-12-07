import { useEffect, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { browserDemoPresence } from '../../app/browserDemoPresence'
import { useOnboarding } from '../../app/onboardingState'
import { GridScreen } from '../grid/GridCanvas'
import { GridButton } from '../grid/GridParts'
import { QuestionSurface } from '../questions/QuestionParts'
import styles from './QuestionLayout.module.css'

function errorMessage(error) {
  if (error.status === 503 && error.error?.code === 'INITIALIZATION_REQUIRED') return '서버에 문답 기본 자료가 준비되지 않았어요.'
  if (error.kind === 'http') return `문답을 불러오지 못했어요 (HTTP ${error.status}). ${error.message}`
  return error.message
}

// UI-R2 EX-01: 시연 자료 안내는 처음 한 번 알리고 닫으면 이 브라우저에서 다시 보이지 않는다(같은 안내를 공방 설정 패널에도 둔다: WorkshopPage DemoNotice).
const noticeKey = 'ax-coaching-platform:ui:server-notice-dismissed:v1'
function noticeDismissed() {
  try { return localStorage.getItem(noticeKey) === '1' } catch { return false }
}

export default function ServerEntry({ children }) {
  const { phase, error, retry } = useOnboarding()
  const { pathname } = useLocation()
  const [presence, setPresence] = useState(null)
  const [dismissed, setDismissed] = useState(noticeDismissed)
  function dismiss() {
    setDismissed(true)
    try { localStorage.setItem(noticeKey, '1') } catch { /* 저장할 수 없으면 이 화면에서만 닫는다 */ }
  }
  useEffect(() => {
    let active = true
    browserDemoPresence().then(value => { if (active) setPresence(value) })
    return () => { active = false }
  }, [])
  // UI-3A: 문답 주소와 문답을 불러오는 동안의 대기·오류 화면은 온보딩 테마(단색)를 쓴다.
  // UI-4A: 관리 셸(AppLayout) 화면의 안내는 MAIN 테마로 이어 붙이고, 아직 MAIN 테마를 쓰지 않는 집중 작업 화면은 기존 값을 유지한다.
  // UI-5A·5B: 새 작업(/work/new)과 제작 프로젝트(/work/projects/*)도 MAIN 테마라 문답 밖의 안내는 모두 MAIN으로 잇는다.
  const onboarding = phase !== 'ready' || /^\/questions(\/|$)/i.test(pathname)
  // 안내와 화면을 세로 흐름 하나로 묶어, 안내 줄 때문에 문답 화면이 한 화면보다 길어지지 않게 한다.
  return <div className={styles.entry}>
    {!dismissed && <aside className={styles.serverNotice} aria-label="서버 연동 안내" data-depth-theme={onboarding ? 'onboarding' : 'main'} data-overlay={onboarding ? '' : undefined}>
      <span>
        {presence === 'present' && '기존 시연용 저장소가 있어요. '}
        {presence === 'unknown' && '기존 저장소의 유무를 확인할 수 없어요. '}
        이 브라우저의 시연 자료는 서버로 자동 이전되지 않아요.
      </span>
      <button type="button" className={styles.noticeClose} onClick={dismiss}>닫기</button>
    </aside>}
    {phase === 'ready' ? children : <div className={styles.shell} data-depth-theme="onboarding">
      <GridScreen variant="question" canvasId="main-content">
        {phase === 'loading'
          ? <QuestionSurface title="문답을 불러오고 있어요." label="문답 불러오는 중" alerts={<p role="status" className="sr-only">서버에서 문답을 불러오고 있어요.</p>} />
          : <QuestionSurface title="서버 문답을 열 수 없어요." label="문답 열기 실패">
            <p role="alert" className={styles.waitError}>{errorMessage(error)}</p>
            <GridButton variant="primary" onClick={retry}>다시 시도</GridButton>
          </QuestionSurface>}
      </GridScreen>
    </div>}
  </div>
}
