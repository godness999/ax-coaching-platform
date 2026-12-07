import { useState } from 'react'
import { formatSavedAt } from '../../app/workDraftModel'
import Button from '../common/Button'
import Dialog from '../questions/Dialog'
import focus from './WorkFocus.module.css'

// 제작 5단계 ‘추가 검토와 수정 의견’(원본 task-flows.js 5단계 접힌 영역, DESIGN.md ‘제작 5단계 AI 검토·개선 제안’).
// 서버 검토 결과(EP-RV-03)만 보인다. 점수·평가 같은 값을 만들지 않는다. 제안 선택은 화면 상태일 뿐 저장하지 않으며,
// 보류(EP-RV-04)와 반영(EP-RV-05)은 서버 응답으로만 상태를 바꾼다. 위치 값은 숫자로 보이지 않는다.
// props: state(app/workDocumentAiReview.js), target(5단계 확인 대상 또는 null), request { disabled, reason, label }, applyBlocked(반영할 수 없는 이유),
//   busy(다른 저장·확정·반영 처리 중), active(검토 진행 중), handlers { onStart, onShowDialog, onRetryLoad, onDecide, onApply, onLoadHistory, onOpen }

const decisionLabels = { PENDING: '미결정', DEFERRED: '보류함' }

function Suggestion({ s, checked, onCheck, checkDisabled, onDecide, decideDisabled, deciding }) {
  const applied = s.decision === 'APPLIED'
  const base = 'work-review-suggestion-' + s.contentReviewSuggestionId
  return <li className={focus.historyRow + ' ' + focus.reviewSuggestion} aria-labelledby={base + '-title'} data-decision={s.decision}>
    <p className={focus.historyMain}>
      <strong id={base + '-title'}>제안 {s.sequenceNo}</strong>
      <span className={focus.reviewState}>{applied ? '반영함' : decisionLabels[s.decision]}</span>
    </p>
    <dl className={focus.reviewTexts}>
      <div><dt>지금 문장</dt><dd>{s.originalText}</dd></div>
      <div><dt>바꿀 문장</dt><dd>{s.replacementText}</dd></div>
      <div><dt>바꾸는 이유</dt><dd>{s.reason}</dd></div>
    </dl>
    {!applied && <div className={focus.reviewActions}>
      <label className={focus.reviewCheck}>
        <input type="checkbox" checked={checked} disabled={checkDisabled} aria-label={'제안 ' + s.sequenceNo + ' 반영하기'} onChange={(event) => onCheck(event.target.checked)} />
        이 제안 반영하기
      </label>
      <button type="button" className={focus.inlineButton} disabled={decideDisabled} aria-busy={deciding || undefined}
        aria-label={deciding ? undefined : '제안 ' + s.sequenceNo + (s.decision === 'DEFERRED' ? ' 보류 해제' : ' 보류')}
        onClick={() => onDecide(s.decision === 'DEFERRED' ? 'PENDING' : 'DEFERRED')}>
        {deciding ? '저장하는 중…' : s.decision === 'DEFERRED' ? '보류 해제' : '보류'}
      </button>
    </div>}
  </li>
}

