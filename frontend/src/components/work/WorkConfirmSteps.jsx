import { useEffect, useRef } from 'react'
import { formatSavedAt } from '../../app/workDraftModel'
import Button from '../common/Button'
import { More, Summary, WorkDocumentPaper } from './WorkFocusParts'
import WorkIcon from './WorkIcons'
import { draftCaution, reviewAppliedLabel, reviewAppliedNote, sourceChangedNote } from './WorkDocumentEditor'
import focus from './WorkFocus.module.css'

// 제작 5단계(내용 확인·확정)와 6단계(활용, 최소 화면). 확인·확정 상태는 app/workDocumentEditor.js(review·confirmIssue)가 가진다.
// 5단계는 4단계에서 고정한 확인 대상(사용자가 실제로 본 버전)만 보이며, 화면 기준 문서가 그 뒤 바뀌어도 내용을 몰래 바꾸지 않고 무효를 알린다.

// 5단계 ‘확인할 글’과 7단계 확정본·현재 글의 출처 이름. 기존 W1 문구는 그대로이고, 검토 반영본은 공통 표시 이름을 쓴다(undefined 방지).
const sourceLabels = { MANUAL_EDIT: '직접 작성·수정', AI_GENERATED: 'AI 초안', REVIEW_APPLIED: reviewAppliedLabel }
const missing = '입력하지 않았어요'
// 가격은 10진 문자열 그대로 자리 구분만 한다(Number로 바꾸지 않음). 입력하지 않았으면 채우지 않는다.
const priceText = (value) => /^\d+$/.test(value ?? '') && /[1-9]/.test(value) ? value.replace(/^0+/, '').replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '원' : missing
const textOr = (value) => value?.trim() ? value : missing

// 4·5단계의 확정 결과 안내. 4단계로 돌아온 경우(서버 글이 바뀜·확정 뒤 현재 글이 바뀜)와 5단계에 머무는 경우(응답 불명·실패)를 나눠 보인다.
// handlers: { onRecheck(확정됐는지 다시 확인하기), onBack(4단계로), busy }
export function ConfirmNotice({ issue, step, handlers }) {
  if (!issue) return null
  if (issue.kind === 'changed') return <div className={focus.alert} role="alert">
    <p>{issue.code === 'CURRENT_REVISION_CHANGED' ? '확인한 글(v' + issue.revisionNo + ')이 이제 이 상품 소개글의 현재 글이 아니라 확정하지 않았어요.'
      : issue.code === 'DOCUMENT_EMPTY' ? '서버에 확정할 현재 글이 없어 확정하지 않았어요.'
        : '확인하는 동안 다른 곳에서 이 상품 소개글이 바뀌어 확정하지 않았어요.'} {issue.reloaded ? '서버의 최신 글을 편집 칸에 불러왔어요. 내용을 보고 다시 ‘내용 확인하기’를 눌러 주세요.'
      : '서버의 최신 글을 확인하지 못했어요. ‘최신 본문 불러오기’로 불러온 뒤 다시 확인해 주세요.'} 확정본과 버전 기록은 그대로예요.</p>
  </div>
  if (issue.kind === 'confirmedThenChanged') return <div className={focus.recovery} role="status">
    <p>확인한 v{issue.revisionNo}은 확정됐어요. 그 뒤 다른 곳에서 현재 글이 바뀌어 편집 칸에 서버의 최신 글을 불러왔어요. 확정본 v{issue.revisionNo}은 그대로 보관돼 있어요.</p>
  </div>
  if (step !== 5) return null
  if (issue.kind === 'unknown') return <div className={focus.alert} role="alert">
    <p>{issue.message} 서버의 상품 소개글도 확인하지 못해 확정됐는지 알 수 없어요. 같은 요청을 자동으로 다시 보내지 않았어요. ‘이 버전으로 확정하기’를 다시 누르면 같은 버전으로 다시 요청해요(이미 확정됐다면 서버가 그대로 돌려줘요).</p>
    <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={handlers.onRecheck} disabled={handlers.busy}>확정됐는지 다시 확인하기</button></div>
  </div>
  if (issue.kind === 'notConfirmed' || issue.kind === 'failed') return <div className={focus.alert} role="alert"><p>{issue.message} 확인한 글과 확정본은 그대로예요.</p></div>
  if (issue.kind === 'stopped') return <div className={focus.alert} role="alert"><p>{issue.message} 확정본과 버전 기록은 그대로예요.</p></div>
  return null
}

