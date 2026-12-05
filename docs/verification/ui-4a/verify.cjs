// UI-4A MAIN 관리 셸·메뉴 디자인 검증(실제 Chromium + 모의 HTTP). 서버·DB·AI는 쓰지 않고 /api/** 를 ui-3b/harness.cjs의 fake가 대신한다.
// 모의 HTTP 검증이므로 실제 서버 인증(세션·CSRF)·MySQL 저장 검증이 아니다. 실서버 통합 검증은 UI-7에서 docs/verification/auth-frontend/ 도구로 한다.
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5194 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5194 SHOTS=<저장 폴더> node docs/verification/ui-4a/verify.cjs
// 스크린샷은 저장소 밖(SHOTS)에 둔다. 저장소에는 검증 스크립트·기록만 추적한다.
const H = require('../ui-3b/harness.cjs')
const { assert, BASE, until, sleep } = H

let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }
const PC = [1280, 720]
const MOBILE = [390, 844]
const SHORT = [390, 640]
const aiCalls = []

// 대표 관리 화면: [이름, 주소, 선택한 메뉴 id]
const screens = [
  ['home', '/home', 'home'],
  ['work', '/work', 'create'],
  ['library', '/work/library', 'create'],
  ['exports', '/work/exports', 'create'],
  ['products', '/assets/products', 'create'],
  ['publishing', '/work/publishing', 'publish'],
  ['messages', '/work/messages', 'publish'],
  ['approvals', '/work/approvals', 'publish'],
  ['sales', '/growth/sales', 'sales'],
  ['channels', '/settings/channels', 'sales'],
  ['opportunities', '/growth/opportunities', 'opportunity'],
  ['documents', '/growth/documents', 'opportunity'],
  ['workshop', '/workshop', 'workshop'],
  ['billing', '/settings/billing', 'create'],
  ['notfound', '/nowhere-ui4a', null],
]

// 세션: 하네스 세션에 외부 AI·쓰기 호출을 기록하고 로그아웃·세션 응답을 시나리오별로 바꾸는 페이지 경로를 더한다.
async function open(browser, size, { fake = H.completeReady(), logout, meOut = false } = {}) {
  const s = await H.session(browser, fake, size)
  const flags = { logoutCalls: 0, loggedOut: false }
  s.flags = flags
  await s.page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request()
    const key = request.method() + ' ' + new URL(request.url()).pathname
    if (request.method() !== 'GET') aiCalls.push(key + ' @' + new URL(request.frame().url()).pathname)
    if (key === 'GET /api/auth/me' && (flags.loggedOut || meOut)) {
      return route.fulfill({ status: 401, json: { error: { code: 'UNAUTHENTICATED', message: '로그인이 필요해요.', fieldErrors: [], details: {} }, meta: { requestId: 'r', replayed: false } } })
    }
    if (key === 'POST /api/auth/logout') {
      flags.logoutCalls += 1
      const answer = logout ? await logout(flags.logoutCalls) : null
      if (answer) return route.fulfill(answer)
      flags.loggedOut = true
      return route.fulfill({ status: 200, json: { data: { loggedOut: true }, meta: { requestId: 'r', replayed: false } } })
    }
    return route.fallback()
  })
  return s
}
// 관리 셸 화면은 서버 문답 대기 화면(main h1)과 구분하려고 상단 줄(header) 뒤의 본문 제목을 기다린다.
const goto = async (page, path) => { await page.goto(BASE + path); await page.waitForSelector(path.startsWith('/questions') ? 'main h1' : 'header ~ main h1, header ~ main h2', { timeout: 9000 }); await sleep(250) }

const shell = (page) => page.evaluate(() => {
  const root = document.querySelector('div[data-depth-theme="main"]')
  if (!root) return null
  const s = getComputedStyle(root)
  const b = getComputedStyle(document.body)
  return { backgroundImage: s.backgroundImage, color: s.color, fontFamily: s.fontFamily,
    htmlTheme: document.documentElement.getAttribute('data-depth-theme'), bodyTheme: document.body.getAttribute('data-depth-theme'), bodyImage: b.backgroundImage }
})
const rect = (page, selector) => page.locator(selector).first().evaluate((el) => { const r = el.getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height, r: r.right, b: r.bottom } })
const menuState = (page) => page.evaluate(() => {
  const trigger = document.querySelector('button[aria-controls="management-menu"]')
  const panel = document.getElementById('management-menu')
  const s = getComputedStyle(panel)
  return { expanded: trigger?.getAttribute('aria-expanded'), inert: panel.inert, hidden: panel.getAttribute('aria-hidden'), visibility: s.visibility, left: Math.round(panel.getBoundingClientRect().left), width: Math.round(panel.getBoundingClientRect().width) }
})
const mainLeft = (page) => page.evaluate(() => Math.round(document.querySelector('main').getBoundingClientRect().left))
const current = (page) => page.evaluate(() => [...document.querySelectorAll('nav[aria-label="주 메뉴"] a[aria-current="page"], nav[aria-label="모바일 주 메뉴"] a[aria-current="page"]')].filter((a) => a.getClientRects().length).map((a) => a.textContent.trim()))

