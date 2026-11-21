import { Link, useSearchParams } from 'react-router-dom'
import { DesignIcon } from '../../components/studio/StudioIcons'
import { ActionLink, BasePage, Panel, PendingAction, PendingButton, PendingNote, Pill, StudioPage } from '../../components/studio/StudioParts'
import { cx } from '../../components/studio/cx'
import s from '../../components/studio/studio.module.css'
import styles from './SalesPage.module.css'

// 첨부본 salesView(studio.js 최종): 채널 탭 + 연결한 채널의 기록. 판매 채널 연결·주문 수집이 아직 없어 모든 채널은 '연결 전'이다.
// 예시 주문·매출·리뷰는 보여주지 않는다. 탭은 ?tab= 으로 주소에 남겨 새로고침·직접 접근에서도 유지한다.
const salesTabs = ['통합', '쿠팡', '스마트스토어', '인스타그램', '고객 반응']

function SalesTabs({ selected }) {
  return <nav className={s.segmented} aria-label="판매 채널">
    {salesTabs.map((name) => <Link key={name} to={name === '통합' ? '/growth/sales' : '/growth/sales?tab=' + encodeURIComponent(name)} replace
      aria-current={selected === name ? 'page' : undefined}>{name === '통합' ? '전체' : name}</Link>)}
  </nav>
}

function CustomerView() {
  const aiNote = 'customer-ai-note'
  const inquiryNote = 'customer-inquiry-note'
  const reviewNote = 'customer-review-note'
  return <StudioPage eyebrow="CUSTOMER VOICE" title="고객의 말" description="숫자로 놓친 이야기를, 고객의 문장에서 찾아요." docTitle="고객의 말"
    actions={<ActionLink to="/growth/sales" kind="quiet" replace>판매 기록</ActionLink>}>
    <SalesTabs selected="고객 반응" />
    <div className={styles.customerLayout}>
      <Panel className={styles.feature} title="고객 원문" titleId="customer-feature-title" action={<Pill>0건</Pill>}>
        <span className={styles.quotation} aria-hidden="true">“</span>
        <p className={styles.featureQuote}>아직 수집된 고객의 말이 없어요.</p>
        <span className={s.caption}>연결·수집한 채널의 원문을 표시해요.</span>
        <div className={styles.featureActions}>
          <PendingButton noteId={aiNote}>리뷰 의미 정리</PendingButton>
          <PendingButton kind="quiet" noteId={aiNote}>다음 콘텐츠 소재 찾기</PendingButton>
          <PendingNote id={aiNote} className={styles.actionNote}>리뷰 의미 정리·소재 찾기(AI)는 아직 준비 중이에요.</PendingNote>
        </div>
      </Panel>
      <Panel className={styles.inquiries} title="답변을 기다리는 질문" titleId="customer-inquiry-title" action={<strong aria-label="답변을 기다리는 질문 0개">0</strong>}>
        <p className={s.caption}>지금은 답변할 문의가 없어요.</p>
        <div className={s.panelFooter}>
          <PendingButton kind="quiet" noteId={inquiryNote}>안내 보완 검토</PendingButton>
          <PendingNote id={inquiryNote}>안내 보완 검토는 아직 준비 중이에요.</PendingNote>
        </div>
      </Panel>
    </div>
    <details className={cx(s.panel, styles.details)}>
      <summary>리뷰 원문 추가 <span>가진 리뷰를 붙여넣을 수 있어요.</span></summary>
      <div>
        <label className={styles.field} htmlFor="review-paste">리뷰 원문</label>
        <textarea id="review-paste" className={styles.textarea} disabled aria-describedby={reviewNote} placeholder="한 줄에 한 개씩 적어주세요." />
        <PendingButton noteId={reviewNote}>원문 저장</PendingButton>
        <PendingNote id={reviewNote}>리뷰 원문 저장은 아직 준비 중이에요.</PendingNote>
      </div>
    </details>
  </StudioPage>
}

export default function SalesPage() {
  const [params] = useSearchParams()
  const requested = params.get('tab')
  const channel = salesTabs.includes(requested) ? requested : '통합'
  if (channel === '고객 반응') return <CustomerView />
  const noteId = 'sales-pending-note'
  return <StudioPage eyebrow="SALES & CUSTOMERS" title="판매" description="연결한 채널의 기록을 한눈에 살펴봐요.">
    <Panel title="판매 기록 연결" titleId="sales-connect-title" action={<SalesTabs selected={channel} />} className={styles.connectPanel}>
      <div className={styles.connectEmpty}>
        <DesignIcon kind="sales" />
        <h3>{channel === '통합' ? '아직 판매 채널을 연결하지 않았어요.' : channel + ' 연결이 필요해요.'}</h3>
        <p>주문과 고객 반응을 불러와 다음 작업의 근거로 사용해요.</p>
        <ActionLink to="/settings/channels" kind="primary" aria-describedby={noteId}>채널 연결하기</ActionLink>
        <p id={noteId} className={s.inlineNote}>채널 연결 화면에서 연결 상태를 확인할 수 있어요. 실제 채널 연결·주문 수집은 아직 하지 않아요.</p>
      </div>
    </Panel>
  </StudioPage>
}

// 첨부본 channelsView(views.js page(), studio.js가 바꾸지 않음): 가운데 머리말 + 채널 카드(.record-card) + '연결 후 원작업으로' 카드.
// 채널 연결·원작업 복귀는 아직 없어 원본 위치에 비활성 버튼과 바로 아래 이유를 둔다.
export function ChannelsPage() {
  const channels = [
    ['쿠팡', '상품별 판매·주문·문의 흐름을 확인해요.'],
    ['스마트스토어', '상품별 판매·주문·문의 흐름을 확인해요.'],
    ['인스타그램', '게시물 도달·반응과 댓글을 함께 확인해요.'],
  ]
  return <BasePage title="채널 연결" description="채널을 연결하면 주문·반응·문의를 같은 작업 흐름에서 확인할 수 있어요.">
    <div className={s.recordGrid}>
      {channels.map(([name, description], i) => <article key={name} className={s.recordCard} aria-labelledby={'channel-' + i}>
        <div className={s.statusLine}><span className={s.badge}>연결 전</span></div>
        <h2 id={'channel-' + i}>{name}</h2>
        <p>{description}</p>
        <PendingAction kind="primary" noteId={'channel-pending-' + i} note="채널 연결(인증·키 등록)은 아직 준비 중이에요.">연결 방법·혜택</PendingAction>
      </article>)}
    </div>
    <section className={s.card} aria-labelledby="channel-return-title">
      <div className={s.cardHeader}><h2 id="channel-return-title">연결 후 원작업으로</h2></div>
      <p>연결을 위해 이동한 작업의 입력과 선택을 유지해요.</p>
      <PendingAction noteId="channel-return-note" note="채널 연결을 시작한 작업이 없어 돌아갈 곳이 없어요.">원작업으로 돌아가기</PendingAction>
    </section>
  </BasePage>
}
