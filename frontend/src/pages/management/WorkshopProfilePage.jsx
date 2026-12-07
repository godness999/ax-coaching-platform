import { useOnboarding } from '../../app/onboardingState'
import { workshopProfile } from '../../app/studioModel'
import { ActionLink, Panel, StudioPage } from '../../components/studio/StudioParts'
import styles from './WorkshopManagement.module.css'

export default function WorkshopProfilePage() {
  const { data } = useOnboarding()
  const { name, creator, field, region } = workshopProfile(data)
  const { activityYears, careerDescription } = data.profile
  const goal = data.storyAnswers.find(answer => answer.questionKey === 'MONTHLY_GOAL')
  const career = [activityYears && activityYears + '년', careerDescription?.trim()].filter(Boolean).join(' · ')
  const fields = [
    ['공방 이름', name, '/questions/about?step=3'],
    ['작가 이름', creator, '/questions/about?step=0'],
    ['작업 분야', field, '/questions/about?step=0'],
    ['지역', region, '/questions/about?step=5'],
    ['경력', career, '/questions/about?step=4'],
    ['월 판매 목표', goal?.valid && !goal.skipped ? goal.answerText + '점' : null, '/questions/start?q=4'],
  ]

  return <StudioPage title="공방 정보를 수정해요." description="계정에 저장된 공방 정보와 이번 달 목표를 확인할 수 있어요."
    actions={<ActionLink to="/workshop" kind="quiet">공방으로</ActionLink>}>
    <Panel className={styles.config}>
      <dl className={styles.profile}>
        {fields.map(([label, value, path]) => <div key={label}>
          <dt>{label}</dt>
          <dd><span>{value || '아직 입력하지 않았어요.'}</span><ActionLink to={path} kind="quiet" aria-label={label + ' 수정'}>수정</ActionLink></dd>
        </div>)}
      </dl>
      <p className={styles.hint}>수정은 해당 문답에서 저장해요. 변경으로 정리 확인이 필요해지면 문답에서 다시 확인해 주세요.</p>
    </Panel>
  </StudioPage>
}
