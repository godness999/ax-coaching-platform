import FormField from '../../components/common/FormField'
import { ActionLink, EmptyState, Panel, PendingButton, PendingNote, Pill, StudioPage } from '../../components/studio/StudioParts'
import styles from './WorkshopManagement.module.css'

const inquiries = '/help/inquiries'

export default function SupportPage() {
  return <StudioPage title="문의와 답변" description="가입·연결·이용 중 궁금한 내용을 운영팀에 문의하는 곳이에요."
    actions={<ActionLink to="/workshop?panel=help" kind="quiet">도움말로</ActionLink>}>
    <div className={styles.split}>
      <Panel title="운영팀 문의" titleId="support-form" className={styles.config} action={<Pill>준비 중</Pill>}>
        <div className={styles.fields}>
          <div className={styles.select}>
            <label htmlFor="support-kind">문의 유형</label>
            <select id="support-kind" aria-describedby="support-note"><option>연결</option><option>가입</option><option>결제</option><option>기타</option></select>
          </div>
          <FormField label="제목" autoComplete="off" />
          <FormField label="문의 내용" multiline rows={5} />
        </div>
        <PendingButton kind="primary" noteId="support-note">문의 등록</PendingButton>
        <PendingNote id="support-note">운영팀 문의 접수는 준비 중이에요.</PendingNote>
      </Panel>
      <Panel title="내가 남긴 문의" titleId="support-history" className={styles.config}>
        <div className={styles.recordHead}><span>제목</span><span>문의 상태</span><span>답변</span></div>
        <EmptyState title="문의 목록과 답변 조회는 준비 중이에요." />
      </Panel>
    </div>
  </StudioPage>
}

export function SupportDetailPage() {
  return <StudioPage title="문의를 조회할 수 없어요." description="운영팀 문의와 답변 조회는 아직 연결되지 않았어요."
    actions={<ActionLink to={inquiries} kind="quiet">문의 목록으로</ActionLink>}>
    <Panel title="문의와 답변" titleId="support-detail" className={styles.config}>
      <p>문의 상태와 답변을 확인할 수 있게 되면 이곳에 표시돼요.</p>
    </Panel>
  </StudioPage>
}
