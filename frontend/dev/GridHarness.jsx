// UI-R1 검증 전용 진입점(개발 서버 /dev/grid-harness.html). 화면은 GridHarnessScreens.jsx.
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import '../src/index.css'
import HarnessApp from './GridHarnessScreens'

window.__gridEvents = []
createRoot(document.getElementById('root')).render(<StrictMode><HarnessApp /></StrictMode>)
