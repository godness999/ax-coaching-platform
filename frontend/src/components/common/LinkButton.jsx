import { Link } from 'react-router-dom'
import styles from './Button.module.css'

export default function LinkButton({ to, children, variant = 'secondary', size, className = '', ...props }) {
  return <Link to={to} className={[styles.button, styles[variant], styles[size], className].filter(Boolean).join(' ')} {...props}>{children}</Link>
}
