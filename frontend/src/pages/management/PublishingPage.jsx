import { Link } from 'react-router-dom'
import { useOnboarding } from '../../app/onboardingState'
import { workshopProfile } from '../../app/studioModel'
import PublishCalendar from '../../components/studio/PublishCalendar'
import { Panel, PendingAction, PendingButton, PendingNote, Pill, Poster, StudioPage } from '../../components/studio/StudioParts'
import { cx } from '../../components/studio/cx'
import s from '../../components/studio/studio.module.css'
import styles from './PublishingPage.module.css'

// 첨부본 studioPublishView: /work/publishing·/work/calendar(같은 화면)과 /work/messages(문자). 소식 작성·승인·발송 기능은 아직 없다.
// 저장된 소식이 없으므로 원본의 빈 상태(새 소식 견본, 검토할 초안 0)를 보여준다.
export default function PublishingPage({ sms = false }) {
  const { data } = useOnboarding()
  const profile = workshopProfile(data)
  const noteId = 'publishing-pending-note'
  return <StudioPage eyebrow={profile.name || 'PUBLISHING'} title={sms ? '단골에게 전하는 소식' : '발행'} description="준비한 문장을 확인하고, 알맞은 때에 전해요."
    actions={<PendingButton kind="primary" noteId={noteId}>{sms ? '문자 만들기' : '새 게시물 만들기'}</PendingButton>}
    note={<PendingNote id={noteId}>작성·일정 등록·승인·발송은 아직 준비 중이에요. 실제 게시·문자 발송은 하지 않아요.</PendingNote>}>
    <div className={styles.layout}>
      <Panel className={styles.calendarPanel} title="발행 캘린더" titleId="publishing-calendar-title"
        action={<PendingButton kind="quiet" noteId={noteId}>일정 등록</PendingButton>}>
        <PublishCalendar />
        <div className={styles.key} aria-label="일정 종류">
          {['승인', '게시', '문자', '마감'].map((kind) => <span key={kind}><span aria-hidden="true">● </span>{kind}</span>)}
        </div>
      </Panel>
      <div className={styles.side}>
        <Panel className={styles.next} title={sms ? '준비 중인 문자' : '다음 게시물'} titleId="publishing-next-title" action={<Pill>새 소식</Pill>}>
          {sms
            ? <div className={styles.sms}><span>{profile.displayName}</span><p>동의한 고객에게 전할 소식을 작성해 주세요.</p></div>
            : <Poster brand={profile.name || '나의 브랜드'} text={'새 작품의 이야기를\n전해 보세요.'} field={profile.field} className={styles.poster} />}
          <h3>첫 소식 만들기</h3>
          <p className={s.caption}>브랜드 기준을 불러와 초안을 만들어요.</p>
          <PendingAction kind="primary" noteId="publishing-compose-note" note="소식 작성은 아직 준비 중이에요.">소식 만들기</PendingAction>
        </Panel>
        <Panel className={styles.approval} title="검토할 초안" titleId="publishing-approval-title" action={<strong aria-label="검토할 초안 0개">0</strong>}>
          <p>현재 기다리는 초안이 없어요.</p>
          <Link className={cx(s.btn, s.quiet)} to="/work/approvals">승인함 보기</Link>
          {sms ? <Link className={cx(s.btn, s.quiet)} to="/work/publishing">게시물 관리</Link> : <Link className={cx(s.btn, s.quiet)} to="/work/messages">단골 문자 관리</Link>}
        </Panel>
      </div>
    </div>
  </StudioPage>
}
