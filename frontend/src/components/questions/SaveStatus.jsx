import { useExternal } from '../../app/onboardingState'
import Button from '../common/Button'
import styles from './SaveStatus.module.css'

const empty = '(비어 있음)'

function show(format, field, value) {
  const text = format ? format(field, value) : value
  return text === null || text === undefined || text === '' ? empty : String(text)
}

function Compare({ fields, rows }) {
  return <dl className={styles.compare}>
    {rows.map(([field, latest, mine]) => <div key={field}>
      <dt>{fields[field]?.label ?? field}</dt>
      <dd>
        <span>{latest}</span>
        <span>{mine}</span>
      </dd>
    </div>)}
  </dl>
}

// 자원 하나의 서버 저장 상태. 저장 중·대기·실패·검증 오류·충돌·이전 입력·복구한 입력·임시 보관 문제를 구분해 보인다.
export default function SaveStatus({ draft, format, title }) {
  const state = useExternal(draft)
  const { fields } = draft
  const storage = state.storage === 'failed'
    ? <p className={[styles.status, styles.attention].join(' ')} role="alert">이 탭에 저장 대기 입력을 임시 보관할 수 없어요. 저장이 끝나기 전에 새로고침하거나 창을 닫으면 입력이 사라질 수 있어요.</p>
    : state.storage === 'unreadable'
      ? <div className={[styles.status, styles.attention].join(' ')} role="alert">
        <p>이 탭에 임시 보관한 이전 입력을 읽을 수 없어요. 지우기 전에는 새 입력을 임시 보관하지 않아요.</p>
        <div className={styles.actions}><Button variant="secondary" size="small" onClick={draft.discardUnreadable}>읽을 수 없는 보관 입력 지우기</Button></div>
      </div>
      : null

  let body = null
  if (state.phase === 'conflict') {
    const rows = Object.entries(state.draft).filter(([field]) => fields[field])
      .map(([field, raw]) => [field, '최신 저장본: ' + show(format, field, state.values[field]), '지금 입력: ' + show(format, field, raw)])
    body = <div className={[styles.status, styles.danger].join(' ')} role="alert">
      <p>{title ? title + ' · ' : ''}{state.message}</p>
      {!state.latestUnavailable && <Compare fields={fields} rows={rows} />}
      <div className={styles.actions}>
        {state.latestUnavailable
          ? <Button variant="secondary" size="small" onClick={draft.reloadLatest}>최신 저장본 다시 불러오기</Button>
          : <>
            <Button size="small" onClick={draft.keepMine}>지금 입력으로 저장하기</Button>
            <Button variant="secondary" size="small" onClick={draft.takeLatest}>최신 저장본 불러오기</Button>
          </>}
      </div>
    </div>
  } else if (state.phase === 'failed') {
    body = <div className={[styles.status, styles.danger].join(' ')} role="alert">
      <p>{title ? title + ' · ' : ''}{state.message}</p>
      <div className={styles.actions}><Button size="small" onClick={draft.retry}>다시 저장하기</Button></div>
    </div>
  } else if (state.phase === 'invalid') {
    const general = Object.entries(state.fieldErrors).filter(([field]) => !fields[field]).map(([, message]) => message)
    body = <p className={[styles.status, styles.danger].join(' ')} role="alert">{title ? title + ' · ' : ''}저장하지 않았어요. {[state.message, ...general].filter(Boolean).join(' ')}</p>
  } else if (state.restored) {
    body = <div className={[styles.status, styles.pending].join(' ')} role="status">
      <p>아직 저장하지 않았어요. 이 탭에 보관한 입력을 다시 채웠어요.</p>
      <div className={styles.actions}>
        <Button size="small" onClick={draft.retry}>지금 저장하기</Button>
        <Button variant="secondary" size="small" onClick={draft.discardDraft}>복구한 입력 버리기</Button>
      </div>
    </div>
  }

  const previous = state.previous && state.phase !== 'conflict'
    ? <div className={[styles.status, styles.attention].join(' ')} role="status">
      <p>저장하지 않은 이전 입력이 있어요. 그 뒤 서버 저장본이 바뀌어 자동으로 채우지 않았어요.</p>
      <Compare fields={fields} rows={Object.entries(state.previous.fields).filter(([field]) => fields[field])
        .map(([field, raw]) => [field, '최신 저장본: ' + show(format, field, state.values[field]), '이전 입력: ' + show(format, field, raw)])} />
      <div className={styles.actions}>
        <Button variant="secondary" size="small" onClick={draft.restorePrevious}>이전 입력으로 바꾸기</Button>
        <Button variant="quiet" size="small" onClick={draft.discardPrevious}>이전 입력 버리기</Button>
      </div>
    </div>
    : null

  const line = state.phase === 'saving' ? '저장 중…'
    : state.phase === 'checking' ? '저장 결과를 확인하고 있어요…'
      : state.phase === 'dirty' && !state.restored ? '입력을 저장할 예정이에요.'
        : state.phase === 'idle' && state.savedAt ? '서버에 저장했어요.' : ''
  return <>
    {storage}
    {body}
    {previous}
    <p className={styles.quiet} role="status" aria-live="polite">{line}</p>
  </>
}
