import { useEffect, useRef } from 'react'
import { Link } from 'react-router-dom'
import styles from './WorkFocus.module.css'

// main-v25.js의 최종 focusShell을 바탕으로, 단계 이동은 아래 이전·다음 버튼에서 처리한다.
// 관리 사이드바 없이 진행 표시·나중에 이어하기·질문·고정 하단 이동과 저장 상태를 보여준다.
export default function WorkFocusShell({ name, workTitle, step = 0, total = 1, title, description, screen = 'choices', focusKey, alert, children, back, next, status, statusAction, onExit, exitTo = '/work', exitLabel = '나중에 이어하기' }) {
  const heading = useRef(null)

  useEffect(() => {
    document.title = title + ' · DEPTH'
  }, [title])

  // 원본 focusMove처럼 단계가 바뀌면 맨 위로 올리고 질문 제목에 초점을 둔다.
  useEffect(() => {
    window.scrollTo(0, 0)
    heading.current?.focus({ preventScroll: true })
  }, [focusKey])

  const position = String(step + 1).padStart(2, '0')
  const steps = total > 1
  // v28 MAIN 집중 작업: 새 작업(UI-5A)과 제작 0~7단계(UI-5B) 모두 MAIN 테마를 켠다(html·body에는 걸지 않는다).
  return <div className={styles.shell} data-screen={screen} data-depth-theme="main">
    <main id="main-content" className={styles.main}>
      <div className={styles.progress}>
        <span className={styles.progressTitle}>{name}{workTitle && <strong>{workTitle}</strong>}</span>
        <span><span className="sr-only">{total}단계 중 {step + 1}단계</span><span aria-hidden="true"><b>{position}</b><span className={styles.divider}>/</span>{String(total).padStart(2, '0')}</span></span>
      </div>
      <div className={styles.track} role="progressbar" aria-label="작업 진행" aria-valuemin={0} aria-valuemax={total} aria-valuenow={step + 1}
        data-kind={steps ? 'steps' : undefined} style={steps ? { '--focus-steps': total } : undefined}>
        {steps
          ? Array.from({ length: total }, (_, index) => <span key={index} data-current={index === step ? '' : undefined} data-passed={index < step ? '' : undefined} />)
          : <span style={{ width: ((step + 1) / total) * 100 + '%' }} />}
      </div>
      <div className={styles.pause}>
        <Link className={styles.exit} to={exitTo} onClick={(event) => {
          if (!onExit) return
          event.preventDefault()
          onExit(event.currentTarget)
        }}>{exitLabel}</Link>
      </div>
      <header className={styles.heading}>
        <h1 ref={heading} tabIndex={-1}>{title}</h1>
        {description && <p className={styles.description}>{description}</p>}
      </header>
      <div className={styles.body}>
        {alert}
        {children}
      </div>
    </main>
    <footer className={styles.footer} aria-label="작업 이동과 저장 상태">
      <div className={styles.footerInner}>
        <nav className={styles.nav} aria-label="작업 단계 이동">
          {back ? <button type="button" className={styles.back} onClick={back.onClick} aria-busy={back.busy || undefined}>{back.label}</button> : <span />}
          {next ? <button type={next.type ?? 'button'} className={styles.next} onClick={next.onClick} disabled={next.disabled} aria-busy={next.busy || undefined} aria-describedby={next.describedBy}>{next.label}</button> : <span />}
        </nav>
        {(status || statusAction) && <div className={styles.save}>
          {status && <span className={styles.saveText} aria-live="polite">{status}</span>}
          {statusAction}
        </div>}
      </div>
    </footer>
  </div>
}
