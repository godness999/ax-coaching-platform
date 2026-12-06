// DEPTH v28 원본 grid/grid-spec.json(→ question-grid-spec.js, question-grid-tokens.css)의 수치를 그대로 옮긴다.
// 원본 GRID.md: 1920×1080 기준 12열·12행, 좌우 200·상하 40·간격 20. 세로 행은 브라우저 표시 높이에 반응한다.
// 이 파일은 데이터만 담는다. 원본 프로토타입의 상태·이동 로직은 옮기지 않는다.

export const GRID_REFERENCE = { width: 1920, height: 1080 }

// 원본 viewportMetrics: 767px 이하는 축소하지 않고, 그 위는 min(너비/1920, 1)로 1920 캔버스를 축소한다.
export const GRID_MOBILE_MAX = 767

// UI-R1 EX-06 예외(원본에 없음): 뷰포트 높이가 이 값보다 낮을 때만 캔버스 높이를 이 값에 고정해 화면 전체가 세로로 스크롤된다.
// 원본은 높이 하한이 없어 행이 0까지 줄고 본문이 잘린다. 1280×720·1920×1080·390×844 등 일반 크기에서는 적용되지 않는다.
export const GRID_MIN_VIEWPORT_HEIGHT = 560

// 원본 slots. column·row는 1부터, columns·rows는 점유 수. selfX·selfY는 슬롯 자체 정렬.
export const gridSlots = {
  progress: { column: 3, row: 2, columns: 8, rows: 1, selfX: 'stretch', selfY: 'stretch' },
  title: { column: 4, row: 4, columns: 6, rows: 1, selfX: 'stretch', selfY: 'stretch' },
  description: { column: 5, row: 5, columns: 4, rows: 1, selfX: 'stretch', selfY: 'start' },
  navigation: { column: 5, row: 5, columns: 4, rows: 1, selfX: 'stretch', selfY: 'end' },
  content: { column: 4, row: 6, columns: 6, rows: 7, selfX: 'stretch', selfY: 'stretch' },
  map: { column: 4, row: 6, columns: 6, rows: 7, selfX: 'stretch', selfY: 'stretch' },
  choices: { column: 3, row: 6, columns: 8, rows: 7, selfX: 'stretch', selfY: 'stretch' },
  review: { column: 3, row: 6, columns: 8, rows: 7, selfX: 'stretch', selfY: 'stretch' },
  document: { column: 3, row: 6, columns: 8, rows: 7, selfX: 'stretch', selfY: 'stretch' },
  welcome: { column: 4, row: 4, columns: 6, rows: 3, selfX: 'stretch', selfY: 'stretch' },
  'loader-composition': { column: 5, row: 3, columns: 4, rows: 9, selfX: 'stretch', selfY: 'stretch' },
}

// 원본 main-v25.js focusShell의 slot(): 제목·설명·본문은 3열부터 8열, 내비게이션은 5열부터 4열, 모두 stretch.
const taskOverrides = {
  title: { column: 3, columns: 8 },
  description: { column: 3, columns: 8 },
  content: { column: 3, columns: 8 },
  navigation: { column: 5, columns: 4 },
}

export function slotFor(role, variant = 'question') {
  const base = gridSlots[role]
  if (!base) throw new Error('정의하지 않은 그리드 슬롯: ' + role)
  if (variant !== 'task') return base
  return { ...base, ...taskOverrides[role], selfX: 'stretch', selfY: 'stretch' }
}

// 원본 viewportMetrics(width,height) + EX-06 높이 하한.
export function viewportMetrics(width, height) {
  const scale = width <= GRID_MOBILE_MAX ? 1 : Math.min(width / GRID_REFERENCE.width, 1)
  const viewportHeight = Math.max(height, GRID_MIN_VIEWPORT_HEIGHT)
  const frameHeight = viewportHeight / scale
  // 원본 syncScale의 data-grid-height 구간.
  const band = frameHeight < 800 ? 'short' : frameHeight < 960 ? 'compact' : 'regular'
  return { scale, frameHeight, viewportHeight, band }
}

// 원본 localGrids.textarea.minimumHeight와 one-screen 맞춤 규칙(글자 0.5px씩, 하한 10px, 줄 간격 1.55배).
export const textareaFit = { minimumHeight: 88, minimumFont: 10, step: 0.5, leading: 1.55 }
