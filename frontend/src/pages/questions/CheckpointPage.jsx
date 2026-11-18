import { useEffect, useRef } from 'react'
import { useNavigate } from 'react-router-dom'
import { useMockJob } from '../../app/mockJobContext'
import { checkpointRecord, checkpointSignature, primaryProduct, recordResult } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { questionCompletePath, questionStages } from '../../app/navigation'
import { checkpointMeta } from '../../app/questionContent'
import { buildCheckpointSections } from '../../services/mock/onboardingMockService'
import Button from '../../components/common/Button'
import StatusBadge from '../../components/common/StatusBadge'
import { Notice, QuestionNav, QuestionSurface } from '../../components/questions/QuestionParts'
import styles from '../../components/questions/Question.module.css'

function backPathFor(stageId, data) {
  if (stageId === 'about') return '/questions/about?step=6'
  if (stageId === 'products') {
    const product = primaryProduct(data)
    return product ? '/questions/products/' + product.id + '/photos' : '/questions/products'
  }
  if (stageId === 'brand') return '/questions/brand?item=6&view=review'
  if (stageId === 'design') return '/questions/design?item=4&view=review'
  return '/questions/start?view=review'
}

// 진입하면 현재 답변으로 모의 정리를 준비해 읽기 전용으로 보여준다. 원답 수정은 이전 단계에서 한다.
export default function CheckpointPage({ stageId }) {
  const { data, store } = useOnboarding()
  const { job, start } = useMockJob()
  const navigate = useNavigate()
  const stopped = useRef(false)
  const meta = checkpointMeta[stageId]
  const record = checkpointRecord(stageId, data)
  const signature = checkpointSignature(stageId, data)
  const ready = !!record && record.signature === signature && Array.isArray(record.sections) && record.sections.length > 0
  const accepted = ready && record.accepted === true
  const backPath = backPathFor(stageId, data)
  const index = questionStages.findIndex(({ id }) => id === stageId)
  const nextPath = questionStages[index + 1]?.path || questionCompletePath

  useEffect(() => {
    if (ready || job || stopped.current) return
    const snapshot = () => store.getSnapshot().data
    start({
      kind: 'checkpoint', label: meta.label + ' 정리',
      produce: () => ({ signature: checkpointSignature(stageId, snapshot()), sections: buildCheckpointSections(stageId, snapshot()) }),
      inputKey: () => checkpointSignature(stageId, snapshot()),
      apply: ({ signature: nextSignature, sections }) => store.update((d) => ({ ...d, checkpoints: { ...d.checkpoints, [stageId]: { signature: nextSignature, sections, accepted: false } } })),
      onCancel: () => { stopped.current = true; navigate(backPath) },
      onDismiss: () => { stopped.current = true; navigate(backPath) },
    })
  }, [ready, job, start, store, stageId, meta.label, navigate, backPath])

  function accept() {
    store.update((d) => {
      const current = checkpointRecord(stageId, d)
      if (!current || current.signature !== checkpointSignature(stageId, d)) return d
      const next = { ...d, checkpoints: { ...d.checkpoints, [stageId]: { ...current, accepted: true } } }
      return recordResult(next, { source: 'question-checkpoint-' + stageId, title: meta.label + ' 정리 문서', type: '단계 정리', text: current.sections.map(([heading, value]) => heading + '\n' + value).join('\n\n') })
    })
    navigate(nextPath)
  }

  return <QuestionSurface title={ready ? meta.title : '지금까지의 내용을 정리하고 있어요.'} label={meta.label + ' 정리·확인'}
    use={ready ? '들려주신 내용을 한눈에 살펴보세요. 사실이 다르면 이전 단계로 돌아가 원래 답을 고쳐주세요.' : '잠시만 기다려주세요. 다음 단계에서 다시 쓸 내용을 모으고 있어요.'}
    top={accepted ? <StatusBadge>확인 완료</StatusBadge> : record?.accepted ? <StatusBadge tone="attention">답이 바뀌어 다시 확인 필요</StatusBadge> : null}>
    <p className={styles.eyebrow}>{meta.label} · 모의 정리 (실제 AI 미연결 · 입력한 내용만 엮었어요)</p>
    {ready
      ? <div className={styles.document}>{record.sections.map(([heading, value]) => <section key={heading}><h2>{heading}</h2><p>{value}</p></section>)}</div>
      : <Notice role="status">답변을 확인하고 있어요.</Notice>}
    <QuestionNav label="단계 정리 이동">
      <Button variant="secondary" onClick={() => navigate(backPath)}>{meta.back}</Button>
      {ready && <Button onClick={accept}>{meta.next}</Button>}
    </QuestionNav>
  </QuestionSurface>
}