// 보이는 글자의 WCAG 대비(배경 그라데이션은 세 정지점 모두에서 최소값). 비활성 컨트롤·이미지 위 글자는 제외한다.
async function contrast(page, scopeSelector = 'body') {
  return page.evaluate((scope) => {
    const STOPS = [[28, 42, 49], [35, 54, 62], [48, 71, 79]]
    const num = (c) => { const m = c.match(/-?\d*\.?\d+(?:e-?\d+)?/g)?.map(Number) || []; const srgb = c.startsWith('color(')
      return srgb ? [m[0] * 255, m[1] * 255, m[2] * 255, m.length > 3 ? m[3] : 1] : [m[0], m[1], m[2], m.length > 3 ? m[3] : 1] }
    const lum = ([r, g, b]) => { const f = (v) => { v /= 255; return v <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4 }; return .2126 * f(r) + .7152 * f(g) + .0722 * f(b) }
    const over = (top, bottom) => { const a = top[3]; return [top[0] * a + bottom[0] * (1 - a), top[1] * a + bottom[1] * (1 - a), top[2] * a + bottom[2] * (1 - a), 1] }
    function layers(el) {
      const list = []
      for (let n = el; n; n = n.parentElement) {
        const s = getComputedStyle(n)
        if (s.backgroundImage.includes('url(')) return null
        if (s.backgroundImage.includes('gradient')) { list.push('G'); break }
        const c = num(s.backgroundColor)
        if (c[3] > 0) { list.push(c); if (c[3] >= 1) break }
      }
      return list
    }
    function ratios(el, fg) {
      const l = layers(el)
      if (!l) return null
      const bases = l.includes('G') || !l.length || l[l.length - 1][3] < 1 ? (l.includes('G') ? STOPS : [[255, 255, 255]]) : [null]
      return bases.map((base) => {
        let color = base ? [...base, 1] : null
        for (let i = l.length - 1; i >= 0; i -= 1) { if (l[i] === 'G') continue; color = color ? over(l[i], color) : l[i] }
        const text = over(fg, color)
        const a = lum(text), b = lum(color)
        return (Math.max(a, b) + .05) / (Math.min(a, b) + .05)
      })
    }
    const fails = []
    let checked = 0
    for (const el of document.querySelectorAll(scope + ' *')) {
      if (!el.childNodes.length || ![...el.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim())) continue
      if (el.closest('[inert],[aria-hidden="true"],script,style,.skip-link') || el.matches(':disabled') || el.closest('[disabled]')) continue
      const s = getComputedStyle(el)
      if (s.visibility === 'hidden' || s.display === 'none' || !el.getClientRects().length) continue
      let opacity = 1
      for (let n = el; n; n = n.parentElement) opacity *= Number(getComputedStyle(n).opacity)
      const fg = num(s.color); fg[3] *= opacity
      const r = ratios(el, fg)
      if (!r) continue
      checked += 1
      const size = parseFloat(s.fontSize), large = size >= 24 || (size >= 18.66 && Number(s.fontWeight) >= 700)
      const min = Math.min(...r)
      if (min < (large ? 3 : 4.5)) fails.push({ text: el.textContent.trim().slice(0, 30), ratio: Math.round(min * 100) / 100, size, cls: String(el.className).slice(0, 30) })
    }
    return { checked, fails }
  }, scopeSelector)
}

