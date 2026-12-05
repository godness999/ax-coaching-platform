import { Link } from 'react-router-dom'
import { mainMenus } from '../../app/navigation'
import { NavIcon } from '../studio/StudioIcons'
import styles from './MobileNavigation.module.css'

// v28 MAIN 하단 메뉴(700px 이하): 홈·제작·발행·판매·기회·공방 6개. 왼쪽 메뉴와 같은 목록(app/navigation.js mainMenus)을 쓴다.
export default function MobileNavigation({ current }) {
  return <nav className={styles.navigation} aria-label="모바일 주 메뉴">
    {mainMenus.map(({ id, title, path }) => <Link key={id} to={path} aria-current={current === id ? 'page' : undefined}>
      <NavIcon kind={id} className={styles.icon} /><span>{title}</span>
    </Link>)}
  </nav>
}
