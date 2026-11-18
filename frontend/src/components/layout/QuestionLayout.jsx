import { useLayoutEffect } from 'react'
import { Link, Outlet, useLocation } from 'react-router-dom'
import { getQuestionStage, questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import styles from './QuestionLayout.module.css'

export default function QuestionLayout() {
  const { pathname } = useLocation()
  const { rememberQuestionPath, storageError } = useOnboarding()
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  const welcome = path === questionWelcomePath
  const stageIndex = getQuestionStage(path)
  const stage = questionStages[stageIndex]
  const checkpoint = path.startsWith('/questions/checkpoint/')

  useLayoutEffect(() => {
    rememberQuestionPath(pathname)
  }, [pathname, rememberQuestionPath])

  return <div className={styles.shell}>
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    {!welcome && <header className={styles.header}>
      <nav className={styles.progress} aria-label="브랜드 준비 과정">
          {questionStages.map(({ path, title }, index) => <Link key={path} to={path} className={styles.stage} aria-label={(index + 1) + '번째 과정: ' + title} aria-current={index === stageIndex ? 'step' : undefined}>
          <span aria-hidden="true">{index + 1}</span>
        </Link>)}
      </nav>
      <div className={styles.topline}>
        {stage && <div style={{ gridColumn: stageIndex + 1 }}>{stage.title}<small>{checkpoint ? '정리·확인' : stage.id === 'about' ? '기본 정보' : '화면 미리보기'}</small></div>}
      </div>
    </header>}
    <main id="main-content" tabIndex={-1} className={welcome ? styles.welcome : styles.main}>
      {storageError && <p className={styles.storageWarning} role="alert">
        {storageError === 'unreadable' ? '기존 문답 저장 내용을 읽을 수 없어요. 기존 기록은 보존되며, 새 입력은 이 브라우저에 저장되지 않아요.' : '문답을 이 브라우저에 저장할 수 없어요. 새로고침하거나 창을 닫으면 저장되지 않은 입력이 사라질 수 있어요.'}
      </p>}
      <Outlet />
    </main>
  </div>
}
