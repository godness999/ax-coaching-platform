import { useLocation } from 'react-router-dom'
import PageHeader from '../components/common/PageHeader'
import LinkButton from '../components/common/LinkButton'
import Card from '../components/common/Card'
import { ActionLink, Panel, StudioPage } from '../components/studio/StudioParts'
import { managementDefaultPath } from '../app/navigation'
import { useOnboarding } from '../app/onboardingState'
import s from '../components/studio/studio.module.css'
import styles from './NotFoundPage.module.css'

// 등록하지 않은 주소. 관리 영역에서는 관리 셸 안에서 제작(/work)으로, 문답 영역에서는 문답 재개로 안내한다(자동 이동 없음).
export default function NotFoundPage() {
  const { pathname } = useLocation()
  const question = pathname.startsWith('/questions/')
  const { resumePath } = useOnboarding()
  if (!question) return <StudioPage eyebrow="404" title="페이지를 찾을 수 없어요" description="입력한 주소를 확인하거나 아래 화면에서 다시 시작해 주세요.">
    <Panel className={styles.panel} aria-label="페이지 안내">
      <p className={styles.message}>찾으시는 공간이 이 주소에 없어요.</p>
      <div className={s.panelFooter}>
        <ActionLink to={managementDefaultPath} kind="primary">제작으로</ActionLink>
        <ActionLink to={resumePath} kind="quiet">브랜드 질문 다시 보기</ActionLink>
      </div>
    </Panel>
  </StudioPage>
  return <div className={styles.page}>
    <PageHeader title="페이지를 찾을 수 없어요" description="입력한 주소를 확인하거나 아래 화면에서 다시 시작해 주세요." />
    <Card aria-label="페이지 안내">
      <span className={styles.code}>404</span>
      <p>찾으시는 공간이 이 주소에 없어요.</p>
      <div className={styles.actions}>
        <LinkButton to={resumePath}>문답 이어하기</LinkButton>
        <LinkButton to="/questions/welcome" variant="quiet">소개로 돌아가기</LinkButton>
      </div>
    </Card>
  </div>
}
