import { workNewPath } from '../app/navigation'
import { sortWorkDrafts } from '../app/workDraftModel'
import { useWorkDrafts } from '../app/workDraftState'
import Card from '../components/common/Card'
import LinkButton from '../components/common/LinkButton'
import PageHeader from '../components/common/PageHeader'
import WorkDraftList from '../components/work/WorkDraftList'
import WorkStorageAlert from '../components/work/WorkStorageAlert'
import styles from './WorkPage.module.css'

// /work/library — 첨부본 studio.js의 '모든 작업'. /work에는 최근 세 작업만 보여 주므로 나머지 초안도 여기서 다시 연다.
export default function WorkLibraryPage() {
  const { store, status, blocked, source, works } = useWorkDrafts()
  const drafts = sortWorkDrafts(works)
  return <div className={styles.page}>
    <PageHeader className={styles.heading} eyebrow="MY STUDIO" title="모든 작업" description="저장한 자료를 이어서 만들어요."
      actions={<LinkButton className={styles.action} to={workNewPath} variant="primary">새 작업</LinkButton>} />
    <Card className={styles.panel} aria-label={status === 'ready' ? '저장한 작업 ' + drafts.length + '개' : '저장한 작업'}>
      {status === 'loading'
        ? <p className={styles.loading} role="status">저장한 작업을 불러오고 있어요.</p>
        : blocked
        ? <WorkStorageAlert blocked={blocked} source={source} store={store} />
        : drafts.length
          ? <WorkDraftList works={drafts} numbered={false} />
          : <div className={styles.empty}>
            <p className={styles.emptyTitle}>아직 만든 작업이 없어요.</p>
            <p>새 작업을 시작하면 이 브라우저에 시연용으로 저장돼요.</p>
          </div>}
    </Card>
  </div>
}
