import { useState } from 'react'
import { useServerRead } from '../../app/serverRead'
import { useSession } from '../../app/authState.js'
import { useOnboarding } from '../../app/onboardingState'
import { designLayerNames } from '../../app/questionContent'
import { workProjectPath } from '../../app/navigation'
import { workshopProfile } from '../../app/studioModel'
import Button from '../../components/common/Button'
import Dialog from '../../components/questions/Dialog'
import ExportDialog from '../../components/questions/ExportDialog'
import WorkIcon from '../../components/work/WorkIcons'
import { ActionLink, EmptyState, StudioPage } from '../../components/studio/StudioParts'
import s from '../../components/studio/studio.module.css'
import styles from './ResultsPage.module.css'

const sourceLabels = {
  BRAND_FIRST_DOCUMENT: '첫 브랜드 방향', BRAND_DOCUMENT: '브랜드 기준', DESIGN_SYSTEM: '디자인 기준',
  CHECKPOINT_ABOUT: '작가 소개 정리', CHECKPOINT_START: '처음 이야기 정리', CHECKPOINT_BRAND: '브랜드 정리',
  CHECKPOINT_PRODUCTS: '상품 정리', CHECKPOINT_DESIGN: '디자인 정리',
}

// 상품 소개글 버전의 출처(W2-7). 서버가 돌려준 sourceType만 쓴다.
const descriptionOrigins = { MANUAL_EDIT: '직접 작성·수정', AI_GENERATED: 'AI 초안 선택', REVIEW_APPLIED: '검토 제안 반영' }
const when = (at) => new Date(at).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' })

