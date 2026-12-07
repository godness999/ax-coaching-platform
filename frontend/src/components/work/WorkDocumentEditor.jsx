import { documentBodyMax, documentTitleMax } from '../../app/workDocumentModel'
import { formatSavedAt } from '../../app/workDraftModel'
import { More, Summary, WorkDocumentPaper } from './WorkFocusParts'
import WorkIcon from './WorkIcons'
import focus from './WorkFocus.module.css'

// 제작 4단계 상품 소개글의 편집 칸과 안내. 상태는 app/workDocumentEditor.js(useWorkDocumentEditor)가 가진다.

const stateLabels = {
  EMPTY: '본문 없음',
  DRAFT: '작성 중인 글 있음(확정 전)',
  DRAFT_WITH_CONFIRMED_VERSION: '확정본 뒤에 고친 글 있음',
  CONFIRMED: '확정됨',
}
// W2 검토 반영 버전(REVIEW_APPLIED)의 화면 표시 이름(DESIGN.md ‘제작 5단계 AI 검토·개선 제안’). 4·5·7단계·버전 기록·버전 보기가 같은 이름을 쓰도록
// 이 상수 하나를 공유한다. AI_GENERATED·MANUAL_EDIT는 화면마다 문구가 달라(‘직접 작성’·‘직접 작성·수정’, ‘AI 초안’·‘AI 초안(사실 확인 전)’) 각 파일의 맵에 그대로 둔다.
export const reviewAppliedLabel = '검토 제안 반영'
// 검토 반영 버전의 사실 확인 안내. 서버는 반영 버전의 sourceChanged를 null로 주는데(자기 생성 스냅샷이 없음, API.md B14.9), 이는 ‘근거가 최신’이라는 뜻이 아니다.
// 그래서 sourceChanged 값과 관계없이 바뀐 문장의 사실 확인을 늘 요청한다. AI 초안 안내(draftCaution)와 섞지 않는다(검토 반영본은 AI 초안이 아님).
export const reviewAppliedNote = 'AI 검토 제안을 반영한 글이에요. 바뀐 문장의 사실을 직접 확인해 주세요.'
// 4단계(현재 글·확정본 요약, 충돌 때 ‘서버의 현재 글’) 출처 이름. 기존 W1 문구는 그대로 두고 REVIEW_APPLIED만 더했다(빈 칸·undefined 방지).
const sourceLabels = { MANUAL_EDIT: '직접 작성', AI_GENERATED: 'AI 초안', REVIEW_APPLIED: reviewAppliedLabel }
const issueMessages = {
  quota: '저장하지 않은 본문을 이 탭에 임시 보관하지 못했어요(브라우저 저장 공간 부족). 지금 저장하지 않으면 뒤로 가기·새로고침 때 본문 입력이 사라질 수 있어요.',
  failed: '저장하지 않은 본문을 이 탭에 임시 보관하지 못했어요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 본문 입력이 사라질 수 있어요.',
  unavailable: '이 탭의 임시 보관 공간을 열 수 없어 저장하지 않은 본문을 보관하지 못해요. 지금 저장하지 않으면 뒤로 가기·새로고침 때 본문 입력이 사라질 수 있어요.',
  unreadable: '이 탭에 임시 보관한 본문 입력을 읽을 수 없어 채우지 않았어요. 지우기 전까지는 새 본문 입력도 임시 보관하지 않아요.',
}
const preview = (text) => text.length > 280 ? Array.from(text).slice(0, 280).join('') + '…' : text
export const draftCaution = 'AI 초안은 저장된 상품 정보와 작업 내용으로 만들었지만 사실을 확인한 글이 아니에요. 소재·가격·경력·수상·효능 같은 내용이 실제와 맞는지 확인해 주세요.'
export const sourceChangedNote = '입력이 바뀌기 전에 만든 초안이에요. 지금의 상품·작업·브랜드 자료와 다를 수 있으니 내용을 확인해 주세요.'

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
      // 확정본에도 그 버전의 출처를 붙인다: 현재 글과 확정본이 다를 때(확정 뒤 수정·반영) 현재 글의 출처를 확정본의 출처로 오해하지 않게 한다.
      ['확정본', confirmed ? 'v' + confirmed.revisionNo + ' · ' + sourceLabels[confirmed.sourceType] + ' · ' + formatSavedAt(confirmed.confirmedAt) + ' 확정' : ''],
    ]} />
    {confirmed && <p className={focus.notice}>{separateConfirmed
      ? '확정본 v' + confirmed.revisionNo + '은 그대로 보관돼 있어요. 아래 글은 확정 뒤에 고친 글이며 아직 확정하지 않았어요.'
      : '아래 글은 확정한 글(v' + confirmed.revisionNo + ')이에요. 고쳐 저장하면 새 버전이 현재 글이 되고, 확정본은 바뀌지 않아요.'}</p>}
    {separateConfirmed && <More label={'확정본 v' + confirmed.revisionNo + ' 보기'}>
      <WorkDocumentPaper label="확정한 상품 소개글" revisionNo={confirmed.revisionNo}>
        <h2>{confirmed.title}</h2>
        <p>{confirmed.body}</p>
      </WorkDocumentPaper>
    </More>}
    {current?.sourceType === 'AI_GENERATED' && <p className={focus.notice}>현재 글(v{current.revisionNo})은 AI 초안이에요. {draftCaution}{current.sourceChanged ? ' ' + sourceChangedNote : ''}</p>}
    {/* 현재 글이 검토 반영본이면 AI 초안 안내 대신 사실 확인 안내를 보인다(sourceChanged가 null이어도 늘 보임). */}
    {current?.sourceType === 'REVIEW_APPLIED' && <p className={focus.notice} data-source-note="REVIEW_APPLIED">{reviewAppliedNote}</p>}
    {!current && <p className={focus.notice}>아직 저장한 본문이 없어요. 직접 작성해 저장하면 이 작업의 첫 버전으로 서버에 저장돼요. 제목은 작업 이름으로 채워 두었고, 바꿔도 작업 이름은 그대로예요.</p>}
    <WorkDocumentPaper label="상품 소개글 편집" revisionNo={current?.revisionNo}>
      <CountedField id="work-document-title" label="소개글 제목" value={form.title} max={documentTitleMax} readOnly={locked} error={fieldErrors.title}
        onChange={(value) => onField('title', value)} inputRef={titleRef} />
      <CountedField id="work-document-body" label="본문" multiline value={form.body} max={documentBodyMax} readOnly={locked} error={fieldErrors.body}
        onChange={(value) => onField('body', value)} inputRef={bodyRef} placeholder="상품의 소재·만드는 과정·쓰임을 직접 적어 주세요." />
    </WorkDocumentPaper>
    <div className={focus.draftActions}>
      <button type="button" className={focus.inlineButton} disabled={draft.disabled} onClick={draft.onClick} aria-describedby="work-draft-note">
        <WorkIcon kind="document" />{current ? '초안 다시 제안 받기' : '선택한 구성으로 초안 받기'}
      </button>
      <p id="work-draft-note">{draft.note}</p>
    </div>
    {draft.active && <p className={focus.notice} role="status">{draft.active} <button type="button" className={focus.saveAction} onClick={draft.onShow}>진행 상황 보기</button></p>}
    <p id="work-body-note" className={focus.notice}>‘내용 확인하기’를 누르면 고친 제목·본문을 먼저 서버에 저장하고(바뀐 것이 없으면 저장하지 않아요), 서버의 현재 글을 확인 화면에 보여요. 확정은 다음 화면에서 직접 눌러야 해요.</p>
  </>
}

