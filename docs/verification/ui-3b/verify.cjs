// UI-3B 온보딩 개별 화면 디자인 검증(실제 Chromium + 모의 HTTP). 서버·DB·AI는 쓰지 않고 /api/** 를 harness.cjs의 fake가 대신한다.
// 모의 HTTP 검증이므로 실제 서버 인증·저장(세션·CSRF·MySQL) 검증이 아니다. 실서버 통합 검증은 UI-7에서 docs/verification/auth-frontend/ 도구로 한다.
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5193 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5193 SHOTS=<저장 폴더> node docs/verification/ui-3b/verify.cjs
// 스크린샷은 저장소 밖(SHOTS)에 둔다. 저장소에는 검증 스크립트·기록만 추적한다.
const H = require('./harness.cjs')
const { assert, BASE, until, sleep } = H

let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }
const sizes = [['pc', [1280, 720]], ['mobile', [390, 844]], ['short', [390, 640]]]
const P = H.productId

// 모든 변경 화면: [이름, fake 만들기, 주소, 기다릴 제목 일부(없으면 첫 h1)]
const screens = [
  ['about-name', () => H.newFake(), '/questions/about?step=0'],
  ['about-works', () => H.newFake(), '/questions/about?step=1'],
  ['about-career', () => H.newFake(), '/questions/about?step=4'],
  ['about-region', () => H.newFake(), '/questions/about?step=5'],
  ['about-link', () => H.newFake(), '/questions/about?step=6'],
  ['story-answer', () => H.startReady(), '/questions/start?q=0'],
  ['story-goal', () => H.startReady(), '/questions/start?q=4'],
  ['direction-choose', () => H.startReady(), '/questions/start?view=choose'],
  ['direction-review', () => H.startReady(), '/questions/start?view=review'],
  ['brand-intro', () => { const f = H.startReady(); f.fx.approve('DIRECTION'); H.acceptStage(f, 'START'); return f }, '/questions/brand?intro=0'],
  ['brand-choose', () => H.brandReady({ approved: 1, selectNext: true }), '/questions/brand?item=1&view=choose'],
  ['brand-review', () => H.brandReady({ approved: 1, selectNext: true }), '/questions/brand?item=1&view=review'],
  ['products-start', () => H.completeReady(), '/questions/products'],
  ['product-basic', () => H.completeReady(), '/questions/products/' + P],
  ['product-detail', () => H.completeReady(), '/questions/products/' + P + '/details/0'],
  ['product-photos', () => H.completeReady(), '/questions/products/' + P + '/photos'],
  ['photo-detail', () => H.completeReady(), '/questions/products/' + P + '/photos/501'],
  ['photo-review', () => H.completeReady(), '/questions/products/' + P + '/photos/501/review'],
  ['design-palette', () => H.completeReady({ design: 'selected' }), '/questions/design?item=0&view=choose'],
  ['design-review', () => H.completeReady({ design: 'selected' }), '/questions/design?item=0&view=review'],
  ['design-type', () => H.completeReady({ design: 'selected', at: 1 }), '/questions/design?item=1&view=choose'],
  ['design-symbol', () => H.completeReady({ design: 'selected', at: 2 }), '/questions/design?item=2&view=choose'],
  ['design-format', () => H.completeReady({ design: 'selected', at: 3 }), '/questions/design?item=3&view=choose'],
  ['design-style', () => H.completeReady({ design: 'selected', at: 4 }), '/questions/design?item=4&view=choose'],
  ['checkpoint-about', () => H.completeReady(), '/questions/checkpoint/about'],
  ['checkpoint-brand', () => H.completeReady(), '/questions/checkpoint/brand'],
  ['checkpoint-products', () => H.completeReady(), '/questions/checkpoint/products'],
  ['complete', () => H.completeReady(), '/questions/complete'],
]

const geometry = (page) => page.evaluate(() => {
  const nav = document.querySelector('main nav[aria-label$="이동"]') || document.querySelector('main nav:last-of-type')
  return { doc: { w: document.documentElement.scrollWidth, cw: document.documentElement.clientWidth }, nav: !!nav }
})