// 5단계 ‘내용이 실제 상품과 맞나요?’. review: 확인 대상 { revision, product, version }, valid: 지금도 서버 기준의 현재 글인지,
// current: 화면 기준 문서의 현재 글(무효일 때 알림용), confirmed: 지금 확정본, generating: 이 문서의 AI 초안 작업 진행 중
// 반영으로 바뀐 범위(새 본문 기준 UTF-16 위치)를 <mark>로 보인다. 범위가 본문과 맞지 않으면 강조하지 않고 본문만 보인다.
function markedBody(body, ranges) {
  if (!ranges?.length) return body
  const sorted = [...ranges].sort((a, b) => a.start - b.start)
  const fits = sorted.every((r, i) => r.start >= 0 && r.end > r.start && r.end <= body.length && body.slice(r.start, r.end) === r.text &&
    (i === 0 || r.start >= sorted[i - 1].end))
  if (!fits) return body
  const parts = []
  let at = 0
  sorted.forEach((r, i) => {
    if (r.start > at) parts.push(body.slice(at, r.start))
    parts.push(<mark key={i} className={focus.reviewMark}>{body.slice(r.start, r.end)}</mark>)
    at = r.end
  })
  if (at < body.length) parts.push(body.slice(at))
  return parts
}

// applied: AI 검토 제안 반영 뒤 확인 대상을 다시 고정하는 상태(workDocumentEditor.js reviewApplied, RU-01). panel: ‘추가 검토와 수정 의견’ 영역.
export function ReviewStep({ review, valid, current, confirmed, generating, onBack, busy, applied, panel }) {
  const headingRef = useRef(null)
  const appliedDone = applied?.phase === 'done' && !!review && review.revisionId === applied.revisionId
  // 새 확인 대상을 고정한 뒤에만 기사 영역이 새 본문으로 바뀌며, 그때 초점을 기사 제목으로 옮긴다.
  useEffect(() => {
    if (appliedDone) headingRef.current?.focus({ preventScroll: false })
  }, [appliedDone, review?.revisionId])
  if (applied?.phase === 'failed') return <div className={focus.alert} role="alert">
    <p>반영은 저장됐어요{applied.revisionNo ? '(v' + applied.revisionNo + ')' : ''}. 새 본문을 불러오지 못해 확정할 수 없어요. 본문 단계에서 서버의 최신 글을 보고 다시 확인해 주세요.</p>
    <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onBack} disabled={busy}>본문 단계로 돌아가기</button></div>
  </div>
  if (!review) return <div className={focus.alert} role="alert">
    <p>확인할 글이 없어요. 본문 단계에서 ‘내용 확인하기’를 눌러 주세요.</p>
    <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onBack} disabled={busy}>본문 단계로 돌아가기</button></div>
  </div>
  const { revision, product } = review
  const ai = revision.sourceType === 'AI_GENERATED'
  // 검토 반영본은 AI 초안 안내(draftCaution·sourceChangedNote) 대신 사실 확인 안내를 보인다. 출처는 고정한 확인 대상(review.revision)의 값이다.
  const reviewApplied = revision.sourceType === 'REVIEW_APPLIED'
  const refixing = applied?.phase === 'refixing'
  return <>
    {refixing && <p className={focus.notice} role="status">제안을 반영해 새 버전을 만들었어요. 새 본문을 불러오는 중이에요. 불러오기 전에는 확정할 수 없어요.</p>}
    {appliedDone && <p className={focus.recovery} role="status">제안 {applied.count}개를 반영해 새 버전 v{applied.revisionNo}을 만들었어요. 바뀐 본문을 확인한 뒤 확정해 주세요. 확정본은 그대로예요.</p>}
    {!valid && !refixing && <div className={focus.alert} role="alert">
      <p>확인하는 동안 서버의 상품 소개글이 바뀌었어요{current ? '(지금 현재 글 v' + current.revisionNo + ')' : ''}. 이 확인으로는 확정하지 않아요. 본문 단계에서 최신 글을 다시 보고 확인해 주세요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onBack} disabled={busy}>본문 단계로 돌아가기</button></div>
    </div>}
    <WorkDocumentPaper label="확인할 상품 소개글" revisionNo={revision.revisionNo}>
      <h2 ref={headingRef} tabIndex={-1}>{revision.title}</h2>
      <p>{appliedDone ? markedBody(revision.body, applied.ranges) : revision.body}</p>
    </WorkDocumentPaper>
    <Summary rows={[
      ['확인할 글', 'v' + revision.revisionNo + ' · ' + sourceLabels[revision.sourceType] + ' · ' + formatSavedAt(revision.createdAt) + ' 저장'],
      ['상품 이름', textOr(product.name)],
      ['소재', textOr(product.material)],
      ['크기', textOr(product.size)],
      ['가격', priceText(product.price)],
    ]} />
    <p className={focus.notice}>입력하지 않은 경력·수상·효능·함량이 들어 있지 않은지 확인해 주세요. 서비스는 글의 사실 여부를 확인하지 않아요. 위 상품 정보는 서버에 저장된 값이며, 입력하지 않은 칸은 채우지 않았어요.</p>
    {ai && <p className={focus.notice}>이 글은 AI 초안이에요. {draftCaution}</p>}
    {ai && revision.sourceChanged && <p className={focus.alert} role="note">{sourceChangedNote}</p>}
    {reviewApplied && <p className={focus.notice} data-source-note="REVIEW_APPLIED">{reviewAppliedNote}</p>}
    {generating && <p className={focus.notice} role="status">이 소개글의 초안을 만드는 중이에요. 확정하기 전에 새 초안이 현재 글이 되면 이 확인은 무효가 되고, 최신 글을 다시 확인해야 해요. 확정한 뒤 끝난 초안은 버전 기록에만 남고 확정본은 그대로예요.</p>}
    {panel}
    <p id="work-confirm-note" className={focus.notice}>‘이 버전으로 확정하기’를 누르면 지금 보이는 v{revision.revisionNo}을 이 작업의 확정본으로 서버에 저장해요. 새 버전을 만들지 않고, 버전 기록은 그대로 남아요.
      {confirmed && confirmed.contentRevisionId !== revision.contentRevisionId ? ' 지금 확정본 v' + confirmed.revisionNo + '은 내용과 확정 시각 그대로 확정 이력에 남아요.' : ''}
      {confirmed && confirmed.contentRevisionId === revision.contentRevisionId ? ' 이 글은 이미 확정본이에요. 다시 확정해도 바뀌는 것은 없어요.' : ''}</p>
  </>
}

