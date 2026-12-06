import { useState } from 'react'
import { useSession } from '../../app/authState'
import { useOnboarding } from '../../app/onboardingState'
import { brandFriendly, designLayerNames } from '../../app/questionContent'
import { useServerRead } from '../../app/serverRead'
import { brandLayerText, brandStatus, confirmedText, workshopProfile } from '../../app/studioModel'
import { useWorkshopDesign } from '../../app/workshopDesign'
import Button from '../../components/common/Button'
import BrandExportDialog from '../../components/questions/BrandExportDialog'
import DesignSpecimen from '../../components/questions/DesignSpecimen'
import Dialog from '../../components/questions/Dialog'
import { ActionLink, Panel, PendingButton, PendingNote, Pill, StudioPage } from '../../components/studio/StudioParts'
import { WorkshopStories } from './WorkshopPage'
import styles from './WorkshopManagement.module.css'

const brandPage = '/brand/document?edit=1'
const formatTime = new Intl.DateTimeFormat('ko-KR', {
  dateStyle: 'medium', timeStyle: 'short', timeZone: 'Asia/Seoul',
})

export function BrandDocumentPage() {
  const { data } = useOnboarding()
  const status = brandStatus(data)
  const [exporting, setExporting] = useState(false)
  return <StudioPage eyebrow="BRAND SYSTEM" title="브랜드 기준 다듬기"
    description={status.document ? '저장된 브랜드 문서 ' + status.version + ' · 기준 ' + status.approved + '/' + status.total + ' 확정' : '아직 확정한 브랜드 문서가 없어요.'}
    actions={<ActionLink to="/workshop" kind="quiet">공방으로</ActionLink>}>
    <div className={styles.actions}>
      <ActionLink to="/brand/design">디자인 기준</ActionLink>
      <ActionLink to="/brand/changes">수정과 이력</ActionLink>
      <Button disabled={!status.document} onClick={() => setExporting(true)}>브랜드 문서 받기</Button>
    </div>
    <div className={styles.brandGrid}>
      {data.stages.brand.items.map((item, i) => <Panel key={item.itemKey} className={styles.config}
        title={brandFriendly[i]} titleId={item.itemKey} action={<Pill>{item.approved ? '확정' : '미확정'}</Pill>}>
        <p className={styles.copy}>{brandLayerText(data, i) || '아직 확정한 문장이 없어요.'}</p>
        <ActionLink to={'/questions/brand?item=' + i} kind="quiet" aria-label={brandFriendly[i] + ' 수정'}>문답에서 수정 ↗</ActionLink>
      </Panel>)}
    </div>
    {exporting && status.document && <BrandExportDialog head={status.document} onClose={() => setExporting(false)} />}
  </StudioPage>
}

export function WorkshopDesignPage() {
  const { data } = useOnboarding()
  const { candidates, designContext } = useWorkshopDesign(data)
  const status = brandStatus(data)
  const document = data.resultHeads.find(head => head.resultSource === 'DESIGN_SYSTEM')
  return <StudioPage eyebrow="BRAND SYSTEM" title="디자인 기준 다듬기"
    description={'디자인 기준 ' + status.designApproved + '/' + status.designTotal + ' 확정'}
    actions={<ActionLink to="/workshop" kind="quiet">공방으로</ActionLink>}>
    <div className={styles.actions}>
      <ActionLink to={brandPage}>브랜드 기준</ActionLink>
      {document && <ActionLink to="/assets/results">디자인 확정본과 내보내기</ActionLink>}
    </div>
    <div className={styles.designGrid}>
      {data.stages.design.items.map((item, i) => <Panel key={item.itemKey} className={styles.config}
        title={designLayerNames[i]} titleId={item.itemKey} action={<Pill>{item.approved ? '확정' : '미확정'}</Pill>}>
        {candidates[i] && <DesignSpecimen itemKey={item.itemKey} candidate={candidates[i]} designContext={designContext} />}
        <p className={styles.copy}>{confirmedText(item) || '아직 확정한 기준이 없어요.'}</p>
        <ActionLink to={'/questions/design?item=' + i} kind="quiet" aria-label={designLayerNames[i] + ' 수정'}>문답에서 수정 ↗</ActionLink>
      </Panel>)}
    </div>
  </StudioPage>
}

