import { Link, useLocation } from 'react-router-dom'
import { getManagementGroup, managementGroups } from '../../app/navigation'
import styles from './MobileNavigation.module.css'

export default function MobileNavigation() {
  const { pathname } = useLocation()
  const current = getManagementGroup(pathname)
  return <nav className={styles.navigation} aria-label="모바일 주 메뉴">
    {managementGroups.map(({ id, title, items }) => <Link key={id} to={items[0].path} aria-current={current?.id === id ? 'page' : undefined}>{title}</Link>)}
  </nav>
}
