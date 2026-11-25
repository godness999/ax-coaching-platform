// ⑤ 실서버 검증 2: live.cjs가 끝난 같은 격리 서버·DB(온보딩 완료, 상품 1개·사진 3장)에서 이어서 실행한다.
// 응답 유실(서버는 처리하고 브라우저만 응답을 잃음: route.fetch → abort)·409·부분 실패·상한·교체 실패·정리 재확인·반응형을 실서버로 확인한다.
// 서버 mock AI 제공자만 사용한다(실제 외부 AI 호출 없음). 새 상품을 만들어 쓰므로 live.cjs가 만든 완료 상태(상품 1)는 마지막 절에서만 바꾸고 되돌린다.
// PW_CORE=<playwright-core> STORAGE=<사진 폴더> BASE=http://127.0.0.1:5187 node live-faults.cjs --isolated
const { BASE, launch, open, assert, sleep, until, pathOf, makeImage, payload, harness, recordApp, recordForms, formCalls, calls, dbRows, storageFiles } = require('./common.cjs')
const { seed, storageSnapshot } = require('../management-layout/lib.cjs')

const IMAGE_ONE = new RegExp('/images/[0-9]+$')
const PRODUCT_ONE = new RegExp('^/api/products/[0-9]+$')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  if (!process.env.STORAGE) throw new Error('STORAGE(검증 전용 사진 폴더)를 지정하세요.')
  const browser = await launch()
  let page
  try {
    const opened = await open(browser)
    page = opened.page
    const { context } = opened
    page.setDefaultTimeout(30000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    const app = []
    recordApp(page, app)
    const forms = []
    await recordForms(context, forms)
    const responses = []
    page.on('response', async (r) => {
      if (!r.url().includes('/api/products') || r.request().headers()['x-verify-harness']) return
      try { responses.push({ method: r.request().method(), path: new URL(r.url()).pathname, status: r.status(), body: await r.json() }) } catch { /* 본문 없는 응답 */ }
    })
    const H = harness(page)
    const A = (method, pattern) => calls(app, method, pattern)
    const F = (method, pattern) => formCalls(forms, method, pattern)
    const S = async () => H.state()
    const productOf = async (id) => (await S()).products.find((p) => p.productId === id)

    await page.goto(BASE + '/depth-symbol.svg')
    let s = await S()
    assert.equal(s.status.complete, true, 'precondition: live.cjs finished (onboarding complete)')
    assert.equal(s.products.length, 1)
    const firstId = s.products[0].productId
    await seed(page, { photo: true, drafts: [{ title: '시연 초안' }] })
    const stored = await storageSnapshot(page)
    const touches = []
    await context.addInitScript(() => {
      for (const [proto, names] of [[Storage.prototype, ['getItem', 'setItem', 'clear', 'removeItem']], [IDBFactory.prototype, ['open', 'deleteDatabase']]]) {
        for (const name of names) {
          const original = proto[name]
          proto[name] = function (...args) {
            if (name === 'open' || name === 'deleteDatabase' || name === 'clear' || String(args[0]).startsWith('ax-coaching-platform:depth')) window.recordStorageAccess?.(name + ':' + args[0])
            return original.apply(this, args)
          }
        }
      }
    })
    await context.exposeFunction('recordStorageAccess', (name) => touches.push(name))

    // skip: 앞의 몇 요청은 그대로 통과시키고 그다음 요청의 응답만 버린다.
    const lose = async (pattern, method, times = 1, skip = 0) => {
      let count = 0
      let seen = 0
      const handler = async (route) => {
        if (route.request().method() !== method || count >= times || seen++ < skip) return route.fallback()
        count++
        await route.fetch()
        return route.abort('failed')
      }
      await page.route(pattern, handler)
      return { done: () => page.unroute(pattern, handler), count: () => count }
    }
    const openPage = async (path, heading) => {
      await page.goto(BASE + path)
      await page.getByRole('heading', { name: heading }).waitFor()
    }
    const BASIC = '이 브랜드의 어떤 작품을 소개할까요?'
    const PHOTOS = '지금 있는 제품 사진을 올려주세요.'
    const uploadRows = () => page.locator('ul[aria-label="사진 올리기 결과"] li')

    // ============ A) 상품 만들기: 중복 클릭·응답 유실·멱등 키(D-PD-02) ============
    await openPage('/questions/products', '어떤 작품을 먼저 소개할까요?')
    const createButton = page.getByRole('button', { name: '새 상품 준비하기' })
    const createsBefore = A('POST', /^\/api\/products$/).length
    await createButton.dblclick()
    await page.waitForURL(/\/questions\/products\/\d+$/)
    await sleep(600)
    assert.equal(A('POST', /^\/api\/products$/).length - createsBefore, 1, 'double click sends one create request')
    s = await S()
    assert.equal(s.products.length, 2, 'exactly one product was created')
    const secondId = s.products[1].productId
    assert.equal(pathOf(page), '/questions/products/' + secondId)
    console.log('PASS A1) double click → one POST /api/products, one product (server ID in the URL)')

    // 응답 유실: 서버는 만들었지만 브라우저는 응답을 잃는다. 같은 키·같은 본문으로 다시 확인해 상품이 둘 생기지 않는다.
    await openPage('/questions/products', '어떤 작품을 먼저 소개할까요?')
    const lost = await lose('**/api/products', 'POST')
    const before3 = A('POST', /^\/api\/products$/).length
    await page.getByRole('button', { name: '새 상품 준비하기' }).click()
    await page.getByText(/서버가 상품을 만들었는지 확인하지 못했어요/).waitFor()
    await lost.done()
    assert.equal(lost.count(), 1)
    s = await S()
    assert.equal(s.products.length, 3, 'the server created the product although the browser lost the response')
    assert.equal(A('POST', /^\/api\/products$/).length - before3, 1, 'no automatic resend')
    await page.getByRole('button', { name: '같은 요청으로 다시 확인하기' }).click()
    await page.waitForURL(/\/questions\/products\/\d+$/)
    const sends = A('POST', /^\/api\/products$/).slice(before3)
    assert.equal(sends.length, 2)
    assert.equal(sends[0].key, sends[1].key, 'the recheck uses the same Idempotency-Key')
    assert.equal(sends[0].body, sends[1].body, 'and the same body')
    const replay = responses.filter((r) => r.method === 'POST' && r.path === '/api/products').at(-1)
    assert.deepEqual([replay.status, replay.body.meta.replayed], [200, true], 'the server answers 200 replayed=true')
    s = await S()
    assert.equal(s.products.length, 3, 'still exactly three products')
    const thirdId = s.products[2].productId
    assert.equal(pathOf(page), '/questions/products/' + thirdId)
    let r = await H.json('POST', '/api/products', { name: '다른 본문' }, { 'Idempotency-Key': sends[0].key })
    assert.deepEqual([r.status, r.body.error.code], [409, 'IDEMPOTENCY_KEY_REUSED'])
    r = await H.json('POST', '/api/products', { name: null, material: null }, { 'Idempotency-Key': sends[0].key })
    assert.deepEqual([r.status, r.body.meta.replayed], [200, true], 'same key, same body: replay')
    console.log('PASS A2) create response lost → "same request" recheck with the same key and body, 200 replayed=true, no duplicate product; same key + other body → 409 IDEMPOTENCY_KEY_REUSED')

    // ============ B) 상품 정보 저장: 디바운스·저장 중 입력·상한·null·409·복구(D-PD-04) ============
    await openPage('/questions/products/' + secondId, BASIC)
    const patchesBefore = A('PATCH', PRODUCT_ONE).length
    await page.locator('input[name="name"]').pressSequentially('초록 도자기', { delay: 40 })
    await sleep(300)
    assert.equal(A('PATCH', PRODUCT_ONE).length, patchesBefore, 'no request while typing (debounce)')
    await until(async () => A('PATCH', PRODUCT_ONE).length === patchesBefore + 1, 'one debounced PATCH')
    await sleep(300)
    assert.equal(A('PATCH', PRODUCT_ONE).length, patchesBefore + 1, 'typing produced a single PATCH')
    const first = JSON.parse(A('PATCH', PRODUCT_ONE).at(-1).body)
    assert.deepEqual(first, { expectedVersion: '0', name: '초록 도자기' })
    assert.equal((await productOf(secondId)).name, '초록 도자기')

    // 저장 중 추가 입력: 첫 응답이 늦는 동안 다른 칸을 입력하면 첫 응답 뒤 새 version으로 이어 보낸다(직렬화).
    let held = false
    const slow = async (route) => {
      if (route.request().method() !== 'PATCH' || held) return route.fallback()
      held = true
      const response = await route.fetch()
      await sleep(1500)
      return route.fulfill({ response })
    }
    await page.route('**/api/products/*', slow)
    await page.locator('input[name="material"]').fill('청자 유약')
    await until(() => held, 'first slow PATCH in flight')
    await page.locator('input[name="price"]').fill('45000')
    await until(async () => A('PATCH', PRODUCT_ONE).length === patchesBefore + 3, 'second PATCH after the first response')
    await page.unroute('**/api/products/*', slow)
    const [p1, p2] = A('PATCH', PRODUCT_ONE).slice(-2).map((p) => JSON.parse(p.body))
    assert.deepEqual(p1, { expectedVersion: '1', material: '청자 유약' })
    assert.deepEqual(p2, { expectedVersion: '2', price: '45000' }, 'the second request uses the version returned by the first')
    await until(async () => (await productOf(secondId)).price === '45000', 'both saved')
    assert.equal((await productOf(secondId)).basicReady, true)
    console.log('PASS B1) debounce: one PATCH for continuous typing; input during a slow save is sent after it with the new version (serialized)')

    // 상한: 이름 201자·가격 13자리는 서버로 보내지 않고 안내한다. 12자리 최대 금액은 문자열 그대로 저장된다.
    const beforeLimit = A('PATCH', PRODUCT_ONE).length
    await page.locator('input[name="name"]').fill('가'.repeat(201))
    await page.getByText(/200자 이하로 입력해 주세요/).first().waitFor()
    await page.locator('input[name="price"]').fill('1000000000000')
    await page.getByText(/999,999,999,999원 이하/).first().waitFor()
    await sleep(900)
    assert.equal(A('PATCH', PRODUCT_ONE).length, beforeLimit, 'over-limit input never reaches the server')
    await page.locator('input[name="name"]').fill('초록 도자기')
    await page.locator('input[name="price"]').fill('999999999999')
    await until(async () => (await productOf(secondId)).price === '999999999999', 'max amount saved')
    assert.equal(typeof (await productOf(secondId)).price, 'string')
    await page.locator('input[name="price"]').fill('45000')
    await until(async () => (await productOf(secondId)).price === '45000', 'price back to 45000')
    r = await H.json('PATCH', '/api/products/' + secondId, { expectedVersion: (await productOf(secondId)).version, name: '나'.repeat(201) })
    assert.deepEqual([r.status, r.body.error.code], [422, 'VALIDATION_FAILED'], 'the server enforces the same limit')
    console.log('PASS B2) 201-char name and 13-digit price stay in the browser with a message; 999999999999 saved as a string; server also rejects 201 chars (422)')

    // null 처리: 값을 지우면 null을 보낸다(생략과 구분). 공백만 있는 값도 비움이다.
    await page.goto(BASE + '/questions/products/' + secondId + '/details/0')
    await page.getByRole('heading', { name: '작품의 크기는 어느 정도인가요?' }).waitFor()
    await page.locator('input').first().fill('지름 3cm')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/details\/1$/)
    await page.getByRole('heading', { name: '어떤 방식으로 만드시나요?' }).waitFor()
    assert.equal((await productOf(secondId)).sizeDescription, '지름 3cm')
    await page.getByRole('button', { name: '이전으로' }).click()
    await page.getByRole('heading', { name: '작품의 크기는 어느 정도인가요?' }).waitFor()
    await page.locator('input').first().fill('   ')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/details\/1$/)
    const nullPatch = JSON.parse(A('PATCH', PRODUCT_ONE).at(-1).body)
    assert.deepEqual(nullPatch, { expectedVersion: (await productOf(secondId)).version === '0' ? '0' : nullPatch.expectedVersion, sizeDescription: null }, 'blank → null (clear), other fields omitted')
    assert.equal((await productOf(secondId)).sizeDescription, null)
    r = await H.json('PATCH', '/api/products/' + secondId, { expectedVersion: (await productOf(secondId)).version })
    assert.deepEqual([r.status, r.body.error.code], [422, 'EMPTY_PATCH'], 'the client never sends an empty patch (server contract)')
    console.log('PASS B3) cleared/blank field is sent as null alone; omitted fields stay; empty patch is rejected by the server')

    // 409: 다른 곳이 먼저 저장하면 입력을 지우지 않고 충돌 안내, 사용자가 고른 뒤 저장한다.
    await openPage('/questions/products/' + secondId, BASIC)
    const latest = await productOf(secondId)
    r = await H.json('PATCH', '/api/products/' + secondId, { expectedVersion: latest.version, material: '다른 곳에서 바꾼 소재' })
    assert.equal(r.status, 200)
    await page.locator('input[name="name"]').fill('내가 고친 이름')
    await page.getByText(/다른 곳에서 먼저 저장했어요/).first().waitFor()
    assert.equal(await page.locator('input[name="name"]').inputValue(), '내가 고친 이름', 'the typed input stays in the field')
    assert.equal((await productOf(secondId)).name, '초록 도자기', 'the stale PATCH did not overwrite')
    const draftKey = 'ax-coaching-platform:server-draft:v1:product:' + secondId
    assert.match(await page.evaluate((key) => sessionStorage.getItem(key), draftKey), /내가 고친 이름/, 'the unsaved input is kept in the server-draft namespace')
    await page.getByRole('button', { name: '지금 입력으로 저장하기' }).click()
    await until(async () => (await productOf(secondId)).name === '내가 고친 이름', 'saved on the latest version after the user chose')
    assert.equal((await productOf(secondId)).material, '다른 곳에서 바꾼 소재', 'the other tab change is kept (only name was sent)')
    console.log('PASS B4) 409: input kept and stored under the server-draft key, nothing overwritten, saved only after the user chose "save mine"')

    // 새로고침 복구: 저장 전 입력은 이 탭의 임시 보관에서 다시 채운다. 브라우저 시연 저장소는 쓰지 않는다.
    await page.locator('input[name="name"]').fill('새로고침 전에 입력')
    await page.reload()
    await page.getByRole('heading', { name: BASIC }).waitFor()
    await page.getByText(/아직 저장하지 않았어요/).first().waitFor()
    assert.equal(await page.locator('input[name="name"]').inputValue(), '새로고침 전에 입력')
    await page.getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => (await productOf(secondId)).name === '새로고침 전에 입력', 'restored input saved')
    console.log('PASS B5) unsaved input survives a reload (restored, labelled unsaved) and saves on request')

    // ============ C) 사진 업로드: 형식·크기·장수·부분 실패·응답 유실·version 충돌(D-IM-02) ============
    const png = await makeImage(page, 'image/png', 320, 240, 10, 'A')
    const jpg = await makeImage(page, 'image/jpeg', 320, 240, 70, 'B')
    const webp = await makeImage(page, 'image/webp', 320, 240, 130, 'C')
    const truncated = png.subarray(0, Math.floor(png.length / 2)) // PNG 머리는 맞지만 디코딩할 수 없는 손상 이미지
    const more = []
    for (let i = 0; i < 10; i++) more.push(await makeImage(page, 'image/png', 200 + i, 200, i * 30, 'M' + i))
    await openPage('/questions/products/' + secondId + '/photos', PHOTOS)
    const uploadsBefore = A('POST', /\/images$/).length
    // 한 번에 6장: 아무것도 올리지 않는다.
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(more.slice(0, 6).map((b, i) => payload('six' + i + '.png', 'image/png', b)))
    await page.getByText(/한 번에 5장까지 고를 수 있어요. 6장을 고르셨어요/).waitFor()
    // 허용하지 않는 형식·빈 파일·5MB 초과는 브라우저에서 먼저 거절한다(서버 판정은 아래 하네스에서 따로 확인).
    const big = Buffer.alloc(5 * 1024 * 1024 + 1, 1)
    await page.getByLabel('제품 사진 파일 선택').setInputFiles([payload('a.gif', 'image/gif', Buffer.from('GIF89a')), payload('b.txt', 'text/plain', Buffer.from('x')), payload('c.png', 'image/png', big)])
    await uploadRows().nth(2).waitFor()
    const texts = await uploadRows().allInnerTexts()
    assert.ok(texts[0].includes('JPG·PNG·WebP만') && texts[1].includes('JPG·PNG·WebP만') && texts[2].includes('5MB보다 커요'), texts.join(' | '))
    assert.equal(A('POST', /\/images$/).length, uploadsBefore, 'rejected selections send nothing')
    assert.equal(await uploadRows().getByRole('button', { name: '다시 올리기' }).count(), 0, 'locally rejected files have no retry')
    for (let i = 0; i < 3; i++) await uploadRows().nth(0).getByRole('button', { name: '닫기' }).click()
    // 서버 계약(하네스): 5MiB 초과 413, GIF 415, 손상 이미지 422.
    let v = (await productOf(secondId)).version
    r = await H.form('POST', '/api/products/' + secondId + '/images', { expectedProductVersion: v }, { name: 'big.png', type: 'image/png', buffer: big }, { 'Idempotency-Key': 'faults-big-0000000000001' })
    assert.deepEqual([r.status, r.body.error.code], [413, 'FILE_TOO_LARGE'])
    r = await H.form('POST', '/api/products/' + secondId + '/images', { expectedProductVersion: v }, { name: 'x.gif', type: 'image/gif', buffer: Buffer.from('GIF89a') }, { 'Idempotency-Key': 'faults-gif-0000000000001' })
    assert.deepEqual([r.status, r.body.error.code], [415, 'UNSUPPORTED_MEDIA_TYPE'])
    // 이미지로 판정되지 않는 바이트는 415, PNG 머리는 맞지만 본문이 잘린 손상 이미지는 422 INVALID_IMAGE다(실서버 판정).
    r = await H.form('POST', '/api/products/' + secondId + '/images', { expectedProductVersion: v }, { name: 'text.png', type: 'image/png', buffer: Buffer.from('not an image at all') }, { 'Idempotency-Key': 'faults-txt-0000000000001' })
    assert.deepEqual([r.status, r.body.error.code], [415, 'UNSUPPORTED_MEDIA_TYPE'])
    r = await H.form('POST', '/api/products/' + secondId + '/images', { expectedProductVersion: v }, { name: 'bad.png', type: 'image/png', buffer: truncated }, { 'Idempotency-Key': 'faults-bad-0000000000001' })
    assert.deepEqual([r.status, r.body.error.code], [422, 'INVALID_IMAGE'])
    assert.equal(storageFiles().length, 3 + 1, 'rejected uploads leave no file (3 from live.cjs + 1 original kept by the replace)')
    console.log('PASS C1) 6 files / GIF / text / >5MB are refused in the browser with no request; server contract: 413 FILE_TOO_LARGE, 415, 422 INVALID_IMAGE leave no stored file')

    // 일부 실패: [정상, 손상된 PNG, 정상]. 성공한 사진은 유지하고 실패한 파일만 안내한다.
    const filesBefore = storageFiles().length
    await page.getByLabel('제품 사진 파일 선택').setInputFiles([payload('good1.png', 'image/png', png), payload('broken.png', 'image/png', truncated), payload('good2.jpg', 'image/jpeg', jpg)])
    await until(async () => (await productOf(secondId)).images.length === 2, 'two good photos saved')
    await page.getByText(/이미지를 읽을 수 없|손상|올바른 이미지/).first().waitFor().catch(() => {})
    await until(() => uploadRows().count().then((n) => n === 3), 'three rows')
    const rowTexts = await uploadRows().allInnerTexts()
    assert.ok(rowTexts[0].includes('서버에 저장했어요.') && rowTexts[1].includes('올리지 못했어요.') && rowTexts[2].includes('서버에 저장했어요.'), rowTexts.join(' | '))
    assert.equal(await uploadRows().nth(1).getByRole('button', { name: '다시 올리기' }).count(), 0, 'a file the server rejected as invalid cannot be retried as-is')
    const mixed = F('POST', /\/images$/).slice(-3)
    assert.deepEqual(mixed.map((m) => m.fields.file.filename), ['good1.png', 'broken.png', 'good2.jpg'])
    assert.equal(mixed[2].fields.expectedProductVersion, String(Number(mixed[0].fields.expectedProductVersion) + 1), 'the version after the first success feeds the third; the failure did not change it')
    assert.equal(storageFiles().length, filesBefore + 2, 'only the two good files were stored')
    assert.equal(new Set(mixed.map((m) => m.key)).size, 3)
    s = await S()
    const secondImages = (await productOf(secondId)).images
    assert.deepEqual(secondImages.map((i) => i.originalFilename), ['good1.png', 'good2.jpg'])
    console.log('PASS C2) [ok, broken, ok]: both good files kept, only the broken one reported (no retry), next request used the latest version, one stored file each')
    for (let i = 0; i < 3; i++) await uploadRows().nth(0).getByRole('button', { name: '닫기' }).click()

    // version 충돌: 다른 곳이 상품을 바꿔 version이 앞서면 업로드는 409로 멈추고, 사용자가 다시 올리면 새 키·최신 version으로 저장된다.
    r = await H.json('PATCH', '/api/products/' + secondId, { expectedVersion: (await productOf(secondId)).version, description: '다른 곳에서 쓴 설명' })
    assert.equal(r.status, 200)
    const stale = F('POST', /\/images$/).length
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(payload('late.webp', 'image/webp', webp))
    await page.getByText(/다른 곳에서 먼저 바뀌어 올리지 않았어요/).waitFor()
    assert.equal((await productOf(secondId)).images.length, 2, 'nothing was stored by the stale upload')
    await uploadRows().getByRole('button', { name: '다시 올리기' }).click()
    await until(async () => (await productOf(secondId)).images.length === 3, 'retry saved')
    const retried = F('POST', /\/images$/).slice(stale)
    assert.equal(retried.length, 2)
    assert.notEqual(retried[0].key, retried[1].key, 'a definite failure retried by the user uses a new key')
    assert.ok(BigInt(retried[1].fields.expectedProductVersion) > BigInt(retried[0].fields.expectedProductVersion), 'and the latest version')
    await uploadRows().getByRole('button', { name: '닫기' }).click()
    console.log('PASS C3) upload against a stale product version → 409, nothing stored, user retry sends a new key and the latest version')

    // 응답 유실: [A, B(응답 유실), C]. B는 서버에 저장됐다. C는 최신 version으로 계속되고, B는 같은 키·같은 version으로 확인해 중복이 없다.
    const lostUpload = await lose('**/api/products/*/images', 'POST', 1, 1)
    const countBefore = (await productOf(secondId)).images.length
    const storedBefore = storageFiles().length
    await page.getByLabel('제품 사진 파일 선택').setInputFiles([payload('u-a.png', 'image/png', more[0]), payload('u-b.png', 'image/png', more[1]), payload('u-c.png', 'image/png', more[2])])
    await page.getByText(/서버가 사진을 받았는지 확인하지 못했어요/).waitFor()
    await until(async () => (await productOf(secondId)).images.length === countBefore + 3, 'A, B (response lost) and C are all on the server')
    await lostUpload.done()
    assert.equal(lostUpload.count(), 1)
    const trio = F('POST', /\/images$/).slice(-3)
    assert.ok(BigInt(trio[2].fields.expectedProductVersion) > BigInt(trio[1].fields.expectedProductVersion), 'C continued with the version that includes B')
    const unknownRow = uploadRows().filter({ hasText: 'u-b.png' })
    await unknownRow.getByRole('button', { name: '같은 요청으로 다시 확인' }).click()
    await unknownRow.getByText('이미 저장된 사진이에요.').waitFor()
    const recheck = F('POST', /\/images$/).slice(-1)[0]
    assert.equal(recheck.key, trio[1].key, 'recheck uses the file\'s own key')
    assert.equal(recheck.fields.expectedProductVersion, trio[1].fields.expectedProductVersion, 'and the same request version')
    assert.deepEqual(recheck.fields.file, trio[1].fields.file, 'and the same file')
    assert.equal((await productOf(secondId)).images.length, countBefore + 3, 'no duplicate after the recheck')
    assert.equal(storageFiles().length, storedBefore + 3, 'three files stored, not four')
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM product_image WHERE product_id = ' + Number(secondId)), [{ n: countBefore + 3 }])
    console.log('PASS C4) response lost on the 2nd of 3 uploads: next file continued with the latest version, recheck with the same key/version/file → replayed, no duplicate row or file')
    for (const name of ['u-a.png', 'u-b.png', 'u-c.png']) await uploadRows().filter({ hasText: name }).getByRole('button', { name: '닫기' }).click()

    // 상품당 10장: 8장에서 4장을 고르면 앞 2장만 저장되고 나머지는 IMAGE_LIMIT_EXCEEDED로 안내된다(재시도 없음).
    await page.getByLabel('제품 사진 파일 선택').setInputFiles([3, 4].map((n) => payload('fill' + n + '.png', 'image/png', more[n])))
    await until(() => uploadRows().filter({ hasText: '서버에 저장했어요.' }).count().then((n) => n === 2), 'two fill uploads finished')
    assert.equal((await productOf(secondId)).images.length, 8, 'eight photos')
    for (let i = 0; i < 2; i++) await uploadRows().nth(0).getByRole('button', { name: '닫기' }).click()
    await page.getByLabel('제품 사진 파일 선택').setInputFiles([6, 7, 8, 9].map((n) => payload('limit' + n + '.png', 'image/png', more[n])))
    await until(async () => (await productOf(secondId)).images.length === 10, 'ten photos')
    await page.getByText(/10장/).first().waitFor()
    await until(() => uploadRows().filter({ hasText: '올리지 못했어요.' }).count().then((n) => n === 2), 'two limit failures')
    assert.ok((await uploadRows().filter({ hasText: '올리지 못했어요.' }).allInnerTexts()).every((t) => !t.includes('다시 올리기')))
    assert.equal(await page.getByLabel('제품 사진 파일 선택').isDisabled(), true, 'the picker is closed at 10 photos')
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM product_image WHERE product_id = ' + Number(secondId)), [{ n: 10 }], 'the cap holds on the server')
    r = await H.form('POST', '/api/products/' + secondId + '/images', { expectedProductVersion: (await productOf(secondId)).version }, { name: 'eleven.png', type: 'image/png', buffer: more[0] }, { 'Idempotency-Key': 'faults-eleven-000000001' })
    assert.deepEqual([r.status, r.body.error.code], [422, 'IMAGE_LIMIT_EXCEEDED'])
    console.log('PASS C5) 8 photos + 4 selected: first two saved, last two IMAGE_LIMIT_EXCEEDED without retry, picker disabled at 10, DB count 10')

    // ============ D) 사진 교체: 실패 보존·충돌·응답 유실·저장 순서(D-IM-04) ============
    const target = (await productOf(secondId)).images[0]
    const targetPath = '/questions/products/' + secondId + '/photos/' + target.productImageId
    const originalsBefore = dbRows('SELECT COUNT(*) AS n FROM product_image_original')[0].n
    const storedNow = storageFiles().length
    const bytesBefore = (await H.binary(target.imageUrl)).base64
    await openPage(targetPath, '올린 사진을 확인해 볼까요?')
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload('garbage.png', 'image/png', truncated))
    await page.getByText('사진 파일을 열 수 없거나 해상도 제한을 넘었어요.').first().waitFor() // 서버 422 INVALID_IMAGE 안내를 그대로 보인다
    assert.equal((await H.binary(target.imageUrl)).base64, bytesBefore, 'a failed replace keeps the previous file')
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM product_image_original')[0].n, originalsBefore, 'and creates no original row')
    assert.equal(storageFiles().length, storedNow, 'and leaves no stray file')
    assert.deepEqual((await productOf(secondId)).images[0].fileReplacedAt, null)
    const stillShown = await page.evaluate(() => { const img = document.querySelector('main img'); return !!img && img.complete && img.naturalWidth > 0 })
    assert.equal(stillShown, true, 'the screen still shows the previous photo')
    // 사진 version 충돌
    r = await H.json('PATCH', '/api/products/' + secondId + '/images/' + target.productImageId, { expectedVersion: (await productOf(secondId)).images[0].version, requestPrompt: '다른 곳에서 쓴 요청' })
    assert.equal(r.status, 200)
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload('conflict.jpg', 'image/jpeg', jpg))
    await page.getByText(/다른 곳에서 먼저 바뀌어 요청하지 않았어요/).waitFor()
    assert.equal((await H.binary(target.imageUrl)).base64, bytesBefore, 'a conflicting replace keeps the previous file')
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM product_image_original')[0].n, originalsBefore)
    console.log('PASS D1) invalid replace and a stale-version replace: previous file, original rows and stored files unchanged; screen keeps the old photo')

    // 응답 유실: 서버는 교체했다. 화면은 재조회로 확인해 성공으로 보여주고 다시 보내지 않는다.
    const putBefore = F('PUT', /\/file$/).length
    const lostReplace = await lose('**/api/products/*/images/*/file', 'PUT')
    const fresh = await makeImage(page, 'image/jpeg', 333, 333, 200, 'LOST')
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload('lost.jpg', 'image/jpeg', fresh))
    await page.getByText('새 사진으로 바꿨어요. 검수를 다시 해 주세요.').waitFor()
    await lostReplace.done()
    assert.equal(F('PUT', /\/file$/).length - putBefore, 1, 'replace is never resent automatically')
    assert.equal((await H.binary(target.imageUrl)).base64, fresh.toString('base64'), 'the server did replace the file')
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM product_image_original')[0].n, originalsBefore + 1, 'one original recorded (no duplicate)')
    await until(() => page.evaluate(() => { const img = document.querySelector('main img'); return !!img && img.complete && img.naturalWidth === 333 }), 'replaced photo shown')
    console.log('PASS D2) replace response lost: confirmed by re-reading the server, shown as success, one PUT only, one original row, new image displayed')

    // 저장 순서: 요청 문구를 입력한 직후 사진을 바꾸면 문구 저장 → 교체 순서이고 교체는 갱신된 사진 version을 쓴다.
    await page.goto(BASE + targetPath + '/request')
    await page.getByLabel('바꾸고 싶은 분위기').fill('교체 직전에 쓴 문구')
    await page.getByRole('button', { name: '이전으로' }).click()
    await page.getByRole('heading', { name: '올린 사진을 확인해 볼까요?' }).waitFor()
    const mark = app.length
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload('ordered.jpg', 'image/jpeg', png.length ? jpg : jpg))
    await page.getByText('새 사진으로 바꿨어요. 검수를 다시 해 주세요.').waitFor()
    const ordered = app.slice(mark).map((e) => e.method + ' ' + e.path.replace(/\d+/g, ':id'))
    const patchAt = ordered.indexOf('PATCH /api/products/:id/images/:id')
    const putAt = ordered.indexOf('PUT /api/products/:id/images/:id/file')
    assert.ok(patchAt >= 0 && patchAt < putAt, 'prompt saved before the replace: ' + ordered.join(' > '))
    const afterPrompt = await productOf(secondId)
    assert.equal(afterPrompt.images[0].requestPrompt, '교체 직전에 쓴 문구')
    assert.equal(afterPrompt.images[0].reviewApprovedAt, null)
    const lastPut = F('PUT', /\/file$/).at(-1)
    const lastPatch = JSON.parse(A('PATCH', IMAGE_ONE).at(-1).body)
    assert.equal(lastPut.fields.expectedVersion, String(BigInt(lastPatch.expectedVersion) + 1n), 'the replace used the version returned by the prompt save')
    console.log('PASS D3) prompt typed right before replacing: PATCH first, then PUT with the updated image version; prompt kept, review reset')

    // ============ E) 메타데이터·검수 확정: 응답 유실·확정 해제·409·PHOTO_REVIEW_INCOMPLETE ============
    const reviewPath = targetPath + '/review'
    r = await H.json('POST', '/api/products/' + secondId + '/images/' + target.productImageId + '/review-approval', { expectedVersion: (await productOf(secondId)).images[0].version })
    assert.deepEqual([r.status, r.body.error.code], [422, 'PHOTO_REVIEW_INCOMPLETE'], 'server refuses a confirm without all five checks')
    await openPage(reviewPath, '원본 사진을 확인해 볼까요?')
    const boxes = page.getByRole('checkbox')
    await boxes.first().waitFor()
    for (let i = 0; i < 5; i++) await boxes.nth(i).check()
    await until(async () => Object.values((await productOf(secondId)).images[0].reviewChecks).every(Boolean), 'five checks saved')
    const lostApprove = await lose('**/api/products/*/images/*/review-approval', 'POST')
    await page.getByRole('button', { name: '검수한 원본 저장' }).click()
    await page.getByText(/검수한 원본을 이 상품에 확정했어요/).first().waitFor()
    await lostApprove.done()
    assert.equal(A('POST', /review-approval$/).filter((e) => e.path.includes('/' + secondId + '/')).length, 1, 'the confirm is not resent after a lost response')
    assert.notEqual((await productOf(secondId)).images[0].reviewApprovedAt, null, 'the server confirmed it')
    assert.equal((await productOf(secondId)).primaryImageId, target.productImageId)
    // 체크를 하나 풀면 서버가 확정을 해제한다. 화면은 서버 저장 뒤의 상태를 보인다.
    await boxes.nth(2).uncheck()
    await until(async () => (await productOf(secondId)).images[0].reviewApprovedAt === null, 'confirm released by the server')
    assert.equal((await productOf(secondId)).images[0].reviewChecks.color, false)
    await page.getByText(/검수한 원본을 이 상품에 확정했어요/).first().waitFor({ state: 'detached' }).catch(() => {})
    // 요청안 선택은 검수 체크 전체와 확정을 서버가 되돌린다.
    await page.goto(BASE + targetPath + '/request')
    await page.getByRole('button', { name: 'AI 합성 요청안 3개 보기' }).click()
    await page.getByText('아래는 이미지가 아닌 합성 요청안이에요.').waitFor()
    await page.getByRole('button', { name: /요청안 1/ }).click()
    await page.getByText('요청안 1을 골랐어요.').waitFor()
    assert.deepEqual((await productOf(secondId)).images[0].reviewChecks, { shape: false, pattern: false, color: false, detail: false, lighting: false })
    await page.getByRole('button', { name: '원본 검수로' }).click()
    await boxes.first().waitFor()
    assert.equal(await boxes.nth(0).isChecked(), false, 'the screen shows the server-reset checks')
    // 사진 version 충돌: 입력은 지우지 않고, 사용자가 고른 뒤 저장한다.
    r = await H.json('PATCH', '/api/products/' + secondId + '/images/' + target.productImageId, { expectedVersion: (await productOf(secondId)).images[0].version, requestPrompt: '다른 탭 문구' })
    assert.equal(r.status, 200)
    await boxes.nth(0).check()
    await page.getByText(/다른 곳에서 먼저 저장했어요/).first().waitFor()
    assert.equal(await boxes.nth(0).isChecked(), true, 'the checked box stays')
    await page.getByRole('button', { name: '지금 입력으로 저장하기' }).click()
    await until(async () => (await productOf(secondId)).images[0].reviewChecks.shape === true, 'saved after the user chose')
    assert.equal((await productOf(secondId)).images[0].requestPrompt, '다른 탭 문구', 'the other tab prompt is kept (only the check was sent)')
    console.log('PASS E) review confirm: server rejects incomplete (422), lost confirm response → confirmed via re-read without resend; uncheck releases it; selecting a request resets checks; image 409 keeps the input')

    // ============ F) 정리 재확인: 같은 파일 이름으로 사진 교체(상품 1) ============
    await openPage('/questions/products/' + firstId + '/photos', PHOTOS)
    const primary = (await productOf(firstId)).images[0]
    s = await S()
    assert.deepEqual([s.status.complete, s.checkpoints[3].status], [true, 'ACCEPTED'])
    await page.goto(BASE + '/questions/products/' + firstId + '/photos/' + primary.productImageId)
    await page.getByRole('heading', { name: '올린 사진을 확인해 볼까요?' }).waitFor()
    const replaced = await makeImage(page, 'image/png', 410, 410, 330, 'SAMENAME')
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload(primary.originalFilename, 'image/png', replaced))
    await page.getByText('새 사진으로 바꿨어요. 검수를 다시 해 주세요.').waitFor()
    s = await S()
    assert.equal((await productOf(firstId)).images[0].originalFilename, primary.originalFilename, 'same file name')
    assert.equal(s.checkpoints[3].status, 'NEEDS_RECHECK', 'the server detects the changed file even with the same name')
    assert.equal(s.status.complete, false, 'complete is derived: the PRODUCTS checkpoint must be confirmed again')
    // 루트는 저장된 마지막 문답 위치(지금 사진 화면)를 이어서 연다(①의 재개 규칙). 관리 주소는 처음 막힌 단계(상품 정리 확인)로 돌려보낸다.
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/questions/products/' + firstId + '/photos/' + primary.productImageId)
    await page.goto(BASE + '/work')
    await page.waitForURL(/\/questions\/checkpoint\/products$/)
    await page.getByRole('heading', { name: '첫 상품을 이렇게 소개할 수 있겠네요.' }).waitFor()
    s = await S()
    assert.equal(s.checkpoints[3].status, 'READY')
    await page.getByRole('button', { name: '디자인으로' }).click()
    await page.waitForURL(/\/questions\/design/)
    s = await S()
    assert.deepEqual([s.checkpoints[3].status, s.status.complete], ['ACCEPTED', true])
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/work')
    console.log('PASS F) same-name photo replace → server NEEDS_RECHECK / complete=false → "/" resumes the last question position, /work goes to the PRODUCTS checkpoint → rebuilt and confirmed → complete=true → /work')

    // ============ G) 반응형: 768·390·320px에서 사진 선택·검수 ============
    r = await H.json('PATCH', '/api/products/' + thirdId, { expectedVersion: (await productOf(thirdId)).version, name: '반응형 검증 상품', material: '검증 소재', price: '10000' })
    assert.equal(r.status, 200)
    for (const [width, height] of [[768, 1024], [390, 844], [320, 640]]) {
      await page.setViewportSize({ width, height })
      await openPage('/questions/products/' + thirdId + '/photos', PHOTOS)
      const before = (await productOf(thirdId)).images.length
      await page.getByLabel('제품 사진 파일 선택').setInputFiles(payload('r' + width + '.png', 'image/png', more[(width % 7)]))
      await until(async () => (await productOf(thirdId)).images.length === before + 1, 'upload at ' + width)
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
      assert.ok(overflow <= 0, width + 'px: horizontal overflow ' + overflow)
      const image = (await productOf(thirdId)).images.at(-1)
      await page.goto(BASE + '/questions/products/' + thirdId + '/photos/' + image.productImageId + '/review')
      await page.getByRole('checkbox').first().waitFor()
      for (let i = 0; i < 5; i++) {
        const box = page.getByRole('checkbox').nth(i)
        await box.scrollIntoViewIfNeeded()
        const rect = await box.boundingBox()
        assert.ok(rect && rect.x >= 0 && rect.x + rect.width <= width && rect.height >= 20, width + 'px: checkbox ' + i + ' fits the viewport')
        await box.check()
      }
      await until(async () => Object.values((await productOf(thirdId)).images.at(-1).reviewChecks).every(Boolean), 'checks saved at ' + width)
      await page.getByRole('button', { name: '검수한 원본 저장' }).click()
      await until(async () => (await productOf(thirdId)).images.at(-1).reviewApprovedAt !== null, 'confirmed at ' + width)
      const overflow2 = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
      assert.ok(overflow2 <= 0, width + 'px review: horizontal overflow ' + overflow2)
    }
    await page.setViewportSize({ width: 1440, height: 900 })
    console.log('PASS G) 768 / 390 / 320px: photo upload and 5-check review + confirm work with no horizontal overflow')

    // ============ H) 불변 조건 ============
    assert.deepEqual(errors, [], 'no page errors')
    assert.deepEqual(touches, [], 'the app never touches the browser demo storages')
    assert.deepEqual(await storageSnapshot(page), stored, 'existing browser onboarding/photo/work data unchanged')
    const paths = [...new Set(app.map((e) => e.method + ' ' + e.path.replace(/\d+/g, ':id')))]
    // ⑥부터 F절의 /work 진입은 제작 목록(D-WK-01)을 읽는다(live.cjs 7)과 같은 예외). 그 밖의 제작·결과물 호출과 상품 단건 조회는 없어야 한다.
    assert.ok(!paths.some((p) => p !== 'GET /api/work-projects' && /work-projects|\/results|GET \/api\/products$|GET \/api\/products\/:id$/.test(p)), 'no un-connected API calls: ' + paths.join(', '))
    console.log('PASS H) no page errors; browser demo storages unchanged; no un-connected API calls')
  } catch (error) {
    console.log('FAILURE ' + String(error.stack || error.message).split('\n').slice(0, 30).join('\n'))
    if (page) console.log('DEBUG url=' + pathOf(page) + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
