import { getJson, invalidResponse, sendJson } from './client.js'

const id = (value) => typeof value === 'string' && /^[1-9][0-9]{0,18}$/.test(value)
const loginId = (value) => typeof value === 'string' && /^[a-z0-9_-]{4,32}$/.test(value)
const context = (value) => typeof value === 'string' && /^[0-9a-f-]{36}$/.test(value)

function account({ data, status }, authenticated) {
  if (!id(data?.accountId) || !loginId(data?.loginId) || !id(data?.creatorProfileId) ||
      authenticated && !context(data.sessionContext)) throw invalidResponse(status)
  const { accountId, loginId: name, creatorProfileId, sessionContext } = data
  return { accountId, loginId: name, creatorProfileId, ...(authenticated && { sessionContext }) }
}

export async function fetchCsrf(signal) {
  const { data, status } = await getJson('/api/auth/csrf', { signal })
  if (data?.headerName !== 'X-CSRF-TOKEN' || typeof data.token !== 'string' || !/^[A-Za-z0-9_-]+={0,2}$/.test(data.token)) {
    throw invalidResponse(status)
  }
  return { [data.headerName]: data.token }
}

export async function currentAccount(signal) {
  try {
    return account(await getJson('/api/auth/me', { signal }), true)
  } catch (error) {
    if (error.kind === 'http' && error.status === 401) return null
    throw error
  }
}

async function postAuth(action, body, options) {
  const csrf = await fetchCsrf(options?.signal)
  return sendJson('POST', '/api/auth/' + action, body, {
    ...options, headers: { ...csrf, ...options?.headers },
  })
}

export async function signup(input) {
  return account(await postAuth('signup', input, { accepted: [201] }), false)
}

export async function login(input) {
  return account(await postAuth('login', input), true)
}

export async function logout(sessionContext) {
  const { data, status } = await postAuth('logout', undefined, { headers: { 'X-Session-Context': sessionContext } })
  if (data?.loggedOut !== true) throw invalidResponse(status)
}
