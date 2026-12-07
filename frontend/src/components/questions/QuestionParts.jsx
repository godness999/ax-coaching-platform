import { GridAlerts, GridContent, GridDescription, GridTitle } from '../grid/GridCanvas'
import GridNavigation from '../grid/GridNavigation'
import { useQuestionShell } from './questionShell'
import styles from './Question.module.css'

// UI-R2: 문답 화면 하나의 슬롯 배치(원본 12×12 그리드). 제목 → 설명·이동 → 본문을 같은 캔버스에 둔다.
// 이 컴포넌트는 배치만 맡는다. 이동·저장·검증은 호출 화면이 넘긴 핸들러가 그대로 한다.
//   previous·next: { label, onClick, disabled, busy, type, describedBy } — 원형 화살표(접근 가능한 이름은 label).
//   skip: { label, onClick } — '이 질문은 나중에 답할게요'처럼 가운데에 두는 건너뛰기.
//   use: 설명 한 줄. 건너뛰기가 없으면 원본처럼 내비게이션 가운데에, 있으면 제목 아래 설명 슬롯에 둔다.
//   kind: form|textarea|choices|review|document|map|photo|intro|slider (원본 kind). wide는 선택지 폭(8열)을 쓴다.
//   alerts: 본문 맨 위에 항상 보일 상태·오류(저장 상태, 충돌, 실패 안내).
export function QuestionSurface({ title, use, skip, children, label, wide = false, kind, previous, next, navLabel = '질문 이동', alerts }) {
  const shell = useQuestionShell()
  const bodyKind = kind ?? (wide ? 'choices' : 'form')
  const navigation = Boolean(previous || next || skip)
  const asNote = navigation && !skip && use
  return <>
    <GridTitle>{title}</GridTitle>
    {navigation && <GridNavigation label={navLabel} previous={previous} next={next} skip={skip} note={asNote ? use : undefined} />}
    {use && !asNote && <GridDescription>{use}</GridDescription>}
    <GridContent kind={bodyKind} aria-label={label || title}>
      <GridAlerts>{shell}{alerts}</GridAlerts>
      {children}
    </GridContent>
  </>
}

export function ContextDetails({ summary, children }) {
  return <details className={styles.context}><summary>{summary}</summary><div>{children}</div></details>
}

export function Notice({ tone = 'hint', children, role }) {
  return <p className={styles[tone]} role={role}>{children}</p>
}

export function QuestionTools({ children }) {
  return <div className={styles.tools}>{children}</div>
}
