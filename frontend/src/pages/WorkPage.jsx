import { Link } from 'react-router-dom'
import { aboutAnswer, choiceText, latestResult, primaryProduct, productPhoto, workshopName } from '../app/onboardingModel'
import { useOnboarding } from '../app/onboardingState'
import { usePhotoUrl } from '../app/photoAssetStorage'
import Button from '../components/common/Button'
import Card from '../components/common/Card'
import LinkButton from '../components/common/LinkButton'
import PageHeader from '../components/common/PageHeader'
import styles from './WorkPage.module.css'

// 첨부본의 최종 /work 화면(studio.js studioWorkView)을 문답 자료만 읽어 재구성한 읽기 전용 제작 첫 화면.
// 제작 작업 저장소는 아직 없으므로 작업 목록은 빈 상태로 두고, 작업 만들기 버튼은 이유와 함께 비활성으로 둔다.
const createPending = '작업 만들기는 다음 단계에서 열려요.'
const photoStatus = {
  loading: '사진을 불러오고 있어요.',
  missing: '이 브라우저에서 원본 사진을 찾지 못했어요.',
  error: '이 브라우저의 사진 보관함을 열 수 없어요.',
}
const hexColor = /^#[0-9a-f]{6}$/i

// 확정한 컬러 팔레트만 보여준다. 원본처럼 확정 문장의 색 코드를 먼저 읽고, 없으면 고른 후보의 색을 쓴다.
function confirmedPalette(data) {
  const item = data.stages.design.items[0]
  if (!item?.approved) return []
  const swatches = item.candidates[item.selected]?.swatches
  const codes = choiceText(item).match(/#[0-9a-f]{6}\b/gi) || (Array.isArray(swatches) ? swatches : [])
  return [...new Set(codes.filter((c) => typeof c === 'string' && hexColor.test(c)).map((c) => c.toUpperCase()))].slice(0, 5)
}

function PhotoIcon() {
  return <svg viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M4 9h7l3-4h7l3 4h6v20H4z M23 19a6 6 0 1 1-12 0 6 6 0 0 1 12 0" />
  </svg>
}

function ProductMedia({ product }) {
  const photo = productPhoto(product)
  const { url, status } = usePhotoUrl(photo?.assetId || null)
  const name = product?.name.trim() || ''
  if (url) return <figure className={styles.media}>
    <img src={url} alt={(name || '대표 상품') + ' 사진'} />
    <figcaption>등록한 상품 사진{name && ' · ' + name}</figcaption>
  </figure>
  return <figure className={[styles.media, styles.mediaEmpty].join(' ')}>
    <div className={styles.placeholder}>
      <span className={styles.placeholderLabel}>대표 상품</span>
      <PhotoIcon />
      <strong>{product ? name || '이름 없는 작품' : '대표 상품이 아직 없어요.'}</strong>
      <p role={photo && status === 'loading' ? 'status' : undefined}>
        {!product ? '상품 이름·소재·가격을 정리하면 이곳에 표시돼요.' : photo ? photoStatus[status] : '등록한 상품 사진이 없어요.'}
      </p>
    </div>
  </figure>
}

export default function WorkPage() {
  const { data } = useOnboarding()
  const identity = [workshopName(data), aboutAnswer(data, 'artistName').trim()].filter(Boolean).join(' · ')
  const product = primaryProduct(data)
  // 원본처럼 확정한 브랜드 문서 버전만 적는다(결과 기록은 확정할 때만 생긴다).
  const brandDocument = latestResult(data, 'brand-document')
  const palette = confirmedPalette(data)
  const basis = '컬러·서체·문장 · ' + (brandDocument ? 'v' + brandDocument.version : '확정본 없음')

  return <div className={styles.page}>
    <PageHeader className={styles.heading} eyebrow={identity || 'MY STUDIO'} title="제작" description="작품의 이야기를, 쓰임에 맞는 결과물로 만들어요."
      actions={<div className={styles.headerAction}>
        <Button className={styles.action} disabled aria-describedby="work-create-note">새 작업 만들기</Button>
        <p id="work-create-note">{createPending}</p>
      </div>} />

    <section className={styles.hero} aria-labelledby="work-hero-title">
      <div className={styles.heroCopy}>
        <p className={styles.eyebrow}>다음 작업의 시작</p>
        <h2 id="work-hero-title">{'작품을 소개하는\n첫 페이지를 만들어 볼까요?'}</h2>
        <p>한 번 정리한 브랜드와 상품 정보를 그대로 불러와요.</p>
        <Button className={styles.action} disabled aria-describedby="work-hero-note">새 작업 시작하기</Button>
        <small id="work-hero-note">0개 진행 중 · {createPending}</small>
      </div>
      <ProductMedia product={product} />
    </section>

    <div className={styles.lower}>
      <Card className={styles.panel} aria-labelledby="work-board-title">
        <header className={styles.panelHeading}>
          <h2 id="work-board-title">만들던 자료</h2>
          <Button className={styles.panelButton} variant="quiet" size="small" disabled aria-describedby="work-board-note">새 작업</Button>
        </header>
        <div className={styles.empty}>
          <p className={styles.emptyTitle}>첫 결과물을 만들어 보세요.</p>
          <p id="work-board-note">소개 페이지·SNS·웹·인쇄물 작업은 다음 단계에서 열려요.</p>
        </div>
      </Card>

      <Card className={styles.panel} aria-labelledby="work-basis-title">
        <header className={styles.panelHeading}><h2 id="work-basis-title">작업에 쓰는 기준</h2></header>
        <div className={styles.links}>
          <Link className={styles.basisLink} to="/brand/document">
            <span className={styles.swatches} aria-hidden="true">
              {palette.length ? palette.map((c) => <i key={c} style={{ background: c }} />) : [0, 1, 2, 3].map((i) => <i key={i} className={styles.swatchEmpty} />)}
            </span>
            <span className={styles.linkCopy}><strong>나의 브랜드 보드</strong><small>{basis}</small></span>
            <b aria-hidden="true">↗</b>
          </Link>
          <Link className={styles.basisLink} to="/assets/products">
            <span className={styles.symbol} aria-hidden="true"><PhotoIcon /></span>
            <span className={styles.linkCopy}><strong>상품과 사진</strong><small>{data.stages.products.items.length}개 상품의 기록</small></span>
            <b aria-hidden="true">↗</b>
          </Link>
        </div>
        <footer className={styles.panelFooter}>
          <LinkButton className={styles.footerLink} to="/work/exports" variant="quiet" size="small">확정 결과물 {data.results.length}개 보기</LinkButton>
        </footer>
      </Card>
    </div>
  </div>
}
