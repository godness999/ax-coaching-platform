import { documentBodyMax, documentTitleMax } from '../../app/workDocumentModel'
import { formatSavedAt } from '../../app/workDraftModel'
import { More, Summary } from './WorkFocusParts'
import focus from './WorkFocus.module.css'

// 제작 4단계 상품 소개글의 편집 칸과 안내. 상태는 app/workDocumentEditor.js(useWorkDocumentEditor)가 가진다.

const stateLabels = {
  EMPTY: '본문 없음',
  DRAFT: '작성 중인 글 있음(확정 전)',
  DRAFT_WITH_CONFIRMED_VERSION: '확정본 뒤에 고친 글 있음',
  CONFIRMED: '확정됨',
}
const sourceLabels = { MANUAL_EDIT: '직접 작성', AI_GENERATED: 'AI 초안' }
const issueMessages = {
  quota: '저장하지 않은 본문을 이 탭에 임시 보관하지 못했어요(브라우저 저장 공간 부족). 지금 저장하지 않으면 뒤로 가기·새로고침 때 본문 입력이 사라질 수 있어요.',
  failed: '저장하지 않은 본문을 이 탭에 임시 보관하지 못했어요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 본문 입력이 사라질 수 있어요.',
  unavailable: '이 탭의 임시 보관 공간을 열 수 없어 저장하지 않은 본문을 보관하지 못해요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 본문 입력이 사라질 수 있어요.',
  unreadable: '이 탭에 임시 보관한 본문 입력을 읽을 수 없어 채우지 않았어요. 지우기 전까지는 새 본문 입력도 임시 보관하지 않아요.',
}
const preview = (text) => text.length > 280 ? Array.from(text).slice(0, 280).join('') + '…' : text

function CountedField({ id, label, value, max, multiline = false, readOnly, error, onChange, inputRef, placeholder }) {
  const Control = multiline ? 'textarea' : 'input'
  const describedBy = [error && id + '-error', id + '-count'].filter(Boolean).join(' ')
  return <div className={focus.field}>
    <label htmlFor={id}>{label}</label>
    <Control ref={inputRef} id={id} className={multiline ? focus.textarea + ' ' + focus.bodyArea : focus.input} value={value} maxLength={max} readOnly={readOnly}
      placeholder={placeholder} onChange={(event) => onChange(event.target.value)} aria-invalid={error ? true : undefined} aria-describedby={describedBy} />
    <p id={id + '-count'} className={focus.fieldCount}>{value.length.toLocaleString('ko-KR')} / {max.toLocaleString('ko-KR')}자</p>
    {error && <p id={id + '-error'} className={focus.fieldError}>{error}</p>}
  </div>
}

// 4단계 본문. 현재 글과 확정본을 구분해 보이고, 확정본은 편집 칸과 별도로 읽기 전용으로 보인다.
// draft: 초안 받기 버튼 { disabled, note(버튼 곁 안내), onClick, active(진행 중 안내 문장 또는 ''), onShow(진행 상황 다시 보기) }
export function DocumentStep({ doc, locked, onField, titleRef, bodyRef, draft }) {
  const { detail, form, fieldErrors } = doc
  const current = detail.currentRevision
  const confirmed = detail.confirmedRevision
  const separateConfirmed = !!confirmed && confirmed.contentRevisionId !== current?.contentRevisionId
  return <>
    <Summary rows={[
      ['문서 상태', stateLabels[detail.document.state]],
      ['현재 글', current ? 'v' + current.revisionNo + ' · ' + sourceLabels[current.sourceType] : ''],
      ['확정본', confirmed ? 'v' + confirmed.revisionNo + ' · ' + formatSavedAt(confirmed.confirmedAt) + ' 확정' : ''],
    ]} />
    {confirmed && <p className={focus.notice}>{separateConfirmed
      ? '확정본 v' + confirmed.revisionNo + '은 그대로 보관돼 있어요. 아래 글은 확정 뒤에 고친 글이며 아직 확정하지 않았어요.'
      : '아래 글은 확정한 글(v' + confirmed.revisionNo + ')이에요. 고쳐 저장하면 새 버전이 현재 글이 되고, 확정본은 바뀌지 않아요.'}</p>}
    {separateConfirmed && <More label={'확정본 v' + confirmed.revisionNo + ' 보기'}>
      <article className={focus.copy} aria-label="확정한 상품 소개글">
        <h2>{confirmed.title}</h2>
        <p>{confirmed.body}</p>
      </article>
    </More>}
    {!current && <p className={focus.notice}>아직 저장한 본문이 없어요. 직접 작성해 저장하면 이 작업의 첫 버전으로 서버에 저장돼요. 제목은 작업 이름으로 채워 두었고, 바꿔도 작업 이름은 그대로예요.</p>}
    <CountedField id="work-document-title" label="소개글 제목" value={form.title} max={documentTitleMax} readOnly={locked} error={fieldErrors.title}
      onChange={(value) => onField('title', value)} inputRef={titleRef} />
    <CountedField id="work-document-body" label="본문" multiline value={form.body} max={documentBodyMax} readOnly={locked} error={fieldErrors.body}
      onChange={(value) => onField('body', value)} inputRef={bodyRef} placeholder="상품의 소재·만드는 과정·쓰임을 직접 적어 주세요." />
    <button type="button" className={focus.inlineButton} disabled={draft.disabled} onClick={draft.onClick} aria-describedby="work-draft-note">{current ? '초안 다시 제안 받기' : '선택한 구성으로 초안 받기'}</button>
    <p id="work-draft-note" className={focus.actionNote}>{draft.note}</p>
    {draft.active && <p className={focus.notice} role="status">{draft.active} <button type="button" className={focus.saveAction} onClick={draft.onShow}>진행 상황 보기</button></p>}
    <p id="work-body-note" className={focus.notice}>내용 확인·확정 단계는 아직 연결하지 않았어요. 본문은 ‘지금 저장하기’나 ‘나중에 이어하기’에서 서버에 저장해 두세요.</p>
  </>
}