export function BrandChangesPage() {
  const { data } = useOnboarding()
  const { listResults } = useSession().api
  const { value, loading, error, retry } = useServerRead(listResults, 'BRAND_DOCUMENT')
  const [open, setOpen] = useState(null)
  const { displayName } = workshopProfile(data)
  const { document, version } = brandStatus(data)
  const versions = value?.toSorted((a, b) => b.version - a.version) ?? []
  const selected = versions.find(row => row.id === open)
  const close = () => setOpen(null)

  return <StudioPage title="수정과 이력" description="현재 브랜드 기준과 서버에 저장된 확정 버전을 살펴보세요."
    actions={<ActionLink to="/workshop" kind="quiet">공방으로</ActionLink>}>
    <div className={styles.split}>
      <Panel title={displayName} titleId="brand-current" className={styles.config}
        action={<Pill>{document ? '브랜드 ' + version : '확정본 없음'}</Pill>}>
        <WorkshopStories data={data} />
        <div className={styles.actions}><ActionLink to={brandPage} kind="primary">브랜드 기준 수정</ActionLink></div>
        <PendingNote id="change-note">고객 반응으로 제안 받기와 직접 수정 제안은 준비 중이에요.</PendingNote>
      </Panel>
      <Panel title="버전 이력" titleId="brand-history" className={styles.config}>
        <p className={styles.hint}>확정한 브랜드 문서는 해당 버전으로 보관돼요. 변경 사유와 전후 비교는 준비 중이에요.</p>
        {loading && <p role="status">확정 버전을 불러오고 있어요.</p>}
        {error && <div role="alert"><p>{error.message}</p><Button size="small" onClick={retry}>다시 불러오기</Button></div>}
        {!loading && !error && (versions.length ? <ul className={styles.history}>
          {versions.map(row => <li key={row.id}>
            <Pill>v{row.version}</Pill>
            <div><strong>{row.title}</strong><time dateTime={row.at}>{formatTime.format(new Date(row.at))}</time></div>
            <Button variant="quiet" size="small" onClick={() => setOpen(row.id)} aria-label={'v' + row.version + ' 상세 보기'}>상세</Button>
          </li>)}
        </ul> : <p>조회할 수 있는 확정 버전이 없어요.</p>)}
      </Panel>
    </div>
    {selected && <Dialog title={selected.title + ' · v' + selected.version} onClose={close} wide>
      <p className={styles.hint}>확정 시각 {formatTime.format(new Date(selected.at))}</p>
      <article className={styles.versionBody} aria-label="확정 본문">{selected.text}</article>
    </Dialog>}
  </StudioPage>
}

const metrics = ['현재 요금제', '문자 잔액', '문자 단가', '지원 상태']
const plans = [
  ['기본', '브랜드·상품 자료 정리와 직접 편집', '기본 선택'],
  ['스튜디오', '브랜드·제작·운영 자료를 한곳에서', '스튜디오 선택'],
  ['지역 지원', '이용할 수 있는 지역 지원 제도를 확인하는 영역', '지원 대상 확인'],
]
const topUps = ['1,000원', '5,000원', '10,000원']

export function BillingPage() {
  return <StudioPage title="요금제와 문자 잔액" description="이용 상태와 문자 충전 옵션을 확인할 수 있어요."
    actions={<ActionLink to="/workshop" kind="quiet">공방으로</ActionLink>}>
    <dl className={styles.metrics} aria-label="이용 상태">
      {metrics.map(label => <div key={label}><dt>{label}</dt><dd>미연동</dd></div>)}
    </dl>
    <div className={styles.plans}>
      {plans.map(([name, copy, action], i) => <Panel key={name} title={name} titleId={'billing-plan-' + i} className={styles.config}>
        <p>{copy}</p>
        <div className={styles.planAction}>
          <PendingButton noteId={'billing-note-' + i}>{action}</PendingButton>
          <PendingNote id={'billing-note-' + i}>{i === 2 ? '지원 조건과 자격 조회는 미연동이에요.' : '이용 요금과 변경 기능은 미연동이에요.'}</PendingNote>
        </div>
      </Panel>)}
    </div>
    <div className={styles.split}>
      <Panel title="문자 잔액 충전" titleId="top-up" className={styles.config}>
        <div className={styles.topUps}>
          {topUps.map(amount => <PendingButton key={amount} noteId="top-up-note">{amount}</PendingButton>)}
        </div>
        <PendingNote id="top-up-note">결제와 문자 충전은 아직 연결되지 않았어요.</PendingNote>
      </Panel>
      <Panel title="처리 이력" titleId="billing-history" className={styles.config}>
        <p>충전 처리 이력 조회는 준비 중이에요.</p>
      </Panel>
    </div>
  </StudioPage>
}
