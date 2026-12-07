import { useState } from 'react'
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom'
import { getQuestionCheckpointPath, questionWelcomePath } from '../../app/navigation'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { aboutOptionalSteps, aboutRequiredFields } from '../../app/questionContent'
import { workshopRegions } from '../../app/regionMap'
import { GridFieldStack, GridForm } from '../../components/grid/GridCanvas'
import { GridField } from '../../components/grid/GridParts'
import RegionMap from '../../components/questions/RegionMap'
import SaveStatus from '../../components/questions/SaveStatus'
import { QuestionSurface } from '../../components/questions/QuestionParts'
import styles from './StoryQuestionPage.module.css'

const base = '/questions/about'
// 화면 입력 이름 → 서버 필드(ERD 1.4)
const serverField = { artistName: 'creatorName', workField: 'workField', mainWorks: 'representativeWorks', materials: 'productionMethod', brandName: 'workshopName', reference: 'referenceLink' }
const limits = { creatorName: 100, workField: 200, representativeWorks: 5000, productionMethod: 5000, workshopName: 150, referenceLink: 500 }

function formatProfileValue(field, value) {
  if (field === 'activityYears') return value ? value + '년' : null
  if (field === 'regionCode') return value ? workshopRegions[value]?.[0] ?? value : null
  return value
}

function CareerRange({ value, onChange, error }) {
  const raw = Number.isInteger(value) ? value : 0
  const max = Math.min(99, Math.max(40, Math.ceil(raw / 10) * 10))
  return <div className={styles.goal}>
    <label className={styles.goalLabel} htmlFor="about-career">활동 기간 <output htmlFor="about-career" aria-live="polite">{raw ? raw + '년' + (raw >= max && max < 99 ? '+' : '') : '아직 정하지 않았어요'}</output></label>
    <input id="about-career" className={styles.range} type="range" min="0" max={max} step="1" value={raw} aria-describedby="about-career-hint" aria-invalid={error ? true : undefined}
      onChange={(event) => onChange(Number(event.target.value) || null)} />
    <div className={styles.scale} aria-hidden="true"><span>0년</span><span>{Math.round(max / 2)}년</span><span>{max}년{max < 99 ? '+' : ''}</span></div>
    <p id="about-career-hint" className={styles.hint}>대략적인 기간이면 충분해요. 아직 모르겠다면 다음으로 넘어가셔도 돼요.</p>
    {error && <p className={styles.error} role="alert">{error}</p>}
  </div>
}

export default function AboutQuestionPage() {
  const { store } = useOnboarding()
  const draft = store.profileDraft()
  const saveState = useExternal(draft)
  const navigate = useNavigate()
  const { state } = useLocation()
  const [params] = useSearchParams()
  const [submitted, setSubmitted] = useState(false)
  const [moving, setMoving] = useState(false)
  const [moveError, setMoveError] = useState('')
  const step = Number(params.get('step') || 0)
  const text = (name) => draft.value(serverField[name]) ?? ''
  const fieldError = (field) => saveState.fieldErrors[field]

  // 이동 전에 이 화면의 입력을 저장한다. 단계 준비 판정이 바뀌는 이동은 서버 판정(D-ON-01)을 다시 읽은 뒤 이동한다.
  async function move(target, checkReady = false) {
    setMoving(true)
    setMoveError('')
    if (!await draft.flush()) {
      setMoving(false)
      setMoveError('입력을 저장하지 못해 이동하지 않았어요. 아래 안내를 확인해 주세요.')
      return
    }
    if (checkReady) {
      try {
        const data = await store.refresh()
        if (!data.stageStatus.about.ready) {
          setMoving(false)
          setMoveError('서버에서 작가 이름과 작업 분야를 확인하지 못했어요. 두 항목을 입력해 주세요.')
          return
        }
      } catch (error) {
        setMoving(false)
        setMoveError('진행 상태를 확인하지 못해 이동하지 않았어요. ' + error.message)
        return
      }
    }
    setMoving(false)
    navigate(target)
  }
  const goStep = (next) => move(next > 6 ? getQuestionCheckpointPath('about') : base + '?step=' + next, next === 1 || next > 6)
  const moveAlert = moveError && <p className={styles.error} role="alert">{moveError}</p>

  if (step === 0) {
    const missing = aboutRequiredFields.filter((field) => !text(field.name).trim())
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
    return <GridForm onSubmit={handleSubmit} noValidate>
      <QuestionSurface title="어떤 이름으로, 어떤 작업을 하고 계신가요?" use="이름과 작업 분야만 알려주세요." label="작가님 소개 1 / 7" navLabel="소개 이동"
        previous={{ label: '이전으로', onClick: () => move(questionWelcomePath), disabled: moving }}
        next={{ label: '작품 이야기로', type: 'submit', disabled: moving }}>
        <GridFieldStack>
          {aboutRequiredFields.map((field) => {
            const name = serverField[field.name]
            return <GridField key={field.name} name={field.name} label={field.label} help={field.help} placeholder={field.placeholder}
              value={text(field.name)} onChange={(event) => draft.edit({ [name]: event.target.value })}
              error={fieldError(name) || (showErrors && missing.includes(field) ? field.requiredMessage : undefined)} required />
          })}
        </GridFieldStack>
        <SaveStatus draft={draft} format={formatProfileValue} />
        {moveAlert}
      </QuestionSurface>
    </GridForm>
  }

  const current = aboutOptionalSteps[step - 1]
  let body
  if (current.kind === 'career') body = <CareerRange value={draft.value('activityYears')} error={fieldError('activityYears')} onChange={(activityYears) => draft.edit({ activityYears })} />
  else if (current.kind === 'region') body = <>
    <RegionMap region={draft.value('region') ?? ''} provinceCode={draft.value('regionCode') ?? ''}
      onChange={({ provinceCode, region }) => draft.edit({ region, regionCode: provinceCode || null })} />
    {[fieldError('region'), fieldError('regionCode')].filter(Boolean).map((message) => <p key={message} className={styles.error} role="alert">{message}</p>)}
  </>
  else {
    const name = serverField[current.name]
    body = <GridFieldStack><GridField label={current.label} multiline={current.multiline} placeholder={current.placeholder} value={text(current.name)}
      help={`선택 사항이에요. ${limits[name].toLocaleString('ko-KR')}자까지 적을 수 있어요.`} error={fieldError(name)}
      onChange={(event) => draft.edit({ [name]: event.target.value })} /></GridFieldStack>
  }

  const kind = current.kind === 'region' ? 'map' : current.kind === 'career' ? 'slider' : current.multiline ? 'textarea' : 'form'
  return <QuestionSurface title={current.title} use={current.use} kind={kind} label={'작가님 소개 ' + (step + 1) + ' / 7'} navLabel="소개 이동"
    skip={{ label: '이건 나중에 적을게요', onClick: () => goStep(step + 1), disabled: moving }}
    previous={{ label: '이전으로', onClick: () => goStep(step - 1), disabled: moving }}
    next={{ label: step === 6 ? '작가 소개 정리하기' : '다음으로', onClick: () => goStep(step + 1), disabled: moving }}>
    {body}
    <SaveStatus draft={draft} format={formatProfileValue} />
    {moveAlert}
  </QuestionSurface>
}
