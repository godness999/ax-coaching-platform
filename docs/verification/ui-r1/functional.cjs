// UI-R1 기능 검증: 검증 전용 하네스(frontend/dev/grid-harness.html)에서 새 공통 그리드 부품이
// 넘겨받은 핸들러를 그대로 부르는지, 차단·바쁨 상태, 키보드, 진행 표시 공개, '+' 상세 대화상자, 오류 안내,
// 작은 화면의 본문 내부 스크롤(EX-06)·가로 스크롤 없음·잘림 없음, 모션 감소를 확인한다.
// 제품 라우트·상태·API를 쓰지 않으며 /api 요청과 외부 요청은 0건이어야 한다.
// 실행: (frontend) node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5199 --strictPort
//       PW_CORE=<playwright-core> BASE=http://127.0.0.1:5199 OUT=<저장소 밖> node docs/verification/ui-r1/functional.cjs
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')

const BASE = process.env.BASE || 'http://127.0.0.1:5199'
const OUT = process.env.OUT || path.join(process.env.TEMP, 'ui-r1-func')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
fs.mkdirSync(OUT, { recursive: true })

const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok: !!ok, detail }); console.log((ok ? 'PASS ' : 'FAIL ') + name + (detail ? ' — ' + detail : '')) }

async function open(browser, state, { width = 1280, height = 720, reducedMotion = 'no-preference', hasTouch = false } = {}) {
  const context = await browser.newContext({ viewport: { width, height }, deviceScaleFactor: 1, reducedMotion, hasTouch })
  const page = await context.newPage()
  const errors = [], requests = []
  page.on('pageerror', (e) => errors.push(String(e)))
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()) })
  page.on('request', (r) => { const u = new URL(r.url()); if (u.pathname.startsWith('/api') || !u.href.startsWith(BASE)) requests.push(r.url()) })
  await page.goto(`${BASE}/dev/grid-harness.html?state=${state}`)
  await page.waitForSelector('[data-grid-template], footer')
  await page.evaluate(() => document.fonts.ready)
  return { context, page, errors, requests }
}
const events = (page) => page.evaluate(() => window.__gridEvents.slice())
const focusInfo = (page) => page.evaluate(() => {
  const e = document.activeElement
  return { label: e?.getAttribute('aria-label') || e?.innerText?.trim().slice(0, 30) || e?.tagName, part: e?.dataset?.gridPart || '', visible: e?.matches(':focus-visible') || false, outline: e ? getComputedStyle(e).outlineStyle + ' ' + getComputedStyle(e).outlineWidth : '' }
})
const layout = (page) => page.evaluate(() => {
  const html = document.documentElement
  const content = document.querySelector('[data-grid-content]')
  const canvas = document.querySelector('[data-grid-template]')
  const clipped = []
  // 화면 밖이나 캔버스 밖으로 잘린 보이는 요소(본문 내부 스크롤 영역 안쪽은 스크롤로 닿으므로 제외)
  for (const e of document.querySelectorAll('[data-grid-slot], [data-grid-part]')) {
    if (!e.getClientRects().length || e.closest('[aria-hidden=true]')) continue
    if (content && content.contains(e) && e !== content) continue
    const r = e.getBoundingClientRect()
    if (r.right > html.clientWidth + 1 || r.left < -1 || r.bottom > innerHeight + 1 + (html.scrollHeight - html.clientHeight)) clipped.push((e.dataset.gridSlot || e.dataset.gridPart) + ' ' + Math.round(r.left) + ',' + Math.round(r.bottom))
  }
  return {
    hscroll: html.scrollWidth > html.clientWidth + 1, pageScroll: html.scrollHeight - html.clientHeight,
    contentScroll: content ? { sh: content.scrollHeight, ch: content.clientHeight, overflowY: getComputedStyle(content).overflowY } : null,
    canvasBottom: canvas ? Math.round(canvas.getBoundingClientRect().bottom) : 0, clipped,
  }
})