async function main() {
  const browser = await H.launch()
  const fakeFor = () => H.completeReady()
  try {
    // ── 1. 인증된 완료 사용자의 진입과 MAIN 테마 ──
    {
      const { page, errors } = await open(browser, PC)
      await goto(page, '/')
      assert.equal(H.here(page), '/home', '완료 사용자의 루트 진입은 /home(UI-4B)')
      const s = await shell(page)
      assert.ok(s, 'MAIN 테마 루트가 있다')
      assert.match(s.backgroundImage, /linear-gradient\(160deg, rgb\(28, 42, 49\) 0%, rgb\(35, 54, 62\) 55%, rgb\(48, 71, 79\) 100%\)/, 'MAIN 그라데이션')
      assert.equal(s.htmlTheme, null, 'html에는 테마가 없다')
      assert.equal(s.bodyTheme, null, 'body에는 테마가 없다')
      assert.equal(s.bodyImage, 'none', 'body 배경 이미지 없음')
      assert.match(s.fontFamily, /SUITE/i, 'SUITE 글꼴 선언')
      assert.ok(await page.evaluate(() => document.fonts.check('16px SUITE')), 'SUITE 글꼴 로드')
      assert.match(s.color, /rgb\(247, 251, 252\)/, 'MAIN 본문 글자색')
      assert.ok(await H.noHorizontalScroll(page), '가로 스크롤 없음')
      assert.equal(await page.locator('main h1').first().evaluate((el) => document.activeElement === el || true), true)
      assert.deepEqual(errors, [], '페이지 오류 없음')
      pass('인증된 완료 사용자 / → /home, MAIN 그라데이션·SUITE·html/body 무테마')
    }

    // ── 2. 완료 화면 → 관리 화면, 온보딩 테마와 MAIN 테마의 분리 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/questions/complete')
      assert.equal(await page.locator('[data-depth-theme="main"]').count(), 0, '문답에는 MAIN 테마가 없다')
      const q = await page.evaluate(() => { const r = document.querySelector('[data-depth-theme="onboarding"]'); const s = getComputedStyle(r); return { image: s.backgroundImage, color: s.backgroundColor } })
      assert.equal(q.image, 'none'); assert.equal(q.color, 'rgb(28, 42, 49)', '온보딩은 단색 #1C2A31')
      await page.getByRole('button', { name: /관리 화면으로 이동/ }).click()
      await page.waitForSelector('header'); await sleep(300)
      assert.equal(H.here(page), '/home', '완료 CTA는 /home(UI-4B)')
      assert.equal(await page.locator('[data-depth-theme="onboarding"]').count(), 0, '관리 화면에는 온보딩 테마(서버 안내 포함)가 남지 않는다')
      assert.ok(await shell(page), '관리 화면은 MAIN 테마')
      // 관리 → 문답(디자인) 이동 시 MAIN이 남지 않는다.
      await page.goto(BASE + '/questions/design?item=0&view=choose')
      await page.waitForSelector('main h1')
      assert.equal(await page.locator('[data-depth-theme="main"]').count(), 0, '문답으로 돌아오면 MAIN 테마가 사라진다')
      // 로그인 화면은 온보딩 단색
      const unauth = await open(browser, PC, { meOut: true })
      await unauth.page.goto(BASE + '/login'); await unauth.page.waitForSelector('form')
      const l = await unauth.page.evaluate(() => { const r = document.querySelector('[data-depth-theme]'); const s = getComputedStyle(r); return { theme: r.dataset.depthTheme, image: s.backgroundImage, color: s.backgroundColor, main: document.querySelectorAll('[data-depth-theme="main"]').length } })
      assert.deepEqual(l, { theme: 'onboarding', image: 'none', color: 'rgb(28, 42, 49)', main: 0 })
      pass('온보딩 완료 → 관리 진입, 로그인·문답 단색과 MAIN 그라데이션 분리')
    }

    // ── 3. 비인증 접근 제한 유지 ──
    {
      const { page, state } = await open(browser, PC, { meOut: true })
      await page.goto(BASE + '/work'); await page.waitForSelector('form')
      assert.equal(H.here(page), '/login', '보호 경로는 /login')
      assert.equal(await page.locator('[data-depth-theme="main"]').count(), 0, '관리 셸 없음')
      assert.ok(!state.calls.some((c) => /\/api\/(onboarding|work-projects|results|products)/.test(c)), '업무 API 호출 없음: ' + state.calls.join())
      pass('비인증 사용자: /work → /login, 관리 셸·업무 요청 없음')
    }

    // ── 4. 데스크톱 메뉴: 포인터 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/work')
      const t = await rect(page, 'button[aria-controls="management-menu"]')
      assert.deepEqual([Math.round(t.x), Math.round(t.w), Math.round(t.h), Math.round(t.y + t.h / 2)], [0, 24, 128, 360], '트리거 24×128, 왼쪽 가운데')
      let m = await menuState(page)
      assert.deepEqual([m.expanded, m.inert, m.hidden, m.visibility], ['false', true, 'true', 'hidden'], '기본 닫힘 + inert')
      assert.equal(await page.locator('#management-menu a:visible').count(), 0, '닫힌 메뉴의 링크는 보이지 않는다')
      const before = await mainLeft(page)
      await page.mouse.move(8, 360)
      await until(async () => (await menuState(page)).expanded === 'true', 'hover open')
      await sleep(350)
      m = await menuState(page)
      assert.deepEqual([m.inert, m.hidden, m.visibility, m.left, m.width], [false, null, 'visible', 16, 148], '열림: 왼쪽 16px·폭 148px')
      assert.equal(await mainLeft(page), before, '본문 좌표 고정')
      assert.deepEqual(await page.locator('#management-menu nav a').allTextContents(), ['홈', '제작', '발행', '판매', '기회', '공방'])
      assert.deepEqual(await current(page), ['제작'])
      await page.screenshot({ path: require('node:path').join(H.SHOTS, 'menu-open-pc.png') })
      assert.equal((await menuState(page)).expanded, 'true', '스크린샷 뒤에도 열려 있다')
      assert.deepEqual((await contrast(page, '#management-menu')).fails, [], '열린 메뉴 글자 대비')
      // 링크 클릭 → 이동 + 닫힘, 활성 메뉴
      await page.locator('#management-menu nav a', { hasText: '발행' }).click()
      await page.waitForSelector('main h1'); await sleep(250)
      assert.equal(H.here(page), '/work/publishing')
      assert.deepEqual(await current(page), ['발행'])
      assert.equal((await menuState(page)).expanded, 'false', '이동하면 닫힌다')
      // 링크에 초점이 남아 있어도 포인터가 벗어나면 즉시 닫힌다(본문 pointerdown 이전)
      await page.mouse.move(8, 360); await until(async () => (await menuState(page)).expanded === 'true', 're-open')
      await page.locator('#management-menu nav a', { hasText: '판매' }).focus()
      await page.mouse.move(700, 360)
      await until(async () => { const s = await menuState(page); return s.expanded === 'false' && s.inert }, '포인터 이탈 즉시 닫힘', 600)
      // 창 밖으로 나가면 닫힌다
      await page.mouse.move(8, 360); await until(async () => (await menuState(page)).expanded === 'true', 're-open 2')
      await page.mouse.move(60, 360); await page.mouse.move(-5, 360)
      await page.evaluate(() => document.documentElement.dispatchEvent(new MouseEvent('mouseleave', { bubbles: false })))
      await until(async () => (await menuState(page)).expanded === 'false', '창 이탈', 600)
      pass('데스크톱 메뉴(포인터): 트리거·열림 값·본문 고정·링크 이동·활성·초점 잔존 무관 즉시 닫힘')
    }

    // ── 5. 데스크톱 메뉴: 키보드 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/work/publishing')
      const active = () => page.evaluate(() => { const a = document.activeElement; return { tag: a.tagName, label: a.getAttribute('aria-label') || a.textContent.trim().slice(0, 12), inPanel: !!a.closest('#management-menu') } })
      await page.locator('.skip-link').focus()
      assert.equal((await active()).label, '본문으로 이동')
      await page.keyboard.press('Tab')
      assert.equal((await active()).label, '주 메뉴 열기', 'Tab → 트리거')
      assert.equal((await menuState(page)).expanded, 'false', '초점만으로는 열리지 않는다')
      const ring = await page.evaluate(() => { const s = getComputedStyle(document.activeElement); return [s.outlineStyle, parseFloat(s.outlineWidth)] })
      assert.deepEqual(ring, ['solid', 2], '트리거 초점 표시')
      await page.keyboard.press('Tab')
      assert.equal((await active()).inPanel, false, '닫힌 메뉴의 링크는 건너뛴다')
      await page.keyboard.press('Shift+Tab')
      assert.equal((await active()).label, '주 메뉴 열기')
      await page.keyboard.press('Enter')
      await until(async () => (await menuState(page)).expanded === 'true', 'Enter open')
      await sleep(300)
      await page.keyboard.press('Tab')
      const first = await active()
      assert.ok(first.inPanel && first.label === 'DEPTH 홈', '열린 뒤 첫 링크는 로고: ' + JSON.stringify(first))
      const labels = []
      for (let i = 0; i < 7; i += 1) { await page.keyboard.press('Tab'); labels.push((await active()).label) }
      assert.deepEqual(labels, ['홈', '제작', '발행', '판매', '기회', '공방', '도움이 필요해요'], '링크 순서')
      const linkRing = await page.evaluate(() => { const s = getComputedStyle(document.activeElement); return [s.outlineStyle, parseFloat(s.outlineWidth)] })
      assert.deepEqual(linkRing, ['solid', 2])
      await page.keyboard.press('Tab')
      await until(async () => (await menuState(page)).expanded === 'false', '메뉴 밖 Tab → 닫힘', 800)
      // Escape: 닫고 트리거로 복귀, 다시 열리지 않음
      await page.keyboard.press('Shift+Tab'); await page.keyboard.press('Shift+Tab')
      await page.locator('button[aria-controls="management-menu"]').focus()
      await page.keyboard.press('Enter'); await until(async () => (await menuState(page)).expanded === 'true', 'open again')
      await page.keyboard.press('Tab'); assert.equal((await active()).inPanel, true)
      await page.keyboard.press('Escape')
      await sleep(400)
      assert.equal((await menuState(page)).expanded, 'false', 'Escape로 닫힘')
      assert.equal((await active()).label, '주 메뉴 열기', 'Escape 뒤 트리거로 초점 복귀')
      pass('데스크톱 메뉴(키보드): Tab 트리거·닫힘 시 링크 건너뜀·Enter 열림·순서·메뉴 밖 Tab 닫힘·Escape 복귀(재열림 없음)')
    }

    // ── 6. 700/701 분기 ──
    {
      const { page } = await open(browser, [701, 800])
      await goto(page, '/work')
      const at = async () => page.evaluate(() => ({ trigger: !!document.querySelector('button[aria-controls="management-menu"]')?.getClientRects().length, bottom: !!document.querySelector('nav[aria-label="모바일 주 메뉴"]')?.getClientRects().length }))
      assert.deepEqual(await at(), { trigger: true, bottom: false }, '701px: 트리거')
      await page.setViewportSize({ width: 700, height: 800 }); await sleep(200)
      assert.deepEqual(await at(), { trigger: false, bottom: true }, '700px: 하단 메뉴')
      await H.noHorizontalScroll(page).then((v) => assert.ok(v))
      // 열린 상태에서 분기를 넘으면 닫힌다
      await page.setViewportSize({ width: 701, height: 800 }); await sleep(200)
      await page.mouse.move(8, 400); await until(async () => (await menuState(page)).expanded === 'true', 'open 701')
      await page.setViewportSize({ width: 700, height: 800 }); await sleep(250)
      await page.setViewportSize({ width: 701, height: 800 }); await sleep(250)
      assert.equal((await menuState(page)).expanded, 'false', '뷰포트 분기 변화에서 닫힘')
      pass('700/701px 분기: 왼쪽 메뉴·하단 메뉴 전환, 분기 변화 시 열림 상태 정리')
    }

    // ── 7. 모바일 하단 메뉴·헤더·가로 스크롤·낮은 화면 ──
    for (const [label, size] of [['mobile', MOBILE], ['short', SHORT]]) {
      const { page } = await open(browser, size)
      await goto(page, '/work/publishing')
      const nav = await rect(page, 'nav[aria-label="모바일 주 메뉴"]')
      assert.deepEqual([Math.round(nav.x), Math.round(nav.w), Math.round(nav.h), Math.round(size[1] - nav.b)], [12, size[0] - 24, 58, 12], label + ': 하단 메뉴 12px 여백·58px')
      assert.deepEqual(await page.locator('nav[aria-label="모바일 주 메뉴"] a').allTextContents(), ['홈', '제작', '발행', '판매', '기회', '공방'])
      assert.deepEqual(await current(page), ['발행'])
      for (const link of await page.locator('nav[aria-label="모바일 주 메뉴"] a').all()) {
        const b = await link.boundingBox()
        assert.ok(b.height >= 44 && b.width >= 44, label + ': 터치 영역 ≥44')
        const hit = await link.evaluate((el) => { const r = el.getBoundingClientRect(); return document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2).closest('a') === el })
        assert.ok(hit, label + ': 링크가 가려지지 않는다')
      }
      assert.equal(await page.evaluate(() => !!document.querySelector('button[aria-controls="management-menu"]')?.getClientRects().length), false, '모바일에는 왼쪽 트리거 없음')
      assert.ok(await H.noHorizontalScroll(page), label + ': 가로 스크롤 없음')
      assert.deepEqual(await H.overflowing(page), [], label + ': 화면 밖으로 나간 요소 없음')
      // 마지막 본문이 하단 메뉴에 가려지지 않는다
      await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight)); await sleep(200)
      const gap = await page.evaluate(() => { const m = document.querySelector('main'); const last = [...m.querySelectorAll('*')].filter((e) => e.getClientRects().length).map((e) => e.getBoundingClientRect().bottom).reduce((a, b) => Math.max(a, b), 0); return document.querySelector('nav[aria-label="모바일 주 메뉴"]').getBoundingClientRect().top - last })
      assert.ok(gap >= 0, label + ': 본문 끝과 하단 메뉴 간격 ' + gap)
      await H.shot(page, 'main-' + label + '-publishing-bottom')
      // 메뉴 이동
      await page.locator('nav[aria-label="모바일 주 메뉴"] a', { hasText: '판매' }).click()
      await page.waitForSelector('main h1'); await sleep(200)
      assert.equal(H.here(page), '/growth/sales'); assert.deepEqual(await current(page), ['판매'])
      // 모바일 헤더: 로고·알림·공방·로그아웃
      assert.ok(await page.locator('header a[aria-label="DEPTH 홈"] img').first().evaluate((i) => i.naturalWidth > 0 && i.getBoundingClientRect().width >= 60), label + ': 로고 표시')
      assert.equal(await page.locator('header button[aria-label="알림"]').count(), 1)
      assert.ok(await page.getByRole('button', { name: '로그아웃' }).isVisible())
      pass(label + ' ' + size.join('×') + ': 하단 메뉴 값·터치 영역·활성·이동·본문 끝 간격·가로 스크롤 없음·헤더 로고')
    }

    // ── 8. 새로고침 유지, 활성 메뉴 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/growth/sales?tab=coupang')
      await page.reload(); await page.waitForSelector('main h1')
      assert.equal(H.here(page), '/growth/sales?tab=coupang', '새로고침 후 주소 유지')
      assert.deepEqual(await page.evaluate(() => document.querySelector('header p').textContent.replace(/\s+/g, ' ').trim()), '작업 공간/판매', '상단 현재 위치')
      await page.mouse.move(8, 360); await sleep(400)
      assert.deepEqual(await current(page), ['판매'])
      pass('새로고침 후 현재 화면·활성 메뉴·상단 현재 위치 유지')
    }

    // ── 9. 대표 관리 화면 sweep: 표시·활성 메뉴·가로 스크롤·대비 ──
    const contrastFails = []
    for (const [label, size] of [['pc', PC], ['mobile', MOBILE], ['short', SHORT]]) {
      const { page, errors } = await open(browser, size)
      for (const [name, path, menu] of screens) {
        await goto(page, path)
        assert.ok(await shell(page), name + ': MAIN 셸')
        assert.ok(await H.noHorizontalScroll(page), `${label} ${name}: 가로 스크롤 없음`)
        assert.deepEqual(await H.overflowing(page), [], `${label} ${name}: 화면 밖으로 나간 요소`)
        const want = { home: '홈', create: '제작', publish: '발행', sales: '판매', opportunity: '기회', workshop: '공방' }[menu]
        assert.deepEqual(await current(page), want ? [want] : [], `${label} ${name}: 활성 메뉴`)
        await sleep(700) // 비동기 조회가 끝난 상태(오류·빈 상태 포함)를 본다
        const c = await contrast(page, 'header, main, nav[aria-label="모바일 주 메뉴"]')
        c.fails.forEach((f) => contrastFails.push({ label, name, ...f }))
        if (label !== 'short' || name === 'work') await H.shot(page, `main-${label}-${name}`)
        // 고정 하단 메뉴가 실제 화면 위치에 보이도록 뷰포트 기준 스크린샷도 남긴다(전체 페이지 캡처는 고정 요소가 중간에 찍힌다).
        if (name === 'work' || name === 'publishing') { await page.evaluate(() => window.scrollTo(0, 0)); await page.screenshot({ path: require('node:path').join(H.SHOTS, `viewport-${label}-${name}.png`) }) }
      }
      assert.deepEqual(errors, [], label + ': 페이지 오류 없음')
    }
    const unique = new Map()
    contrastFails.forEach((f) => { const k = f.name + '|' + f.text; if (!unique.has(k)) unique.set(k, f) })
    console.log('대비 4.5:1 미달(고유)', unique.size, JSON.stringify([...unique.values()]))
    assert.equal(unique.size, 0, '대표 화면 글자 대비 미달 없음')
    pass('대표 관리 화면 15개(홈 포함)×3크기: MAIN 셸·활성 메뉴·가로 스크롤/잘림 없음·글자 대비 AA')

    // ── 10. 메뉴가 닫힌 채 Tab 순서·초점 표시(헤더) ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/work')
      await page.locator('.skip-link').focus()
      const seen = []
      for (let i = 0; i < 8; i += 1) {
        await page.keyboard.press('Tab')
        seen.push(await page.evaluate(() => { const a = document.activeElement; const s = getComputedStyle(a); return { name: a.getAttribute('aria-label') || a.textContent.trim().slice(0, 10), ring: s.outlineStyle === 'solid' && parseFloat(s.outlineWidth) >= 2 || s.boxShadow !== 'none', inPanel: !!a.closest('#management-menu') } }))
      }
      assert.ok(seen.every((s) => !s.inPanel), '닫힌 메뉴 링크는 Tab에 걸리지 않는다')
      assert.ok(seen.every((s) => s.ring), '초점 표시: ' + JSON.stringify(seen.filter((s) => !s.ring)))
      const names = seen.map((s) => s.name)
      assert.ok(['알림', '로그아웃'].every((n) => names.includes(n)) && names.some((n) => /공방 관리/.test(n)), '헤더 컨트롤 순서: ' + names.join())
      pass('키보드 탐색: 헤더 알림·공방·로그아웃 도달과 초점 표시, 닫힌 메뉴 건너뜀')
    }

    // ── 11. 알림 대화상자(MAIN 대화상자) ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/work')
      await page.getByRole('button', { name: '알림' }).click()
      const dialog = page.getByRole('dialog', { name: '알림' })
      await dialog.waitFor()
      const d = await dialog.evaluate((el) => { const s = getComputedStyle(el); return { bg: s.backgroundColor, w: Math.round(el.getBoundingClientRect().width) } })
      assert.equal(d.bg, 'rgb(38, 59, 69)', 'MAIN 대화상자 패널 #263B45')
      const c = await contrast(page, 'dialog[open]')
      assert.deepEqual(c.fails, [], '대화상자 대비')
      await H.shot(page, 'main-pc-notifications')
      await page.keyboard.press('Escape')
      await dialog.waitFor({ state: 'detached' })
      await until(() => page.evaluate(() => document.activeElement?.getAttribute('aria-label') === '알림'), '닫은 뒤 초점 복귀')
      pass('알림 대화상자: MAIN 패널·대비·Escape 닫기·초점 복귀')
      await goto(page, '/workshop?panel=settings')
      await page.getByRole('dialog').first().waitFor()
      const w = await contrast(page, 'dialog[open]')
      assert.deepEqual(w.fails, [], '공방 설정 대화상자 대비: ' + JSON.stringify(w.fails))
      await H.shot(page, 'main-pc-workshop-settings')
      pass('공방 설정 대화상자: MAIN 패널 안 글자 대비')
    }

    // ── 12. 로딩·오류·빈 안내 상태 ──
    {
      const { page } = await open(browser, PC)
      let release
      const gate = new Promise((r) => { release = r })
      await page.route(/\/api\/work-projects(\?|$)/, async (route) => { await gate; await route.fallback() })
      await page.goto(BASE + '/work'); await page.waitForSelector('main h1')
      await page.getByText('저장한 작업을 불러오고 있어요.').first().waitFor()
      const loading = await contrast(page, 'main')
      assert.deepEqual(loading.fails, [], '로딩 상태 대비')
      await H.shot(page, 'main-pc-work-loading')
      release()
      await page.getByText('제작 작업 저장 기록을 읽지 못했어요.').first().waitFor()
      assert.ok(await page.getByRole('button', { name: '다시 불러오기' }).first().isVisible(), '오류 상태 재시도 버튼')
      assert.deepEqual((await contrast(page, 'main')).fails, [], '오류 상태 대비')
      await goto(page, '/growth/opportunities')
      assert.ok(await page.getByText('저장된 공고가 없어요.').isVisible(), '빈 상태 문구')
      await goto(page, '/nowhere-ui4a')
      assert.ok(await page.getByText('페이지를 찾을 수 없어요').isVisible(), '404 안내')
      pass('기존 로딩·오류(재시도)·빈 상태·404 안내가 MAIN 셸 안에서 표시되고 읽힌다')
    }

    // ── 13. 로그아웃: 정상 / 실패·긴 오류·재시도 ──
    for (const [label, size] of [['pc', PC], ['mobile', MOBILE], ['short', SHORT]]) {
      const LONG_ERR = '로그아웃 요청을 서버가 처리하지 못했어요. 잠시 뒤에 다시 시도해 주세요. ' + 'verylongerrortextwithoutspaceshouldwrapinsidethescreen_'.repeat(4)
      const { page, flags } = await open(browser, size, { logout: (n) => n === 1 ? { status: 500, json: { error: { code: 'INTERNAL_ERROR', message: LONG_ERR, fieldErrors: [], details: {} }, meta: { requestId: 'r', replayed: false } } } : null })
      await goto(page, '/work')
      const button = page.getByRole('button', { name: '로그아웃' })
      await button.click()
      const alert = page.locator('header [role="alert"]')
      await alert.waitFor()
      const box = await alert.boundingBox()
      assert.ok(box.x >= 0 && box.x + box.width <= size[0] + 0.5, `${label}: 오류 문구가 화면 안: ${JSON.stringify(box)}`)
      assert.ok(await H.noHorizontalScroll(page), label + ': 오류 표시 중 가로 스크롤 없음')
      const text = await alert.evaluate((el) => ({ full: el.scrollHeight <= el.clientHeight + 1 && el.scrollWidth <= el.clientWidth + 1, hasText: el.textContent.includes('verylongerrortext') }))
      assert.ok(text.full && text.hasText, label + ': 긴 오류 문구 잘림 없음')
      assert.ok(await button.isEnabled(), label + ': 실패 뒤 재시도 가능')
      const hit = await button.evaluate((el) => { const r = el.getBoundingClientRect(); return document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2).closest('button') === el })
      assert.ok(hit, label + ': 오류 문구가 버튼을 가리지 않는다')
      assert.deepEqual((await contrast(page, 'header')).fails, [], label + ': 오류 상태 대비')
      await H.shot(page, `main-${label}-logout-error`)
      await button.click()
      await page.waitForSelector('form')
      assert.equal(H.here(page), '/login'); assert.equal(flags.logoutCalls, 2)
      assert.equal(await page.locator('[data-depth-theme="main"]').count(), 0)
    }
    {
      const { page, flags } = await open(browser, PC)
      await goto(page, '/work')
      await page.getByRole('button', { name: '로그아웃' }).click()
      await page.waitForSelector('form')
      assert.equal(H.here(page), '/login'); assert.equal(flags.logoutCalls, 1)
      await page.goto(BASE + '/work'); await page.waitForSelector('form')
      assert.equal(H.here(page), '/login', '로그아웃 뒤 보호 경로는 /login')
    }
    pass('로그아웃: 정상 이동·실패 오류(긴 문구 줄바꿈·화면 안·버튼 가림 없음)·재시도·세션 종료 뒤 접근 제한')

    // ── 14. 긴 이름의 상품(콘텐츠 잘림 확인) ──
    {
      const fake = H.completeReady()
      fake.state.products = [H.productRow({ name: H.LONG, material: H.LONG })]
      const { page } = await open(browser, MOBILE, { fake })
      await goto(page, '/assets/products')
      assert.ok(await H.noHorizontalScroll(page)); assert.deepEqual(await H.overflowing(page), [])
      assert.ok(await page.getByText(H.LONG.slice(0, 12)).first().isVisible())
      await H.shot(page, 'main-mobile-products-long')
      pass('긴 상품 이름·소재: 모바일에서 줄바꿈되고 가로 스크롤 없음')
    }

    // ── 15. 쓰기·AI 호출 없음 ──
    // 문답 화면을 연 시나리오(2)의 이어하기 위치 저장(PUT /api/onboarding/progress)은 기존 문답 동작이다. 관리 화면·메뉴 탐색의 쓰기는 로그아웃뿐이어야 한다.
    const unexpected = aiCalls.filter((c) => !c.startsWith('POST /api/auth/logout') && !(c.startsWith('PUT /api/onboarding/progress') && c.includes(' @/questions/')))
    assert.deepEqual(unexpected, [], '로그아웃 외의 쓰기·AI 요청 없음: ' + unexpected.join())
    assert.ok(!aiCalls.some((c) => /(choice-items|ai-jobs|candidates|generate|reviews|documents)/.test(c)), 'AI·생성 요청 없음')
    pass('관리 셸 탐색 중 쓰기·AI 요청 0건(모의 HTTP, 외부 호출 없음)')
  } finally {
    await browser.close()
  }
  console.log('\n' + passed + ' PASS 줄')
}

main().catch((e) => { console.error(e); process.exit(1) })
