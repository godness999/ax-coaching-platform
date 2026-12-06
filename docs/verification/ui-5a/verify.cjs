// UI-5A 제작 메인(/work)·전체 목록(/work/library)·새 작업(/work/new) v28 디자인 검증(실제 Chromium + 모의 HTTP).
// 서버·DB·AI는 쓰지 않고 /api/** 를 ui-3b/harness.cjs의 fake와 이 파일의 작업 목록·생성 fake가 대신한다.
// 모의 HTTP 검증이므로 실제 서버 인증(세션·CSRF)·MySQL 저장·계정 간 격리 검증이 아니다. 실서버 통합 검증은 UI-7(docs/verification/auth-frontend/, server-work/)에서 한다.
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5197 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5197 SHOTS=<저장 폴더> node docs/verification/ui-5a/verify.cjs
// 스크린샷은 저장소 밖(SHOTS)에 둔다. 저장소에는 검증 스크립트·기록만 추적한다.
const H = require('../ui-3b/harness.cjs')
const { assert, BASE, until, sleep } = H

let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }
const PC = [1280, 720]
const MOBILE = [390, 844]
const SHORT = [390, 640]
const writes = []
const aiOrDocs = []
const time = '2026-12-01T03:00:00Z'
const work = (id, title, type, updatedAt, extra = {}) => ({ workProjectId: id, version: '2', workType: type, status: 'DRAFT', step: 1, title, context: null, concept: null, productId: H.productId, productAvailable: true, createdAt: time, updatedAt, ...extra })
const WORKS = [work('9002', '새로 만든 SNS 소개', 'SNS_IMAGE', '2026-12-02T01:00:00Z'), work('9001', '가장 최근에 고친 상세 소개', 'DETAIL_PAGE', '2026-12-05T08:30:00Z'), work('9000', '오래된 인쇄물', 'PRINT', '2026-11-30T01:00:00Z', { productId: null }), work('8999', '네 번째 웹 시안', 'WEB_LAYOUT', '2026-11-29T01:00:00Z')]
const page200 = (items) => ({ page: 0, size: 100, totalElements: String(items.length), totalPages: items.length ? 1 : 0, hasNext: false, items })
const envelope = (status, json) => ({ status, json })
const meta = { requestId: 'r', replayed: false }
const failure = (code, message, status = 500) => envelope(status, { error: { code, message, fieldErrors: [], details: {} }, meta })

// works: 배열(정상) | 'error'(500) | 'gate'(release까지 지연). create: 'ok'(201) | 'reject'(422 확정 실패) | 'fail'(500 결과 불명) | 'gate'(createRelease까지 지연)
async function open(browser, size, { fake = H.completeReady(), works = WORKS, create = 'ok', meOut = false } = {}) {
  const s = await H.session(browser, fake, size)
  const flags = { meOut, release: null, createRelease: null, listCalls: 0, creates: [], mode: Array.isArray(works) ? 'ok' : works, works, create }
  s.flags = flags
  const gate = new Promise((r) => { flags.release = r })
  const createGate = new Promise((r) => { flags.createRelease = r })
  await s.page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const key = request.method() + ' ' + pathname
    if (request.method() !== 'GET') writes.push(key + ' @' + new URL(request.frame().url()).pathname)
    if (/\/documents?\b|\/description|\/reviews|\/ai-jobs/.test(pathname)) aiOrDocs.push(key)
    if (key === 'GET /api/auth/me' && flags.meOut) return route.fulfill(failure('UNAUTHENTICATED', '로그인이 필요해요.', 401))
    if (key === 'GET /api/work-projects') {
      flags.listCalls += 1
      if (flags.mode === 'gate') await gate
      if (flags.mode === 'error') return route.fulfill(failure('INTERNAL_ERROR', '작업 목록 서버가 응답하지 못했어요. ' + H.LONG))
      const items = Array.isArray(flags.works) ? flags.works : WORKS
      return route.fulfill(envelope(200, { data: page200(items), meta }))
    }
    if (key === 'POST /api/work-projects') {
      flags.creates.push({ key: request.headers()['idempotency-key'], body: request.postDataJSON() })
      if (flags.create === 'gate') await createGate
      if (flags.create === 'reject') return route.fulfill(failure('VALIDATION_FAILED', '작업 이름을 확인해 주세요. 서버가 요청을 받아들이지 않았어요. ' + H.LONG, 422))
      if (flags.create === 'fail') return route.fulfill(failure('INTERNAL_ERROR', '작업을 저장하지 못했어요. 잠시 뒤 다시 시도해 주세요. ' + H.LONG))
      const body = request.postDataJSON()
      const created = work('9500', body.title, body.workType, '2026-12-06T01:00:00Z', { step: 0, productId: body.productId })
      flags.works = [created, ...(Array.isArray(flags.works) ? flags.works : WORKS)]
      return route.fulfill(envelope(201, { data: created, meta }))
    }
    if (/^GET \/api\/work-projects\/\d+$/.test(key)) {
      const id = pathname.split('/').pop()
      const found = (Array.isArray(flags.works) ? flags.works : WORKS).find((w) => w.workProjectId === id)
      return found ? route.fulfill(envelope(200, { data: found, meta })) : route.fulfill(failure('NOT_FOUND', '없는 작업이에요.', 404))
    }
    return route.fallback()
  })
  return s
}
const ready = async (page) => { await page.waitForSelector('header ~ main h1'); await page.waitForFunction(() => !document.querySelector('main')?.textContent.includes('저장한 작업을 불러오고 있어요.') || document.querySelector('[role=alert]')); await sleep(300) }
const goto = async (page, path) => { await page.goto(BASE + path); await ready(page) }
const gotoNew = async (page, path = '/work/new') => { await page.goto(BASE + path); await page.waitForSelector('main#main-content h1'); await sleep(350) }
// 데스크톱 왼쪽 메뉴는 닫혀(inert) 있으므로 트리거를 눌러 연 뒤 링크를 누른다.
const viaMenu = async (page, name) => {
  await page.getByRole('button', { name: '주 메뉴 열기' }).click()
  await page.locator('nav[aria-label="주 메뉴"]').getByRole('link', { name, exact: true }).click()
}
const theme = (page, selector) => page.locator(selector).first().evaluate((el) => { const c = getComputedStyle(el); return { image: c.backgroundImage, color: c.backgroundColor, font: c.fontFamily } })
const gradient = /linear-gradient\(160deg, rgb\(28, 42, 49\) 0%, rgb\(35, 54, 62\) 55%, rgb\(48, 71, 79\) 100%\)/

