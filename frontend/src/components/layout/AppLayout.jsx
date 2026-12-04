import { useState } from 'react'
import { Outlet, useLocation } from 'react-router-dom'
import { getManagementMenu } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import { workshopProfile } from '../../app/studioModel'
import LogoutButton from '../../pages/auth/LogoutButton.jsx'
import Button from '../common/Button'
import Dialog from '../questions/Dialog'
import Sidebar from './Sidebar'
import MobileNavigation from './MobileNavigation'
import styles from './AppLayout.module.css'

// 첨부본 최종 관리 셸(studio-shell): 1024px 이상은 가장자리 트리거로 여는 사이드바,
// 1023px 이하는 하단 메뉴를 쓴다. 집중 작업 화면(/work/new, /work/projects/:id)은 이 셸 밖에서 연다.
export default function AppLayout() {
  const { pathname } = useLocation()
  const { data } = useOnboarding()
  const [notifications, setNotifications] = useState(false)
  const current = getManagementMenu(pathname)
  const profile = workshopProfile(data)
  return <div className={styles.shell}>
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    <Sidebar current={current} profile={profile} onNotifications={() => setNotifications(true)} />
    <div className={styles.sessionActions}><LogoutButton /></div>
    <main id="main-content" tabIndex={-1} className={styles.main}>
      <Outlet />
    </main>
    <MobileNavigation current={current} />
    {notifications && <Dialog title="알림" onClose={() => setNotifications(false)} actions={<Button onClick={() => setNotifications(false)}>닫기</Button>}>
      <p className={styles.dialogText}>새 알림이 없어요.</p>
      <p className={styles.dialogNote}>발행 일정·승인 요청·채널 연결 상태 알림은 해당 기능을 연결한 뒤 이곳에 모여요.</p>
    </Dialog>}
  </div>
}
