import { useSyncExternalStore } from 'react'
import { viewportMetrics } from './gridSpec'

// 원본 question-grid.js syncScale: 창 크기가 바뀌면 --wf-scale·--wf-frame-height를 다시 계산한다.
// 원본은 innerWidth를 쓰지만, EX-06 높이 하한으로 세로 스크롤 막대가 생겨도 가로 넘침이 없도록 문서 폭(clientWidth)을 쓴다.
// 세로 스크롤 막대가 없는 일반 크기에서는 두 값이 같다.
function read() {
  if (typeof window === 'undefined') return '1920x1080'
  return (document.documentElement.clientWidth || window.innerWidth) + 'x' + window.innerHeight
}

function subscribe(callback) {
  window.addEventListener('resize', callback)
  return () => window.removeEventListener('resize', callback)
}

export default function useGridViewport() {
  const size = useSyncExternalStore(subscribe, read, read)
  const [width, height] = size.split('x').map(Number)
  return { width, height, ...viewportMetrics(width, height) }
}
