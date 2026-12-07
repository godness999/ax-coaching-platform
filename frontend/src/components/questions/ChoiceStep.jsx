import { useId, useState } from 'react'
import { GridFieldStack } from '../grid/GridCanvas'
import { GridBodyTools, GridButton, GridChoice, GridChoiceGrid, GridField, GridToolButton } from '../grid/GridParts'
import { GridRefreshIcon } from '../grid/GridIcons'
import ChoiceVisual from './ChoiceVisual'
import Dialog from './Dialog'
import Button from '../common/Button'
import { getBrandReferencePhoto } from './brandReferencePhotos'
import { Notice, QuestionSurface } from './QuestionParts'
import styles from './Question.module.css'

// 항목 코드 → 원본 선택지 견본 종류(data-visual). 사진이 있으면 brand, 디자인 견본은 항목별, 그 밖은 글.
const visualOf = { DESIGN_PALETTE: 'color', DESIGN_TYPOGRAPHY: 'type', DESIGN_LOGO: 'symbol', DESIGN_FORMAT: 'ratio', DESIGN_STYLE: 'style' }

/**
 * 처음 이야기·브랜드·디자인이 함께 쓰는 '후보 비교 → 선택 → 선택 후 편집 → 확정' 화면.
 * 선택은 확정이 아니며, 후보마다 편집문을 따로 보관한다. 후보는 서버 ID(choiceCandidateId)로만 구분한다.
 * UI-R2: 비교 화면은 원본 선택지 슬롯(사진 배경형·갤러리형·글형)에, 이동은 원형 화살표에 둔다. 상태·오류는 본문 맨 위에 항상 보인다.
 * - textOf(candidate): 화면에 보일 문장(저장 대기 입력 → 서버 편집문 → 원문)
 * - mark(candidate): 후보 카드에 붙일 표시(고친 문장·저장하지 않은 문장 등)
 * - top: 본문 위 도구 줄 오른쪽에 둘 보조 동작(GridToolButton)
 * - onConfirm이 없으면 확정 화살표를 비활성으로 두고 confirmNote를 곁에 연결한다.
 */
