import { useLayoutEffect, useState, useSyncExternalStore } from 'react'
import { Link, Navigate, Outlet, useLocation } from 'react-router-dom'
import { getQuestionStage, questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import { describeQuestionPosition, resolveQuestionLocation } from '../../app/questionRoutes'
import { mockFailure } from '../../services/mock/mockJobRunner'
import Button from '../common/Button'
import styles from './QuestionLayout.module.css'

const storageMessages = {
  unreadable: '기존 문답 저장 내용을 읽을 수 없어요. 기존 기록은 지우지 않고 그대로 두었으며, 지금 입력은 이 창에서만 유지돼요.',
  newer: '더 새로운 버전에서 저장한 문답 기록이 있어요. 기존 기록을 덮어쓰지 않도록 지금 입력은 이 창에서만 유지돼요.',
  unavailable: '문답을 이 브라우저에 저장할 수 없어요. 새로고침하거나 창을 닫으면 저장되지 않은 입력이 사라질 수 있어요.',
}

function StorageWarning({ error, store }) {
  const [failed, setFailed] = useState(false)
  return <div className={styles.storageWarning} role="alert">
    <p>{storageMessages[error]}</p>
    {(error === 'unreadable' || error === 'newer') && <>
      <Button variant="secondary" size="small" onClick={() => setFailed(!store.preserveAndResume())}>기존 기록을 따로 보관하고 새로 저장하기</Button>
      {failed && <p>기존 기록을 따로 보관하지 못해 저장을 시작하지 않았어요.</p>}
    </>}
  </div>
}

function DemoTools() {
  const failNext = useSyncExternalStore(mockFailure.subscribe, mockFailure.get)
  return <footer className={styles.footer}>
    <p>문답은 이 브라우저에 시연용으로 저장돼요. 브라우저 데이터를 지우면 사라지며, 정리·제안은 실제 AI가 아닌 모의 결과예요.</p>
    <details className={styles.tools}>
      <summary>시연 도구</summary>
      <label><input type="checkbox" checked={failNext} onChange={(event) => mockFailure.set(event.target.checked)} /> 다음 모의 생성을 한 번 실패로 처리하기</label>
    </details>
  </footer>
}

export default function QuestionLayout() {
  const location = useLocation()
  const { data, store, rememberQuestionPath, storageError } = useOnboarding()
  const { pathname, search } = location
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  const welcome = path === questionWelcomePath
  const stageIndex = getQuestionStage(path)
  const stage = questionStages[stageIndex]
  const resolved = resolveQuestionLocation(pathname, search, data)
  const redirect = resolved && resolved.to !== pathname + search ? resolved : null
  const remember = !!resolved && !redirect && !resolved.missing

  useLayoutEffect(() => {
    if (remember) rememberQuestionPath(pathname, search)
  }, [remember, pathname, search, rememberQuestionPath])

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
      {storageError && <StorageWarning error={storageError} store={store} />}
      {notice && !welcome && <p className={styles.notice} role="status">{notice}</p>}
      <Outlet />
      {!welcome && <DemoTools />}
    </main>
  </div>
}
