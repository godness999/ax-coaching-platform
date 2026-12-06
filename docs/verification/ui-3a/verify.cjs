// UI-3A 온보딩 시작 화면·문답 공통 레이아웃 디자인 검증(실제 Chromium + 모의 HTTP). 서버·DB·AI는 쓰지 않고 /api/** 응답을 이 파일이 대신한다.
// 모의 HTTP 검증이므로 실제 서버 인증·저장(세션·CSRF·MySQL) 검증이 아니다. 실서버 통합 검증은 UI-7에서 docs/verification/auth-frontend/ 도구로 한다.
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5191 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5191 SHOTS=<저장 폴더> node docs/verification/ui-3a/verify.cjs
// 스크린샷은 저장소 밖(SHOTS)에 둔다. 저장소에는 검증 스크립트·기록만 추적한다.
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')
const fixture = require('../server-entry/fixture.cjs')

const BASE = process.env.BASE || 'http://127.0.0.1:5191'
const SHOTS = process.env.SHOTS || path.join(process.env.TEMP || '.', 'ui3a-shots')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
fs.mkdirSync(SHOTS, { recursive: true })
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }

const meta = { requestId: 'req-1', replayed: false }
const json = (status, body) => ({ status, contentType: 'application/json', body: JSON.stringify(body) })
const ok = (status, data) => json(status, { data, meta })
const fail = (status, code, message) => json(status, { error: { code, message, fieldErrors: [], details: {} }, meta })
const account = { accountId: '1', loginId: 'tester', creatorProfileId: '1', sessionContext: '11111111-1111-1111-1111-111111111111' }
const hash = 'a'.repeat(64)
const time = '2026-12-06T00:00:00.000000Z'

// 모의 D-ON-01. 프로필·진행 위치·ABOUT 정리 확인에 따라 status를 API 7.1 규칙대로 다시 계산한다.
function onboarding(state) {
  const data = fixture().data
  Object.assign(data.profile, state.profile, { version: String(state.profileVersion) })
  Object.assign(data.progress, state.progress)
  const aboutReady = !!(state.profile.creatorName?.trim() && state.profile.workField?.trim())
  const accepted = aboutReady && state.aboutAccepted
  data.checkpoints[0] = accepted
    ? { stageKey: 'ABOUT', version: '1', status: 'ACCEPTED', sections: [{ heading: '작가 소개', body: '정리' }], inputHash: hash, builtAt: time, acceptedAt: time, acceptedResultId: '1', currentInputHash: hash }
    : data.checkpoints[0]
  const stages = data.status.stages
  stages[0] = { stageKey: 'ABOUT', ready: aboutReady, checkpointStatus: accepted ? 'ACCEPTED' : 'NOT_BUILT' }
  const first = stages.find((s) => !s.ready || s.checkpointStatus !== 'ACCEPTED')
  data.status.firstBlocked = { stageKey: first.stageKey, reason: first.ready ? 'NOT_ACCEPTED' : 'NOT_READY' }
  return data
}

function newState(extra = {}) {
  return { loggedIn: true, profile: {}, profileVersion: 0, progress: {}, aboutAccepted: false, calls: [], ...extra }
}

