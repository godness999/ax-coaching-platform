import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { choiceText, productPhoto } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { useServerPhoto } from '../../app/serverPhoto'
import { brandLayerNames } from '../../app/questionContent'
import { brandLayerText, brandSlogan, brandStatus, confirmedPalette, firstLine, workshopProfile } from '../../app/studioModel'
import Button from '../../components/common/Button'
import LogoutButton from '../auth/LogoutButton.jsx'
import BrandExportDialog from '../../components/questions/BrandExportDialog'
import Dialog from '../../components/questions/Dialog'
import PublishCalendar from '../../components/studio/PublishCalendar'
import { DesignIcon, NavIcon } from '../../components/studio/StudioIcons'
import { BrandMark } from '../../components/studio/StudioParts'
import { cx } from '../../components/studio/cx'
import s from '../../components/studio/studio.module.css'
import styles from './WorkshopPage.module.css'

// 첨부본 workshop.js wsHome: 공방 이름으로 여는 브랜드 보드. 모든 값은 문답에서 확정한 자료를 읽기만 한다.
// 원본의 칠보 예시 문장·AI 촬영 콘셉트 사진 대신 작가님의 확정 문장·대표 상품 사진(없으면 빈 칸)을 쓴다.
const panels = ['settings', 'help']

function Card({ title, aside, className, children, labelId }) {
  return <section className={cx(styles.card, className)} aria-labelledby={labelId}>
    <header><h2 id={labelId}>{title}</h2>{aside}</header>
    {children}
  </section>
}

function ProductPhoto({ product }) {
  const photo = productPhoto(product)
  const { url, status, retry } = useServerPhoto(photo)
  return <figure className={styles.photo}>
    <div>
      {url ? <img src={url} alt={(product.name || '대표 상품') + ' 대표 사진'} /> : <div className={styles.photoEmpty}><DesignIcon kind="photo" />
        <small>{!photo ? '등록한 상품 사진이 없어요.' : status === 'error' ? '사진을 불러오지 못했어요.' : '사진을 불러오고 있어요.'}</small>
        {status === 'error' && <button type="button" className={cx(s.btn, s.quiet)} onClick={retry}>사진 다시 불러오기</button>}
      </div>}
    </div>
    <figcaption><span>사진의 분위기</span><strong>작품의 색과 질감이<br />먼저 보이도록.</strong></figcaption>
  </figure>
}

function WsPoster({ brand, text, field, background }) {
  return <div className={cx(styles.poster, background && styles.posterDark)} style={background ? { background } : undefined}>
    <span>{brand}</span>
    <BrandMark inverse={!!background} className={styles.posterMark} />
    <strong>{text}</strong>
    <footer>{field || 'CRAFT STUDIO'}<span aria-hidden="true">↗</span></footer>
  </div>
}

function SettingsDialog({ profile, onClose }) {
  return <Dialog title={profile.displayName + ' · 설정'} onClose={onClose} actions={<Button onClick={onClose}>닫기</Button>}>
    <div className={styles.dialogProfile}>
      <span className={styles.dialogAvatar} aria-hidden="true">{profile.initial}</span>
      <div><strong>{profile.displayName}</strong><span>{profile.creator || '작가님'}</span></div>
    </div>
    <div className={styles.dialogLinks}>
      <Link to="/questions/about"><span><strong>공방 정보 수정</strong><small>이름·분야·지역은 작가 소개 문답에서 고쳐요.</small></span><b aria-hidden="true">↗</b></Link>
      <Link to="/settings/channels"><span><strong>판매 채널 연결</strong><small>주문과 고객의 말을 가져와요. 연결은 준비 중이에요.</small></span><b aria-hidden="true">↗</b></Link>
      <Link to="/settings/billing"><span><strong>요금제와 문자 잔액</strong><small>결제와 연결하지 않았어요.</small></span><b aria-hidden="true">↗</b></Link>
      <button type="button" disabled aria-describedby="workshop-backup-note"><span><strong>공방 자료 백업</strong><small id="workshop-backup-note">공방 자료 파일 백업은 아직 준비 중이에요. 확정 결과물은 버전별로 내보낼 수 있어요.</small></span></button>
    </div>
    <LogoutButton />
  </Dialog>
}

