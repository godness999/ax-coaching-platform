import { useState } from 'react'
import { workStorageMessages } from '../../app/workDraftState'
import Button from '../common/Button'
import styles from './WorkStorageAlert.module.css'

// 제작 작업 저장소를 읽거나 쓸 수 없는 상태 안내. 문답 기록과는 별개의 저장소임을 밝힌다.
// 손상·신버전 기록은 사용자가 직접 요청할 때만 별도 키에 보관한 뒤 빈 목록으로 다시 시작한다.
export default function WorkStorageAlert({ blocked, source, store, className = '' }) {
  const [state, setState] = useState('idle')
  const canPreserve = (blocked === 'unreadable' || blocked === 'newer') && source !== 'open'
  async function preserve() {
    if (state === 'working') return
    setState('working')
    setState(await store.preserveAndReset() ? 'idle' : 'failed')
  }
  return <div className={[styles.alert, className].filter(Boolean).join(' ')} role="alert">
    <p>{workStorageMessages[blocked]}{source === 'legacy' && ' (이전 형식으로 이 브라우저에 저장한 기록)'} 문답 자료는 이 안내와 관계없이 그대로예요.</p>
    {canPreserve && <>
      <Button variant="secondary" size="small" onClick={preserve} aria-busy={state === 'working' || undefined}>기존 기록을 따로 보관하고 새로 시작하기</Button>
      {state === 'failed' && <p>기존 기록을 따로 보관하지 못해 새로 시작하지 않았어요.</p>}
    </>}
  </div>
}
