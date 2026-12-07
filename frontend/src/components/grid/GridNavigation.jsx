import { Link } from 'react-router-dom'
import { GridSlot } from './GridCanvas'
import { useGrid } from './gridContext'
import { GridArrowIcon } from './GridIcons'
import styles from './Grid.module.css'

// 원본 .wf-navigation: [이전 화살표 | 가운데 | 다음 화살표]. 문답 26px, 작업 화면 768px 이상 40px의 흰 원형 버튼.
// previous·next: { label, onClick, disabled, busy, type, describedBy, to, form }
//   label은 원형 버튼의 접근 가능한 이름(aria-label)과 툴팁(title)이 된다. 원본처럼 화면에 글자는 보이지 않는다.
//   onClick·disabled·busy는 호출 화면의 기존 핸들러·상태를 그대로 받는다(이 컴포넌트는 이동을 판단하지 않는다).
// skip: 가운데 링크·버튼 { label, to, onClick } (예: '나중에 이어하기', '이 질문은 나중에 답할게요').
// note: 가운데 설명(문답에서 건너뛰기가 없을 때 원본은 설명을 가운데에 둔다).
function Arrow({ direction, action, fallbackLabel, placeholder }) {
  if (!action) {
    // 원본 question-grid.js arrow(): 버튼이 없으면 같은 자리에 비활성 버튼을 둔다(문답). 작업 화면의 빈 다음 칸은 빈 span.
    if (!placeholder) return <span aria-hidden="true" />
    return <button type="button" className={styles.arrow} data-grid-part="arrow" data-direction={direction} disabled aria-label={fallbackLabel} title={fallbackLabel}><GridArrowIcon direction={direction} /></button>
  }
  const { label, onClick, disabled, busy, type = 'button', describedBy, to, form } = action
  const common = {
    className: styles.arrow, 'data-grid-part': 'arrow', 'data-direction': direction, 'aria-label': label, title: label,
    'aria-busy': busy || undefined, 'aria-describedby': describedBy,
  }
  if (to && !disabled) return <Link to={to} onClick={onClick} {...common}><GridArrowIcon direction={direction} /></Link>
  return <button type={type} form={form} onClick={onClick} disabled={disabled} {...common}><GridArrowIcon direction={direction} /></button>
}

function Center({ skip, note }) {
  if (note) return <div className={styles.navCenter}><p className={styles.note} data-grid-part="note" data-grid-desc="">{note}</p></div>
  if (!skip) return <div className={styles.navCenter} />
  const { label, to, onClick, describedBy, disabled } = skip
  return <div className={styles.navCenter}>
    {to
      ? <Link className={styles.skip} data-grid-part="skip" to={to} onClick={onClick} aria-describedby={describedBy}>{label}</Link>
      : <button type="button" className={styles.skip} data-grid-part="skip" onClick={onClick} disabled={disabled} aria-describedby={describedBy}>{label}</button>}
  </div>
}

export default function GridNavigation({ previous, next, skip, note, label = '단계 이동', className }) {
  const { variant } = useGrid()
  // 원본 layout(): 가운데에 건너뛰기가 없고 설명이 들어가면 내비게이션을 5행 위쪽에 붙인다.
  const centerKind = note ? 'description' : skip ? 'skip' : undefined
  const selfY = variant === 'question' && !skip ? 'start' : undefined
  return <GridSlot role="navigation" as="nav" selfY={selfY} aria-label={label} className={[styles.navigation, className].filter(Boolean).join(' ')} data-center-kind={centerKind}>
    <Arrow direction="previous" action={previous} fallbackLabel="이전으로" placeholder />
    <Center skip={skip} note={note} />
    <Arrow direction="next" action={next} fallbackLabel="다음으로" placeholder={variant === 'question'} />
  </GridSlot>
}
