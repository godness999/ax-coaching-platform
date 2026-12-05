import { Link } from 'react-router-dom'
import { workProjectPath } from '../../app/navigation'
import { findProduct } from '../../app/onboardingModel'
import { useOnboarding } from '../../app/onboardingState'
import { draftStatusLabel, formatSavedAt } from '../../app/workDraftModel'
import WorkIcon from './WorkIcons'
import styles from './WorkDraftList.module.css'

// v28 MAIN 작업 행(원본 main-v25.js mxProjectRow의 .mx-record): 유형 · 상태 → 제목 → 마지막 저장 시각.
const arrow = <svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M5 12h14m-5-5 5 5-5 5" /></svg>
const preparationSteps = ['상품 선택', '작업 이름', '대상과 상황', '소개 구성']

export default function WorkDraftList({ works }) {
  const { data } = useOnboarding()
  return <ul className={styles.list}>
    {works.map((work) => {
      const product = work.productAvailable ? findProduct(data, work.productId) : null
      const productName = product ? product.name.trim() || '이름 없는 상품' : work.productId ? '상품 기록 없음' : '연결 상품 없음'
      return <li key={work.id}>
        <Link className={styles.row} to={workProjectPath(work.id)}>
          <span className={styles.typeIcon}><WorkIcon kind={work.workType} /></span>
          <span className={styles.copy}>
            <small>{work.type} · <span className={styles.status} data-status={work.status}>{draftStatusLabel[work.status]}</span></small>
            <strong>{work.title.trim() || '이름 없는 작업'}</strong>
            <small>{productName} · {preparationSteps[work.step]} 단계 저장</small>
            <small>{formatSavedAt(work.updatedAt)} 저장</small>
          </span>
          {arrow}
        </Link>
      </li>
    })}
  </ul>
}
