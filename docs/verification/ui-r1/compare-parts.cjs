// UI-R1 보조 비교: 문구가 달라 위치 비교가 어려운 부품(작업 선택지·오류 안내·작업 본문 버튼·MAIN 바닥 줄)의 계산 스타일을 원본과 비교한다.
// 원본 오류 안내는 fixture에 없어 원본 작업 본문에 .focus-error를 넣고 원본 CSS가 계산한 값을 읽는다.
// 실행: (frontend) vite 5199 실행 후 PW_CORE=<playwright-core> BASE=http://127.0.0.1:5199 [V28=<DEPTH_complete_v28>] node docs/verification/ui-r1/compare-parts.cjs
const fs = require('node:fs'), path = require('node:path'), http = require('node:http')
const { chromium } = require(process.env.PW_CORE)
const { fixtures } = require('../ui-r0/fixtures-original.cjs')
const V28 = path.join(process.env.V28 || path.join(process.env.TEMP, 'v28x/DEPTH_complete_v28'), 'source')
const BASE = process.env.BASE
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.ttf': 'font/ttf', '.png': 'image/png', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.webp': 'image/webp' }
const server = http.createServer((req, res) => { const f = path.join(V28, decodeURIComponent(new URL(req.url, 'http://x').pathname)); if (!f.startsWith(V28) || !fs.existsSync(f) || fs.statSync(f).isDirectory()) { res.writeHead(404); return res.end() } res.writeHead(200, { 'Content-Type': types[path.extname(f)] || 'application/octet-stream' }); fs.createReadStream(f).pipe(res) })
const K = ['fontSize', 'lineHeight', 'fontWeight', 'color', 'backgroundColor', 'borderTopWidth', 'borderTopColor', 'borderLeftWidth', 'borderLeftColor', 'borderTopLeftRadius', 'paddingTop', 'paddingLeft', 'minHeight', 'opacity']
const read = ([sel, keys]) => { const e = [...document.querySelectorAll(sel)].find((x) => x.getClientRects().length); if (!e) return null; const s = getComputedStyle(e), r = e.getBoundingClientRect(); const o = { h: Math.round(r.height) }; for (const k of keys) o[k] = s[k]; return o }
;(async () => {
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  const ob = 'http://127.0.0.1:' + server.address().port
  const browser = await chromium.launch({ executablePath: EXE })
  let diffs = 0
  for (const [w, h] of [[1280, 720], [390, 844]]) {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1 })
    const o = await ctx.newPage(); await o.goto(ob + '/main/index.html#/home'); await o.waitForTimeout(800)
    const r = await ctx.newPage()
    const pairs = []
    // 1) 작업 선택지: 원본에서 .mx-choice가 있는 단계를 찾는다
    let found = null
    for (let i = 0; i < 8 && !found; i++) { await o.evaluate(fixtures.find((f) => f.id === 'm-project-' + i).code); await o.waitForTimeout(400); if (await o.evaluate(() => !!document.querySelector('.mx-choice'))) found = i }
    await r.goto(BASE + '/dev/grid-harness.html?state=m-options'); await r.waitForTimeout(500)
    pairs.push(['option(m-project-' + found + ')', await o.evaluate(read, ['.mx-choice', K]), await r.evaluate(read, ['[data-grid-part=option]', K])])
    pairs.push(['option strong', await o.evaluate(read, ['.mx-choice strong', K]), await r.evaluate(read, ['[data-grid-part=option] strong', K])])
    pairs.push(['option small', await o.evaluate(read, ['.mx-choice small', K]), await r.evaluate(read, ['[data-grid-part=option] small', K])])
    // 2) 오류 안내: 원본 작업 본문에 .focus-error를 넣어 원본 CSS 값을 읽는다
    await o.evaluate(fixtures.find((f) => f.id === 'm-project-4').code); await o.waitForTimeout(400)
    await o.evaluate(() => { const d = document.createElement('div'); d.className = 'focus-error'; d.setAttribute('role', 'alert'); d.textContent = '저장하지 못했어요. 입력한 내용은 그대로 있어요. 다시 저장해 주세요.'; document.querySelector('.mx-task-body').prepend(d) })
    await r.goto(BASE + '/dev/grid-harness.html?state=m-project-4-error'); await r.waitForTimeout(500)
    pairs.push(['alert', await o.evaluate(read, ['.mx-task-body .focus-error', K]), await r.evaluate(read, ['[role=alert]', K])])
    pairs.push(['task button', await o.evaluate(read, ['.mx-task-body > .btn', K]), await r.evaluate(read, ['[data-grid-content] > [data-grid-part=button]', K])])
    // 3) MAIN 바닥 줄
    await o.evaluate(fixtures.find((f) => f.id === 'm-home').code); await o.waitForTimeout(600)
    await r.goto(BASE + '/dev/grid-harness.html?state=m-footer'); await r.waitForTimeout(500)
    pairs.push(['footer text', await o.evaluate(read, ['.mx-footer > span, .mx-footer > p', K]), await r.evaluate(read, ['footer > span', K])])
    for (const [name, a, b] of pairs) {
      if (!a || !b) { console.log(`${w}x${h} ${name}: MISSING orig=${!!a} react=${!!b}`); diffs++; continue }
      const d = Object.keys(a).filter((k) => k !== 'h' && a[k] !== b[k]).map((k) => `${k} ${a[k]} / ${b[k]}`)
      if (Math.abs(a.h - b.h) > 2) d.push(`h ${a.h} / ${b.h}`)
      console.log(`${w}x${h} ${name}: ${d.length ? 'DIFF ' + d.join('; ') : 'OK'}`); diffs += d.length ? 1 : 0
    }
    await ctx.close()
  }
  await browser.close(); server.close()
  console.log('diff items', diffs)
  process.exitCode = diffs ? 1 : 0
})()
