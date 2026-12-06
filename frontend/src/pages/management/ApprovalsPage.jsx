import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import { PublishPreviewPhoto } from './PublishingPage'
import styles from './PublishingPage.module.css'

export default function ApprovalsPage() {
  return <StudioPage eyebrow="승인함" title="발행 전에 한 번 더 살펴봐요."
    description="제목과 문장, 전할 대상을 확인하는 곳이에요."
    actions={<ActionLink to="/work/publishing" kind="quiet">발행 일정으로</ActionLink>}>
    <Panel as="article" className={styles.approval}>
      <div className={styles.media}><PublishPreviewPhoto /><span className={styles.medium}>인스타그램 · 검토 화면 견본</span></div>
      <div className={styles.approvalCopy}>
        <Pill>미연동</Pill>
        <h2>지금 열 수 있는 검토 소식이 없어요.</h2>
        <p>소식 조회가 연결되면 매체와 제목, 본문을 이곳에서 확인할 수 있어요.</p>
        <div className={styles.statusKey} aria-label="검토 상태 안내">
          <Pill>검토 전</Pill><Pill dark>확인 완료</Pill>
        </div>
        <ActionLink to="/work/messages/new?from=approvals" kind="primary">내용 검토 안내</ActionLink>
      </div>
    </Panel>
  </StudioPage>
}
