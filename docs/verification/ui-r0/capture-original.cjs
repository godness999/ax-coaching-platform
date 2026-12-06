// UI-R0: DEPTH v28 원본(source/main·source/onboarding)을 원본 자체 QA 방식(main-qa.js·render-grid-fixtures.js)으로 상태를 주입해
// 화면별 스크린샷과 측정값을 남긴다. 원본 파일은 읽기만 하며 외부 요청·실제 AI 호출은 없다.
// 실행: PW_CORE=<playwright-core> V28=<압축 해제한 DEPTH_complete_v28 경로> OUT=<저장소 밖 폴더> node docs/verification/ui-r0/capture-original.cjs [id필터]
const fs = require('node:fs')
const path = require('node:path')
const http = require('node:http')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')
const { measureInPage } = require('./measure.cjs')
const { fixtures } = require('./fixtures-original.cjs')

const V28 = process.env.V28 || path.join(process.env.TEMP, 'v28x/DEPTH_complete_v28')
const OUT = process.env.OUT || path.join(process.env.TEMP, 'ui-r0')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
const SIZES = (process.env.SIZES || '1280x720,1920x1080,390x844').split(',').map((s) => s.split('x').map(Number))
const filter = process.argv[2] ? new RegExp(process.argv[2]) : null
const types = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.ttf': 'font/ttf', '.png': 'image/png', '.jpg': 'image/jpeg', '.svg': 'image/svg+xml', '.json': 'application/json' }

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

async function main() {
  const server = await serve(path.join(V28, 'source'))
  const base = 'http://127.0.0.1:' + server.address().port
  const browser = await chromium.launch({ executablePath: EXE })
  const summary = []
  try {
    for (const [w, h] of SIZES) {
      const dir = path.join(OUT, 'orig', w + 'x' + h)
      fs.mkdirSync(dir, { recursive: true })
      const pages = {}
      const context = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1 })
      for (const app of ['main', 'onboarding']) {
        const page = await context.newPage()
        const errors = []
        page.on('pageerror', (e) => errors.push(e.message))
        await page.goto(base + '/' + app + '/index.html' + (app === 'main' ? '#/home' : '#/questions/welcome'))
        await page.evaluate(() => document.fonts.ready)
        await page.waitForTimeout(600)
        pages[app] = { page, errors }
      }
      for (const f of fixtures) {
        if (filter && !filter.test(f.id)) continue
        const { page, errors } = pages[f.app]
        errors.length = 0
        await page.mouse.move(w / 2, h - 5)
        try {
          await page.evaluate(f.code)
          await page.evaluate(() => document.fonts.ready)
          await page.waitForTimeout(f.wait ?? 1100)
          if (f.after) await page.evaluate(f.after)
          if (f.hover && w > 700) { await page.mouse.move(12, h / 2); await page.mouse.move(14, h / 2 + 2); await page.waitForTimeout(500) }
          const m = await page.evaluate(measureInPage)
          await page.screenshot({ path: path.join(dir, f.id + '.png'), fullPage: false })
          await page.screenshot({ path: path.join(dir, f.id + '.full.png'), fullPage: true })
          fs.writeFileSync(path.join(dir, f.id + '.json'), JSON.stringify({ id: f.id, title: f.title, errors: [...errors], ...m }, null, 1))
          summary.push({ size: w + 'x' + h, id: f.id, ok: true, errors: errors.length, docH: m.doc.h })
        } catch (e) {
          summary.push({ size: w + 'x' + h, id: f.id, ok: false, error: String(e.message).slice(0, 200) })
          console.log('FAIL', w + 'x' + h, f.id, String(e.message).slice(0, 200))
        }
      }
      await context.close()
      console.log('done', w + 'x' + h)
    }
  } finally {
    await browser.close()
    server.close()
  }
  fs.writeFileSync(path.join(OUT, 'orig-summary.json'), JSON.stringify(summary, null, 1))
  console.log('fixtures', summary.length, 'failed', summary.filter((s) => !s.ok).length)
}
main().catch((e) => { console.error(e); process.exit(1) })
