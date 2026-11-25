import { useParams } from 'react-router-dom'
import { findProduct } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import s from '../../components/studio/studio.module.css'
import styles from './StudioPreparationPage.module.css'

// 관리 레이아웃 안의 준비 중 화면(navigation.js preparationPages·brandEditPage). 업무 기능 대신 지금 쓸 수 있는 기존 기능으로 안내한다.
export default function StudioPreparationPage({ page }) {
  const { productId } = useParams()
  const { data } = useOnboarding()
  const product = page.product && productId ? findProduct(data, productId) : null
  const edit = page.product
    ? product ? { to: '/questions/products/' + encodeURIComponent(product.id), label: '문답에서 이 상품 이어서 준비' } : null
    : page.edit
  return <StudioPage eyebrow={page.eyebrow} title={page.title} description={page.product && productId ? (product ? product.name?.trim() || '이름 없는 작품' : '문답 자료에서 이 상품을 찾을 수 없어요.') : '이 화면은 아직 준비 중이에요.'}
    actions={<ActionLink to={page.parent} kind="quiet">{page.parentLabel}</ActionLink>}>
    <Panel className={styles.panel} title="이 공간을 준비하고 있어요." titleId="preparation-title" action={<Pill>준비 중</Pill>}>
      <p className={styles.body}>{page.body}</p>
      {(edit || page.extra) && <div className={s.panelFooter}>
        {edit && <ActionLink to={edit.to} kind="primary">{edit.label}</ActionLink>}
        {page.extra && <ActionLink to={page.extra.to} kind="secondary">{page.extra.label}</ActionLink>}
      </div>}
    </Panel>
  </StudioPage>
}
