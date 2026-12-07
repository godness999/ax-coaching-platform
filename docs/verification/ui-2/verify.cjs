// UI-2 인증 화면 디자인 검증(실제 Chromium + 모의 HTTP). 서버·DB·AI는 쓰지 않고 /api/** 응답을 이 파일이 대신한다.
// 모의 HTTP 검증이므로 실제 서버 인증(세션·CSRF·Argon2id) 검증이 아니다. 실서버 검증은 docs/verification/auth-frontend/ 도구를 쓴다.
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5190 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5190 SHOTS=<저장 폴더> node docs/verification/ui-2/verify.cjs
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')

const BASE = process.env.BASE || 'http://127.0.0.1:5190'
const SHOTS = process.env.SHOTS || path.join(process.env.TEMP || '.', 'ui2-shots')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
fs.mkdirSync(SHOTS, { recursive: true })
const PASSWORD = 'browser-auth-test-pw'
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }

const meta = { requestId: 'req-1', replayed: false }
const json = (status, body, headers = {}) => ({ status, contentType: 'application/json', headers, body: JSON.stringify(body) })
const ok = (status, data) => json(status, { data, meta })
const fail = (status, code, message, fieldErrors = [], headers) => json(status, { error: { code, message, fieldErrors, details: {} }, meta }, headers)
const account = { accountId: '1', loginId: 'tester', creatorProfileId: '1', sessionContext: '11111111-1111-1111-1111-111111111111' }

// 시나리오별로 바꿀 수 있는 모의 서버 상태
async function mock(page, state) {
  state.calls = []
  // Vite가 제공하는 /src/services/api/*.js 모듈은 건드리지 않고 실제 API 경로(/api/로 시작)만 대신 응답한다.
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const url = new URL(route.request().url())
    const key = route.request().method() + ' ' + url.pathname
    state.calls.push(key)
    if (key === 'GET /api/auth/csrf') return route.fulfill(ok(200, { headerName: 'X-CSRF-TOKEN', token: 'tok123' }))
    if (key === 'GET /api/auth/me') {
      if (state.meDelay) await sleep(state.meDelay)
      if (state.meFail) return route.fulfill(fail(500, 'INTERNAL_ERROR', '서버가 응답하지 못했어요.'))
      return route.fulfill(state.loggedIn ? ok(200, account) : fail(401, 'UNAUTHENTICATED', '로그인이 필요해요.'))
    }
    if (key === 'POST /api/auth/signup') {
      const { sessionContext: _omit, ...created } = account
      return route.fulfill(state.signup ? state.signup() : ok(201, created))
    }
    if (key === 'POST /api/auth/login') {
      if (state.loginDelay) await sleep(state.loginDelay)
      if (state.login) return route.fulfill(state.login())
      state.loggedIn = true
      return route.fulfill(ok(200, account))
    }
    return route.fulfill(fail(404, 'NOT_FOUND', '모의 서버에 없는 요청'))
  })
}

async function style(page, selector, props) {
  return page.locator(selector).first().evaluate((el, list) => { const s = getComputedStyle(el); return Object.fromEntries(list.map((p) => [p, s[p]])) }, props)
}
const noHorizontalScroll = (page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)

