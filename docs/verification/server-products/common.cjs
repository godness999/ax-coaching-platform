// ⑤ 상품·사진 검증 공용 도구(모의 HTTP verify.cjs와 실서버 live*.cjs가 함께 쓴다).
const assert = require('node:assert/strict')
const { BASE, launch, open } = require('../management-layout/lib.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 20000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(80)
  }
  assert.fail('timeout: ' + message)
}
const pathOf = (page) => { const u = new URL(page.url()); return decodeURIComponent(u.pathname + u.search) }

// 브라우저 캔버스로 실제 이미지 바이트를 만든다(type: image/png·image/jpeg·image/webp). 색·글자가 다르면 바이트(SHA)도 다르다.
async function makeImage(page, type, width, height, hue, label = '') {
  const base64 = await page.evaluate(async ([type, width, height, hue, label]) => {
    const canvas = new OffscreenCanvas(width, height)
    const ctx = canvas.getContext('2d')
    const gradient = ctx.createLinearGradient(0, 0, width, height)
    gradient.addColorStop(0, `hsl(${hue}, 60%, 80%)`)
    gradient.addColorStop(1, `hsl(${(hue + 60) % 360}, 50%, 35%)`)
    ctx.fillStyle = gradient
    ctx.fillRect(0, 0, width, height)
    ctx.fillStyle = '#fff'
    ctx.font = `${Math.round(height / 8)}px sans-serif`
    ctx.fillText(label || 'VERIFY', width / 10, height / 2)
    const blob = await canvas.convertToBlob({ type, quality: 0.9 })
    const bytes = new Uint8Array(await blob.arrayBuffer())
    let binary = ''
    for (const byte of bytes) binary += String.fromCharCode(byte)
    return btoa(binary)
  }, [type, width, height, hue, label])
  return Buffer.from(base64, 'base64')
}
const payload = (name, mimeType, buffer) => ({ name, mimeType, buffer })

// 하네스의 직접 호출(앱이 보낸 요청과 구분하려고 X-Verify-Harness 헤더를 붙인다).
const harness = (page) => {
  const json = (method, path, body, headers = {}) => page.evaluate(async ([method, path, body, headers]) => {
    const response = await fetch(path, { method, headers: { Accept: 'application/json', 'X-Verify-Harness': '1', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers },
      body: body === undefined ? undefined : JSON.stringify(body) })
    return { status: response.status, body: await response.json() }
  }, [method, path, body, headers])
  const form = (method, path, fields, file, headers = {}) => page.evaluate(async ([method, path, fields, file, headers]) => {
    const data = new FormData()
    for (const [key, value] of Object.entries(fields)) data.append(key, value)
    if (file) data.append('file', await (await fetch('data:' + file.type + ';base64,' + file.base64)).blob(), file.name)
    const response = await fetch(path, { method, headers: { Accept: 'application/json', 'X-Verify-Harness': '1', ...headers }, body: data })
    return { status: response.status, body: await response.json() }
  }, [method, path, fields, file && { name: file.name, type: file.type, base64: file.buffer.toString('base64') }, headers])
  const binary = (path) => page.evaluate(async (path) => {
    const response = await fetch(path, { headers: { 'X-Verify-Harness': '1' } })
    const bytes = new Uint8Array(await response.arrayBuffer())
    let binary = ''
    for (const byte of bytes) binary += String.fromCharCode(byte)
    return { status: response.status, type: response.headers.get('content-type'), cache: response.headers.get('cache-control'), etag: response.headers.get('etag'), base64: btoa(binary) }
  }, path)
  const state = async () => (await json('GET', '/api/onboarding')).body.data
  return { json, form, binary, state }
}

