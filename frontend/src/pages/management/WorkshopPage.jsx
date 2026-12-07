import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { browserDemoPresence } from '../../app/browserDemoPresence'
import { luminance, paletteFor, readableInk } from '../../app/designPalette'
import { useOnboarding } from '../../app/onboardingState'
import { brandFriendly } from '../../app/questionContent'
import { brandLayerText, brandSlogan, brandStatus, firstLine, workshopProfile } from '../../app/studioModel'
import { useWorkshopDesign } from '../../app/workshopDesign'
import Button from '../../components/common/Button'
import BrandExportDialog from '../../components/questions/BrandExportDialog'
import DesignSpecimen, { TypographyPreview } from '../../components/questions/DesignSpecimen'
import Dialog from '../../components/questions/Dialog'
import PublishCalendar from '../../components/studio/PublishCalendar'
import { DesignIcon, NavIcon } from '../../components/studio/StudioIcons'
import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import LogoutButton from '../auth/LogoutButton'
import styles from './WorkshopPage.module.css'

const brandDocument = '/brand/document?edit=1'
const typeNames = { sans: '산세리프', bold: '굵은 제목의 산세리프', serif: '명조 제목 · 산세리프 본문' }

export function WorkshopStories({ data }) {
  return <dl className={styles.storyGrid}>
    {[0, 2, 5].map(i => <div key={i}>
      <dt>{brandFriendly[i]}</dt><dd>{brandLayerText(data, i) || '아직 확정한 문장이 없어요.'}</dd>
    </div>)}
  </dl>
}

function Artwork({ photo, product, retry = false }) {
  const [failed, setFailed] = useState(false)
  const error = failed || photo.status === 'error'
  if (photo.url && !failed) return <img src={photo.url} alt={photo.alt || (product?.name || '대표 작품') + ' 사진'}
    decoding="async" onError={() => setFailed(true)} />
  return <div className={styles.photoEmpty}>
    <DesignIcon kind="photo" />
    <span>{error ? '사진을 불러오지 못했어요.' : photo.status === 'loading' ? '사진을 불러오고 있어요.' : '등록한 대표 사진이 없어요.'}</span>
    {retry && photo.status === 'error' && <Button variant="quiet" size="small" onClick={photo.retry}>사진 다시 불러오기</Button>}
  </div>
}

function ContentPoster({ context, title, text, variant, colors, shape }) {
  return <TypographyPreview candidate={context.typeface} className={styles.poster}
    style={{ ...colors, borderRadius: shape?.radius,
      '--poster-gap': Number.isInteger(shape?.gap) ? shape.gap + 'px' : undefined,
      '--poster-padding': Number.isInteger(shape?.padding) ? shape.padding + 'px' : undefined }}>
    <div className={styles.posterLabel}><span>{context.name}</span><span>{variant} 견본</span></div>
    <div className={styles.posterPhoto}><Artwork key={context.photo.url} photo={context.photo} product={context.product} /></div>
    <strong>{title}</strong>
    {text && <p>{text}</p>}
  </TypographyPreview>
}

function posterColors(paper, ink, accent, tint) {
  return {
    '--poster-paper': tint ? `color-mix(in srgb, ${tint} 25%, ${paper})` : paper,
    '--poster-ink': readableInk(paper, ink),
    '--poster-accent': accent,
  }
}

// UI-R0 EX-01: 시연 자료 안내는 첫 진입 때 한 번 알리고(ServerEntry), 닫은 뒤에도 이곳에서 다시 읽을 수 있다.
function DemoNotice() {
  const [presence, setPresence] = useState(null)
  useEffect(() => {
    let active = true
    browserDemoPresence().then((value) => { if (active) setPresence(value) })
    return () => { active = false }
  }, [])
  return <p className={styles.dialogNotice}>
    {presence === 'present' && '기존 시연용 저장소가 있어요. '}
    {presence === 'unknown' && '기존 저장소의 유무를 확인할 수 없어요. '}
    이 브라우저의 시연 자료는 서버로 자동 이전되지 않아요.
  </p>
}

function SettingsDialog({ profile, onClose }) {
  return <Dialog title={profile.displayName + ' · 설정'} compact onClose={onClose}
    actions={<><div className={styles.dialogLogout}><LogoutButton /></div><Button variant="primary" onClick={onClose}>닫기</Button></>}>
    <div className={styles.dialogProfile}>
      <span className={styles.dialogAvatar} aria-hidden="true">{profile.initial}</span>
      <div><strong>{profile.displayName}</strong><span>{profile.creator || '작가님'}</span></div>
    </div>
    <div className={styles.dialogLinks}>
      <Link to="/account/settings/profile"><span><strong>공방 정보 수정</strong><small>이름·분야·지역·경력·판매 목표</small></span><span aria-hidden="true">↗</span></Link>
      <Link to="/settings/channels"><span><strong>판매 채널 연결</strong><small>채널별 연결 상태와 수집 자료</small></span><span aria-hidden="true">↗</span></Link>
      <Link to="/settings/billing"><span><strong>요금제와 문자 잔액</strong><small>이용 상태 · 미연동</small></span><span aria-hidden="true">↗</span></Link>
      <button type="button" disabled aria-describedby="workshop-backup-note"><span><strong>공방 자료 백업</strong><small id="workshop-backup-note">전체 자료 백업은 준비 중이에요. 확정 결과물은 버전별로 받을 수 있어요.</small></span></button>
    </div>
    <DemoNotice />
  </Dialog>
}