export default function ChoiceStep({
  item, phase, top, copy, evidence, evidenceSummary = '앞에서 들려주신 말 보기', stale, designContext,
  textOf, mark, hasEdits = false, onSelect, onEdit, onRegenerate, onChoose, onPrevious, onConfirm, confirmLabel, confirmNote,
  minLength = 1, chooseHint, status, busy = false, editError,
}) {
  const [editOpen, setEditOpen] = useState(false)
  const [confirmRegenerate, setConfirmRegenerate] = useState(false)
  const [evidenceOpen, setEvidenceOpen] = useState(false)
  const [error, setError] = useState('')
  const noteId = useId()
  const selectedId = item.selectedCandidateId
  const hasBrandPhotos = Boolean(getBrandReferencePhoto(item.itemKey, 0))
  const photoNote = <p className={styles.photoNote}>방향을 이해하기 위한 참고 사진이에요.</p>
  const evidenceButton = evidence && <GridToolButton onClick={() => setEvidenceOpen(true)} aria-haspopup="dialog">{evidenceSummary}</GridToolButton>
  const evidenceDialog = evidenceOpen && <Dialog title={evidenceSummary} onClose={() => setEvidenceOpen(false)} actions={<Button onClick={() => setEvidenceOpen(false)}>확인</Button>}>
    <p style={{ whiteSpace: 'pre-wrap', overflowWrap: 'anywhere' }}>{evidence}</p>
  </Dialog>

  function regenerate() {
    if (hasEdits && !confirmRegenerate) { setConfirmRegenerate(true); return }
    setConfirmRegenerate(false)
    onRegenerate()
  }
  const regenerateNotice = confirmRegenerate && <Notice tone="attention" role="status">다시 준비하면 지금 세 후보와 후보별로 고친 문장이 새 후보로 바뀌어요. 확정한 내용은 새로 확정하기 전까지 그대로 있어요.</Notice>
  const regenerateTools = <>
    <GridToolButton tone="regenerate" disabled={busy} onClick={regenerate}><GridRefreshIcon />{confirmRegenerate ? '그래도 다시 준비하기' : copy.regenerate || '다른 방향 다시 보기'}</GridToolButton>
    {confirmRegenerate && <GridToolButton onClick={() => setConfirmRegenerate(false)}>지금 후보 유지하기</GridToolButton>}
  </>

  if (phase === 'choose') {
    const count = item.candidates.length
    return <>
      <QuestionSurface title={copy.choose} use={copy.use} kind="choices" navLabel="질문 이동"
        previous={{ label: '이전으로', onClick: onPrevious, disabled: busy }}
        next={selectedId !== null ? { label: '고른 방향 다시 보기', onClick: () => onSelect(selectedId), disabled: busy } : undefined}
        alerts={<>
          {stale && <Notice tone="attention">{stale}</Notice>}
          {selectedId === null && chooseHint && <Notice>{chooseHint}</Notice>}
          {hasBrandPhotos && photoNote}
          {regenerateNotice}
          {status}
        </>}>
        <GridBodyTools>
          <span className={styles.toolGroup}>{regenerateTools}</span>
          <span className={styles.toolGroup}>{evidenceButton}{top}</span>
        </GridBodyTools>
        <GridChoiceGrid count={count} label="세 가지 방향 중 선택">
          {item.candidates.map((candidate, i) => {
            const chosen = candidate.choiceCandidateId === selectedId
            const photo = getBrandReferencePhoto(item.itemKey, candidate.candidateNo)
            const visualId = photo || designContext ? `${noteId}-visual-${candidate.candidateNo}` : undefined
            const summary = photo && candidate.reason && candidate.summary !== candidate.reason && candidate.summary
            const visual = photo ? 'brand' : designContext ? visualOf[item.itemKey] ?? 'style' : 'text'
            return <GridChoice key={candidate.choiceCandidateId} visual={visual} pressed={chosen} disabled={busy} aria-describedby={visualId}
              aria-label={'방향 ' + (i + 1) + ', ' + candidate.title + (chosen ? ' (선택됨)' : '') + ' 선택'} onClick={() => onSelect(candidate.choiceCandidateId)}
              number={'방향 ' + (i + 1) + (chosen ? ' · 선택함' : '')} heading={candidate.title}
              preview={<ChoiceVisual candidate={candidate} photo={photo} id={visualId} itemKey={item.itemKey} designContext={designContext} />}
              reason={<>{summary && <span className={styles.brandChoiceSummary}>{summary}</span>}{candidate.reason || candidate.summary}</>}>
              {mark?.(candidate)}
            </GridChoice>
          })}
        </GridChoiceGrid>
      </QuestionSurface>
      {evidenceDialog}
    </>
  }

  if (phase === 'review') {
    const selected = item.candidates.find((candidate) => candidate.choiceCandidateId === selectedId)
    const photo = getBrandReferencePhoto(item.itemKey, selected?.candidateNo)
    const wideReview = ['DESIGN_TYPOGRAPHY', 'DESIGN_FORMAT', 'DESIGN_LOGO'].includes(item.itemKey) && Boolean(selected)
    const panelClass = photo ? styles.brandSelected : wideReview ? styles.designReview : ''
    const value = selected ? textOf(selected) : ''
    const fieldError = error || editError
    const reviewText = <>
      {editOpen
        ? <GridFieldStack><GridField label="문장 수정" multiline fit={false} help="수정한 내용은 이 방향에만 저장돼요. 다른 방향을 봐도 남아 있어요. 5,000자까지 적을 수 있어요." value={value}
          error={fieldError || undefined} onChange={(event) => { setError(''); onEdit(event.target.value) }} /></GridFieldStack>
        : <p>{value}</p>}
      {!editOpen && fieldError && <Notice tone="error" role="alert">{fieldError}</Notice>}
    </>
    const reviewTools = <div className={styles.tools}>
      <GridButton onClick={() => setEditOpen((open) => !open)} aria-expanded={editOpen}>{editOpen ? '수정 입력 닫기' : '문장 수정하기'}</GridButton>
      <GridButton disabled={busy} onClick={onChoose}>다른 방향 보기</GridButton>
    </div>
    const submit = () => {
      if (value.trim().length < minLength) {
        setError(minLength > 1 ? `${minLength}자 이상 적어주세요.` : '내용을 적어주세요.')
        setEditOpen(true)
        return
      }
      setError('')
      onConfirm()
    }
    return <>
      <QuestionSurface title={copy.review} use={copy.use} kind="review" navLabel="질문 이동"
        previous={{ label: '이전으로', onClick: onPrevious, disabled: busy }}
        next={onConfirm ? { label: confirmLabel, onClick: submit, disabled: busy } : { label: confirmLabel, disabled: true, describedBy: noteId }}
        alerts={<>
          {stale && <Notice tone="attention">{stale}</Notice>}
          {item.approved && <Notice tone="status" role="status">이 내용으로 확정했어요. 고치면 다시 확정해야 해요.</Notice>}
          {status}
        </>}>
        {(top || evidenceButton) && <div className={styles.reviewBar}>{evidenceButton}{top}</div>}
        {photo && photoNote}
        <div className={[styles.selected, panelClass].filter(Boolean).join(' ')}>
          <span className={styles.choiceNumber}>선택한 방향 · {selected?.title || '직접 정리'}</span>
          {(photo || designContext) && selected && <ChoiceVisual candidate={selected} photo={photo} itemKey={item.itemKey} designContext={designContext} review />}
          {photo || wideReview ? <div className={photo ? styles.brandReviewText : styles.designReviewText}>{reviewText}</div> : reviewText}
          {photo && reviewTools}
        </div>
        {!photo && reviewTools}
        {!onConfirm && <p id={noteId} className={styles.hint}>{confirmNote}</p>}
      </QuestionSurface>
      {evidenceDialog}
    </>
  }

  return <QuestionSurface title={copy.prepare} use={copy.use} kind="form" navLabel="질문 이동"
    previous={{ label: '이전으로', onClick: onPrevious, disabled: busy }}
    next={{ label: '세 방향 준비하기', onClick: onRegenerate, disabled: busy }}
    alerts={status}>
    <Notice role="status">세 방향을 준비하는 동안 잠시 기다려 주세요. 준비가 멈췄다면 다시 준비할 수 있어요.</Notice>
  </QuestionSurface>
}
