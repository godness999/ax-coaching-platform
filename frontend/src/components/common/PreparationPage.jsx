import PageHeader from './PageHeader'
import LinkButton from './LinkButton'
import styles from './PreparationPage.module.css'

export default function PreparationPage({ title, description, children }) {
  return (
    <>
      <PageHeader title={title} description={description} />
      <section className={styles.panel} aria-labelledby="preparation-title">
        <span className={styles.badge}>준비 중</span>
        <h2 id="preparation-title">이 기능은 준비 중이에요.</h2>
        <p>{children}</p>
        <LinkButton to="/">홈으로 돌아가기</LinkButton>
      </section>
    </>
  )
}
