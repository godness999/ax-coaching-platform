// DEPLOY-1 local Docker e2e checks through the frontend Nginx (http://127.0.0.1:18080).
// Usage: DEPTH_BASE_URL=http://127.0.0.1:18080 DEPTH_BASIC_USER=demo DEPTH_BASIC_PASSWORD=... node <this file>
// (DEPLOY-2: DEPTH_BASE_URL=https://<frontend domain>). Values come from the environment only; nothing is stored.
const base = process.env.DEPTH_BASE_URL ?? 'http://127.0.0.1:18080'
const basic = 'Basic ' + Buffer.from(`${process.env.DEPTH_BASIC_USER}:${process.env.DEPTH_BASIC_PASSWORD}`).toString('base64')
let pass = 0, fail = 0
const check = (name, ok, extra = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${extra ? ' :: ' + extra : ''}`) }

async function req(path, { method = 'GET', headers = {}, body, auth = true, cookie } = {}) {
  const h = { ...headers }
  if (auth) h.Authorization = basic
  if (cookie) h.Cookie = cookie
  const r = await fetch(base + path, { method, headers: h, body, redirect: 'manual' })
  const text = await r.text()
  let json; try { json = JSON.parse(text) } catch { /* not json */ }
  return { status: r.status, headers: r.headers, text, json }
}
const sessionCookie = r => (r.headers.getSetCookie().find(c => c.startsWith('JSESSIONID=')) ?? '')

// Static, SPA and Basic Auth
let r = await req('/healthz', { auth: false })
check('frontend /healthz 200 without Basic Auth', r.status === 200 && r.text === 'ok\n')
r = await req('/', { auth: false })
check('Basic Auth required for /', r.status === 401 && /Basic/.test(r.headers.get('www-authenticate') ?? ''))
r = await req('/', { auth: false, headers: { Authorization: 'Basic ' + Buffer.from('demo:wrong').toString('base64') } })
check('wrong Basic Auth password rejected', r.status === 401)
r = await req('/api/auth/csrf', { auth: false })
check('Basic Auth also guards /api', r.status === 401)
r = await req('/')
check('index.html served with no-cache', r.status === 200 && r.text.includes('<div id="root">') && r.headers.get('cache-control') === 'no-cache')
r = await req('/work/projects/12?step=4')
check('SPA deep link returns index.html', r.status === 200 && r.text.includes('<div id="root">'))
const asset = (r.text.match(/\/assets\/[^"]+\.js/) ?? [])[0]
r = await req(asset)
check('hashed asset immutable cache', r.status === 200 && /immutable/.test(r.headers.get('cache-control') ?? ''), asset)
r = await req('/assets/missing.js')
check('missing asset 404 (not index.html)', r.status === 404)

// API errors stay JSON (never the SPA HTML)
r = await req('/api/does-not-exist')
check('unknown /api path -> backend JSON, not SPA', r.json?.error?.code === 'AUTHENTICATION_REQUIRED' && r.status === 401, `${r.status}`)
r = await req('/actuator/health')
check('/actuator/health not exposed through frontend (SPA html)', r.status === 200 && r.text.includes('<div id="root">'))

// Session cookie, CSRF
r = await req('/api/auth/csrf')
const csrf = r.json?.data
let cookie = sessionCookie(r)
check('csrf issued via proxy', r.status === 200 && csrf?.headerName === 'X-CSRF-TOKEN' && !!csrf?.token)
check('session cookie HttpOnly; Secure; SameSite=Lax', /HttpOnly/i.test(cookie) && /Secure/i.test(cookie) && /SameSite=Lax/i.test(cookie), cookie.replace(/=[^;]+/, '=<redacted>'))
cookie = cookie.split(';')[0]
const login = `deploy${Date.now().toString(36)}`
const password = 'deploy-check-password-1'
const json = { 'Content-Type': 'application/json', Accept: 'application/json' }
r = await req('/api/auth/signup', { method: 'POST', cookie, headers: json, body: JSON.stringify({ loginId: login, password, passwordConfirmation: password }) })
check('signup without CSRF header -> 403 CSRF_INVALID', r.status === 403 && r.json?.error?.code === 'CSRF_INVALID')
r = await req('/api/auth/signup', { method: 'POST', cookie, headers: { ...json, 'X-CSRF-TOKEN': csrf.token }, body: JSON.stringify({ loginId: login, password, passwordConfirmation: password }) })
check('signup with CSRF -> 201', r.status === 201, `${r.status} ${r.text.slice(0, 120)}`)
r = await req('/api/auth/login', { method: 'POST', cookie, headers: { ...json, 'X-CSRF-TOKEN': csrf.token }, body: JSON.stringify({ loginId: login, password: 'wrong-password-123456' }) })
check('login wrong password -> 401 INVALID_CREDENTIALS', r.status === 401 && r.json?.error?.code === 'INVALID_CREDENTIALS')
r = await req('/api/auth/login', { method: 'POST', cookie, headers: { ...json, 'X-CSRF-TOKEN': csrf.token }, body: JSON.stringify({ loginId: login, password }) })
const rotated = sessionCookie(r).split(';')[0]
const context = r.json?.data?.sessionContext
check('login -> 200, session id rotated', r.status === 200 && !!rotated && rotated !== cookie && !!context)
cookie = rotated
r = await req('/api/auth/me', { cookie })
check('me with session -> 200', r.status === 200 && r.json?.data?.loginId === login)
r = await req('/api/auth/me')
check('me without session -> 401 JSON', r.status === 401 && r.json?.error?.code === 'AUTHENTICATION_REQUIRED')
r = await req('/api/onboarding', { cookie, headers: { 'X-Session-Context': context } })
check('owned API via proxy with session', r.status === 200 || r.status === 404, `${r.status} ${r.json?.error?.code ?? ''}`)

// Body limits: backend decides (JSON 1 MiB), Nginx only above 16 MiB
const big = JSON.stringify({ loginId: 'x'.repeat(1024 * 1024 + 10), password: 'x', passwordConfirmation: 'x' })
r = await req('/api/auth/csrf')
const c2 = sessionCookie(r).split(';')[0]; const t2 = r.json.data.token
r = await req('/api/auth/signup', { method: 'POST', cookie: c2, headers: { ...json, 'X-CSRF-TOKEN': t2 }, body: big })
check('1 MiB+ JSON -> backend 413 REQUEST_TOO_LARGE', r.status === 413 && r.json?.error?.code === 'REQUEST_TOO_LARGE', `${r.status}`)
const fresh = (await req('/api/auth/csrf', { cookie })).json.data.token
const form = new FormData()
form.append('file', new Blob([new Uint8Array(7 * 1024 * 1024)], { type: 'image/png' }), 'big.png')
const up = await fetch(base + '/api/products/1/images', { method: 'POST', body: form, headers: { Authorization: basic, Cookie: cookie, 'X-Session-Context': context, 'X-CSRF-TOKEN': fresh } })
const upText = await up.text()
check('7 MB multipart reaches backend -> backend 413 REQUEST_TOO_LARGE (UUID requestId, not Nginx)', up.status === 413 && upText.includes('REQUEST_TOO_LARGE') && /req_[0-9a-f]{8}-/.test(upText), `${up.status} ${upText.slice(0, 100)}`)
const mid = new FormData()
mid.append('file', new Blob([new Uint8Array(5.5 * 1024 * 1024)], { type: 'image/png' }), 'mid.png')
const mi = await fetch(base + '/api/products/1/images', { method: 'POST', body: mid, headers: { Authorization: basic, Cookie: cookie, 'X-Session-Context': context, 'X-CSRF-TOKEN': fresh } })
const miText = await mi.text()
check('5.5 MB photo reaches backend -> its own JSON answer', mi.headers.get('content-type')?.startsWith('application/json') && /req_[0-9a-f]{8}-/.test(miText), `${mi.status} ${miText.slice(0, 60)}`)
const huge = new FormData()
huge.append('file', new Blob([new Uint8Array(17 * 1024 * 1024)], { type: 'image/png' }), 'huge.png')
const hu = await fetch(base + '/api/products/1/images', { method: 'POST', body: huge, headers: { Authorization: basic, Cookie: cookie } })
const huJson = await hu.json().catch(() => null)
check('17 MB -> Nginx 413 in API envelope', hu.status === 413 && huJson?.error?.code === 'REQUEST_TOO_LARGE' && /^req_/.test(huJson?.meta?.requestId))

// Logout
r = await req('/api/auth/csrf', { cookie })
r = await req('/api/auth/logout', { method: 'POST', cookie, headers: { 'X-CSRF-TOKEN': r.json.data.token, 'X-Session-Context': context } })
check('logout -> 200', r.status === 200 && r.json?.data?.loggedOut === true)
r = await req('/api/auth/me', { cookie })
check('old session after logout -> 401', r.status === 401)

console.log(`\nRESULT ${pass} PASS / ${fail} FAIL`)
process.exitCode = fail ? 1 : 0
