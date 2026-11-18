import { useEffect, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { useMockJob } from '../../app/mockJobContext'
import { choiceText, editChoice, recordResult, replaceCandidates, selectChoice, workshopName } from '../../app/onboardingModel'
import { useOnboardingStage } from '../../app/onboardingState'
import { getQuestionCheckpointPath } from '../../app/navigation'
import { brandBenefits, brandFriendly, brandIntroSlides, brandLayerNames, designBenefits, designFriendly, designLayerNames } from '../../app/questionContent'
import { brandBrief, brandCandidates, designBasis, designCandidates } from '../../services/mock/onboardingMockService'
import Button from '../../components/common/Button'
import ChoiceStep from '../../components/questions/ChoiceStep'
import Dialog from '../../components/questions/Dialog'
import { Notice, QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import styles from '../../components/questions/Question.module.css'

const object = (word) => {
  const code = word.charCodeAt(word.length - 1) - 0xac00
  return word + (code >= 0 && code <= 11171 && code % 28 ? '을' : '를')
}

const configs = {
  brand: {
    title: '브랜드 정리', base: '/questions/brand', friendly: brandFriendly, names: brandLayerNames, benefits: brandBenefits, jobKind: 'brand-layer', minLength: 5,
    generate: brandCandidates, basis: brandBrief,
    confirm: (last) => last ? '브랜드 저장하고 상품으로' : '확정하고 다음 이야기',
    result: (d) => ({ source: 'brand-document', title: (workshopName(d) || '우리 공방') + ' 브랜드 문서', type: '브랜드 문서', text: d.stages.brand.items.map((item, i) => brandFriendly[i] + ' (' + brandLayerNames[i] + ')\n' + choiceText(item)).join('\n\n') }),
    firstPrevious: '/questions/brand?intro=2',
  },
  design: {
    title: '디자인', base: '/questions/design', friendly: designFriendly, names: designLayerNames, benefits: designBenefits, jobKind: 'design', minLength: 1,
    generate: designCandidates, basis: designBasis, showVisual: true,
    confirm: (last) => last ? '브랜드 준비 마치기' : '확정하고 다음 항목',
    result: (d) => ({ source: 'design-system', title: (workshopName(d) || '우리 공방') + ' 디자인 자산', type: '디자인 자산', text: d.stages.design.items.map((item, i) => designLayerNames[i] + ' · ' + (item.candidates[item.selected]?.title || '') + '\n' + choiceText(item)).join('\n\n') }),
    firstPrevious: getQuestionCheckpointPath('products'),
  },
}

function BrandIntro({ page, introSeen, onBegin }) {
  const navigate = useNavigate()
  const [title, first, second] = brandIntroSlides[page]
  const last = page === brandIntroSlides.length - 1
  return <QuestionSurface title={title} label={'브랜드 정리 안내 ' + (page + 1) + ' / 3'}>
    <p className={styles.eyebrow}>{page + 1} / {brandIntroSlides.length}</p>
    <div className={styles.document}><section><p>{first}</p><p>{second}</p></section></div>
    <QuestionNav label="브랜드 정리 안내">
      <Button variant="secondary" onClick={() => navigate(page ? '/questions/brand?intro=' + (page - 1) : getQuestionCheckpointPath('start'))}>{page ? '← 이전 글' : '← 이야기로 돌아가기'}</Button>
      <Button onClick={() => last ? onBegin() : navigate('/questions/brand?intro=' + (page + 1))}>{last ? (introSeen ? '브랜드 정리로 돌아가기' : '브랜드 정리 시작하기') : '다음 글 →'}</Button>
    </QuestionNav>
  </QuestionSurface>
}

export default function ChoiceItemsPage({ stageId }) {
  const config = configs[stageId]
  const stage = useOnboardingStage(stageId)
  const { data, store, update } = stage
  const { job, start } = useMockJob()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [outlineOpen, setOutlineOpen] = useState(false)
  const [outlineMessage, setOutlineMessage] = useState('')
  const [stopped, setStopped] = useState(null)
  const intro = params.has('intro') ? Number(params.get('intro')) : null
  const index = Number(params.get('item') || 0)
  const view = params.get('view')
  const item = stage.items[index]
  const phase = view === 'choose' || view === 'review' ? view : 'prepare'
  const last = index === stage.items.length - 1
  const go = (search, options) => navigate(config.base + search, options)
  const snapshot = () => store.getSnapshot().data
  const setItem = (recipe) => update((s) => ({ ...s, items: s.items.map((current, i) => i === index ? recipe(current) : current) }))

  function regenerate() {
    setStopped(null)
    generate()
  }

  function generate() {
    const target = index
    start({
      kind: config.jobKind, label: config.title + ' ' + config.friendly[target] + ' 제안',
      produce: () => ({ candidates: config.generate(target, snapshot()), basis: config.basis(target, snapshot()) }),
      inputKey: () => JSON.stringify(snapshot().stages[stageId].items[target]),
      apply: ({ candidates, basis }) => {
        update((s) => ({ ...s, items: s.items.map((current, i) => i === target ? replaceCandidates(candidates, basis) : current) }))
        navigate(config.base + '?item=' + target + '&view=choose', { replace: true })
      },
      onCancel: () => { setStopped(target) },
      onDismiss: () => { setStopped(target) },
    })
  }

  // 처음 들어온 항목은 바로 세 방향 준비를 시작한다(중단·실패 후에는 자동 재시작하지 않음).
  const autoGenerate = intro === null && phase === 'prepare' && !item.candidates.length && !job && stopped !== index
  useEffect(() => {
    if (autoGenerate) generate()
  })

  if (stageId === 'brand' && intro !== null) return <BrandIntro page={intro} introSeen={stage.introSeen} onBegin={() => {
    update((s) => s.introSeen ? s : { ...s, introSeen: true })
    const firstOpen = stage.items.findIndex((current) => !current.approved)
    go('?item=' + (firstOpen < 0 ? 0 : firstOpen))
  }} />

  const friendly = config.friendly[index]
  const reachable = (i) => stage.items.slice(0, i).every((current) => current.approved)
  const top = <>
    {stageId === 'brand' && <Button variant="quiet" size="small" onClick={() => go('?intro=0')}>안내 다시 보기</Button>}
    <button type="button" className={styles.trigger} onClick={() => { setOutlineMessage(''); setOutlineOpen(true) }} aria-haspopup="dialog">
      <span className="sr-only">{config.title} </span>{index + 1} / {stage.items.length} · 전체 항목 보기
    </button>
  </>
  const evidence = stageId === 'brand' ? brandBrief(index, data) : data.stages.brand.items[6].approved ? '눈에 보이는 인상: ' + choiceText(data.stages.brand.items[6]) : ''
  const stale = item.basis !== null && item.basis !== config.basis(index, data)
    ? (stageId === 'brand' ? '앞의 답변이 바뀌었어요. 지금 후보는 이전 답변으로 준비한 것이에요.' : '공방 이름이 바뀌었어요. 지금 후보는 이전 이름으로 준비한 것이에요.') + ' 고친 문장은 그대로 두었으니 필요하면 다시 준비해 주세요.' : ''

  function previous() {
    if (index === 0) navigate(config.firstPrevious)
    else go('?item=' + (index - 1))
  }

  function confirm() {
    if (!last) {
      setItem((current) => ({ ...current, approved: true }))
      go('?item=' + (index + 1))
      return
    }
    store.update((d) => {
      const items = d.stages[stageId].items.map((current, i) => i === index ? { ...current, approved: true } : current)
      const next = { ...d, stages: { ...d.stages, [stageId]: { ...d.stages[stageId], items } } }
      return items.every((current) => current.approved) ? recordResult(next, config.result(next)) : next
    })
    const firstOpen = snapshot().stages[stageId].items.findIndex((current) => !current.approved)
    navigate(firstOpen < 0 ? getQuestionCheckpointPath(stageId) : config.base + '?item=' + firstOpen)
  }

  return <>
    <ChoiceStep key={index + '-' + phase} item={item} phase={phase} top={top}
      copy={{ prepare: object(friendly) + ' 준비하고 있어요.', choose: friendly + '에 어울리는 방향을 골라볼까요?', review: object(friendly) + ' 이렇게 정할까요?', use: config.benefits[index] }}
      evidence={evidence} stale={stale} showVisualInReview={config.showVisual} minLength={config.minLength}
      onSelect={(i) => { setItem((current) => selectChoice(current, i)); go('?item=' + index + '&view=review') }}
      onEdit={(value) => setItem((current) => editChoice(current, value))}
      onRegenerate={regenerate}
      onChoose={() => go('?item=' + index + '&view=choose')}
      onPrevious={previous}
      onConfirm={confirm}
      confirmLabel={config.confirm(last)}
    />
    {outlineOpen && <Dialog title={config.title + ' 항목'} onClose={() => setOutlineOpen(false)}>
      <ol className={styles.outline}>
        {config.friendly.map((name, i) => <li key={name}>
          <Button variant={i === index ? 'secondary' : 'quiet'} aria-current={i === index ? 'step' : undefined} onClick={() => {
            if (!reachable(i)) { setOutlineMessage('앞의 항목부터 확정해 주세요.'); return }
            setOutlineOpen(false)
            go('?item=' + i)
          }}>
            <span className={styles.outlineIndex} aria-hidden="true">{stage.items[i].approved ? '✓' : i + 1}</span>
            <span>{name}<span className="sr-only">{stage.items[i].approved ? ' (확정)' : reachable(i) ? '' : ' (앞 항목 확정 후 열림)'}</span></span>
          </Button>
        </li>)}
      </ol>
      {outlineMessage && <Notice tone="attention" role="alert">{outlineMessage}</Notice>}
    </Dialog>}
  </>
}
