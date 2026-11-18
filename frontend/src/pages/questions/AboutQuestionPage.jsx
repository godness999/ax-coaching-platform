import { useState } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { getQuestionCheckpointPath, questionWelcomePath } from '../../app/navigation'
import { aboutAnswer, missingAboutFields } from '../../app/onboardingModel'
import { useOnboardingStage } from '../../app/onboardingState'
import { aboutOptionalSteps, aboutRequiredFields } from '../../app/questionContent'
import Button from '../../components/common/Button'
import FormField from '../../components/common/FormField'
import RegionMap from '../../components/questions/RegionMap'
import { QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import styles from './StoryQuestionPage.module.css'

const base = '/questions/about'

function CareerRange({ value, onChange }) {
  const raw = Number(String(value).match(/^(\d+)\s*년/)?.[1] || 0)
  const max = Math.max(40, Math.ceil(raw / 10) * 10)
  return <div className={styles.goal}>
    <label className={styles.goalLabel} htmlFor="about-career">활동 기간 <output htmlFor="about-career" aria-live="polite">{raw ? raw + '년' + (raw >= max ? '+' : '') : value || '아직 정하지 않았어요'}</output></label>
    <input id="about-career" className={styles.range} type="range" min="0" max={max} step="1" value={raw} aria-describedby="about-career-hint"
      onChange={(event) => onChange(event.target.value === '0' ? '' : event.target.value + '년')} />
    <div className={styles.scale} aria-hidden="true"><span>0년</span><span>{max / 2}년</span><span>{max}년+</span></div>
    <p id="about-career-hint" className={styles.hint}>대략적인 기간이면 충분해요. 아직 모르겠다면 다음으로 넘어가셔도 돼요.</p>
  </div>
}

export default function AboutQuestionPage() {
  const stage = useOnboardingStage('about')
  const { data, updateAnswers } = stage
  const navigate = useNavigate()
  const { state } = useLocation()
  const [params] = useSearchParams()
  const [submitted, setSubmitted] = useState(false)
  const step = Number(params.get('step') || 0)
  const value = (name) => aboutAnswer(data, name)
  const goStep = (next) => navigate(next > 6 ? getQuestionCheckpointPath('about') : base + '?step=' + next)

  if (step === 0) {
    const missing = missingAboutFields(data)
    const showErrors = submitted || !!state?.questionNotice
    function handleSubmit(event) {
      event.preventDefault()
      if (missing.length) {
        setSubmitted(true)
        event.currentTarget.elements.namedItem(missing[0].name)?.focus()
        return
      }
      goStep(1)
    }
    return <form onSubmit={handleSubmit} noValidate>
      <QuestionSurface title="어떤 이름으로, 어떤 작업을 하고 계신가요?" use="이름과 작업 분야만 알려주세요." label="작가님 소개 1 / 7">
        {aboutRequiredFields.map((field) => <FormField key={field.name} name={field.name} label={field.label} help={field.help} placeholder={field.placeholder}
          value={value(field.name)} onChange={(event) => updateAnswers({ [field.name]: event.target.value })}
          error={showErrors && missing.includes(field) ? field.requiredMessage : undefined} required />)}
        <QuestionNav label="소개 이동">
          <Button variant="secondary" onClick={() => navigate(questionWelcomePath)}>이전으로</Button>
          <Button type="submit">작품 이야기로</Button>
        </QuestionNav>
      </QuestionSurface>
    </form>
  }

  const current = aboutOptionalSteps[step - 1]
  let body
  if (current.kind === 'career') body = <CareerRange value={value('career')} onChange={(career) => updateAnswers({ career })} />
  else if (current.kind === 'region') body = <RegionMap region={value('region')} provinceCode={value('provinceCode')} onChange={updateAnswers} />
  else body = <FormField label={current.label} multiline={current.multiline} placeholder={current.placeholder} value={value(current.name)}
    help="선택 사항이에요." onChange={(event) => updateAnswers({ [current.name]: event.target.value })} />

  return <QuestionSurface title={current.title} use={current.use} label={'작가님 소개 ' + (step + 1) + ' / 7'}
    top={<Button variant="quiet" size="small" onClick={() => goStep(step + 1)}>이건 나중에 적을게요</Button>}>
    {body}
    <QuestionNav label="소개 이동">
      <Button variant="secondary" onClick={() => goStep(step - 1)}>이전으로</Button>
      <Button onClick={() => goStep(step + 1)}>{step === 6 ? '작가 소개 정리하기' : '다음으로'}</Button>
    </QuestionNav>
  </QuestionSurface>
}
