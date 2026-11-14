import { useEffect, useRef } from 'react'
import { useLocation } from 'react-router-dom'
import styles from './PageHeader.module.css'

export default function PageHeader({ title, description }) {
  const heading = useRef(null)
  const location = useLocation()
  useEffect(() => {
    document.title = title + ' · IEUM'
    heading.current?.focus({ preventScroll: true })
    window.scrollTo(0, 0)
  }, [location.key, title])
  return (
    <header className={styles.header}>
      <p className={styles.eyebrow}>작업을 잇는 공간</p>
      <h1 ref={heading} tabIndex={-1}>{title}</h1>
      <p className={styles.description}>{description}</p>
    </header>
  )
}
