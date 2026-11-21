import { Link } from 'react-router-dom'
import { managementMenus, workshopMenu } from '../../app/navigation'
import { NavIcon } from '../studio/StudioIcons'
import styles from './MobileNavigation.module.css'

// 첨부본 workshop.js의 하단 메뉴(1023px 이하): 제작·발행·판매·기회와 공방.
export default function MobileNavigation({ current }) {
  return <nav className={styles.navigation} aria-label="모바일 주 메뉴">
    {[...managementMenus, workshopMenu].map(({ id, title, path }) => <Link key={id} to={path} aria-current={current === id ? 'page' : undefined}>
      <NavIcon kind={id} className={styles.icon} /><span>{title}</span>
    </Link>)}
  </nav>
}
