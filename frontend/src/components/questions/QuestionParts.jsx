import PageHeader from '../common/PageHeader'
import styles from './Question.module.css'

export function QuestionSurface({ title, use, top, children, label, wide = false }) {
  return <div className={styles.workspace}>
    <section className={styles.surface} aria-label={label || title}>
      {top && <div className={styles.top}>{top}</div>}
      <PageHeader title={title} description={use} centered />
      <div className={wide ? styles.wideBody : styles.body}>{children}</div>
    </section>
  </div>
}

export function QuestionNav({ label = '질문 이동', children, endOnly = false }) {
  return <nav className={[styles.nav, endOnly && styles.navEnd].filter(Boolean).join(' ')} aria-label={label}>{children}</nav>
}

export function ContextDetails({ summary, children }) {
  return <details className={styles.context}><summary>{summary}</summary><div>{children}</div></details>
}

export function Notice({ tone = 'hint', children, role }) {
  return <p className={styles[tone]} role={role}>{children}</p>
}

export function QuestionTools({ children }) {
  return <div className={styles.tools}>{children}</div>
}