// 6단계 ‘어떻게 활용할까요?’(원본 focusProjectView 6단계). 고른 뒤 ‘계속하기’: 파일로 받기 → 7단계로 가서 내보내기 창(원본 export-open)을 열고,
// 저장하고 마치기 → 7단계. 둘 다 서버에 저장하지 않는다(확정본은 이미 서버에 있다). 판매 채널 활용은 연결하지 않아 이유와 함께 비활성이다.
// 기본 선택은 ‘저장하고 마치기’다(DESIGN.md, 원본 기본값 ‘파일로 받기’와 다름: 확정 직후 의도하지 않은 내보내기 창이 열리지 않게).
const useOptions = [
  { value: 'download', icon: 'download', label: '파일로 받기', note: 'PDF·HTML·이미지·ZIP 중 선택', disabled: '' },
  { value: 'publish', icon: 'send', label: '판매 채널에 활용하기', note: '대상 채널을 확인한 뒤 발행 준비', disabled: '판매 채널 연결은 아직 준비 중이에요. 이 소개글을 채널에 올리거나 보내지 않아요.' },
  { value: 'later', icon: 'save', label: '저장하고 마치기', note: '작업 목록에서 언제든 다시 열기', disabled: '' },
]

const missingConfirmed = '아직 확정한 상품 소개글이 없어요. 본문 단계에서 내용을 확인하고 확정해 주세요.'

