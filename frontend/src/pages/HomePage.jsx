import { Link } from 'react-router-dom'
import { primaryProduct, productBasicReady, productPhoto } from '../app/onboardingModel'
import { useOnboarding } from '../app/onboardingState'
import { useServerPhoto } from '../app/serverPhoto'
import { workLibraryPath, workNewPath, workProjectPath, workshopPath } from '../app/navigation'
import { brandStatus, workshopProfile } from '../app/studioModel'
import { draftStatusLabel, formatSavedAt } from '../app/workDraftModel'
import { useWorkQuery } from '../app/workDraftState'
import Button from '../components/common/Button'
import LinkButton from '../components/common/LinkButton'
import { StudioPage } from '../components/studio/StudioParts'
import WorkIcon from '../components/work/WorkIcons'
import styles from './HomePage.module.css'

// v28 MAIN 홈(원본 main-v25.js mxHome): 이어갈 작업·대표 사진, 지금 할 일, 작업·발행·판매 요약.
// 읽기 전용이다. 화면을 열거나 옮겨 다니는 것만으로는 저장·AI 작업 접수·문서 준비를 하지 않는다.
// 읽는 자료는 문답 서버 자료(useOnboarding)와 제작 작업 목록(D-WK-01, useWorkQuery) 하나뿐이며, 작업마다 문서(EP-WR-13)를 조회하지 않는다.
// 발행·판매는 연결된 자료가 없어서 0건이 아니라 '준비 중'으로 표시한다(사실인 0과 미연동을 구별).
const arrow = <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M5 12h14m-5-5 5 5-5 5" /></svg>
const check = <svg viewBox="0 0 20 20" aria-hidden="true" focusable="false"><path d="m5 10 3 3 7-7" /></svg>
const cameraPath = 'M4 9h7l3-4h7l3 4h6v20H4z M23 19a6 6 0 1 1-12 0 6 6 0 0 1 12 0'

// 최근 수정 시각(updatedAt)이 가장 늦은 작업. 같으면 서버 목록 순서(생성 역순)에서 앞선 것.
function latestWork(works) {
  return works.reduce((best, work) => (best === null || Date.parse(work.updatedAt) > Date.parse(best.updatedAt) ? work : best), null)
}

// 대표 사진: 이어갈 작업과 연결된 사용 가능한 상품의 사진 → 대표 상품 → 사진이 있는 다른 상품 순. 없으면 null(사진 없는 표면).
function featuredMedia(data, work) {
  const items = data.stages.products.items
  const linked = work?.productId && work.productAvailable ? items.find(({ id }) => id === work.productId) : null
  const primary = primaryProduct(data)
  for (const product of [linked, primary, ...items]) {
    const image = productPhoto(product)
    if (image) return { product, image }
  }
  return { product: linked || primary || null, image: null }
}