function DesignPreview({ text }) {
  const parts = text.split(/\n\n(?=(?:컬러 팔레트|서체 조합|로고|채널별 판형|스타일 시트) · )/)
  const [palette, type, symbol] = designLayerNames.slice(0, 3).map((name) => parts.find((part) => part.startsWith(name + ' · ')))
  const colors = [...new Set(palette?.match(/#[0-9a-f]{6}\b/gi) ?? [])].slice(0, 6)
  const suite = /\bSUITE\b/i.test(type ?? '')
  const weight = type?.match(/제목\s*[:：]?\s*([3-9]00)\b/)?.[1]
  if (!colors.length && !type && !symbol) return <span className={styles.excerpt}>{text}</span>
  return <span className={styles.design}>
    {colors.length > 0 && <span className={styles.swatches} role="img" aria-label={'확정 색상 ' + colors.join(', ')}>
      {colors.map((color) => <span key={color} title={color} style={{ backgroundColor: color }} />)}
    </span>}
    {suite && <span className={styles.typeSample} style={{ fontWeight: weight }} aria-hidden="true">Aa 가나다</span>}
    {type && <span className={styles.designText}>{type}</span>}
    {symbol && <span className={styles.designText}>{symbol}</span>}
  </span>
}

export default function ResultsPage() {
  const { readResultHistory } = useSession().api
  const { data } = useOnboarding()
  const { value, loading, error, retry } = useServerRead(readResultHistory, data.resultHeads)
  const { results = [], heads = [] } = value ?? {}
  const [filter, setFilter] = useState('전체')
  const [open, setOpen] = useState(null)
  const [exporting, setExporting] = useState(null)
  const { displayName } = workshopProfile(data)
  const types = ['전체', ...new Set(results.map((r) => r.type))]
  const activeFilter = types.includes(filter) ? filter : '전체'
  const items = results.filter((r) => activeFilter === '전체' || r.type === activeFilter)
  const openResult = results.find((r) => r.id === open)
  const isLatest = (r) => r.source === null ? r.latestConfirmed : heads.some((h) => h.latestResultId === r.id)
  // 상품 소개글은 같은 documentId의 확정 이력끼리만 묶는다(제목·버전 번호가 같아도 다른 문서일 수 있다).
  const history = openResult?.source === null
    ? results.filter((r) => r.source === null && r.documentId === openResult.documentId).sort((x, y) => y.version - x.version) : []
  const openProduct = openResult?.source === null
    ? data.stages.products.items.find((p) => (p.productId ?? p.id) === openResult.productId) : null

  function onTabKey(event, index) {
    if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return
    const next = (index + (event.key === 'ArrowRight' ? 1 : -1) + types.length) % types.length
    setFilter(types[next])
    event.currentTarget.parentElement.children[next]?.focus()
  }

  return <StudioPage title="확정한 결과물을 꺼내 써요." description="저장한 글과 디자인을 필요한 형식으로 내보낼 수 있어요."
    actions={<ActionLink to="/work" kind="quiet">작업으로 돌아가기</ActionLink>}>
    {loading && <p role="status">확정 결과물을 불러오고 있어요.</p>}
    {error && <div role="alert"><p>{error.status === 404 ? '결과물 조회 주소를 찾을 수 없어요.' : error.message}</p><Button onClick={retry}>다시 불러오기</Button></div>}
    {results.length > 0 && <div className={s.tabs} role="tablist" aria-label="결과물 종류">
      {types.map((type, i) => <button key={type} type="button" role="tab" aria-selected={activeFilter === type} aria-controls="result-gallery" tabIndex={activeFilter === type ? 0 : -1}
        onClick={() => setFilter(type)} onKeyDown={(e) => onTabKey(e, i)}>{type}</button>)}
    </div>}
    <div id="result-gallery" className={styles.gallery} role={results.length ? 'tabpanel' : undefined} aria-label={results.length ? activeFilter + ' 결과물' : undefined}>
      {items.map((r) => <article key={r.id} className={styles.card} aria-labelledby={'result-' + r.id}>
        <button type="button" className={styles.preview} onClick={() => setOpen(r.id)} aria-label={r.title + ' v' + r.version + ' 열기'}>
          <span className={styles.meta}>{r.type} · 확정 v{r.version}{isLatest(r) && ' · 최신'}{r.sourceType === 'REVIEW_APPLIED' && ' · 검토 제안 반영'}</span>
          <span className={styles.workshop}>{displayName}</span>
          <strong className={styles.previewTitle}>{r.title}</strong>
          {r.type === '디자인 자산' ? <DesignPreview text={r.text} /> : <span className={styles.excerpt}>{r.text}</span>}
          <span className={styles.arrow} aria-hidden="true">↗</span>
        </button>
        <div className={styles.caption}>
          <h2 id={'result-' + r.id}>{r.title}</h2>
          <Button variant="quiet" size="small" onClick={() => setExporting(r)}>내보내기</Button>
        </div>
      </article>)}
      {!loading && !error && !results.length && <div className={styles.empty}>
        <EmptyState title="아직 확정한 결과물이 없어요." description="만들던 자료를 검토하고 확정하면 이곳에 모여요." />
      </div>}
    </div>
    {openResult && <Dialog title={openResult.title + ' · v' + openResult.version} wide onClose={() => setOpen(null)} actions={<>
      <Button variant="secondary" onClick={() => setOpen(null)}>목록으로 돌아가기</Button>
      <Button onClick={() => setExporting(openResult)}>내보내기</Button>
    </>}>
      <p className={styles.meta}>{openResult.type} · 확정 v{openResult.version} · {openResult.source === null ? descriptionOrigins[openResult.sourceType] : sourceLabels[openResult.source] ?? openResult.type}
        {isLatest(openResult) && ' · 최신 확정본'}{openResult.at && ' · ' + when(openResult.at)}</p>
      {openResult.source === null && <dl className={styles.linked}>
        {openProduct?.name && <div><dt>연결 상품</dt><dd>{openProduct.name}</dd></div>}
        <div><dt>제작 작업</dt><dd><ActionLink to={workProjectPath(openResult.workProjectId)} kind="quiet">작업 화면에서 보기</ActionLink></dd></div>
      </dl>}
      <article className={styles.paper} aria-label="확정 본문">
        <header><WorkIcon kind="document" /><strong>{openResult.title}</strong><span>v{openResult.version}</span></header>
        <p>{openResult.text}</p>
      </article>
      {history.length > 1 && <section className={styles.history} aria-label="이 소개글의 확정 이력">
        <h3>이 소개글의 확정 이력</h3>
        <ul>{history.map((h) => <li key={h.id}>
          <button type="button" aria-current={h.id === openResult.id ? 'true' : undefined} onClick={() => setOpen(h.id)}>
            v{h.version} · {when(h.at)} · {descriptionOrigins[h.sourceType]}{h.latestConfirmed && ' · 최신 확정본'}
          </button>
        </li>)}</ul>
      </section>}
    </Dialog>}
    {exporting?.source === null && <ExportDialog title="상품 소개글 내보내기" single={exporting} onClose={() => setExporting(null)} />}
    {exporting && exporting.source !== null && <ExportDialog results={results.filter((r) => r.source !== null)} heads={heads} initialSource={exporting.source} initialResultId={exporting.id} onClose={() => setExporting(null)} />}
  </StudioPage>
}
