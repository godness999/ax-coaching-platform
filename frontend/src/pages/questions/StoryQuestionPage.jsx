import { useCallback, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { getQuestionCheckpointPath } from '../../app/navigation'
import { useExternal, useOnboarding } from '../../app/onboardingState'
import { followup, goalPattern, summarize } from '../../app/onboardingWrites'
import { moodDirections, storyQuestions } from '../../app/questionContent'
import { storyKeys } from '../../services/api/onboarding'
import { GridFieldStack } from '../../components/grid/GridCanvas'
import { GridButton, GridField } from '../../components/grid/GridParts'
import ChoiceJob from '../../components/questions/ChoiceJob'
import SaveStatus from '../../components/questions/SaveStatus'
import { Notice, QuestionSurface } from '../../components/questions/QuestionParts'
import styles from './StoryQuestionPage.module.css'

const base = '/questions/start'

function GoalControl({ value, onChange, error }) {
  const current = goalPattern.test(value || '') ? Number(value) : 0
  const max = Math.min(999999, Math.max(500, Math.ceil((current || 500) / 100) * 100))
  return <div className={styles.goal}>
    <label className={styles.goalLabel} htmlFor="story-goal">이번 달 목표 <output htmlFor="story-goal" aria-live="polite">{current ? current + '점' : '아직 정하지 않았어요'}</output></label>
    <input id="story-goal" className={styles.range} type="range" min="0" max={max} step="1" value={current}
      aria-describedby="story-goal-hint" aria-invalid={error ? true : undefined} onChange={(event) => onChange(event.target.value === '0' ? '' : event.target.value)} />
    <div className={styles.scale} aria-hidden="true"><span>0점</span><span>{Math.round(max / 2)}점</span><span>{max}점+</span></div>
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
      <GridField label="원하는 느낌" multiline placeholder="작가님만의 표현으로 적어주세요." value={custom ? value : ''} onChange={(event) => onChange(event.target.value)} />
    </details>
    {error && <p className={styles.error} role="alert">{error}</p>}
  </div>
}

function requestMessage(result) {
  if (result.reason === 'save') return '입력을 먼저 저장하지 못해 요청하지 않았어요. 아래 안내를 확인해 주세요.'
  if (result.reason === 'conflict') return '다른 곳에서 먼저 저장해 요청하지 않았어요. 최신 저장본을 확인한 뒤 다시 요청해 주세요.'
  if (result.reason === 'rejected') return [result.error.message, ...result.error.error.fieldErrors.map((f) => f.message)].filter(Boolean).join(' ')
  if (result.reason === 'unknown') return '요청 결과를 확인하지 못했어요. 연결을 확인한 뒤 다시 요청해 주세요.'
  return '요청을 처리하지 못했어요. 다시 요청해 주세요.'
}

function formatStoryValue(field, value) {
  if (field === 'skipped') return value ? '나중에 답하기' : '답하기'
  return value
}

const validLocally = (q, value) => q === 4 ? goalPattern.test(value) : value.trim().length >= 5

export default function StoryQuestionPage() {
  const { store, data } = useOnboarding()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const q = Math.min(4, Math.max(0, Number(params.get('q') || 0)))
  const pane = params.get('pane') || 'answer'
  const questionKey = storyKeys[q]
  const draft = store.storyDraft(questionKey)
  const saveState = useExternal(draft)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [actionError, setActionError] = useState('')
  const directionSync = store.choice('DIRECTION')
  const directionState = useExternal(directionSync)
  const toChoose = useCallback(() => navigate(base + '?view=choose'), [navigate])
  const question = storyQuestions[q]
  const saved = data.storyAnswers[q]
  const direction = data.stages.start.direction
  const answer = draft.value('answerText') ?? ''
  const detail = draft.value('detailText') ?? ''
  const skipped = draft.value('skipped') === true

  async function act(task) {
    setBusy(true)
    setActionError('')
    try { await task() } finally { setBusy(false) }
  }
  // 이동 전에 이 질문의 입력을 저장한다. 저장하지 못하면 이동하지 않는다.
  const saveThen = (target) => act(async () => {
    if (await draft.flush()) navigate(target)
    else setActionError('입력을 저장하지 못해 이동하지 않았어요. 아래 안내를 확인해 주세요.')
  })
  // 후보가 있으면 보여주고(편집 보존), 없으면 서버에 세 방향 생성을 요청한다(D-CH-02). 결과는 작업이 끝난 뒤 D-ON-01로 받는다.
  const toDirections = () => {
    if (direction.candidates.length) navigate(base + (direction.selected !== null ? '?view=review' : '?view=choose'))
    else directionSync.generate()
  }
  const status = <>
    <SaveStatus draft={draft} format={formatStoryValue} />
    {actionError && <p className={styles.error} role="alert">{actionError}</p>}
    {q === 4 && directionState.notice && <Notice tone="status" role="status">{directionState.notice}</Notice>}
    {q === 4 && directionState.message && <Notice tone="error" role="alert">{directionState.message}</Notice>}
  </>
  // 마지막 질문의 모든 화면(답·보충·정리)에서 첫 방향 준비 작업을 보여준다(건너뛰기도 여기서 요청함).
  const job = q === 4 ? <ChoiceJob sync={directionSync} label="브랜드 초안 3안" kind="brand-drafts" onApplied={toChoose} /> : null

  if (pane === 'detail') return <>
    <QuestionSurface title={question.more} use="떠오르지 않으면 비우고 계속해도 돼요." kind="textarea" label={'처음 이야기 ' + (q + 1) + ' 보충'} navLabel="이야기 이동"
      previous={{ label: '이전으로', disabled: busy, onClick: () => saveThen(base + '?q=' + q) }}
      next={{ label: '내용 정리하기', disabled: busy, onClick: () => act(async () => {
        const result = await summarize(store, draft, questionKey)
        if (result.ok) navigate(base + '?q=' + q + '&pane=summary')
        else setActionError(requestMessage(result))
      }) }}>
      <GridFieldStack>
        <GridField label="편하게 들려주세요" multiline placeholder="기억나는 장면이나 작은 에피소드를 적어주세요." value={detail} error={saveState.fieldErrors.detailText}
          onChange={(event) => draft.edit({ detailText: event.target.value })} help="선택 사항이에요. 5,000자까지 적을 수 있고, 적은 내용은 정리에 함께 담겨요." />
      </GridFieldStack>
      {status}
    </QuestionSurface>
    {job}
  </>

  if (pane === 'summary') {
    const written = q === 4 ? [saved.answerText && saved.answerText + '점', saved.detailText].filter(Boolean).join('\n') : saved.summaryText
    return <>
      <QuestionSurface title="들려주신 이야기를 정리했어요." use={question.effect} kind="review" label={'처음 이야기 ' + (q + 1) + ' 정리'} navLabel="이야기 이동"
        previous={{ label: '이전으로', disabled: busy, onClick: () => saveThen(base + '?q=' + q + '&pane=detail') }}
        next={{ label: q < 4 ? '다음 이야기로' : '브랜드 방향 보기', disabled: busy, onClick: () => q < 4 ? saveThen(base + '?q=' + (q + 1)) : act(async () => {
          if (await draft.flush()) toDirections()
          else setActionError('입력을 저장하지 못해 요청하지 않았어요. 아래 안내를 확인해 주세요.')
        }) }}>
        <div className={styles.review}>
          <p className={styles.hint}>작가님이 적어주신 내용</p>
          <p>{saved.summaryText === null ? '아직 정리하지 않았어요.' : written}</p>
        </div>
        {saved.summaryText !== null && saved.summaryCurrent
          ? <Notice tone="status" role="status">다음 브랜드 방향에 이 이야기를 활용할게요.</Notice>
          : <Notice>{saved.summaryText === null ? '‘다시 정리하기’를 누르면 지금 저장된 답으로 정리해요.' : '정리한 뒤 답이 바뀌었어요. 지금 적힌 내용으로 다시 정리할 수 있어요.'}</Notice>}
        {(saved.summaryText === null || !saved.summaryCurrent) && <div className={styles.help}>
          <GridButton disabled={busy} onClick={() => act(async () => {
            const result = await summarize(store, draft, questionKey)
            if (!result.ok) setActionError(requestMessage(result))
          })}>다시 정리하기</GridButton>
        </div>}
        {status}
      </QuestionSurface>
      {job}
    </>
  }

  function next() {
    if (!validLocally(q, answer)) {
      setError(q === 4 ? '슬라이더에서 이번 달 목표 수량을 골라주세요.' : '작가님의 생각을 짧은 문장으로 들려주세요. (5자 이상)')
      return
    }
    if (skipped) draft.edit({ skipped: false })
    act(async () => {
      if (!await draft.flush()) {
        setActionError('입력을 저장하지 못해 이동하지 않았어요. 아래 안내를 확인해 주세요.')
        return
      }
      // 유효 답 판정은 서버 응답(valid)을 따른다.
      if (!store.getSnapshot().data.storyAnswers[q].valid) {
        setError('서버에서 유효한 답으로 확인하지 못했어요. 답을 다시 확인해 주세요.')
        return
      }
      navigate(base + '?q=' + q + '&pane=detail')
    })
  }
  function skip() {
    setError('')
    draft.edit({ skipped: true })
    act(async () => {
      if (!await draft.flush()) {
        setActionError('건너뛰기를 저장하지 못해 이동하지 않았어요. 아래 안내를 확인해 주세요.')
        return
      }
      if (q < 4) navigate(base + '?q=' + (q + 1))
      else toDirections()
    })
  }
  const change = (value) => { setError(''); draft.edit({ answerText: value }) }
  const answerError = error || saveState.fieldErrors.answerText
  const title = question.title((data.profile.workField ?? '').trim())

  return <>
    <QuestionSurface title={title} use={question.hint} kind={q === 3 ? 'form' : q === 4 ? 'slider' : 'textarea'} label={'처음 이야기 ' + (q + 1) + ' / 5'} navLabel="이야기 이동"
      skip={{ label: '이 질문은 나중에 답할게요', disabled: busy, onClick: skip }}
      previous={{ label: '이전으로', disabled: busy, onClick: () => saveThen(q > 0
        ? base + '?q=' + (q - 1) + (data.storyAnswers[q - 1].valid ? '&pane=summary' : '')
        : getQuestionCheckpointPath('about')) }}
      next={{ label: '다음으로', disabled: busy, onClick: next }}>
      <p className={styles.use}><strong>이 이야기는 이렇게 쓰여요</strong><span>{question.effect}</span></p>
      {skipped && <Notice>이 질문은 나중에 답하기로 남겨뒀어요. 적어둔 초안은 보관하지만 제안 근거에는 쓰지 않아요.</Notice>}
      {q === 4 ? <GoalControl value={answer} onChange={change} error={answerError} />
        : q === 3 ? <MoodControl value={answer} onChange={change} error={answerError} />
          : <GridFieldStack><GridField label={question.label} multiline value={answer} error={answerError || undefined} onChange={(event) => change(event.target.value)} /></GridFieldStack>}
      {q < 3 && <div className={styles.help}>
        <GridButton disabled={busy} onClick={() => act(async () => {
          const result = await followup(store, draft, questionKey)
          if (!result.ok) setActionError(requestMessage(result))
        })}>무엇부터 적을지 모르겠어요</GridButton>
        {saved.followupText && <Notice role="status">{saved.followupText}</Notice>}
      </div>}
      {status}
    </QuestionSurface>
    {job}
  </>
}
