import { Link } from 'react-router-dom'
import { workProjectPath } from '../../app/navigation'
import { draftStatusLabel, formatSavedAt } from '../../app/workDraftModel'
import styles from './WorkDraftList.module.css'

// 첨부본 studio.js의 작업 행(.st-project-row). 원본의 'v{version}' 자리에는 확정 버전이 없는 초안이라 마지막 저장 시각을 둔다.
export default function WorkDraftList({ works, numbered = true }) {
  return <ul className={styles.list}>
    {works.map((work, index) => <li key={work.id}>
      <Link className={styles.row} to={workProjectPath(work.id)}>
        {numbered && <span className={styles.index} aria-hidden="true">{String(index + 1).padStart(2, '0')}</span>}
        <span className={styles.copy}>
          <strong>{work.title.trim() || '이름 없는 작업'}</strong>
          <small>{work.type} · {formatSavedAt(work.updatedAt)} 저장</small>
        </span>
        <span className={styles.pill}>{draftStatusLabel[work.status]}</span>
        <span className={styles.arrow} aria-hidden="true">↗</span>
      </Link>
    </li>)}
  </ul>
}
