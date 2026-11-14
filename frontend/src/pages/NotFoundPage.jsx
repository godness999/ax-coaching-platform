import PageHeader from '../components/common/PageHeader'
import LinkButton from '../components/common/LinkButton'
import styles from './NotFoundPage.module.css'

export default function NotFoundPage() {
  return (
    <>
      <PageHeader title="페이지를 찾을 수 없어요" description="입력한 주소를 확인하거나 홈에서 다시 시작해 주세요." />
      <section className={styles.panel} aria-label="페이지 안내">
        <span className={styles.code}>404</span>
        <p>찾으시는 공간이 이 주소에 없어요.</p>
        <LinkButton to="/">홈으로 돌아가기</LinkButton>
      </section>
    </>
  )
}
