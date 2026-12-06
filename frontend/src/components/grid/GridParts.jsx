import { useId, useLayoutEffect, useRef, useState } from 'react'
import Button from '../common/Button'
import Dialog from '../questions/Dialog'
import { useGrid } from './gridContext'
import { textareaFit } from './gridSpec'
import { GridCheckIcon } from './GridIcons'
import styles from './Grid.module.css'

const join = (...names) => names.filter(Boolean).join(' ')

// 원본 본문 버튼. 문답 .wf-content .btn-primary/.btn-secondary(40px, 6px), 작업 .mx-task-body .btn(36px, 5px)은 슬롯이 정한다.
export function GridButton({ variant = 'secondary', type = 'button', className, children, ...props }) {
  return <button type={type} className={join(styles.button, className)} data-grid-part="button" data-variant={variant} {...props}>{children}</button>
}

// 원본 question-one-screen.js resizeTextarea: 본문 슬롯 남은 높이 안에서 칸을 키우고, 넘치면 글자를 0.5px씩 10px까지 줄인다.
// EX-06: 10px로도 넘치면 칸 안에서 세로 스크롤한다(원본은 잘림).
let measure = null
function measured(textarea, scale) {
  if (!measure) {
    measure = document.createElement('textarea')
    measure.tabIndex = -1
    measure.setAttribute('aria-hidden', 'true')
    document.body.append(measure)
  }
  const style = getComputedStyle(textarea)
  measure.style.cssText = 'position:fixed;left:-20000px;top:0;visibility:hidden;pointer-events:none;box-sizing:border-box;height:0;min-height:0;max-height:none;overflow:hidden;resize:none;border:1px solid transparent;white-space:pre-wrap;overflow-wrap:break-word;'
  for (const key of ['fontFamily', 'fontSize', 'fontWeight', 'lineHeight', 'letterSpacing', 'wordSpacing', 'paddingTop', 'paddingBottom', 'paddingLeft', 'paddingRight']) measure.style[key] = style[key]
  measure.style.width = textarea.getBoundingClientRect().width / scale + 'px'
  measure.value = textarea.value
  return measure.scrollHeight
}

function useFitTextarea(ref, value, enabled) {
  const { variant, scale } = useGrid()
  useLayoutEffect(() => {
    const textarea = ref.current
    if (!enabled || !textarea) return undefined
    const fit = () => {
      const body = textarea.closest('[data-grid-content]')
      if (!body || !textarea.getBoundingClientRect().width) return
      const top = textarea.getBoundingClientRect().top
      // 원본: 본문 아래쪽 형제(도구·버튼·'+' 상세)와 도움말 높이만큼 남긴다(문답 +10, 작업 +20).
      let reserve = 12
      const gap = variant === 'task' ? 20 : 10
      for (const node of body.children) {
        if (node.contains(textarea) || node.hidden) continue
        const rect = node.getBoundingClientRect()
        if (rect.top >= top) reserve += rect.height / scale + gap
      }
      textarea.closest('[data-grid-field]')?.querySelectorAll('[data-grid-help]').forEach((node) => { reserve += node.getBoundingClientRect().height / scale + 10 })
      const capacity = Math.max(textareaFit.minimumHeight, Math.floor((body.getBoundingClientRect().bottom - top) / scale - reserve))
      textarea.style.fontSize = ''
      textarea.style.lineHeight = ''
      let font = parseFloat(getComputedStyle(textarea).fontSize) || 16
      let height = measured(textarea, scale)
      while (height + 2 > capacity && font > textareaFit.minimumFont) {
        font -= textareaFit.step
        textarea.style.fontSize = font + 'px'
        textarea.style.lineHeight = font * textareaFit.leading + 'px'
        height = measured(textarea, scale)
      }
      textarea.style.blockSize = Math.min(capacity, Math.max(textareaFit.minimumHeight, height + 2)) + 'px'
      textarea.toggleAttribute('data-overflow', height + 2 > capacity)
    }
    fit()
    document.fonts?.ready.then(fit)
    window.addEventListener('resize', fit)
    textarea.addEventListener('input', fit)
    return () => {
      window.removeEventListener('resize', fit)
      textarea.removeEventListener('input', fit)
    }
  }, [ref, value, enabled, variant, scale])
}

// 원본 .field(라벨 22 / 칸 56 / 도움말 20). 사용법은 공통 FormField와 같다(label, help, error, multiline, required ...).
// 원본 라벨에는 '(필수)' 표시가 없어 기본값을 끈다. 필수 여부는 required 속성으로 전달된다.
export function GridField({ label, help, error, multiline = false, id, required = false, showRequired = false, labelHidden = false, fit = true, endAction, className, ...props }) {
  const generatedId = useId()
  const fieldId = id || generatedId
  const control = useRef(null)
  useFitTextarea(control, props.value, multiline && fit)
  const Control = multiline ? 'textarea' : 'input'
  const describedBy = [help && fieldId + '-help', error && fieldId + '-error', props['aria-describedby']].filter(Boolean).join(' ') || undefined
  const input = <Control ref={control} {...props} id={fieldId} required={required} aria-invalid={error ? true : undefined} aria-describedby={describedBy} className={styles.control} data-grid-part="control" rows={multiline ? 2 : undefined} />
  return <div className={join(styles.field, className)} data-multiline={multiline ? '' : undefined} data-grid-field="">
    <label htmlFor={fieldId} data-grid-part="label" className={join(styles.fieldLabel, labelHidden && 'sr-only')}>{label}{required && showRequired && <span> (필수)</span>}</label>
    {endAction
      ? <div className={styles.controlWithAction}>{input}{endAction}</div>
      : input}
    {help && <p id={fieldId + '-help'} className={styles.fieldHelp} data-grid-part="help" data-grid-help="">{help}</p>}
    {error && <p id={fieldId + '-error'} className={styles.fieldError} data-grid-part="error" data-grid-help="">{error}</p>}
  </div>
}

