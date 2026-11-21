import { productPhoto } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { usePhotoUrl } from '../../app/photoAssetStorage'
import { workshopProfile } from '../../app/studioModel'
import { ActionLink, BrandMark, EmptyState, Panel, PendingButton, PendingNote, StudioPage } from '../../components/studio/StudioParts'
import { cx } from '../../components/studio/cx'
import s from '../../components/studio/studio.module.css'
import styles from './AssetProductsPage.module.css'

// 첨부본 productsView(studio.js 최종): 문답에서 정리한 상품과 이 브라우저의 사진 원본(IndexedDB)을 읽기만 한다.
// 관리 화면의 상품 편집은 아직 없어 '이어서 준비'는 문답의 상품·사진 단계를 연다. 원본의 AI 촬영 콘셉트 사진은 옮기지 않았다.
const photoStatus = { loading: '사진을 불러오고 있어요.', missing: '이 브라우저에서 원본 사진을 찾지 못했어요.', error: '이 브라우저의 사진 보관함을 열 수 없어요.' }

function ProductCard({ product, index, brand }) {
  const photo = productPhoto(product)
  const { url, status } = usePhotoUrl(photo?.assetId || null)
  const name = product.name.trim() || '이름 없는 작품'
  const price = /^\d+$/.test(product.price) ? Number(product.price).toLocaleString('ko-KR') + '원' : '미입력'
  return <article className={cx(s.panel, styles.card)} aria-labelledby={'product-' + product.id}>
    <div className={styles.image}>
      {url
        ? <img src={url} alt={name + ' 사진'} />
        : <div className={styles.empty}>
          <span>PRODUCT {String(index + 1).padStart(2, '0')}</span>
          <BrandMark className={styles.emptyMark} />
          <strong>{photo ? photoStatus[status] : '작품 사진을 더해주세요.'}</strong>
          <small>정면 사진 한 장부터 시작해요.</small>
        </div>}
    </div>
    <div className={styles.copy}>
      <span className={s.eyebrow}>{brand} / PRODUCT</span>
      <h2 id={'product-' + product.id}>{name}</h2>
      <p>{product.description.trim() || '작품의 특징과 쓰임을 차근차근 적어주세요.'}</p>
      <dl>
        <div><dt>소재</dt><dd>{product.material.trim() || '미입력'}</dd></div>
        <div><dt>판매 가격</dt><dd>{price}</dd></div>
        <div><dt>등록한 사진</dt><dd>{product.photos.filter((ph) => ph.assetId).length}장</dd></div>
      </dl>
      <ActionLink to={'/questions/products/' + encodeURIComponent(product.id)} kind="primary" aria-describedby={'product-edit-note-' + product.id}>상품·사진 이어서 준비</ActionLink>
      <p id={'product-edit-note-' + product.id} className={styles.editNote}>문답의 상품·사진 단계를 열어요. 답을 바꾸면 해당 정리 확인을 다시 받아요.</p>
    </div>
  </article>
}

export default function AssetProductsPage() {
  const { data } = useOnboarding()
  const profile = workshopProfile(data)
  const products = data.stages.products.items
  const noteId = 'products-pending-note'
  return <StudioPage eyebrow="PRODUCT & PHOTOGRAPHY" title="상품과 사진" description="작품의 정보와 사진이, 모든 소개 자료의 출발점이 돼요."
    actions={<PendingButton kind="primary" noteId={noteId}>상품 등록하기</PendingButton>}
    note={<PendingNote id={noteId}>관리 화면의 상품 등록·편집은 아직 준비 중이에요.</PendingNote>}>
    <div className={styles.list}>
      {products.map((product, i) => <ProductCard key={product.id} product={product} index={i} brand={profile.name || 'MY STUDIO'} />)}
      {!products.length && <Panel title="첫 상품" titleId="products-empty-title">
        <EmptyState title="어떤 작품부터 소개할까요?" description="이름과 소재, 가격부터 하나씩 정리해요." />
      </Panel>}
    </div>
    <details className={cx(s.panel, styles.reference)}>
      <summary><span>사진을 새로 찍는다면</span><small>촬영 스타일 참고</small></summary>
      <div>
        <h3>작품의 색과 질감이<br />먼저 보이도록.</h3>
        <p>밝은 단색 바탕과 부드러운 빛을 사용해요. 실제 형태·문양·색을 바꾸지 않은 원본을 등록해 주세요.</p>
      </div>
    </details>
  </StudioPage>
}