async function main() {
  const browser = await chromium.launch({ executablePath: EXE, headless: true })
  try {
    // ---- 디자인 값: 두 크기 × 로그인·회원가입 ----
    for (const [w, h] of [[1280, 720], [390, 844]]) {
      for (const route of ['/login', '/signup']) {
        const ctx = await browser.newContext({ viewport: { width: w, height: h } })
        const page = await ctx.newPage()
        await mock(page, {})
        await page.goto(BASE + route)
        await page.getByRole('heading', { level: 1 }).waitFor()
        await page.evaluate(() => document.fonts.ready)
        const label = `${w}x${h} ${route}`
        const main_ = await style(page, '[data-depth-theme=onboarding]', ['backgroundColor', 'backgroundImage'])
        assert.equal(await page.locator('main').evaluate((el) => el.closest('[data-depth-theme]')?.getAttribute('data-depth-theme')) /* UI-R2: 테마는 main을 감싼 화면 루트에 있다 */, 'onboarding')
        assert.equal(main_.backgroundColor, 'rgb(28, 42, 49)', label + ' bg')
        assert.equal(main_.backgroundImage, 'none', label + ' bg image')
        assert.equal(await page.evaluate(() => document.documentElement.getAttribute('data-depth-theme') ?? document.body.getAttribute('data-depth-theme')), null, 'no global theme')
        assert.equal((await style(page, 'main img', ['filter'])).filter, 'invert(1)', label + ' logo white')
        const font = await style(page, 'h1', ['fontFamily', 'textAlign'])
        assert.match(font.fontFamily, /SUITE/i, label + ' font')
        assert.equal(await page.evaluate(() => document.fonts.check('16px SUITE')), true, 'SUITE loaded')
        assert.equal(font.textAlign, 'center')
        const btn = await style(page, 'form button[type=submit]', ['backgroundColor', 'color', 'height'])
        assert.equal(btn.backgroundColor, 'rgb(255, 255, 255)', label + ' button bg')
        assert.equal(btn.color, 'rgb(20, 42, 52)', label + ' button text')
        assert.ok(parseFloat(btn.height) >= 44, label + ' button height ' + btn.height)
        const input = await style(page, 'input[name=loginId]', ['height'])
        assert.ok(parseFloat(input.height) >= 44, label + ' input height')
        const box = await page.locator('form').boundingBox()
        assert.ok(Math.abs(box.x + box.width / 2 - w / 2) < 2, label + ' centered x')
        // UI-R2: 폼 폭은 원본 격자의 본문 슬롯 폭(1280에서 500px)을 따른다. 이전 시안의 448px 상한 대신 슬롯 폭 안인지 본다.
        assert.ok(box.width <= 520, label + ' form within the content slot ' + box.width)
        assert.ok(await noHorizontalScroll(page), label + ' no horizontal scroll')
        if (route === '/login') {
          const logo = await page.locator('main img').boundingBox()
          const link = await page.locator('main p a').boundingBox()
          const mid = (logo.y + link.y + link.height) / 2
          assert.ok(Math.abs(mid - h / 2) < h * 0.12, label + ' vertically centered ' + mid)
        }
        await page.screenshot({ path: path.join(SHOTS, `${w}x${h}${route.replace('/', '-')}.png`) })
        // 포커스 상태: 밝은 표면·어두운 글자, 눈 아이콘도 어두운 색
        await page.locator('input[name=password]').focus()
        await sleep(500) // 입력란 전환(transition)이 끝나길 기다린다
        const focus = await style(page, 'input[name=password]', ['backgroundColor', 'color'])
        assert.equal(focus.backgroundColor, 'rgb(255, 255, 255)')
        assert.equal(focus.color, 'rgb(20, 42, 52)')
        assert.equal((await style(page, 'input[name=password] + button', ['color'])).color, 'rgb(20, 42, 52)', 'eye icon on focus')
        await page.locator('input[name=password]').fill('x')
        await page.screenshot({ path: path.join(SHOTS, `${w}x${h}${route.replace('/', '-')}-focus.png`) })
        await page.locator('input[name=loginId]').focus()
        await sleep(500)
        assert.notEqual((await style(page, 'input[name=password] + button', ['color'])).color, 'rgb(20, 42, 52)', 'eye icon unfocused is light')
        pass(`디자인 ${label}: 배경 #1C2A31·테마 범위·흰 로고·SUITE·버튼·44px·중앙·가로 스크롤 없음·포커스 대비`)
        await ctx.close()
      }
    }

    // ---- 기능(모의 HTTP) ----
    const ctx = await browser.newContext({ viewport: { width: 1280, height: 720 } })
    const page = await ctx.newPage()
    const state = {}
    await mock(page, state)
    const field = (name) => page.getByLabel(name, { exact: true })
    const post = (p) => state.calls.filter((c) => c === 'POST ' + p).length

    // 1·2 비인증 → 로그인, 이동 링크
    await page.goto(BASE + '/work')
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    assert.equal(new URL(page.url()).pathname, '/login')
    await page.getByRole('link', { name: '회원가입' }).click()
    await page.getByRole('heading', { level: 1, name: '회원가입', exact: true }).waitFor()
    await page.getByRole('link', { name: '로그인' }).click()
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    pass('비인증 접속은 /login, 로그인 ↔ 회원가입 이동 링크')

    // 5 비밀번호 보기·숨기기: 제출되지 않는다
    await field('아이디').fill('tester')
    await field('비밀번호').fill(PASSWORD)
    const eye = page.getByRole('button', { name: '비밀번호 보기' })
    assert.equal(await field('비밀번호').getAttribute('type'), 'password')
    assert.equal(await eye.getAttribute('aria-controls'), 'auth-password')
    await eye.click()
    assert.equal(await field('비밀번호').getAttribute('type'), 'text')
    await page.getByRole('button', { name: '비밀번호 숨기기' }).click()
    assert.equal(await field('비밀번호').getAttribute('type'), 'password')
    await eye.focus()
    await page.keyboard.press('Enter')
    assert.equal(await field('비밀번호').getAttribute('type'), 'text')
    assert.equal(post('/api/auth/login'), 0, 'toggle never submits')
    assert.equal(await field('비밀번호').inputValue(), PASSWORD)
    await page.screenshot({ path: path.join(SHOTS, 'login-password-shown.png') })
    pass('비밀번호 보기·숨기기(클릭·키보드), aria 유지, 제출 없음, 입력값 유지')

    // 6 잘못된 입력 오류·포커스
    await page.goto(BASE + '/signup')
    await page.getByRole('heading', { level: 1, name: '회원가입', exact: true }).waitFor()
    await page.getByRole('button', { name: '회원가입', exact: true }).click()
    await page.getByText('아이디를 입력해 주세요.').waitFor()
    assert.equal(await page.evaluate(() => document.activeElement?.getAttribute('name')), 'loginId')
    assert.equal(await field('아이디').getAttribute('aria-invalid'), 'true')
    // 7 비밀번호 확인 불일치
    await field('아이디').fill('tester')
    await page.locator('#auth-password').fill(PASSWORD)
    await page.locator('#auth-password-confirmation').fill(PASSWORD + 'x')
    await page.getByRole('button', { name: '회원가입', exact: true }).click()
    await page.getByText('일치하지 않아요').waitFor()
    assert.equal(post('/api/auth/signup'), 0)
    await page.locator('#auth-password-confirmation').focus()
    await page.locator('input[name=loginId]').focus()
    await sleep(500)
    // UI-R2: 원본 격자의 오류 입력은 분홍 테두리 대신 흰색 테두리와 2px 흰 윤곽(색만으로 구분하지 않음)이고 오류 문구가 함께 보인다.
    const invalid = await style(page, 'input[name=passwordConfirmation]', ['borderTopColor', 'outlineStyle', 'outlineWidth'])
    assert.equal(invalid.borderTopColor, 'rgb(255, 255, 255)')
    assert.ok(invalid.outlineStyle === 'solid' && invalid.outlineWidth === '2px', 'invalid field outline ' + JSON.stringify(invalid))
    assert.equal((await style(page, 'input[name=passwordConfirmation]', ['borderTopWidth'])).borderTopWidth, '1px')
    await page.screenshot({ path: path.join(SHOTS, 'signup-errors.png') })
    pass('빈 입력 오류와 첫 오류 칸 포커스, 비밀번호 확인 불일치(요청 0건), 오류 테두리 색')

    // 9 중복 아이디
    state.signup = () => fail(409, 'LOGIN_ID_TAKEN', '이미 사용 중', [])
    await page.locator('#auth-password-confirmation').fill(PASSWORD)
    await page.getByRole('button', { name: '회원가입', exact: true }).click()
    await page.getByText('이미 사용 중인 아이디입니다.').waitFor()
    assert.equal(post('/api/auth/signup'), 1)
    pass('중복 아이디 오류 표시, 입력 유지')

    // 긴 오류 문구 줄바꿈
    const long = '아'.repeat(200)
    state.signup = () => fail(422, 'VALIDATION_FAILED', 'x', [{ field: 'loginId', code: 'X', message: long }])
    await page.getByRole('button', { name: '회원가입', exact: true }).click()
    await page.getByText(long).waitFor()
    assert.ok(await noHorizontalScroll(page), 'long error wraps')
    pass('긴 오류 문구 줄바꿈(가로 스크롤 없음)')

    // 8 가입 성공 → /login 안내
    state.signup = null
    await field('아이디').fill('tester')
    await page.getByRole('button', { name: '회원가입', exact: true }).click()
    await page.getByRole('status').filter({ hasText: '가입했어요' }).waitFor()
    assert.equal(new URL(page.url()).pathname, '/login')
    assert.equal((await style(page, '[role=status]', ['color'])).color, 'rgb(255, 255, 255)') // UI-R2: 캔버스 안 글자는 원본처럼 흰색, 가입 안내는 role=status와 문구로 알린다
    assert.equal(post('/api/auth/login'), 0, 'no auto login')
    await page.screenshot({ path: path.join(SHOTS, 'login-signup-complete.png') })
    pass('가입 성공 → /login 이동·가입 안내(자동 로그인 요청 0건)')

    // 10·429·500
    await field('아이디').fill('tester')
    await field('비밀번호').fill(PASSWORD)
    state.login = () => fail(401, 'INVALID_CREDENTIALS', 'x')
    await page.getByRole('button', { name: '로그인', exact: true }).click()
    await page.getByRole('alert').filter({ hasText: '아이디 또는 비밀번호를 확인해 주세요.' }).waitFor()
    assert.equal((await style(page, '[role=alert]', ['color'])).color, 'rgb(255, 255, 255)') // UI-R2: 캔버스 안 글자는 원본처럼 흰색, 오류는 role=alert와 문구로 알린다
    await page.screenshot({ path: path.join(SHOTS, 'login-error.png') })
    state.login = () => fail(429, 'RATE_LIMITED', 'x', [], { 'Retry-After': '30' })
    await page.getByRole('button', { name: '로그인', exact: true }).click()
    await page.getByRole('alert').filter({ hasText: '30초 뒤 다시 시도' }).waitFor()
    state.login = () => fail(500, 'INTERNAL_ERROR', '서버 오류가 났어요. 잠시 뒤 다시 시도해 주세요.')
    await page.getByRole('button', { name: '로그인', exact: true }).click()
    await page.getByRole('alert').filter({ hasText: '서버 오류가 났어요' }).waitFor()
    pass('로그인 실패(401)·요청 제한(429, 30초)·서버 오류 안내')

    // 12 요청 중 중복 제출 방지 + 11 성공 후 로그인 화면 이탈(진입 정책은 기존 그대로)
    state.login = null
    state.loginDelay = 900
    const before = post('/api/auth/login')
    await page.getByRole('button', { name: '로그인', exact: true }).click()
    const busy = page.getByRole('button', { name: '로그인 중…' })
    await busy.waitFor()
    assert.equal(await busy.isDisabled(), true)
    await busy.click({ force: true, timeout: 400 }).catch(() => {})
    await page.screenshot({ path: path.join(SHOTS, 'login-busy.png') })
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor({ state: 'detached', timeout: 10000 })
    assert.equal(post('/api/auth/login') - before, 1, 'one login request')
    assert.notEqual(new URL(page.url()).pathname, '/login')
    pass('요청 중 버튼 비활성·중복 클릭 요청 1건, 성공 뒤 로그인 화면 이탈(경로 ' + new URL(page.url()).pathname + ')')
    await ctx.close()

    // 13 로그인 상태 확인 중·확인 실패·다시 확인하기
    const ctx2 = await browser.newContext({ viewport: { width: 390, height: 844 } })
    const p2 = await ctx2.newPage()
    const s2 = { meDelay: 800, meFail: true }
    await mock(p2, s2)
    await p2.goto(BASE + '/login')
    await p2.getByRole('heading', { level: 1, name: '로그인 상태 확인', exact: true }).waitFor()
    assert.equal((await style(p2, '[data-depth-theme=onboarding]', ['backgroundColor'])).backgroundColor, 'rgb(28, 42, 49)')
    assert.equal(await p2.locator('main').evaluate((el) => el.closest('[data-depth-theme]')?.getAttribute('data-depth-theme')) /* UI-R2: 테마는 main을 감싼 화면 루트에 있다 */, 'onboarding')
    await p2.screenshot({ path: path.join(SHOTS, 'auth-checking.png') })
    await p2.getByRole('heading', { level: 1, name: '로그인 상태를 확인하지 못했어요' }).waitFor()
    assert.equal(await p2.locator('main').evaluate((el) => el.closest('[data-depth-theme]')?.getAttribute('data-depth-theme')) /* UI-R2: 테마는 main을 감싼 화면 루트에 있다 */, 'onboarding')
    const retry = p2.getByRole('button', { name: '다시 확인하기' })
    const rb = await style(p2, 'main button', ['backgroundColor', 'color'])
    assert.equal(rb.backgroundColor, 'rgb(255, 255, 255)')
    assert.ok(await noHorizontalScroll(p2))
    await p2.screenshot({ path: path.join(SHOTS, 'auth-check-failed.png') })
    s2.meFail = false
    s2.meDelay = 0
    await retry.click()
    await p2.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    pass('로그인 상태 확인 중·실패 화면에 같은 테마, 다시 확인하기로 로그인 화면 복귀')
    await ctx2.close()

    // 낮은 화면 높이(회원가입)
    for (const [w, h] of [[390, 640], [1280, 360]]) {
      const c3 = await browser.newContext({ viewport: { width: w, height: h } })
      const p3 = await c3.newPage()
      await mock(p3, {})
      await p3.goto(BASE + '/signup')
      await p3.getByRole('heading', { level: 1, name: '회원가입', exact: true }).waitFor()
      const top = await p3.locator('main img').boundingBox()
      assert.ok(top.y >= 0, `${w}x${h} logo not clipped at top (y=${top.y})`)
      const sh = await p3.evaluate(() => document.documentElement.scrollHeight)
      await p3.getByRole('button', { name: '회원가입', exact: true }).scrollIntoViewIfNeeded()
      const sb = await p3.getByRole('button', { name: '회원가입', exact: true }).boundingBox()
      assert.ok(sb.y >= 0 && sb.y + sb.height <= h + 0.5, `${w}x${h} submit reachable (y=${sb.y})`)
      assert.ok(await noHorizontalScroll(p3))
      await p3.screenshot({ path: path.join(SHOTS, `signup-${w}x${h}-scrolled.png`) })
      pass(`낮은 화면 ${w}x${h}: 상단 로고 잘림 없음·제출 버튼 스크롤로 접근(문서 높이 ${sh})`)
      await c3.close()
    }
    console.log(`\nALL PASS (${passed} scenarios)`)
  } finally { await browser.close() }
}
main().catch((e) => { console.error('FAIL', e); process.exit(1) })
