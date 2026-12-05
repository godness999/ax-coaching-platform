// UI-4B MAIN 홈(/home)·홈 메뉴·기본 진입 검증(실제 Chromium + 모의 HTTP). 서버·DB·AI는 쓰지 않고 /api/** 를 ui-3b/harness.cjs의 fake가 대신한다.
// 모의 HTTP 검증이므로 실제 서버 인증(세션·CSRF)·MySQL 저장·계정 간 격리 검증이 아니다. 실서버 통합 검증은 UI-7에서 docs/verification/auth-frontend/ 도구로 한다.
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5196 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5196 SHOTS=<저장 폴더> node docs/verification/ui-4b/verify.cjs
// 스크린샷은 저장소 밖(SHOTS)에 둔다. 저장소에는 검증 스크립트·기록만 추적한다.
const H = require('../ui-3b/harness.cjs')
const { assert, BASE, until, sleep } = H

let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }
const PC = [1280, 720]
const MOBILE = [390, 844]
const SHORT = [390, 640]
const writes = []
const readsOfDocuments = []
const time = '2026-12-01T03:00:00Z'
const work = (id, title, type, updatedAt, extra = {}) => ({ workProjectId: id, version: '2', workType: type, status: 'DRAFT', step: 1, title, context: null, concept: null, productId: H.productId, productAvailable: true, createdAt: time, updatedAt, ...extra })
// 목록 순서는 생성 시각 역순(서버). 첫 항목이 최근 수정이 아니도록 일부러 섞는다.
const WORKS = [work('9002', '새로 만든 SNS 소개', 'SNS_IMAGE', '2026-12-02T01:00:00Z'), work('9001', '가장 최근에 고친 상세 소개', 'DETAIL_PAGE', '2026-12-05T08:30:00Z'), work('9000', '오래된 인쇄물', 'PRINT', '2026-11-30T01:00:00Z', { productId: null })]
const page200 = (items) => ({ page: 0, size: 100, totalElements: String(items.length), totalPages: items.length ? 1 : 0, hasNext: false, items })
const envelope = (status, json) => ({ status, json })
const failure = (code, message) => envelope(500, { error: { code, message, fieldErrors: [], details: {} }, meta: { requestId: 'r', replayed: false } })

// works: 배열(정상) | 'error'(500) | 'gate'(release 호출까지 지연). loggedOut: 로그인 화면에서 시작해 POST login 성공 뒤 세션이 생긴다.
async function open(browser, size, { fake = H.completeReady(), works = WORKS, loggedOut = false, meOut = false } = {}) {
  const s = await H.session(browser, fake, size)
  const flags = { loggedOut: loggedOut || meOut, loginCalls: 0, release: null, listCalls: 0, mode: Array.isArray(works) ? 'ok' : works, works }
  s.flags = flags
  const gate = new Promise((r) => { flags.release = r })
  await s.page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const key = request.method() + ' ' + pathname
    if (request.method() !== 'GET') writes.push(key + ' @' + new URL(request.frame().url()).pathname)
    if (/\/documents?\b|\/description|\/reviews|\/ai-jobs/.test(pathname)) readsOfDocuments.push(key)
    if (key === 'GET /api/auth/me' && flags.loggedOut) return route.fulfill(envelope(401, { error: { code: 'UNAUTHENTICATED', message: '로그인이 필요해요.', fieldErrors: [], details: {} }, meta: { requestId: 'r', replayed: false } }))
    if (key === 'POST /api/auth/login' && !meOut) {
      flags.loginCalls += 1; flags.loggedOut = false
      return route.fulfill(envelope(200, { data: { accountId: '1', loginId: 'tester', creatorProfileId: '1', sessionContext: '11111111-1111-1111-1111-111111111111' }, meta: { requestId: 'r', replayed: false } }))
    }
    if (key === 'GET /api/work-projects') {
      flags.listCalls += 1
      if (flags.mode === 'gate') await gate
      if (flags.mode === 'error') return route.fulfill(failure('INTERNAL_ERROR', '작업 목록 서버가 응답하지 못했어요.'))
      const items = Array.isArray(flags.works) ? flags.works : WORKS
      return route.fulfill(envelope(200, { data: page200(items), meta: { requestId: 'r', replayed: false } }))
    }
    return route.fallback()
  })
  return s
}
const goto = async (page, path, selector = 'header ~ main h1') => { await page.goto(BASE + path); await page.waitForSelector(selector, { timeout: 9000 }); await sleep(300) }
const homeReady = async (page) => { await page.waitForSelector('header ~ main h1'); await page.waitForFunction(() => !document.querySelector('main')?.textContent.includes('저장한 작업을 불러오고 있어요.') || document.querySelector('[role=alert]')); await sleep(300) }
const menuLinks = (page, label) => page.evaluate((nav) => [...document.querySelectorAll(`nav[aria-label="${nav}"] a`)].map((a) => ({ text: a.textContent.trim(), current: a.getAttribute('aria-current'), visible: a.getClientRects().length > 0, box: (() => { const r = a.getBoundingClientRect(); return [Math.round(r.width), Math.round(r.height)] })() })), label)
const rect = (page, selector) => page.locator(selector).first().evaluate((el) => { const r = el.getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height, r: r.right, b: r.bottom } })
const crumbs = async (page) => (await page.locator('header p').first().innerText()).replace(/\s*[\r\n]+\s*/g, ' ')