async function sweep(browser) {
  for (const [sizeName, size] of sizes) {
    for (const [name, make, url] of screens) {
      const { context, page, errors } = await H.session(browser, make(), size)
      const at = name + ' @' + sizeName
      await page.goto(BASE + url)
      await page.locator('main h1').first().waitFor()
      await page.evaluate(() => document.fonts.ready)
      await sleep(250)
      const landed = H.here(page)
      assert.equal(landed, url, at + ' stays on the requested screen (landed ' + landed + ')')
      // 온보딩 테마(단색 #1C2A31)·SUITE·흰 글자. html/body에는 테마를 걸지 않는다.
      const t = await page.evaluate(() => {
        const shell = document.querySelector('main h1').closest('[data-depth-theme=onboarding]')
        const s = shell && getComputedStyle(shell)
        return { has: !!shell, bg: s?.backgroundColor, img: s?.backgroundImage, color: s?.color, font: getComputedStyle(document.querySelector('main h1')).fontFamily,
          globalTheme: [document.documentElement, document.body].some((el) => el.hasAttribute('data-depth-theme')), suite: document.fonts.check('16px SUITE') }
      })
      assert.ok(t.has, at + ' onboarding theme')
      assert.equal(t.bg, 'rgb(28, 42, 49)', at + ' canvas')
      assert.equal(t.img, 'none', at + ' no gradient')
      assert.equal(t.color, 'rgb(255, 255, 255)', at + ' text color')
      assert.match(t.font, /SUITE/i, at + ' SUITE font')
      assert.ok(t.suite && !t.globalTheme, at + ' font loaded, theme not on html/body')
      assert.ok(await H.noHorizontalScroll(page), at + ' no horizontal scroll')
      assert.deepEqual(await H.overflowing(page), [], at + ' nothing sticks out of the viewport')
      // 낮은 화면: 마지막 이동 버튼에 스크롤로 닿을 수 있다(고정 높이·overflow:hidden으로 잘리지 않음).
      const buttons = page.locator('main nav button, main nav a').filter({ visible: true })
      const count = await buttons.count()
      if (count) {
        const last = buttons.nth(count - 1)
        await last.scrollIntoViewIfNeeded()
        const box = await last.boundingBox()
        assert.ok(box && box.y >= 0 && box.y + box.height <= size[1] + 1 && box.x >= 0 && box.x + box.width <= size[0] + 1, at + ' last nav control reachable ' + JSON.stringify(box))
        // UI-R2: 원본 원형 화살표는 보이는 크기가 26px(문답 축소 시 더 작음)이고 누르는 영역은 ::before로 44px 이상이다. 보이는 크기 대신 중심 둘레 ±20px 안의 누르기가 같은 버튼에 닿는지 확인한다.
        // 진행 단계 점(hover-reveal 표시)은 이동 화살표가 아니므로 누르는 영역 검사는 화살표(data-grid-part=arrow)에만 적용한다.
        const isArrow = await last.evaluate((el) => el.dataset.gridPart === 'arrow')
        const hit = !isArrow || await last.evaluate((el) => { const r = el.getBoundingClientRect(); const cx = r.x + r.width / 2, cy = r.y + r.height / 2; return [[-20, 0], [20, 0], [0, -20], [0, 20]].every(([dx, dy]) => { const t = document.elementFromPoint(cx + dx, cy + dy); return t === el || el.contains(t) }) })
        assert.ok(hit, at + ' control hit area >= 40px')
      }
      assert.equal(errors.length, 0, at + ' page errors: ' + errors.join('|'))
      if (sizeName !== 'short') await H.shot(page, `ui3b-${name}-${sizeName}`)
      await context.close()
    }
    pass(sizeName + ': ' + screens.length + ' screens — theme/SUITE/no h-scroll/no overflow/last control reachable')
  }
}