async function mock(page, state) {
  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const key = request.method() + ' ' + url.pathname
    state.calls.push(key)
    if (key === 'GET /api/auth/csrf') return route.fulfill(ok(200, { headerName: 'X-CSRF-TOKEN', token: 'tok123' }))
    if (key === 'GET /api/auth/me') return route.fulfill(state.loggedIn ? ok(200, account) : fail(401, 'UNAUTHENTICATED', '로그인이 필요해요.'))
    if (key === 'POST /api/auth/logout') return route.fulfill(state.logoutFail ? fail(500, 'INTERNAL_ERROR', state.logoutFail) : { status: 204, body: '' })
    if (key === 'GET /api/onboarding') {
      if (state.onboardingDelay) await sleep(state.onboardingDelay)
      if (state.onboardingFail) return route.fulfill(fail(500, 'INTERNAL_ERROR', '서버가 응답하지 못했어요. ' + 'x'.repeat(80)))
      return route.fulfill(ok(200, onboarding(state)))
    }
    if (key === 'PUT /api/onboarding/progress') {
      if (state.progressFail) return route.fulfill(fail(500, 'INTERNAL_ERROR', '위치를 저장하지 못했어요.'))
      const body = request.postDataJSON()
      Object.assign(state.progress, { ...body, positions: { ...(state.progress.positions || { ABOUT: null, START: null, BRAND: null, DESIGN: null }), ...body.positions } })
      const { lastQuestionPath = null, brandIntroSeen = false, positions } = state.progress
      return route.fulfill(ok(200, { lastQuestionPath, brandIntroSeen, positions: { ABOUT: null, START: null, BRAND: null, DESIGN: null, ...positions }, positionUpdatedAt: time }))
    }
    if (key === 'PATCH /api/creator-profile') {
      const { expectedVersion: _v, ...changes } = request.postDataJSON()
      Object.assign(state.profile, changes)
      state.profileVersion += 1
      return route.fulfill(ok(200, { ...onboarding(state).profile }))
    }
    return route.fulfill(fail(404, 'NOT_FOUND', '모의 서버에 없는 요청'))
  })
}

async function open(browser, size, state, options = {}) {
  const context = await browser.newContext({ viewport: { width: size[0], height: size[1] }, ...options })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (error) => errors.push(error.message))
  await mock(page, state)
  return { context, page, errors }
}

const style = (page, selector, props) => page.locator(selector).first().evaluate((el, list) => { const s = getComputedStyle(el); return Object.fromEntries(list.map((p) => [p, s[p]])) }, props)
const noHorizontalScroll = (page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)
const opacity = (page, selector) => page.locator(selector).first().evaluate((el) => Number(getComputedStyle(el).opacity))
async function until(check, message, timeout = 8000) {
  const end = Date.now() + timeout
  while (Date.now() < end) { if (await check()) return; await sleep(60) }
  assert.fail('timeout: ' + message)
}
// 프레임 안 내용(자식들)의 세로·가로 중심. 숨겨진 프레임도 배치는 그대로라 측정할 수 있다.
const contentCenter = (page, selector) => page.locator(selector).first().evaluate((frame) => {
  // 크기가 없는 자식(줄바꿈 br, 비어 있는 알림 영역)은 내용이 아니므로 제외한다.
  const rects = [...frame.querySelectorAll(':scope > *')].map((el) => el.getBoundingClientRect()).filter((r) => r.width > 0 && r.height > 0)
  const box = rects.length ? rects : [frame.getBoundingClientRect()]
  const top = Math.min(...box.map((r) => r.top)), bottom = Math.max(...box.map((r) => r.bottom))
  const left = Math.min(...box.map((r) => r.left)), right = Math.max(...box.map((r) => r.right))
  return { x: (left + right) / 2, y: (top + bottom) / 2 }
})

const sizes = [['pc', [1280, 720]], ['mobile', [390, 844]], ['short', [390, 640]]]
// UI-R2: 프레임은 GridSlot 바깥 요소(data-welcome-frame)이며 로고 클래스는 그 안쪽 요소에 있다.
const frames = { logo: '[data-welcome-frame=logo]', title: '[data-welcome-frame=title]', description: '[data-welcome-frame=description]', finale: '[data-welcome-frame=finale]' }

