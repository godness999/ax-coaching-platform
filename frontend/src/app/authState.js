import { createContext, useContext } from 'react'
import * as auth from '../services/api/auth.js'
import { outcomeUnknown } from '../services/api/client.js'
import { bindBusinessApi } from '../services/api/business.js'
import { createSessionTransport, sessionLost } from '../services/api/session.js'

export const AuthContext = createContext(null)
export const useAuth = () => useContext(AuthContext)
export const useSession = () => useAuth().session

const signalName = 'ax-coaching-platform:auth-changed'

export function createAuthStore() {
  let state = { phase: 'checking' }
  let account = null
  let session = null
  let revision = 0
  let probe
  let command = false
  let changedDuringCommand = false
  let announce
  const listeners = new Set()

  function publish(next) {
    state = next
    listeners.forEach(listener => listener())
  }

  function closeSession() {
    session?.close()
    session = null
    account = null
  }

  function accept(next) {
    if (!next) {
      closeSession()
      publish({ phase: 'anonymous' })
      return
    }
    if (account?.sessionContext === next.sessionContext && account?.accountId === next.accountId) return
    closeSession()
    account = next
    const transport = createSessionTransport(next, auth.fetchCsrf, () => {
      if (session === transport) void check(true)
    })
    session = transport
    session.api = bindBusinessApi(transport)
    publish({ phase: 'authenticated', session, loginId: next.loginId, revision: ++revision })
  }

  async function check(reset = false) {
    if (command) {
      changedDuringCommand ||= reset
      if (reset) {
        closeSession()
        publish({ phase: 'checking' })
      }
      return
    }
    if (probe && !reset) return
    if (reset) {
      closeSession()
      publish({ phase: 'checking' })
    }
    probe?.abort()
    const controller = new AbortController()
    probe = controller
    try {
      const next = await auth.currentAccount(controller.signal)
      if (!controller.signal.aborted) accept(next)
    } catch (error) {
      if (!controller.signal.aborted) {
        closeSession()
        publish({ phase: 'error', error })
      }
    } finally {
      if (probe === controller) probe = null
    }
  }

  async function mutate(work) {
    if (command) throw new Error('요청을 처리하고 있어요.')
    command = true
    probe?.abort()
    probe = null
    try {
      return await work()
    } finally {
      command = false
      if (changedDuringCommand) {
        changedDuringCommand = false
        void check(true)
      }
    }
  }

  return {
    getSnapshot: () => state,
    subscribe(listener) { listeners.add(listener); return () => listeners.delete(listener) },
    retry: () => check(true),
    connect() {
      let channel
      try { channel = new BroadcastChannel(signalName) } catch { /* 탭 활성화와 저장소 신호를 사용한다. */ }
      const changed = () => { void check(true) }
      const focus = () => { void check() }
      const visible = () => { if (document.visibilityState === 'visible') focus() }
      const stored = (event) => { if (event.key === signalName) changed() }
      if (channel) channel.onmessage = changed
      else window.addEventListener('storage', stored)
      announce = () => {
        if (channel) channel.postMessage('changed')
        else {
          try { localStorage.setItem(signalName, String(Date.now())) } catch { /* 다음 탭 활성화에서 재확인한다. */ }
        }
      }
      window.addEventListener('focus', focus)
      document.addEventListener('visibilitychange', visible)
      void check()
      return () => {
        probe?.abort()
        probe = null
        closeSession()
        channel?.close()
        announce = null
        window.removeEventListener('focus', focus)
        window.removeEventListener('storage', stored)
        document.removeEventListener('visibilitychange', visible)
      }
    },
    signup: (input) => mutate(() => auth.signup(input)),
    login: (input) => mutate(async () => {
      try {
        accept(await auth.login(input))
      } catch (error) {
        if (outcomeUnknown(error)) {
          const verified = await auth.currentAccount()
          if (verified?.loginId !== input.loginId) throw error
          accept(verified)
        } else {
          if (error?.error?.code === 'ALREADY_AUTHENTICATED') changedDuringCommand = true
          throw error
        }
      }
      announce?.()
    }),
    logout: () => mutate(async () => {
      if (!account) return false
      const expected = account
      try {
        await auth.logout(expected.sessionContext)
      } catch (error) {
        if (!sessionLost(error) && !outcomeUnknown(error)) throw error
        let verified
        try { verified = await auth.currentAccount() } catch {
          changedDuringCommand = true
          throw error
        }
        if (verified) {
          accept(verified)
          throw error
        }
      }
      accept(null)
      announce?.()
      return true
    }),
  }
}