async function flows(browser) {
  // ---- 1·4·5·6. 작가 소개: 필수 누락 오류 → 입력 → 저장 이동 → 이전 → 복원 ----
  {
    const fake = H.newFake(); Object.assign(fake.state.profile, { creatorName: null, workField: null, version: '0' }); fake.derive()
    const { context, page } = await H.session(browser, fake, [1280, 720])
    await page.goto(BASE + '/questions/welcome')
    await page.getByRole('link', { name: /작가님 이야기 (시작|이어)하기/ }).waitFor({ state: 'attached' })
    const notice = await page.locator('[class*=notice]').filter({ hasText: '계정에 저장돼요' }).count()
    assert.equal(notice, 1, 'welcome notice matches the implemented scope')
    assert.equal(await page.getByText('연결 준비 중').count(), 0, 'stale "준비 중" claim gone')
    await page.goto(BASE + '/questions/about?step=0')
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    assert.match(H.here(page), /step=0/, 'missing required: stays')
    const invalid = await page.locator('[aria-invalid=true]').count()
    assert.ok(invalid >= 1, 'required fields marked invalid (' + invalid + ')')
    const msg = await page.locator('[role=alert], [id$="-error"], [class*=error]').filter({ visible: true }).first().innerText()
    assert.ok(msg.trim().length > 0, 'error message shown')
    await sleep(400) // 입력 칸 border-color 전환(180ms)이 끝난 뒤의 값을 읽는다
    const err = await H.style(page, '[aria-invalid=true]', ['borderTopColor', 'outlineStyle', 'outlineWidth'])
    assert.ok(err.outlineStyle === 'solid' && parseFloat(err.outlineWidth) >= 2, 'invalid field has a non-color cue (2px outline) ' + JSON.stringify(err))
    assert.notEqual(err.borderTopColor, 'rgba(255, 255, 255, 0.42)', 'invalid border differs from the default (not color-only: message + aria-invalid)')
    await H.shot(page, 'ui3b-about-error-pc')
    // 입력 상태: 포커스 시 흰 표면·짙은 글자(UI-1B 공통 입력)
    await page.locator('[name=artistName]').focus()
    await sleep(400) // 포커스 전환(180ms)이 끝난 뒤의 값을 읽는다
    const focus = await H.style(page, '[name=artistName]', ['backgroundColor', 'color'])
    assert.equal(focus.backgroundColor, 'rgb(255, 255, 255)')
    assert.equal(focus.color, 'rgb(20, 42, 52)')
    await page.locator('[name=artistName]').fill('유기 명장')
    await page.locator('[name=workField]').fill('유기 공예')
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await page.waitForURL('**/questions/about?step=1')
    assert.equal(fake.state.profile.creatorName, '유기 명장')
    await page.reload()
    await page.locator('main h1').first().waitFor()
    await page.getByRole('button', { name: '이전으로' }).click()
    await page.waitForURL('**/questions/about?step=0')
    assert.equal(await page.locator('[name=artistName]').inputValue(), '유기 명장', 'saved input restored after reload')
    assert.equal(await page.locator('[name=workField]').inputValue(), '유기 공예')
    pass('about: required error kept, input focus colors, save-before-move, prev, reload restore')
    await context.close()
  }

  // ---- 지역 선택 상태 표시(선택한 시·도 채움 + 선택 시 반전) ----
  {
    const { context, page } = await H.session(browser, H.newFake(), [1280, 720])
    await page.goto(BASE + '/questions/about?step=5')
    await page.locator('main h1').first().waitFor()
    const province = page.locator('[aria-pressed]').first()
    const before = await province.evaluate((el) => getComputedStyle(el).fill)
    await province.click()
    assert.equal(await province.getAttribute('aria-pressed'), 'true')
    const after = await province.evaluate((el) => getComputedStyle(el).fill)
    assert.notEqual(before, after, 'selected province looks different')
    assert.equal(after, 'rgb(255, 255, 255)', 'selected province is white on the dark canvas')
    pass('region map: selected province visible on the onboarding canvas')
    await context.close()
  }

  // ---- 7·17. 후보 선택·저장: 마우스, 키보드 ----
  for (const mode of ['mouse', 'keyboard']) {
    const fake = H.startReady({ selected: false })
    const { context, page, state } = await H.session(browser, fake, [1280, 720])
    await page.goto(BASE + '/questions/start?view=choose')
    await page.locator('main h1').first().waitFor()
    const cards = page.locator('button[aria-pressed]')
    await cards.first().waitFor()
    assert.equal(await cards.count(), 3)
    assert.equal(await cards.nth(0).getAttribute('aria-pressed'), 'false')
    const target = fake.item('DIRECTION').candidates[1].choiceCandidateId
    if (mode === 'mouse') await page.getByRole('button', { name: /^방향 2/ }).click()
    else {
      for (let i = 0; i < 40; i += 1) {
        await page.keyboard.press('Tab')
        if (await page.evaluate(() => document.activeElement?.getAttribute('aria-label')?.startsWith('방향 2'))) break
      }
      assert.ok(await page.evaluate(() => document.activeElement?.getAttribute('aria-label')?.startsWith('방향 2')), 'keyboard reached 방향 2')
      const ring = await page.evaluate(() => { const s = getComputedStyle(document.activeElement); return { style: s.outlineStyle, width: parseFloat(s.outlineWidth) } })
      assert.ok(ring.style !== 'none' && ring.width >= 2, 'focus ring visible on a candidate ' + JSON.stringify(ring))
      await page.keyboard.press('Enter')
    }
    await page.waitForURL('**view=review')
    assert.equal(fake.item('DIRECTION').selectedCandidateId, target, mode + ': selection saved on the server')
    assert.ok(state.calls.some((c) => c.endsWith('/selection')), mode + ': selection request sent')
    await page.reload()
    await page.locator('main h1').first().waitFor()
    await page.getByText(/선택한 방향 · /).waitFor()
    assert.match(await page.locator('main').innerText(), /선택한 방향 · DIRECTION 1묶음 방향 2/, mode + ': selection restored after reload')
    pass('direction choose: ' + mode + ' select → saved → review → reload restore')
    await context.close()
  }

  // ---- 7. 선택 표시: 선택/미선택 모두 aria-pressed + 선 굵기 + "선택함" 문구 ----
  {
    const { context, page } = await H.session(browser, H.startReady(), [1280, 720])
    await page.goto(BASE + '/questions/start?view=choose')
    await page.locator('main h1').first().waitFor()
    await page.locator('button[aria-pressed]').first().waitFor() // UI-R2: 서버 대기 화면도 제목을 가지므로 후보가 나올 때까지 기다린다.
    const info = await page.locator('button[aria-pressed]').evaluateAll((els) => els.map((el) => { const s = getComputedStyle(el); return { pressed: el.getAttribute('aria-pressed'), shadow: s.boxShadow, width: parseFloat(s.borderBottomWidth), border: s.borderBottomColor, text: el.innerText, bg: s.backgroundColor, radius: s.borderBottomLeftRadius } }))
    const on = info.find((i) => i.pressed === 'true'), off = info.find((i) => i.pressed === 'false')
    // UI-R2: 원본 선택지는 선택 시 테두리를 1px에서 2px로 굵게 한다(이전 v28 시안의 box-shadow 대신).
    assert.ok(on.width > off.width && on.width >= 2, 'selected border is thicker ' + on.width + ' / ' + off.width)
    assert.match(on.text, /선택함/, 'selected state also stated in text')
    assert.doesNotMatch(off.text, /선택함/)
    assert.equal(on.radius, '0px', 'v28: no card chrome')
    assert.equal(on.bg, 'rgba(0, 0, 0, 0)')
    pass('choice cards: selected vs unselected distinguished by line weight, text and aria-pressed (no card chrome)')
    await context.close()
  }

  // ---- 8. 후보 준비·진행·실패·재시도 상태(기존 로딩·오류; 후보가 없는 항목은 들어오면 서버 작업을 접수한다) ----
  {
    const fake = H.brandReady({ approved: 0 })
    const item = fake.item('BRAND_MISSION'); item.candidates = []; item.generationNo = null; item.selectedCandidateId = null; fake.derive()
    const { context, page } = await H.session(browser, fake, [390, 844])
    await page.goto(BASE + '/questions/brand?item=0')
    const dialog = page.getByRole('dialog')
    await dialog.getByText(/접수됨|준비/).first().waitFor()
    const bg = await page.evaluate(() => { const d = document.querySelector('dialog[open]'); const s = getComputedStyle(d); return { bg: s.backgroundColor, img: s.backgroundImage } })
    assert.ok(bg.bg === 'rgb(28, 42, 49)' && bg.img === 'none', 'onboarding processing screen is the solid canvas ' + JSON.stringify(bg))
    await H.shot(page, 'ui3b-job-working-mobile')
    assert.ok(await dialog.getByRole('button', { name: '잠깐 멈추기' }).count() === 1, 'working state keeps its stop action')
    const job = [...fake.fx.jobs.values()].at(-1)
    fake.fx.fail(String(job.aiJobId), 'PROVIDER_UNAVAILABLE')
    await dialog.getByRole('button', { name: '다시 준비해볼게요' }).waitFor({ timeout: 9000 })
    assert.match(await dialog.innerText(), /잠시 멈췄어요|준비하지 못했어요/, 'failure message shown')
    await H.shot(page, 'ui3b-job-failed-mobile')
    assert.ok(await H.noHorizontalScroll(page), 'failure screen no h-scroll')
    fake.fx.control.rateLimitNext = 7
    await dialog.getByRole('button', { name: '다시 준비해볼게요' }).click()
    await dialog.getByText(/잠시|분|초|다시/).first().waitFor()
    assert.ok(await dialog.isVisible() && await H.noHorizontalScroll(page), 'rate-limit state stays readable')
    pass('candidate prepare: auto-accepted job screen (solid canvas), stop action, failure + retry/return actions, rate-limit state')
    await context.close()
  }

  // ---- 긴 콘텐츠: 후보·선택·정리 ----
  for (const [sizeName, size] of [['mobile', [390, 844]], ['pc', [1280, 720]]]) {
    const fake = H.brandReady({ approved: 1, selectNext: true })
    const item = fake.item('BRAND_ESSENCE')
    item.candidates.forEach((c, i) => Object.assign(c, { title: H.LONG.slice(0, 70), summary: H.LONG, originalText: H.LONG, reason: H.LONG + 'A'.repeat(60) }))
    fake.derive()
    const { context, page } = await H.session(browser, fake, size)
    for (const url of ['/questions/brand?item=1&view=choose', '/questions/brand?item=1&view=review']) {
      await page.goto(BASE + url)
      await page.locator('main h1').first().waitFor()
      assert.ok(await H.noHorizontalScroll(page), 'long ' + url + ' no h-scroll @' + sizeName)
      assert.deepEqual(await H.overflowing(page), [], 'long ' + url + ' nothing sticks out @' + sizeName)
      const clipped = await page.evaluate(() => [...document.querySelectorAll('main button[aria-pressed] *')].filter((el) => el.scrollHeight > el.clientHeight + 1 && getComputedStyle(el).overflow !== 'visible').length)
      assert.equal(clipped, 0, 'no clamped/clipped text in candidates')
    }
    await H.shot(page, 'ui3b-long-review-' + sizeName)
    await context.close()
  }
  pass('long candidate/review text: wraps, nothing clipped, no horizontal scroll (pc, mobile)')

  // ---- 9·10. 정리 화면: 실제 입력값 표시, 수정(이동) 흐름 ----
  {
    const fake = H.completeReady()
    const { context, page } = await H.session(browser, fake, [1280, 720])
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByText('검증 작가').first().waitFor()
    const text = await page.locator('main').innerText()
    assert.match(text, /검증 작가/, 'real profile name shown')
    assert.match(text, /검증 공예/)
    assert.doesNotMatch(text, /홍길동|예시|샘플/, 'no sample data')
    await page.goto(BASE + '/questions/checkpoint/brand')
    await page.getByText('BRAND_MISSION').first().waitFor()
    const rows = await page.locator('main section section h2').count()
    assert.ok(rows >= 7, 'seven brand rows (' + rows + ')')
    const row = await page.locator('main section section').filter({ has: page.locator('h2') }).first().evaluate((el) => { const s = getComputedStyle(el); return { radius: s.borderTopLeftRadius, top: s.borderTopWidth, bg: s.backgroundColor, cols: s.gridTemplateColumns.split(' ').length } })
    assert.equal(row.radius, '0px'); assert.equal(row.top, '1px'); assert.equal(row.bg, 'rgba(0, 0, 0, 0)'); assert.equal(row.cols, 2, 'heading | value at desktop')
    assert.match(await page.locator('main').innerText(), /BRAND_MISSION/)
    await page.getByRole('button', { name: '브랜드 다시 보기' }).click()
    await page.waitForURL(/\/questions\/brand/)
    pass('checkpoint: real values shown in line-separated rows (heading|value), edit navigation works')
    await context.close()
  }

  // ---- 11·12. 완료 조건과 관리 화면 진입 ----
  {
    const blocked = H.completeReady({ acceptDesign: false })
    const a = await H.session(browser, blocked, [1280, 720])
    await a.page.goto(BASE + '/questions/complete')
    await a.page.waitForURL(/\/questions\/checkpoint\/design/)
    assert.equal(await a.page.getByText('브랜드를 사용할 준비가 되었어요').count(), 0, 'incomplete never shows the complete screen')
    await a.context.close()

    const { context, page } = await H.session(browser, H.completeReady(), [1280, 720])
    await page.goto(BASE + '/questions/complete')
    await page.getByRole('heading', { level: 1, name: /사용할 준비가 되었어요/ }).waitFor()
    await page.getByText(/모의 상품 · 유기 놋쇠/).waitFor()
    const done = await H.style(page, 'main section', ['borderTopWidth', 'backgroundColor'])
    assert.equal(done.borderTopWidth, '0px'); assert.equal(done.backgroundColor, 'rgba(0, 0, 0, 0)')
    const text = await page.locator('main').innerText()
    assert.match(text, /모의 상품 · 유기 놋쇠 · 45000원/, 'real product summary')
    assert.match(text, /제품 사진 2장 등록됨/)
    assert.equal(await page.getByRole('listitem').filter({ hasText: '확인 완료' }).count(), 5, 'five confirmed checkpoints')
    await page.getByRole('button', { name: '견본 확인' }).click()
    await page.getByRole('dialog').waitFor()
    await page.keyboard.press('Escape')
    await page.getByRole('button', { name: '관리 화면으로 이동' }).click()
    await page.waitForURL('**/home')
    assert.equal(H.here(page), '/home')
    pass('complete: blocked until DESIGN accepted, real summary, five badges, sample dialog, → /home')
    await context.close()
  }

  // ---- 18. 인증 화면 회귀(UI-2) ----
  {
    const context = await browser.newContext({ viewport: { width: 1280, height: 720 } })
    const page = await context.newPage()
    await context.route((url) => url.pathname.startsWith('/api/'), (route) => {
      const { pathname } = new URL(route.request().url())
      if (pathname === '/api/auth/me') return route.fulfill({ status: 401, json: { error: { code: 'UNAUTHENTICATED', message: '로그인이 필요해요.', fieldErrors: [], details: {} }, meta: { requestId: 'r', replayed: false } } })
      return route.fulfill({ status: 200, json: { data: { headerName: 'X-CSRF-TOKEN', token: 't' }, meta: { requestId: 'r', replayed: false } } })
    })
    await page.goto(BASE + '/login')
    await page.getByRole('button', { name: /로그인/ }).first().waitFor()
    const login = await page.evaluate(() => { const el = document.querySelector('[data-depth-theme=onboarding]'); return { bg: getComputedStyle(el).backgroundColor, font: getComputedStyle(document.querySelector('h1')).fontFamily } })
    assert.equal(login.bg, 'rgb(28, 42, 49)'); assert.match(login.font, /SUITE/i)
    pass('regression: login screen keeps the UI-2 onboarding theme')
    await context.close()
  }
}

async function main() {
  const browser = await H.launch()
  try {
    await sweep(browser)
    await flows(browser)
  } finally { await browser.close() }
  console.log('ALL PASSED: ' + passed + ' PASS lines')
}
main().catch((e) => { console.error('FAILED\n' + (e.stack || e)); process.exit(1) })
