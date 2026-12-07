// UI-R1: DEPTH v28 원본 fixture와 새 공통 그리드 부품(검증 전용 하네스 frontend/dev/grid-harness.html)을
// 같은 Chromium·DPR 1·SUITE·문구·크기에서 열어 슬롯·내비게이션·진행 표시·입력·버튼·'+' 상세 줄의 실제 렌더링 값을 비교한다.
// 원본은 UI-R0 fixtures-original.cjs의 상태 주입을 그대로 쓴다. 외부 요청·실제 AI 호출·API 요청은 없다(하네스는 /api를 부르지 않는다).
// 실행: (frontend) node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5199 --strictPort
//       PW_CORE=<playwright-core> BASE=http://127.0.0.1:5199 V28=<DEPTH_complete_v28> OUT=<저장소 밖> node docs/verification/ui-r1/compare.cjs
const fs = require('node:fs')
const path = require('node:path')
const http = require('node:http')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')
const { fixtures } = require('../ui-r0/fixtures-original.cjs')

const V28 = process.env.V28 || path.join(process.env.TEMP, 'v28x/DEPTH_complete_v28')
const OUT = process.env.OUT || path.join(process.env.TEMP, 'ui-r1')
const BASE = process.env.BASE || 'http://127.0.0.1:5199'
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
const SIZES = (process.env.SIZES || '1280x720,1920x1080,390x844').split(',').map((s) => s.split('x').map(Number))
const IDS = (process.env.IDS || 'o-about-0,o-story-0,o-direction-choose,m-project-4,m-project-1').split(',')
const TOL = 2
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.ttf': 'font/ttf', '.png': 'image/png', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.json': 'application/json' }

const ORIG = {
  canvas: '.wf-canvas', progress: '.wf-progress, .mx-task-progress', stage: '.wf-progress .question-stage, .mx-task-progress-track > button',
  stageMeta: '.wf-stage-meta', trackLabel: '.mx-task-progress-label', title: '.wf-title', desc: '.wf-description', nav: '.wf-navigation',
  arrow: '.wf-nav-arrow', center: '.wf-nav-center > .wf-skip, .wf-nav-center > .wf-navigation-note', content: '.wf-content',
  label: '.wf-content .field-label', control: '.wf-content input:not([type=hidden]):not([type=checkbox]):not([type=range]):not([type=file]), .wf-content textarea',
  help: '.wf-content .field-help', button: '.mx-task-body > .btn', detail: '.mx-task-detail > button', choice: '.wf-content .question-choice',
}
const REACT = {
  canvas: '[data-grid-template]', progress: '[data-grid-slot=progress]', stage: '[data-grid-part=stage]', stageMeta: '[data-grid-part=stage-meta]',
  trackLabel: '[data-grid-part=track-label]', title: '[data-grid-slot=title]', desc: '[data-grid-desc]', nav: '[data-grid-slot=navigation]',
  arrow: '[data-grid-part=arrow]', center: '[data-grid-part=skip], [data-grid-part=note]', content: '[data-grid-content]',
  label: '[data-grid-part=label]', control: '[data-grid-part=control]', help: '[data-grid-part=help]', button: '[data-grid-content] > [data-grid-part=button]',
  detail: '[data-grid-part=detail]', choice: '[data-grid-part=choice]',
}

// 양쪽에 같은 함수. 클래스 대신 위 선택자 표만 다르다.
const measureParts = (map) => {
  const out = {}
  for (const [key, selector] of Object.entries(map)) {
    out[key] = [...document.querySelectorAll(selector)].filter((e) => e.getClientRects().length && !e.parentElement?.closest('[aria-hidden=true]')).slice(0, 10).map((e) => {
      const r = e.getBoundingClientRect(), s = getComputedStyle(e)
      return {
        x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height),
        fs: s.fontSize, lh: s.lineHeight, fw: s.fontWeight, color: s.color, bg: s.backgroundColor, border: s.borderTopWidth + ' ' + s.borderTopColor,
        bb: s.borderBottomWidth + ' ' + s.borderBottomColor, radius: s.borderTopLeftRadius, opacity: s.opacity, pad: s.padding,
        text: (e.innerText || e.value || e.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().slice(0, 30), placeholder: e.placeholder || '',
      }
    })
  }
  const html = document.documentElement
  out.doc = { w: html.scrollWidth, h: html.scrollHeight, cw: html.clientWidth, ch: html.clientHeight, hscroll: html.scrollWidth > html.clientWidth + 1, vscroll: html.scrollHeight > html.clientHeight + 1 }
  return out
}

