// 최종 검증 — 쓰기 요청 무한 대기(실서버): 브라우저 → Vite 프록시 → Spring Boot(mock AI 제공자) → 격리 MySQL + 검증 전용 사진 폴더.
// 온보딩이 끝난 격리 서버(server-products/live.cjs 이후)에서 실행한다. 대기 요청은 route.fetch()로 서버에 실제로 처리시키거나(applied),
// 서버에 보내지 않고(not-applied) 응답을 영원히 보내지 않는다. 가상 시계(clock.install → fastForward)로 쓰기 시간 제한(60초, 사진 120초)을 넘긴다.
// 새 상품 하나를 만들어 쓰므로 기존 대표 상품·완료 상태는 바꾸지 않는다. 실제 외부 AI는 호출하지 않는다.
// PW_CORE=<playwright-core> STORAGE=<사진 폴더> BASE=http://127.0.0.1:5187 node live.cjs --isolated
const { BASE, launch, assert, sleep, until, pathOf, makeImage, payload, harness, recordForms, formCalls, dbRows, storageFiles } = require('../server-products/common.cjs')

const never = () => new Promise(() => {})
const PAST_WRITE_LIMIT = 61000
const PAST_UPLOAD_LIMIT = 121000

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  if (!process.env.STORAGE) throw new Error('STORAGE(검증 전용 사진 폴더)를 지정하세요.')
  const browser = await launch()
  try {
    const context = await browser.newContext({ viewport: { width: 1280, height: 860 } })
    await context.clock.install()
    const forms = []
    await recordForms(context, forms)
    const page = await context.newPage()
    page.setDefaultTimeout(15000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    page.on('dialog', (d) => d.accept())
    const H = harness(page)
    const sent = []
    page.on('request', (r) => { if (new URL(r.url()).pathname.startsWith('/api/') && !r.headers()['x-verify-harness'] && r.method() !== 'GET') sent.push({ method: r.method(), path: new URL(r.url()).pathname, key: r.headers()['idempotency-key'] ?? null, body: r.postData() }) })
    const A = (method, pattern) => sent.filter((e) => e.method === method && pattern.test(e.path))
    // 앱이 보낸 요청(하네스 제외) 하나를 잡아 응답을 보내지 않는다. apply면 서버에는 실제로 보낸다.
    const hold = async (pattern, method, apply) => {
      let count = 0
      const handler = async (route) => {
        const req = route.request()
        if (req.method() !== method || req.headers()['x-verify-harness'] || count >= 1) return route.fallback()
        count++
        if (apply) await route.fetch()
        await never()
      }
      await page.route(pattern, handler)
      return { done: () => page.unroute(pattern, handler), count: () => count }
    }
    const status = () => page.locator('p[role="status"][aria-live="polite"]').first()

    await page.goto(BASE + '/depth-symbol.svg')
    let s = await H.state()
    assert.equal(s.status.complete, true, 'precondition: onboarding complete on the isolated server')
    const productsBefore = s.products.length

    // ---- L1 상품 만들기: 서버는 만들었지만 응답이 오지 않음 → 시간 제한 뒤 '결과 불명', 같은 키·같은 본문으로 확인, 상품 하나 ----
    await page.goto(BASE + '/questions/products')
    await page.getByRole('heading', { name: '어떤 작품을 먼저 소개할까요?' }).waitFor()
    let h = await hold('**/api/products', 'POST', true)
    await page.getByRole('button', { name: '새 상품 준비하기' }).click()
    await until(async () => h.count() === 1 && (await H.state()).products.length === productsBefore + 1, 'server created the product')
    await sleep(1000)
    await page.clock.fastForward(PAST_WRITE_LIMIT - 3000)
    await sleep(300)
    assert.equal(pathOf(page), '/questions/products', 'still waiting before the limit')
    await page.clock.fastForward(4000)
    await page.getByText(/서버가 상품을 만들었는지 확인하지 못했어요/).waitFor()
    await h.done()
    await page.getByRole('button', { name: '같은 요청으로 다시 확인하기' }).click()
    await page.waitForURL(/\/questions\/products\/\d+$/)
    const creates = A('POST', /^\/api\/products$/)
    assert.equal(creates.length, 2)
    assert.equal(creates[0].key, creates[1].key, 'same Idempotency-Key')
    assert.equal(creates[0].body, creates[1].body, 'same body')
    s = await H.state()
    assert.equal(s.products.length, productsBefore + 1, 'one product, no duplicate')
    const productId = s.products.at(-1).productId
    assert.equal(pathOf(page), '/questions/products/' + productId)
    console.log('PASS L1 product create: response never arrives → outcome unknown after the limit → same key/body recheck → replayed, one product')

    // ---- L2 상품 정보 PATCH: 서버에 닿지 않고 멈춤 → '저장 중'이 영원히 남지 않고, 입력 보존, 다시 저장 ----
    await page.getByRole('heading', { name: '이 브랜드의 어떤 작품을 소개할까요?' }).waitFor()
    h = await hold('**/api/products/' + productId, 'PATCH', false)
    await page.locator('input[name="name"]').fill('대기 검증 상품')
    await until(() => h.count() === 1, 'PATCH held')
    await status().getByText('저장 중…').waitFor()
    await sleep(800)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    const alert = page.getByRole('alert').filter({ hasText: '다시 저장하기' })
    await alert.waitFor()
    assert.match(await alert.innerText(), /저장됐는지 아직 확인하지 못했어요/)
    assert.equal(await page.locator('input[name="name"]').inputValue(), '대기 검증 상품', 'input kept')
    assert.equal((await H.state()).products.at(-1).name, null, 'not saved on the server')
    await h.done()
    await alert.getByRole('button', { name: '다시 저장하기' }).click()
    await status().getByText('서버에 저장했어요.').waitFor()
    await page.locator('input[name="material"]').fill('검증 소재')
    await page.locator('input[name="price"]').fill('12000')
    await status().getByText('서버에 저장했어요.').waitFor()
    await until(async () => (await H.state()).products.at(-1).price === '12000', 'basic saved')
    assert.equal((await H.state()).products.at(-1).name, '대기 검증 상품')
    console.log('PASS L2 product PATCH held before the server: "saving" ends after the limit, input kept, user retry saves once')

    // ---- L3 사진 올리기(multipart): 서버는 저장했지만 응답이 오지 않음 → 사진 제한(120초) 뒤 '결과 불명', 같은 키·version·파일로 확인, 중복 없음 ----
    await page.goto(BASE + '/questions/products/' + productId + '/photos')
    await page.getByRole('heading', { name: '지금 있는 제품 사진을 올려주세요.' }).waitFor()
    const storedBefore = storageFiles().length
    const png = await makeImage(page, 'image/png', 480, 360, 30, 'HANG')
    h = await hold('**/api/products/*/images', 'POST', true)
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(payload('hang.png', 'image/png', png))
    await until(async () => h.count() === 1 && (await H.state()).products.at(-1).images.length === 1, 'server stored the photo')
    const row = page.locator('ul[aria-label="사진 올리기 결과"] li').filter({ hasText: 'hang.png' })
    await row.getByText('서버에 올리는 중…').waitFor()
    await sleep(800)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    await sleep(500)
    await row.getByText('서버에 올리는 중…').waitFor()
    await page.clock.fastForward(PAST_UPLOAD_LIMIT - PAST_WRITE_LIMIT)
    await row.getByText(/서버가 사진을 받았는지 확인하지 못했어요/).waitFor()
    await h.done()
    await row.getByRole('button', { name: '같은 요청으로 다시 확인' }).click()
    await row.getByText('이미 저장된 사진이에요.').waitFor()
    const uploads = formCalls(forms, 'POST', /\/images$/)
    assert.equal(uploads.length, 2)
    assert.equal(uploads[0].key, uploads[1].key, 'same key')
    assert.equal(uploads[0].fields.expectedProductVersion, uploads[1].fields.expectedProductVersion, 'same version')
    assert.deepEqual(uploads[0].fields.file, uploads[1].fields.file, 'same file')
    assert.equal((await H.state()).products.at(-1).images.length, 1, 'no duplicate photo')
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM product_image WHERE product_id = ' + Number(productId)), [{ n: 1 }])
    assert.equal(storageFiles().length, storedBefore + 1, 'one stored file')
    console.log('PASS L3 photo upload: held response → still uploading at 60s, outcome unknown after the 120s upload limit → same key/version/file → replayed, one row, one file')

    // ---- L4 사진 바꾸기(멱등 키 없음): 서버는 바꿨지만 응답이 오지 않음 → 다시 보내지 않고 재조회로 성공 확인 ----
    const image = (await H.state()).products.at(-1).images[0]
    const originalsBefore = dbRows('SELECT COUNT(*) AS n FROM product_image_original')[0].n
    await page.goto(BASE + '/questions/products/' + productId + '/photos/' + image.productImageId)
    await page.getByRole('heading', { name: '올린 사진을 확인해 볼까요?' }).waitFor()
    const fresh = await makeImage(page, 'image/jpeg', 321, 321, 210, 'HANG2')
    const putsBefore = formCalls(forms, 'PUT', /\/file$/).length
    h = await hold('**/api/products/*/images/*/file', 'PUT', true)
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload('hang-replace.jpg', 'image/jpeg', fresh))
    await until(async () => h.count() === 1 && (await H.state()).products.at(-1).images[0].fileReplacedAt !== null, 'server replaced the file')
    await sleep(800)
    await page.clock.fastForward(PAST_UPLOAD_LIMIT)
    await page.getByText('새 사진으로 바꿨어요. 검수를 다시 해 주세요.').waitFor()
    await h.done()
    assert.equal(formCalls(forms, 'PUT', /\/file$/).length - putsBefore, 1, 'replace never resent')
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM product_image_original')[0].n, originalsBefore + 1, 'one original row')
    assert.equal((await H.binary(image.imageUrl)).base64, fresh.toString('base64'))
    console.log('PASS L4 photo replace: held response → confirmed by re-read after the limit, one PUT, one original row')

    // ---- L5 제작 작업 만들기: 서버는 만들었지만 응답이 오지 않음 → '다시 시도'가 같은 키·같은 본문, 작업 하나 ----
    const worksBefore = Number((await H.json('GET', '/api/work-projects')).body.data.totalElements)
    await page.goto(BASE + '/work/new')
    await page.getByRole('button', { name: /상품 소개 페이지/ }).click()
    h = await hold('**/api/work-projects', 'POST', true)
    await page.getByRole('button', { name: '이 작업 시작하기', exact: true }).click()
    await until(async () => h.count() === 1 && Number((await H.json('GET', '/api/work-projects')).body.data.totalElements) === worksBefore + 1, 'server created the work')
    await page.getByText('작업을 저장하고 있어요.').waitFor()
    await sleep(800)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    const retry = page.getByRole('button', { name: '다시 시도', exact: true })
    await retry.waitFor()
    assert.match(await page.getByRole('alert').first().innerText(), /저장됐는지/)
    await h.done()
    await retry.click()
    await page.waitForURL(/\/work\/projects\/\d+$/)
    const workCreates = A('POST', /^\/api\/work-projects$/)
    assert.equal(workCreates.length, 2)
    assert.equal(workCreates[0].key, workCreates[1].key)
    assert.equal(workCreates[0].body, workCreates[1].body)
    assert.equal(Number((await H.json('GET', '/api/work-projects')).body.data.totalElements), worksBefore + 1, 'one work, no duplicate')
    const workPath = '/api/work-projects/' + page.url().split('/').pop()
    console.log('PASS L5 work create: held response → retry after the limit with the same key/body → replayed, one work')

    // ---- L6 제작 작업 단계 이동 PATCH: 서버에 닿지 않고 멈춤 → 이동하지 않고 안내, 다시 누르면 저장·이동 ----
    const before = (await H.json('GET', workPath)).body.data
    await page.getByRole('group', { name: '소개할 상품 선택' }).getByRole('button').first().click()
    h = await hold('**' + workPath, 'PATCH', false)
    await page.getByRole('button', { name: '다음으로', exact: true }).click()
    await until(() => h.count() === 1, 'PATCH held')
    await sleep(800)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    await page.getByText(/저장 반영을 확인하지 못했어요/).first().waitFor()
    assert.equal((await H.json('GET', workPath)).body.data.version, before.version, 'nothing saved')
    assert.equal(await page.getByLabel('작업 이름').count(), 0, 'did not move to the next step')
    await h.done()
    await page.getByRole('button', { name: '다음으로', exact: true }).click()
    await page.getByLabel('작업 이름').waitFor()
    const after = (await H.json('GET', workPath)).body.data
    assert.equal(after.step, 1)
    assert.equal(BigInt(after.version), BigInt(before.version) + 1n, 'saved once')
    console.log('PASS L6 work step PATCH held before the server: no move, message after the limit, user retry saves and moves')

    assert.deepEqual(errors, [], 'page errors')
    await context.close()
  } finally {
    await browser.close()
  }
}
main().catch((error) => { console.error(error); process.exit(1) })
