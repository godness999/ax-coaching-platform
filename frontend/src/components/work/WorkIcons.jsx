// 첨부본 task-design.js designIcon의 선 아이콘 중 제작 작업 화면에서 쓰는 것
const paths = {
  check: 'M7 17l7 7L28 9',
  work: 'M6 8h22v21H6z M12 8V4h10v4 M6 16h22 M14 16v4h6v-4',
}

export default function WorkIcon({ kind }) {
  return <svg viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d={paths[kind]} />
  </svg>
}