// 보이는 글자의 WCAG 대비(UI-4A 검사와 같은 방식). 이미지 위의 글자(대표 사진 카드)는 사진 값을 알 수 없어 제외하고 사진 없는 표면 값(#1C3941)으로 따로 계산한다.
async function contrast(page, scope = 'main') {
  return page.evaluate((scopeSelector) => {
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
        if (s.backgroundImage.includes('gradient')) { if (!n.matches('[class*="shade"]')) { list.push('G'); break } else continue }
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
    for (const el of document.querySelectorAll(scopeSelector + ' *')) {
      if (!el.childNodes.length || ![...el.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim())) continue
      if (el.closest('[inert],[aria-hidden="true"],script,style,.skip-link,.sr-only') || el.matches(':disabled') || el.closest('[disabled]')) continue
      const s = getComputedStyle(el)
      if (s.visibility === 'hidden' || s.display === 'none' || !el.getClientRects().length) continue
      let opacity = 1
      for (let n = el; n; n = n.parentElement) opacity *= Number(getComputedStyle(n).opacity)
      const fg = num(s.color); fg[3] *= opacity
      // 대표 사진 카드는 사진 유무에 따라 바탕이 달라 사진이 없는 표면(#1C3941 + 어두운 겹침)에서 확인한다.
      const photoCard = el.closest('section[class*="feature"]')
      const r = ratios(el, fg)
      if (!r && !photoCard) continue
      checked += 1
      const size = parseFloat(s.fontSize), large = size >= 24 || (size >= 18.66 && Number(s.fontWeight) >= 700)
      const min = r ? Math.min(...r) : (() => { const bg = over([5, 23, 30, .8], [28, 57, 65, 1]); const a = lum(over(fg, bg)), b = lum(bg); return (Math.max(a, b) + .05) / (Math.min(a, b) + .05) })()
      if (min < (large ? 3 : 4.5)) fails.push({ text: el.textContent.trim().slice(0, 30), ratio: Math.round(min * 100) / 100, size, cls: String(el.className).slice(0, 30) })
    }
    return { checked, fails }
  }, scope)
}

const bottomClear = (page) => page.evaluate(() => {
  window.scrollTo(0, document.documentElement.scrollHeight)
  const nav = document.querySelector('nav[aria-label="모바일 주 메뉴"]').getBoundingClientRect()
  const last = [...document.querySelectorAll('main *')].filter((el) => el.getClientRects().length && getComputedStyle(el).visibility !== 'hidden').reduce((max, el) => Math.max(max, el.getBoundingClientRect().bottom), 0)
  return { navTop: Math.round(nav.top), contentBottom: Math.round(last) }
})