// 앱이 보낸 /api 요청 기록(하네스 호출은 제외). multipart 본문은 필드 이름·파일명만 남긴다.
function recordApp(page, log) {
  page.on('request', (r) => {
    if (!new URL(r.url()).pathname.startsWith('/api/') || r.headers()['x-verify-harness']) return
    const type = r.headers()['content-type'] || ''
    const raw = r.postDataBuffer()?.toString('latin1') ?? null
    const multipart = type.startsWith('multipart/form-data') ? {
      boundaryHeader: /boundary=/.test(type),
      fields: Object.fromEntries([...(raw ?? '').matchAll(/name="([^"]+)"(?:; filename="([^"]*)")?\r\n(?:Content-Type: ([^\r\n]+)\r\n)?\r\n([^\r]*)/g)].map((m) => [m[1], m[2] !== undefined ? { filename: m[2], type: m[3] } : m[4]])),
    } : null
    log.push({ method: r.method(), path: new URL(r.url()).pathname, type, body: multipart ? null : r.postData(), multipart, key: r.headers()['idempotency-key'] ?? null })
  })
}
// multipart 본문은 Playwright가 읽을 수 없으므로(파일 Blob) 앱의 fetch 호출을 감싸 FormData 항목(파일은 이름·형식·크기)과 헤더를 기록한다.
// 요청 경로는 ID를 :id로 바꾸지 않은 그대로다. forms: [{ method, path, key, fields }]
async function recordForms(context, forms) {
  await context.exposeFunction('recordForm', (entry) => forms.push(entry))
  await context.addInitScript(() => {
    const original = window.fetch
    window.fetch = function (input, init = {}) {
      if (init.body instanceof FormData && !(init.headers && init.headers['X-Verify-Harness'])) {
        const fields = {}
        for (const [name, value] of init.body.entries()) fields[name] = value instanceof File ? { filename: value.name, type: value.type, size: value.size } : value
        const headers = init.headers || {}
        window.recordForm({ method: init.method || 'GET', path: String(input), key: headers['Idempotency-Key'] ?? null, contentTypeSet: Object.keys(headers).some((h) => h.toLowerCase() === 'content-type'), fields })
      }
      return original.call(this, input, init)
    }
  })
}
const formCalls = (forms, method, pattern) => forms.filter((e) => e.method === method && pattern.test(e.path))
const calls = (log, method, pattern) => log.filter((e) => e.method === method && pattern.test(e.path))

// 격리 MySQL을 직접 조회한다(읽기 전용 SELECT). 스키마 이름이 ax_coaching_isolated_test가 아니면 멈춘다. 비밀번호는 환경 변수에서 표준 입력으로만 넘긴다.
function dbRows(query) {
  const { execFileSync } = require('node:child_process')
  const os = require('node:os')
  const fs = require('node:fs')
  const path = require('node:path')
  if (!/^\s*SELECT\b/i.test(query)) throw new Error('read-only SELECT only')
  const file = path.join(os.tmpdir(), 'verify-db-' + process.pid + '.js')
  fs.writeFileSync(file, [
    "if (session.runSql('SELECT DATABASE()').fetchOne()[0] !== 'ax_coaching_isolated_test') throw new Error('not the isolated schema')",
    'const result = session.runSql(' + JSON.stringify(query) + ')',
    'const names = result.getColumns().map(c => c.getColumnLabel())',
    "println('ROWS' + JSON.stringify(result.fetchAll().map(row => Object.fromEntries(names.map((n, i) => [n, row[i]])))))",
  ].join('\n'))
  try {
    const out = execFileSync('mysqlsh', ['--js', '--uri', process.env.TEST_DB_USERNAME + '@127.0.0.1:3306/ax_coaching_isolated_test', '--passwords-from-stdin', '--file', file], { input: process.env.TEST_DB_PASSWORD, encoding: 'utf8' })
    return JSON.parse(out.split('ROWS').pop())
  } finally { fs.rmSync(file, { force: true }) }
}
const storageFiles = () => require('node:fs').readdirSync(process.env.STORAGE).sort()

// 인증 병합(PR #39) 뒤 앱은 업무 요청 전에 GET /api/auth/me·/api/auth/csrf를 부르고, 탭 저장소 키 앞에 계정 접두어를 붙인다
// (services/api/session.js createAccountStorage). 그 전에 쓴 W1 모의 HTTP 검증(server-writing/verify*.cjs)이 이 두 인증 요청만
// 모의 계정으로 받도록 context.route를 감싼다. 그 밖의 요청 처리·기록·단언은 각 스크립트의 것을 그대로 쓴다(UI-5B에서 추가, 실서버 live*.cjs는 쓰지 않음).
const mockAccount = { accountId: '1', loginId: 'tester', creatorProfileId: '1', sessionContext: '11111111-1111-1111-1111-111111111111' }
const accountStoragePrefix = 'ax-coaching-platform:account:' + mockAccount.accountId + ':'
function mockAuth(opened) {
  const { context } = opened
  const route = context.route.bind(context)
  const reply = (r, data) => r.fulfill({ status: 200, json: { data, meta: { requestId: 'verify-auth', replayed: false } } })
  context.route = (url, handler, options) => route(url, (r, request) => {
    const target = new URL(request.url())
    if (request.method() === 'GET' && target.pathname === '/api/auth/me') return reply(r, mockAccount)
    if (request.method() === 'GET' && target.pathname === '/api/auth/csrf') return reply(r, { headerName: 'X-CSRF-TOKEN', token: 'verify-csrf' })
    return handler(r, request)
  }, options)
  return opened
}

module.exports = { mockAuth, accountStoragePrefix, recordForms, formCalls, dbRows, storageFiles, BASE, launch, open, assert, sleep, until, pathOf, makeImage, payload, harness, recordApp, calls }