function serve(root) {
  return new Promise((resolve) => {
    const server = http.createServer((req, res) => {
      const file = path.join(root, decodeURIComponent(new URL(req.url, 'http://x').pathname))
      if (!file.startsWith(root) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404); return res.end() }
      res.writeHead(200, { 'Content-Type': types[path.extname(file)] || 'application/octet-stream' })
      fs.createReadStream(file).pipe(res)
    })
    server.listen(0, '127.0.0.1', () => resolve(server))
  })
}

// 비교 항목: 위치·크기는 ±2px, 글자·색·테두리는 같아야 한다.
const STYLE_KEYS = ['fs', 'lh', 'fw', 'color', 'bg', 'border', 'radius', 'opacity']
function compare(o, r) {
  const rows = []
  for (const key of Object.keys(ORIG)) {
    const a = o[key] || [], b = r[key] || []
    const n = Math.max(a.length, b.length)
    for (let i = 0; i < n; i++) {
      const x = a[i], y = b[i]
      if (!x || !y) { rows.push({ key, i, status: 'MISSING', orig: !!x, react: !!y }); continue }
      const geo = ['x', 'y', 'w', 'h'].map((k) => [k, y[k] - x[k]]).filter(([, d]) => Math.abs(d) > TOL)
      const sty = STYLE_KEYS.filter((k) => x[k] !== y[k]).map((k) => [k, x[k], y[k]])
      rows.push({ key, i, status: geo.length || sty.length ? 'DIFF' : 'OK', geo, sty, o: [x.x, x.y, x.w, x.h], r: [y.x, y.y, y.w, y.h], text: x.text })
    }
  }
  return rows
}

async function settle(page) { await page.evaluate(() => document.fonts.ready); await page.waitForTimeout(500) }