function Feature({ work, works, data }) {
  const { loading, error, retry } = works
  const { product, image } = featuredMedia(data, work)
  const photo = useServerPhoto(image)
  const productName = product?.name.trim() || ''
  const ready = !loading && !error
  const title = loading ? '저장한 작업을 불러오고 있어요.' : error ? '저장한 작업을 불러오지 못했어요.'
    : work ? work.title.trim() || '이름 없는 작업' : '작품을 소개할 첫 자료를 만들어 볼까요?'
  return <section className={styles.feature} aria-labelledby="home-feature-title">
    {photo.url && <img src={photo.url} alt={(productName || '대표 상품') + ' 사진'} />}
    <div className={styles.shade} aria-hidden="true" />
    <div className={styles.featureTop}>
      <span className={styles.tag}>{work ? draftStatusLabel[work.status] : ready ? '첫 작업' : '작업'}</span>
      {photo.url
        ? <span>등록한 상품 사진{productName && ' · ' + productName}</span>
        : <span role={photo.status === 'loading' ? 'status' : undefined}>
          {image ? photo.status === 'loading' ? '사진을 불러오고 있어요.' : '사진을 불러오지 못했어요.' : '등록한 상품 사진 없음'}
        </span>}
    </div>
    {!photo.url && <svg className={styles.placeholder} viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false"><path d={cameraPath} /></svg>}
    <div className={styles.featureCopy}>
      <span>{work ? work.type : '브랜드로 시작하는 제작'}</span>
      <h2 id="home-feature-title" role={loading ? 'status' : undefined}>{title}</h2>
      <p>{work ? formatSavedAt(work.updatedAt) + ' 저장 · 정리한 브랜드와 상품 정보로 이어가요.' : ready ? '사진과 이야기로 작품을 전할 준비를 해요.' : error?.message}</p>
      <div className={styles.featureActions}>
        {ready && (work
          ? <LinkButton to={workProjectPath(work.id)} variant="primary">작업 이어하기</LinkButton>
          : <LinkButton to={workNewPath} variant="primary">새 작업 만들기</LinkButton>)}
        {error && <Button variant="secondary" onClick={retry}>다시 불러오기</Button>}
        {image && photo.status === 'error' && <Button variant="secondary" onClick={photo.retry}>사진 다시 불러오기</Button>}
      </div>
    </div>
  </section>
}

// 지금 할 일: 확인된 신호만 쓴다. 소개 자료의 '완료'는 문답 결과물(D-RS-01)에 확정본이 있을 때만 표시한다.
function steps(data, works) {
  const brand = brandStatus(data)
  const items = data.stages.products.items
  const product = primaryProduct(data)
  const photos = items.reduce((sum, item) => sum + (item.images?.length || 0), 0)
  const productReady = productBasicReady(product)
  const savedWorks = works.value?.length || 0
  return [
    { id: 'brand', title: '브랜드 기준', done: brand.approved === brand.total && brand.designApproved === brand.designTotal,
      copy: '브랜드 ' + brand.approved + '/' + brand.total + '영역 · 디자인 ' + brand.designApproved + '/' + brand.designTotal + '항목 확정' },
    { id: 'product', title: '상품과 사진', done: productReady && photos > 0,
      copy: !product ? '상품 정보를 아직 적지 않았어요.' : !productReady ? '상품 기본 정보를 마저 적어 주세요.'
        : photos ? '상품 ' + items.length + '개 · 사진 ' + photos + '장' : '사진은 아직 등록하지 않았어요.' },
    { id: 'material', title: '소개 자료', done: data.resultHeads.some((head) => head.resultSource !== 'BRAND_DOCUMENT'),
      copy: savedWorks ? '저장한 작업을 이어서 완성해요.' : '필요한 소개 자료를 만들 수 있어요.' },
    { id: 'publish', title: '발행 준비', unavailable: true, copy: '발행 기능은 아직 연결하지 않았어요.' },
  ]
}

const stateLabel = { done: '완료', current: '지금 할 차례', waiting: '대기', unavailable: '준비 중' }

function Flow({ data, works }) {
  const list = steps(data, works)
  const current = list.findIndex(({ done, unavailable }) => !done && !unavailable)
  return <section className={styles.flow} aria-labelledby="home-flow-title">
    <header>
      <span className={styles.eyebrow}>지금 할 일</span>
      <h2 id="home-flow-title">다음 한 걸음을 확인해요.</h2>
    </header>
    <ol>
      {list.map((step, index) => {
        const state = step.unavailable ? 'unavailable' : step.done ? 'done' : index === current ? 'current' : 'waiting'
        return <li key={step.id} data-state={state} aria-current={state === 'current' ? 'step' : undefined}>
          <span className={styles.mark} aria-hidden="true">{state === 'done' ? check : <i />}</span>
          <div>
            <strong>{step.title}<span className="sr-only"> — {stateLabel[state]}</span></strong>
            <p>{step.copy}</p>
          </div>
        </li>
      })}
    </ol>
    <Link className={styles.flowLink} to={workshopPath}><span>브랜드 기준 살펴보기</span>{arrow}</Link>
  </section>
}

function SummaryItem({ icon, label, value, description, to, status }) {
  return <Link className={styles.summaryItem} to={to}>
    <span className={styles.summaryLabel}><WorkIcon kind={icon} />{label}</span>
    <strong role={status ? 'status' : undefined}>{value}</strong>
    <small>{description}</small>
    {arrow}
  </Link>
}

export default function HomePage() {
  const { data } = useOnboarding()
  const works = useWorkQuery()
  const list = works.value || []
  const work = latestWork(list)
  const profile = workshopProfile(data)
  const count = works.loading ? '…' : works.error ? '확인 못 함' : list.length + '개'
  return <StudioPage className={styles.page} docTitle="홈" title={(profile.creator ? profile.creator + ' 작가님' : '작가님') + ', 반가워요.'}
    description={work ? '만들던 자료를 이어서 완성해 보세요.' : '브랜드와 작품을 바탕으로 첫 소개 자료를 준비해 보세요.'}>
    <div className={styles.content}>
      <div className={styles.upper}>
        <Feature work={work} works={works} data={data} />
        <Flow data={data} works={works} />
      </div>
      <section className={styles.summary} aria-label="공방 작업 현황">
        <SummaryItem icon="work" label="저장한 작업" value={count} status={works.loading}
          description={works.error ? '작업 목록을 불러오지 못했어요.' : '입력과 선택을 서버에 저장했어요.'} to={workLibraryPath} />
        <SummaryItem icon="send" label="발행 전 확인" value="준비 중" description="발행 기능을 연결하면 확인할 소식이 이곳에 나와요." to="/work/approvals" />
        <SummaryItem icon="sales" label="이번 달 판매" value="준비 중" description="판매 채널을 연결하지 않아 기록이 없어요." to="/growth/sales" />
      </section>
    </div>
  </StudioPage>
}
