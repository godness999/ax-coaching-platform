import { useEffect, useRef } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { cx } from './cx'
import s from './studio.module.css'

// 다른 화면으로 들어오면 문서 제목을 바꾸고 제목에 초점을 옮겨 화면 전환을 알린다.
// 같은 화면 안의 query 변경(판매 탭 등)에서는 초점을 옮기지 않는다.
function useScreenHeading(label) {
  const heading = useRef(null)
  const { pathname } = useLocation()
  useEffect(() => {
    document.title = label + ' · DEPTH'
  }, [label])
  useEffect(() => {
    heading.current?.focus({ preventScroll: true })
    window.scrollTo(0, 0)
  }, [pathname])
  return heading
}

// 첨부본 studioPage: 머리말(눈썹 글·제목·설명·행동) + 본문.
// note: 머리말 행동 버튼 바로 옆에 두는 비활성 이유(PendingNote). 머리말과 첫 본문 사이에 줄을 더하지 않으려고 버튼 묶음 안에 둔다.
export function StudioPage({ eyebrow, title, description, actions, note, children, className, docTitle }) {
  const heading = useScreenHeading(docTitle || title)
  const actionGroup = actions && <div className={s.headingActions}>{actions}</div>
  return <div className={cx(s.page, className)}>
    <header className={s.heading}>
      <div>
        {eyebrow && <span className={s.eyebrow}>{eyebrow}</span>}
        <h1 ref={heading} tabIndex={-1}>{title}</h1>
        {description && <p>{description}</p>}
      </div>
      {note ? <div className={s.headingSide}>{actionGroup}{note}</div> : actionGroup}
    </header>
    {children}
  </div>
}

// 첨부본 views.js page(): studioPage로 바꾸지 않은 원본 화면(채널 연결·사업 서류)의 가운데 머리말 + 본문 묶음.
// 원본 하위 메뉴 줄(.page-lnb)은 최종 CSS에서 숨겨져 옮기지 않았다.
export function BasePage({ title, description, actions, children, docTitle }) {
  const heading = useScreenHeading(docTitle || title)
  return <div className={cx(s.page, s.basePage)}>
    <header className={s.baseHeading}>
      <div className={s.baseCopy}>
        <h1 ref={heading} tabIndex={-1}>{title}</h1>
        {description && <p className={s.baseLead}>{description}</p>}
      </div>
      <div className={s.baseCluster}>{actions}</div>
    </header>
    <div className={s.baseSections}>{children}</div>
  </div>
}

export function Panel({ title, titleId, action, className, children, as: Tag = 'section', ...props }) {
  return <Tag className={cx(s.panel, className)} aria-labelledby={title ? titleId : undefined} {...props}>
    {title && <header className={s.panelHeading}><h2 id={titleId}>{title}</h2>{action}</header>}
    {children}
  </Tag>
}

export function Pill({ children, dark = false, className }) {
  return <span className={cx(s.pill, dark && s.pillDark, className)}>{children}</span>
}

export function ActionLink({ to, kind = 'secondary', className, children, ...props }) {
  return <Link to={to} className={cx(s.btn, s[kind], className)} {...props}>{children}</Link>
}

// 아직 실행할 수 없는 행동: 원본 위치에 비활성으로 두고 화면에 보이는 이유 문구(noteId)를 읽게 한다.
export function PendingButton({ kind = 'secondary', noteId, className, children }) {
  return <button type="button" className={cx(s.btn, s[kind], className)} disabled aria-describedby={noteId}>{children}</button>
}

// 비활성 이유. 버튼 바로 아래·옆에 짧은 한두 줄로 둔다(머리말 아래 별도 안내 상자로 두지 않는다).
export function PendingNote({ id, children, className }) {
  return <p id={id} className={cx(s.note, className)}>{children}</p>
}

// 버튼과 그 비활성 이유를 붙여 쌓는다(카드 안 버튼 + 이유).
export function PendingAction({ noteId, note, kind, className, children }) {
  return <div className={cx(s.pendingAction, className)}>
    <PendingButton kind={kind} noteId={noteId}>{children}</PendingButton>
    <PendingNote id={noteId}>{note}</PendingNote>
  </div>
}

export function EmptyState({ title, description, children }) {
  return <div className={s.empty}>
    <p className={s.emptyTitle}>{title}</p>
    {description && <p className={s.emptyDesc}>{description}</p>}
    {children}
  </div>
}

// 첨부본 studioMark: 플랫폼의 '스타일 견본' 심벌(작가님의 로고가 아니다).
export function BrandMark({ inverse = false, className }) {
  return <svg className={cx(s.mark, inverse && s.markInverse, className)} viewBox="0 0 140 140" fill="none" aria-hidden="true" focusable="false">
    <circle cx="70" cy="70" r="48" stroke="currentColor" strokeWidth="1.2" />
    <path d="M43 83V57l14 9 13-7 13 7 14-9v26c0 17-13 27-27 27S43 100 43 83Z" stroke="currentColor" strokeWidth="1.3" />
    <circle cx="58" cy="82" r="1.4" fill="currentColor" /><circle cx="82" cy="82" r="1.4" fill="currentColor" />
    <path d="M66 92q4 3 8 0" stroke="currentColor" strokeWidth="1.1" strokeLinecap="round" />
  </svg>
}

// 첨부본 studioBrandPreview: 공방 이름·견본 심벌·문장·분야로 만든 레이아웃 견본(실제 게시물이 아님).
export function Poster({ brand, text, field, dark = false, className }) {
  return <div className={cx(s.poster, dark && s.posterDark, className)}>
    <span className={s.posterBrand}>{brand}</span>
    <BrandMark inverse={dark} />
    <strong>{text}</strong>
    <span className={s.posterBottom}>{field || 'CRAFT STUDIO'} <span aria-hidden="true">↗</span></span>
  </div>
}