function HelpDialog({ profile, onClose }) {
  return <Dialog title={profile.displayName + ' · 도움'} onClose={onClose} actions={<Button onClick={onClose}>닫기</Button>}>
    <p className={styles.dialogCaption}>작업과 자료를 편하게 이어가세요.</p>
    <details className={styles.faq}><summary>입력한 내용은 어디에 저장되나요?</summary><p>문답과 제작 작업은 서버에 저장돼요. 저장하기 전의 제작 입력은 이 탭에 임시 보관돼요.</p></details>
    <details className={styles.faq}><summary>완성한 자료는 어떻게 받나요?</summary><p>확정 결과물에서 버전을 고르고 내보내기를 누르세요.</p></details>
    <details className={styles.faq}><summary>브랜드를 수정하면 기존 자료도 바뀌나요?</summary><p>확정한 결과물은 해당 버전으로 남아요. 기준을 바꾸면 해당 단계의 정리 확인을 다시 받아요.</p></details>
    <div className={styles.dialogLinks}>
      <Link to="/help/inquiries"><span><strong>문의와 답변</strong><small>연결·결제 등 궁금한 내용을 남겨요. 문의 접수는 준비 중이에요.</small></span><b aria-hidden="true">↗</b></Link>
    </div>
  </Dialog>
}

