import { useEffect, useRef } from 'react'
import { jobCopy } from '../../app/mockJobContext'
import Button from '../common/Button'
import styles from './JobDialog.module.css'

const defaultCopy = ['입력한 자료와 선택을 확인하고 있어요.', '맥락에 맞는 결과를 준비하고 있어요.', '직접 검토할 내용을 정리하고 있어요.']

// job: { kind, label, phase, status('running'|'failed'), message } — 서버 작업 화면은 다음을 더 줄 수 있다.
//   tag(예: '모의 생성'), title, detail, note(진행 중 보조 안내, 읽기 도우미에 알림), mode(초점을 다시 옮길 상태 이름),
//   stages(처리 과정 이름 3개)·steps(읽기 도우미 문장 3개: kind의 기본 문구 대신 쓴다)
// actions: [{ label, onClick, variant, disabled }]를 주면 기본 버튼(멈추기·다시 준비·돌아가기) 대신 쓴다. onEscape: Esc 동작.
// theme: 호출 영역의 테마와 다르게 보여야 할 때만 'onboarding'|'main'|'legacy'를 지정한다(생략하면 DOM 상속).
//   온보딩·MAIN 테마 안에서는 화면 전체를 덮는 처리 화면(온보딩 단색·MAIN 그라데이션)으로 보이며, 표시만 바뀌고 작업 상태·콜백은 그대로다.
//   팔각형 애니메이션은 장식이며 실제 상태는 phase·단계 목록·문구가 알린다.
export default function JobDialog({ job, onCancel, onRetry, onDismiss, actions, onEscape, theme }) {
  const dialog = useRef(null)
  const origin = useRef(null)
  const failed = job.status === 'failed'
  const steps = job.steps ?? (jobCopy[job.kind] || defaultCopy)
  const labels = job.stages ?? (['composite', 'cutout'].includes(job.kind) ? ['원본 확인', '요청 정리', '검토 준비'] : job.kind === 'checkpoint' ? ['답변 확인', '내용 묶기', '문서 준비'] : ['이야기 확인', '방향 정리', '결과 준비'])

  useEffect(() => {
    const element = dialog.current
    if (!origin.current) origin.current = document.activeElement
    if (!element.open) element.showModal()
    return () => {
      if (element.open) element.close()
      // 작업 종료 후 원래 버튼(없으면 본문 제목)으로 초점을 돌린다.
      setTimeout(() => {
        // 원래 버튼이 그 사이 비활성이 됐으면(진행 중에 대화상자만 닫은 경우 등) 초점을 잃지 않도록 본문 제목으로 옮긴다.
        const target = origin.current?.isConnected && !origin.current.disabled ? origin.current : document.querySelector('#main-content h1')
        target?.focus?.({ preventScroll: true })
      }, 0)
    }
  }, [])

  useEffect(() => {
    dialog.current?.querySelector('button:not(:disabled)')?.focus({ preventScroll: true })
  }, [failed, job.mode])

  const buttons = actions ?? (failed
    ? [{ label: '다시 준비해볼게요', onClick: onRetry }, { label: '돌아가기', variant: 'quiet', onClick: onDismiss }]
    : [{ label: '잠깐 멈추기', variant: 'quiet', onClick: onCancel }])

  return <dialog ref={dialog} className={styles.dialog} data-state={failed ? 'error' : 'working'} aria-labelledby="job-title" aria-describedby="job-detail" data-depth-theme={theme}
    onCancel={(event) => { event.preventDefault(); if (onEscape) onEscape(); else if (failed) onDismiss(); else onCancel() }}>
    <div className={styles.motion} data-animated={!failed && job.phase < labels.length} aria-hidden="true">
      <svg viewBox="0 0 128 128" focusable="false">
        <polygon className={styles.ring} points="28,8 100,8 120,28 120,100 100,120 28,120 8,100 8,28" />
        <polygon className={styles.ring} points="38,26 90,26 102,38 102,90 90,102 38,102 26,90 26,38" />
        <polygon className={styles.ring} points="48,44 80,44 84,48 84,80 80,84 48,84 44,80 44,48" />
      </svg>
      {failed && <span className={styles.errorMark}>!</span>}
    </div>
    <div className={styles.copy}>
      <h2 id="job-title">{job.title ?? (failed ? '잠시 멈췄어요. 다시 준비해 볼까요?' : '조금만 기다려주세요.')}</h2>
      <p id="job-detail">{job.detail ?? (failed ? job.message : '지금 검토할 내용을 정리하고 있어요.')}</p>
    </div>
    {!failed && <ol className={styles.stages} aria-label="현재 처리 과정">
      {labels.map((label, i) => <li key={label} data-state={i < job.phase ? 'done' : i === job.phase ? 'active' : 'waiting'}>
        <span className={styles.index} aria-hidden="true">{i + 1}</span><span>{label}</span>
      </li>)}
    </ol>}
    <div className={styles.meta}>
      <p className={styles.label}>{job.label} · {job.tag ?? '모의 정리'}</p>
      {job.note && <p className={styles.note} role="status">{job.note}</p>}
      <p className="sr-only" aria-live="polite">{failed ? '' : steps[job.phase]}</p>
    </div>
    <div className={styles.actions}>
      {buttons.map(({ label, onClick, variant, disabled }) => <Button key={label} variant={variant} disabled={disabled} onClick={onClick}>{label}</Button>)}
    </div>
  </dialog>
}
