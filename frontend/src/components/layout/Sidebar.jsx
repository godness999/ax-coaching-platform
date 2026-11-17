import { Link, useLocation } from 'react-router-dom'
import BrandLogo from '../brand/BrandLogo'
import { getManagementGroup, managementGroups } from '../../app/navigation'
import styles from './Sidebar.module.css'

export default function Sidebar() {
  const { pathname } = useLocation()
  const current = getManagementGroup(pathname)
  return <div className={styles.sidebar}>
    <div className={styles.brand}><BrandLogo to="/home" inverse /></div>
    <nav className={styles.navigation} aria-label="주 메뉴">
      {managementGroups.map(({ id, title, items }, index) => <div key={id}>
        <Link to={items[0].path} aria-current={current?.id === id ? 'page' : undefined} className={styles.item}>
          <span className={styles.number} aria-hidden="true">0{index + 1}</span>{title}
        </Link>
        {current?.id === id && id !== 'home' && <div className={styles.subnav}>
          {items.map(({ path, title: label }) => <Link key={path} to={path} aria-current={pathname === path ? 'page' : undefined}>{label}</Link>)}
        </div>}
      </div>)}
    </nav>
    <div className={styles.bottom}>
      <Link to="/brand/document?panel=profile" className={styles.item}>공방 프로필</Link>
      <Link to="/questions/about" className={styles.item}>브랜드 질문 둘러보기</Link>
      <p>작품의 가치를 더 깊이</p>
    </div>
  </div>
}
