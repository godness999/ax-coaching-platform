// 첨부본 task-design.js designIcon의 선 아이콘 중 제작 작업 화면에서 쓰는 것
const paths = {
  check: 'M7 17l7 7L28 9',
  work: 'M6 8h22v21H6z M12 8V4h10v4 M6 16h22 M14 16v4h6v-4',
  // 6단계 활용 선택지(원본 focus-project-use: download·send·save)
  download: 'M17 4v17 M10 14l7 7 7-7 M6 22v7h22v-7',
  send: 'M4 15L30 4 20 30l-5-10z M15 20L30 4',
  save: 'M7 4h20v26L17 23 7 30z',
}

export default function WorkIcon({ kind }) {
  return <svg viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d={paths[kind]} />
  </svg>
}
