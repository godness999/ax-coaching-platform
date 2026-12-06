import { Link, useLocation, useSearchParams } from 'react-router-dom'
import { customerSalesPath, salesChannels } from '../../app/salesChannels'
import { seoulToday } from '../../app/studioModel'
import { DesignIcon } from '../../components/studio/StudioIcons'
import { ActionLink, Panel, PendingAction, Pill, StudioPage } from '../../components/studio/StudioParts'
import s from '../../components/studio/studio.module.css'
import styles from './SalesPage.module.css'

const salesPath = '/growth/sales'
const salesTabs = [
  { name: '전체', path: salesPath },
  ...salesChannels.map(({ name }) => ({ name, path: salesPath + '?tab=' + encodeURIComponent(name) })),
  { name: '고객 반응', path: customerSalesPath },
]

function SalesTabs({ selected }) {
  return <nav className={s.segmented} aria-label="판매 채널">
    {salesTabs.map(({ name, path }) => <Link key={name} to={path} replace aria-current={selected === name ? 'page' : undefined}>{name}</Link>)}
  </nav>
}

export function SalesChartEmpty({ period, unit = '원', children }) {
  return <div className={styles.chart} role="group" aria-label="기간별 주문 차트">
    <div className={styles.chartMeta}><span>{period}</span><span>단위 · {unit}</span></div>
    <div className={styles.plot}>
      <div className={styles.chartMessage}><DesignIcon kind="sales" /><p>판매 기록을 불러올 수 없어요.</p></div>
    </div>
    {children}
  </div>
}

function CustomerView() {
  return <StudioPage eyebrow="고객 반응" title="작품을 만난 사람들의 말을 살펴봐요."
    description="고객의 반응과 문의에서 다음 안내에 보탤 내용을 찾습니다."
    actions={<ActionLink to={salesPath} kind="quiet" replace>판매 기록으로</ActionLink>}>
    <SalesTabs selected="고객 반응" />
    <div className={styles.twoColumns + ' ' + styles.customerLayout}>
      <Panel title="작품을 만난 뒤의 이야기" titleId="customer-reviews" action={<Pill>미연동</Pill>}>
        <div className={styles.recordHead}><span>판매 채널</span><span>고객 원문</span></div>
        <div className={styles.recordEmpty}><DesignIcon kind="customer" /><p>고객 반응 조회가 연결되면 채널과 원문을 확인할 수 있어요.</p></div>
      </Panel>
      <Panel title="답변을 기다리는 문의" titleId="customer-inquiries" action={<Pill>미연동</Pill>}>
        <div className={styles.quote}><p>판매 채널의 상품 문의를 확인할 수 있도록 준비 중이에요.</p></div>
        <PendingAction noteId="customer-reply-note" note="문의 조회와 답변 전송은 아직 준비 중이에요.">답변 준비하기</PendingAction>
      </Panel>
    </div>
  </StudioPage>
}

export default function SalesPage() {
  const [params] = useSearchParams()
  const requested = params.get('tab')
  if (requested === 'customer' || requested === '고객 반응') return <CustomerView />
  const selected = salesChannels.some(({ name }) => name === requested) ? requested : '전체'
  const [year, month] = seoulToday().split('-').map(Number)
  const currentMonth = year + '년 ' + month + '월'
  const channelLink = <ActionLink to="/settings/channels" state={{ salesTab: selected }} kind="quiet">판매 채널 연결</ActionLink>

  return <StudioPage title="판매 기록에서 다음 작업을 살펴봐요."
    description={currentMonth + ' · 판매와 주문, 고객의 말을 살펴보는 곳이에요.'}
    actions={<ActionLink to="/growth/report">판매 기록 확인</ActionLink>}>
    <div className={styles.sales}>
      <dl className={styles.metrics} aria-label="판매 지표">
        {['판매한 작품', '판매 금액', '출고 대기'].map((label) => <div key={label}>
          <dt>{label}</dt><dd><span aria-hidden="true">—</span><small>미연동</small></dd>
        </div>)}
      </dl>
      <div className={styles.twoColumns}>
        <Panel className={styles.salesDetail} title="작품이 전해진 흐름" titleId="sales-trend" action={<Pill>미연동</Pill>}>
          <SalesChartEmpty period={currentMonth}>{channelLink}</SalesChartEmpty>
        </Panel>
        <Panel className={styles.salesDetail} title="다음 소개에 보탤 이야기" titleId="sales-customer" action={<DesignIcon className={styles.icon} kind="customer" />}>
          <span className={s.eyebrow}>고객의 말</span>
          <div className={styles.quote}><p>고객의 반응이 모이면 이곳에서 살펴볼 수 있어요.</p></div>
          <p className={styles.note}>답변 대기 문의 · 미연동</p>
          <ActionLink to={customerSalesPath} kind="quiet">고객 반응 살펴보기</ActionLink>
        </Panel>
      </div>
      <Panel title="주문 및 출고 관리" titleId="sales-orders" action={<Pill>미연동</Pill>}>
        <SalesTabs selected={selected} />
        <div className={styles.orderHead}><span>채널</span><span>주문 정보</span><span>출고 상태</span></div>
        <p className={styles.note}>{selected === '전체' ? '판매 채널' : selected} 주문을 조회할 수 있도록 준비 중이에요.</p>
      </Panel>
    </div>
  </StudioPage>
}

export function ChannelsPage() {
  const location = useLocation()
  const sales = salesTabs.find(({ name }) => name === location.state?.salesTab)

  return <StudioPage eyebrow="채널 연결" title="판매 채널을 연결해요." description="주문과 고객의 반응을 가져올 채널을 확인합니다."
    actions={<ActionLink to="/workshop" kind="quiet">공방으로</ActionLink>}>
    <div className={styles.channels}>
      {salesChannels.map(({ name, records, icon }, index) => <Panel key={name} as="article" className={styles.channel}
        title={name} titleId={'channel-' + index} action={<Pill>미연동</Pill>}>
        <div className={styles.channelIcon}><DesignIcon kind={icon} /></div>
        <dl><div><dt>수집하는 자료</dt><dd>{records}</dd></div><div><dt>연결 상태</dt><dd>연결 기능 준비 중</dd></div></dl>
        <details className={styles.channelHelp}><summary>연결 방법 확인</summary>
          <p>채널 인증과 자료 수집은 아직 준비 중이에요. 연결할 수 있게 되면 이곳에서 방법을 안내해 드릴게요.</p>
        </details>
      </Panel>)}
    </div>
    <div className={styles.channelFoot}>
      <ActionLink to={sales?.path || '/workshop'} kind="quiet">{sales ? '판매 기록으로 돌아가기' : '공방으로 돌아가기'}</ActionLink>
    </div>
  </StudioPage>
}
