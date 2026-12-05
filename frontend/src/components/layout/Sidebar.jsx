import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { managementMenus, managementWideQuery, workshopMenu, workshopPath } from '../../app/navigation'
import BrandLogo from '../brand/BrandLogo'
import { cx } from '../studio/cx'
import { NavIcon } from '../studio/StudioIcons'
import styles from './Sidebar.module.css'

const menus = [...managementMenus, workshopMenu]

// v28 MAIN 왼쪽 메뉴(701px 이상). 기본은 닫혀 있고 화면 왼쪽 가운데 트리거에 마우스를 올리거나 트리거를 눌러 연다.
// - 마우스: 트리거와 메뉴를 하나로 이어진 영역으로 보고, 둘 다 벗어나는 순간(창 이탈 포함) 초점·링크 클릭 여부와 관계없이 즉시 닫는다.
// - 키보드: 트리거는 Tab으로 닿아 Enter/Space로 열고 닫는다. 열리면 다음 Tab이 링크를 차례로 지나고, 메뉴 밖으로 나가면 닫는다.
//   Escape는 닫고 트리거로 초점을 돌려준다(초점만으로는 열리지 않아 다시 열리지 않는다).
// - 터치: 트리거를 눌러 열고 바깥을 누르거나 Escape로 닫는다. 화면 이동·뷰포트 분기 변화에서는 항상 닫는다.
// 닫힌 메뉴는 inert·aria-hidden이라 포인터와 키보드가 즉시 차단된다. 본문은 메뉴가 겹쳐 열려도 움직이지 않는다.
export default function Sidebar({ current }) {
  const { pathname } = useLocation()
  const [open, setOpen] = useState(false)
  const [lastPath, setLastPath] = useState(pathname)
  const trigger = useRef(null)
  const panel = useRef(null)

  // 다른 화면으로 이동하면 닫는다(렌더 중 상태 보정).
  if (lastPath !== pathname) {
    setLastPath(pathname)
    if (open) setOpen(false)
  }

  const inside = (node) => node instanceof Node && Boolean(panel.current?.contains(node) || trigger.current?.contains(node))

  useEffect(() => {
    const query = window.matchMedia(managementWideQuery)
    const reset = () => setOpen(false)
    query.addEventListener('change', reset)
    return () => query.removeEventListener('change', reset)
  }, [])

  useEffect(() => {
    if (!open) return undefined
    const outside = (event) => { if (!inside(event.target)) setOpen(false) }
    const close = () => setOpen(false)
    document.addEventListener('pointerdown', outside)
    window.addEventListener('blur', close)
    return () => {
      document.removeEventListener('pointerdown', outside)
      window.removeEventListener('blur', close)
    }
  }, [open])

  function onPointerEnter(event) { if (event.pointerType !== 'touch') setOpen(true) }
  function onPointerLeave(event) {
    if (event.pointerType === 'touch' || inside(event.relatedTarget)) return
    setOpen(false)
  }
  function onBlur(event) {
    // 초점이 메뉴·트리거 밖의 요소로 옮겨 가면 닫는다. 창 밖으로 나가는 경우(relatedTarget 없음)는 window blur가 처리한다.
    if (event.relatedTarget && !inside(event.relatedTarget)) setOpen(false)
  }
  function onKeyDown(event) {
    if (event.key !== 'Escape' || !open) return
    event.stopPropagation()
    setOpen(false)
    trigger.current?.focus()
  }

  return <>
    <button ref={trigger} type="button" className={styles.trigger} aria-label="주 메뉴 열기" aria-controls="management-menu" aria-expanded={open}
      onPointerEnter={onPointerEnter} onPointerLeave={onPointerLeave} onBlur={onBlur} onKeyDown={onKeyDown}
      onClick={(event) => setOpen((now) => (event.detail === 0 ? !now : true))}>
      <span className={styles.grip} aria-hidden="true" />
    </button>
    <aside ref={panel} id="management-menu" className={cx(styles.sidebar, open && styles.open)} aria-label="관리 메뉴" aria-hidden={open ? undefined : true} inert={!open}
      onPointerEnter={onPointerEnter} onPointerLeave={onPointerLeave} onBlur={onBlur} onKeyDown={onKeyDown}>
      <div className={styles.brand}><BrandLogo to="/work" /></div>
      <nav className={styles.navigation} aria-label="주 메뉴">
        {menus.map(({ id, title, path }) => <Link key={id} to={path} className={styles.link} aria-current={current === id ? 'page' : undefined}>
          <NavIcon kind={id} className={styles.icon} /><span>{title}</span>
        </Link>)}
      </nav>
      <Link to={workshopPath + '?panel=help'} className={styles.help}>도움이 필요해요</Link>
    </aside>
  </>
}