async function main() {
  const browser = await chromium.launch({ executablePath: EXE, headless: true })
  try {
    for (const [name, size] of sizes) {
      // ---- 1. 시작 화면: 테마·폰트·차례 표시·중심·버튼 ----
      const state = newState()
      const { context, page, errors } = await open(browser, size, state)
      await page.goto(BASE + '/questions/welcome')
      await page.getByRole('link', { name: '작가님 이야기 시작하기' }).waitFor({ state: 'attached' })
      await page.evaluate(() => document.fonts.ready)
      const shell = page.locator('[data-welcome=true]')
      assert.equal(await shell.getAttribute('data-depth-theme'), 'onboarding', name + ' shell theme')
      const bg = await style(page, '[data-welcome=true]', ['backgroundColor', 'backgroundImage', 'color'])
      assert.equal(bg.backgroundColor, 'rgb(28, 42, 49)', name + ' canvas')
      assert.equal(bg.backgroundImage, 'none')
      assert.equal(bg.color, 'rgb(255, 255, 255)')
      assert.equal(await page.evaluate(() => [document.documentElement, document.body].map((el) => el.getAttribute('data-depth-theme'))).then((v) => v.join()), ',', name + ' no global theme')
      assert.equal(await page.evaluate(() => document.fonts.check('16px SUITE')), true)
      const h1 = await style(page, 'h1', ['fontFamily', 'fontSize', 'fontWeight', 'textAlign'])
      assert.match(h1.fontFamily, /SUITE/i)
      assert.equal(h1.fontWeight, '700')
      if (name === 'pc') assert.equal(h1.fontSize, '40px')
      assert.ok(parseFloat(h1.fontSize) >= 28, name + ' title size ' + h1.fontSize)
      // 로고는 흰색, 글자 부분만 보여 기호가 두 번 나오지 않는다.
      assert.equal((await style(page, frames.logo + ' img', ['filter'])).filter, 'invert(1)')
      const wordmark = await page.locator('[class*=wordmark]').evaluate((el) => ({ w: el.getBoundingClientRect().width, h: el.getBoundingClientRect().height, overflow: getComputedStyle(el).overflow }))
      assert.ok(Math.abs(wordmark.w / wordmark.h - 3597 / 466) < 0.05, name + ' wordmark ratio')
      assert.equal(await page.locator('h1').evaluate((el) => { el.focus(); return document.activeElement === el ? getComputedStyle(el).outlineStyle : 'not-focused' }), 'none', 'title focus ring hidden')
      pass(name + ' welcome theme/font/logo')

      // 프레임이 차례로 나타난다(로고 → 제목 → 설명 → 시작 묶음). 아직 나타나지 않은 프레임은 투명이고 초점·낭독 순서는 유지된다.
      await until(async () => await opacity(page, frames.logo) > 0.9, 'logo frame shows')
      assert.ok(await opacity(page, frames.finale) < 0.5 && await opacity(page, frames.title) < 0.5, name + ' only the logo shows first')
      await until(async () => await opacity(page, frames.title) > 0.9 && await opacity(page, frames.logo) < 0.1, 'title frame replaces the logo', 4000)
      await until(async () => await opacity(page, frames.description) > 0.9 && await opacity(page, frames.title) < 0.1, 'description frame', 4000)
      await until(async () => await opacity(page, frames.finale) === 1 && await opacity(page, frames.description) < 0.1, 'finale stays', 4000)
      pass(name + ' welcome frames in sequence')

      // 네 프레임의 내용 중심이 같다(프레임 크기가 달라도 한 점에 겹친다).
      const centers = await Promise.all(Object.values(frames).map((selector) => contentCenter(page, selector)))
      for (const c of centers) assert.ok(Math.abs(c.x - centers[0].x) <= 1 && Math.abs(c.y - centers[3].y) <= 1.5, name + ' frame centers ' + JSON.stringify(centers))
      pass(name + ' frames share one center')

      const start = page.getByRole('link', { name: '작가님 이야기 시작하기' })
      const startStyle = await start.evaluate((el) => { const s = getComputedStyle(el); const r = el.getBoundingClientRect(); return { bg: s.backgroundColor, color: s.color, h: r.height, w: r.width } })
      assert.equal(startStyle.bg, 'rgb(255, 255, 255)')
      assert.equal(startStyle.color, 'rgb(20, 42, 52)')
      // UI-R2: 캔버스 축소로 보이는 높이는 줄지만 누르는 영역(::before)은 44px 이상이다. 중심 위·아래 21px 지점의 누르기가 같은 링크에 닿는지 본다.
      const hit44 = await start.evaluate((el) => { const r = el.getBoundingClientRect(); const cx = r.x + r.width / 2, cy = r.y + r.height / 2; return [-21, 21].every((dy) => { const t = document.elementFromPoint(cx, cy + dy); return t === el || el.contains(t) }) })
      assert.ok(hit44, name + ' start hit area >= 44px (visible ' + startStyle.h + ')')
      assert.ok(await noHorizontalScroll(page), name + ' no horizontal scroll')
      const doc = await page.evaluate(() => ({ s: document.documentElement.scrollHeight, c: document.documentElement.clientHeight }))
      if (name !== 'short') assert.ok(doc.s <= doc.c, name + ' welcome fits one screen ' + JSON.stringify(doc))
      await start.scrollIntoViewIfNeeded()
      const box = await start.boundingBox()
      assert.ok(box && box.y >= 0 && box.y + box.height <= size[1] && box.x >= 0 && box.x + box.width <= size[0], name + ' start button reachable ' + JSON.stringify(box))
      pass(name + ' start button reachable, 44px, no horizontal scroll' + (name === 'short' ? ' (scrolls)' : ', fits one screen'))
      if (name !== 'short') await page.screenshot({ path: path.join(SHOTS, `welcome-${name}.png`) })

      // 시작 버튼 → 첫 문답(기존 이동 유지)
      await start.click()
      await page.waitForURL('**/questions/about?step=0')
      assert.ok(errors.length === 0, 'page errors: ' + errors.join('|'))
      pass(name + ' start → /questions/about?step=0')

      // ---- 2. 문답 공통 레이아웃 ----
      await page.getByRole('heading', { level: 1, name: /어떤 이름으로/ }).waitFor()
      assert.equal(await page.locator('[data-depth-theme=onboarding]').first().getAttribute('data-welcome'), null)
      assert.equal((await style(page, '[data-depth-theme=onboarding]', ['backgroundColor'])).backgroundColor, 'rgb(28, 42, 49)')
      const q = await style(page, 'h1', ['fontSize', 'lineHeight', 'color', 'textAlign', 'fontWeight'])
      assert.equal(q.color, 'rgb(255, 255, 255)')
      assert.equal(q.textAlign, 'center')
      assert.equal(q.fontSize, size[0] >= 768 ? '32px' : '24px')
      assert.equal(q.lineHeight, size[0] >= 768 ? '40px' : '30px')
      const stages = page.getByRole('navigation', { name: '브랜드 준비 과정' }).getByRole('link')
      assert.equal(await stages.count(), 5)
      assert.equal(await stages.nth(0).getAttribute('aria-current'), 'step')
      // UI-R2: 단계 링크는 원본처럼 보이는 높이가 작고(축소 시 더 작음) 누르는 영역(::after)이 44px 이상이다. 중심 위·아래 21px 지점 누르기가 같은 링크에 닿는지 본다.
      for (let i = 0; i < 5; i += 1) assert.ok(await stages.nth(i).evaluate((el) => { const r = el.getBoundingClientRect(); const cx = r.x + r.width / 2, cy = r.y + r.height / 2; return [-21, 21].every((dy) => { const t = document.elementFromPoint(cx, cy + dy); return t === el || el.contains(t) }) }), 'stage hit area ' + i)
      const top = await page.getByRole('navigation', { name: '브랜드 준비 과정' }).textContent() // UI-R2: 현재 위치는 진행 표시 아래 줄에 보인다.
      assert.match(top, /작가님 소개/)
      assert.match(top, /1 \/ 7/)
      assert.ok(await noHorizontalScroll(page), name + ' about no horizontal scroll')
      // 건너뛰기 링크는 반투명이 아닌 주요 버튼 색으로 보인다.
      await page.locator('.skip-link').focus()
      const skip = await page.locator('.skip-link').evaluate((el) => { const s = getComputedStyle(el); return { bg: s.backgroundColor, color: s.color, y: el.getBoundingClientRect().top } })
      assert.equal(skip.bg, 'rgb(255, 255, 255)')
      assert.equal(skip.color, 'rgb(20, 42, 52)')
      assert.ok(skip.y >= 0)
      pass(name + ' question layout: theme, title 32/24, five stages, skip link')

      // 입력·저장·이전/다음 이동 조건 유지: 필수 입력이 없으면 이동하지 않고, 입력하면 저장 뒤 이동한다.
      const next = page.getByRole('button', { name: '작품 이야기로' })
      await next.click()
      assert.match(page.url(), /step=0/)
      await page.locator('[name=artistName]').fill('유기 명장')
      await page.locator('[name=workField]').fill('유기 공예')
      await next.click()
      await page.waitForURL('**/questions/about?step=1')
      assert.ok(state.calls.includes('PATCH /api/creator-profile'), 'profile saved before moving')
      assert.equal(state.profile.creatorName, '유기 명장')
      await page.getByRole('button', { name: '이전으로' }).click()
      await page.waitForURL('**/questions/about?step=0')
      assert.equal(await page.locator('[name=artistName]').inputValue(), '유기 명장')
      assert.equal(await page.locator('[name=workField]').inputValue(), '유기 공예')
      assert.ok(state.calls.includes('PUT /api/onboarding/progress'), 'position remembered')
      pass(name + ' input/save/prev-next conditions kept')
      if (name !== 'short') await page.screenshot({ path: path.join(SHOTS, `question-${name}.png`) })

      // 다음 단계(ABOUT 정리 확인 완료) 화면에서 지나온 단계 표시와 현재 단계 표시
      state.aboutAccepted = true
      await page.goto(BASE + '/questions/start?q=0')
      await page.getByRole('navigation', { name: '브랜드 준비 과정' }).waitFor()
      const second = page.getByRole('navigation', { name: '브랜드 준비 과정' }).getByRole('link')
      assert.equal(await second.nth(1).getAttribute('aria-current'), 'step')
      // UI-R2: 원본 진행 표시는 현재 단계만 구분한다(지나온 단계 표시 data-passed 없음).
      assert.equal(await second.nth(0).getAttribute('aria-current'), null)
      assert.match(await page.getByRole('navigation', { name: '브랜드 준비 과정' }).textContent(), /처음 이야기/)
      assert.ok(await noHorizontalScroll(page))
      pass(name + ' progress marker follows the stage')
      await context.close()
    }

    // ---- 3. 이전 입력이 있는 계정: 이어하기 (모바일·PC 대표 하나) ----
    {
      const state = newState({ profile: { creatorName: '유기 명장', workField: '유기 공예' }, profileVersion: 2, progress: { lastQuestionPath: '/questions/about?step=1', positions: { ABOUT: '?step=1', START: null, BRAND: null, DESIGN: null } } })
      const { context, page } = await open(browser, [390, 844], state)
      await page.goto(BASE + '/questions/welcome')
      const resume = page.getByRole('link', { name: '작가님 이야기 이어하기' })
      await resume.waitFor({ state: 'attached' })
      await until(async () => await opacity(page, frames.finale) === 1, 'finale shows')
      await page.screenshot({ path: path.join(SHOTS, 'welcome-resume-mobile.png') })
      await resume.click()
      await page.waitForURL(/\/questions\/(about|checkpoint)/)
      assert.doesNotMatch(page.url(), /welcome/)
      pass('resume button text and move kept')
      await context.close()
    }

    // ---- 4. 키보드와 모션 감소 ----
    {
      const { context, page } = await open(browser, [1280, 720], newState())
      await page.goto(BASE + '/questions/welcome')
      // 문답을 불러오는 동안에도 h1이 있으므로 시작 링크가 생긴 뒤(= 시작 화면이 열린 뒤)부터 잰다.
      await page.getByRole('link', { name: '작가님 이야기 시작하기' }).waitFor({ state: 'attached' })
      const started = Date.now()
      for (let i = 0; i < 6; i += 1) {
        await page.keyboard.press('Tab')
        if (await page.evaluate(() => document.activeElement?.tagName === 'A' && /작가님 이야기/.test(document.activeElement.textContent))) break
      }
      assert.match(await page.evaluate(() => document.activeElement.textContent), /작가님 이야기 시작하기/)
      await sleep(80)
      assert.ok(Date.now() - started < 3500, 'keyboard focus reached the start button before the finale would appear')
      assert.equal(await opacity(page, frames.finale), 1, 'keyboard focus shows the start group at once')
      assert.equal(await opacity(page, frames.logo), 0)
      assert.ok(await page.locator(':focus-visible').evaluate((el) => getComputedStyle(el).outlineStyle !== 'none'), 'visible focus ring')
      pass('keyboard: start button gets focus and the finale is visible immediately')
      await context.close()
    }
    {
      const { context, page } = await open(browser, [390, 844], newState(), { reducedMotion: 'reduce' })
      await page.goto(BASE + '/questions/welcome')
      await page.getByRole('link', { name: '작가님 이야기 시작하기' }).waitFor()
      await sleep(150)
      for (const selector of Object.values(frames)) assert.equal(await opacity(page, selector), 1, 'reduced motion ' + selector)
      const rect = await page.getByRole('link', { name: '작가님 이야기 시작하기' }).boundingBox()
      assert.ok(rect.y + rect.height <= 844, 'start button is on the first screen with reduced motion')
      assert.ok(await noHorizontalScroll(page))
      await page.screenshot({ path: path.join(SHOTS, 'welcome-reduced-mobile.png'), fullPage: true })
      pass('reduced motion: every frame shown at once, start button immediately visible')
      await context.close()
    }

    // ---- 5. 로그아웃 버튼과 긴 오류 문구 ----
    for (const [name, size] of [['pc', [1280, 720]], ['mobile', [390, 844]]]) {
      const long = 'LOGOUT_FAILED ' + '로그아웃 요청을 서버가 처리하지 못했어요. '.repeat(3) + 'ERRORTOKEN' + 'x'.repeat(120)
      const state = newState({ logoutFail: long })
      const { context, page } = await open(browser, size, state)
      for (const route of ['/questions/welcome', '/questions/about?step=0']) {
        await page.goto(BASE + route)
        await page.getByRole('heading', { level: 1 }).waitFor()
        const button = page.getByRole('button', { name: '로그아웃' })
        await button.click()
        const alert = page.getByRole('alert').filter({ hasText: 'LOGOUT_FAILED' })
        await alert.waitFor()
        const info = await alert.evaluate((el) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return { x: r.left, right: r.right, color: s.color, border: s.borderTopColor, bg: s.backgroundColor, scroll: el.scrollWidth <= el.clientWidth } })
        assert.ok(info.x >= 0 && info.right <= size[0], name + ' alert inside the viewport ' + JSON.stringify(info))
        assert.ok(info.scroll, name + ' alert wraps long unbroken text')
        assert.equal(info.color, 'rgb(255, 180, 189)')
        assert.ok(await noHorizontalScroll(page), name + ' ' + route + ' no horizontal scroll with logout error')
        assert.ok(await button.isEnabled(), 'logout button usable again')
        assert.ok(state.calls.includes('POST /api/auth/logout'))
        if (route === '/questions/welcome') await page.screenshot({ path: path.join(SHOTS, `logout-error-${name}.png`) })
        state.calls.length = 0
      }
      pass(name + ' logout error: wraps, readable danger colors, button re-enabled, no layout break')
      await context.close()
    }

    // ---- 6. 알림·저장 문제·서버 대기 화면 ----
    {
      const state = newState({ progressFail: true })
      const { context, page } = await open(browser, [390, 844], state)
      await page.goto(BASE + '/questions/about?step=0')
      await page.getByRole('heading', { level: 1 }).waitFor()
      const status = page.getByRole('status').filter({ hasText: /위치/ })
      await status.waitFor()
      const retry = status.getByRole('button', { name: '위치 다시 저장하기' })
      assert.ok(await retry.isVisible())
      const info = await status.evaluate((el) => { const r = el.getBoundingClientRect(); const s = getComputedStyle(el); return { x: r.left, right: r.right, border: s.borderTopWidth, color: s.color } })
      assert.ok(info.x >= 0 && info.right <= 390 && info.border === '1px')
      assert.ok(await noHorizontalScroll(page))
      state.progressFail = false
      await retry.click()
      await until(() => page.getByRole('status').filter({ hasText: /위치/ }).count().then((n) => n === 0), 'save notice clears after retry')
      pass('save-position notice: bordered, wraps, retry works')
      await page.goto(BASE + '/questions/checkpoint/about')
      await page.getByRole('heading', { level: 1 }).waitFor()
      const notice = page.locator('[class*=notice]').filter({ hasText: /./ }).first()
      if (await notice.count()) {
        const r = await notice.evaluate((el) => { const b = el.getBoundingClientRect(); return { x: b.left, right: b.right } })
        assert.ok(r.x >= 0 && r.right <= 390)
      }
      assert.ok(await noHorizontalScroll(page))
      pass('redirect notice stays inside the mobile viewport')
      await context.close()
    }
    for (const [name, size] of [['pc', [1280, 720]], ['mobile', [390, 844]]]) {
      const state = newState({ onboardingFail: true })
      const { context, page } = await open(browser, size, state)
      await page.goto(BASE + '/questions/welcome')
      await page.getByRole('heading', { level: 1, name: '서버 문답을 열 수 없어요.' }).waitFor()
      assert.equal(await page.evaluate(() => { const h = document.querySelector('h1'); h.focus(); return getComputedStyle(h).outlineStyle }), 'none', name + ' error title shows no focus box')
      const canvas = await page.evaluate(() => { const el = document.querySelector('[data-depth-theme=onboarding]:not(aside)'); return getComputedStyle(el).backgroundColor })
      assert.equal(canvas, 'rgb(28, 42, 49)', name + ' wait/error canvas')
      assert.equal(await page.locator('aside').getAttribute('data-depth-theme'), 'onboarding')
      assert.equal((await style(page, 'aside', ['backgroundColor'])).backgroundColor, 'rgb(28, 42, 49)', 'server notice blends with the canvas')
      const alert = page.getByRole('alert').filter({ hasText: '문답을 불러오지 못했어요' })
      // UI-R2: 원본 캔버스는 글자를 모두 흰색으로 두므로 오류는 색 대신 오류 배경(분홍 틴트)과 테두리로 구분한다.
      const errStyle = await style(page, '[role=alert]', ['color', 'backgroundColor', 'borderTopWidth'])
      assert.equal(errStyle.color, 'rgb(255, 255, 255)')
      assert.notEqual(errStyle.backgroundColor, 'rgba(0, 0, 0, 0)', 'error has its own background')
      assert.ok(parseFloat(errStyle.borderTopWidth) >= 1, 'error has a border')
      assert.ok(await noHorizontalScroll(page))
      const doc = await page.evaluate(() => ({ s: document.documentElement.scrollHeight, c: document.documentElement.clientHeight }))
      assert.ok(doc.s <= doc.c, name + ' error screen fits one screen')
      await alert.waitFor()
      if (name === 'mobile') await page.screenshot({ path: path.join(SHOTS, 'server-error-mobile.png') })
      state.onboardingFail = false
      await page.getByRole('button', { name: '다시 시도' }).click()
      await page.getByRole('link', { name: '작가님 이야기 시작하기' }).waitFor()
      pass(name + ' server error screen: onboarding canvas, readable error, retry recovers')
      await context.close()
    }
    {
      const { context, page } = await open(browser, [1280, 720], newState({ onboardingDelay: 1200 }))
      await page.goto(BASE + '/questions/welcome')
      await page.getByRole('status').filter({ hasText: '문답을 불러오고 있어요.' }).waitFor()
      assert.equal((await page.evaluate(() => getComputedStyle(document.querySelector('[data-depth-theme=onboarding]:not(aside)')).backgroundColor)), 'rgb(28, 42, 49)')
      pass('loading screen uses the onboarding canvas')
      await context.close()
    }

    // ---- 7. 인증 화면 영향 없음(UI-2 값 유지) ----
    {
      const { context, page } = await open(browser, [1280, 720], newState({ loggedIn: false }))
      await page.goto(BASE + '/login')
      await page.getByRole('heading', { level: 1 }).waitFor()
      assert.equal((await style(page, '[data-depth-theme=onboarding]', ['backgroundColor'])).backgroundColor, 'rgb(28, 42, 49)')
      assert.equal(await page.locator('main').evaluate((el) => el.closest('[data-depth-theme]')?.getAttribute('data-depth-theme')) /* UI-R2: 테마는 main을 감싼 화면 루트에 있다 */, 'onboarding')
      assert.equal(await page.locator('aside').count(), 0, 'login has no server notice')
      pass('auth screen unchanged (onboarding canvas, no document-level theme)')
      await context.close()
    }
  } finally {
    await browser.close()
  }
  console.log(`\n${passed} PASS lines, screenshots: ${SHOTS}`)
}

main().catch((error) => { console.error('FAIL', error); process.exit(1) })
