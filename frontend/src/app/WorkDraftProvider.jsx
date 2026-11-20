import { useEffect, useState } from 'react'
import { createWorkDraftStore, WorkDraftContext } from './workDraftState'

export default function WorkDraftProvider({ children }) {
  const [store] = useState(createWorkDraftStore)
  // 처음 한 번 IndexedDB에서 읽고(필요하면 이전 localStorage 기록을 옮김), 다른 탭의 저장 알림을 받으면 다시 읽는다.
  useEffect(() => {
    const disconnect = store.connect()
    store.load()
    return disconnect
  }, [store])
  return <WorkDraftContext value={store}>{children}</WorkDraftContext>
}
