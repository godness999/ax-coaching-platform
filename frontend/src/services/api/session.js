import { ApiError, getBinary, getJson, sendJson } from './client.js'

export const sessionLost = (error) => error?.status === 401 || error?.error?.code === 'SESSION_CONTEXT_CHANGED'

export function createAccountStorage(accountId, signal, storage = () => window.sessionStorage) {
  const prefix = 'ax-coaching-platform:account:' + accountId + ':'
  return {
    getItem(key) { return signal.aborted ? null : storage().getItem(prefix + key) },
    setItem(key, value) { if (!signal.aborted) storage().setItem(prefix + key, value) },
    removeItem(key) { if (!signal.aborted) storage().removeItem(prefix + key) },
    keys() {
      if (signal.aborted) return []
      const area = storage()
      return Array.from({ length: area.length }, (_, index) => area.key(index))
        .filter(key => key?.startsWith(prefix)).map(key => key.slice(prefix.length))
    },
  }
}

export function createSessionTransport(account, getCsrf, onSessionLost) {
  const controller = new AbortController()
  const { signal } = controller
  const contextHeaders = { 'X-Session-Context': account.sessionContext }
  let csrfRequest
  function assertActive() {
    if (signal.aborted) throw new ApiError('session-ended', '로그인 상태가 바뀌었어요.')
  }
  function csrf() {
    csrfRequest ??= getCsrf(signal).catch(error => {
      csrfRequest = null
      throw error
    })
    return csrfRequest
  }
  async function run(request) {
    assertActive()
    try {
      const value = await request()
      assertActive()
      return value
    } catch (error) {
      assertActive()
      if (sessionLost(error)) onSessionLost()
      if (error?.error?.code === 'CSRF_INVALID') csrfRequest = null
      throw error
    }
  }
  return {
    signal,
    accountId: account.accountId,
    storage: createAccountStorage(account.accountId, signal),
    close: () => controller.abort(),
    getJson: (path) => run(() => getJson(path, { headers: contextHeaders, signal })),
    getBinary: (path) => run(() => getBinary(path, { headers: contextHeaders, signal })),
    sendJson: (method, path, body, options) => run(async () => {
      const token = await csrf()
      assertActive()
      return sendJson(method, path, body, { ...options, signal, headers: { ...options?.headers, ...token, ...contextHeaders } })
    }),
  }
}
