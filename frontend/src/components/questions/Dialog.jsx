import { useEffect, useId, useRef } from 'react'
import Button from '../common/Button'
import styles from './Dialog.module.css'

// 진입 초점·내부 포커스 유지(native modal)·Esc 닫기·종료 후 원래 버튼으로 초점 복귀.
export default function Dialog({ title, children, actions, onClose, wide = false }) {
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

  return <dialog ref={dialog} className={[styles.dialog, wide && styles.wide].filter(Boolean).join(' ')} aria-labelledby={titleId}
    onCancel={(event) => { event.preventDefault(); onClose() }}>
    <header className={styles.header}>
      <h2 id={titleId} tabIndex={-1}>{title}</h2>
      <Button variant="quiet" size="small" onClick={onClose} aria-label={title + ' 닫기'}>닫기</Button>
    </header>
    <div className={styles.body}>{children}</div>
    {actions && <footer className={styles.footer}>{actions}</footer>}
  </dialog>
}
