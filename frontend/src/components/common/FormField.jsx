import { useId } from 'react'
import styles from './FormField.module.css'

export default function FormField({ label, help, error, multiline = false, id, required = false, ...props }) {
  const generatedId = useId()
  const fieldId = id || generatedId
  const Control = multiline ? 'textarea' : 'input'
  const describedBy = [help && fieldId + '-help', error && fieldId + '-error', props['aria-describedby']].filter(Boolean).join(' ') || undefined
  return <div className={styles.field}>
    <label htmlFor={fieldId}>{label}{required && <span> (필수)</span>}</label>
    <Control {...props} id={fieldId} required={required} aria-invalid={error ? true : undefined} aria-describedby={describedBy} className={styles.control} />
    {help && <p id={fieldId + '-help'} className={styles.help}>{help}</p>}
    {error && <p id={fieldId + '-error'} className={styles.error}>{error}</p>}
  </div>
}