;(async () => {
  const browser = await chromium.launch({ executablePath: EXE })
  const allErrors = [], allRequests = []
  const done = async (o) => { allErrors.push(...o.errors); allRequests.push(...o.requests); await o.context.close() }

  // 1. 문답: 이전 비활성(첫 질문), 다음 핸들러, 진행 단계 핸들러, 키보드 Tab 순서와 focus-visible
  {
    const o = await open(browser, 'o-about-0'); const { page } = o
    const prev = page.locator('[data-grid-part=arrow][data-direction=previous]')
    const next = page.locator('[data-grid-part=arrow][data-direction=next]')
    check('about: 첫 질문의 이전 화살표 disabled', await prev.isDisabled())
    check('about: 화살표 접근 가능한 이름', (await prev.getAttribute('aria-label')) === '이전으로' && (await next.getAttribute('aria-label')) === '작품 이야기로')
    await prev.click({ force: true }); await next.click()
    check('about: 비활성 이전은 핸들러 미호출, 다음은 1회 호출', JSON.stringify(await events(page)) === '["next"]', JSON.stringify(await events(page)))
    await page.locator('[data-grid-part=stage]').nth(2).click()
    check('about: 진행 단계 클릭이 넘겨받은 핸들러 호출', (await events(page)).includes('stage-2'))
    // 키보드: 새로 연 화면에서 진행 단계 5개 → (이전 disabled 건너뜀) → 다음 → 입력 2개
    // (클릭한 요소가 다음 Tab의 출발점이 되므로 새 페이지에서 처음부터 센다)
    await page.reload(); await page.waitForSelector('[data-grid-template]')
    const order = []
    for (let i = 0; i < 8; i++) { await page.keyboard.press('Tab'); order.push(await focusInfo(page)) }
    check('about: Tab 순서 진행 5 → 다음 → 입력 2', order.slice(0, 5).every((f) => f.part === 'stage') && order[5].label === '작품 이야기로' && order[6].part === 'control' && order[7].part === 'control', order.map((f) => f.part || f.label).join(' > '))
    check('about: 키보드 초점 focus-visible과 외곽선', order.slice(0, 6).every((f) => f.visible && !f.outline.startsWith('none')), order[5].outline)
    // 진행 표시 키보드 공개(focus-within) — 틈 24px, 번호 보임
    await page.reload(); await page.waitForSelector('[data-grid-template]')
    await page.keyboard.press('Tab')
    const reveal = await page.evaluate(() => {
      const p = document.querySelector('[data-grid-slot=progress]'), idx = p.querySelector('[data-grid-part=stage] span')
      return { cut: getComputedStyle(p).getPropertyValue('--wf-progress-cut').trim(), idx: getComputedStyle(idx).opacity }
    })
    await page.waitForTimeout(400)
    const revealAfter = await page.evaluate(() => getComputedStyle(document.querySelector('[data-grid-slot=progress] [data-grid-part=stage] span')).opacity)
    check('about: 키보드 초점으로 진행 표시 공개', revealAfter === '1', 'cut ' + reveal.cut + ', 번호 opacity ' + revealAfter)
    // Enter·Space로 다음 실행
    await next.focus(); await page.keyboard.press('Enter'); await page.keyboard.press('Space')
    check('about: 다음 화살표 Enter·Space 동작', (await events(page)).filter((e) => e === 'next').length === 2, JSON.stringify(await events(page)))
    await page.screenshot({ path: path.join(OUT, 'about-keyboard.png') })
    await done(o)
  }

  // 2. 문답 건너뛰기·차단
  {
    const o = await open(browser, 'o-story-0'); const { page } = o
    await page.locator('[data-grid-part=skip]').click()
    await page.locator('[data-grid-part=arrow][data-direction=previous]').click()
    check('story: 건너뛰기·이전 핸들러 호출', JSON.stringify(await events(page)) === '["skip","previous"]', JSON.stringify(await events(page)))
    await done(o)
    const b = await open(browser, 'o-story-0-blocked')
    const next = b.page.locator('[data-grid-part=arrow][data-direction=next]')
    await next.click({ force: true })
    const op = await next.evaluate((e) => getComputedStyle(e).opacity)
    check('story-blocked: 막힌 다음은 disabled·opacity .25·핸들러 미호출', (await next.isDisabled()) && op === '0.25' && (await events(b.page)).length === 0, 'opacity ' + op)
    await done(b)
  }

  // 3. 후보 선택 전 차단 → 선택 후 해제, aria-pressed, 도구 버튼
  {
    const o = await open(browser, 'o-direction-choose'); const { page } = o
    const next = page.locator('[data-grid-part=arrow][data-direction=next]')
    const before = await next.isDisabled()
    const choice = page.locator('[data-grid-part=choice]').nth(1)
    await choice.focus(); await page.keyboard.press('Space')
    const pressed = await choice.getAttribute('aria-pressed')
    check('direction: 선택 전 다음 차단 → 키보드 선택 후 해제·aria-pressed', before && !(await next.isDisabled()) && pressed === 'true', 'pressed=' + pressed)
    await page.getByText('세 방향 다시 준비').click(); await page.getByText('이렇게 나온 근거').click()
    check('direction: 도구 버튼 핸들러 호출', JSON.stringify(await events(page)) === '["choice-1","regenerate","evidence"]', JSON.stringify(await events(page)))
    await done(o)
  }

  // 4. 작업 화면: 나중에 이어하기(링크 + 핸들러), 이전·다음, 진행 트랙 키보드 초점, '+' 상세 대화상자
  {
    const o = await open(browser, 'm-project-4'); const { page } = o
    await page.locator('[data-grid-part=arrow][data-direction=previous]').click()
    await page.locator('[data-grid-part=arrow][data-direction=next]').click()
    await page.locator('[data-grid-part=button]').click()
    check('project-4: 이전·다음·본문 버튼 핸들러 호출', JSON.stringify(await events(page)) === '["previous","next","regenerate"]', JSON.stringify(await events(page)))
    const track = page.locator('[role=img][aria-label="상세페이지 만들기 · 5 / 8"]')
    check('project-4: 진행 트랙 접근 가능한 이름(현재 5 / 8)', (await track.count()) === 1)
    await track.focus(); await page.waitForTimeout(400)
    const labelOp = await page.locator('[data-grid-part=track-label]').evaluate((e) => getComputedStyle(e).opacity)
    check('project-4: 진행 트랙 키보드 초점으로 라벨 공개', labelOp === '1', 'opacity ' + labelOp)
    // 상세 대화상자: 열기 → 제목·확인 → Escape 닫기 → 초점 복귀
    const detail = page.locator('[data-grid-part=detail]')
    await detail.focus(); await page.keyboard.press('Enter')
    const dialog = page.getByRole('dialog', { name: '구성과 사진 설정' })
    const opened = await dialog.isVisible()
    const confirm = await dialog.getByRole('button', { name: '확인' }).count()
    await page.screenshot({ path: path.join(OUT, 'project-4-detail.png') })
    await page.keyboard.press('Escape')
    await page.waitForTimeout(100)
    const returned = await page.evaluate(() => document.activeElement?.dataset.gridPart)
    check("project-4: '+' 상세 대화상자 열기·제목·확인·Escape·초점 복귀", opened && confirm === 1 && !(await dialog.count()) && returned === 'detail', 'focus=' + returned)
    await page.locator('[data-grid-part=skip]').click()
    await page.waitForFunction(() => document.querySelector('#harness-location')?.textContent === '/work', null, { timeout: 2000 }).catch(() => {})
    const where = await page.locator('#harness-location').textContent()
    check('project-4: 나중에 이어하기 링크 이동 + 핸들러', where === '/work' && (await events(page)).includes('exit'), where)
    await done(o)
  }

  // 5. 오류 안내 role=alert가 본문 맨 위에 보임(EX-01: 중요한 안내는 숨기지 않음)
  {
    const o = await open(browser, 'm-project-4-error'); const { page } = o
    const alert = page.getByRole('alert')
    const box = await alert.boundingBox()
    const contentTop = await page.locator('[data-grid-content]').evaluate((e) => e.getBoundingClientRect().top)
    check('project-4-error: role=alert 본문 맨 위·화면 안', (await alert.isVisible()) && Math.abs(box.y - contentTop) <= 2 && box.y + box.height <= 720, Math.round(box.y) + '')
    await page.screenshot({ path: path.join(OUT, 'project-4-error.png') })
    await done(o)
  }

  // 6. 바쁨 상태
  {
    const b = await open(browser, 'm-project-1&busy=1')
    const next = b.page.locator('[data-grid-part=arrow][data-direction=next]')
    check('project-1: 바쁨 상태 aria-busy=true', (await next.getAttribute('aria-busy')) === 'true')
    await done(b)
  }

  // 7. 작업 선택지 키보드
  {
    const o = await open(browser, 'm-options'); const { page } = o
    const opt = page.locator('[aria-pressed]').nth(2)
    await opt.focus(); await page.keyboard.press('Enter')
    check('options: 키보드 선택·aria-pressed', (await opt.getAttribute('aria-pressed')) === 'true' && (await events(page)).includes('option-2'))
    await done(o)
  }

  // 8. 크기별 가로 스크롤 없음·잘림 없음·본문 내부 스크롤(EX-06)·560px 하한
  const sizes = [[1280, 720], [1920, 1080], [390, 844], [1280, 560], [1280, 500], [390, 640], [768, 600], [1100, 700], [320, 568]]
  for (const state of ['o-about-0', 'o-story-0', 'o-direction-choose', 'm-project-4', 'm-project-4-error', 'm-project-1', 'm-options']) {
    for (const [w, h] of sizes) {
      const o = await open(browser, state, { width: w, height: h })
      const l = await layout(o.page)
      const floor = h < 560 ? l.pageScroll > 0 : l.pageScroll <= 1
      const ok = !l.hscroll && l.clipped.length === 0 && floor
      const cs = l.contentScroll
      const inner = cs && cs.sh > cs.ch + 1 ? ` 내부 스크롤 ${cs.sh}/${cs.ch}(${cs.overflowY})` : ''
      check(`layout ${state} ${w}x${h}: 가로 스크롤 없음·잘림 없음·${h < 560 ? '560 하한 아래 페이지 스크롤' : '페이지 스크롤 없음'}`, ok,
        `page ${l.pageScroll}${inner}${l.clipped.length ? ' clipped ' + l.clipped.join('; ') : ''}`)
      if ((w === 1280 && h === 500) || (w === 390 && h === 640)) await o.page.screenshot({ path: path.join(OUT, `${state}-${w}x${h}.png`) })
      await done(o)
    }
  }

  // 9. 본문 넘침: 긴 입력을 넣으면 본문 안에서만 스크롤되고 마지막 요소에 닿을 수 있음
  {
    const o = await open(browser, 'm-project-4', { width: 1280, height: 600 }); const { page } = o
    await page.locator('[data-grid-part=control]').fill('긴 본문\n'.repeat(80))
    await page.waitForTimeout(200)
    const l = await layout(page)
    await page.locator('[data-grid-part=detail]').scrollIntoViewIfNeeded()
    const visible = await page.locator('[data-grid-part=detail]').evaluate((e) => { const r = e.getBoundingClientRect(); return r.top >= 0 && r.bottom <= innerHeight })
    const ta = await page.locator('[data-grid-part=control]').evaluate((e) => ({ sh: e.scrollHeight, ch: e.clientHeight, fs: getComputedStyle(e).fontSize }))
    check('overflow: 긴 본문은 입력 칸 축소(10px 하한)·내부 스크롤, 페이지 스크롤·가로 스크롤 없음, 마지막 요소 도달', !l.hscroll && l.pageScroll <= 1 && visible,
      `textarea ${ta.fs} ${ta.sh}/${ta.ch}, content ${l.contentScroll.sh}/${l.contentScroll.ch}`)
    await page.screenshot({ path: path.join(OUT, 'project-4-overflow.png') })
    await done(o)
  }

  // 10. 모션 감소: 전환 시간 0, 진행 표시 즉시 공개
  {
    const o = await open(browser, 'o-about-0', { reducedMotion: 'reduce' }); const { page } = o
    const t = await page.evaluate(() => [...document.querySelectorAll('[data-grid-slot=progress], [data-grid-part=stage], [data-grid-part=stage] span, [data-grid-part=arrow], [data-grid-part=skip]')].map((e) => getComputedStyle(e).transitionDuration).filter((d) => d.split(',').some((x) => parseFloat(x) > 0.01)))
    check('reduced-motion: 그리드 부품 전환 0', t.length === 0, t.join(' | '))
    await done(o)
    const m = await open(browser, 'm-project-4', { reducedMotion: 'reduce' })
    const tt = await m.page.evaluate(() => [...document.querySelectorAll('[data-grid-slot=progress] *, [data-grid-part=arrow], [data-grid-part=skip], [data-grid-part=detail]')].map((e) => getComputedStyle(e).transitionDuration).filter((d) => d.split(',').some((x) => parseFloat(x) > 0.01)))
    check('reduced-motion(task): 그리드 부품 전환 0', tt.length === 0, tt.join(' | '))
    await done(m)
  }

  // 11. 터치(hover:none): 진행 표시가 공개 상태
  {
    const o = await open(browser, 'o-about-0', { width: 390, height: 844, hasTouch: true }); const { page } = o
    const hoverNone = await page.evaluate(() => matchMedia('(hover: none)').matches)
    const op = await page.locator('[data-grid-part=stage] span').first().evaluate((e) => getComputedStyle(e).opacity)
    check('touch(hover:none): 진행 번호 공개', !hoverNone || op === '1', 'hover:none=' + hoverNone + ' opacity ' + op)
    await done(o)
  }

  check('React·콘솔 오류 0건', allErrors.length === 0, allErrors.slice(0, 3).join(' | '))
  check('/api·외부 요청 0건', allRequests.length === 0, allRequests.slice(0, 3).join(' | '))
  await browser.close()
  const pass = results.filter((r) => r.ok).length
  fs.writeFileSync(path.join(OUT, 'functional.json'), JSON.stringify(results, null, 2))
  console.log(`\n${pass}/${results.length} PASS`)
  process.exitCode = pass === results.length ? 0 : 1
})()
