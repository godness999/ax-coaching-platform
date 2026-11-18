import { useLocation } from 'react-router-dom'
import PageHeader from '../components/common/PageHeader'
import LinkButton from '../components/common/LinkButton'
import Card from '../components/common/Card'
import { useOnboarding } from '../app/onboardingState'
import styles from './NotFoundPage.module.css'

export default function NotFoundPage() {
  const { pathname } = useLocation()
  const question = pathname.startsWith('/questions/')
  const { resumePath } = useOnboarding()
  return <div className={styles.page}>
    <PageHeader title="페이지를 찾을 수 없어요" description="입력한 주소를 확인하거나 아래 화면에서 다시 시작해 주세요." />
    <Card aria-label="페이지 안내">
      <span className={styles.code}>404</span>
      <p>찾으시는 공간이 이 주소에 없어요.</p>
      <div className={styles.actions}>
        <LinkButton to={question ? resumePath : '/home'}>{question ? '문답 이어하기' : '관리 홈으로'}</LinkButton>
        <LinkButton to={question ? '/questions/welcome' : resumePath} variant="quiet">{question ? '소개로 돌아가기' : '브랜드 질문 이어하기'}</LinkButton>
      </div>
    </Card>
  </div>
}
