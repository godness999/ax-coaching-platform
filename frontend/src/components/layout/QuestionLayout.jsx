import { Link, Navigate, Outlet, useLocation } from 'react-router-dom'
import { getQuestionStage, questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import { describeQuestionPosition, resolveQuestionLocation } from '../../app/questionRoutes'
import styles from './QuestionLayout.module.css'

export default function QuestionLayout() {
  const location = useLocation()
  const { data } = useOnboarding()
  const { pathname, search } = location
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  const welcome = path === questionWelcomePath
  const stageIndex = getQuestionStage(path)
  const stage = questionStages[stageIndex]
  const resolved = resolveQuestionLocation(pathname, search, data)
  const redirect = resolved && resolved.to !== pathname + search ? resolved : null

  if (redirect) return <Navigate to={redirect.to} replace state={redirect.notice ? { questionNotice: redirect.notice } : location.state} />

  const notice = location.state?.questionNotice
  return <div className={styles.shell}>
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    {!welcome && <header className={styles.header}>
      <nav className={styles.progress} aria-label="브랜드 준비 과정">
        {questionStages.map(({ path: stagePath, title }, index) => <Link key={stagePath} to={stagePath} className={styles.stage} aria-label={(index + 1) + '번째 과정: ' + title} aria-current={index === stageIndex ? 'step' : undefined}>
          <span aria-hidden="true">{index + 1}</span>
        </Link>)}
      </nav>
      <div className={styles.topline}>
        {stage && <div style={{ gridColumn: stageIndex + 1 }}>{stage.title}<small>{describeQuestionPosition(pathname, search)}</small></div>}
        {!stage && <div style={{ gridColumn: '1 / -1' }}>준비 완료<small>{describeQuestionPosition(pathname, search)}</small></div>}
      </div>
    </header>}
    <main id="main-content" tabIndex={-1} className={welcome ? styles.welcome : styles.main}>
      {notice && !welcome && <p className={styles.notice} role="status">{notice}</p>}
      <Outlet />
    </main>
  </div>
}
