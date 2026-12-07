import { useEffect, useRef } from 'react'
import { GridAlerts, GridContent, GridDescription, GridScreen, GridTitle } from '../grid/GridCanvas'
import GridNavigation from '../grid/GridNavigation'
import { TaskProgress } from '../grid/GridProgress'
import { GridButton } from '../grid/GridParts'
import styles from './WorkFocus.module.css'

// 일반 이동(화살표)으로 충분한 다음 동작의 이름. 그 밖의 이름 있는 주 동작(내용 확인하기·확정하기·본문 작성하기 등)은
// 화살표 하나로 바꾸지 않고 본문 슬롯 맨 아래에 이름이 보이는 버튼으로 둔다(UI-R0 5장·EX-09).
const arrowLabels = ['다음으로']

// DEPTH v28 원본 main-v25.js focusShell(.mx-task)을 12×12 그리드 캔버스(GridScreen variant="task")로 옮긴 집중 작업 셸.
// 하단 고정 푸터는 없다. 진행 선(2행)·제목(4행)·설명과 화살표 내비게이션(5행)·본문(6~12행)이 원본 슬롯 자리다.
// 단계 이동 handler(back·next·onExit)·저장 상태 문구는 호출 화면이 그대로 만들어 넘기고, 이 셸은 배치만 맡는다.
// EX-09: 저장 상태·충돌·오류는 숨기지 않는다. 안내(alert)는 본문 맨 위, 저장 상태(status)와 주 동작은 본문 슬롯 맨 아래 줄에 항상 보인다.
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

  const named = next && !arrowLabels.includes(next.label)
  const clipped = workTitle && workTitle.length > 24 ? workTitle.slice(0, 24) + '…' : workTitle
  const progressName = clipped ? name + ' · ' + clipped : name
  const hasFooter = !!(status || statusAction || named)
  // v28 MAIN 집중 작업: 새 작업과 제작 0~7단계 모두 MAIN 테마를 켠다(html·body에는 걸지 않는다).
  return <GridScreen variant="task" canvasId="main-content" screen={screen} data-depth-theme="main">
    <TaskProgress name={progressName} step={step} total={total} />
    <GridTitle ref={heading}>{title}</GridTitle>
    {description && <GridDescription>{description}</GridDescription>}
    <GridNavigation label="작업 단계 이동"
      previous={back}
      next={next && !named ? next : undefined}
      skip={{ label: exitLabel, to: exitTo, onClick: onExit ? (event) => { event.preventDefault(); onExit(event.currentTarget) } : undefined }} />
    <GridContent className={styles.body}>
      <div className={styles.scroller}>
        <GridAlerts>{alert}</GridAlerts>
        {children}
      </div>
      {hasFooter && <div className={styles.footerRow} aria-label="저장 상태와 다음 동작">
        {(status || statusAction) && <div className={styles.save}>
          {status && <span className={styles.saveText} aria-live="polite">{status}</span>}
          {statusAction}
        </div>}
        {named && <GridButton variant="primary" type={next.type ?? 'button'} className={styles.mainAction} onClick={next.onClick} disabled={next.disabled}
          aria-busy={next.busy || undefined} aria-describedby={next.describedBy}>{next.label}</GridButton>}
      </div>}
    </GridContent>
  </GridScreen>
}