// 보이는 글자의 WCAG 대비(UI-4A·4B와 같은 방식, 배경 그라데이션 3지점·사진 위 글자는 사진 없는 표면 값으로 계산).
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
      if (opacity === 0) continue // 마우스·초점이 올라올 때만 보이는 진행 번호(UI-R4 원본 진행 선)
      const fg = num(s.color); fg[3] *= opacity
      const photoCard = el.closest('section[class*="feature"]')
      // 견본(문서·SNS·웹·인쇄 미리보기)은 aria-hidden 장식이라 위에서 제외된다. 사진 위 글자는 사진이 없는 표면(#1C3941 + 어두운 겹침)에서 확인한다.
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

const clearOfMobileNav = (page) => page.evaluate(() => {
  window.scrollTo(0, document.documentElement.scrollHeight)
  const nav = document.querySelector('nav[aria-label="모바일 주 메뉴"]').getBoundingClientRect()
  const last = [...document.querySelectorAll('main *')].filter((el) => el.getClientRects().length && getComputedStyle(el).visibility !== 'hidden').reduce((max, el) => Math.max(max, el.getBoundingClientRect().bottom), 0)
  return { navTop: Math.round(nav.top), contentBottom: Math.round(last) }
})
// 고정 하단 줄(새 작업)에 가려지지 않고 스크롤로 닿는지: 끝까지 내린 뒤 시작 버튼이 하단 줄 위·화면 안에 있어야 한다.
const startButtonReachable = async (page) => {
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
  const b = await page.getByRole('button', { name: '이 작업 시작하기' }).boundingBox()
  const vh = page.viewportSize().height
  return { top: Math.round(b.y), bottom: Math.round(b.y + b.height), vh }
}
const optionsRect = (page) => page.getByRole('group', { name: '만들 결과물 선택' }).evaluate((el) => { const r = el.getBoundingClientRect(); return { r: r.right, l: r.left, w: r.width } })

