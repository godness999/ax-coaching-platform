import { Link } from 'react-router-dom'
import { workshopName } from '../app/onboardingModel'
import { useOnboarding } from '../app/onboardingState'
import { workshopPath } from '../app/navigation'
import { confirmedPalette } from '../app/studioModel'
import Card from '../components/common/Card'
import LinkButton from '../components/common/LinkButton'
import { PendingButton, PendingNote, StudioPage } from '../components/studio/StudioParts'
import styles from './WorkPage.module.css'

function PhotoIcon() {
  return <svg viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1.25" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    <path d="M4 9h7l3-4h7l3 4h6v20H4z M23 19a6 6 0 1 1-12 0 6 6 0 0 1 12 0" />
  </svg>
}

function ProductMedia({ product }) {
  const name = product?.name?.trim() || ''
  return <figure className={[styles.media, styles.mediaEmpty].join(' ')}>
    <div className={styles.placeholder}>
      <span className={styles.placeholderLabel}>대표 상품</span>
      <PhotoIcon />
      <strong>{product ? name || '이름 없는 작품' : '대표 상품이 아직 없어요.'}</strong>
      <p>{product?.images.length ? '등록한 사진 ' + product.images.length + '장 · 미리보기 연결 준비 중' : '등록한 상품 사진이 없어요.'}</p>
    </div>
  </figure>
}

export default function WorkPage() {
  const { data } = useOnboarding()
  const product = data.products.find(p => p.productId === data.primaryProductId)
  const brandDocument = data.resultHeads.find(h => h.resultSource === 'BRAND_DOCUMENT')
  const palette = confirmedPalette(data)
  const basis = '컬러·서체·문장 · ' + (brandDocument ? 'v' + brandDocument.latestVersion : '확정본 없음')

  return <StudioPage className={styles.page} eyebrow={workshopName(data) || 'MY STUDIO'} title="제작" description="작품의 이야기를, 쓰임에 맞는 결과물로 만들어요."
    actions={<PendingButton kind="primary" noteId="work-pending">새 작업 만들기</PendingButton>}
    note={<PendingNote id="work-pending">제작 작업 조회와 저장은 연결 준비 중이에요.</PendingNote>}>

    <section className={styles.hero} aria-labelledby="work-hero-title">
      <div className={styles.heroCopy}>
        <p className={styles.eyebrow}>다음 작업의 시작</p>
        <h2 id="work-hero-title">작품을 소개하는 첫 페이지를 만들어 볼까요?</h2>
        <p>한 번 정리한 브랜드와 상품 정보를 그대로 불러와요.</p>
      </div>
      <ProductMedia product={product} />
    </section>

    <div className={styles.lower}>
      <Card className={styles.panel} aria-labelledby="work-board-title">
        <header className={styles.panelHeading}>
          <h2 id="work-board-title">만들던 자료</h2>
        </header>
        <p className={styles.loading}>제작 작업 목록은 서버 조회를 연결한 뒤 표시돼요.</p>
      </Card>

      <Card className={styles.panel} aria-labelledby="work-basis-title">
        <header className={styles.panelHeading}><h2 id="work-basis-title">작업에 쓰는 기준</h2></header>
        <div className={styles.links}>
          <Link className={styles.basisLink} to={workshopPath}>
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
          <LinkButton className={styles.footerLink} to="/work/exports" variant="quiet" size="small">확정 결과물 보기</LinkButton>
        </footer>
      </Card>
    </div>
  </StudioPage>
}