export default function ContentReviewPanel({ state, target, request, applyBlocked, busy, active, handlers }) {
  const [userOpen, setUserOpen] = useState(null)
  const [selection, setSelection] = useState({ reviewId: null, ids: [] })
  const [confirming, setConfirming] = useState(false)
  const shown = state.shown
  const reviewId = shown?.review.contentReviewId ?? null
  // 기본은 접혀 있고, 이 글의 검토 결과가 있거나 검토를 진행 중이면 펼쳐 보인다. 사용자가 접고 펼친 뒤에는 그 선택을 따른다.
  const open = userOpen ?? (!!shown || active || !!state.acceptance)
  const selectable = shown ? shown.suggestions.filter(s => s.decision !== 'APPLIED') : []
  const selectedIds = selection.reviewId === reviewId ? selection.ids.filter(id => selectable.some(s => s.contentReviewSuggestionId === id)) : []
  const picked = shown ? shown.suggestions.filter(s => selectedIds.includes(s.contentReviewSuggestionId)) : []
  const working = busy || !!state.applying || !!state.deciding
  const canApply = !applyBlocked && !working && picked.length >= 1 && picked.length <= 3

  function check(id, on) {
    const ids = on ? [...selectedIds, id] : selectedIds.filter(x => x !== id)
    setSelection({ reviewId, ids })
  }
  function decide(s, decision) {
    // 보류한 제안의 선택은 해제한다(DESIGN.md).
    if (decision === 'DEFERRED') setSelection({ reviewId, ids: selectedIds.filter(x => x !== s.contentReviewSuggestionId) })
    handlers.onDecide(s, decision)
  }
  async function apply() {
    const result = await handlers.onApply(picked)
    setConfirming(false)
    if (result?.ok) setSelection({ reviewId: null, ids: [] })
  }

  const review = shown?.review
  return <details className={focus.more + ' ' + focus.reviewPanel} open={open} onToggle={(event) => setUserOpen(event.currentTarget.open)}>
    <summary>추가 검토와 수정 의견{review ? ' · v' + review.sourceRevisionNo + ' 검토 결과 있음' : ''}</summary>
    <div className={focus.historyBody}>
      <p className={focus.notice}>AI 검토는 사실을 확인하지 않아요. 제안을 반영해도 내용이 맞는지는 직접 확인해 주세요.</p>
      <div className={focus.reviewRequest}>
        <button type="button" className={focus.inlineButton} onClick={handlers.onStart} disabled={request.disabled}
          aria-busy={active || undefined} aria-describedby="work-review-request-note">{request.label}</button>
        {active && state.dismissed && <button type="button" className={focus.inlineButton} onClick={handlers.onShowDialog}>진행 상황 보기</button>}
        <p id="work-review-request-note" className={focus.historyNote}>{request.reason ||
          (target ? '확인할 글 v' + target.revision.revisionNo + '을 서버가 저장된 상품·공방 자료와 대조해 의견과 바꿀 문장 제안을 만들어요. 글은 바꾸지 않아요. ' : '') +
          '검토는 선택이에요. 검토가 끝나기 전에 확정해도 돼요. 결과는 검토 기록에 남아요.'}</p>
      </div>
      {state.load === 'failed' && <div className={focus.alert} role="alert">
        <p>{state.loadError} 검토 결과가 없는 것은 아니에요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={handlers.onRetryLoad}>검토 결과 다시 불러오기</button></div>
      </div>}
      {state.load === 'loading' && !shown && <p className={focus.historyNote} role="status">검토 결과를 불러오는 중이에요.</p>}
      {state.load === 'done' && !shown && !active && <p className={focus.historyNote}>이 글을 검토한 기록이 아직 없어요.</p>}
      {shown && <section className={focus.reviewResult} aria-labelledby="work-review-heading">
        <h3 id="work-review-heading" className={focus.reviewHeading}>
          v{review.sourceRevisionNo} 검토 · {formatSavedAt(review.createdAt)} <span className={focus.reviewState}>{review.simulated ? '모의 검토' : 'AI 검토'}</span>
        </h3>
        <div className={focus.reviewBlock}>
          <h4>검토 요약</h4>
          <p>{review.summary}</p>
        </div>
        {review.missingInformation && <div className={focus.reviewBlock}>
          <h4>더 알려 주시면 좋은 정보</h4>
          <p>{review.missingInformation}</p>
        </div>}
        {review.factsToVerify && <div className={focus.alert} role="note">
          <p><strong>직접 확인해 주세요</strong> {review.factsToVerify}</p>
        </div>}
        <div className={focus.reviewBlock}>
          <h4>개선 제안</h4>
          {!shown.suggestions.length && <p>바꿀 문장 제안은 없어요.</p>}
          {applyBlocked && selectable.length > 0 && <p id="work-review-apply-block" className={focus.historyNote} role="note">{applyBlocked} 요약과 정보는 참고로 볼 수 있어요.</p>}
          {shown.suggestions.length > 0 && <ol className={focus.historyList}>
            {shown.suggestions.map(s => <Suggestion key={s.contentReviewSuggestionId} s={s} checked={selectedIds.includes(s.contentReviewSuggestionId)}
              onCheck={(on) => check(s.contentReviewSuggestionId, on)} checkDisabled={!!applyBlocked || working}
              onDecide={(decision) => decide(s, decision)} decideDisabled={working} deciding={state.deciding === s.contentReviewSuggestionId} />)}
          </ol>}
          {shown.suggestions.some(s => s.decision === 'APPLIED') && <p className={focus.historyNote}>반영한 제안: {shown.suggestions.filter(s => s.decision === 'APPLIED')
            .map(s => '제안 ' + s.sequenceNo).join(', ')}. 반영한 글은 버전 기록에 ‘검토 제안 반영’으로 남아요.</p>}
        </div>
        {state.decisionError && <p className={focus.alert} role="alert">{state.decisionError}</p>}
        {state.applyError && <p className={focus.alert} role="alert">{state.applyError.message}</p>}
        {selectable.length > 0 && <div className={focus.reviewRequest}>
          <Button disabled={!canApply} onClick={() => setConfirming(true)} aria-busy={!!state.applying || undefined}
            aria-describedby={applyBlocked ? 'work-review-apply-block' : 'work-review-apply-note'}>
            {state.applying ? (state.applying.phase === 'checking' ? '반영됐는지 확인하는 중…' : '반영하는 중…') : '선택한 제안 반영하기(' + picked.length + '개)'}
          </Button>
          <p id="work-review-apply-note" className={focus.historyNote}>반영할 제안을 1~3개 골라 주세요. 보류한 제안도 고르면 반영돼요. 반영하면 새 버전이 만들어지고 확정본은 그대로예요.</p>
        </div>}
      </section>}
      <details className={focus.more} onToggle={(event) => { if (event.currentTarget.open && !state.history) handlers.onLoadHistory(0) }}>
        <summary>검토 기록</summary>
        <div className={focus.historyBody}>
          {state.history?.phase === 'failed' && <div className={focus.alert} role="alert">
            <p>{state.history.error}</p>
            <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={() => handlers.onLoadHistory(0)}>다시 불러오기</button></div>
          </div>}
          {state.history?.phase === 'loading' && <p className={focus.historyNote} role="status">검토 기록을 불러오는 중이에요.</p>}
          {state.history?.phase === 'done' && !state.history.items.length && <p className={focus.historyNote}>아직 검토 기록이 없어요.</p>}
          {state.history?.items.length > 0 && <ul className={focus.historyList}>
            {state.history.items.map(r => <li key={r.contentReviewId} className={focus.historyRow}>
              <p className={focus.historyMain}><strong>v{r.sourceRevisionNo} 검토</strong> <span>{formatSavedAt(r.createdAt)}</span></p>
              <p className={focus.historyNote}>{[r.simulated ? '모의 검토' : 'AI 검토', '제안 ' + r.suggestionCount + '개', r.isCurrentRevision ? '지금 글을 검토함' : '이전 버전을 검토함',
                r.sourceChanged ? '검토 뒤 자료 바뀜' : ''].filter(Boolean).join(' · ')}</p>
              <button type="button" className={focus.inlineButton} disabled={r.contentReviewId === reviewId} onClick={() => handlers.onOpen(r.contentReviewId)}>
                {r.contentReviewId === reviewId ? '보고 있는 검토' : '이 검토 보기'}</button>
            </li>)}
          </ul>}
          {state.history?.hasNext && <button type="button" className={focus.inlineButton} disabled={state.history.phase === 'loading'}
            onClick={() => handlers.onLoadHistory(state.history.page + 1)}>더 보기</button>}
        </div>
      </details>
    </div>
    {confirming && <Dialog title="선택한 제안을 반영할까요?" onClose={() => { if (!state.applying) setConfirming(false) }}
      actions={<>
        <Button variant="quiet" disabled={!!state.applying} onClick={() => setConfirming(false)}>돌아가기</Button>
        <Button disabled={!!state.applying || !canApply && !state.applying} onClick={apply} aria-busy={!!state.applying || undefined}>
          {state.applying ? '반영하는 중…' : '반영하기(' + picked.length + '개)'}</Button>
      </>}>
      <ol className={focus.historyList}>
        {picked.map(s => <li key={s.contentReviewSuggestionId} className={focus.historyRow}>
          <dl className={focus.reviewTexts}>
            <div><dt>지금 문장</dt><dd>{s.originalText}</dd></div>
            <div><dt>바꿀 문장</dt><dd>{s.replacementText}</dd></div>
          </dl>
        </li>)}
      </ol>
      <p>반영하면 새 버전이 만들어지고, 확정본은 그대로예요. 반영한 글은 다시 확인한 뒤 확정해요.</p>
    </Dialog>}
  </details>
}
