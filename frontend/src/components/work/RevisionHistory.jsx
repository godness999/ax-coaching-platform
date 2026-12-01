import { useId } from 'react'
import { useRevisionHistory } from '../../app/workDocumentRevisions'
import { formatSavedAt } from '../../app/workDraftModel'
import { reviewAppliedLabel } from './WorkDocumentEditor'
import focus from './WorkFocus.module.css'

// 상품 소개글 전체 버전 기록(EP-WR-06). 상태는 app/workDocumentRevisions.js. 호출부는 문서 ID를 key로 넘겨 문서가 바뀌면 새로 만든다.
// 표시는 목록을 읽은 시점의 서버 값(isCurrent·isLatestConfirmed·confirmedAt·sourceChanged)만 쓴다. 가장 큰 번호를 현재 글로 보지 않는다.
// 화면이 기준으로 삼는 문서(detail)와 목록의 포인터가 다르면(서로 다른 시점의 응답) 섞지 않고 다시 불러오기를 안내한다.
// props: documentId · detail(화면 기준 DocumentDetail) · tick(다시 읽을 신호) · onView(row) · viewDisabled
// 버전 기록 항목의 출처 이름. 기존 W1 문구는 그대로이고, 검토 반영본(REVIEW_APPLIED)은 공통 표시 이름을 쓴다(빈 출처 칸 방지).
// 현재 글·최신 확정본 꼬리표는 출처가 아니라 서버 값 isCurrent·isLatestConfirmed로만 정한다(tagsOf, 가장 큰 번호를 현재 글로 보지 않음).
const sourceText = { AI_GENERATED: 'AI 초안(사실 확인 전)', MANUAL_EDIT: '직접 작성·수정', REVIEW_APPLIED: reviewAppliedLabel }

function tagsOf(row) {
  const tags = []
  if (row.isCurrent) tags.push('현재 글')
  if (row.isLatestConfirmed) tags.push('최신 확정본 · ' + formatSavedAt(row.confirmedAt) + ' 확정')
  else if (row.confirmedAt) tags.push('과거 확정본 · ' + formatSavedAt(row.confirmedAt) + ' 확정')
  if (row.sourceType === 'AI_GENERATED' && !row.isCurrent && !row.confirmedAt) tags.push('버전 기록에만 있는 AI 초안')
  if (row.sourceChanged) tags.push('입력이 바뀌기 전에 만든 초안')
  return tags
}

export default function RevisionHistory({ documentId, detail, tick, onView, viewDisabled }) {
  const history = useRevisionHistory(documentId, tick)
  const regionId = useId()
  const { data, phase } = history
  const items = data?.items ?? []
  const mismatch = phase === 'ready' && items.some(row => row.isCurrent !== (row.contentRevisionId === detail.document.currentRevisionId) ||
    row.isLatestConfirmed !== (row.contentRevisionId === detail.document.confirmedRevisionId))
  const pages = data ? Math.max(data.totalPages, 1) : 1
  return <section className={focus.history} aria-label="버전 기록">
    <button type="button" className={focus.historyToggle} aria-expanded={history.open} aria-controls={regionId} onClick={history.toggle}>
      {history.open ? '버전 기록 닫기' : '버전 기록 보기'}
    </button>
    {history.open && <div id={regionId} className={focus.historyBody}>
      <div className={focus.historyFilter} role="group" aria-label="버전 기록 범위">
        <button type="button" className={focus.saveAction} aria-pressed={!history.confirmedOnly} onClick={() => history.filter(false)}>전체 버전</button>
        <button type="button" className={focus.saveAction} aria-pressed={history.confirmedOnly} onClick={() => history.filter(true)}>확정 이력</button>
      </div>
      <p className={focus.historyNote}>{history.confirmedOnly ? '한 번이라도 확정한 버전을 모두 보여요. 지금 확정본은 ‘최신 확정본’이고, 그 앞의 확정본도 내용과 확정 시각 그대로 남아 있어요.'
        : '이 상품 소개글에 저장된 모든 버전이에요. 최근 번호부터 보이며, 현재 글은 번호가 아니라 ‘현재 글’ 표시로 알 수 있어요.'}</p>
      {phase === 'loading' && <p className={focus.notice} role="status">버전 기록을 불러오고 있어요.</p>}
      {phase === 'failed' && <div className={focus.alert} role="alert">
        <p>{history.error} 버전 기록이 없다는 뜻은 아니에요. 서버의 글과 편집 칸은 그대로예요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={history.retry}>버전 기록 다시 불러오기</button></div>
      </div>}
      {mismatch && <div className={focus.alert} role="alert">
        <p>버전 기록과 이 화면이 기준으로 삼는 글이 서로 다른 시점의 자료예요(다른 탭의 저장 등). 아래 표시는 버전 기록을 읽은 때 기준이에요. 다시 불러오거나 본문 단계의 안내를 확인해 주세요.</p>
        <div className={focus.alertActions}><button type="button" className={focus.saveAction} onClick={history.retry}>버전 기록 다시 불러오기</button></div>
      </div>}
      {data && phase !== 'failed' && <>
        {items.length === 0
          ? <p className={focus.notice}>{data.totalElements === '0' ? (data.confirmedOnly ? '아직 확정한 버전이 없어요.' : '아직 저장한 버전이 없어요.') : '이 페이지에는 버전이 없어요.'}</p>
          : <ol className={focus.historyList} aria-busy={phase === 'loading' || undefined}>
            {items.map(row => {
              const tags = tagsOf(row)
              const tagId = regionId + '-' + row.contentRevisionId
              return <li key={row.contentRevisionId} className={focus.historyRow}>
                <div className={focus.historyMain}>
                  <strong>v{row.revisionNo}</strong>
                  <span className={focus.historyTitle}>{row.title}</span>
                </div>
                <p className={focus.historyMeta}>{sourceText[row.sourceType]} · {formatSavedAt(row.createdAt)} 저장</p>
                {tags.length > 0 && <ul id={tagId} className={focus.historyTags}>{tags.map(tag => <li key={tag}>{tag}</li>)}</ul>}
                <button type="button" className={focus.saveAction} disabled={viewDisabled} onClick={() => onView(row)}
                  aria-label={'v' + row.revisionNo + ' 내용 보기'} aria-describedby={tags.length ? tagId : undefined}>내용 보기</button>
              </li>
            })}
          </ol>}
        {data.totalPages > 1 && <nav className={focus.historyPages} aria-label="버전 기록 페이지">
          <button type="button" className={focus.saveAction} disabled={data.page === 0 || phase === 'loading'} onClick={() => history.goPage(data.page - 1)}>이전 페이지</button>
          <span>{Math.min(data.page + 1, pages)} / {pages} 페이지 · 모두 {data.totalElements}개</span>
          <button type="button" className={focus.saveAction} disabled={!data.hasNext || phase === 'loading'} onClick={() => history.goPage(data.page + 1)}>다음 페이지</button>
        </nav>}
        {data.totalPages <= 1 && items.length > 0 && <p className={focus.historyNote}>모두 {data.totalElements}개</p>}
      </>}
    </div>}
  </section>
}
