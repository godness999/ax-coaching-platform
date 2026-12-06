import { useState } from 'react'
import { Link, Outlet, useLocation } from 'react-router-dom'
import { getManagementMenu, getManagementMenuTitle, managementDefaultPath, workshopMenu } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import { workshopProfile } from '../../app/studioModel'
import LogoutButton from '../../pages/auth/LogoutButton.jsx'
import BrandLogo from '../brand/BrandLogo'
import Button from '../common/Button'
import Dialog from '../questions/Dialog'
import { NavIcon } from '../studio/StudioIcons'
import Sidebar from './Sidebar'
import MobileNavigation from './MobileNavigation'
import styles from './AppLayout.module.css'

// v28 MAIN 관리 셸: 회청색 그라데이션 위에 상단 줄(현재 위치·알림·공방·로그아웃)과 본문 프레임을 두고,
// 701px 이상은 가장자리 트리거로 여는 왼쪽 메뉴, 700px 이하는 하단 메뉴를 쓴다.
// 집중 작업 화면(/work/new, /work/projects/:id)은 이 셸 밖에서 연다. 테마는 이 루트에만 걸고 html·body에는 걸지 않는다.
export default function AppLayout() {
  const { pathname } = useLocation()
  const { data } = useOnboarding()
  const [notifications, setNotifications] = useState(false)
  const [toggleSlot, setToggleSlot] = useState(null)
  const current = getManagementMenu(pathname)
  const location = getManagementMenuTitle(current)
  const profile = workshopProfile(data)
  return <div className={styles.shell} data-depth-theme="main">
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    <Sidebar current={current} toggleSlot={toggleSlot} />
    <div className={styles.frame}>
      <header className={styles.topbar}>
        <div className={styles.mobileLogo}><BrandLogo to={managementDefaultPath} /></div>
        <div className={styles.start}>
          <span ref={setToggleSlot} className={styles.toggleSlot} />
          <p className={styles.location}>
            <span>작업 공간</span>
            {location && <><i aria-hidden="true">/</i><strong>{location}</strong></>}
          </p>
        </div>
        <div className={styles.tools}>
          <button type="button" className={styles.iconButton} aria-label="알림" onClick={() => setNotifications(true)}>
            <NavIcon kind="notifications" className={styles.toolIcon} />
          </button>
          <Link to={workshopMenu.path} className={styles.profile} aria-label={profile.displayName + ' 공방 관리'} aria-current={current === workshopMenu.id ? 'page' : undefined}>
            <span className={styles.avatar} aria-hidden="true">{profile.initial}</span>
            <strong>{profile.displayName}</strong>
          </Link>
          <LogoutButton className={styles.logout} />
        </div>
      </header>
      <main id="main-content" tabIndex={-1} className={styles.main}>
        <Outlet />
      </main>
      {/* 원본 .mx-footer 문구. 원본의 시연용 '공방 자료 백업' 버튼은 옮기지 않았다(UI-R0 EX-04). */}
      <footer className={styles.footer}><span>작품과 이야기가 다음 작업으로 이어집니다.</span></footer>
    </div>
    <MobileNavigation current={current} />
    {notifications && <Dialog title="알림" compact onClose={() => setNotifications(false)} actions={<Button onClick={() => setNotifications(false)}>닫기</Button>}>
      <p className={styles.dialogText}>새 알림이 없어요.</p>
      <p className={styles.dialogNote}>발행 일정·승인 요청·채널 연결 상태 알림은 해당 기능을 연결한 뒤 이곳에 모여요.</p>
    </Dialog>}
  </div>
}
