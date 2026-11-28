import { useEffect, useState, useSyncExternalStore } from 'react'
import { AuthContext, createAuthStore } from './authState.js'

export default function AuthProvider({ children }) {
  const [store] = useState(createAuthStore)
  const state = useSyncExternalStore(store.subscribe, store.getSnapshot)
  useEffect(() => store.connect(), [store])
  return <AuthContext value={{ ...state, actions: store }}>{children}</AuthContext>
}
