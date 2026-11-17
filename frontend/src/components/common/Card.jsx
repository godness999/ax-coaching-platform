import styles from './Card.module.css'

export default function Card({ children, className = '', tone = 'default', bento = false, ...props }) {
  return <section className={[styles.card, styles[tone], bento && styles.bento, className].filter(Boolean).join(' ')} {...props}>{children}</section>
}
