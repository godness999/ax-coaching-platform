import { Link, Outlet, useLocation } from 'react-router-dom'
import { getQuestionStage, questionStages } from '../../app/navigation'
import styles from './QuestionLayout.module.css'

export default function QuestionLayout() {
  const { pathname } = useLocation()
  const welcome = pathname.replace(/\/+$/, '') === '/questions/welcome'
  const stage = getQuestionStage(pathname)
  const checkpoint = pathname.startsWith('/questions/checkpoint/')
  return <div className={styles.shell}>
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    {!welcome && <header className={styles.header}>
      <nav className={styles.progress} aria-label="브랜드 준비 과정 (화면 미리보기)">
        {questionStages.map(({ path, title }, index) => <Link key={path} to={path} className={styles.stage} aria-label={(index + 1) + '번째 과정: ' + title} aria-current={index === stage ? 'step' : undefined}>
          <span aria-hidden="true">{index + 1}</span>
        </Link>)}
      </nav>
      <div className={styles.topline}>
        {stage >= 0 && <div style={{ gridColumn: stage + 1 }}>{questionStages[stage].title}<small>{checkpoint ? '정리·확인' : '화면 미리보기'}</small></div>}
      </div>
    </header>}
    <main id="main-content" tabIndex={-1} className={welcome ? styles.welcome : styles.main}><Outlet /></main>
  </div>
}
