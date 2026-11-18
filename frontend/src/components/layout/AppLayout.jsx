import { NavLink, Outlet, useLocation } from 'react-router-dom'
import Sidebar from './Sidebar'
import MobileNavigation from './MobileNavigation'
import BrandLogo from '../brand/BrandLogo'
import { auxiliaryPages, getManagementGroup } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import LinkButton from '../common/LinkButton'
import StatusBadge from '../common/StatusBadge'
import styles from './AppLayout.module.css'

export default function AppLayout() {
  const { pathname } = useLocation()
  const { resumePath } = useOnboarding()
  const group = getManagementGroup(pathname)
  const auxiliary = auxiliaryPages.find(({ path }) => pathname === path || pathname.startsWith(path + '/'))
  return <div className={styles.shell}>
    <a className="skip-link" href="#main-content">본문으로 이동</a>
    <aside className={styles.desktop}><Sidebar /></aside>
    <header className={styles.topbar}>
      <div className={styles.path}><BrandLogo to="/home" /><span>/ {group?.title || auxiliary?.title || '작업 공간'}</span></div>
      <nav className={styles.utilities} aria-label="보조 메뉴">
        <NavLink to="/settings/channels">설정</NavLink>
        <NavLink to="/help/inquiries">도움</NavLink>
      </nav>
    </header>
    <main id="main-content" tabIndex={-1} className={styles.main}>
      <div className={styles.modebar}>
        <div className={styles.modeStatus}><StatusBadge>관리 화면</StatusBadge><span>자료·작업·성과를 관리해요. 문답 자료는 이 브라우저에 시연용으로 저장돼 있어요.</span></div>
        <LinkButton to={resumePath} size="small">브랜드 질문 이어하기</LinkButton>
      </div>
      {group && group.id !== 'home' && <nav className={styles.subnav} aria-label={group.title + ' 하위 메뉴'}>
        {group.items.map(({ path, title }) => <NavLink key={path} to={path} end={path === '/work'}>{title}</NavLink>)}
      </nav>}
      {pathname.startsWith('/settings/') && <nav className={styles.subnav} aria-label="설정 하위 메뉴">
        {auxiliaryPages.filter(({ path }) => path.startsWith('/settings/')).map(({ path, title }) => <NavLink key={path} to={path}>{title}</NavLink>)}
      </nav>}
      <Outlet />
    </main>
    <MobileNavigation />
  </div>
}
