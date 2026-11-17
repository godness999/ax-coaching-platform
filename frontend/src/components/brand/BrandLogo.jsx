import { Link } from 'react-router-dom'
import logo from '../../assets/brand/depth-logo.svg'
import styles from './BrandLogo.module.css'

export default function BrandLogo({ to = '/', inverse = false, onClick }) {
  return <Link to={to} aria-label={to === '/home' ? 'DEPTH 관리 홈' : 'DEPTH 소개'} onClick={onClick} className={styles.link}>
    <img src={logo} alt="" width="4537" height="466" className={inverse ? styles.inverse : undefined} />
  </Link>
}
