import { Outlet, useLocation } from 'react-router-dom'
import Sidebar from './Sidebar'
import MobileNavigation from './MobileNavigation'
import styles from './AppLayout.module.css'

export default function AppLayout() {
  const location = useLocation()
  return (
    <>
      <a className={styles.skip} href="#main-content">본문으로 이동</a>
      <aside className={styles.desktop}><Sidebar /></aside>
      <MobileNavigation key={location.key} />
      <div className={styles.content}>
        <main id="main-content" tabIndex={-1} className={styles.main}><Outlet /></main>
      </div>
    </>
  )
}
