// UI-R0: capture-original·capture-react 결과를 같은 ID·크기로 짝지어 나란히 놓은 비교 이미지와 수치 차이표를 만든다(읽기 전용).
// 실행: PW_CORE=<playwright-core> OUT=<캡처 폴더> node docs/verification/ui-r0/compare.cjs
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')

const OUT = process.env.OUT || path.join(process.env.TEMP, 'ui-r0')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
const read = (f) => (fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, 'utf8')) : null)
const url = (f) => 'file:///' + f.replace(/\\/g, '/')

function diff(o, r) {
  const fixedBottom = (m) => (m.fixed || []).filter((f) => f.y + f.h >= m.vh - 2 && f.w >= m.vw * 0.8).map((f) => f.h)
  const topBar = (m) => { const t = (m.headers || [])[0]; return t ? t.y + t.h : null }
  const h1 = (m) => (m.h1 ? { y: m.h1.y, x: m.h1.x, w: m.h1.w, fs: m.h1.fs, fw: m.h1.fw, align: m.h1.align } : null)
  const primary = (m) => { const c = (m.controls || []).find((x) => /rgb\(255, 255, 255\)/.test(x.bg) && x.w > 60); return c ? { text: c.text, x: c.x, y: c.y, w: c.w, h: c.h, fs: c.fs, radius: c.radius } : null }
  return {
    docH: [o.doc.h, r.doc.h], hscroll: [o.doc.hscroll, r.doc.hscroll],
    topBarBottom: [topBar(o), topBar(r)], fixedBottom: [fixedBottom(o), fixedBottom(r)],
    footers: [(o.footers || []).map((f) => f.h + '@' + f.y), (r.footers || []).map((f) => f.h + '@' + f.y)],
    h1: [h1(o), h1(r)], textLeftRight: [o.textExtent && [o.textExtent.left, o.textExtent.right], r.textExtent && [r.textExtent.left, r.textExtent.right]],
    controls: [o.controlCount, r.controlCount], inputs: [(o.inputs || []).length, (r.inputs || []).length], images: [(o.images || []).length, (r.images || []).length],
    primary: [primary(o), primary(r)], bg: [o.bg.owners?.[0]?.bgi || o.bg.owners?.[0]?.bg, r.bg.owners?.[0]?.bgi || r.bg.owners?.[0]?.bg],
    reactErrors: r.errors?.length || 0, reactWrites: r.writes || [], reactUrl: r.url,
  }
}

async function main() {
  const browser = await chromium.launch({ executablePath: EXE })
  const table = []
  try {
    for (const size of fs.readdirSync(path.join(OUT, 'orig'))) {
      const [w, h] = size.split('x').map(Number)
      const scale = w >= 1600 ? 0.5 : w <= 500 ? 1 : 0.75
      const dir = path.join(OUT, 'compare', size)
      fs.mkdirSync(dir, { recursive: true })
      const page = await browser.newPage({ viewport: { width: Math.round(w * scale * 2 + 60), height: Math.round(h * scale + 40) } })
      for (const file of fs.readdirSync(path.join(OUT, 'orig', size)).filter((f) => f.endsWith('.json'))) {
        const id = file.replace('.json', '')
        const o = read(path.join(OUT, 'orig', size, file)), r = read(path.join(OUT, 'react', size, file))
        if (!o || !r) { table.push({ size, id, missing: !o ? 'orig' : 'react' }); continue }
        table.push({ size, id, title: o.title, ...diff(o, r) })
        const img = (side) => url(path.join(OUT, side, size, id + '.png'))
        const html = `<body style="margin:0;background:#888;font:12px sans-serif;display:flex;gap:20px;padding:10px 10px 0"><div><div>원본 v28 · ${id} · ${size}</div><img style="width:${w * scale}px;display:block" src="${img('orig')}"></div><div><div>React 현재 · ${r.url}</div><img style="width:${w * scale}px;display:block" src="${img('react')}"></div></body>`
        const tmp = path.join(dir, '_compose.html')
        fs.writeFileSync(tmp, '<meta charset=utf-8>' + html)
        await page.goto(url(tmp))
        await page.waitForTimeout(80)
        await page.screenshot({ path: path.join(dir, id + '.png') })
      }
      await page.close()
      console.log('composed', size)
    }
  } finally { await browser.close() }
  fs.writeFileSync(path.join(OUT, 'compare.json'), JSON.stringify(table, null, 1))
  console.log('pairs', table.length, 'missing', table.filter((t) => t.missing).length)
}
main().catch((e) => { console.error(e); process.exit(1) })
