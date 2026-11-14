import { NavLink } from 'react-router-dom'
import BrandLogo from '../brand/BrandLogo'
import Icon from '../common/Icon'
import LinkButton from '../common/LinkButton'
import styles from './Sidebar.module.css'

const navigation = [
  { to: '/', title: '홈', icon: 'home' },
  { to: '/products', title: '상품·글', icon: 'collection' },
  { to: '/funding', title: '펀딩 준비', icon: 'file' },
  { to: '/profile', title: '공방·브랜드', icon: 'profile' },
]

export default function Sidebar({ onNavigate }) {
  return (
    <div className={styles.sidebar}>
      <BrandLogo onClick={onNavigate} />
      <p className={styles.workspace}>나의 작업 공간</p>
      <LinkButton to="/products" onClick={onNavigate}><Icon name="add" />새 글 시작</LinkButton>
      <nav className={styles.navigation} aria-label="주 메뉴">
        {navigation.map(({ to, title, icon }) => (
          <NavLink key={to} to={to} end onClick={onNavigate} className={({ isActive }) => [styles.item, isActive && styles.active].filter(Boolean).join(' ')}>
            <Icon name={icon} />{title}
          </NavLink>
        ))}
      </nav>
      <p className={styles.note}>공방의 이야기에서<br />상품을 소개하는 글까지.</p>
    </div>
  )
}
