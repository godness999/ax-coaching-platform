import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router-dom'
import styles from './PageHeader.module.css'

export default function PageHeader({ title, description, eyebrow, actions, centered = false, className = '' }) {
  const heading = useRef(null)
  const location = useLocation()
  useEffect(() => {
    document.title = title.replace(/\n/g, ' ') + ' · DEPTH'
    heading.current?.focus({ preventScroll: true })
    window.scrollTo(0, 0)
  }, [location.key, title])
  return <header className={[styles.header, centered && styles.centered, className].filter(Boolean).join(' ')}>
    <div className={styles.copy}>
      {eyebrow && <p className={styles.eyebrow}>{eyebrow}</p>}
      <h1 ref={heading} tabIndex={-1}>{title}</h1>
      {description && <p className={styles.description}>{description}</p>}
    </div>
    {actions && <div className={styles.actions}>{actions}</div>}
  </header>
}