const faqs = [
  ['입력한 내용은 어디에 저장되나요?', '저장이 완료된 문답과 작업은 서버에 계정별로 보관돼요. 저장하지 않은 입력은 이 브라우저 탭에 임시로 남아요. 저장 실패 안내가 보이면 입력을 확인하고 다시 저장해 주세요.'],
  ['완성한 자료는 어떻게 받나요?', '확정 결과물에서 버전을 고른 뒤 내보내기를 누르세요. PDF를 선택하면 브라우저 인쇄 창에서 PDF로 저장할 수 있어요.'],
  ['브랜드를 수정하면 기존 자료도 바뀌나요?', '이미 확정한 자료는 해당 버전으로 남아요. 기준을 고친 뒤 문답에서 필요한 정리를 다시 확인해 주세요.'],
  ['나중에 이어서 작업할 수 있나요?', '같은 계정으로 로그인하면 저장한 위치부터 이어갈 수 있어요. 제작에서 돌아가기 전에는 작업을 저장해 주세요.'],
]

function HelpDialog({ profile, onClose }) {
  return <Dialog title={profile.displayName + ' · 도움'} compact onClose={onClose} actions={<Button variant="primary" onClick={onClose}>닫기</Button>}>
    {faqs.map(([question, answer]) => <details className={styles.faq} key={question}><summary>{question}</summary><p>{answer}</p></details>)}
    <div className={styles.dialogLinks}><Link to="/help/inquiries"><span><strong>문의와 답변</strong><small>운영팀 문의 접수는 준비 중이에요.</small></span><span aria-hidden="true">↗</span></Link></div>
  </Dialog>
}

