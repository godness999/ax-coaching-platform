import { useEffect, useRef } from 'react'
import { Link } from 'react-router-dom'
import styles from './WorkFocus.module.css'

// 첨부본의 최종 집중 작업 화면(task-design.js가 재정의하고 workshop.js가 감싼 focusShell)을 React로 옮긴 셸.
// 관리 사이드바 없이 진행 표시·나중에 이어하기·질문·고정 하단 이동과 저장 상태를 보여준다.
export default function WorkFocusShell({ name, step = 0, total = 1, title, description, screen = 'choices', focusKey, alert, children, back, next, status, statusAction, onExit, exitTo = '/work' }) {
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
  // 여러 단계 작업은 원본 .mx-task-progress-track처럼 단계마다 점을 두고 현재 단계만 크게 그린다(지나온 단계를 완료로 표시하지 않음).
  // 점은 장식이며 위치는 progressbar 값과 숫자(01 / 08)로 알린다. 단계 이동 버튼은 두지 않는다(이동 조건은 하단 이전·다음 버튼만 따른다).
  const steps = total > 1
  // v28 MAIN 집중 작업: 새 작업(UI-5A)과 제작 0~7단계(UI-5B) 모두 MAIN 테마를 켠다(html·body에는 걸지 않는다).
  return <div className={styles.shell} data-screen={screen} data-depth-theme="main">
    <main id="main-content" className={styles.main}>
      <div className={styles.progress}>
        <span>{name}</span>
        <span><span className="sr-only">{total}단계 중 {step + 1}단계</span><span aria-hidden="true"><b>{position}</b><span className={styles.divider}>/</span>{String(total).padStart(2, '0')}</span></span>
      </div>
      <div className={styles.track} role="progressbar" aria-label="작업 진행" aria-valuemin={0} aria-valuemax={total} aria-valuenow={step + 1}
        data-kind={steps ? 'steps' : undefined} style={steps ? { '--focus-steps': total } : undefined}>
        {steps
          ? Array.from({ length: total }, (_, index) => <span key={index} data-current={index === step ? '' : undefined} />)
          : <span style={{ width: ((step + 1) / total) * 100 + '%' }} />}
      </div>
      <div className={styles.pause}>
        <Link className={styles.exit} to={exitTo} onClick={(event) => {
          if (!onExit) return
          event.preventDefault()
          onExit(event.currentTarget)
        }}>나중에 이어하기</Link>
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
          {next ? <button type="button" className={styles.next} onClick={next.onClick} disabled={next.disabled} aria-busy={next.busy || undefined} aria-describedby={next.describedBy}>{next.label}</button> : <span />}
        </nav>
        <div className={styles.save}>
          <span className={styles.saveText} aria-live="polite">{status}</span>
          {statusAction}
        </div>
      </div>
    </footer>
  </div>
}
