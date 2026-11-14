import { useEffect, useRef, useState } from 'react'
import Sidebar from './Sidebar'
import Icon from '../common/Icon'
import styles from './MobileNavigation.module.css'

export default function MobileNavigation() {
  const dialog = useRef(null)
  const trigger = useRef(null)
  const closeButton = useRef(null)
  const [open, setOpen] = useState(false)

  function closeMenu(restoreFocus = true) {
    dialog.current?.close()
    setOpen(false)
    if (restoreFocus) trigger.current?.focus()
  }

  useEffect(() => {
    if (!open) return
    const modal = dialog.current
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    modal.showModal()
    closeButton.current?.focus()
    const breakpoint = window.matchMedia('(min-width: 761px)')
    function onResize(event) {
      if (event.matches) {
        modal.close()
        setOpen(false)
        document.querySelector('main h1')?.focus({ preventScroll: true })
      }
    }
    breakpoint.addEventListener('change', onResize)
    return () => {
      modal.close()
      document.body.style.overflow = previousOverflow
      breakpoint.removeEventListener('change', onResize)
    }
  }, [open])

  function trapFocus(event) {
    if (event.key !== 'Tab') return
    const items = [...dialog.current.querySelectorAll('a[href], button')]
    const first = items[0]
    const last = items.at(-1)
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault()
      first.focus()
    }
  }

  function navigate(event) {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) return
    // Close before the route commits so dialog restoration cannot steal the heading focus.
    closeMenu(false)
    document.querySelector('main h1')?.focus({ preventScroll: true })
  }

  return (
    <>
      <header className={styles.bar}>
        <button ref={trigger} type="button" className={styles.iconButton} aria-label="메뉴 열기" aria-expanded={open} aria-controls="mobile-menu" onClick={() => setOpen(true)}><Icon name="menu" /></button>
        <span>나의 작업 공간</span>
      </header>
      <dialog ref={dialog} id="mobile-menu" className={styles.dialog} aria-label="주 메뉴" onKeyDown={trapFocus} onCancel={(event) => { event.preventDefault(); closeMenu() }} onClick={(event) => { if (event.target === event.currentTarget) closeMenu() }}>
        <div className={styles.panel}>
          <button ref={closeButton} type="button" className={[styles.iconButton, styles.close].join(' ')} aria-label="메뉴 닫기" onClick={() => closeMenu()}><Icon name="close" /></button>
          <Sidebar onNavigate={navigate} />
        </div>
      </dialog>
    </>
  )
}
