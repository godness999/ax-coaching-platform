import { useState } from 'react'
import { Navigate, useLocation, useNavigate } from 'react-router-dom'
import { aboutCheckpointPath, aboutFields, aboutStage, getAboutAnswer, getMissingAboutFields } from '../../app/aboutQuestion'
import { questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboardingStage } from '../../app/onboardingState'
import Button from '../../components/common/Button'
import FormField from '../../components/common/FormField'
import LinkButton from '../../components/common/LinkButton'
import PageHeader from '../../components/common/PageHeader'
import StatusBadge from '../../components/common/StatusBadge'
import styles from './QuestionPage.module.css'

const nextStagePath = questionStages[questionStages.indexOf(aboutStage) + 1].path

function AboutForm({ answers, updateAnswers }) {
  const navigate = useNavigate()
  const { state } = useLocation()
  const [submitted, setSubmitted] = useState(false)
  const missing = getMissingAboutFields(answers)
  const showErrors = submitted || state?.fromIncompleteAboutCheckpoint

  function handleSubmit(event) {
    event.preventDefault()
    if (missing.length) {
      setSubmitted(true)
      event.currentTarget.elements.namedItem(missing[0].name)?.focus()
      return
    }
    navigate(aboutCheckpointPath)
  }

  return <form className={styles.surface} onSubmit={handleSubmit} noValidate>
    <PageHeader title="어떤 이름으로, 어떤 작업을 하고 계신가요?" description="이름과 작업 분야만 알려주세요." centered />
    <div className={styles.fields}>
      {aboutFields.map((field) => <FormField
        key={field.name}
        name={field.name}
        label={field.label}
        help={field.help}
        placeholder={field.placeholder}
        value={getAboutAnswer(answers, field.name)}
        onChange={(event) => updateAnswers({ [field.name]: event.target.value })}
        error={showErrors && missing.includes(field) ? field.requiredMessage : undefined}
        required
      />)}
    </div>
    <div className={styles.actions}>
      <LinkButton to={questionWelcomePath}>이전 화면</LinkButton>
      <Button type="submit">답변 정리하기</Button>
    </div>
  </form>
}

function AboutCheckpoint({ answers, confirmed, confirm }) {
  const navigate = useNavigate()
  if (getMissingAboutFields(answers).length) {
    return <Navigate to={aboutStage.path} replace state={{ fromIncompleteAboutCheckpoint: true }} />
  }

  function handleConfirm() {
    confirm(nextStagePath)
    navigate(nextStagePath)
  }

  const title = aboutStage.title + ' 정리·확인'
  return <section className={styles.surface} aria-label={title}>
    {confirmed && <div className={styles.status}><StatusBadge>확인 완료</StatusBadge></div>}
    <PageHeader title={title} description="입력하신 작가 소개를 확인해 주세요." centered />
    <dl className={`${styles.empty} ${styles.summary}`}>
      {aboutFields.map(({ name, summaryLabel }) => <div key={name}>
        <dt>{summaryLabel}</dt>
        <dd>{getAboutAnswer(answers, name)}</dd>
      </div>)}
    </dl>
    <div className={styles.actions}>
      <LinkButton to={aboutStage.path}>이전 화면</LinkButton>
      <Button onClick={handleConfirm}>내용 확인하기</Button>
    </div>
  </section>
}

export default function AboutQuestionPage({ checkpoint }) {
  const stage = useOnboardingStage(aboutStage.id)

  return <div className={styles.workspace}>
    {checkpoint ? <AboutCheckpoint {...stage} /> : <AboutForm {...stage} />}
  </div>
}