export function UseStep({ confirmed, choice, onChoose }) {
  if (!confirmed) return <p className={focus.alert} role="alert">{missingConfirmed}</p>
  return <>
    <div className={focus.choiceGrid} role="group" aria-label="확정한 소개글 활용 방법">
      {useOptions.map(option => <div key={option.value} className={focus.choiceItem}>
        <button type="button" className={focus.option} aria-pressed={choice === option.value} disabled={!!option.disabled}
          aria-describedby={option.disabled ? 'work-use-' + option.value + '-note' : undefined} onClick={() => onChoose(option.value)}>
          <span className={focus.optionMain}>
            <span className={focus.optionIcon}><WorkIcon kind={option.icon} /></span>
            <span className={focus.optionCopy}><strong>{option.label}</strong><small>{option.note}</small></span>
            <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
          </span>
        </button>
        {option.disabled && <p id={'work-use-' + option.value + '-note'} className={focus.historyNote}>{option.disabled}</p>}
      </div>)}
    </div>
    <Summary rows={[['확정본', 'v' + confirmed.revisionNo + ' · ' + formatSavedAt(confirmed.confirmedAt) + ' 확정'], ['소개글 제목', confirmed.title]]} />
    <p id="work-use-next-note" className={focus.notice}>{choice === 'download'
      ? '‘계속하기’를 누르면 완료 화면으로 가서 내보내기 창을 열어요. 서버가 확정한 v' + confirmed.revisionNo + '만 파일로 만들거나 복사해요.'
      : '‘계속하기’를 누르면 완료 화면으로 가요. 확정본은 이미 서버에 저장돼 있어 다시 저장하지 않아요.'}</p>
  </>
}

// 7단계 ‘작업을 저장했어요.’(원본 focusProjectView 7단계: 완료 표시·요약·‘다시 수정하거나 활용하기’). 서버 확정본만 보이며 진입해도 아무것도 저장하지 않는다.
// 확정 뒤 저장한 현재 글이 있으면(DRAFT_WITH_CONFIRMED_VERSION) 확정본과 구분해 알린다. 확정본이 없으면 완료로 보이지 않는다.
// work: 작업(title·type), detail: 화면 기준 DocumentDetail, actions: { onEdit, onExport, busy }, history: 버전 기록(RevisionHistory)
export function DoneStep({ work, detail, actions, history }) {
  const confirmed = detail?.confirmedRevision ?? null
  if (!confirmed) return <div className={focus.alert} role="alert">
    <p>{missingConfirmed} 완료 화면은 확정한 뒤에 보여요.</p>
    <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={actions.onEdit} disabled={actions.busy}>본문 단계로 돌아가기</button></div>
  </div>
  const current = detail.document.state === 'DRAFT_WITH_CONFIRMED_VERSION' ? detail.currentRevision : null
  return <>
    <span className={focus.done} aria-hidden="true"><WorkIcon kind="check" /></span>
    <Summary rows={[
      ['작업', work.title],
      ['결과물', work.type + ' · 상품 소개글'],
      ['확정 글 제목', confirmed.title],
      ['확정 버전', 'v' + confirmed.revisionNo],
      // 확정본(confirmedRevision)의 출처만 쓴다. 현재 글이 따로 있어도(DRAFT_WITH_CONFIRMED_VERSION) 그 출처를 여기에 쓰지 않는다.
      ['확정 글 출처', sourceLabels[confirmed.sourceType]],
      ['확정 시각', formatSavedAt(confirmed.confirmedAt)],
    ]} />
    {/* 확정 뒤의 현재 글은 그 버전 자신의 출처로 구분해 알린다(확정본 출처와 섞지 않음). */}
    {current && <p className={focus.notice} role="note">확정한 뒤 저장한 현재 글 v{current.revisionNo}({sourceLabels[current.sourceType]})이 있어요. 아직 확정하지 않은 글이라 이 화면과 내보내기에는 확정본 v{confirmed.revisionNo}만 써요. 다시 확정하려면 ‘본문 수정하기’에서 ‘내용 확인하기’를 눌러 주세요.</p>}
    <WorkDocumentPaper label="확정한 상품 소개글" revisionNo={confirmed.revisionNo}>
      <h2>{confirmed.title}</h2>
      <p>{confirmed.body}</p>
    </WorkDocumentPaper>
    <More label="다시 수정하거나 활용하기">
      <div className={focus.doneActions}>
        <Button variant="quiet" onClick={actions.onEdit} disabled={actions.busy}>본문 수정하기</Button>
        <Button variant="quiet" onClick={actions.onExport} disabled={actions.busy}>파일 내보내기</Button>
        <Button variant="quiet" disabled aria-describedby="work-done-publish-note">채널에 활용하기</Button>
      </div>
      <p className={focus.historyNote}>‘본문 수정하기’로 고쳐 저장하면 새 버전이 생기고, 다시 확정하기 전까지 확정본 v{confirmed.revisionNo}과 확정 시각은 그대로예요.</p>
      <p id="work-done-publish-note" className={focus.historyNote}>판매 채널 연결은 아직 준비 중이에요. 이 소개글을 채널에 올리거나 보내지 않아요.</p>
    </More>
    {history}
  </>
}
