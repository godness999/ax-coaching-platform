import { useSession } from './authState.js'
import { useEffect, useState } from 'react'
import { createWorkDraftStore, WorkDraftContext } from './workDraftState'

export default function WorkDraftProvider({ children }) {
  const session = useSession()
  const [store] = useState(() => createWorkDraftStore(session))
  useEffect(() => store.connect(), [store])
  return <WorkDraftContext value={store}>{children}</WorkDraftContext>
}
