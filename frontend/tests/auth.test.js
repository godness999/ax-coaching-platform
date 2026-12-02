import assert from 'node:assert/strict'
import test from 'node:test'
import { validateAuthInput } from '../src/app/authInputs.js'
import { sessionRoute } from '../src/app/authRoutes.js'
import { createAuthStore } from '../src/app/authState.js'
import { createAiJobTracker } from '../src/app/aiJobTracker.js'
import { createServerDraft, draftStoragePrefix } from '../src/app/serverDraft.js'
import { createAccountStorage, createSessionTransport } from '../src/services/api/session.js'

const alice = { accountId: '11', loginId: 'alice', creatorProfileId: '21', sessionContext: '11111111-1111-1111-1111-111111111111' }
const bobby = { accountId: '12', loginId: 'bobby', creatorProfileId: '22', sessionContext: '22222222-2222-2222-2222-222222222222' }
const meta = { requestId: 'req_test', replayed: false }
const success = (data, status = 200) => Response.json({ data, meta }, { status })
const failure = (status, code) => Response.json({ error: { code, message: code, details: {}, fieldErrors: [] }, meta }, { status })
const csrf = (token) => success({ headerName: 'X-CSRF-TOKEN', token })

test('inputs count Unicode code points and keep password whitespace', () => {
  const password = ' ' + '🎨'.repeat(14)
  const valid = { loginId: '\u3000ArT_01\t', password, passwordConfirmation: password }
  assert.deepEqual(validateAuthInput(valid, true), {
    input: { loginId: 'art_01', password, passwordConfirmation: password }, errors: {},
  })
  assert.deepEqual(Object.keys(validateAuthInput({ ...valid, loginId: '작가1', password: 'a'.repeat(129) }, true).errors),
    ['loginId', 'password', 'passwordConfirmation'])
  assert.ok(validateAuthInput({ ...valid, password: '🎨'.repeat(14) }, false).errors.password)
  assert.ok(validateAuthInput({ ...valid, password: 'a'.repeat(15) + '\ud800' }, false).errors.password)
  assert.ok(validateAuthInput({ ...valid, loginId: '\u00a0alice' }, false).errors.loginId)
})

test('login reports each missing or malformed field independently', () => {
  const valid = { loginId: 'art_01', password: 'a'.repeat(15) }
  const cases = [
    [{ loginId: '', password: '' }, { loginId: '아이디를 입력해 주세요.', password: '비밀번호를 입력해 주세요.' }],
    [{ loginId: ' \t' }, { loginId: '아이디를 입력해 주세요.' }],
    [{ password: '' }, { password: '비밀번호를 입력해 주세요.' }],
    [{ loginId: 'abc' }, { loginId: '아이디를 4자 이상 입력해 주세요.' }],
    [{ loginId: 'art.01' }, { loginId: '영문, 숫자, 밑줄(_), 하이픈(-)만 사용 가능합니다.' }],
    [{ password: '🔒'.repeat(14) }, { password: '비밀번호를 15자 이상 입력해 주세요.' }],
    [{ loginId: 'a'.repeat(33) }, { loginId: '아이디를 32자 이하로 입력해 주세요.' }],
    [{ password: '🔒'.repeat(129) }, { password: '비밀번호를 128자 이하로 입력해 주세요.' }],
    [{ loginId: 'a'.repeat(32), password: '🔒'.repeat(128) }, {}],
  ]
  for (const [fields, errors] of cases) {
    assert.deepEqual(validateAuthInput({ ...valid, ...fields }, false).errors, errors)
  }
})

test('signup separates missing confirmation from a mismatch', () => {
  const fields = { loginId: 'art_01', password: 'a'.repeat(15), passwordConfirmation: '' }
  assert.deepEqual(validateAuthInput({ ...fields, password: '' }, true).errors, {
    password: '비밀번호를 입력해 주세요.',
    passwordConfirmation: '비밀번호를 다시 입력해 주세요.',
  })
  assert.deepEqual(validateAuthInput(fields, true).errors, { passwordConfirmation: '비밀번호를 다시 입력해 주세요.' })
  assert.deepEqual(validateAuthInput({ ...fields, passwordConfirmation: 'b'.repeat(15) }, true).errors, {
    passwordConfirmation: '비밀번호가 일치하지 않아요.',
  })
  assert.deepEqual(validateAuthInput({ ...fields, passwordConfirmation: fields.password }, true).errors, {})
})

