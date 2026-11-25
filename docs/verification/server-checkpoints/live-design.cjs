// ④ 실서버 검증 2: 상품·디자인 정리 API와 디자인 그룹 결과 버전. live.cjs를 끝낸 같은 격리 서버·DB에서 이어서 실행한다(브랜드 7항목이 확정된 상태 필요).
// 상품·사진 화면은 이번 단위에서 연결하지 않았으므로 선행 상태(대표 상품)만 실제 서버 API(D-PD-02)로 준비한다. 화면에서 상품 API를 호출하지 않는다.
// 서버 mock AI 제공자만 사용한다(실제 외부 AI 호출 없음). PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live-design.cjs --isolated
const assert = require('node:assert/strict')
const { BASE, launch, open } = require('../management-layout/lib.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
const pathOf = (page) => { const u = new URL(page.url()); return decodeURIComponent(u.pathname + u.search) }

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const browser = await launch()
  let page
  try {
    page = (await open(browser)).page
    page.setDefaultTimeout(60000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    const app = []
    page.on('request', (r) => {
      if (!r.url().includes('/api/') || r.headers()['x-verify-harness']) return
      app.push({ method: r.method(), path: new URL(r.url()).pathname, body: r.postData() })
    })
    const appCalls = (method, pattern) => app.filter((e) => e.method === method && pattern.test(e.path))
    const H = (method, path, body, headers = {}) => page.evaluate(async ([method, path, body, headers]) => {
      const response = await fetch(path, { method, headers: { Accept: 'application/json', 'X-Verify-Harness': '1', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers },
        body: body === undefined ? undefined : JSON.stringify(body) })
      return { status: response.status, body: await response.json() }
    }, [method, path, body, headers])
    const state = async () => (await H('GET', '/api/onboarding')).body.data
    const heads = async () => Object.fromEntries((await state()).resultHeads.map((h) => [h.resultSource, h.latestVersion]))

    await page.goto(BASE + '/depth-symbol.svg')
    let s = await state()
    assert.ok(s.choiceItems.slice(1, 8).every((i) => i.approved), 'precondition: brand items confirmed (run live.cjs first)')
    assert.equal(s.products.length, 0, 'precondition: no product yet')

    // 선행 상태(화면 밖): 대표 상품을 실제 서버 API로 만든다.
    let r = await H('POST', '/api/products', { name: '검증 칠보 브로치', material: '구리, 유약', price: '120000' }, { 'Idempotency-Key': 'verify-product-0000000000001' })
    assert.ok([200, 201].includes(r.status), 'harness product: ' + r.status)
    s = await state()
    assert.equal(s.status.stages[3].ready, true, 'PRODUCTS ready on the server')

    // 브랜드 정리: 확정 문장이 바뀌어 다시 확인해야 하는 상태에서 화면으로 확인한다.
    await page.goto(BASE + '/questions/checkpoint/brand')
    await page.getByRole('button', { name: '상품 이야기로' }).click()
    await page.waitForURL(BASE + '/questions/products')
    s = await state()
    assert.equal(s.checkpoints[2].status, 'ACCEPTED')
    // 상품 정리(서버 key PRODUCTS)
    await page.getByRole('link', { name: '단계 정리 보기' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/products')
    await page.getByRole('heading', { name: '첫 상품을 이렇게 소개할 수 있겠네요.' }).waitFor()
    assert.equal(appCalls('POST', /checkpoints\/PRODUCTS\/build$/).length, 1, 'PRODUCTS key used for the products stage')
    s = await state()
    for (const section of s.checkpoints[3].sections) await page.getByText(section.heading, { exact: true }).first().waitFor()
    await page.getByRole('button', { name: '디자인으로' }).click()
    await page.waitForURL(/\/questions\/design\?item=0/)
    s = await state()
    assert.equal(s.checkpoints[3].status, 'ACCEPTED')
    assert.equal((await heads()).CHECKPOINT_PRODUCTS, 1)
    console.log('PASS 3) PRODUCTS checkpoint built/accepted from the server key, then design stage opened')

    // 디자인 5항목: 서버 mock AI 후보 → 선택 → 확정. 마지막 확정에서만 그룹이 완성되어 디자인 자산 결과가 기록된다.
    for (let i = 0; i < 5; i++) {
      await page.waitForURL(new RegExp('/questions/design\\?item=' + i + '&view=choose'))
      await page.getByRole('button', { name: /^방향 1,/ }).click()
      await page.waitForURL(new RegExp('item=' + i + '&view=review'))
      if (i < 4) assert.equal((await heads()).DESIGN_SYSTEM, undefined, 'no design asset before the group is complete')
      await page.getByRole('button', { name: i === 4 ? '브랜드 준비 마치기' : '확정하고 다음 항목' }).click()
      if (i < 4) await page.waitForURL(new RegExp('/questions/design\\?item=' + (i + 1)))
    }
    await page.waitForURL(BASE + '/questions/checkpoint/design')
    await page.getByText(/디자인 자산’ 버전 1이 기록됐어요/).waitFor()
    assert.equal((await heads()).DESIGN_SYSTEM, 1)
    assert.equal(appCalls('POST', /choice-items\/DESIGN_[A-Z]+\/approval$/).length, 5)
    await page.getByRole('heading', { name: '작가님의 브랜드 기준이 모였어요.' }).waitFor()
    assert.equal(appCalls('POST', /checkpoints\/DESIGN\/build$/).length, 1)
    await page.getByRole('button', { name: '완료 화면으로' }).click()
    await page.waitForURL(BASE + '/questions/complete')
    s = await state()
    assert.equal(s.status.complete, true, 'server says complete after five accepted checkpoints')
    assert.equal((await heads()).CHECKPOINT_DESIGN, 1)
    console.log('PASS 3) design 5 items confirmed (DESIGN_SYSTEM v1 only on the last), DESIGN checkpoint accepted, server complete=true → complete screen')

    // 그룹이 모두 확정된 뒤 앞 항목을 고쳐 다시 확정: 서버가 디자인 자산 새 버전을 기록하고 정리는 다시 확인해야 한다(완료 판정이 풀림).
    await page.goto(BASE + '/questions/design?item=0&view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('디자인 앞 항목을 고쳐 다시 확정한 문장')
    await page.getByRole('button', { name: '확정하고 다음 항목' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/design')
    assert.equal((await heads()).DESIGN_SYSTEM, 2, 're-confirming a front design item after the group was complete records v2')
    await page.getByText(/디자인 자산’ 버전 2가 기록됐어요|버전 2이 기록됐어요/).waitFor()
    s = await state()
    assert.equal(s.status.complete, false, 'complete is derived: changed text needs the design checkpoint again')
    await page.getByRole('button', { name: '완료 화면으로' }).click()
    await page.waitForURL(BASE + '/questions/complete')
    assert.equal((await state()).status.complete, true)
    assert.equal((await heads()).CHECKPOINT_DESIGN, 2)
    console.log('PASS 3) front design item re-confirm → DESIGN_SYSTEM v2, complete false until the checkpoint is confirmed again, then true')

    // 응답 유실: 확인 요청은 반영됐지만 응답을 받지 못한 경우(브라우저에서 응답을 끊음) — 재조회로 확인하고 확인을 다시 보내지 않는다.
    await page.goto(BASE + '/questions/design?item=0&view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('응답 유실을 확인하는 디자인 문장')
    await page.getByRole('button', { name: '확정하고 다음 항목' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/design')
    await page.getByRole('button', { name: '완료 화면으로' }).waitFor()
    // 요청은 서버로 보내 처리하게 두고, 응답만 브라우저에서 버린다.
    await page.route('**/api/onboarding/checkpoints/DESIGN/acceptance', async (route) => {
      await route.fetch()
      await route.abort('failed')
    })
    const before = appCalls('POST', /checkpoints\/DESIGN\/acceptance$/).length
    await page.getByRole('button', { name: '완료 화면으로' }).click()
    await page.waitForURL(BASE + '/questions/complete')
    await sleep(500)
    assert.equal(appCalls('POST', /checkpoints\/DESIGN\/acceptance$/).length, before + 1, 'lost response: not blindly resent')
    assert.equal((await state()).status.complete, true)
    assert.equal((await heads()).CHECKPOINT_DESIGN, 3)
    console.log('PASS 3) lost acceptance response on the real server: confirmed via D-ON-01, accept sent once')

    assert.deepEqual(errors, [])
    assert.ok(!app.some((e) => /\/api\/(results|products|work-projects)/.test(e.path)), 'no product/work/result API calls from the app')
    console.log('PASS no page errors, no product/photo/work/result API calls from the app')
  } catch (error) {
    console.log('FAILURE ' + String(error.message).split('\n').slice(0, 8).join('\n'))
    if (page) console.log('DEBUG url=' + pathOf(page) + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
