import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { DesignIcon } from '../../components/studio/StudioIcons'
import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import { Summary, WorkDocumentPaper } from '../../components/work/WorkFocusParts'
import focus from '../../components/work/WorkFocus.module.css'
import s from '../../components/studio/studio.module.css'
import styles from './StudioPreparationPage.module.css'

// 준비 중인 경로에는 현재 확인할 수 있는 단계와 복귀 링크를 제공한다.
export default function StudioPreparationPage({ page }) {
  if (page.steps) return <UnavailableFocusPage page={page} />

  const edit = page.edit
  return <StudioPage eyebrow={page.eyebrow} title={page.title} description="이 화면은 아직 준비 중이에요."
    actions={<ActionLink to={page.parent} kind="quiet">{page.parentLabel}</ActionLink>}>
    <Panel className={styles.panel} title="이 공간을 준비하고 있어요." titleId="preparation-title" action={<Pill>준비 중</Pill>}>
      <p className={styles.body}>{page.body}</p>
      {(edit || page.extra) && <div className={s.panelFooter}>
        {edit && <ActionLink to={edit.to} kind="primary">{edit.label}</ActionLink>}
        {page.extra && <ActionLink to={page.extra.to} kind="secondary">{page.extra.label}</ActionLink>}
      </div>}
    </Panel>
  </StudioPage>
}

function UnavailableFocusPage({ page }) {
  const navigate = useNavigate()
  return <WorkFocusShell name={page.title} title={page.unavailable} description={page.body} focusKey={page.path}
    exitTo={page.parent} exitLabel={page.parentLabel}
    back={{ label: page.parentLabel, onClick: () => navigate(page.parent) }}>
    <WorkDocumentPaper label="준비 단계">
      <ol className={styles.steps}>{page.steps.map((step) => <li key={step}>{step}</li>)}</ol>
    </WorkDocumentPaper>
  </WorkFocusShell>
}

function MessagePreviewField({ label, type }) {
  return <div className={focus.field}>
    <label htmlFor="message-preview-field">{label}</label>
    {type === 'text'
      ? <textarea id="message-preview-field" className={focus.textarea + ' ' + styles.messagePreviewField} disabled />
      : <input id="message-preview-field" type={type} className={focus.input} disabled />}
  </div>
}

function MessagePreview({ sms, initialStep, exitTo, exitLabel }) {
  const navigate = useNavigate()
  const [step, setStep] = useState(initialStep)
  const medium = sms ? '문자' : '인스타그램'
  const stages = [
    { title: '어떤 소식을 전할까요?', label: '전할 소식과 주제', icon: 'customer', body: '전하고 싶은 이야기와 소식의 목적을 정하는 단계예요.', field: ['전할 소식', 'text'] },
    sms
      ? { title: '누구에게 보낼까요?', label: '문자 수신 대상', icon: 'customer', body: '수신에 동의한 고객 명단에서 대상을 고르는 단계예요.' }
      : { title: '얼마나 자주 소식을 전할까요?', label: '발행 주기', icon: 'calendar', body: '한 번 전할지, 다음 회차에도 이어갈지 정하는 단계예요.' },
    { title: '어떤 문장으로 전할까요?', label: '소식 본문', icon: 'document', body: '제목과 본문을 작성하고 살펴보는 단계예요.', field: ['소식 내용', 'text'] },
    { title: '언제 전할까요?', label: '예약 일시', icon: 'calendar', body: '발행 또는 발송할 날짜와 시간을 확인하는 단계예요.', field: ['예약 일시 (선택)', 'datetime-local'] },
    { title: '내용과 대상을 확인해요.', label: '내용과 발행 대상', icon: 'document', rows: [['매체', medium], ['본문', '미연동'], ['대상', '미연동'], ['예약 일시', '미연동']] },
    { title: '발행 준비 안내를 마쳤어요.', label: '완료 단계 안내', icon: 'document', body: '소식 저장과 예약, 실제 발행·발송은 기능이 연결되면 할 수 있어요.' },
  ]
  const { title, label, icon, body, rows, field } = stages[step]
  const last = step === stages.length - 1

  return <WorkFocusShell name={sms ? '단골 문자 안내' : '소식 만들기 안내'} step={step} total={stages.length}
    title={title} description="화면 안내 · 소식 작성 및 예약 기능은 준비 중이에요." focusKey={step}
    exitTo={exitTo} exitLabel={exitLabel}
    back={{ label: step === 0 ? exitLabel : '이전 안내', onClick: () => step === 0 ? navigate(exitTo) : setStep(step - 1) }}
    next={{ label: last ? exitLabel : '다음 안내', onClick: () => last ? navigate(exitTo) : setStep(step + 1) }}>
    <WorkDocumentPaper label={label}>
      {field && <MessagePreviewField label={field[0]} type={field[1]} />}
      {rows ? <Summary rows={rows} /> : <div className={styles.focusNote}><DesignIcon className={styles.stepIcon} kind={icon} /><p>{body}</p></div>}
    </WorkDocumentPaper>
  </WorkFocusShell>
}

export function MessagePreparationPage() {
  const [params] = useSearchParams()
  const sms = params.get('medium') === 'sms'
  const approvals = params.get('from') === 'approvals'
  const workshop = params.get('from') === 'workshop'
  const schedule = params.get('schedule') === '1'
  const exitTo = sms ? '/work/messages' : approvals ? '/work/approvals' : workshop ? '/workshop' : '/work/publishing'
  const exitLabel = sms ? '단골 문자로' : approvals ? '승인함으로' : workshop ? '공방으로' : '발행 일정으로'
  const initialStep = approvals ? 4 : schedule ? 3 : 0

  return <MessagePreview key={exitTo + initialStep} sms={sms} initialStep={initialStep} exitTo={exitTo} exitLabel={exitLabel} />
}