const appliedCopy = {
  generated: (n) => '새 AI 초안(v' + n + ')이 이 상품 소개글의 현재 글로 서버에 저장돼 편집 칸에 채웠어요. 다시 저장하지 않아도 돼요.',
  selected: (n) => '기록에 남은 AI 초안(v' + n + ')을 현재 글로 골라 편집 칸에 채웠어요. 새 버전을 만들지 않았어요.',
  reload: (n) => '새 AI 초안(v' + n + ')이 서버의 현재 글이라 편집 칸에 채웠어요.',
}

// AI 초안 작업의 결과 안내(편집 칸 반영·기록에만 남음·결과 관계 오류). 서버 글이 바뀌었는데 편집 칸에 둔 입력은 아래 behind 안내가 알린다.
// handlers: { onView(jobId, revisionId), onDismiss, canView, canSelect(지금 고를 수 있음: 상품 변경·저장 멈춤이 아님) }
function GeneratedNotice({ doc, handlers }) {
  const g = doc.generated
  const detail = doc.detail
  if (!g || !detail) return null
  const isCurrent = detail.document.currentRevisionId === g.revisionId
  if (g.kind === 'applied' && !doc.behind) return <div className={focus.recovery} role="status">
    <p>{(appliedCopy[g.reason] ?? appliedCopy.generated)(g.revisionNo)} 확정본은 그대로예요.{g.moved ? ' 편집 칸에서 고치던 입력은 지우지 않고 아래 ‘이전 본문’으로 남겼어요.' : ''}{g.sourceChanged ? ' ' + sourceChangedNote : ''}</p>
    <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={handlers.onDismiss}>안내 닫기</button></div>
  </div>
  if ((g.kind === 'history' || g.kind === 'waiting') && !isCurrent) return <div className={focus.recovery} role="status">
    <p>{g.kind === 'waiting' ? '새 AI 초안이 서버의 현재 글로 저장됐어요. 위 안내를 먼저 확인한 뒤 최신 본문을 불러오면 편집 칸에 보여요.'
      : '작업 중 글이나 입력이 바뀌어 새 초안은 기록에만 남겼어요. 현재 글과 확정본은 그대로예요.'}{g.sourceChanged ? ' 입력이 바뀌기 전에 만든 초안이에요.' : ''}</p>
    <div className={focus.alertActions}>
      <button type="button" className={focus.saveAction} onClick={() => handlers.onView(g.jobId, g.revisionId)} disabled={!handlers.canView}>초안 보기</button>
      {g.kind === 'history' && <button type="button" className={focus.saveAction} onClick={() => handlers.onView(g.jobId, g.revisionId)} disabled={!handlers.canSelect}>이 초안 쓰기</button>}
      <button type="button" className={focus.saveAction} onClick={handlers.onDismiss}>안내 닫기</button>
    </div>
  </div>
  if (g.kind === 'invalid') return <div className={focus.alert} role="alert">
    <p>초안 작업의 결과가 이 상품 소개글의 버전과 맞지 않아 편집 칸에 반영하지 않았어요. 편집 칸의 입력과 서버의 글은 그대로예요.</p>
    <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={handlers.onDismiss}>안내 닫기</button></div>
  </div>
  return null
}