async function main() {
  const server = await serve(path.join(V28, 'source'))
  const origBase = 'http://127.0.0.1:' + server.address().port
  const browser = await chromium.launch({ executablePath: EXE })
  const report = []
  try {
    for (const [w, h] of SIZES) {
      const size = w + 'x' + h
      const dir = path.join(OUT, size)
      fs.mkdirSync(dir, { recursive: true })
      const context = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1 })
      const pages = {}
      for (const app of ['main', 'onboarding']) {
        const page = await context.newPage()
        await page.goto(origBase + '/' + app + '/index.html' + (app === 'main' ? '#/home' : '#/questions/welcome'))
        await settle(page)
        pages[app] = page
      }
      const react = await context.newPage()
      const errors = []
      react.on('pageerror', (e) => errors.push(e.message))
      react.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()) })
      const requests = []
      react.on('request', (q) => { if (q.url().includes('/api/')) requests.push(q.method() + ' ' + q.url()) })
      for (const id of IDS) {
        const f = fixtures.find((x) => x.id === id)
        const page = pages[f.app]
        await page.mouse.move(w / 2, h - 3)
        await page.evaluate(f.code)
        await settle(page)
        await react.goto(BASE + '/dev/grid-harness.html?state=' + id)
        await react.mouse.move(w / 2, h - 3)
        await settle(react)
        const variants = [['rest', null]]
        variants.push(['hover-progress', async (p, sel) => { const b = await p.locator(sel.progress).first().boundingBox(); await p.mouse.move(b.x + b.width / 2, b.y + 8) }])
        variants.push(['hover-next', async (p, sel) => { const b = await p.locator(sel.arrow).last().boundingBox(); await p.mouse.move(b.x + b.width / 2, b.y + b.height / 2) }])
        if (id === 'm-project-4') variants.push(['detail-open', async (p, sel) => { await p.locator(sel.detail).first().click() }])
        for (const [name, act] of variants) {
          for (const [side, p, sel] of [['orig', page, ORIG], ['react', react, REACT]]) {
            if (act) { await act(p, sel); await p.waitForTimeout(700) }
          }
          const o = await page.evaluate(measureParts, ORIG)
          const r = await react.evaluate(measureParts, REACT)
          const tag = id + (name === 'rest' ? '' : '.' + name)
          await page.screenshot({ path: path.join(dir, tag + '.orig.png') })
          await react.screenshot({ path: path.join(dir, tag + '.react.png') })
          fs.writeFileSync(path.join(dir, tag + '.json'), JSON.stringify({ orig: o, react: r }, null, 1))
          const rows = name === 'rest' ? compare(o, r) : []
          report.push({ size, id: tag, doc: [o.doc, r.doc], rows, extra: name === 'rest' ? null : { orig: { stageMeta: o.stageMeta, trackLabel: o.trackLabel, arrow: o.arrow }, react: { stageMeta: r.stageMeta, trackLabel: r.trackLabel, arrow: r.arrow } } })
          // 다음 변형을 위해 상태를 되돌린다.
          await page.keyboard.press('Escape'); await react.keyboard.press('Escape')
          await page.mouse.move(w / 2, h - 3); await react.mouse.move(w / 2, h - 3)
          await page.waitForTimeout(300)
        }
      }
      report.push({ size, id: '_react', errors: [...errors], apiRequests: [...requests] })
      await context.close()
      console.log('measured', size)
    }
    // 나란히 비교 이미지
    const composer = await browser.newPage()
    for (const [w, h] of SIZES) {
      const size = w + 'x' + h, dir = path.join(OUT, size)
      const scale = w >= 1600 ? 0.5 : w <= 500 ? 1 : 0.75
      await composer.setViewportSize({ width: Math.round(w * scale * 2 + 60), height: Math.round(h * scale + 40) })
      for (const file of fs.readdirSync(dir).filter((f) => f.endsWith('.orig.png'))) {
        const tag = file.replace('.orig.png', '')
        const src = (s) => 'file:///' + path.join(dir, tag + '.' + s + '.png').replace(/\\/g, '/')
        const html = `<meta charset=utf-8><body style="margin:0;background:#888;font:12px sans-serif;display:flex;gap:20px;padding:10px 10px 0"><div><div>원본 v28 · ${tag} · ${size}</div><img style="width:${w * scale}px;display:block" src="${src('orig')}"></div><div><div>UI-R1 공통 부품 · ${tag}</div><img style="width:${w * scale}px;display:block" src="${src('react')}"></div></body>`
        const tmp = path.join(dir, '_compose.html')
        fs.writeFileSync(tmp, html)
        await composer.goto('file:///' + tmp.replace(/\\/g, '/'))
        await composer.waitForTimeout(60)
        await composer.screenshot({ path: path.join(dir, tag + '.side.png') })
      }
    }
  } finally {
    await browser.close()
    server.close()
  }
  fs.writeFileSync(path.join(OUT, 'report.json'), JSON.stringify(report, null, 1))
  const lines = []
  for (const r of report) {
    if (r.id === '_react') { lines.push(`${r.size} React 오류 ${r.errors.length} · /api 요청 ${r.apiRequests.length}`); continue }
    const bad = r.rows.filter((x) => x.status !== 'OK')
    lines.push(`${r.size} ${r.id} 문서 ${r.doc[0].w}x${r.doc[0].h}/${r.doc[1].w}x${r.doc[1].h} 가로스크롤 ${r.doc[1].hscroll} · 항목 ${r.rows.length} 불일치 ${bad.length}`)
    for (const b of bad) lines.push('   ' + JSON.stringify(b))
  }
  fs.writeFileSync(path.join(OUT, 'report.txt'), lines.join('\n'))
  console.log(lines.join('\n'))
}
main().catch((e) => { console.error(e); process.exit(1) })
