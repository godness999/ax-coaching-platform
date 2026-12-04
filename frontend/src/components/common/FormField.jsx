import { useId } from 'react'
import styles from './FormField.module.css'

export default function FormField({
  label, help, error, multiline = false, id, required = false, showRequired = true, endAction, ...props
}) {
  const generatedId = useId()
  const fieldId = id || generatedId
  const Control = multiline ? 'textarea' : 'input'
  const describedBy = [help && fieldId + '-help', error && fieldId + '-error', props['aria-describedby']].filter(Boolean).join(' ') || undefined
  const control = <Control {...props} id={fieldId} required={required} aria-invalid={error ? true : undefined} aria-describedby={describedBy} className={styles.control} />
  return <div className={styles.field}>
    <label htmlFor={fieldId}>{label}{required && showRequired && <span> (필수)</span>}</label>
    {endAction ? <div className={styles.controlWithAction}>{control}{endAction}</div> : control}
    {help && <p id={fieldId + '-help'} className={styles.help}>{help}</p>}
    {error && <p id={fieldId + '-error'} className={styles.error}>{error}</p>}
  </div>
}