test('routes block work during boot, network errors and anonymous sessions', () => {
  assert.equal(sessionRoute('checking', '/work'), 'checking')
  assert.equal(sessionRoute('error', '/questions/start'), 'error')
  assert.equal(sessionRoute('anonymous', '/work/projects/1'), 'redirect-login')
  assert.equal(sessionRoute('anonymous', '/signup'), 'signup')
  assert.equal(sessionRoute('authenticated', '/login'), 'redirect-entry')
  assert.equal(sessionRoute('authenticated', '/work'), 'business')
})

test('recovery storage scopes entries and scans, skips legacy keys and stops writes after close', () => {
  const rows = new Map([['draft', 'legacy']])
  const area = { get length() { return rows.size }, key: (i) => [...rows.keys()][i],
    getItem: (key) => rows.get(key) ?? null, setItem: (key, value) => rows.set(key, value), removeItem: (key) => rows.delete(key) }
  const abort = new AbortController()
  const a = createAccountStorage('11', abort.signal, () => area)
  const b = createAccountStorage('12', new AbortController().signal, () => area)
  assert.equal(a.getItem('draft'), null)
  a.setItem('draft', 'A')
  b.setItem('draft', 'B')
  b.setItem('other', 'B2')
  assert.deepEqual(a.keys(), ['draft'])
  assert.equal(a.getItem('draft'), 'A')
  assert.equal(b.getItem('draft'), 'B')
  abort.abort()
  a.setItem('draft', 'late A')
  assert.equal(rows.get('ax-coaching-platform:account:11:draft'), 'A')
  assert.equal(rows.get('draft'), 'legacy')
})

test('server drafts initialize, persist, and recover within the active account', async (t) => {
  const resource = 'creator-profile'
  const key = draftStoragePrefix + resource
  const rows = new Map([[key, JSON.stringify({
    v: 1, resource, baseVersion: '1', fields: { creatorName: 'Legacy draft' }, previous: null,
  })]])
  const area = {
    getItem: (key) => rows.get(key) ?? null,
    setItem: (key, value) => rows.set(key, value),
    removeItem: (key) => rows.delete(key),
  }
  const openSession = (accountId) => {
    const { signal } = new AbortController()
    return { signal, storage: createAccountStorage(accountId, signal, () => area) }
  }
  const aliceSession = openSession(alice.accountId)
  const bobbySession = openSession(bobby.accountId)
  const send = t.mock.fn(async (_, values) => ({ version: '2', values }))
  const openDraft = (session, version = '1') => createServerDraft({
    session, resource, fields: { creatorName: {} },
    dto: { version, values: { creatorName: 'Saved name' } },
    read: (dto) => dto, normalize: (_, value) => value,
    validate: () => null, send, onServer: () => {},
  })

  const original = openDraft(aliceSession)
  assert.equal(original.getSnapshot().phase, 'idle')
  assert.equal(original.value('creatorName'), 'Saved name')
  original.edit({ creatorName: 'Alice draft' })
  original.retire()

  const reopened = openDraft(aliceSession)
  assert.equal(reopened.getSnapshot().restored, true)
  assert.equal(reopened.value('creatorName'), 'Alice draft')

  const newer = openDraft(aliceSession, '2')
  assert.equal(newer.value('creatorName'), 'Saved name')
  assert.deepEqual(newer.getSnapshot().previous, { baseVersion: '1', fields: { creatorName: 'Alice draft' } })

  const other = openDraft(bobbySession)
  assert.equal(other.getSnapshot().restored, false)
  assert.equal(other.value('creatorName'), 'Saved name')
  assert.equal(send.mock.callCount(), 0)

  assert.equal(await reopened.flush(), true)
  assert.deepEqual(send.mock.calls[0].arguments, ['1', { creatorName: 'Alice draft' }])
  assert.equal(aliceSession.storage.getItem(key), null)
  assert.ok(rows.has(key))
})

