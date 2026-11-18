import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { useMockJob } from '../../app/mockJobContext'
import { aboutAnswer, choiceText, editChoice, isStoryAnswerValid, recordResult, replaceCandidates, selectChoice, storyEvidence, workshopName } from '../../app/onboardingModel'
import { useOnboardingStage } from '../../app/onboardingState'
import { getQuestionCheckpointPath } from '../../app/navigation'
import { moodDirections, storyQuestions } from '../../app/questionContent'
import { firstDirectionBasis, firstDirections, storyFollowup, storySummary } from '../../services/mock/onboardingMockService'
import Button from '../../components/common/Button'
import FormField from '../../components/common/FormField'
import ChoiceStep from '../../components/questions/ChoiceStep'
import { Notice, QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import styles from './StoryQuestionPage.module.css'

const base = '/questions/start'

function GoalControl({ value, onChange, error }) {
  const current = /^\d+$/.test(value || '') ? Number(value) : 0
  const max = Math.max(500, Math.ceil((current || 500) / 100) * 100)
  return <div className={styles.goal}>
    <label className={styles.goalLabel} htmlFor="story-goal">이번 달 목표 <output htmlFor="story-goal" aria-live="polite">{current ? current + '점' : '아직 정하지 않았어요'}</output></label>
    <input id="story-goal" className={styles.range} type="range" min="0" max={max} step="1" value={current}
      aria-describedby="story-goal-hint" aria-invalid={error ? true : undefined} onChange={(event) => onChange(event.target.value === '0' ? '' : event.target.value)} />
    <div className={styles.scale} aria-hidden="true"><span>0점</span><span>{max / 2}점</span><span>{max}점+</span></div>
    <p id="story-goal-hint" className={styles.hint}>정확하지 않아도 괜찮아요. 방향키로 한 점씩 조절할 수 있어요.</p>
    {error && <p className={styles.error} role="alert">{error}</p>}
  </div>
}

function MoodControl({ value, onChange, error }) {
  const custom = !!value && !moodDirections.includes(value)
  return <div className={styles.mood}>
    <div className={styles.moodGrid} role="group" aria-label="원하는 브랜드 인상">
      {moodDirections.map((mood) => <button key={mood} type="button" className={styles.moodOption} aria-pressed={value === mood} onClick={() => onChange(mood)}>{mood}</button>)}
    </div>
    <details className={styles.custom} open={custom || undefined}>
      <summary>직접 적기</summary>
      <FormField label="원하는 느낌" multiline placeholder="작가님만의 표현으로 적어주세요." value={custom ? value : ''} onChange={(event) => onChange(event.target.value)} />
    </details>
    {error && <p className={styles.error} role="alert">{error}</p>}
  </div>
}

export default function StoryQuestionPage() {
  const stage = useOnboardingStage('start')
  const { start: startJob } = useMockJob()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [error, setError] = useState('')
  const { answers, details, skipped, summaries, followups, direction, data, store, update } = stage
  const view = params.get('view')
  const q = Number(params.get('q') || 0)
  const pane = params.get('pane') || 'answer'
  const question = storyQuestions[q]
  const snapshot = () => store.getSnapshot().data
  const go = (search, options) => { setError(''); navigate(base + search, options) }

  function setSkipped(index, value) {
    update((s) => ({ ...s, skipped: { ...s.skipped, [index]: value }, direction: { ...s.direction, approved: false } }))
  }

  function prepareDirections() {
    startJob({
      kind: 'brand-drafts', label: '브랜드 초안 3안',
      produce: () => ({ candidates: firstDirections(snapshot()), basis: firstDirectionBasis(snapshot()) }),
      inputKey: () => firstDirectionBasis(snapshot()),
      apply: ({ candidates, basis }) => {
        update((s) => ({ ...s, direction: replaceCandidates(candidates, basis) }))
        navigate(base + '?view=choose')
      },
    })
  }

  // 이미 준비한 후보가 있으면 다시 만들지 않고 보여준다(편집 보존). 답이 바뀐 경우 화면에서 다시 준비를 고를 수 있다.
  function toDirections() {
    if (direction.candidates.length) go(direction.selected !== null ? '?view=review' : '?view=choose')
    else prepareDirections()
  }

  if (view === 'choose' || view === 'review') {
    const evidence = storyEvidence(stage)
    const evidenceText = storyQuestions.map(({ summaryLabel }, i) => `${summaryLabel}: ${skipped[i] ? '나중에 답하기로 남겨뒀어요.' : evidence[i] || '아직 적지 않으셨어요.'}`).join('\n')
    const stale = direction.basis !== null && direction.basis !== firstDirectionBasis(data)
      ? '앞의 답변이 바뀌었어요. 지금 후보는 이전 답변으로 준비한 것이에요. 고친 문장은 그대로 두었으니 필요하면 다시 준비해 주세요.' : ''
    return <ChoiceStep
      key={view}
      item={direction} phase={view}
      copy={{ choose: '작가님의 이야기를 세 방향으로 정리했어요.', review: '이 이야기가 작가님답게 느껴지나요?', use: view === 'choose' ? '한 방향을 골라 뒤의 브랜드 기준으로 이어갈게요.' : '고른 방향을 브랜드의 첫 기준으로 쓸게요.', regenerate: '세 방향 다시 준비' }}
      evidence={evidenceText} evidenceSummary="앞에서 적은 이야기 보기" stale={stale}
      chooseHint={evidence.every((v) => !v) ? '앞의 답을 모두 건너뛰어 사실을 담지 않은 표현 방향만 준비했어요.' : '한 방향을 골라주세요.'}
      onSelect={(i) => { update((s) => ({ ...s, direction: selectChoice(s.direction, i) })); go('?view=review') }}
      onEdit={(value) => update((s) => ({ ...s, direction: editChoice(s.direction, value) }))}
      onRegenerate={prepareDirections}
      onChoose={() => go('?view=choose')}
      onPrevious={() => go(view === 'review' ? '?view=choose' : '?q=4&pane=summary')}
      confirmLabel="이 방향으로 이어갈게요"
      onConfirm={() => {
        store.update((d) => {
          const start = { ...d.stages.start, direction: { ...d.stages.start.direction, approved: true } }
          const next = { ...d, stages: { ...d.stages, start } }
          return recordResult(next, { source: 'brand-first-document', title: (workshopName(d) || '우리 공방') + ' 첫 브랜드 문서', type: '브랜드 문서', text: choiceText(start.direction) })
        })
        navigate(getQuestionCheckpointPath('start'))
      }}
    />
  }

  const answer = answers[q] || ''
  const title = question.title(aboutAnswer(data, 'workField').trim())
  const use = <><strong>이 이야기는 이렇게 쓰여요</strong><span>{question.effect}</span></>

  if (pane === 'detail') return <QuestionSurface title={question.more} use="떠오르지 않으면 비우고 계속해도 돼요." label={'처음 이야기 ' + (q + 1) + ' 보충'}>
    <FormField label="편하게 들려주세요" multiline placeholder="기억나는 장면이나 작은 에피소드를 적어주세요." value={details[q] || ''}
      onChange={(event) => update((s) => ({ ...s, details: { ...s.details, [q]: event.target.value }, direction: { ...s.direction, approved: false } }))} help="선택 사항이에요. 적은 내용은 정리에 함께 담겨요." />
    <QuestionNav label="이야기 이동">
      <Button variant="secondary" onClick={() => go('?q=' + q)}>이전으로</Button>
      <Button onClick={() => startJob({
        kind: 'summary', label: '답변 정리',
        produce: () => storySummary(snapshot().stages.start, q),
        inputKey: () => storySummary(snapshot().stages.start, q),
        apply: (summary) => { update((s) => ({ ...s, summaries: { ...s.summaries, [q]: summary } })); navigate(base + '?q=' + q + '&pane=summary') },
      })}>내용 정리하기</Button>
    </QuestionNav>
  </QuestionSurface>

  if (pane === 'summary') {
    const current = storySummary(stage, q)
    return <QuestionSurface title="들려주신 이야기를 정리했어요." use={question.effect} label={'처음 이야기 ' + (q + 1) + ' 정리'}>
      <div className={styles.review}>
        <p className={styles.hint}>작가님이 적어주신 내용</p>
        <p>{q === 4 ? [answer + '점', details[q]].filter(Boolean).join('\n') : current}</p>
      </div>
      {summaries[q] === current
        ? <Notice tone="status" role="status">다음 브랜드 방향에 이 이야기를 활용할게요.</Notice>
        : <Notice>정리한 뒤 답이 바뀌었어요. 지금 적힌 내용으로 이어가요.</Notice>}
      <QuestionNav label="이야기 이동">
        <Button variant="secondary" onClick={() => go('?q=' + q + '&pane=detail')}>이전으로</Button>
        <Button onClick={() => q < 4 ? go('?q=' + (q + 1)) : toDirections()}>{q < 4 ? '다음 이야기로' : '브랜드 방향 보기'}</Button>
      </QuestionNav>
    </QuestionSurface>
  }

  function next() {
    if (!isStoryAnswerValid(q, answer)) {
      setError(q === 4 ? '슬라이더에서 이번 달 목표 수량을 골라주세요.' : '작가님의 생각을 짧은 문장으로 들려주세요. (5자 이상)')
      return
    }
    if (skipped[q]) setSkipped(q, false)
    go('?q=' + q + '&pane=detail')
  }
  function skip() {
    setSkipped(q, true)
    if (q < 4) go('?q=' + (q + 1))
    else toDirections()
  }
  const change = (value) => { setError(''); stage.updateAnswers({ [q]: value }) }

  return <QuestionSurface title={title} label={'처음 이야기 ' + (q + 1) + ' / 5'}
    top={<Button variant="quiet" size="small" onClick={skip}>이 질문은 나중에 답할게요</Button>}>
    <p className={styles.use}>{use}</p>
    {skipped[q] && <Notice>이 질문은 나중에 답하기로 남겨뒀어요. 적어둔 초안은 보관하지만 제안 근거에는 쓰지 않아요.</Notice>}
    {q === 4 ? <GoalControl value={answer} onChange={change} error={error} />
      : q === 3 ? <MoodControl value={answer} onChange={change} error={error} />
        : <FormField label={question.label} multiline placeholder={question.hint} value={answer} error={error || undefined} onChange={(event) => change(event.target.value)} />}
    {q < 3 && <div className={styles.help}>
      <Button variant="secondary" size="small" onClick={() => startJob({ kind: 'followup', label: '생각을 꺼내는 질문 준비', produce: () => storyFollowup(q), apply: (text) => update((s) => ({ ...s, followups: { ...s.followups, [q]: text } })) })}>무엇부터 적을지 모르겠어요</Button>
      {followups[q] && <Notice role="status">{followups[q]}</Notice>}
    </div>}
    <QuestionNav label="이야기 이동">
      <Button variant="secondary" onClick={() => q > 0 ? go('?q=' + (q - 1) + (isStoryAnswerValid(q - 1, answers[q - 1]) ? '&pane=summary' : '')) : navigate(getQuestionCheckpointPath('about'))}>이전으로</Button>
      <Button onClick={next}>다음으로</Button>
    </QuestionNav>
  </QuestionSurface>
}
