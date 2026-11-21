import { ActionLink, BasePage, EmptyState, Panel, PendingButton, PendingNote, StudioPage } from '../../components/studio/StudioParts'

// 첨부본 opportunitiesView(studio.js 최종). 원본의 빈 시드에도 들어 있는 '예시 공고'(op-1·op-2)는 실제 공고처럼 보일 수 있어 옮기지 않았다.
// 저장된 공고가 없을 때의 원본 빈 상태를 그대로 보여준다.
export default function OpportunitiesPage() {
  const noteId = 'opportunity-pending-note'
  return <StudioPage eyebrow="OPPORTUNITIES" title="기회" description="지금의 브랜드를, 다음 기회로 이어가요."
    actions={<PendingButton kind="primary" noteId={noteId}>새 문서 만들기</PendingButton>}
    note={<PendingNote id={noteId}>공고 수집과 사업·제안 문서 작성은 아직 준비 중이에요.</PendingNote>}>
    <Panel title="새로운 기회" titleId="opportunity-title" action={<ActionLink to="/growth/documents" kind="quiet">사업·제안 서류</ActionLink>}>
      <EmptyState title="저장된 공고가 없어요." description="새 문서를 만들어 브랜드와 사업 계획부터 준비할 수 있어요.">
        <PendingButton kind="primary" noteId={noteId}>문서 만들기</PendingButton>
      </EmptyState>
    </Panel>
  </StudioPage>
}

// 첨부본 documentsView(views.js page(), studio.js가 바꾸지 않음): 가운데 머리말 + 패널 없는 빈 상태. 작성한 서류가 없을 때의 화면.
export function DocumentsPage() {
  const noteId = 'documents-pending-note'
  return <BasePage title="사업계획서·IR" description="판매 근거를 확인하고 사업·제안 문서를 준비해요."
    actions={<PendingButton kind="primary" noteId={noteId}>＋ 새 문서</PendingButton>}>
    <EmptyState title="새 문서를 준비해 볼까요?" description="사업계획서·IR·협업 제안서 중 필요한 형식을 선택해요.">
      <PendingButton kind="primary" noteId={noteId}>문서 만들기</PendingButton>
      <PendingNote id={noteId}>사업계획서·IR·협업 제안서 작성은 아직 준비 중이에요.</PendingNote>
    </EmptyState>
  </BasePage>
}