// 본문 저장·복구 안내. 어느 단계에서든 보인다(3단계에서 ‘지금 저장하기’로 본문을 저장한 결과도 여기서 알린다).
// generation: AI 초안 결과 안내의 동작(GeneratedNotice handlers)
export function DocumentAlerts({ doc, showFieldSummary, onReload, onRecheck, onRetry, generation }) {
  const { error, readError, fieldErrors, issue, stale, recovered, dirty, saving } = doc
  const fieldMessages = Object.values(fieldErrors)
  const kind = error?.kind
  const serverCurrent = doc.detail?.currentRevision
  return <>
    {generation && <GeneratedNotice doc={doc} handlers={generation} />}
    {doc.behind && <div className={focus.alert} role="alert">
      <p>{doc.generated?.kind === 'kept' && doc.generated.reason === 'generated' ? '새 AI 초안이 이 상품 소개글의 현재 글로 서버에 저장됐지만, 편집 칸의 저장하지 않은 입력은 그대로 두었어요.'
        : '편집 칸의 저장하지 않은 입력은 이전 버전의 글에서 시작했고, 그 뒤 서버의 상품 소개글이 바뀌었어요.'} 이 탭에 이미 보류 중인 ‘이전 본문’이 있어 지금 입력까지 옮기면 둘 중 하나를 잃게 되기 때문이에요.
        이전 본문을 바꾸거나 버리면 편집 칸을 서버 글로 바꿀 수 있어요. 지금 저장하면 편집 칸의 입력이 새 버전이 되고, 서버의 현재 글은 버전 기록에 남아요.</p>
      {serverCurrent && <Summary rows={[['서버의 현재 글', 'v' + serverCurrent.revisionNo + ' · ' + sourceLabels[serverCurrent.sourceType]], ['소개글 제목', serverCurrent.title], ['본문', preview(serverCurrent.body)]]} />}
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={doc.showServerText} disabled={!!stale || !!saving}
        aria-describedby={stale ? 'work-document-behind-note' : undefined}>편집 칸을 서버 글로 바꾸기</button></div>
      {stale && <p id="work-document-behind-note" className={focus.actionNote}>먼저 아래 ‘이전 본문’을 바꾸거나 버려 주세요.</p>}
    </div>}
    {kind === 'conflict' && <div className={focus.alert} role="alert">
      <p>다른 탭이나 기기에서 이 상품 소개글이 먼저 저장됐어요. 그 글을 덮어쓰지 않도록 본문 저장을 멈췄어요.{dirty && ' 최신 본문을 불러와도 이 화면에서 고친 본문은 ‘이전 본문’으로 남아 다시 적용하거나 버릴 수 있어요.'}</p>
      <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={onReload} disabled={!!saving}>최신 본문 불러오기</button></div>
    </div>}
    {kind === 'generated' && <div className={focus.alert} role="alert">
      <p>{error.current === false ? '초안을 만드는 동안 다른 곳에서 이 상품 소개글이 바뀌었어요. 그 글을 편집 칸에 자동으로 넣지 않았어요.'
        : '초안 생성은 끝났지만 서버의 최신 상품 소개글을 확인하지 못해 편집 칸에 반영하지 않았어요.'} 오래된 기준으로 덮어쓰지 않도록 본문 저장을 멈췄어요.{dirty ? ' 최신 본문을 불러와도 이 화면에서 고친 본문은 ‘이전 본문’으로 남아 다시 적용하거나 버릴 수 있어요.' : ''}</p>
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
