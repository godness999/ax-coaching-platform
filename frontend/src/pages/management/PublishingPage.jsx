import { useOnboarding } from '../../app/onboardingState'
import { primaryProduct, productPhoto } from '../../app/onboardingModel'
import { useServerPhoto } from '../../app/serverPhoto'
import PublishCalendar from '../../components/studio/PublishCalendar'
import { DesignIcon } from '../../components/studio/StudioIcons'
import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import styles from './PublishingPage.module.css'

export function PublishPreviewPhoto() {
  const { data } = useOnboarding()
  const primary = primaryProduct(data)
  const product = productPhoto(primary) ? primary : data.stages.products.items.find((item) => productPhoto(item))
  const photo = useServerPhoto(productPhoto(product))
  const photoNote = {
    loading: '등록 상품 사진을 불러오고 있어요.',
    error: '등록 상품 사진을 불러오지 못했어요.',
    none: '등록 상품 사진이 없어요.',
  }

  return <figure className={styles.photo}>
    {photo.url
      ? <img src={photo.url} alt={product.name ? product.name + ' 상품 사진' : '등록한 상품 사진'} />
      : <div className={styles.photoEmpty}><DesignIcon kind="photo" /><span>{photoNote[photo.status]}</span>
        {photo.status === 'error' && <button className={styles.retry} type="button" onClick={photo.retry}>다시 불러오기</button>}</div>}
    {photo.url && <figcaption>견본 · 등록 상품 사진</figcaption>}
  </figure>
}

function TextMessages() {
  return <StudioPage eyebrow="발행" title="단골에게 전하는 소식" description="문자 내용과 수신 대상을 살펴보고 발송을 준비하는 곳이에요."
    actions={<><ActionLink to="/work/publishing" kind="quiet">발행 일정으로</ActionLink>
      <ActionLink to="/work/messages/new?medium=sms" kind="primary">문자 만들기 안내</ActionLink></>}>
    <div className={styles.layout}>
      <Panel title="문자 내용과 대상" titleId="sms-content">
        <div className={styles.smsPreview}><DesignIcon kind="customer" /><h3>문자 미리보기</h3><p>문자 내용을 불러올 수 있도록 준비 중이에요.</p></div>
        <dl className={styles.smsFields}>
          <div><dt>수신 대상</dt><dd>명단 미연동</dd></div>
          <div><dt>수신 동의</dt><dd>수신에 동의한 고객에게만 문자를 보낼 수 있어요.</dd></div>
        </dl>
      </Panel>
      <div className={styles.smsSide}>
        <Panel title="고객 명단" titleId="sms-contacts" action={<Pill>미연동</Pill>}><p>고객 명단 조회는 아직 준비 중이에요.</p></Panel>
        <Panel title="발송 예약" titleId="sms-schedule" action={<Pill>준비 중</Pill>}><p>예약 일시를 확인할 수 있는 발송 기록이 연결되지 않았어요.</p></Panel>
        <Panel title="발송 비용" titleId="sms-fee" action={<Pill>미연동</Pill>}><p>발송 요금과 예상 비용은 아직 확인할 수 없어요.</p></Panel>
      </div>
    </div>
  </StudioPage>
}

export default function PublishingPage({ sms = false }) {
  if (sms) return <TextMessages />

  return <StudioPage title="준비한 소식을 확인하고 전해요." description="내용과 일정을 먼저 살펴보고, 작가님이 확인한 뒤에 발행합니다."
    actions={<ActionLink to="/work/messages/new">새 소식</ActionLink>}>
    <div className={styles.layout}>
      <Panel className={styles.calendarPanel} title="발행 일정" titleId="publishing-calendar"
        action={<ActionLink to="/work/messages/new?schedule=1" kind="quiet">일정 추가 안내</ActionLink>}>
        <PublishCalendar />
      </Panel>
      <Panel className={styles.next} title="다음 소식" titleId="publishing-next" action={<Pill>미연동</Pill>}>
        <div className={styles.media}><PublishPreviewPhoto /><span className={styles.medium}>인스타그램</span></div>
        <h3>새 작품의 이야기를 전해 볼까요?</h3>
        <p>브랜드의 말투로 소개 문구를 준비하는 과정을 살펴보세요.</p>
        <ActionLink to="/work/messages/new" kind="primary" className={styles.compose}>소식 만들기 안내<span aria-hidden="true">→</span></ActionLink>
        <div className={styles.actions}>
          <ActionLink to="/work/approvals" kind="quiet">승인함 보기</ActionLink>
          <ActionLink to="/work/messages" kind="quiet">단골 문자 관리</ActionLink>
        </div>
      </Panel>
    </div>
  </StudioPage>
}
