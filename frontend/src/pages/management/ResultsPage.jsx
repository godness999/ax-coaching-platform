import { useState } from 'react'
import { useServerRead } from '../../app/serverRead'
import { useSession } from '../../app/authState.js'
import { useOnboarding } from '../../app/onboardingState'
import { confirmedPalette, firstLine, workshopProfile } from '../../app/studioModel'
import Button from '../../components/common/Button'
import Dialog from '../../components/questions/Dialog'
import ExportDialog from '../../components/questions/ExportDialog'
import { ActionLink, BrandMark, EmptyState, Panel, PendingButton, Poster, StudioPage } from '../../components/studio/StudioParts'
import { cx } from '../../components/studio/cx'
import s from '../../components/studio/studio.module.css'
import styles from './ResultsPage.module.css'

// 첨부본 resultsView(studio.js 최종): /work/exports(확정 결과물)와 /assets/results(결과물). 문답에서 확정한 기록(results)만 보여주고
// 기존 내보내기(ExportDialog)로 연결한다. 제작 초안은 확정본이 아니라 여기에 넣지 않는다.
function Cover({ result, index, profile, palette }) {
  if (result.type === '브랜드 문서') return <div className={styles.cover}>
    <span>BRAND DOCUMENT / v{result.version}</span>
    <strong>{profile.displayName}</strong>
    <div className={styles.swatches}>{palette.map((c) => <i key={c} style={{ background: c }} />)}</div>
  </div>
  if (result.type === '디자인 자산') return <div className={styles.cover}>
    <span>DESIGN SYSTEM / v{result.version}</span>
    <strong>Aa {Array.from(profile.creator || '브랜드').slice(0, 3).join('')}</strong>
    <BrandMark className={styles.coverMark} />
  </div>
  return <Poster brand={profile.name || '나의 브랜드'} text={firstLine(result.text, 40)} field={profile.field} dark={index % 2 === 1} className={styles.poster} />
}

export default function ResultsPage({ exportMode = false }) {
  const { readResultHistory } = useSession().api
  const { data } = useOnboarding()
  const { value, loading, error, retry } = useServerRead(readResultHistory, data.resultHeads)
  const { results = [], heads = [] } = value ?? {}
  const [filter, setFilter] = useState('전체')
  const [open, setOpen] = useState(null)
  const [exporting, setExporting] = useState(null)
  const profile = workshopProfile(data)
  const palette = confirmedPalette(data)
  const types = ['전체', ...new Set(results.map((r) => r.type))]
  const items = results.filter((r) => filter === '전체' || r.type === filter)
  const noteId = 'results-pending-note'
  const openResult = results.find((r) => r.id === open)

  function onTabKey(event, index) {
    if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return
    const next = (index + (event.key === 'ArrowRight' ? 1 : -1) + types.length) % types.length
    setFilter(types[next])
    event.currentTarget.parentElement.children[next]?.focus()
  }

  return <StudioPage title={exportMode ? '확정 결과물' : '결과물'} description="확인하고 저장한 버전을, 필요한 곳에 꺼내 써요."
    actions={exportMode ? null : <ActionLink to="/assets/products" kind="quiet">상품과 사진</ActionLink>}>
    {loading && <p role="status">확정 결과물을 불러오고 있어요.</p>}
    {error && <div role="alert"><p>{error.status === 404 ? '결과물 조회 주소를 찾을 수 없어요.' : error.message}</p><Button onClick={retry}>다시 불러오기</Button></div>}
    {results.length > 0 && <div className={s.tabs} role="tablist" aria-label="결과물 종류">
      {types.map((type, i) => <button key={type} type="button" role="tab" aria-selected={filter === type} aria-controls="result-gallery" tabIndex={filter === type ? 0 : -1}
        onClick={() => setFilter(type)} onKeyDown={(e) => onTabKey(e, i)}>{type}</button>)}
    </div>}
    <div id="result-gallery" className={styles.gallery} role={results.length ? 'tabpanel' : undefined} aria-label={results.length ? filter + ' 결과물' : undefined}>
      {items.map((r, i) => <article key={r.id} className={cx(s.panel, styles.card)} aria-labelledby={'result-' + r.id}>
        <button type="button" className={styles.preview} onClick={() => setOpen(r.id)} aria-label={r.title + ' v' + r.version + ' 열기'}>
          <Cover result={r} index={i} profile={profile} palette={palette} />
        </button>
        <div className={styles.caption}>
          <span>{r.type} · v{r.version}{heads.some(h => h.latestResultId === r.id) && ' · 최신 확정본'}</span>
          <h2 id={'result-' + r.id}>{r.title}</h2>
          <div><Button variant="quiet" size="small" className={styles.export} onClick={() => setExporting(r)}>내보내기</Button></div>
        </div>
      </article>)}
      {!loading && !error && !results.length && <Panel className={styles.empty}>
        <EmptyState title="아직 확정한 결과물이 없어요." description="만들던 자료를 검토하고 확정하면 이곳에 모여요.">
          <ActionLink to="/work" kind="primary">작업으로</ActionLink>
        </EmptyState>
      </Panel>}
    </div>
    <div className={styles.footer}>
      <PendingButton noteId={noteId}>선택 결과물 ZIP</PendingButton>
      <PendingButton kind="quiet" noteId={noteId}>내보내기 이력</PendingButton>
    </div>
    <p id={noteId} className={cx(s.inlineNote, styles.footerNote)}>여러 결과물을 한 번에 묶는 ZIP과 내보내기 이력은 아직 준비 중이에요. 결과물마다 ‘내보내기’로 받을 수 있어요.</p>
    {openResult && <Dialog title={openResult.title + ' · v' + openResult.version} wide onClose={() => setOpen(null)} actions={<>
      <Button variant="secondary" onClick={() => setOpen(null)}>닫기</Button>
      <Button onClick={() => { setExporting(openResult); setOpen(null) }}>내보내기</Button>
    </>}>
      <p className={styles.resultMeta}>{openResult.type} · 확정 v{openResult.version}{openResult.at ? ' · ' + new Date(openResult.at).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' }) : ''}</p>
      <div className={styles.resultText}>{openResult.text}</div>
    </Dialog>}
    {exporting && <ExportDialog results={results} heads={heads} initialSource={exporting.source} initialResultId={exporting.id} onClose={() => setExporting(null)} />}
  </StudioPage>
}
