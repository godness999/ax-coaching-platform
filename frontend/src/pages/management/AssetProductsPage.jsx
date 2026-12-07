import { useLocation } from 'react-router-dom'
import { productPhoto } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { cutLabel } from '../../app/questionContent'
import { workshopProfile } from '../../app/studioModel'
import LinkButton from '../../components/common/LinkButton'
import PhotoImage from '../../components/questions/PhotoImage'
import { EmptyState, StudioPage } from '../../components/studio/StudioParts'
import styles from './AssetProductsPage.module.css'

function ProductCard({ product, field, state }) {
  const name = product.name?.trim() || '이름 없는 작품'
  const photo = productPhoto(product)
  return <article className={styles.card} aria-labelledby={'product-' + product.id}>
    <figure className={styles.image}>
      <PhotoImage image={photo} alt={photo ? name + ' ' + cutLabel(photo.cutCode) + ' 사진' : ''} cover />
    </figure>
    <div className={styles.copy}>
      {field && <span className={styles.field}>{field}</span>}
      <h2 id={'product-' + product.id}>{name}</h2>
      {product.description?.trim() && <p>{product.description}</p>}
      <dl>
        <div><dt>소재</dt><dd>{product.material?.trim() || '미입력'}</dd></div>
        <div><dt>판매 가격</dt><dd>{product.price == null ? '미입력' : Number(product.price).toLocaleString('ko-KR') + '원'}</dd></div>
        <div><dt>등록한 사진</dt><dd>{product.images.length}장</dd></div>
      </dl>
      <LinkButton to={'/assets/products/' + product.id} state={state} variant="primary">상품·사진 이어서 준비</LinkButton>
    </div>
  </article>
}

export default function AssetProductsPage() {
  const { data } = useOnboarding()
  const { state } = useLocation()
  const returnState = state?.returnTo === '/work' ? state : undefined
  const { field } = workshopProfile(data)
  const products = data.stages.products.items
  return <StudioPage title="작품의 정보와 사진을 준비해요." description="등록한 상품은 소개 페이지와 소식, 인쇄물에서 함께 사용돼요."
    actions={<LinkButton to="/assets/products/new" state={returnState} variant="primary">상품 등록</LinkButton>}>
    <div className={styles.list}>
      {products.map((product) => <ProductCard key={product.id} product={product} field={field} state={returnState} />)}
      {!products.length && <EmptyState title="첫 작품을 등록해 보세요." description="이름·소재·가격부터 시작할 수 있어요." />}
    </div>
    {returnState && <LinkButton to={returnState.returnTo} variant="quiet">원래 작업으로 돌아가기</LinkButton>}
  </StudioPage>
}