async function main() {
  const browser = await H.launch()
  try {
    // ── 1. 완료 사용자: 루트 → /home, MAIN 테마·글꼴·구성 ──
    {
      const { page, errors } = await open(browser, PC)
      await page.goto(BASE + '/'); await homeReady(page)
      assert.equal(H.here(page), '/home', '완료 사용자의 루트 진입은 /home')
      const s = await page.evaluate(() => { const r = document.querySelector('div[data-depth-theme="main"]'); const c = getComputedStyle(r); return { image: c.backgroundImage, font: c.fontFamily, htmlTheme: document.documentElement.getAttribute('data-depth-theme'), bodyTheme: document.body.getAttribute('data-depth-theme'), bodyImage: getComputedStyle(document.body).backgroundImage } })
      assert.match(s.image, /linear-gradient\(160deg, rgb\(28, 42, 49\) 0%, rgb\(35, 54, 62\) 55%, rgb\(48, 71, 79\) 100%\)/, 'MAIN 그라데이션')
      assert.match(s.font, /SUITE/i); assert.equal(s.htmlTheme, null); assert.equal(s.bodyTheme, null); assert.equal(s.bodyImage, 'none')
      assert.ok(await page.evaluate(() => document.fonts.check('16px SUITE')), 'SUITE 로드')
      assert.match(await page.locator('main h1').innerText(), /반가워요\.$/, '인사 제목')
      assert.equal(await page.title(), '홈 · DEPTH')
      // 구성: 이어갈 작업(최근 수정 기준), 지금 할 일 4단계, 요약 3개
      assert.equal(await page.locator('section[aria-labelledby="home-feature-title"] h2').innerText(), '가장 최근에 고친 상세 소개', '목록 첫 항목이 아니라 updatedAt이 가장 늦은 작업')
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).getAttribute('href'), '/work/projects/9001')
      assert.equal(await page.locator('section[aria-labelledby="home-flow-title"] li').count(), 4)
      assert.equal(await page.locator('section[aria-label="공방 작업 현황"] a').count(), 3)
      const states = await page.locator('section[aria-labelledby="home-flow-title"] li').evaluateAll((li) => li.map((n) => n.dataset.state))
      assert.deepEqual(states, ['done', 'done', 'current', 'unavailable'], '지금 할 일 상태(확인된 신호만)')
      const summary = await page.locator('section[aria-label="공방 작업 현황"] a').evaluateAll((a) => a.map((n) => n.innerText.replace(/\s+/g, ' ').trim()))
      assert.match(summary[0], /저장한 작업.*3개/); assert.match(summary[1], /발행 전 확인.*준비 중/); assert.match(summary[2], /이번 달 판매.*준비 중/)
      assert.ok(!(await page.locator('main').innerText()).match(/예시|칠보/), '원본 예시 문구 없음')
      // 대표 사진: 작업과 연결된 상품의 실제 사진(blob)
      await page.waitForSelector('section[aria-labelledby="home-feature-title"] img')
      assert.match(await page.locator('section[aria-labelledby="home-feature-title"] img').getAttribute('src'), /^blob:/, '인증된 읽기로 받은 사진(blob)')
      assert.ok(await H.noHorizontalScroll(page), '가로 스크롤 없음')
      const upper = await page.evaluate(() => { const f = document.querySelector('section[aria-labelledby="home-feature-title"]').getBoundingClientRect(); const w = document.querySelector('section[aria-labelledby="home-flow-title"]').getBoundingClientRect(); const main = document.querySelector('main').getBoundingClientRect(); return { f: Math.round(f.width), w: Math.round(w.width), gap: Math.round(w.left - f.right), mainW: Math.round(main.width) } })
      assert.equal(upper.gap, 40, '상단 2:1 사이 간격 40px: ' + JSON.stringify(upper))
      assert.ok(Math.abs(upper.f - upper.w * 2) <= 2, '2:1 비율: ' + JSON.stringify(upper))
      assert.deepEqual(errors, [], '페이지 오류 없음')
      assert.equal(await page.evaluate(() => document.querySelector('main h1') === document.activeElement), true, '화면 전환 시 제목에 초점')
      await H.shot(page, 'ui4b-pc-home')
      pass('완료 사용자 / → /home: MAIN·SUITE, 제목·이어갈 작업(최근 수정)·지금 할 일·요약, 2:1·40px, 예시 없음')
    }

    // ── 2. 직접 접근·새로고침, 홈 메뉴(PC): 활성·키보드 동작 보존 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/home'); await homeReady(page)
      await page.reload(); await homeReady(page)
      assert.equal(H.here(page), '/home', '새로고침 뒤에도 /home')
      assert.equal(await crumbs(page), '작업 공간 / 홈', '상단 현재 위치: ' + await crumbs(page))
      const t = await rect(page, 'button[aria-controls="management-menu"]')
      assert.deepEqual([Math.round(t.x), Math.round(t.w), Math.round(t.h)], [0, 24, 128], '트리거 24×128')
      let closed = await page.evaluate(() => { const p = document.getElementById('management-menu'); return { inert: p.inert, hidden: p.getAttribute('aria-hidden'), links: p.querySelectorAll('a').length } })
      assert.deepEqual(closed, { inert: true, hidden: 'true', links: 8 }, '닫힌 메뉴는 inert·aria-hidden (링크 6 + 로고 + 도움)')
      // 포인터: 열고, 홈이 첫 메뉴로 현재 표시, 벗어나면 즉시 닫힘
      await page.mouse.move(8, 360)
      await until(async () => (await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded')) === 'true', 'open')
      await sleep(350)
      const links = await menuLinks(page, '주 메뉴')
      assert.deepEqual(links.map((l) => l.text), ['홈', '제작', '발행', '판매', '기회', '공방'], '메뉴 순서')
      assert.deepEqual(links.filter((l) => l.current).map((l) => l.text), ['홈'], '홈만 현재 표시')
      assert.ok(links.every((l) => l.visible && l.box[1] >= 44), '열린 메뉴 링크 보임·높이 44 이상')
      assert.equal(await page.locator('nav[aria-label="주 메뉴"] a').first().getAttribute('href'), '/home')
      assert.equal(await page.locator('aside a[aria-label="DEPTH 홈"]').getAttribute('href'), '/home', '로고는 홈')
      assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector('nav[aria-label="주 메뉴"] a[aria-current="page"]').parentElement.parentElement).visibility), 'visible')
      await sleep(300); await page.screenshot({ path: require('node:path').join(H.SHOTS, 'ui4b-pc-home-menu-active.png') }) // 열린 메뉴는 뷰포트 캡처(전체 페이지 캡처는 크기 변경으로 전환을 다시 일으킨다)
      const mainBefore = await page.evaluate(() => Math.round(document.querySelector('main').getBoundingClientRect().left))
      await page.mouse.move(700, 360)
      await until(async () => (await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded')) === 'false', 'pointer leave closes')
      assert.equal(await page.evaluate(() => document.getElementById('management-menu').inert), true, '이탈 즉시 inert')
      assert.equal(await page.evaluate(() => Math.round(document.querySelector('main').getBoundingClientRect().left)), mainBefore, '메뉴가 본문을 밀지 않는다')
      // 키보드: Tab → 트리거(초점만으로 열리지 않음) → Enter 열기 → Escape 닫기·초점 복귀 → 메뉴 밖 Tab 닫기
      await page.evaluate(() => document.querySelector('main h1').blur())
      await page.locator('button[aria-controls="management-menu"]').focus()
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'false', '초점만으로 열리지 않는다')
      await page.keyboard.press('Enter')
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'true', 'Enter로 열기')
      await page.keyboard.press('Tab'); await page.keyboard.press('Tab')
      assert.equal(await page.evaluate(() => document.activeElement.textContent.trim()), '홈', '홈 링크를 Tab으로 지난다(로고 다음)')
      await page.keyboard.press('Escape')
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'false', 'Escape로 닫기')
      assert.equal(await page.evaluate(() => document.activeElement.getAttribute('aria-controls')), 'management-menu', '트리거로 초점 복귀')
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'false', '복귀한 초점만으로 다시 열리지 않는다')
      await page.keyboard.press('Enter')
      for (let i = 0; i < 12 && (await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded')) === 'true'; i += 1) await page.keyboard.press('Tab')
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'false', '메뉴 밖으로 Tab 이동하면 닫힘')
      assert.equal(await page.evaluate(() => document.getElementById('management-menu').inert), true)
      pass('PC /home 직접·새로고침, 상단 위치 “홈”, 홈 메뉴 첫 항목·활성, 포인터 이탈/Enter/Escape·초점 복귀/Tab 이탈 닫기·inert 보존')
    }

    // ── 3. 모바일 하단 메뉴: 6개·홈 활성·콘텐츠 가림 없음, 700/701 경계 ──
    for (const [label, size] of [['mobile', MOBILE], ['short', SHORT]]) {
      const { page } = await open(browser, size)
      await goto(page, '/home'); await homeReady(page)
      const links = await menuLinks(page, '모바일 주 메뉴')
      assert.deepEqual(links.map((l) => l.text), ['홈', '제작', '발행', '판매', '기회', '공방'], label + ' 하단 메뉴 6개')
      assert.deepEqual(links.filter((l) => l.current).map((l) => l.text), ['홈'], label + ' 홈 활성')
      assert.ok(links.every((l) => l.visible && l.box[0] >= 44 && l.box[1] >= 44), label + ' 터치 영역 44 이상: ' + JSON.stringify(links.map((l) => l.box)))
      const nav = await rect(page, 'nav[aria-label="모바일 주 메뉴"]')
      assert.deepEqual([Math.round(nav.h), Math.round(nav.x), Math.round(size[0] - nav.r)], [58, 12, 12], label + ' 58px·좌우 12px')
      assert.equal(await page.evaluate(() => getComputedStyle(document.getElementById('management-menu')).display), 'none', label + ' 데스크톱 메뉴 숨김')
      assert.ok(await H.noHorizontalScroll(page), label + ' 가로 스크롤 없음')
      const clear = await bottomClear(page)
      assert.ok(clear.contentBottom <= clear.navTop, label + ' 하단 메뉴가 본문을 가리지 않음: ' + JSON.stringify(clear))
      assert.deepEqual(await H.overflowing(page), [], label + ' 화면 밖으로 나간 요소 없음')
      assert.equal(await page.locator('header a[aria-label="DEPTH 홈"]').getAttribute('href'), '/home', label + ' 상단 로고는 홈')
      await page.evaluate(() => window.scrollTo(0, 0))
      if (label === 'mobile') await H.shot(page, 'ui4b-mobile-home'); else await H.shot(page, 'ui4b-short-home')
      if (label === 'mobile') { await page.evaluate(() => window.scrollTo(0, 0)); await page.screenshot({ path: require('node:path').join(H.SHOTS, 'ui4b-mobile-home-menu-active.png') }) }
      assert.deepEqual((await contrast(page)).fails, [], label + ' 글자 대비')
    }
    {
      const { page } = await open(browser, [701, 720])
      await goto(page, '/home'); await homeReady(page)
      assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector('nav[aria-label="모바일 주 메뉴"]')).display), 'none', '701px: 하단 메뉴 없음')
      await page.locator('button[aria-controls="management-menu"]').focus(); await page.keyboard.press('Enter')
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'true')
      await page.setViewportSize({ width: 700, height: 720 }); await sleep(300)
      assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector('nav[aria-label="모바일 주 메뉴"]')).display), 'grid', '700px: 하단 메뉴')
      await page.setViewportSize({ width: 701, height: 720 }); await sleep(300)
      assert.equal(await page.locator('button[aria-controls="management-menu"]').getAttribute('aria-expanded'), 'false', '경계를 넘으면 열림 상태 정리')
      pass('모바일 390×844·390×640 하단 메뉴 6개·홈 활성·58px·터치 44↑·본문 가림 없음·가로 스크롤 없음·대비, 700/701 분기와 열림 정리')
    }

    // ── 4. 홈 ↔ 기존 관리 화면 이동 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/home'); await homeReady(page)
      await page.getByRole('link', { name: '작업 이어하기' }).click()
      await page.waitForURL(/\/work\/projects\/9001$/); await page.goBack(); await homeReady(page)
      assert.equal(H.here(page), '/home')
      const links = [['저장한 작업', '/work/library'], ['발행 전 확인', '/work/approvals'], ['이번 달 판매', '/growth/sales']]
      for (const [name, to] of links) {
        await page.locator('section[aria-label="공방 작업 현황"] a', { hasText: name }).click()
        await page.waitForURL(new RegExp(to.replace(/\//g, '\\/') + '$')); await page.waitForSelector('header ~ main h1'); await sleep(200)
        await page.goBack(); await homeReady(page)
      }
      await page.getByRole('link', { name: '브랜드 기준 살펴보기' }).click(); await page.waitForURL(/\/workshop$/)
      await goto(page, '/home'); await homeReady(page)
      // 메뉴로 제작으로 이동 → 제작 화면은 홈으로 되돌리지 않는다 → 메뉴의 홈으로 복귀
      await page.mouse.move(8, 360); await sleep(400)
      await page.locator('nav[aria-label="주 메뉴"] a', { hasText: '제작' }).click()
      await page.waitForURL(/\/work$/); await page.waitForSelector('header ~ main h1'); await sleep(400)
      assert.equal(H.here(page), '/work', '/work는 독립 화면(홈으로 리다이렉트 없음)')
      assert.equal(await crumbs(page), '작업 공간 / 제작')
      await page.mouse.move(8, 360); await sleep(400)
      assert.deepEqual((await menuLinks(page, '주 메뉴')).filter((l) => l.current).map((l) => l.text), ['제작'], '제작 화면은 제작이 활성')
      await page.locator('nav[aria-label="주 메뉴"] a', { hasText: '홈' }).click()
      await homeReady(page)
      assert.equal(H.here(page), '/home', '메뉴로 홈 복귀')
      for (const path of ['/work/library', '/work/exports', '/assets/products', '/work/publishing', '/growth/sales', '/growth/opportunities', '/workshop', '/settings/billing']) {
        await goto(page, path)
        assert.equal(H.here(page), path, path + ' 직접 접근 유지')
      }
      await page.goto(BASE + '/nowhere-ui4b'); await page.waitForSelector('header ~ main h1'); await sleep(200)
      assert.ok(await page.getByText('페이지를 찾을 수 없어요').isVisible())
      assert.equal(await page.getByRole('link', { name: '홈으로' }).getAttribute('href'), '/home', '404 안내는 홈으로')
      await page.getByRole('link', { name: '홈으로' }).click(); await homeReady(page)
      assert.equal(H.here(page), '/home')
      // 완료 화면 → 관리 화면으로 이동 → /home
      await goto(page, '/questions/complete', 'main h1')
      await page.getByRole('button', { name: /관리 화면으로 이동/ }).click(); await homeReady(page)
      assert.equal(H.here(page), '/home', '완료 CTA는 /home')
      await goto(page, '/questions/welcome', 'main h1'); await sleep(2200)
      assert.equal(await page.getByRole('link', { name: '관리 화면으로' }).getAttribute('href'), '/home', '소개의 관리 화면 링크는 /home')
      pass('홈 ↔ 이어가기·요약 3링크·브랜드 기준·메뉴 제작/홈, /work 독립, 기존 관리 화면 직접 접근, 404 홈, 완료 CTA·소개 링크 /home')
    }

    // ── 5. 접근 제한: 비인증·신규·미완료, 로그인 성공 후 이동 ──
    {
      const { page, state } = await open(browser, PC, { meOut: true })
      await page.goto(BASE + '/home'); await page.waitForSelector('form')
      assert.equal(H.here(page), '/login', '비인증 /home → /login')
      assert.equal(await page.locator('[data-depth-theme="main"]').count(), 0)
      assert.ok(!state.calls.some((c) => /\/api\/(onboarding|work-projects|results|products)/.test(c)), '업무 API 호출 없음: ' + state.calls.join())
      pass('비인증 사용자 /home → /login, 관리 셸·업무 요청 없음')
    }
    {
      const blank = H.newFake(); Object.assign(blank.state.profile, { creatorName: null, workField: null, workshopName: null, version: '0' })
      const { page } = await open(browser, PC, { fake: blank })
      await page.goto(BASE + '/home'); await page.waitForSelector('main h1'); await sleep(300)
      assert.equal(H.here(page), '/questions/welcome', '신규 사용자 /home → 소개')
      const early = await open(browser, PC, { fake: H.newFake() })
      await early.page.goto(BASE + '/home'); await early.page.waitForSelector('main h1'); await sleep(300)
      assert.match(H.here(early.page), /^\/questions\/(checkpoint\/about|about)/, '작가 소개만 입력한 사용자 /home → 처음 막힌 단계: ' + H.here(early.page))
      const mid = await open(browser, PC, { fake: H.startReady({ selected: true }) })
      await mid.page.goto(BASE + '/home'); await mid.page.waitForSelector('main h1'); await sleep(400)
      assert.match(H.here(mid.page), /^\/questions\/(start|brand|about)/, '진행 중 사용자 /home → 막힌 문답: ' + H.here(mid.page))
      assert.equal(await mid.page.locator('[data-depth-theme="main"]').count(), 0, '문답에서는 MAIN 테마 없음')
      const root = await open(browser, PC, { fake: H.startReady({ selected: true }) })
      await root.page.goto(BASE + '/'); await root.page.waitForSelector('main h1'); await sleep(400)
      assert.match(H.here(root.page), /^\/questions\//, '미완료 루트 진입은 문답 재개')
      pass('신규 /home → 소개, 미완료 /home → 처음 막힌 문답, 미완료 루트 → 문답 재개(기존 접근 제어 유지)')
    }
    {
      const { page, flags } = await open(browser, PC, { loggedOut: true })
      await page.goto(BASE + '/login'); await page.waitForSelector('input[name=loginId]')
      await page.locator('input[name=loginId]').fill('tester'); await page.locator('input[name=password]').fill('correct-horse-battery-staple')
      await page.getByRole('button', { name: /로그인/ }).last().click()
      await homeReady(page)
      assert.equal(flags.loginCalls, 1, '로그인 1회')
      assert.equal(H.here(page), '/home', '로그인 성공(완료 사용자) → /home')
      pass('로그인 성공(온보딩 완료) → /home')
    }

    // ── 6. 로딩·빈·오류·사진 없음·긴 문구 ──
    {
      const { page, flags } = await open(browser, PC, { works: 'gate' })
      await page.goto(BASE + '/home'); await page.waitForSelector('header ~ main h1'); await sleep(300)
      assert.ok(await page.getByText('저장한 작업을 불러오고 있어요.').first().isVisible(), '로딩 문구')
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).count(), 0, '로딩 중에는 작업 CTA 없음')
      assert.equal(await page.locator('section[aria-label="공방 작업 현황"] a').first().innerText().then((t) => /…/.test(t)), true, '요약은 …로 표시(0개 아님)')
      assert.deepEqual((await contrast(page)).fails, [], '로딩 대비')
      flags.release(); await homeReady(page)
      assert.ok(await page.getByRole('link', { name: '작업 이어하기' }).isVisible(), '로딩 뒤 정상')
      pass('로딩 상태: 문구·요약 … 표시(거짓 0 없음)·CTA 없음 → 해제 뒤 정상')
    }
    {
      const { page } = await open(browser, PC, { works: [] })
      await goto(page, '/home'); await homeReady(page)
      assert.equal(await page.locator('section[aria-labelledby="home-feature-title"] h2').innerText(), '작품을 소개할 첫 자료를 만들어 볼까요?')
      assert.equal(await page.getByRole('link', { name: '새 작업 만들기' }).getAttribute('href'), '/work/new', '새 작업 만들기는 링크만(생성 없음)')
      assert.match(await page.locator('section[aria-label="공방 작업 현황"] a').first().innerText(), /0개/, '사실인 0개')
      const states = await page.locator('section[aria-labelledby="home-flow-title"] li').evaluateAll((li) => li.map((n) => n.dataset.state))
      assert.deepEqual(states, ['done', 'done', 'current', 'unavailable'])
      assert.ok(!(await page.getByRole('alert').count()), '빈 상태는 오류가 아님')
      assert.deepEqual((await contrast(page)).fails, [], '빈 상태 대비')
      await H.shot(page, 'ui4b-pc-home-empty')
      pass('빈 상태: 첫 작업 안내·새 작업 링크·0개(사실)·오류 아님·대비')
    }
    {
      const noPhoto = H.completeReady(); noPhoto.state.products = [H.productRow({ images: [], primaryImageId: null })]
      const { page } = await open(browser, PC, { works: [], fake: noPhoto })
      await goto(page, '/home'); await homeReady(page)
      assert.equal(await page.locator('section[aria-labelledby="home-feature-title"] img').count(), 0, '사진 없음: 이미지 없음')
      assert.ok(await page.getByText('등록한 상품 사진 없음').isVisible())
      const states = await page.locator('section[aria-labelledby="home-flow-title"] li').evaluateAll((li) => li.map((n) => [n.dataset.state, n.querySelector('p').textContent]))
      assert.equal(states[1][0], 'current', '사진 미등록은 상품과 사진 단계가 현재: ' + JSON.stringify(states))
      assert.match(states[1][1], /사진은 아직 등록하지 않았어요/)
      assert.deepEqual((await contrast(page)).fails, [], '사진 없음 대비')
      pass('사진 없음: 중립 표면·문구, 상품과 사진 단계는 사진 미등록으로 현재(온보딩 미완료와 구분)')
    }
    {
      const { page, flags } = await open(browser, PC, { works: 'error' })
      await goto(page, '/home'); await page.getByText('저장한 작업을 불러오지 못했어요.').first().waitFor(); await sleep(300)
      assert.ok(await page.getByText('작업 목록 서버가 응답하지 못했어요.').first().isVisible(), '서버 오류 문구 표시')
      assert.match(await page.locator('section[aria-label="공방 작업 현황"] a').first().innerText(), /확인 못 함/, '요약은 0개가 아니라 확인 못 함')
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).count(), 0, '오류에서 작업 CTA 없음')
      assert.deepEqual((await contrast(page)).fails, [], '오류 대비')
      await H.shot(page, 'ui4b-pc-home-error')
      const before = flags.listCalls
      flags.mode = 'ok'
      await page.getByRole('button', { name: '다시 불러오기' }).click(); await homeReady(page)
      assert.equal(flags.listCalls, before + 1, '재시도는 목록 조회 1회')
      assert.ok(await page.getByRole('link', { name: '작업 이어하기' }).isVisible(), '재시도 뒤 정상')
      pass('오류 상태: 오류 문구·요약 확인 못 함·CTA 없음·대비, 다시 불러오기 1회 조회 → 정상')
    }
    for (const [label, size] of [['pc', PC], ['mobile', MOBILE], ['short', SHORT]]) {
      const LONG = '아주긴작업이름'.repeat(25)
      const longFake = H.completeReady(); longFake.state.products = [H.productRow({ name: '아주긴상품이름'.repeat(20) })]
      const { page } = await open(browser, size, { fake: longFake, works: [work('9100', LONG, 'DETAIL_PAGE', '2026-12-05T08:30:00Z')] })
      await goto(page, '/home'); await homeReady(page)
      assert.ok(await H.noHorizontalScroll(page), label + ' 긴 제목 가로 스크롤 없음')
      assert.deepEqual(await H.overflowing(page), [], label + ' 긴 제목 화면 밖 요소 없음')
      const cta = await rect(page, 'a[href="/work/projects/9100"]')
      assert.ok(cta.r <= size[0] && cta.x >= 0, label + ' 버튼이 화면 안: ' + JSON.stringify(cta))
      const clipped = await page.evaluate(() => [...document.querySelectorAll('main h2, main strong')].filter((el) => el.scrollWidth > el.clientWidth + 1).map((el) => el.textContent.slice(0, 20)))
      assert.deepEqual(clipped, [], label + ' 긴 제목이 잘리지 않고 줄바꿈')
      if (label === 'short') {
        const sizeNow = await page.evaluate(() => ({ h: document.documentElement.scrollHeight, v: innerHeight }))
        assert.ok(sizeNow.h > sizeNow.v, '낮은 화면은 스크롤로 접근')
        await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
        assert.ok(await page.locator('section[aria-label="공방 작업 현황"] a').last().isVisible(), '낮은 화면 끝의 요약까지 닿는다')
      }
    }
    pass('긴 작업·상품 이름: PC·모바일·낮은 화면 가로 스크롤·잘림 없음, 낮은 화면 끝까지 스크롤')

    // ── 7. 쓰기·AI 요청 없음 ──
    {
      // 쓰기는 요청을 보낸 화면(frame 경로)으로 분류한다: 관리 화면(/home·/work·/growth·…)에서 나간 쓰기는 0이어야 한다.
      // 문답 화면(/questions/*)의 기존 저장·정리 요청과 로그인 화면의 로그인 POST는 이번 홈 작업과 무관한 기존 동작이다.
      const own = (w) => /@\/(questions\/|login$)/.test(w)
      const fromManagement = writes.filter((w) => !own(w))
      assert.deepEqual(fromManagement, [], '관리 화면(홈 포함) 진입·이동에서 나간 쓰기 요청 0건')
      const fromOther = writes.filter(own)
      assert.ok(fromOther.every((w) => /^(PUT \/api\/onboarding\/progress|POST \/api\/onboarding\/checkpoints\/[A-Z]+\/build|POST \/api\/auth\/login)/.test(w)), '문답·로그인 화면의 기존 요청만: ' + fromOther.join())
      assert.deepEqual(readsOfDocuments, [], '문서·검토·AI 작업 요청 없음(EP-WR-12/13·AI 접수 없음)')
      pass('관리 화면(홈 포함)에서 나간 쓰기 요청 0건, 문서/AI 요청 0건 (문답·로그인 화면의 기존 요청 ' + fromOther.length + '건은 별도 분류)')
    }
    console.log('TOTAL ' + passed + ' PASS')
  } finally {
    await browser.close()
  }
}
main().catch((error) => { console.error('FAIL', error); process.exit(1) })