// 원본 선택지 본문 맨 위 도구 줄(.wf-body-tools): 다시 준비(왼쪽)·근거 보기(오른쪽) 같은 보조 동작.
export function GridBodyTools({ children, className }) {
  return <div className={join(styles.bodyTools, className)}>{children}</div>
}

// 도구 줄 버튼. tone='regenerate'는 13px·.85, 기본은 12px·.62(원본 근거 보기 버튼, 단색 바탕 보정값).
export function GridToolButton({ tone, className, children, ...props }) {
  return <button type="button" className={join(styles.toolButton, className)} data-grid-part="tool" data-tone={tone} {...props}>{children}</button>
}

// 원본 문답 선택지 묶음(.question-choice-grid). 3개는 한 줄, 6개는 3열×2행. 모바일은 1열(6개는 2열×3행).
export function GridChoiceGrid({ count, label, children, className }) {
  return <div role="group" aria-label={label} className={join(styles.choiceGrid, className)} data-count={count}>{children}</div>
}

// 원본 .question-choice: 번호 → 제목 → 견본 → 이유(원본 questionChoices 순서). 선택은 aria-pressed와 아래 선 굵기로 구분한다.
// visual: 원본 data-visual 값 'brand'(사진)|'color'|'type'|'symbol'|'ratio'|'style'|'text'. 모바일에서 brand·color만 세로 배치를 유지한다.
export function GridChoice({ number, heading, reason, preview, visual = 'text', pressed = false, className, children, ...props }) {
  return <button type="button" className={join(styles.choice, className)} data-grid-part="choice" aria-pressed={pressed} data-visual={visual} {...props}>
    {number && <span className={styles.choiceNumber}>{number}</span>}
    <strong className={styles.choiceHeading}>{heading}</strong>
    {preview && <span className={styles.choicePreview}>{preview}</span>}
    {reason && <span className={styles.choiceReason}>{reason}</span>}
    {children}
  </button>
}

// 원본 작업 선택지(.mx-options / .mx-choice). 1개 1열, 2·4·5개 2열, 3·6개 3열.
export function TaskOptions({ count, label = '질문 답변 선택', children, className }) {
  return <div role="group" aria-label={label} className={join(styles.options, className)} data-option-count={count}>{children}</div>
}

export function TaskOption({ label, note, visual, pressed = false, className, ...props }) {
  return <button type="button" className={join(styles.option, className)} data-grid-part="option" aria-pressed={pressed} {...props}>
    <span className={styles.optionStack}>
      {visual && <span className={styles.optionVisual}>{visual}</span>}
      <strong>{label}</strong>
      {note && <small>{note}</small>}
      <span className={styles.optionCheck} aria-hidden="true"><GridCheckIcon /></span>
    </span>
  </button>
}

// 원본 mxReadableBody: details.focus-more를 '+' 상세 줄로 바꾸고, 누르면 같은 이름의 대화상자에 내용을 연다('확인' 버튼).
// 대화상자는 기존 Dialog(초점 이동·Esc·초점 복귀)를 그대로 쓴다.
export function DetailRow({ label, children, confirmLabel = '확인', onOpen, className }) {
  const [open, setOpen] = useState(false)
  return <div className={join(styles.detail, className)}>
    <button type="button" data-grid-part="detail" aria-haspopup="dialog" onClick={() => { setOpen(true); onOpen?.() }}>
      <span>{label}</span><span aria-hidden="true">+</span>
    </button>
    {open && <Dialog title={label} onClose={() => setOpen(false)} actions={<Button onClick={() => setOpen(false)}>{confirmLabel}</Button>}>{children}</Dialog>}
  </div>
}

// 원본 문답의 접는 상세(.question-more): 같은 슬롯 안에서 펼친다.
export function GridMore({ summary, children, className, ...props }) {
  return <details className={join(styles.more, className)} {...props}><summary>{summary}</summary>{children}</details>
}

// 원본 .focus-error(role=alert): 작업 본문 맨 위 오류·실패 안내.
export function GridAlert({ children, role = 'alert', className }) {
  return <div className={join(styles.alert, className)} role={role}>{children}</div>
}

// 원본 MAIN .mx-footer 문구 줄. EX-04: '공방 자료 백업' 시연 버튼은 없다.
export function MainFooterRow({ text = '작품과 이야기가 다음 작업으로 이어집니다.', children, className }) {
  return <footer className={join(styles.footer, className)}><span>{text}</span>{children}</footer>
}