export default function WorkshopPage() {
  const { data } = useOnboarding()
  const [exporting, setExporting] = useState(false)
  const [params, setParams] = useSearchParams()
  const profile = workshopProfile(data)
  const status = brandStatus(data)
  const { symbol, style, designContext } = useWorkshopDesign(data)
  const { photo, product, palette, typeface } = designContext
  const { values, ink, paper, extra } = paletteFor(palette)
  const [main, sub] = values
  const colors = [...new Set([...values, ...extra].filter(Boolean))]
  const dark = colors.filter(color => luminance(color) < 0.22).sort((a, b) => luminance(a) - luminance(b))[0]
  const light = paper && luminance(paper) > 0.35 ? paper : null
  const lightPoster = light ? posterColors(light, ink, main) : posterColors('#F1EEE8', null, main, paper || main)
  const darkPoster = dark ? posterColors(dark, paper, sub || main) : posterColors('#202F36', null, sub || main, main)
  const slogan = firstLine(brandSlogan(data), 100)
  const promise = firstLine(brandLayerText(data, 0), 100)
  const panel = params.get('panel')
  const closePanel = () => setParams((current) => { current.delete('panel'); return current }, { replace: true })
  const openPanel = (name) => setParams((current) => { current.set('panel', name); return current })

  return <StudioPage eyebrow="MY WORKSHOP" title={profile.displayName} className={styles.page}
    description={[profile.creator, profile.field, profile.region].filter(Boolean).join(' · ')}
    actions={<>
      <Button className={styles.tool} variant="secondary" onClick={() => openPanel('settings')} aria-haspopup="dialog"><NavIcon kind="settings" />설정</Button>
      <Button className={styles.tool} variant="secondary" onClick={() => openPanel('help')} aria-haspopup="dialog"><NavIcon kind="help" />도움</Button>
    </>}>
    <div className={styles.meta}>
      <span>{status.document ? '브랜드 ' + status.version : '브랜드 확정본 없음'}</span>
      <span>브랜드 기준 {status.approved}/{status.total}</span><span>디자인 기준 {status.designApproved}/{status.designTotal}</span>
      <span className={styles.saved}>서버에 저장된 기준을 사용해요.</span>
    </div>

    <div className={styles.overview}>
      <figure className={styles.portrait} aria-label="대표 작품">
        <Artwork key={photo.url} photo={photo} product={product} retry />
        <TypographyPreview as="figcaption" candidate={typeface} className={styles.portraitCaption}>
          <span>{product?.name || '대표 작품'}{profile.field && ' · ' + profile.field}</span>
          <strong>{slogan || promise || profile.displayName}</strong>
        </TypographyPreview>
      </figure>
      <div className={styles.criteria}>
        <Panel title="색의 기준" titleId="ws-palette"
          action={<ActionLink to="/questions/design?item=0" kind="quiet" aria-label="색의 기준 수정">수정</ActionLink>}>
          {colors.length > 0 ? <DesignSpecimen itemKey="DESIGN_PALETTE" candidate={palette} designContext={designContext} />
            : <p>확정한 색상 견본이 없어요.</p>}
        </Panel>
        <Panel title="글자의 기준" titleId="ws-type"
          action={<ActionLink to="/questions/design?item=1" kind="quiet" aria-label="글자의 기준 수정">수정</ActionLink>}>
          {typeNames[typeface?.typeFamily] ? <>
            <TypographyPreview candidate={typeface} className={styles.type}>
              <strong>Aa <span>손끝의 이야기</span></strong>
              <p>{slogan || '작가의 손끝에서 시작한 이야기'}</p>
            </TypographyPreview>
            <p className={styles.typeRule}>{typeNames[typeface.typeFamily]} · {typeface.typeDetail || '제목과 본문 서체 견본'}</p>
          </> : <p>{typeface ? '확정한 서체의 시각 견본 정보가 없어요.' : '확정한 서체 기준이 없어요.'}</p>}
        </Panel>
        <Panel title="브랜드의 문장" titleId="ws-brand" action={<Pill>{status.approved}개 기준 확정</Pill>}>
          <p>{promise || '아직 확정한 브랜드의 약속이 없어요.'}</p>
          <div className={styles.actions}><ActionLink to={brandDocument} kind="quiet">일곱 기준 보기</ActionLink></div>
        </Panel>
      </div>
    </div>

    <div className={styles.board}>
      <Panel title="스타일 심벌" titleId="ws-mark" className={styles.symbol}
        action={<ActionLink to="/brand/design" kind="quiet">디자인 기준 보기</ActionLink>}>
        <div className={styles.symbolGrid}>
          {symbol ? <DesignSpecimen itemKey="DESIGN_LOGO" candidate={symbol} designContext={designContext} /> : <p>확정한 브랜드 심벌이 없어요.</p>}
          {style ? <DesignSpecimen itemKey="DESIGN_STYLE" candidate={style} designContext={designContext} /> : <p>확정한 스타일 기준이 없어요.</p>}
        </div>
      </Panel>

      <Panel title="콘텐츠에 적용한 모습" titleId="ws-applications" className={styles.applications} action={<Pill>레이아웃 견본</Pill>}>
        <div className={styles.applicationGrid}>
          <figure className={styles.photo}>
            <div><Artwork key={photo.url} photo={photo} product={product} /></div>
            <figcaption><span>사진의 분위기</span><strong>{product?.name || '대표 작품'}</strong><small>작품의 색과 질감이 먼저 보이도록.</small></figcaption>
          </figure>
          <ContentPoster context={designContext} title={promise || product?.name || profile.displayName} text={slogan !== promise ? slogan : ''}
            variant="밝은 콘텐츠" colors={lightPoster} shape={style?.style} />
          <ContentPoster context={designContext} title={slogan || promise || profile.displayName} text={product?.name}
            variant="어두운 콘텐츠" colors={darkPoster} shape={style?.style} />
        </div>
        <div className={styles.actions}>
          <ActionLink to="/work/new" kind="quiet">새 소개 자료 만들기</ActionLink>
          <ActionLink to="/work/messages/new?from=workshop" kind="quiet">게시물 만들기</ActionLink>
        </div>
      </Panel>
      <Panel title="발행 일정" titleId="ws-calendar" className={styles.calendar}
        action={<ActionLink to="/work/publishing" kind="quiet">모두 보기</ActionLink>}>
        <PublishCalendar small />
        <p className={styles.caption}>발행 일정은 아직 연결되지 않았어요.</p>
      </Panel>
    </div>

    <Panel as="details" className={styles.notes}>
      <summary><strong>공방의 문장과 이야기</strong><span>{status.approved}/{status.total} 기준 확정 <span className={styles.plus} aria-hidden="true">＋</span></span></summary>
      <WorkshopStories data={data} />
      <div className={styles.actions}>
        <ActionLink to={brandDocument} kind="primary">일곱 기준 다듬기</ActionLink>
        <Button variant="quiet" disabled={!status.document} onClick={() => setExporting(true)}>브랜드 문서 받기</Button>
        <ActionLink to="/brand/changes" kind="quiet">수정과 이력</ActionLink>
      </div>
    </Panel>

    {exporting && status.document && <BrandExportDialog head={status.document} onClose={() => setExporting(false)} />}
    {panel === 'settings' && <SettingsDialog profile={profile} onClose={closePanel} />}
    {panel === 'help' && <HelpDialog profile={profile} onClose={closePanel} />}
  </StudioPage>
}
