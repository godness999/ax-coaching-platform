// AUTH-2-3 실제 브라우저 검증 공용 도구: 브라우저 → Vite 프록시 → Spring Boot(mock AI) → V12 격리 MySQL(ax_coaching_auth_isolated_test).
// 절차(2026-12-04 실행 기준, 저장소에는 playwright-core가 없어 저장소 밖 임시 폴더에 설치해 PW_CORE로 지정):
//  1. backend: DB_URL=jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test DB_USERNAME/DB_PASSWORD=격리 *_test 계정
//     PRODUCT_IMAGE_STORAGE_ROOT=<빈 임시 폴더> AI_PROVIDER=mock BAZE_API_KEY= java -jar build/libs/backend-*.jar
//     --ai.provider=mock --ai.mock-delay=PT3S --ai.rate-limit=200 --ai.max-unfinished=50
//  2. frontend: node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5187 --strictPort
//  3. 이 폴더에서: PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5187 node <스크립트>.cjs --isolated
// 업무 화면은 실제 가입·로그인으로만 연다. 하네스의 직접 호출도 로그인 세션 쿠키·X-Session-Context·CSRF를 그대로 쓴다(우회 없음).
// 가입 요청은 서버가 IP당 분당 5회, 로그인은 10회로 제한하므로 스크립트가 횟수를 세어 필요하면 창이 바뀔 때까지 기다린다.
const assert = require('node:assert/strict')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')

const BASE = process.env.BASE || 'http://127.0.0.1:5187'
const EXE = process.env.CHROME || require('node:path').join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
const SCHEMA = 'ax_coaching_auth_isolated_test'
const PASSWORD = 'browser-auth-test-pw'
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

async function until(check, message, timeout = 20000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(80)
  }
  assert.fail('timeout: ' + message)
}

const launch = () => chromium.launch({ executablePath: EXE, headless: true })

// 탭 하나의 오류·요청 기록(하네스 호출은 X-Verify-Harness 헤더로 구분해 제외). 시각 t는 요청 시작/응답 도착 시각이다.
function track(page, label) {
  const log = { label, pageErrors: [], console: [], failed: [], requests: [], responses: [] }
  page.on('pageerror', (e) => log.pageErrors.push(e.message))
  page.on('console', (m) => { if (m.type() === 'error') log.console.push(m.text()) })
  page.on('requestfailed', (r) => log.failed.push(r.method() + ' ' + new URL(r.url()).pathname + ' ' + (r.failure()?.errorText ?? '')))
  page.on('request', (r) => { const u = new URL(r.url()); if (u.pathname.startsWith('/api/') && !r.headers()['x-verify-harness']) log.requests.push({ t: Date.now(), method: r.method(), path: u.pathname, key: r.headers()['idempotency-key'] ?? null }) })
  page.on('response', (r) => { const u = new URL(r.url()); if (u.pathname.startsWith('/api/') && !r.request().headers()['x-verify-harness']) log.responses.push({ t: Date.now(), method: r.request().method(), path: u.pathname, status: r.status() }) })
  return log
}

// 한 사용자의 브라우저 맥락(쿠키·저장소가 다른 맥락과 섞이지 않는다)과 첫 탭.
async function open(browser, label = 'ctx') {
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const page = await context.newPage()
  page.setDefaultTimeout(20000)
  return { context, page, log: track(page, label) }
}

// 같은 맥락(같은 쿠키·같은 사이트 저장소)의 새 탭.
async function newTab(context, label) {
  const page = await context.newPage()
  page.setDefaultTimeout(20000)
  return { page, log: track(page, label) }
}

// 로그인 세션을 쓰는 페이지 내 호출(하네스). /api/auth/me의 sessionContext와 /api/auth/csrf의 토큰을 붙인다.
function harness(page) {
  const call = (method, path, body, extra = {}) => page.evaluate(async ([method, path, body, extra]) => {
    const headers = { Accept: 'application/json', 'X-Verify-Harness': '1', ...extra }
    if (method !== 'GET') {
      const me = await (await fetch('/api/auth/me', { headers: { Accept: 'application/json', 'X-Verify-Harness': '1' } })).json()
      const csrf = (await (await fetch('/api/auth/csrf', { headers: { Accept: 'application/json', 'X-Verify-Harness': '1' } })).json()).data
      headers['X-Session-Context'] = me.data?.sessionContext ?? ''
      headers[csrf.headerName] = csrf.token
    } else {
      const me = await (await fetch('/api/auth/me', { headers: { Accept: 'application/json', 'X-Verify-Harness': '1' } })).json()
      headers['X-Session-Context'] = me.data?.sessionContext ?? ''
    }
    if (body !== undefined && body !== null) headers['Content-Type'] = 'application/json'
    const response = await fetch(path, { method, headers, body: body === undefined || body === null ? undefined : JSON.stringify(body) })
    let parsed = null
    try { parsed = await response.json() } catch { /* 본문 없음 */ }
    return { status: response.status, body: parsed }
  }, [method, path, body, extra])
  const ok = async (method, path, body, extra) => {
    const res = await call(method, path, body, extra)
    assert.ok(res.status >= 200 && res.status < 300, method + ' ' + path + ' → ' + res.status + ' ' + JSON.stringify(res.body))
    return res.body.data
  }
  // multipart 업로드(사진): fields는 문자열 필드, file은 { name, type, base64 }. 로그인 세션·CSRF·세션 문맥을 붙인다.
  const form = (method, path, fields, file, extra = {}) => page.evaluate(async ([method, path, fields, file, extra]) => {
    const get = async (p) => (await (await fetch(p, { headers: { Accept: 'application/json', 'X-Verify-Harness': '1' } })).json()).data
    const me = await get('/api/auth/me'), csrf = await get('/api/auth/csrf')
    const data = new FormData()
    for (const [k, v] of Object.entries(fields)) data.append(k, v)
    data.append('file', await (await fetch('data:' + file.type + ';base64,' + file.base64)).blob(), file.name)
    const response = await fetch(path, { method, headers: { Accept: 'application/json', 'X-Verify-Harness': '1', 'X-Session-Context': me.sessionContext, [csrf.headerName]: csrf.token, ...extra }, body: data })
    return { status: response.status, body: await response.json() }
  }, [method, path, fields, file, extra])
  const state = () => ok('GET', '/api/onboarding')
  return { call, ok, state, form }
}