async function main() {
  const browser = await H.launch()
  try {
    // ── 1. 제작 메인: 완료 사용자 접근·MAIN 테마·구성 ──
    {
      const { page, errors } = await open(browser, PC)
      await goto(page, '/work')
      assert.equal(H.here(page), '/work', '완료 사용자의 /work 접근')
      assert.equal(await page.title(), '제작 · DEPTH')
      const t = await theme(page, 'div[data-depth-theme="main"]')
      assert.match(t.image, gradient, 'MAIN 그라데이션')
      assert.match(t.font, /SUITE/i)
      assert.ok(await page.evaluate(() => document.fonts.check('16px SUITE')), 'SUITE 로드')
      assert.equal(await page.evaluate(() => document.documentElement.getAttribute('data-depth-theme') + '|' + document.body.getAttribute('data-depth-theme')), 'null|null', 'html/body에는 테마 없음')
      assert.equal(await page.locator('main h1').innerText(), '작품을 소개할 자료를 만들어요.')
      assert.ok(await page.getByText('확정한 브랜드와 상품 정보를 불러와, 필요한 형태로 이어갑니다.').isVisible())
      // 유형 카드 4개(새 작업 링크, 생성 없음)
      const quick = await page.locator('ul[aria-label="만들 결과물 고르기"] a').evaluateAll((a) => a.map((n) => [n.querySelector('strong').textContent, n.getAttribute('href')]))
      assert.deepEqual(quick, [['상품 소개 페이지', '/work/new?type=DETAIL_PAGE'], ['SNS 이미지', '/work/new?type=SNS_IMAGE'], ['웹 시안', '/work/new?type=WEB_LAYOUT'], ['인쇄물', '/work/new?type=PRINT']])
      // 이어갈 작업·목록(서버 목록 순서 그대로: 첫 항목이 이어갈 작업, 목록은 최근 3개)
      assert.equal(await page.locator('section[aria-labelledby="work-feature-title"] h2').innerText(), '새로 만든 SNS 소개')
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).getAttribute('href'), '/work/projects/9002')
      const rows = await page.locator('section[aria-labelledby="work-record-title"] ul a').evaluateAll((a) => a.map((n) => n.innerText.replace(/\s+/g, ' ').trim()))
      assert.equal(rows.length, 3, '/work에는 최근 3개')
      assert.match(rows[0], /^SNS 한 장 · 작성 중 새로 만든 SNS 소개 .*저장$/, '행: 유형 · 상태 → 제목 → 저장 시각: ' + rows[0])
      assert.equal(await page.locator('section[aria-labelledby="work-record-title"] header span').innerText(), '4개')
      assert.equal(await page.getByRole('link', { name: /전체 4개 작업/ }).getAttribute('href'), '/work/library')
      for (const [name, href] of [['확정한 결과물', '/work/exports'], ['상품과 사진', '/assets/products'], ['브랜드 기준', '/workshop']]) assert.equal(await page.getByRole('link', { name }).getAttribute('href'), href)
      // 데스크톱 2열(1:1)
      const f = await page.locator('section[aria-labelledby="work-feature-title"]').boundingBox(), r = await page.locator('section[aria-labelledby="work-record-title"]').boundingBox()
      assert.ok(Math.abs(f.width - r.width) < 2 && r.x > f.x + f.width, '데스크톱 2열 1:1: ' + JSON.stringify([f.width, r.width]))
      assert.ok(await H.noHorizontalScroll(page))
      assert.deepEqual(await H.overflowing(page), [])
      const c = await contrast(page); assert.deepEqual(c.fails, [], '대비: ' + JSON.stringify(c.fails)); assert.ok(c.checked > 20)
      await H.shot(page, 'ui5a-pc-work')
      assert.deepEqual(errors, [], '페이지 오류 없음')
      pass('제작 메인: /work 접근·MAIN·SUITE·제목·유형 4링크·이어갈 작업·3행·전체 링크·1:1 2열·대비(' + c.checked + '건)')
    }

    // ── 2. /home ↔ /work 왕복, 새로고침 후 조회 ──
    {
      const { page, flags } = await open(browser, PC)
      await page.goto(BASE + '/'); await ready(page)
      assert.equal(H.here(page), '/home')
      await viaMenu(page, '제작'); await ready(page)
      assert.equal(H.here(page), '/work', '메뉴로 /work')
      assert.ok(await page.getByRole('link', { name: '작업 이어하기' }).isVisible())
      await viaMenu(page, '홈'); await page.waitForSelector('header ~ main h1'); await sleep(300)
      assert.equal(H.here(page), '/home', '메뉴로 /home 복귀(리다이렉트 아님)')
      await goto(page, '/work')
      const before = flags.listCalls
      await page.reload(); await ready(page)
      assert.equal(H.here(page), '/work', '새로고침 후 /work 유지(홈으로 이동하지 않음)')
      assert.ok(flags.listCalls > before, '새로고침 뒤 서버 목록을 다시 조회(Provider 기존 동작: ' + (flags.listCalls - before) + '회)')
      assert.equal(await page.locator('section[aria-labelledby="work-feature-title"] h2').innerText(), '새로 만든 SNS 소개', '새로고침 뒤 기존 작업 조회')
      pass('/home → /work → /home 이동, /work는 독립(새로고침 유지)·새로고침 뒤 서버 목록 재조회')
    }

    // ── 3. 작업 이어하기·전체 목록 ──
    {
      const { page } = await open(browser, PC)
      await goto(page, '/work')
      await page.getByRole('link', { name: '작업 이어하기' }).click()
      await page.waitForURL(/\/work\/projects\/9002$/)
      await goto(page, '/work')
      await page.locator('section[aria-labelledby="work-record-title"] ul a').nth(1).click()
      await page.waitForURL(/\/work\/projects\/9001$/)
      await goto(page, '/work')
      await page.getByRole('link', { name: /전체 4개 작업/ }).click(); await ready(page)
      assert.equal(H.here(page), '/work/library')
      assert.equal(await page.locator('main h1').innerText(), '모든 작업')
      assert.equal(await page.locator('section[aria-labelledby="work-library-title"] ul a').count(), 4, '전체 목록은 4개 모두(축소 없음)')
      assert.equal(await page.locator('section[aria-labelledby="work-library-title"] header span').innerText(), '4개')
      const c = await contrast(page); assert.deepEqual(c.fails, [])
      await H.shot(page, 'ui5a-pc-library')
      await page.locator('section[aria-labelledby="work-library-title"] ul a').nth(3).click()
      await page.waitForURL(/\/work\/projects\/8999$/)
      pass('이어하기·행 클릭 → 해당 작업 경로, 전체 목록 4개 모두·개수·대비')
    }

    // ── 4. 빈 상태·오류·로딩 ──
    {
      const { page, flags } = await open(browser, PC, { works: [] })
      await goto(page, '/work')
      assert.equal(await page.locator('section[aria-labelledby="work-feature-title"] h2').innerText(), '작품을 소개할 첫 자료를 만들어 볼까요?')
      assert.ok(await page.getByRole('heading', { name: '첫 작업을 시작해 보세요.' }).isVisible(), '빈 상태 제목')
      assert.equal(await page.getByRole('link', { name: '새 작업 시작하기' }).getAttribute('href'), '/work/new')
      assert.equal(await page.getByRole('link', { name: /전체 \d+개 작업/ }).count(), 0, '작업이 없으면 전체 링크 없음')
      assert.equal(await page.getByRole('alert').count(), 0, '빈 상태는 오류가 아님')
      assert.equal(flags.creates.length, 0, '빈 상태에서 작업을 만들지 않음')
      assert.deepEqual((await contrast(page)).fails, [])
      await H.shot(page, 'ui5a-pc-work-empty')
      await goto(page, '/work/library')
      assert.ok(await page.getByRole('heading', { name: '아직 만든 작업이 없어요.' }).isVisible(), '전체 목록 빈 상태')
      await H.shot(page, 'ui5a-pc-library-empty')
      pass('빈 상태: 첫 작업 안내·새 작업 링크(생성 없음)·오류 아님·전체 목록 빈 상태·대비')
    }
    {
      const { page, flags } = await open(browser, PC, { works: 'error' })
      await goto(page, '/work')
      assert.ok(await page.getByRole('alert').getByText(/작업 목록 서버가 응답하지 못했어요/).isVisible(), '서버 오류 문구')
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).count(), 0, '오류에서 이어하기 CTA 없음')
      assert.equal(await page.getByRole('link', { name: '새 작업 시작하기' }).count(), 0, '오류에서 새 작업 시작 CTA 없음(없다고 단정하지 않음)')
      assert.equal(await page.getByRole('button', { name: '다시 불러오기' }).count(), 2, '피처·목록의 다시 불러오기')
      assert.ok(await H.noHorizontalScroll(page), '긴 오류 문구 가로 스크롤 없음')
      assert.deepEqual((await contrast(page)).fails, [])
      await H.shot(page, 'ui5a-pc-work-error')
      const before = flags.listCalls
      flags.mode = 'ok'
      await page.getByRole('button', { name: '다시 불러오기' }).last().click(); await ready(page)
      assert.equal(flags.listCalls, before + 1, '재시도는 목록 조회 1회')
      assert.ok(await page.getByRole('link', { name: '작업 이어하기' }).isVisible(), '재시도 뒤 정상')
      pass('조회 실패: 오류 문구·CTA 없음·대비·긴 문구 줄바꿈, 다시 불러오기 1회 조회 → 정상')
    }
    {
      const { page, flags } = await open(browser, PC, { works: 'gate' })
      await page.goto(BASE + '/work'); await page.waitForSelector('header ~ main h1'); await sleep(300)
      assert.ok(await page.getByText('저장한 작업을 불러오고 있어요.').first().isVisible(), '로딩 문구')
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).count(), 0)
      assert.equal(await page.getByRole('link', { name: '새 작업 시작하기' }).count(), 0, '로딩 중 시작 CTA 없음')
      assert.deepEqual((await contrast(page)).fails, [])
      flags.release(); await ready(page)
      assert.ok(await page.getByRole('link', { name: '작업 이어하기' }).isVisible())
      pass('로딩: 문구·CTA 없음·대비 → 해제 뒤 정상')
    }

    // ── 5. 새 작업: 테마·구성 ──
    {
      const { page, errors, flags } = await open(browser, PC)
      await gotoNew(page)
      assert.equal(H.here(page), '/work/new')
      const t = await theme(page, 'div[data-depth-theme="main"][data-screen="gallery"]')
      assert.match(t.image, gradient, '새 작업 MAIN 그라데이션')
      assert.match(t.font, /SUITE/i)
      assert.equal(await page.locator('div[data-depth-theme="main"]').count(), 1, '집중 셸 하나만 MAIN')
      assert.equal(await page.locator('aside[aria-label="서버 연동 안내"]').getAttribute('data-depth-theme'), 'main', '서버 안내도 MAIN으로 이어짐')
      assert.equal(await page.locator('main h1').innerText(), '무엇을 만들고 싶나요?')
      const h1 = await page.locator('main h1').evaluate((el) => { const s = getComputedStyle(el); return [s.fontSize, s.fontWeight, s.color] })
      assert.equal(h1[1], '700'); assert.equal(h1[2], 'rgb(255, 255, 255)')
      const options = page.getByRole('group', { name: '만들 결과물 선택' }).getByRole('button')
      assert.equal(await options.count(), 4)
      assert.equal(await options.first().getAttribute('aria-pressed'), 'true', '기본 선택: 상세페이지')
      const card = await options.first().evaluate((el) => { const s = getComputedStyle(el); return [s.borderTopColor, s.borderTopLeftRadius, s.backgroundColor] })
      assert.equal(card[1], '10px'); assert.match(card[0], /255, 255, 255/, '선택 카드 흰색 계열 테두리'); assert.match(card[2], /53, 76, 88/, '선택 카드 표면')
      const idle = await options.nth(1).evaluate((el) => getComputedStyle(el).backgroundColor)
      assert.match(idle, /27, 44, 53/, '미선택 카드 표면')
      const grid = await page.getByRole('group', { name: '만들 결과물 선택' }).evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(' ').length)
      assert.equal(grid, 2, '데스크톱 2열 갤러리')
      assert.equal(await page.getByRole('link', { name: '나중에 이어하기' }).getAttribute('href'), '/work')
      const next = await page.getByRole('button', { name: '이 작업 시작하기' }).evaluate((el) => { const s = getComputedStyle(el); return [s.backgroundColor, s.color, el.getBoundingClientRect().height] })
      assert.equal(next[0], 'rgb(255, 255, 255)'); assert.equal(next[1], 'rgb(23, 53, 65)'); assert.ok(next[2] >= 44)
      assert.ok(await H.noHorizontalScroll(page)); assert.deepEqual(await H.overflowing(page), [])
      const c = await contrast(page, 'div[data-screen="gallery"]'); assert.deepEqual(c.fails, [], '대비: ' + JSON.stringify(c.fails)); assert.ok(c.checked > 8)
      assert.equal(flags.creates.length, 0, '화면을 열기만 해서는 저장하지 않음')
      await H.shot(page, 'ui5a-pc-new')
      assert.deepEqual(errors, [])
      pass('새 작업(PC): MAIN·SUITE·제목 700·4카드 2열·선택/미선택 표면·시작 버튼 흰색(44↑)·대비(' + c.checked + '건)·열기만으로 저장 없음')
    }
    // 유형 카드 → 새 작업의 유형 미리 선택(?type=)
    {
      const { page, flags } = await open(browser, PC)
      await goto(page, '/work')
      await page.getByRole('link', { name: /웹 시안/ }).click()
      await page.waitForSelector('main#main-content h1'); await sleep(300)
      assert.equal(H.here(page), '/work/new?type=WEB_LAYOUT')
      assert.equal(await page.getByRole('button', { name: /웹 시안/ }).getAttribute('aria-pressed'), 'true', '유형 카드가 준 유형으로 미리 선택')
      assert.equal(await page.getByRole('button', { name: /상품 소개 페이지/ }).getAttribute('aria-pressed'), 'false')
      assert.equal(flags.creates.length, 0, '유형 카드를 눌러도 작업은 만들지 않음')
      await gotoNew(page, '/work/new?type=BOGUS')
      assert.equal(await page.getByRole('button', { name: /상품 소개 페이지/ }).getAttribute('aria-pressed'), 'true', '알 수 없는 유형은 기본값')
      pass('유형 카드 → /work/new?type= 미리 선택(저장 없음), 알 수 없는 값은 기본 유형')
    }

    // ── 6. 새 작업: 생성·중복 방지·실패·재시도 ──
    {
      const { page, flags } = await open(browser, PC, { create: 'gate' })
      await gotoNew(page, '/work/new?type=SNS_IMAGE')
      const start = page.getByRole('button', { name: '이 작업 시작하기' })
      await start.evaluate((b) => { b.click(); b.click(); b.click() })
      await until(() => flags.creates.length >= 1, '생성 요청')
      await sleep(400)
      assert.equal(flags.creates.length, 1, '요청 중 중복 제출 방지(여러 번 눌러도 1회)')
      assert.equal(await start.getAttribute('aria-busy'), 'true'); assert.ok(await start.isDisabled(), '요청 중 버튼 비활성')
      assert.ok(await page.getByText('작업을 저장하고 있어요.').isVisible())
      assert.ok(await page.getByRole('group', { name: '만들 결과물 선택' }).getByRole('button').first().isDisabled(), '요청 중 카드 비활성')
      assert.deepEqual(Object.keys(flags.creates[0].body).sort(), ['productId', 'title', 'workType'])
      assert.equal(flags.creates[0].body.workType, 'SNS_IMAGE'); assert.ok(flags.creates[0].key, 'Idempotency-Key')
      const c = await contrast(page, 'div[data-screen="gallery"]'); assert.deepEqual(c.fails, [], '요청 중 대비')
      flags.createRelease()
      await page.waitForURL(/\/work\/projects\/9500$/)
      pass('생성: 요청 중 중복 제출 1회·버튼/카드 비활성·상태 문구·본문 3필드·멱등 키 → 성공 뒤 /work/projects/<id>')
    }
    {
      const { page, flags } = await open(browser, PC, { create: 'reject' })
      await gotoNew(page)
      await page.getByRole('button', { name: '이 작업 시작하기' }).click()
      await page.getByRole('alert').filter({ hasText: '작업 이름을 확인해 주세요' }).waitFor()
      await page.getByRole('button', { name: '다시 시도' }).waitFor()
      assert.equal(H.here(page), '/work/new', '실패하면 이동하지 않음')
      assert.equal(flags.creates.length, 1)
      assert.ok(await H.noHorizontalScroll(page), '긴 오류 문구 줄바꿈')
      assert.deepEqual(await H.overflowing(page), [])
      const c = await contrast(page, 'div[data-screen="gallery"]'); assert.deepEqual(c.fails, [], '오류 대비: ' + JSON.stringify(c.fails))
      assert.ok(await page.getByRole('group', { name: '만들 결과물 선택' }).getByRole('button').first().isEnabled(), '확정 실패(422)면 카드 다시 선택 가능')
      assert.equal(await page.getByRole('button', { name: '다시 시도' }).count(), 1, '기존 동작: 실패 안내에 다시 시도 버튼')
      await H.shot(page, 'ui5a-pc-new-error-422')
      // 재시도: 서버가 회복하면 같은 화면에서 다시 시작 → 성공
      flags.create = 'ok'
      await page.getByRole('button', { name: '이 작업 시작하기' }).click()
      await page.waitForURL(/\/work\/projects\/9500$/)
      assert.equal(flags.creates.length, 2, '재시도는 새 생성 요청 1회')
      assert.notEqual(flags.creates[0].key, flags.creates[1].key, '확정 실패 뒤 다시 누르면 새 요청(새 멱등 키)')
      pass('확정 실패(422): 오류 안내(긴 문구 줄바꿈)·이동 없음·대비·카드 재선택 가능·다시 시도 버튼 → 다시 시작은 새 키로 성공')
    }
    {
      const { page, flags } = await open(browser, PC, { create: 'fail' })
      await gotoNew(page, '/work/new?type=SNS_IMAGE')
      await page.getByRole('button', { name: '이 작업 시작하기' }).click()
      await page.getByRole('button', { name: '다시 시도' }).waitFor()
      assert.match(await page.getByRole('alert').innerText(), /작업을 저장하지 못했어요/)
      assert.equal(H.here(page), '/work/new?type=SNS_IMAGE', '서버 5xx는 이동하지 않음')
      assert.ok(await page.getByRole('group', { name: '만들 결과물 선택' }).getByRole('button').first().isDisabled(), '결과 불명이면 같은 요청 확인을 위해 카드 고정(기존 동작)')
      assert.ok(await H.noHorizontalScroll(page)); assert.deepEqual(await H.overflowing(page), [])
      const c = await contrast(page, 'div[data-screen="gallery"]'); assert.deepEqual(c.fails, [], '결과 불명 대비: ' + JSON.stringify(c.fails))
      await H.shot(page, 'ui5a-pc-new-error')
      flags.create = 'ok'
      await page.getByRole('button', { name: '다시 시도' }).click()
      await page.waitForURL(/\/work\/projects\/9500$/)
      assert.equal(flags.creates.length, 2); assert.deepEqual(flags.creates[0], flags.creates[1], '같은 키·같은 본문 재확인')
      pass('결과 불명(5xx): 안내·이동 없음·카드 고정·대비 → 다시 시도는 같은 키·본문으로 성공')
    }
    {
      // 응답 유실(네트워크 끊김): 같은 키·같은 본문으로 '다시 시도'
      const { page, flags } = await open(browser, PC)
      await gotoNew(page, '/work/new?type=PRINT')
      let first = true
      await page.route('**/api/work-projects', async (route) => {
        if (route.request().method() !== 'POST') return route.fallback()
        if (first) { first = false; flags.creates.push({ key: route.request().headers()['idempotency-key'], body: route.request().postDataJSON() }); return route.abort('failed') }
        return route.fallback()
      })
      await page.getByRole('button', { name: '이 작업 시작하기' }).click()
      await page.getByRole('button', { name: '다시 시도' }).waitFor()
      assert.ok(await page.getByRole('alert').isVisible(), '결과 불명 안내')
      await page.getByRole('button', { name: '다시 시도' }).click()
      await page.waitForURL(/\/work\/projects\/9500$/)
      assert.equal(flags.creates.length, 2)
      assert.deepEqual(flags.creates[0], flags.creates[1], '같은 키·같은 본문 재전송')
      pass('응답 유실: 안내·다시 시도는 같은 Idempotency-Key·같은 본문으로 재전송')
    }
    // 생성 후 새로고침/재개: 만든 작업이 목록과 이어하기에 보인다
    {
      const { page } = await open(browser, PC)
      await gotoNew(page)
      await page.getByRole('button', { name: '이 작업 시작하기' }).click()
      await page.waitForURL(/\/work\/projects\/9500$/)
      await page.waitForSelector('main'); await sleep(400)
      await page.goto(BASE + '/work'); await ready(page)
      assert.equal(await page.locator('section[aria-labelledby="work-feature-title"] h2').innerText(), (await page.locator('section[aria-labelledby="work-record-title"] ul strong').first().innerText()))
      assert.equal(await page.getByRole('link', { name: '작업 이어하기' }).getAttribute('href'), '/work/projects/9500', '생성한 작업이 이어갈 작업')
      pass('생성한 작업이 /work의 이어갈 작업·목록에 나타나 재개 가능')
    }

    // ── 7. 나가기·접근 제한 ──
    {
      const { page, flags } = await open(browser, PC)
      await gotoNew(page)
      await page.getByRole('button', { name: '목록으로' }).click(); await ready(page)
      assert.equal(H.here(page), '/work', '목록으로 → /work')
      await gotoNew(page)
      await page.getByRole('link', { name: '나중에 이어하기' }).click(); await ready(page)
      assert.equal(H.here(page), '/work')
      assert.equal(flags.creates.length, 0)
      pass('새 작업에서 목록으로·나중에 이어하기 → /work(저장 없음)')
    }
    {
      const { page, state } = await open(browser, PC, { meOut: true })
      for (const path of ['/work', '/work/new', '/work/library']) {
        await page.goto(BASE + path); await page.waitForSelector('form'); await sleep(150)
        assert.equal(H.here(page), '/login', '비인증 ' + path + ' → /login')
      }
      assert.ok(!state.calls.some((c) => /\/api\/(onboarding|work-projects|results|products)/.test(c)), '업무 API 호출 없음')
      const blank = H.newFake(); Object.assign(blank.state.profile, { creatorName: null, workField: null, workshopName: null, version: '0' })
      const fresh = await open(browser, PC, { fake: blank })
      for (const path of ['/work', '/work/new']) {
        await fresh.page.goto(BASE + path); await fresh.page.waitForSelector('main h1'); await sleep(300)
        assert.equal(H.here(fresh.page), '/questions/welcome', '신규 ' + path + ' → 소개')
      }
      const mid = await open(browser, PC, { fake: H.startReady({ selected: true }) })
      for (const path of ['/work', '/work/new']) {
        await mid.page.goto(BASE + path); await mid.page.waitForSelector('main h1'); await sleep(400)
        assert.match(H.here(mid.page), /^\/questions\//, '미완료 ' + path + ' → 문답 재개: ' + H.here(mid.page))
      }
      assert.equal(await mid.page.locator('[data-depth-theme="main"]').count(), 0)
      pass('접근 제한: 비인증 /work·/work/new·/work/library → /login(업무 요청 없음), 신규 → 소개, 미완료 → 문답 재개')
    }

    // ── 8. 반응형: 모바일·낮은 화면 ──
    for (const [label, size] of [['mobile', MOBILE], ['short', SHORT]]) {
      const { page } = await open(browser, size)
      await goto(page, '/work')
      assert.ok(await H.noHorizontalScroll(page), label + ' /work 가로 스크롤 없음')
      assert.deepEqual(await H.overflowing(page), [])
      const quickCols = await page.locator('ul[aria-label="만들 결과물 고르기"]').evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(' ').length)
      assert.equal(quickCols, 2, label + ' 유형 카드 2열')
      const small = await page.locator('ul[aria-label="만들 결과물 고르기"] a, section[aria-labelledby="work-record-title"] ul a, footer a').evaluateAll((els) => els.filter((el) => el.getBoundingClientRect().height < 44).map((el) => el.textContent.trim().slice(0, 15)))
      assert.deepEqual(small, [], label + ' 눌러지는 영역 44px 이상')
      const clear = await clearOfMobileNav(page)
      assert.ok(clear.contentBottom <= clear.navTop, label + ' 하단 메뉴가 본문 끝을 가리지 않음: ' + JSON.stringify(clear))
      const c = await contrast(page); assert.deepEqual(c.fails, [], label + ' 대비')
      await H.shot(page, 'ui5a-' + label + '-work')
      if (label === 'mobile') {
        const long = '아주긴작업이름'.repeat(25)
        const longFake = H.completeReady(); longFake.state.products = [H.productRow({ name: '아주긴상품이름'.repeat(20) })]
        const l = await open(browser, size, { fake: longFake, works: [work('9100', long, 'DETAIL_PAGE', '2026-12-05T08:30:00Z'), ...WORKS.slice(0, 2)] })
        await goto(l.page, '/work')
        assert.ok(await H.noHorizontalScroll(l.page), '긴 작업 제목 가로 스크롤 없음')
        assert.deepEqual(await H.overflowing(l.page), [])
        const clipped = await l.page.evaluate(() => [...document.querySelectorAll('main h2, main strong')].filter((el) => el.scrollWidth > el.clientWidth + 1).map((el) => el.textContent.slice(0, 20)))
        assert.deepEqual(clipped, [], '긴 제목이 잘리지 않고 줄바꿈')
        await goto(l.page, '/work/library'); assert.ok(await H.noHorizontalScroll(l.page), '긴 제목 전체 목록 가로 스크롤 없음')
      }
    }
    pass('/work 모바일·낮은 화면: 가로 스크롤 없음·유형 2열·눌림 44px↑·하단 메뉴 비가림·대비·긴 제목 줄바꿈')
    {
      const { page } = await open(browser, MOBILE, { works: [] })
      await goto(page, '/work/library'); assert.ok(await H.noHorizontalScroll(page))
      await H.shot(page, 'ui5a-mobile-library-empty')
      const e = await open(browser, MOBILE, { works: 'error' })
      await goto(e.page, '/work'); assert.ok(await H.noHorizontalScroll(e.page)); assert.deepEqual(await H.overflowing(e.page), [])
      await H.shot(e.page, 'ui5a-mobile-work-error')
      const l = await open(browser, MOBILE)
      await goto(l.page, '/work/library'); await H.shot(l.page, 'ui5a-mobile-library')
      pass('모바일 전체 목록·빈 상태·조회 실패 가로 스크롤 없음')
    }
    for (const [label, size] of [['mobile', MOBILE], ['short', SHORT]]) {
      const { page, flags } = await open(browser, size, { create: 'fail' })
      await gotoNew(page)
      assert.ok(await H.noHorizontalScroll(page), label + ' 새 작업 가로 스크롤 없음')
      assert.deepEqual(await H.overflowing(page), [], label + ' 화면 밖 요소 없음')
      const opts = await optionsRect(page); assert.ok(opts.r <= size[0] && opts.l >= 0, label + ' 카드 영역이 화면 안')
      const cols = await page.getByRole('group', { name: '만들 결과물 선택' }).evaluate((el) => getComputedStyle(el).gridTemplateColumns.split(' ').length)
      assert.equal(cols, 1, label + ' 420px 이하는 카드 1열')
      const reach = await startButtonReachable(page)
      assert.ok(reach.bottom <= reach.vh && reach.top >= 0, label + ' 시작 버튼(본문 슬롯 맨 아래 줄)이 항상 화면 안: ' + JSON.stringify(reach))
      // UI-R4: 푸터 대신 본문 슬롯 맨 아래 줄. 본문 스크롤 칸을 끝까지 내렸을 때 마지막 카드가 그 줄에 가려지지 않는지 본다.
      await page.evaluate(() => { const row = document.querySelector('[aria-label="저장 상태와 다음 동작"]'); row.previousElementSibling.scrollTop = row.previousElementSibling.scrollHeight })
      const footer = await page.locator('[aria-label="저장 상태와 다음 동작"]').boundingBox()
      const lastCard = await page.getByRole('group', { name: '만들 결과물 선택' }).getByRole('button').last().boundingBox()
      assert.ok(lastCard.y + lastCard.height <= footer.y + 1, label + ' 본문 칸을 끝까지 내리면 마지막 카드가 저장 상태·시작 버튼 줄에 가려지지 않음: ' + JSON.stringify([lastCard.y + lastCard.height, footer.y]))
      const cards = await page.getByRole('group', { name: '만들 결과물 선택' }).getByRole('button').evaluateAll((els) => els.map((el) => Math.round(el.getBoundingClientRect().height)))
      assert.ok(cards.every((h) => h >= 44), label + ' 카드 높이 44↑')
      // 키보드: Tab으로 카드 → Space 선택 → aria-pressed
      await page.evaluate(() => window.scrollTo(0, 0))
      const second = page.getByRole('button', { name: /SNS 이미지/ })
      await second.focus(); await page.keyboard.press('Space')
      assert.equal(await second.getAttribute('aria-pressed'), 'true', label + ' 키보드 선택')
      const ring = await second.evaluate((el) => { const s = getComputedStyle(el); return [s.outlineStyle, s.outlineWidth, s.outlineColor] })
      assert.equal(ring[0], 'solid', label + ' 포커스 링'); assert.equal(ring[1], '2px')
      const c = await contrast(page, 'div[data-screen="gallery"]'); assert.deepEqual(c.fails, [], label + ' 대비: ' + JSON.stringify(c.fails))
      await H.shot(page, 'ui5a-' + label + '-new')
      // 대표 생성 오류 화면(낮은 화면)
      await page.getByRole('button', { name: '이 작업 시작하기' }).click(); await page.getByRole('button', { name: '다시 시도' }).waitFor()
      assert.ok(await H.noHorizontalScroll(page), label + ' 오류 가로 스크롤 없음')
      await page.evaluate(() => window.scrollTo(0, 0)); await sleep(100)
      assert.ok(await page.getByRole('alert').isVisible())
      await H.shot(page, 'ui5a-' + label + '-new-error')
      assert.equal(flags.creates.length, 1)
    }
    pass('새 작업 모바일·낮은 화면: 가로 스크롤 없음·카드 44↑·시작 버튼은 항상 화면 안·끝까지 스크롤하면 마지막 카드가 하단 줄에 안 가려짐·키보드 선택·포커스 링·대비·오류 안내')
    {
      const { page } = await open(browser, [1100, 800])
      await gotoNew(page); assert.ok(await H.noHorizontalScroll(page), '1100px 새 작업')
      await goto(page, '/work'); assert.ok(await H.noHorizontalScroll(page), '1100px /work')
      const e = await open(browser, [320, 640])
      await gotoNew(e.page); assert.ok(await H.noHorizontalScroll(e.page), '320px 새 작업'); assert.deepEqual(await H.overflowing(e.page), [])
      await goto(e.page, '/work'); assert.ok(await H.noHorizontalScroll(e.page), '320px /work'); assert.deepEqual(await H.overflowing(e.page), [])
      pass('1100px·320px 경계에서도 가로 스크롤·화면 밖 요소 없음')
    }

    // ── 9. 대표 회귀: 홈·관리 셸 메뉴·제작 프로젝트 진입 ──
    {
      const { page } = await open(browser, PC)
      await page.goto(BASE + '/home'); await page.waitForSelector('header ~ main h1'); await sleep(400)
      const menu = await page.evaluate(() => [...document.querySelectorAll('nav[aria-label="주 메뉴"] a')].map((a) => a.textContent.trim()))
      assert.deepEqual(menu, ['홈', '제작', '발행', '판매', '기회', '공방'], '홈 포함 6개 메뉴 유지: ' + menu.join())
      assert.equal(await page.locator('div[data-depth-theme="main"]').count(), 1, '관리 셸 MAIN 유지')
      await goto(page, '/work')
      assert.equal(await page.locator('nav[aria-label="주 메뉴"] a[aria-current]').textContent(), '제작', '/work에서 제작 메뉴가 현재')
      // 제작 프로젝트 화면: UI-5B부터 MAIN(셸·안내)·대표 단계 렌더링. 상세 디자인 검증은 docs/verification/ui-5b/verify.cjs.
      await page.goto(BASE + '/work/projects/9001'); await page.waitForSelector('main#main-content h1'); await sleep(400)
      assert.equal(await page.locator('div[data-depth-theme="main"][data-screen]').count(), 1, '제작 프로젝트(0~7단계) 셸은 UI-5B부터 MAIN')
      const shellBg = await page.locator('div[data-screen]').first().evaluate((el) => getComputedStyle(el).backgroundImage)
      assert.match(shellBg, /linear-gradient/, '집중 작업 배경은 MAIN 그라데이션')
      assert.ok(await page.getByRole('button', { name: /다음으로|지금 저장하기/ }).first().isVisible(), '프로젝트 단계 이동 버튼 렌더링')
      assert.equal(await page.locator('aside[aria-label="서버 연동 안내"]').getAttribute('data-depth-theme'), 'main', '프로젝트 화면의 안내도 MAIN')
      pass('회귀: 홈·제작 메뉴·관리 셸 MAIN 유지, 제작 프로젝트 화면 MAIN(UI-5B)·단계 이동 렌더링')
    }
    {
      const { page } = await open(browser, PC, { meOut: true })
      await page.goto(BASE + '/login'); await page.waitForSelector('form'); await sleep(200)
      const t = await page.evaluate(() => { const el = document.querySelector('[data-depth-theme]'); return el && [el.getAttribute('data-depth-theme'), getComputedStyle(el).backgroundColor] })
      assert.ok(t && t[0] === 'onboarding' && t[1] === 'rgb(28, 42, 49)', '인증 화면 온보딩 단색: ' + JSON.stringify(t))
      const q = await open(browser, PC, { fake: H.startReady({ selected: true }) })
      await q.page.goto(BASE + '/questions/welcome'); await q.page.waitForSelector('main h1'); await sleep(400)
      assert.equal(await q.page.locator('div[data-depth-theme="onboarding"]').count() >= 1, true, '온보딩 테마 유지')
      assert.equal(await q.page.locator('div[data-depth-theme="main"]').count(), 0)
      pass('회귀: 인증 화면·온보딩 화면 테마 영향 없음')
    }

    // ── 10. 쓰기·AI 요청 ──
    {
      // 쓰기는 요청을 보낸 화면(frame 경로)으로 분류한다. 이번 단계의 쓰기는 /work/new의 '이 작업 시작하기'가 만든
      // POST /api/work-projects 한 종류뿐이어야 하고, 제작·전체 목록·이동에서는 쓰기가 없어야 한다.
      const posts = writes.filter((w) => w.startsWith('POST /api/work-projects @/work/new'))
      const others = writes.filter((w) => !w.startsWith('POST /api/work-projects @/work/new'))
      const own = (w) => /@\/(questions\/|login$)/.test(w)
      assert.deepEqual(others.filter((w) => !own(w)), [], '제작·전체 목록·홈·이동에서 나간 쓰기 0건: ' + others.join())
      assert.ok(posts.length > 0, '생성 시나리오의 POST는 새 작업 화면에서만')
      assert.deepEqual(aiOrDocs, [], '문서·검토·AI 작업 요청 없음(EP-WR-12/13·AI 접수 없음)')
      pass('쓰기: 새 작업 화면의 생성 POST ' + posts.length + '건(시나리오가 누른 횟수)만, 제작·목록·이동 쓰기 0건, 문서/AI 요청 0건')
    }
    console.log('TOTAL ' + passed + ' PASS')
  } finally {
    await browser.close()
  }
}
main().catch((error) => { console.error('FAIL', error); process.exit(1) })
