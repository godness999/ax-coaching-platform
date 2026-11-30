import LogoutButton from '../../pages/auth/LogoutButton.jsx'
import { useEffect, useState } from 'react'
import { Link, Navigate, Outlet, useLocation, useNavigationType } from 'react-router-dom'
import { getQuestionStage, questionStages, questionWelcomePath } from '../../app/navigation'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { describeQuestionPosition, resolveQuestionLocation } from '../../app/questionRoutes'
import { itemKeys, storyKeys } from '../../services/api/onboarding'
import { brandFriendly, designFriendly } from '../../app/questionContent'
import Button from '../common/Button'
import styles from './QuestionLayout.module.css'

const problems = ['failed', 'conflict', 'invalid']

// 다른 화면에 남은 저장 문제. 그 입력의 화면으로 돌아가 해결하도록 안내한다(현재 화면의 문제는 화면 안에서 보인다).
function DraftAlert({ draft, pathname, search }) {
  const { phase } = useExternal(draft)
  const story = draft.resource.startsWith('story-answer:') ? storyKeys.indexOf(draft.resource.split(':')[1]) : -1
  const owner = story < 0 ? '/questions/about' : '/questions/start'
  const here = pathname.toLowerCase().startsWith(owner) && (story < 0 || new URLSearchParams(search).get('q') === String(story) && !new URLSearchParams(search).has('view'))
  if (!problems.includes(phase) || here) return null
  const to = story < 0 ? owner + '?step=0' : owner + '?q=' + story
  return <p className={styles.notice} role="alert">
    {story < 0 ? '작가 소개' : '처음 이야기 ' + (story + 1)}에 저장하지 못한 입력이 있어요. <Link to={to}>입력 확인하기</Link>
  </p>
}

function DraftProblem({ draft, onProblem }) {
  const { phase } = useExternal(draft)
  return problems.includes(phase) ? onProblem : null
}

// 후보 항목의 고친 문장 저장 문제(다른 화면에 남은 것만). 그 항목의 확인 화면으로 안내한다.
function ChoiceAlert({ sync, pathname, search }) {
  useExternal(sync)
  const index = itemKeys.indexOf(sync.itemKey)
  const to = index === 0 ? '/questions/start?view=review' : index < 8 ? '/questions/brand?item=' + (index - 1) + '&view=review' : '/questions/design?item=' + (index - 8) + '&view=review'
  if ((pathname + search).toLowerCase() === to.toLowerCase()) return null
  const name = index === 0 ? '첫 브랜드 방향' : index < 8 ? '브랜드 · ' + brandFriendly[index - 1] : '디자인 · ' + designFriendly[index - 8]
  const alert = <p className={styles.notice} role="alert">{name}에 저장하지 못한 고친 문장이 있어요. <Link to={to}>문장 확인하기</Link></p>
  const selected = sync.item()?.selectedCandidateId
  const draft = selected ? sync.draftFor(selected) : null
  return draft ? <DraftProblem draft={draft} onProblem={alert} /> : null
}

function ProgressAlert({ progress }) {
  const { phase, message } = useExternal(progress)
  if (phase !== 'failed') return null
  return <div className={styles.notice} role="status">
    <p>{message}</p>
    <Button variant="secondary" size="small" onClick={progress.retry}>위치 다시 저장하기</Button>
  </div>
}

export default function QuestionLayout() {
  const location = useLocation()
  const navigationType = useNavigationType()
  const { data, store, stale } = useOnboarding()
  const [refreshError, setRefreshError] = useState('')
  const { pathname, search } = location
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  const welcome = path === questionWelcomePath
  const stageIndex = getQuestionStage(path)
  const stage = questionStages[stageIndex]
  const resolved = resolveQuestionLocation(pathname, search, data)
  const redirect = resolved && resolved.to !== pathname + search ? resolved : null
  // 진입·가드가 옮긴 주소(replace)는 저장된 위치에서 계산한 것이므로 다시 쓰지 않는다. 사용자가 이동한 문답 위치만 보낸다.
  const remember = !!resolved && !redirect && !resolved.missing && navigationType !== 'REPLACE'
  const progress = store.progress()

  useEffect(() => {
    if (remember) progress.remember(pathname, search)
  }, [remember, pathname, search, progress])

  // 입력을 저장한 뒤 다른 단계로 옮기면 서버 판정(D-ON-01)을 한 번 다시 읽어 가드·표시를 맞춘다(키 입력마다 읽지 않음).
  useEffect(() => {
    if (!stale) return
    let active = true
    store.refresh().then(() => { if (active) setRefreshError('') }, (error) => { if (active) setRefreshError(error.message) })
    return () => { active = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps -- 단계(경로)가 바뀔 때만 다시 읽는다.
  }, [pathname])

  if (redirect) return <Navigate to={redirect.to} replace state={redirect.notice ? { questionNotice: redirect.notice } : location.state} />

  const notice = location.state?.questionNotice
  return <div className={styles.shell}>
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    <div className={styles.sessionActions}><LogoutButton /></div>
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
      {refreshError && stale && <div className={styles.notice} role="alert">
        <p>최신 진행 상태를 확인하지 못했어요. {refreshError}</p>
        <Button variant="secondary" size="small" onClick={() => store.refresh().then(() => setRefreshError(''), (error) => setRefreshError(error.message))}>다시 확인하기</Button>
      </div>}
      {store.drafts().map((draft) => <DraftAlert key={draft.resource} draft={draft} pathname={pathname} search={search} />)}
      {store.choices().map((sync) => <ChoiceAlert key={sync.itemKey} sync={sync} pathname={pathname} search={search} />)}
      <ProgressAlert progress={progress} />
      <Outlet />
    </main>
  </div>
}