// 읽기 전용 DB 조회(SELECT만). 연결된 스키마가 V12 격리 스키마가 아니면 멈춘다. 비밀번호는 표준 입력으로만 넘긴다.
function dbRows(query) {
  const { execFileSync } = require('node:child_process')
  const os = require('node:os')
  const fs = require('node:fs')
  const path = require('node:path')
  if (!/^\s*SELECT\b/i.test(query)) throw new Error('read-only SELECT only')
  const file = path.join(os.tmpdir(), 'auth23-db-' + process.pid + '.js')
  fs.writeFileSync(file, [
    "if (session.runSql('SELECT DATABASE()').fetchOne()[0] !== '" + SCHEMA + "') throw new Error('not the auth isolated schema')",
    'const result = session.runSql(' + JSON.stringify(query) + ')',
    'const names = result.getColumns().map(c => c.getColumnLabel())',
    "println('ROWS' + JSON.stringify(result.fetchAll().map(row => Object.fromEntries(names.map((n, i) => [n, row[i]])))))",
  ].join('\n'))
  try {
    const out = execFileSync('mysqlsh', ['--js', '--uri', process.env.TEST_DB_USERNAME + '@127.0.0.1:3306/' + SCHEMA, '--passwords-from-stdin', '--file', file], { input: process.env.TEST_DB_PASSWORD, encoding: 'utf8' })
    return JSON.parse(out.split('ROWS').pop())
  } finally { fs.rmSync(file, { force: true }) }
}

// 서버의 인증 요청 제한(가입 IP당 5회/분, 로그인 IP당 10회/분)을 넘지 않도록 센다. 창은 서버 시계의 분 단위 고정 창이다.
const quota = { signup: 0, login: 0, window: -1 }
async function spend(kind, count = 1) {
  const limit = kind === 'signup' ? 5 : 10
  const nowWindow = () => Math.floor(Date.now() / 60000)
  if (quota.window !== nowWindow()) { quota.signup = 0; quota.login = 0; quota.window = nowWindow() }
  if (quota[kind] + count > limit) {
    const wait = 60000 - (Date.now() % 60000) + 1500
    console.log('  (요청 제한 창 대기 ' + Math.round(wait / 1000) + '초: ' + kind + ')')
    await sleep(wait)
    quota.signup = 0; quota.login = 0; quota.window = nowWindow()
  }
  quota[kind] += count
}

const uniq = (prefix) => (prefix + '-' + Date.now().toString(36).slice(-6) + Math.floor(Math.random() * 1296).toString(36)).toLowerCase()

// 화면 가입 → 화면 로그인. 가입 직후 로그인 화면에 안내가 보이는 것까지 확인한다.
async function signUpThroughUi(page, loginId, password = PASSWORD) {
  await spend('signup')
  await page.goto(BASE + '/signup')
  await page.getByLabel('아이디', { exact: true }).fill(loginId)
  await page.locator('#auth-password').fill(password)
  await page.locator('#auth-password-confirmation').fill(password)
  await page.getByRole('button', { name: '회원가입', exact: true }).click()
  await page.getByRole('status').filter({ hasText: '가입했어요' }).waitFor()
  assert.equal(new URL(page.url()).pathname, '/login')
}

async function logInThroughUi(page, loginId, password = PASSWORD) {
  await spend('login')
  if (new URL(page.url()).pathname !== '/login') await page.goto(BASE + '/login')
  await page.getByLabel('아이디', { exact: true }).fill(loginId)
  await page.locator('#auth-password').fill(password)
  await page.getByRole('button', { name: '로그인', exact: true }).click()
  await page.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
}

async function logOutThroughUi(page) {
  await page.getByRole('button', { name: '로그아웃', exact: true }).click()
  await page.waitForURL(BASE + '/login')
  await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
}

const pathOf = (page) => { const u = new URL(page.url()); return decodeURIComponent(u.pathname + u.search) }

module.exports = { BASE, SCHEMA, PASSWORD, assert, sleep, until, launch, open, newTab, track, harness, dbRows, spend, uniq, signUpThroughUi, logInThroughUi, logOutThroughUi, pathOf }
