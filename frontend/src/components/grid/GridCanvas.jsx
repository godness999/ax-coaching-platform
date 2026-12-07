import { Children, forwardRef } from 'react'
import { GridContext, useGrid } from './gridContext'
import { GRID_MOBILE_MAX, slotFor } from './gridSpec'
import useGridViewport from './useGridViewport'
import styles from './Grid.module.css'

// 원본 question-grid.js의 wf-viewport > wf-canvas > wf-slot 구조와 main-v25.js focusShell(.mx-task)의 같은 구조를 React로 옮긴다.
// variant: 'question'(문답, 1920 캔버스 축소) | 'task'(MAIN 집중 작업, 768px 이상 실제 크기).
// 이 컴포넌트는 배치만 맡는다. 상태·저장·이동 판단은 호출하는 화면이 그대로 가진다.
export function GridScreen({ variant = 'question', screen, template, as: Canvas = 'main', canvasId, canvasLabel, className, children, ...props }) {
  const metrics = useGridViewport()
  // 원본 main-v25.css: 작업 화면은 768px 이상에서 --wf-scale:1, 높이 100dvh로 고정한다(축소 없음).
  const unscaled = variant === 'task' && metrics.width > GRID_MOBILE_MAX
  const scale = unscaled ? 1 : metrics.scale
  const frameHeight = unscaled ? metrics.viewportHeight : metrics.frameHeight
  const band = metrics.band
  return <GridContext.Provider value={{ variant, scale }}>
    <div className={[styles.screen, className].filter(Boolean).join(' ')} data-grid-variant={variant} data-screen={screen} {...props}>
      <div className={styles.viewport} style={{ '--wf-scale': scale, '--wf-frame-height': frameHeight + 'px' }} data-grid-height={band}>
        <Canvas id={canvasId} className={styles.canvas} data-grid-template={template} aria-label={canvasLabel} tabIndex={Canvas === 'main' && canvasId ? -1 : undefined}>
          {children}
        </Canvas>
      </div>
    </div>
  </GridContext.Provider>
}

// 원본 place(): 역할의 열·행·점유·정렬을 CSS 변수로 둔다. variant=task는 focusShell의 3열·8열 덮어쓰기를 따른다.
export const GridSlot = forwardRef(function GridSlot({ role, as: Element = 'div', className, style, selfY, children, ...props }, ref) {
  const { variant } = useGrid()
  const slot = slotFor(role, variant)
  const vars = {
    '--grid-column': slot.column, '--grid-columns': slot.columns, '--grid-row': slot.row, '--grid-rows': slot.rows,
    '--grid-self-x': slot.selfX, '--grid-self-y': selfY ?? slot.selfY, ...style,
  }
  // 원본 focusShell 슬롯에는 data-grid-role이 없어 모바일에서 진행 표시도 전체 폭이 된다. 문답만 역할을 남긴다.
  return <Element ref={ref} className={[styles.slot, className].filter(Boolean).join(' ')} style={vars}
    data-grid-role={variant === 'question' ? role : undefined} data-grid-slot={role} {...props}>{children}</Element>
})

// 원본 .wf-title(문답 32px, 작업 clamp(26px,1.667vw,32px), 모바일 24px). 단계가 바뀌면 호출부가 ref로 초점을 옮길 수 있다.
export const GridTitle = forwardRef(function GridTitle({ children, className, ...props }, ref) {
  return <GridSlot role="title" as="h1" ref={ref} tabIndex={-1} className={[styles.title, className].filter(Boolean).join(' ')} {...props}>{children}</GridSlot>
})

// 원본 .wf-description. 문답에서 가운데 건너뛰기가 있으면 별도 슬롯(5행 위쪽), 없으면 GridNavigation 가운데의 note로 들어간다.
export function GridDescription({ children, id, className }) {
  const long = typeof children === 'string' && children.length > 28
  return <GridSlot role="description" as="p" id={id} data-grid-desc="" data-long={long ? '' : undefined} className={[styles.description, className].filter(Boolean).join(' ')}>{children}</GridSlot>
}

// 본문 슬롯. 문답 kind: form|textarea|choices|review|document|map|photo|intro|slider (원본 kind()). role은 kind에서 정한다.
const roleOfKind = { choices: 'choices', review: 'review', photo: 'review', document: 'document', map: 'map' }
export const GridContent = forwardRef(function GridContent({ kind = 'form', as = 'section', className, children, ...props }, ref) {
  const { variant } = useGrid()
  const role = variant === 'task' ? 'content' : roleOfKind[kind] ?? 'content'
  const look = variant === 'task' ? styles.taskBody : styles.content
  return <GridSlot role={role} as={as} ref={ref} className={[look, className].filter(Boolean).join(' ')}
    data-wf-kind={variant === 'task' ? 'main-task' : kind} data-grid-content="" {...props}>{children}</GridSlot>
})

// UI-R2 EX-09 방식: 저장 상태·충돌·실패처럼 숨기면 안 되는 안내는 본문 맨 위에 항상 보인다(원본에 없는 요소).
export function GridAlerts({ children, className }) {
  if (!Children.toArray(children).length) return null
  return <div className={[styles.alerts, className].filter(Boolean).join(' ')} data-grid-alerts="">{children}</div>
}

// 입력 칸 묶음. 원본 .intro-fields·.question-b1-answer는 20px, 상품 입력(.question-product-form)은 stack='product'로 36px.
export function GridFieldStack({ stack, children, className }) {
  return <div className={[styles.fieldStack, className].filter(Boolean).join(' ')} data-stack={stack}>{children}</div>
}

// 화면 전체를 감싸는 form. 슬롯이 캔버스의 직접 자식으로 배치되도록 상자를 만들지 않는다(제출·Enter 동작은 그대로).
export function GridForm({ children, ...props }) {
  return <form className={styles.form} {...props}>{children}</form>
}
