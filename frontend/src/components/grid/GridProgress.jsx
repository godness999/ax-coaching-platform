import { Link } from 'react-router-dom'
import { GridSlot } from './GridCanvas'
import styles from './Grid.module.css'

// 원본 문답 진행(.wf-progress): 다섯 과정의 점과 한 줄 선. hover·focus-within(터치는 항상)에서 선이 열리고 번호와 현재 위치 글이 나타난다.
// items: [{ key, label, to, onClick, current }] — label은 '1번째 과정: 작가 소개' 같은 접근 가능한 이름.
//   to(라우터 링크)·onClick이 없으면 누를 수 없는 표시로 둔다. 이동 가능 여부·가드는 호출 화면이 정한다.
// meta: { title, position } — 현재 과정 아래에 '작가 소개  질문 1 / 5'처럼 보인다(원본 .question-topline-label).
export function QuestionProgress({ items, meta, label = '브랜드 준비 과정' }) {
  return <GridSlot role="progress" as="nav" aria-label={label} className={styles.progress} data-progress-mode="hover-reveal">
    {items.map((item, index) => {
      const content = <span className={styles.stageIndex} aria-hidden="true">{index + 1}</span>
      const common = { className: styles.stage, 'data-grid-part': 'stage', 'aria-label': item.label, title: item.title, 'aria-current': item.current ? 'step' : undefined }
      return <div key={item.key ?? index} className={styles.stageGroup} style={{ '--wf-stage-order': index }}>
        {item.to
          ? <Link to={item.to} onClick={item.onClick} {...common}>{content}</Link>
          : item.onClick
            ? <button type="button" onClick={item.onClick} {...common}>{content}</button>
            : <span role="img" {...common}>{content}</span>}
        <div className={styles.stageMeta} data-grid-part="stage-meta">
          {item.current && meta && <span className={styles.metaLabel}><span>{meta.title}</span>{meta.position && <small>{meta.position}</small>}</span>}
        </div>
      </div>
    })}
  </GridSlot>
}

// 원본 작업 진행(.mx-task-progress-track): 단계 수만큼 틈이 있는 선, 현재 단계 점 10px, 아래 줄에 '이름 · n / N'.
// 원본은 점이 단계 이동 버튼이지만, 이 프로젝트는 단계 검증·저장을 거치지 않는 이동을 만들지 않는다.
// onSelect를 넘긴 경우에만 버튼으로 만들고, 없으면 표시만 한다(키보드로도 정보를 볼 수 있게 트랙 하나만 초점을 받는다).
export function TaskProgress({ name, step = 0, total = 1, onSelect }) {
  const count = Math.max(1, Number(total) || 1)
  const current = Math.min(Math.max(0, step), count - 1)
  const cuts = Array.from({ length: count }, (_, index) => {
    const x = ((index + 0.5) / count) * 100
    return `#000 calc(${x}% - var(--mx-cut)),transparent calc(${x}% - var(--mx-cut)),transparent calc(${x}% + var(--mx-cut)),#000 calc(${x}% + var(--mx-cut))`
  })
  const summary = `${name} · ${current + 1} / ${count}`
  const interactive = typeof onSelect === 'function'
  return <GridSlot role="progress" as="nav" aria-label={name + ' 단계'} className={styles.taskProgress}>
    <div className={styles.track} style={{ '--mx-stage-count': count, '--mx-mask': `linear-gradient(to right,${cuts.join(',')})` }}
      tabIndex={interactive ? undefined : 0} role={interactive ? undefined : 'img'} aria-label={interactive ? undefined : summary}>
      {Array.from({ length: count }, (_, index) => interactive
        ? <button key={index} type="button" className={styles.trackStep} data-grid-part="stage" aria-current={index === current ? 'step' : undefined}
          aria-label={`${name} ${index + 1}단계로 이동`} onClick={() => onSelect(index)}><span>{index + 1}</span></button>
        : <span key={index} className={styles.trackStep} data-grid-part="stage" data-current={index === current ? '' : undefined}><span>{index + 1}</span></span>)}
      <div className={styles.trackLabel} data-grid-part="track-label" aria-hidden={interactive ? undefined : 'true'}>{summary}</div>
    </div>
  </GridSlot>
}