export default function WorkshopPage() {
  const { data } = useOnboarding()
  const [exporting, setExporting] = useState(false)
  const brandHead = data.resultHeads.find(h => h.resultSource === 'BRAND_DOCUMENT')
  const [params, setParams] = useSearchParams()
  const heading = useRef(null)
  const profile = workshopProfile(data)
  const status = brandStatus(data)
  const palette = confirmedPalette(data)
  const slogan = brandSlogan(data)
  const typeItem = data.stages.design.items[1]
  const typeText = typeItem?.approved ? choiceText(typeItem).trim() : ''
  const panel = panels.includes(params.get('panel')) ? params.get('panel') : null
  const promise = firstLine(brandLayerText(data, 0), 40)
  const closePanel = () => setParams((current) => { current.delete('panel'); return current }, { replace: true })
  const openPanel = (name) => setParams((current) => { current.set('panel', name); return current })

  useEffect(() => {
    document.title = profile.displayName + ' · DEPTH'
  }, [profile.displayName])
  useEffect(() => {
    heading.current?.focus({ preventScroll: true })
    window.scrollTo(0, 0)
  }, [])

  return <div className={cx(s.page, styles.page)}>
    <header className={styles.heading}>
      <div>
        <span>MY WORKSHOP</span>
        <h1 ref={heading} tabIndex={-1}>{profile.displayName}</h1>
        <p>{[profile.field, profile.region].filter(Boolean).join(' · ') || '공방의 이야기와 디자인을 한곳에서 이어가요.'}</p>
      </div>
      <div className={styles.tools}>
        <button type="button" onClick={() => openPanel('settings')} aria-haspopup="dialog"><NavIcon kind="settings" /><span>설정</span></button>
        <button type="button" onClick={() => openPanel('help')} aria-haspopup="dialog"><NavIcon kind="help" /><span>도움</span></button>
      </div>
    </header>
    <div className={styles.meta}>
      <span>브랜드 {status.version}</span><span>기준 {status.approved}/{status.total}</span><span>디자인 {status.designApproved}/{status.designTotal}</span>
      <span className={styles.saved}>· 서버에서 불러온 기준이에요.</span>
    </div>

    <div className={styles.board}>
      <Card title="컬러" labelId="ws-palette" className={styles.palette} aside={<Link className={cx(s.btn, s.quiet)} to="/questions/design?item=0" aria-label="컬러 편집(디자인 문답)">편집</Link>}>
        {palette.length
          ? <div className={styles.swatches}>{palette.map((c) => <div key={c}><span style={{ background: c }} /><small>{c}</small></div>)}</div>
          : <p className={styles.missing}>확정한 컬러가 없어요.</p>}
        <p>확정한 컬러가 결과물에 함께 쓰여요.</p>
      </Card>
      <Card title="타이포그래피" labelId="ws-type" className={styles.type} aside={<Link className={cx(s.btn, s.quiet)} to="/questions/design?item=1" aria-label="타이포그래피 편집(디자인 문답)">편집</Link>}>
        <div className={styles.specimen} aria-hidden="true"><span>Aa</span><strong>{Array.from(profile.creator || profile.displayName).slice(0, 5).join('')}</strong></div>
        <p>{slogan || '작품의 이야기를 전해요.'}</p>
        <footer>{typeText || '확정한 서체 기준이 없어요.'}</footer>
      </Card>
      <Card title="마크" labelId="ws-mark" className={styles.mark} aside={<span>스타일 견본</span>}>
        <BrandMark className={styles.markSymbol} />
        <strong>{profile.displayName}</strong>
      </Card>

      <Card title="콘텐츠에 적용한 모습" labelId="ws-applications" className={styles.applications} aside={<span>레이아웃 견본</span>}>
        <div className={styles.applicationGrid}>
          <ProductPhoto product={data.products.find(p => p.productId === data.primaryProductId)} />
          <WsPoster brand={profile.displayName} text={promise || '작품의 이야기를 전해요.'} field={profile.field} />
          <WsPoster brand={profile.displayName} text={slogan || '작품의 이야기를 전해요.'} field={profile.field} background={palette[1] || '#30302C'} />
        </div>
        <footer>
          <Link className={cx(s.btn, s.quiet)} to="/work/new">새 소개 자료 만들기</Link>
          <button type="button" className={cx(s.btn, s.quiet)} disabled aria-describedby="ws-message-note">게시물 만들기</button>
          <small id="ws-message-note" className={styles.footNote}>게시물 작성은 아직 준비 중이에요.</small>
        </footer>
      </Card>
      <Card title="발행 일정" labelId="ws-calendar" className={styles.calendar} aside={<Link className={cx(s.btn, s.quiet)} to="/work/publishing">모두 보기</Link>}>
        <PublishCalendar small />
      </Card>
    </div>

    <details className={cx(styles.card, styles.notes)}>
      <summary><span>공방의 문장과 이야기</span><span>{status.approved}/{status.total} 기준 확정 <b aria-hidden="true">＋</b></span></summary>
      <div>
        <div className={styles.noteGrid}>
          {[0, 2, 5].map((i) => <section key={i} aria-label={brandLayerNames[i]}><h3>{brandLayerNames[i]}</h3><p>{brandLayerText(data, i) || '아직 적지 않았어요.'}</p></section>)}
        </div>
        <div className={styles.noteActions}>
          <Link className={cx(s.btn, s.primary)} to="/questions/brand">일곱 기준 다듬기</Link>
          <button type="button" className={cx(s.btn, s.quiet)} disabled={!brandHead} onClick={() => setExporting(true)}>브랜드 문서 받기</button>
          <Link className={cx(s.btn, s.quiet)} to="/brand/changes">수정과 이력</Link>
        </div>

      </div>
    </details>
    <footer className={styles.footer}><span>서버에 저장된 공방 자료예요.</span></footer>

    {exporting && brandHead && <BrandExportDialog head={brandHead} onClose={() => setExporting(false)} />}
    {panel === 'settings' && <SettingsDialog profile={profile} onClose={closePanel} />}
    {panel === 'help' && <HelpDialog profile={profile} onClose={closePanel} />}
  </div>
}
