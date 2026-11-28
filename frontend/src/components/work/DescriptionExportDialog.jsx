import { useEffect, useEffectEvent, useState } from 'react'
import { useServerRead } from '../../app/serverRead'
import { confirmedExportOf } from '../../app/workDocumentModel'
import { formatSavedAt } from '../../app/workDraftModel'
import { useSession } from '../../app/authState.js'
import Button from '../common/Button'
import ExportDialog from '../questions/ExportDialog'
import { Summary } from './WorkFocusParts'
import focus from './WorkFocus.module.css'

// 제작 6·7단계 ‘파일로 받기’·‘파일 내보내기’(W1-4-4). 기존 ExportDialog·exportService를 그대로 쓰고, 대상만 서버 확정본 하나로 고정한다.
// 열 때 EP-WR-03으로 이 문서를 읽어 확정본(confirmedRevision)이 이 작업의 문서인지 확인한 뒤 그 버전을 내보내기 대상으로 고정한다.
// - 조회 실패는 ‘확정본 없음’이 아니다: 파일을 만들지 않고 다시 불러오기를 안내한다. 작업 화면의 입력·편집 상태는 건드리지 않는다.
// - 고정한 뒤에는 다른 탭에서 새로 확정해도 대상이 조용히 바뀌지 않는다. ‘최신 확정본 다시 확인하기’를 눌렀을 때만 새로 읽고, 바뀌었으면 알린다.
// - 실행 버튼은 다시 읽지 않고 고정한 대상으로 곧바로 파일을 만든다(PDF 새 창·클립보드가 사용자 활성화 안에서 실행되도록).
// - 읽기와 브라우저 파일 생성만 한다. 저장·초안·확정·생성 요청(EP-WR-08·09·10·05)을 보내지 않는다.
// props: documentId·workId(이 작업과 문서), shown(작업 화면에 보이던 확정본 ContentRevision), onServerRead(detail, 읽은 문서를 화면에 알림), onClose
export default function DescriptionExportDialog({ documentId, workId, shown, onServerRead, onClose }) {
  const { getDocumentDetail } = useSession().api
  const query = useServerRead(getDocumentDetail, documentId)
  const [opened] = useState(() => shown ? { id: shown.contentRevisionId, version: shown.revisionNo } : null)
  // 마지막으로 처리한 조회 응답과, 그 응답으로 고정한 내보내기 대상
  const [read, setRead] = useState(null)
  if (query.value && read?.value !== query.value) {
    const detail = query.value
    const foreign = detail.document.workProjectId !== workId || detail.document.contentDocumentId !== documentId
    const target = foreign ? null : confirmedExportOf(detail)
    const previous = read?.target ?? opened
    setRead({
      value: detail, foreign, target,
      changed: previous && target && previous.id !== target.id ? { from: previous.version, to: target.version } : null,
      same: !!read?.target && !!target && read.target.id === target.id,
    })
  }
  const report = useEffectEvent((detail) => onServerRead?.(detail))
  const reported = read && !read.foreign ? read.value : null
  useEffect(() => { if (reported) report(reported) }, [reported])

  const phase = query.loading ? (read ? 'rechecking' : 'loading') : query.error ? 'failed' : read?.foreign ? 'foreign' : read?.target ? 'ready' : 'none'
  const target = phase === 'ready' || phase === 'rechecking' ? read?.target ?? null : null
  const pendingCurrent = phase === 'ready' && read.value.document.state === 'DRAFT_WITH_CONFIRMED_VERSION' ? read.value.currentRevision : null
  const failure = query.error?.kind === 'http' && query.error.status === 404 ? '이 상품 소개글 문서를 서버에서 찾을 수 없어요.'
    : (query.error?.message || '서버의 상품 소개글을 확인하지 못했어요.')

  // 다시 확인하는 동안에도 버튼을 그대로 두어(누르면 무시) 초점이 사라지지 않게 한다.
  const [retried, setRetried] = useState(false)
  function recheck() {
    if (query.loading) return
    setRetried(true)
    query.retry()
  }

  const lead = <div className={focus.exportLead}>
    {phase === 'loading' && <p className={focus.notice} role="status">서버에서 이 작업의 확정본을 확인하고 있어요.</p>}
    {phase === 'rechecking' && <p className={focus.notice} role="status">서버의 최신 확정본을 다시 확인하고 있어요. 확인이 끝날 때까지 내보내지 않아요.</p>}
    {phase === 'failed' && <p className={focus.alert} role="alert">{failure} 확정본을 확인하지 못해 파일을 만들지 않았어요. 확정본이 없다는 뜻은 아니며, 확정본과 작업 화면의 입력은 그대로예요.</p>}
    {phase === 'foreign' && <p className={focus.alert} role="alert">서버가 돌려준 문서가 이 작업의 상품 소개글이 아니라 내보내지 않았어요. 화면을 새로고침한 뒤 다시 시도해 주세요.</p>}
    {phase === 'none' && <p className={focus.alert} role="alert">서버에 이 상품 소개글의 확정본이 없어 내보낼 수 없어요. 확정하지 않은 글은 내보내지 않아요. 본문 단계에서 내용을 확인하고 확정해 주세요.</p>}
    {target && <Summary rows={[['내보낼 확정본', 'v' + target.version + ' · ' + formatSavedAt(target.at) + ' 확정'], ['소개글 제목', target.title]]} />}
    {phase === 'ready' && read.changed && <p className={focus.alert} role="alert">
      확정본이 바뀌었어요. 앞서 보던 확정본은 v{read.changed.from}이었지만 서버의 최신 확정본은 v{read.changed.to}이에요(다른 탭 등에서 다시 확정됨). 이 창은 위에 적힌 v{read.changed.to}을 내보내요. 이전 확정본은 버전 기록의 확정 이력에 그대로 있어요.</p>}
    {phase === 'ready' && read.same && <p className={focus.notice} role="status">서버의 최신 확정본 그대로예요.</p>}
    {pendingCurrent && <p className={focus.notice}>확정한 뒤 저장한 현재 글 v{pendingCurrent.revisionNo}은 아직 확정하지 않아 내보내지 않아요.</p>}
    {phase === 'ready' && <p className={focus.notice}>TXT·ZIP에는 확정본의 제목·본문을 글자 그대로 담아요. HTML·PDF는 줄바꿈과 여러 칸 공백을 지켜 보여요. SVG·PNG는 제목을 한 줄 22자, 본문을 30자씩 나눠 여러 장으로 만들며, 긴 제목은 첫 장부터 여러 줄로 다 실어요. 복사는 확정본 본문만 클립보드에 넣어요.</p>}
    {(phase !== 'loading' || retried) && <div className={focus.alertActions}>
      <Button variant="quiet" size="small" onClick={recheck} aria-disabled={query.loading || undefined}>{phase === 'failed' ? '다시 불러오기' : '최신 확정본 다시 확인하기'}</Button>
    </div>}
  </div>

  return <ExportDialog title="상품 소개글 내보내기" single={target} disabled={phase !== 'ready'} lead={lead} onClose={onClose} />
}
