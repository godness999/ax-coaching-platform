import { Link } from 'react-router-dom'
import { findProduct, primaryProduct, productPhoto } from '../app/onboardingModel'
import { useOnboarding } from '../app/onboardingState'
import { useServerPhoto } from '../app/serverPhoto'
import { workLibraryPath, workNewPath, workProjectPath, workshopPath } from '../app/navigation'
import { draftStatusLabel, formatSavedAt, workTypes } from '../app/workDraftModel'
import { useWorkQuery } from '../app/workDraftState'
import Button from '../components/common/Button'
import LinkButton from '../components/common/LinkButton'
import { ActionLink, StudioPage } from '../components/studio/StudioParts'
import WorkDraftList from '../components/work/WorkDraftList'
import WorkIcon from '../components/work/WorkIcons'
import WorkStorageAlert from '../components/work/WorkStorageAlert'
import styles from './WorkPage.module.css'

// v28 MAIN 제작(원본 main-v25.js mxWork): 결과물 유형 → 이어갈 작업·대표 사진 → 만들던 작업.
// 서버에 저장한 제작 작업 목록(D-WK-01)과 문답 자료만 읽는다. 초안은 작가가 입력한 준비 정보라 '확정 결과물' 수에 넣지 않는다.
// 유형 카드는 새 작업 화면(`?type=`로 유형만 미리 고름)으로 보낼 뿐이며, 원본처럼 눌러서 바로 작업을 만들거나 저장하지 않는다.
const arrow = <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M5 12h14m-5-5 5 5-5 5" /></svg>
const cameraPath = 'M4 9h7l3-4h7l3 4h6v20H4z M23 19a6 6 0 1 1-12 0 6 6 0 0 1 12 0'
const photoStatus = {
  loading: '사진을 불러오고 있어요.',
  missing: '이 브라우저에서 원본 사진을 찾지 못했어요.',
  error: '상품 사진을 불러오지 못했어요.',
}
const quickNotes = {
  DETAIL_PAGE: '사진과 특징을 한곳에',
  SNS_IMAGE: '짧은 이야기로 전하는 소식',
  WEB_LAYOUT: '브랜드를 웹 화면으로',
  PRINT: '직접 만나는 자리의 안내',
}
const visibleRows = 3

function Feature({ work, product, works }) {
  const { loading, error } = works
  const image = productPhoto(product)
  const photo = useServerPhoto(image)
  const productName = product?.name.trim() || ''
  const ready = !loading && !error
  const title = loading ? '저장한 작업을 불러오고 있어요.' : error ? '저장한 작업을 불러오지 못했어요.'
    : work ? work.title.trim() || '이름 없는 작업' : '작품을 소개할 첫 자료를 만들어 볼까요?'
  return <section className={styles.feature} aria-labelledby="work-feature-title">
    {photo.url && <img src={photo.url} alt={(productName || '대표 상품') + ' 사진'} />}
    <div className={styles.shade} aria-hidden="true" />
    <div className={styles.featureTop}>
      <span className={styles.tag}>{work ? draftStatusLabel[work.status] : ready ? '첫 작업' : '작업'}</span>
      {photo.url
        ? <span>등록한 상품 사진{productName && ' · ' + productName}</span>
        : <span role={image && photo.status === 'loading' ? 'status' : undefined}>
          {!product ? '대표 상품이 아직 없어요' : image ? photoStatus[photo.status] : '등록한 상품 사진 없음'}
        </span>}
    </div>
    {!photo.url && <svg className={styles.placeholder} viewBox="0 0 34 34" fill="none" stroke="currentColor" strokeWidth="1" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false"><path d={cameraPath} /></svg>}
    <div className={styles.featureCopy}>
      <span>{work ? work.type : '브랜드로 시작하는 제작'}</span>
      <h2 id="work-feature-title" role={loading ? 'status' : undefined}>{title}</h2>
      <p>{work ? [productName, formatSavedAt(work.updatedAt) + ' 저장'].filter(Boolean).join(' · ') : ready ? '사진과 이야기로 작품을 전할 준비를 해요.' : error ? '자세한 이유는 ‘만들던 작업’ 안내에서 확인할 수 있어요.' : ''}</p>
      <div className={styles.featureActions}>
        {ready && (work
          ? <LinkButton to={workProjectPath(work.id)} variant="primary">작업 이어하기</LinkButton>
          : <LinkButton to={workNewPath} variant="primary">새 작업 시작하기</LinkButton>)}
        {error && <Button variant="secondary" onClick={works.retry}>다시 불러오기</Button>}
        {image && photo.status === 'error' && <Button variant="secondary" onClick={photo.retry}>사진 다시 불러오기</Button>}
      </div>
    </div>
  </section>
}

export default function WorkPage() {
  const { data } = useOnboarding()
  const works = useWorkQuery()
  const { value: drafts = [], loading, error, retry } = works
  const featured = drafts[0] || null
  const product = featured?.productId ? featured.productAvailable && findProduct(data, featured.productId) : primaryProduct(data)

  return <StudioPage className={styles.page} title="작품을 소개할 자료를 만들어요." docTitle="제작" description="확정한 브랜드와 상품 정보를 불러와, 필요한 형태로 이어갑니다."
    actions={<ActionLink to={workNewPath} kind="primary">새 작업 만들기</ActionLink>}>
    <div className={styles.content}>
      <ul className={styles.quick} aria-label="만들 결과물 고르기">
        {workTypes.map(({ code, label }) => <li key={code}>
          <Link className={styles.quickItem} to={workNewPath + '?type=' + code}>
            <strong><WorkIcon kind={code} />{label}</strong>
            <span>{quickNotes[code]}</span>
            {arrow}
          </Link>
        </li>)}
      </ul>

      <div className={styles.upper}>
        <Feature work={featured} product={product || null} works={works} />

        <section className={styles.record} aria-labelledby="work-record-title">
          <header className={styles.recordHeading}>
            <h2 id="work-record-title">만들던 작업</h2>
            {!loading && !error && <span>{drafts.length}개</span>}
          </header>
          {loading
            ? <p className={styles.loading} role="status">저장한 작업을 불러오고 있어요.</p>
            : error
            ? <WorkStorageAlert error={error} retry={retry} />
            : drafts.length
              ? <WorkDraftList works={drafts.slice(0, visibleRows)} />
              : <div className={styles.empty}>
                <h3>첫 작업을 시작해 보세요.</h3>
                <p>위에서 필요한 자료를 고르면 브랜드 기준을 불러옵니다.</p>
              </div>}
          <footer className={styles.recordFoot}>
            {!loading && !error && drafts.length > 0 && <Link className={styles.footLink} to={workLibraryPath}><span>전체 {drafts.length}개 작업</span>{arrow}</Link>}
            <Link className={styles.footLink} to="/work/exports"><span>확정한 결과물</span>{arrow}</Link>
            <Link className={styles.footLink} to="/assets/products" state={{ returnTo: '/work' }}><span>상품과 사진</span>{arrow}</Link>
            <Link className={styles.footLink} to={workshopPath}><span>브랜드 기준</span>{arrow}</Link>
          </footer>
        </section>
      </div>
    </div>
  </StudioPage>
}
