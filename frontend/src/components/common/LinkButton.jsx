import { Link } from 'react-router-dom'
import styles from './LinkButton.module.css'

export default function LinkButton({ to, children, light = false, onClick }) {
  return <Link to={to} onClick={onClick} className={[styles.button, light && styles.light].filter(Boolean).join(' ')}>{children}</Link>
}
