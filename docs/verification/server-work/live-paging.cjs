// 최종 검증 — 제작 작업 목록 100건 초과(실서버). 온보딩이 끝난 격리 서버에서 실행한다.
// 하네스가 D-WK-02로 작업을 더 만들어(검증용 제목, 상품 없음) 전체가 100건을 넘게 한 뒤, 화면이 page=0·1(size=100)을 모두 읽어
// 서버 순서(만든 순서의 역순) 그대로 전부 보이는지, 둘째 페이지에만 있는 가장 오래된 작업을 주소로 바로 열 수 있는지 확인한다.
// PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live-paging.cjs --isolated
const { BASE, launch, open, assert, until, harness } = require('../server-products/common.cjs')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const browser = await launch()
  try {
    const { page } = await open(browser)
    page.setDefaultTimeout(20000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    const H = harness(page)
    await page.goto(BASE + '/depth-symbol.svg')
    assert.equal((await H.state()).status.complete, true, 'precondition: onboarding complete')
    const total = async () => Number((await H.json('GET', '/api/work-projects?page=0&size=100')).body.data.totalElements)
    const before = await total()
    const target = Math.max(before, 100) + 2
    for (let i = before; i < target; i++) {
      const r = await H.json('POST', '/api/work-projects', { workType: 'SNS_IMAGE', productId: null, title: '페이지 검증 ' + String(i).padStart(3, '0') },
        { 'Idempotency-Key': 'paging-' + String(i).padStart(4, '0') + '-' + Date.now() })
      assert.equal(r.status, 201)
    }
    assert.equal(await total(), target)
    const first = (await H.json('GET', '/api/work-projects?page=0&size=100')).body.data
    const second = (await H.json('GET', '/api/work-projects?page=1&size=100')).body.data
    assert.deepEqual([first.items.length, first.hasNext, first.totalPages, second.items.length, second.hasNext], [100, true, 2, target - 100, false])
    const serverOrder = [...first.items, ...second.items].map((w) => w.workProjectId)

    const reads = []
    page.on('request', (r) => { const u = new URL(r.url()); if (u.pathname === '/api/work-projects' && r.method() === 'GET' && !r.headers()['x-verify-harness']) reads.push(u.search) })
    await page.goto(BASE + '/work/library')
    await page.getByText('페이지 검증 ' + String(target - 1).padStart(3, '0')).first().waitFor()
    const links = page.locator('main li a[href^="/work/projects/"]')
    await until(async () => await links.count() === target, 'every work on both pages is listed')
    const shown = await links.evaluateAll((as) => as.map((a) => a.getAttribute('href').split('/').pop()))
    assert.deepEqual(shown, serverOrder, 'server order kept across the page boundary')
    // 개발 서버의 React StrictMode는 조회 effect를 두 번 실행할 수 있다. 각 조회가 page 0 → 1을 모두 읽고 그 밖의 페이지·크기는 읽지 않는지 본다.
    assert.ok(reads.length >= 2 && reads.length % 2 === 0, 'whole reads: ' + reads.join(' '))
    const count = (q) => reads.filter((r) => r === q).length
    assert.ok(count('?page=0&size=100') === count('?page=1&size=100') && count('?page=0&size=100') * 2 === reads.length, 'each read covers page 0 and 1 only: ' + reads.join(' '))
    const oldest = serverOrder.at(-1)
    await page.goto(BASE + '/work/projects/' + oldest)
    await page.getByRole('link', { name: '나중에 이어하기' }).waitFor()
    assert.equal(new URL(page.url()).pathname, '/work/projects/' + oldest)
    assert.deepEqual(errors, [])
    console.log(`PASS live work list ${target} rows: page 0 + 1 (size 100) read, all rows in server order, oldest (page 1 only) opens by direct URL`)
  } finally {
    await browser.close()
  }
}
main().catch((error) => { console.error(error); process.exit(1) })
