import { useId, useState } from 'react'
import Button from '../common/Button'
import FormField from '../common/FormField'
import ChoiceVisual from './ChoiceVisual'
import { getBrandReferencePhoto } from './brandReferencePhotos'
import { ContextDetails, Notice, QuestionNav, QuestionSurface, QuestionTools } from './QuestionParts'
import styles from './Question.module.css'

/**
 * 처음 이야기·브랜드·디자인이 함께 쓰는 '후보 비교 → 선택 → 선택 후 편집 → 확정' 화면.
 * 선택은 확정이 아니며, 후보마다 편집문을 따로 보관한다. 후보는 서버 ID(choiceCandidateId)로만 구분한다.
 * - textOf(candidate): 화면에 보일 문장(저장 대기 입력 → 서버 편집문 → 원문)
 * - mark(candidate): 후보 카드에 붙일 표시(고친 문장·저장하지 않은 문장 등)
 * - onConfirm이 없으면 확정 버튼을 비활성으로 두고 confirmNote를 버튼 곁에 연결한다.
 */
export default function ChoiceStep({
  item, phase, top, copy, evidence, evidenceSummary = '앞에서 들려주신 말 보기', stale, designContext,
  textOf, mark, hasEdits = false, onSelect, onEdit, onRegenerate, onChoose, onPrevious, onConfirm, confirmLabel, confirmNote,
  minLength = 1, chooseHint, status, busy = false, editError,
}) {
  const [editOpen, setEditOpen] = useState(false)
  const [confirmRegenerate, setConfirmRegenerate] = useState(false)
  const [error, setError] = useState('')
  const noteId = useId()
  const selectedId = item.selectedCandidateId
  const photoNote = <p className={styles.photoNote}>방향을 이해하기 위한 참고 사진이에요.</p>
  const hasBrandPhotos = Boolean(getBrandReferencePhoto(item.itemKey, 0))
  const context = evidence && <ContextDetails summary={evidenceSummary}>{evidence}</ContextDetails>

  function regenerate() {
    if (hasEdits && !confirmRegenerate) { setConfirmRegenerate(true); return }
    setConfirmRegenerate(false)
    onRegenerate()
  }
  const regenerateTools = <>
    {confirmRegenerate && <Notice tone="attention" role="status">다시 준비하면 지금 세 후보와 후보별로 고친 문장이 새 후보로 바뀌어요. 확정한 내용은 새로 확정하기 전까지 그대로 있어요.</Notice>}
    <QuestionTools>
      <Button variant="quiet" disabled={busy} onClick={regenerate}>{confirmRegenerate ? '그래도 다시 준비하기' : copy.regenerate || '다른 방향 다시 보기'}</Button>
      {confirmRegenerate && <Button variant="quiet" onClick={() => setConfirmRegenerate(false)}>지금 후보 유지하기</Button>}
    </QuestionTools>
  </>

  if (phase === 'choose') return <QuestionSurface title={copy.choose} use={copy.use} top={top} wide>
    {!hasBrandPhotos && context}
    {stale && <Notice tone="attention">{stale}</Notice>}
    {hasBrandPhotos && <div className={styles.brandChoiceIntro}>{photoNote}{context}</div>}
    <div className={styles.choiceGrid} role="group" aria-label="세 가지 방향 중 선택">
      {item.candidates.map((candidate, i) => {
        const chosen = candidate.choiceCandidateId === selectedId
        const photo = getBrandReferencePhoto(item.itemKey, candidate.candidateNo)
        const visualId = photo || designContext ? `${noteId}-visual-${candidate.candidateNo}` : undefined
        const summary = photo && candidate.reason && candidate.summary !== candidate.reason && candidate.summary
        return <button key={candidate.choiceCandidateId} type="button" className={photo ? `${styles.choice} ${styles.brandChoice}` : styles.choice}
          aria-pressed={chosen} disabled={busy} aria-describedby={visualId}
          aria-label={'방향 ' + (i + 1) + ', ' + candidate.title + (chosen ? ' (선택됨)' : '') + ' 선택'} onClick={() => onSelect(candidate.choiceCandidateId)}>
          <span className={styles.choiceNumber}>방향 {i + 1}{chosen ? ' · 선택함' : ''}</span>
          <span className={styles.choiceHeading}>{candidate.title}</span>
          <ChoiceVisual candidate={candidate} photo={photo} id={visualId} itemKey={item.itemKey} designContext={designContext} />
          {summary && <span className={styles.brandChoiceSummary}>{summary}</span>}
          <span className={styles.choiceReason}>{candidate.reason || candidate.summary}</span>
          {mark?.(candidate)}
        </button>
      })}
    </div>
    {status}
    {regenerateTools}
    <QuestionNav>
      <Button variant="secondary" disabled={busy} onClick={onPrevious}>이전으로</Button>
      {selectedId !== null ? <Button variant="secondary" disabled={busy} onClick={() => onSelect(selectedId)}>고른 방향 다시 보기</Button> : chooseHint && <span className={styles.hint}>{chooseHint}</span>}
    </QuestionNav>
  </QuestionSurface>

  if (phase === 'review') {
    const selected = item.candidates.find((candidate) => candidate.choiceCandidateId === selectedId)
    const photo = getBrandReferencePhoto(item.itemKey, selected?.candidateNo)
    const wideReview = ['DESIGN_TYPOGRAPHY', 'DESIGN_FORMAT', 'DESIGN_LOGO'].includes(item.itemKey) && Boolean(selected)
    const panelClass = photo ? styles.brandSelected : wideReview ? styles.designReview : ''
    const value = selected ? textOf(selected) : ''
    const fieldError = error || editError
    const reviewText = <>
      {editOpen
        ? <FormField label="문장 수정" multiline help="수정한 내용은 이 방향에만 저장돼요. 다른 방향을 봐도 남아 있어요. 5,000자까지 적을 수 있어요." value={value}
          error={fieldError || undefined} onChange={(event) => { setError(''); onEdit(event.target.value) }} />
        : <p>{value}</p>}
      {!editOpen && fieldError && <Notice tone="error" role="alert">{fieldError}</Notice>}
    </>
    const reviewTools = <QuestionTools>
      <Button variant="secondary" onClick={() => setEditOpen((open) => !open)} aria-expanded={editOpen}>{editOpen ? '수정 입력 닫기' : '문장 수정하기'}</Button>
      <Button variant="secondary" disabled={busy} onClick={onChoose}>다른 방향 보기</Button>
    </QuestionTools>
    const submit = () => {
      if (value.trim().length < minLength) {
        setError(minLength > 1 ? `${minLength}자 이상 적어주세요.` : '내용을 적어주세요.')
        setEditOpen(true)
        return
      }
      setError('')
      onConfirm()
    }
    return <QuestionSurface title={copy.review} use={copy.use} top={top} wide={wideReview}>
      {stale && <Notice tone="attention">{stale}</Notice>}
      {item.approved && <Notice tone="status" role="status">이 내용으로 확정했어요. 고치면 다시 확정해야 해요.</Notice>}
      {photo && photoNote}
      <div className={[styles.selected, panelClass].filter(Boolean).join(' ')}>
        <span className={styles.choiceNumber}>선택한 방향 · {selected?.title || '직접 정리'}</span>
        {(photo || designContext) && selected && <ChoiceVisual candidate={selected} photo={photo} itemKey={item.itemKey} designContext={designContext} review />}
        {photo || wideReview ? <div className={photo ? styles.brandReviewText : styles.designReviewText}>{reviewText}</div> : reviewText}
        {photo && reviewTools}
      </div>
      {status}
      {!photo && reviewTools}
      <QuestionNav>
        <Button variant="secondary" disabled={busy} onClick={onPrevious}>이전으로</Button>
        {onConfirm
          ? <Button disabled={busy} onClick={submit}>{confirmLabel}</Button>
          : <><Button disabled aria-describedby={noteId}>{confirmLabel}</Button><span id={noteId} className={styles.hint}>{confirmNote}</span></>}
      </QuestionNav>
    </QuestionSurface>
  }

  return <QuestionSurface title={copy.prepare} use={copy.use} top={top}>
    <Notice role="status">세 방향을 준비하는 동안 잠시 기다려 주세요. 준비가 멈췄다면 다시 준비할 수 있어요.</Notice>
    {status}
    <QuestionNav>
      <Button variant="secondary" disabled={busy} onClick={onPrevious}>이전으로</Button>
      <Button disabled={busy} onClick={onRegenerate}>세 방향 준비하기</Button>
    </QuestionNav>
  </QuestionSurface>
}
