// DEPTH v28 원본 인라인 SVG를 그대로 옮긴다(장식용, aria-hidden).

// question-grid.js arrow()·main-v25.js focusShell navButton: 24 상자, 선 1.8, 둥근 끝.
export function GridArrowIcon({ direction = 'next' }) {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">
    <path d={direction === 'previous' ? 'M14 6l-6 6 6 6' : 'M10 6l6 6-6 6'} fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
}

// main-v25.js mxArrow: 링크·푸터의 오른쪽 화살표(.mx-shell svg 선 1.5).
export function GridLinkArrowIcon() {
  return <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M5 12h14m-5-5 5 5-5 5" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" /></svg>
}

// task-design.js designIcon('check'): 작업 선택지의 선택 표시(34 상자, 선 1.25).
export function GridCheckIcon() {
  return <svg viewBox="0 0 34 34" aria-hidden="true" focusable="false"><path d="M7 17l7 7L28 9" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" /></svg>
}

// question-fields.js questionRefreshButton: '다시 준비' 아이콘(18px, 선 1.7).
export function GridRefreshIcon() {
  return <svg viewBox="0 0 24 24" width="18" height="18" aria-hidden="true" focusable="false" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round"><path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8" /><path d="M3 3v5h5" /></svg>
}
