import { Link } from 'react-router-dom'
import { workProjectPath } from '../../app/navigation'
import { draftStatusLabel, formatSavedAt } from '../../app/workDraftModel'
import styles from './WorkDraftList.module.css'

// v28 MAIN 작업 행(원본 main-v25.js mxProjectRow의 .mx-record): 유형 · 상태 → 제목 → 마지막 저장 시각.
// 원본의 '브랜드 v{n}' 자리에는 확정 버전이 없는 초안이라 저장된 시각을 둔다. 보여 주는 값은 서버 목록이 주는 값뿐이다.
const arrow = <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M5 12h14m-5-5 5 5-5 5" /></svg>

export default function WorkDraftList({ works }) {
  return <ul className={styles.list}>
    {works.map((work) => <li key={work.id}>
      <Link className={styles.row} to={workProjectPath(work.id)}>
        <span className={styles.copy}>
          <small className={styles.meta}>{work.type} · <span className={styles.status} data-status={work.status}>{draftStatusLabel[work.status]}</span></small>
          <strong>{work.title.trim() || '이름 없는 작업'}</strong>
          <small>{formatSavedAt(work.updatedAt)} 저장</small>
        </span>
        {arrow}
      </Link>
    </li>)}
  </ul>
}
