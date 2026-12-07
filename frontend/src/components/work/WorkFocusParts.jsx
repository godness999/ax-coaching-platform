import focus from './WorkFocus.module.css'
import WorkIcon from './WorkIcons'

export function WorkDocumentPaper({ label, revisionNo, children }) {
  return <article className={focus.copy} aria-label={label}>
    <header className={focus.paperHeading}>
      <WorkIcon kind="document" />
      <span>{label}</span>
      {revisionNo != null && <strong>v{revisionNo}</strong>}
    </header>
    {children}
  </article>
}

// 집중 작업 화면의 요약 목록(원본 .focus-summary)과 펼침(원본 .focus-more)
export function Summary({ rows }) {
  return <dl className={focus.summary}>
    {rows.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || '아직 없어요'}</dd></div>)}
  </dl>
}

export function More({ label, children }) {
  return <details className={focus.more}><summary>{label}</summary><div>{children}</div></details>
}
