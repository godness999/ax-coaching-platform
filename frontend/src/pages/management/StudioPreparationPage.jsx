import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import s from '../../components/studio/studio.module.css'
import styles from './StudioPreparationPage.module.css'

// 관리 레이아웃 안의 준비 중 화면(navigation.js preparationPages·brandEditPage). 업무 기능 대신 지금 쓸 수 있는 기존 기능으로 안내한다.
export default function StudioPreparationPage({ page }) {
  const edit = page.edit
  return <StudioPage eyebrow={page.eyebrow} title={page.title} description="이 화면은 아직 준비 중이에요."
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
