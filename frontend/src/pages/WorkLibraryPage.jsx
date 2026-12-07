import { workNewPath } from '../app/navigation'
import { useWorkQuery } from '../app/workDraftState'
import { ActionLink, StudioPage } from '../components/studio/StudioParts'
import WorkDraftList from '../components/work/WorkDraftList'
import WorkStorageAlert from '../components/work/WorkStorageAlert'
import styles from './WorkPage.module.css'

// /work/library — 원본 mxWork를 재사용하는 '모든 작업'. 원본은 최근 네 개만 보이지만 제품은 /work에 최근 몇 개만 보여 주므로 나머지 작업도 여기서 모두 다시 연다.
export default function WorkLibraryPage() {
  const { value: drafts, loading, error, retry } = useWorkQuery()
  return <StudioPage className={styles.page} title="모든 작업" description="저장한 자료를 이어서 만들어요."
    actions={<><ActionLink to="/work" kind="quiet">제작으로</ActionLink><ActionLink to={workNewPath} kind="primary">새 작업</ActionLink></>}>
    <section className={styles.record} aria-labelledby="work-library-title">
      <header className={styles.recordHeading}>
        <h2 id="work-library-title">저장한 작업</h2>
        {drafts && !error && <span>{drafts.length}개</span>}
      </header>
      {loading
        ? <p className={styles.loading} role="status">저장한 작업을 불러오고 있어요.</p>
        : error
        ? <WorkStorageAlert error={error} retry={retry} />
        : drafts.length
          ? <WorkDraftList works={drafts} />
          : <div className={styles.empty}>
            <h3>아직 만든 작업이 없어요.</h3>
            <p>새 작업을 시작하면 서버에 저장돼요.</p>
          </div>}
    </section>
  </StudioPage>
}
