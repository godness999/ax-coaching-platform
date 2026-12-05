import { Link } from 'react-router-dom'
import { managementMenus, workshopMenu } from '../../app/navigation'
import { NavIcon } from '../studio/StudioIcons'
import styles from './MobileNavigation.module.css'

// v28 MAIN 하단 메뉴(700px 이하): 제작·발행·판매·기회와 공방. 홈 메뉴는 UI-4B에서 홈과 함께 더한다.
export default function MobileNavigation({ current }) {
  return <nav className={styles.navigation} aria-label="모바일 주 메뉴">
    {[...managementMenus, workshopMenu].map(({ id, title, path }) => <Link key={id} to={path} aria-current={current === id ? 'page' : undefined}>
      <NavIcon kind={id} className={styles.icon} /><span>{title}</span>
    </Link>)}
  </nav>
}