test('business transport authenticates JSON, multipart and images and drops late responses', async (t) => {
  const calls = []
  let finish
  const late = new Promise(resolve => { finish = resolve })
  const fetch = t.mock.method(globalThis, 'fetch', async (path, init) => {
    calls.push({ path, ...init })
    if (path === '/api/late') return late
    if (path.endsWith('/file')) return new Response(new Uint8Array([1]), { headers: { 'Content-Type': 'image/png' } })
    return success({})
  })
  const scope = createSessionTransport(alice, async () => ({ 'X-CSRF-TOKEN': 'tokenA' }), () => {})
  await scope.getJson('/api/onboarding')
  await scope.sendJson('PATCH', '/api/creator-profile', { name: 'A' })
  const upload = new FormData()
  upload.append('file', new Blob(['img']), 'image.png')
  await scope.sendJson('POST', '/api/products/1/images', upload)
  await scope.getBinary('/api/products/1/images/1/file')
  assert.ok(calls.every(call => call.headers['X-Session-Context'] === alice.sessionContext))
  assert.equal(calls[0].headers['X-CSRF-TOKEN'], undefined)
  assert.equal(calls[1].headers['X-CSRF-TOKEN'], 'tokenA')
  assert.equal(calls[2].headers['X-CSRF-TOKEN'], 'tokenA')
  assert.equal(calls[2].headers['Content-Type'], undefined)
  assert.equal(calls[3].cache, 'no-store')
  const pending = scope.getJson('/api/late')
  scope.close()
  assert.equal(calls.at(-1).signal.aborted, true)
  finish(success({ owner: 'A' }))
  await assert.rejects(pending, { kind: 'session-ended' })
  await assert.rejects(scope.sendJson('PATCH', '/api/creator-profile', { name: 'stale' }), { kind: 'session-ended' })
  assert.equal(fetch.mock.callCount(), 5)
})

test('login and logout use fresh CSRF and restore only verified sessions', async (t) => {
  let current = null
  let tokens = 0
  let failLogout = true
  const calls = []
  t.mock.method(globalThis, 'fetch', async (path, init) => {
    calls.push({ path, ...init })
    if (path.endsWith('/me')) return current ? success(current) : failure(401, 'AUTHENTICATION_REQUIRED')
    if (path.endsWith('/csrf')) return csrf('token' + (++tokens))
    if (path.endsWith('/signup')) return success({ accountId: '11', loginId: 'alice', creatorProfileId: '21' }, 201)
    if (path.endsWith('/login')) { current = alice; return success(alice) }
    if (path.endsWith('/logout') && failLogout) return failure(503, 'SERVICE_UNAVAILABLE')
    if (path.endsWith('/logout')) { current = null; return success({ loggedOut: true }) }
    return success({})
  })
  const store = createAuthStore()
  assert.equal(store.getSnapshot().phase, 'checking')
  await store.retry()
  assert.equal(store.getSnapshot().phase, 'anonymous')
  const input = { loginId: 'alice', password: 'a-long-test-password' }
  await store.signup({ ...input, passwordConfirmation: input.password })
  assert.equal(store.getSnapshot().phase, 'anonymous')
  await store.login(input)
  const first = store.getSnapshot().session
  await first.sendJson('PATCH', '/api/creator-profile', {})
  assert.equal(calls.at(-1).headers['X-CSRF-TOKEN'], 'token3')
  await assert.rejects(store.logout(), { status: 503 })
  assert.equal(store.getSnapshot().session, first)
  failLogout = false
  await store.logout()
  assert.equal(store.getSnapshot().phase, 'anonymous')
  assert.equal(first.signal.aborted, true)
  assert.equal(calls.at(-1).headers['X-Session-Context'], alice.sessionContext)
  assert.equal(calls.at(-1).headers['X-CSRF-TOKEN'], 'token5')
  current = bobby
  await store.retry()
  assert.equal(store.getSnapshot().session.accountId, '12')
})

test('business session mismatch blocks the old session and rechecks without resending its mutation', async (t) => {
  let current = alice
  let count = 0
  t.mock.method(globalThis, 'fetch', async (path) => {
    if (path.endsWith('/me')) return success(current)
    if (path.endsWith('/csrf')) return csrf('fresh')
    count++
    return failure(409, 'SESSION_CONTEXT_CHANGED')
  })
  const store = createAuthStore()
  await store.retry()
  const old = store.getSnapshot().session
  current = bobby
  await assert.rejects(old.sendJson('PATCH', '/api/creator-profile', {}))
  await new Promise(resolve => setTimeout(resolve, 0))
  assert.equal(old.signal.aborted, true)
  assert.equal(store.getSnapshot().session.accountId, '12')
  assert.equal(count, 1)
})

test('closed AI tracker does not poll again after an in-flight response', async () => {
  const scope = new AbortController()
  const timers = new Map()
  let id = 0
  let finish
  const late = new Promise(resolve => { finish = resolve })
  const tracker = createAiJobTracker({ signal: scope.signal, getJob: () => late, onSettled: () => assert.fail('late result'),
    schedule: (run) => { timers.set(++id, run); return id }, clear: (timer) => timers.delete(timer) })
  tracker.track('7', { pollAfterMs: 1 })
  const run = timers.get(id)
  timers.delete(id)
  const inFlight = run()
  scope.abort()
  finish({ status: 'SUCCEEDED', version: '1' })
  await inFlight
  assert.equal(timers.size, 0)
})
