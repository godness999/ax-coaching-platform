// 첨부본 task-design.js designIcon의 선 아이콘 중 제작 작업 화면에서 쓰는 것
const paths = {
  check: 'M7 17l7 7L28 9',
  work: 'M6 8h22v21H6z M12 8V4h10v4 M6 16h22 M14 16v4h6v-4',
  document: 'M8 4h9l7 7v17H8z M17 4v8h7 M12 17h8 M12 22h6',
  image: 'M5 6h24v21H5z M9 22l6-7 5 5 4-4 5 6 M21 11h.01',
  web: 'M4 7h26v20H4z M4 12h26 M8 9.5h.01 M12 9.5h.01 M16 9.5h.01 M8 17h9 M8 21h6 M22 16h4v7h-4z',
  print: 'M8 5h18v24H8z M4 10h4 M4 10v20h17 M12 11h10 M12 15h6 M12 23h10',
  sales: 'M5 27h25 M8 23v-7h4v7 M17 23V9h4v14 M26 23V4',
  photo: 'M4 9h7l3-4h7l3 4h6v20H4z M23 19a6 6 0 1 1-12 0 6 6 0 0 1 12 0',
  // 6단계 활용 선택지(원본 focus-project-use: download·send·save)
  download: 'M17 4v17 M10 14l7 7 7-7 M6 22v7h22v-7',
  send: 'M4 15L30 4 20 30l-5-10z M15 20L30 4',
  save: 'M7 4h20v26L17 23 7 30z',
  archive: 'M6 9h22v19H6z M5 5h24v5H5z M14 15h6',
  vector: 'M7 25Q15 6 27 9 M5 23h4v4H5z M25 7h4v4h-4z M11 7h12 M15 5h4v4h-4z',
  copy: 'M10 10h17v20H10z M7 24H5V5h17v2 M14 16h9 M14 21h9',
}

const workTypeIcons = { DETAIL_PAGE: 'document', SNS_IMAGE: 'image', WEB_LAYOUT: 'web', PRINT: 'print' }

export default function WorkIcon({ kind }) {
  return <svg viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d={paths[workTypeIcons[kind] ?? kind]} />
  </svg>
}
