import { formatSavedAt } from '../../app/workDraftModel'
import Button from '../common/Button'
import Dialog from '../questions/Dialog'
import { Summary } from './WorkFocusParts'
import { draftCaution, sourceChangedNote } from './WorkDocumentEditor'
import focus from './WorkFocus.module.css'

// 기록에만 남은 AI 초안 보기(EP-WR-07)와 ‘이 초안 쓰기’(EP-WR-09). 상태는 app/workDocumentEditor.js(draftView)가 가진다.
// 보기만으로는 문서의 현재 글·확정본·편집 칸을 바꾸지 않는다. 고르기는 사용자가 누를 때만 보내며, 미저장 입력이 있으면 저장하거나 이전 본문으로 남기는 방법을 고르게 한다.
// props: view(draftView) · dirty(편집 칸 미저장 입력) · staleBlocks(이전 본문 자리에 다른 입력이 있어 저장하지 않고 고를 수 없음) · busy(저장·선택 중)
//   · blocked(고를 수 없는 이유 문장, 없으면 '') · onSelect(mode) · onRecheck · onRetry(다시 불러오기) · onClose
export default function GeneratedDraftDialog({ view, dirty, staleBlocks, busy, blocked, onSelect, onRecheck, onRetry, onClose }) {
  const revision = view.revision
  const outcome = view.outcome
  const unknown = !!outcome?.unknown
  const already = !!revision?.isCurrent
  const canSelect = view.phase === 'ready' && !already && !blocked && !busy && !unknown
  const close = <Button variant="quiet" disabled={busy} onClick={onClose}>닫기</Button>
  let actions
  if (view.phase === 'failed') actions = <><Button variant="secondary" onClick={onRetry}>다시 불러오기</Button>{close}</>
  else if (view.phase !== 'ready') actions = close
  else if (unknown) actions = <><Button disabled={busy} aria-busy={busy || undefined} onClick={onRecheck}>골랐는지 다시 확인하기</Button>{close}</>
  else if (already) actions = close
  else if (dirty) actions = <>
    {close}
    <Button variant="secondary" disabled={!canSelect || staleBlocks} onClick={() => onSelect('keep')} aria-describedby={staleBlocks ? 'draft-keep-note' : undefined}>저장하지 않고 이 초안 쓰기</Button>
    <Button disabled={!canSelect} aria-busy={busy || undefined} onClick={() => onSelect('save')} aria-describedby={blocked ? 'draft-select-note' : undefined}>고친 본문 저장 후 이 초안 쓰기</Button>
  </>
  else actions = <>{close}<Button disabled={!canSelect} aria-busy={busy || undefined} onClick={() => onSelect('plain')} aria-describedby={blocked ? 'draft-select-note' : undefined}>이 초안 쓰기</Button></>

  return <Dialog title="기록에 남은 AI 초안" onClose={() => { if (!busy) onClose() }} actions={actions} wide>
    {view.phase === 'loading' && <p role="status">서버의 버전 기록에서 초안을 불러오고 있어요.</p>}
    {view.phase === 'failed' && <p className={focus.alert} role="alert">{view.message} 현재 글·확정본·편집 칸은 그대로예요.</p>}
    {revision && <>
      <Summary rows={[['버전', 'v' + revision.revisionNo + ' · AI 초안'], ['만든 시각', formatSavedAt(revision.createdAt)],
        ['상태', already ? '현재 글' : revision.isLatestConfirmed ? '확정본' : '버전 기록에만 있음']]} />
      {revision.sourceChanged && <p className={focus.alert} role="note">{sourceChangedNote}</p>}
      <p className={focus.notice}>{draftCaution} 보기만 해서는 현재 글·확정본·편집 칸이 바뀌지 않아요.</p>
      <article className={focus.copy} aria-label="기록에 남은 AI 초안 내용">
        <h3>{revision.title}</h3>
        <p>{revision.body}</p>
      </article>
      {already && <p className={focus.notice}>이 초안은 이미 이 상품 소개글의 현재 글이에요.</p>}
      {!already && <p className={focus.notice}>‘이 초안 쓰기’를 누르면 새 버전을 만들지 않고 이 초안을 현재 글로 골라요. 지금 현재 글과 확정본은 버전 기록에 그대로 남아요.</p>}
      {!already && dirty && <p className={focus.notice}>편집 칸에 저장하지 않은 입력이 있어요. 먼저 저장하면 그 글이 버전 기록에 남고, 저장하지 않고 고르면 입력은 지우지 않고 ‘이전 본문’으로 남겨요.</p>}
      {!already && dirty && staleBlocks && <p id="draft-keep-note" className={focus.actionNote}>이 탭에 보류 중인 다른 ‘이전 본문’이 있어 저장하지 않고 고르면 하나를 잃게 돼요. 저장하거나 이전 본문을 정리한 뒤 골라 주세요.</p>}
      {!already && blocked && <p id="draft-select-note" className={focus.actionNote}>{blocked}</p>}
    </>}
    {outcome?.message && <p className={focus.alert} role="alert">{outcome.message}{unknown ? '' : ' 편집 칸의 입력은 그대로예요.'}</p>}
    {unknown && <p className={focus.alert} role="alert">{outcome.unknown} 같은 요청을 다시 보내지 않았어요. 서버의 현재 글을 확인한 뒤 결과를 알려드려요. 편집 칸의 입력은 그대로예요.</p>}
  </Dialog>
}
