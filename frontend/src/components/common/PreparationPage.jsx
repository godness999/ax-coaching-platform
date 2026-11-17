import PageHeader from './PageHeader'
import Card from './Card'
import StatusBadge from './StatusBadge'
import LinkButton from './LinkButton'
import styles from './PreparationPage.module.css'

export default function PreparationPage({ title, description, children, parent = '/home' }) {
  return <>
    <PageHeader title={title} description={description} />
    <Card className={styles.panel} aria-labelledby="preparation-title">
      <StatusBadge>구현 예정</StatusBadge>
      <h2 id="preparation-title">이 공간을 준비하고 있어요.</h2>
      <p>{children || '이번 단계에서는 화면 경로와 메뉴 이동을 확인할 수 있어요. 본문과 모의 동작은 다음 구현에서 연결합니다.'}</p>
      <LinkButton to={parent}>{parent === '/home' ? '관리 홈으로' : '목록으로'}</LinkButton>
    </Card>
  </>
}
