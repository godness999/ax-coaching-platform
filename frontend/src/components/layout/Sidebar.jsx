import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import logo from '../../assets/brand/depth-logo.svg'
import { managementDefaultPath, managementMenus, workshopMenu } from '../../app/navigation'
import { cx } from '../studio/cx'
import { NavIcon } from '../studio/StudioIcons'
import styles from './Sidebar.module.css'

// 첨부본 workshop.js shell + workshop.css(1024px 이상): 화면 왼쪽 가장자리의 트리거에 마우스를 올리거나 초점을 두면 사이드바가 열린다.
// 원본의 hover·:focus-visible 열기에 더해 트리거 클릭·탭으로 열고, Escape·바깥 누르기·초점 이탈로 닫으며 aria-expanded로 상태를 알린다.
export default function Sidebar({ current, profile, onNotifications }) {
  const { pathname } = useLocation()
  const [open, setOpen] = useState(false)
  const [lastPath, setLastPath] = useState(pathname)
  const pinned = useRef(false)
  const quietFocus = useRef(false)
  const trigger = useRef(null)
  const panel = useRef(null)

  // 다른 화면으로 이동하면 닫는다(렌더 중 상태 보정).
  if (lastPath !== pathname) {
    setLastPath(pathname)
    if (open) setOpen(false)
  }

  useEffect(() => {
    pinned.current = false
  }, [pathname])

  useEffect(() => {
    if (!open) return undefined
    const outside = (event) => {
      if (panel.current?.contains(event.target) || trigger.current?.contains(event.target)) return
      pinned.current = false
      setOpen(false)
    }
    document.addEventListener('pointerdown', outside)
    return () => document.removeEventListener('pointerdown', outside)
  }, [open])

  function close(returnFocus) {
    pinned.current = false
    setOpen(false)
    if (returnFocus && document.activeElement !== trigger.current) {
      // Escape로 닫은 뒤 트리거로 초점을 돌려줄 때는 다시 열지 않는다.
      quietFocus.current = true
      trigger.current?.focus()
      quietFocus.current = false
    }
  }
  function leave(event) {
    const next = event.relatedTarget
    if (pinned.current || (next instanceof Node && (panel.current?.contains(next) || trigger.current?.contains(next)))) return
    if (panel.current?.contains(document.activeElement)) return
    setOpen(false)
  }
  function onKeyDown(event) {
    if (event.key === 'Escape' && open) {
      event.stopPropagation()
      close(true)
    }
  }

  return <>
    <button ref={trigger} type="button" className={styles.trigger} aria-label="주 메뉴 열기" aria-controls="management-menu" aria-expanded={open}
      onMouseEnter={() => setOpen(true)} onMouseLeave={leave} onFocus={() => { if (!quietFocus.current) setOpen(true) }} onKeyDown={onKeyDown}
      onBlur={(event) => {
        // 트리거에서 초점이 메뉴가 아닌 곳(본문 건너뛰기 링크 등)으로 가면 닫는다.
        const next = event.relatedTarget
        if (next instanceof Node && panel.current?.contains(next)) return
        pinned.current = false
        setOpen(false)
      }}
      onClick={() => {
        pinned.current = true
        setOpen(true)
        // 클릭·탭·Enter로 열면 현재 메뉴(없으면 첫 메뉴)로 초점을 옮긴다.
        requestAnimationFrame(() => (panel.current?.querySelector('[aria-current="page"]') || panel.current?.querySelector('nav a'))?.focus())
      }}>
      <span className={styles.grip} aria-hidden="true" />
    </button>
    <aside ref={panel} id="management-menu" className={cx(styles.sidebar, open && styles.open)} aria-label="관리 메뉴"
      onMouseEnter={() => setOpen(true)} onMouseLeave={leave} onFocus={() => setOpen(true)} onKeyDown={onKeyDown}
      onBlur={(event) => {
        const next = event.relatedTarget
        if (next instanceof Node && (panel.current?.contains(next) || trigger.current?.contains(next))) return
        pinned.current = false
        setOpen(false)
      }}>
      <Link className={styles.brand} to={managementDefaultPath} aria-label="DEPTH 제작">
        <img src={logo} alt="" width="4537" height="466" />
      </Link>
      <nav className={styles.navigation} aria-label="주 메뉴">
        {managementMenus.map(({ id, title, path }) => <Link key={id} to={path} className={styles.link} aria-current={current === id ? 'page' : undefined}>
          <NavIcon kind={id} className={styles.icon} /><span>{title}</span>
        </Link>)}
      </nav>
      <div className={styles.bottom}>
        <button type="button" className={styles.link} onClick={onNotifications}><span className={styles.dot} aria-hidden="true">•</span><span>알림</span></button>
        <Link to={workshopMenu.path} className={cx(styles.link, styles.entry)} aria-current={current === workshopMenu.id ? 'page' : undefined}>
          <span className={styles.avatar} aria-hidden="true">{profile.initial}</span>
          <span className={styles.entryCopy}><strong>{profile.displayName}</strong><small>공방 관리</small></span>
        </Link>
      </div>
    </aside>
  </>
}
