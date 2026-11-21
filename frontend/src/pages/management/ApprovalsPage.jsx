import { ActionLink, EmptyState, Panel, PendingButton, PendingNote, StudioPage } from '../../components/studio/StudioParts'

// 첨부본 approvalsView: 발행 전 확인. 소식 작성 기능이 없어 기다리는 초안이 없는 빈 상태만 있다.
export default function ApprovalsPage() {
  const noteId = 'approvals-pending-note'
  return <StudioPage eyebrow="REVIEW & APPROVE" title="발행 전 확인" description="작가님이 확인한 초안만, 다음 단계로 넘어가요."
    actions={<ActionLink to="/work/publishing" kind="quiet">발행 캘린더</ActionLink>}>
    <Panel title="확인할 초안" titleId="approvals-title">
      <EmptyState title="지금은 기다리는 초안이 없어요." description="새 게시물이나 문자를 만들면 이곳에서 검토할 수 있어요.">
        <PendingButton kind="primary" noteId={noteId}>새 게시물</PendingButton>
        <PendingNote id={noteId}>게시물·문자 작성과 승인은 아직 준비 중이에요.</PendingNote>
      </EmptyState>
    </Panel>
  </StudioPage>
}