// 본문 저장·복구 안내. 어느 단계에서든 보인다(3단계에서 ‘지금 저장하기’로 본문을 저장한 결과도 여기서 알린다).
export function DocumentAlerts({ doc, showFieldSummary, onReload, onRecheck, onRetry }) {
  const { error, readError, fieldErrors, issue, stale, recovered, dirty, saving } = doc
  const fieldMessages = Object.values(fieldErrors)
  const kind = error?.kind
  return <>
    {kind === 'conflict' && <div className={focus.alert} role="alert">
      <p>다른 탭이나 기기에서 이 상품 소개글이 먼저 저장됐어요. 그 글을 덮어쓰지 않도록 본문 저장을 멈췄어요.{dirty && ' 최신 본문을 불러와도 이 화면에서 고친 본문은 ‘이전 본문’으로 남아 다시 적용하거나 버릴 수 있어요.'}</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onReload} disabled={!!saving}>최신 본문 불러오기</button></div>
    </div>}
    {kind === 'generated' && <div className={focus.alert} role="alert">
      <p>{error.current === true ? 'AI 초안이 이 상품 소개글의 현재 글로 서버에 저장됐어요.' : error.current === false ? '초안을 만드는 동안 서버의 상품 소개글이 바뀌었어요.'
        : '초안 생성이 끝나 서버의 상품 소개글이 바뀌었을 수 있어요.'} 편집 칸은 아직 바꾸지 않았고, 오래된 기준으로 덮어쓰지 않도록 본문 저장을 멈췄어요.{dirty ? ' 최신 본문을 불러와도 이 화면에서 고친 본문은 ‘이전 본문’으로 남아 다시 적용하거나 버릴 수 있어요.' : ''}</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onReload} disabled={!!saving}>최신 본문 불러오기</button></div>
    </div>}
    {kind === 'missing' && <div className={focus.alert} role="alert">
      <p>이 상품 소개글 문서를 서버에서 찾을 수 없어 본문 저장을 멈췄어요. 화면의 입력은 그대로이니 필요한 내용은 복사해 두세요. 새 문서를 만들지는 않아요.</p>
    </div>}
    {kind === 'unverified' && <div className={focus.alert} role="alert">
      <p>{error.message} 서버의 현재 글도 확인하지 못해 본문이 저장됐는지 알 수 없어요. 같은 요청을 다시 보내지 않았고, 화면의 입력은 그대로예요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onRecheck} disabled={!!saving}>저장됐는지 다시 확인하기</button></div>
    </div>}
    {kind === 'notSaved' && <div className={focus.alert} role="alert">
      <p>{error.message} 서버의 현재 글을 확인해 보니 이번 본문은 저장되지 않았어요. 화면의 입력은 그대로예요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onRetry} disabled={!!saving}>본문 다시 저장하기</button></div>
    </div>}
    {kind === 'failed' && <div className={focus.alert} role="alert">
      <p>{error.message} 본문은 저장되지 않았어요. 화면의 입력은 그대로예요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onRetry} disabled={!!saving}>본문 다시 저장하기</button></div>
    </div>}
    {kind === 'invalid' && <div className={focus.alert} role="alert">
      <p>{error.message} 본문은 저장되지 않았어요. 화면의 입력은 그대로이니 표시한 칸을 고친 뒤 다시 저장해 주세요.</p>
    </div>}
    {readError && <div className={focus.alert} role="alert"><p>{readError} 최신 본문을 불러오지 못했어요. 화면의 입력과 서버의 글은 그대로예요.</p></div>}
    {showFieldSummary && fieldMessages.length > 0 && <div className={focus.alert} role="alert">
      <p>상품 소개글 본문을 저장하지 못했어요. {fieldMessages.join(' ')} 본문 단계에서 고쳐 주세요.</p>
    </div>}
    {issue && <div className={focus.alert} role="alert">
      <p>{issueMessages[issue]}</p>
      {issue === 'unreadable' && <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={doc.clearUnreadable}>읽을 수 없는 임시 보관 본문 지우기</button></div>}
    </div>}
    {stale && <div className={focus.recovery} role="status">
      <p>이 탭에 임시 보관한 이전 본문이 있어요({formatSavedAt(stale.at)}). 그 뒤 서버의 상품 소개글이 바뀌어 자동으로 채우지 않았어요. 바꾸면 화면의 입력만 바뀌고, 저장해야 현재 글이 돼요.</p>
      <Summary rows={[['소개글 제목', stale.fields.title], ['본문', preview(stale.fields.body)]]} />
      <div className={focus.alertActions}>
        <button type="button" className={focus.saveAction} onClick={doc.applyStaleInput}>이전 본문으로 바꾸기</button>
        <button type="button" className={focus.saveAction} onClick={doc.discardStale}>이전 본문 버리기</button>
      </div>
    </div>}
    {recovered && dirty && <div className={focus.recovery} role="status">
      <p>이 탭에 임시 보관한 미저장 본문({formatSavedAt(recovered)})을 다시 채웠어요. 아직 저장하지 않았어요.</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={doc.discardRecovered}>복구한 본문 버리기</button></div>
    </div>}
  </>
}
