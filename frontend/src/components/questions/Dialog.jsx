import { useEffect, useId, useRef } from 'react'
import Button from '../common/Button'
import styles from './Dialog.module.css'

// 진입 초점·내부 포커스 유지(native modal)·Esc 닫기·종료 후 원래 버튼으로 초점 복귀.
// 대화상자는 React Portal이 아니라 호출한 자리에서 렌더링되는 네이티브 <dialog>라 DOM 상속으로 호출 영역의 테마(data-depth-theme)를 그대로 받는다.
// compact: 원본 패널 대화상자(알림·공방 설정·도움)의 540px 크기와 여백. 다른 대화상자의 크기는 바꾸지 않는다.
// theme: 호출 영역의 테마와 다르게 열어야 할 때만 'onboarding'|'main'|'legacy'를 직접 지정한다. 생략하면 상속에 맡긴다.
export default function Dialog({ title, children, actions, onClose, wide = false, compact = false, theme }) {
  const dialog = useRef(null)
  const titleId = useId()
  const origin = useRef(null)

  useEffect(() => {
    const element = dialog.current
    if (!origin.current) origin.current = document.activeElement
    element.showModal()
    element.querySelector('h2')?.focus({ preventScroll: true })
    return () => {
      if (element.open) element.close()
      setTimeout(() => { if (origin.current?.isConnected) origin.current.focus({ preventScroll: true }) }, 0)
    }
  }, [])

  return <dialog ref={dialog} className={[styles.dialog, wide && styles.wide, compact && styles.compact].filter(Boolean).join(' ')} aria-labelledby={titleId} data-depth-theme={theme}
    onCancel={(event) => { event.preventDefault(); onClose() }}>
    <header className={styles.header}>
      <h2 id={titleId} tabIndex={-1}>{title}</h2>
      <Button variant="quiet" size="small" onClick={onClose} aria-label={title + ' 닫기'}>닫기</Button>
    </header>
    <div className={styles.body}>{children}</div>
    {actions && <footer className={styles.footer}>{actions}</footer>}
  </dialog>
}
