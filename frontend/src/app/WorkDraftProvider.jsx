import { useEffect, useState } from 'react'
import { createWorkDraftStore, WorkDraftContext } from './workDraftState'

export default function WorkDraftProvider({ children }) {
  const [store] = useState(createWorkDraftStore)
  useEffect(() => store.connect(), [store])
  return <WorkDraftContext value={store}>{children}</WorkDraftContext>
}
