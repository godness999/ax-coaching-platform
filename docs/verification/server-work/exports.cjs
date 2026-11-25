// 완료된 격리 서버에서 결과물을 읽기만 한다. PDF는 브라우저 인쇄 호출 직전의 문서를 확인한다.
const fs = require('node:fs/promises')
const { BASE, launch, open, assert, harness } = require('../server-products/common.cjs')

// exportService.makeZip이 생성하는 UTF-8 STORE 항목.
function unzip(bytes) {
  const files = new Map()
  let offset = 0
  while (bytes.readUInt32LE(offset) === 0x04034b50) {
    assert.equal(bytes.readUInt16LE(offset + 8), 0)
    const size = bytes.readUInt32LE(offset + 18)
    const start = offset + 30
    const end = start + bytes.readUInt16LE(offset + 26)
    const data = end + bytes.readUInt16LE(offset + 28)
    files.set(bytes.toString('utf8', start, end), bytes.subarray(data, data + size))
    offset = data + size
  }
  return files
}

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('확인한 격리 서버가 필요합니다.')
  const browser = await launch()
  try {
    const { page, context } = await open(browser)
    await context.route('**/api/**', route => {
      if (route.request().method() !== 'GET') throw new Error('내보내기 중 쓰기 요청')
      return route.continue()
    })
    await page.goto(BASE + '/work/exports')
    const { body } = await harness(page).json('GET', '/api/results')
    const result = body.data.items.find(r => r.body.split('\n').length > 8)
    assert.ok(result, '긴 서버 확정 본문 필요')
    await page.locator('article').filter({ has: page.locator('[id="result-' + result.resultId + '"]') })
      .getByRole('button', { name: '내보내기' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel(/이미지 비율/).selectOption('16:9')
    const run = () => dialog.getByRole('button', { name: '내보내기', exact: true }).click()
    for (const format of ['SVG', 'PNG', 'HTML', 'ZIP']) {
      await dialog.getByLabel(/파일 형식/).selectOption(format)
      const event = page.waitForEvent('download')
      await run()
      const bytes = await fs.readFile(await (await event).path())
      if (format === 'SVG') {
        const pages = [...unzip(bytes).values()]
        assert.ok(pages.length > 1)
        const content = await page.evaluate(sheets => sheets.map(svg => {
          const doc = new DOMParser().parseFromString(svg, 'image/svg+xml')
          return Array.from(doc.querySelectorAll('text')).slice(1, -1).map(t => t.textContent).join('')
        }).join(''), pages.map(p => p.toString('utf8')))
        assert.equal(content, result.body.replaceAll('\n', ''))
      } else if (format === 'PNG') {
        const pages = [...unzip(bytes).values()]
        assert.ok(pages.length > 1)
        for (const png of pages) assert.equal(png.subarray(0, 8).toString('hex'), '89504e470d0a1a0a')
      } else if (format === 'HTML') {
        const content = await page.evaluate(html => new DOMParser().parseFromString(html, 'text/html').querySelector('p').textContent, bytes.toString('utf8'))
        assert.equal(content, result.body.replaceAll('\n', ''))
      } else {
        const files = unzip(bytes)
        const version = JSON.parse(files.get('version.json'))
        assert.equal(version.resultId, result.resultId)
        assert.equal(version.body, result.body)
        assert.equal(files.get(result.title + '_v' + result.version + '.txt').toString('utf8'), result.body)
      }
    }
    await page.evaluate(() => {
      const open = window.open.bind(window)
      window.open = (...args) => {
        const child = open(...args)
        child.print = () => { window.printedBody = child.document.querySelector('p').innerText }
        return child
      }
    })
    await dialog.getByLabel(/파일 형식/).selectOption('PDF')
    await run()
    assert.equal(await page.evaluate(() => window.printedBody), result.body)
    console.log('PASS multi-page SVG full body, PNG page signatures, HTML body, UTF-8 ZIP version and text, print document')
  } finally { await browser.close() }
}
main().catch(err => { console.error(err); process.exitCode = 1 })
