import focus from './WorkFocus.module.css'

// 집중 작업 화면의 요약 목록(원본 .focus-summary)과 펼침(원본 .focus-more)
export function Summary({ rows }) {
  return <dl className={focus.summary}>
    {rows.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value || '아직 없어요'}</dd></div>)}
  </dl>
}

export function More({ label, children }) {
  return <details className={focus.more}><summary>{label}</summary><div>{children}</div></details>
}
