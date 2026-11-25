// ⑤ 실서버 검증 1: 빈 서버에서 화면 조작만으로 온보딩을 끝까지(소개 → 작가 → 이야기 → 브랜드 → 상품·사진 → 디자인 → 완료 → 관리).
// 브라우저 → Vite 프록시 → Spring Boot(서버 mock AI 제공자) → 격리 MySQL(ax_coaching_isolated_test) + 검증 전용 사진 폴더(STORAGE). 실제 외부 AI는 호출하지 않는다.
// 서버: DB_URL·DB_USERNAME·DB_PASSWORD는 TEST_DB_* 값, PRODUCT_IMAGE_STORAGE_ROOT는 STORAGE와 같은 전용 폴더, --ai.provider=mock --ai.mock-delay=PT2S --ai.rate-limit=200
// 초기 상태(빈 프로필·상품 없음)가 아니면 아무것도 쓰지 않고 멈춘다.
// PW_CORE=<playwright-core> STORAGE=<사진 폴더> BASE=http://127.0.0.1:5187 node live.cjs --isolated
const { BASE, launch, open, assert, until, pathOf, makeImage, payload, harness, recordApp, recordForms, formCalls, calls, dbRows, storageFiles } = require('./common.cjs')
const { seed, storageSnapshot } = require('../management-layout/lib.cjs')

const IMAGE_PATH = new RegExp('/images/[0-9]+$')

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
    const H = harness(page)
    const touches = []
    const A = (method, pattern) => calls(app, method, pattern)
    const F = (method, pattern) => formCalls(forms, method, pattern)

    await page.goto(BASE + '/depth-symbol.svg')
    const s0 = await H.state()
    assert.ok(s0.profile.version === '0' && s0.profile.creatorName === null && s0.products.length === 0 && s0.checkpoints.every((c) => c.status === 'NOT_BUILT'),
      'refusing to run: server is not a freshly initialized isolated schema')
    assert.equal(storageFiles().length, 0, 'refusing to run: the verification photo folder is not empty')
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM product_image'), [{ n: 0 }])

    // 기존 브라우저 자료(문답 localStorage·사진 IndexedDB·제작 IndexedDB)는 건드리지 않는다: 먼저 시연용 자료를 심고 끝에서 그대로인지 본다.
    await seed(page, { photo: true, drafts: [{ title: '시연 초안' }] })
    const before = await storageSnapshot(page)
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

    // ============ 1) 소개 → 작가 → 이야기 → 브랜드(④까지 연결된 화면) ============
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/questions/welcome')
    await page.getByRole('link', { name: '작가님 이야기 시작하기' }).click()
    await page.waitForURL(/\/questions\/about/)
    await page.locator('input[name="artistName"]').fill('실서버 작가')
    await page.locator('input[name="workField"]').fill('칠보 공예')
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await page.waitForURL(/step=1/)
    // React Router는 URL을 먼저 바꾸고 새 화면을 transition으로 그린다. 앞 화면 버튼을 두 번 누르지 않도록 새 단계가 그려진 뒤 다음을 누른다.
    for (let step = 1; step <= 6; step++) {
      const title = await page.locator('main h1').first().innerText()
      await page.getByRole('button', { name: '이건 나중에 적을게요' }).click()
      if (step < 6) await page.getByRole('heading', { level: 1, name: title, exact: true }).waitFor({ state: 'detached' })
    }
    await page.waitForURL(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: '처음 이야기로' }).click()
    await page.waitForURL(/\/questions\/start/)
    const answers = ['처음 배운 날의 기억이 남아 있어요', '좋은 재료만 쓰고 끝까지 다듬어요', '선물을 고르는 분들이 많이 찾아요']
    for (let q = 0; q < 3; q++) {
      await page.waitForURL(new RegExp('/questions/start\\?q=' + q + '$'))
      await page.locator('main textarea').first().fill(answers[q])
      await page.getByRole('button', { name: '다음으로' }).click()
      await page.waitForURL(new RegExp('q=' + q + '&pane=detail'))
      await page.getByRole('button', { name: '내용 정리하기' }).click()
      await page.waitForURL(new RegExp('q=' + q + '&pane=summary'))
      await page.getByRole('button', { name: '다음 이야기로' }).click()
    }
    await page.waitForURL(/\/questions\/start\?q=3$/)
    await page.getByRole('button', { name: '차분하고 정돈된' }).click()
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/q=3&pane=detail/)
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await page.waitForURL(/q=3&pane=summary/)
    await page.getByRole('button', { name: '다음 이야기로' }).click()
    await page.waitForURL(/\/questions\/start\?q=4$/)
    await page.locator('#story-goal').fill('12')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/q=4&pane=detail/)
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await page.waitForURL(/q=4&pane=summary/)
    await page.getByRole('button', { name: '브랜드 방향 보기' }).click()
    await page.waitForURL(BASE + '/questions/start?view=choose', { timeout: 60000 })
    await page.getByRole('button', { name: /^방향 1,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/start')
    await page.getByRole('button', { name: '브랜드 정리로' }).click()
    await page.waitForURL(/\/questions\/brand\?intro=0/)
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '브랜드 정리 시작하기' }).click()
    for (let i = 0; i < 7; i++) {
      await page.waitForURL(new RegExp('/questions/brand\\?item=' + i + '(&view=choose)?$'), { timeout: 60000 })
      if (!page.url().includes('view=choose')) await page.waitForURL(new RegExp('item=' + i + '&view=choose'), { timeout: 60000 })
      await page.getByRole('button', { name: /^방향 1,/ }).click()
      await page.waitForURL(new RegExp('item=' + i + '&view=review'))
      await page.getByRole('button', { name: i === 6 ? '브랜드 저장하고 상품으로' : '확정하고 다음 이야기' }).click()
      if (i < 6) await page.waitForURL(new RegExp('/questions/brand\\?item=' + (i + 1)))
    }
    await page.waitForURL(BASE + '/questions/checkpoint/brand')
    await page.getByRole('heading', { name: '작가님의 브랜드를 정리하면 다음과 같아요.' }).waitFor()
    await page.getByRole('button', { name: '상품 이야기로' }).click()
    await page.waitForURL(BASE + '/questions/products')
    let s = await H.state()
    assert.deepEqual(s.status.stages.map((x) => x.checkpointStatus), ['ACCEPTED', 'ACCEPTED', 'ACCEPTED', 'NOT_BUILT', 'NOT_BUILT'])
    assert.equal(A('POST', /\/api\/products/).length, 0, 'no product API before the products stage')
    console.log('PASS 1) empty server → about → story → direction → brand 7 items (screens) → products stage')

    // ============ 2) 상품 만들기(D-PD-02)·기본 정보·상세(D-PD-04) ============
    await page.getByRole('button', { name: '새 상품 준비하기' }).click()
    await page.waitForURL(/\/questions\/products\/\d+$/)
    s = await H.state()
    assert.equal(s.products.length, 1)
    const productId = s.products[0].productId
    assert.equal(pathOf(page), '/questions/products/' + productId, 'product ID comes from the server response')
    const created = A('POST', /^\/api\/products$/)
    assert.equal(created.length, 1, 'one create request')
    assert.match(created[0].key, /^[0-9a-f-]{36}$/, 'creation uses an Idempotency-Key')
    assert.deepEqual(JSON.parse(created[0].body), { name: null, material: null }, 'prefill only from what the author wrote (nothing)')
    assert.deepEqual([s.products[0].version, s.products[0].basicReady, s.products[0].images.length], ['0', false, 0])
    // 필수 입력 없이 다음으로 가면 서버를 부르지 않고 막힌다.
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByText('상품명을 입력해 주세요.').waitFor()
    assert.equal(A('PATCH', /^\/api\/products\//).length, 0, 'required-field errors do not call the server')
    await page.locator('input[name="name"]').fill('실서버 칠보 브로치')
    await page.locator('input[name="material"]').fill('구리와 유약')
    await page.locator('input[name="price"]').fill('120000')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(BASE + '/questions/products/' + productId + '/details/0')
    let patches = A('PATCH', /^\/api\/products\/\d+$/)
    assert.equal(patches.length, 1, 'the three fields go out in one PATCH before moving on')
    assert.deepEqual(JSON.parse(patches[0].body), { expectedVersion: '0', name: '실서버 칠보 브로치', material: '구리와 유약', price: '120000' }, 'strings for ID·version·price')
    s = await H.state()
    assert.deepEqual([s.products[0].name, s.products[0].price, s.products[0].version, s.products[0].basicReady], ['실서버 칠보 브로치', '120000', '1', true])
    assert.equal(s.primaryProductId, productId)
    await page.getByRole('heading', { name: '작품의 크기는 어느 정도인가요?' }).waitFor()
    await page.locator('input').first().fill('지름 4cm')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/details\/1$/)
    await page.getByRole('heading', { name: '어떤 방식으로 만드시나요?' }).waitFor()
    await page.getByRole('button', { name: '이건 나중에 적을게요' }).click()
    await page.waitForURL(/details\/2$/)
    await page.getByRole('heading', { name: '작품을 한마디로 소개한다면요?' }).waitFor()
    await page.locator('textarea').fill('손바닥 위에 놓이는 작은 브로치예요.')
    await page.getByRole('button', { name: '제품 사진으로' }).click()
    await page.waitForURL(BASE + '/questions/products/' + productId + '/photos')
    patches = A('PATCH', /^\/api\/products\/\d+$/)
    if (patches.length !== 3) console.log('DEBUG patches=' + JSON.stringify(patches.map((p) => p.body)) + ' serverDescription=' + JSON.stringify((await H.state()).products[0].description) + ' url=' + pathOf(page))
    assert.deepEqual(patches.slice(1).map((p) => JSON.parse(p.body)), [{ expectedVersion: '1', sizeDescription: '지름 4cm' }, { expectedVersion: '2', description: '손바닥 위에 놓이는 작은 브로치예요.' }],
      'only the changed field is sent, with the version from the previous response')
    s = await H.state()
    assert.deepEqual([s.products[0].sizeDescription, s.products[0].productionMethod, s.products[0].version], ['지름 4cm', null, '3'])
    console.log('PASS 2) create (server ID, Idempotency-Key) → basic info PATCH (strings) → details only-changed PATCH, skip sends nothing')

    // ============ 3) 사진 0장으로 정리를 만들어 보고, 사진 업로드 뒤 다시 확인(D-IM-02·03) ============
    await page.getByRole('button', { name: '디자인으로 이어가기' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/products')
    await page.getByRole('heading', { name: '첫 상품을 이렇게 소개할 수 있겠네요.' }).waitFor()
    s = await H.state()
    assert.equal(s.checkpoints[3].status, 'READY', 'zero photos: the PRODUCTS checkpoint can be built (photos are optional)')
    assert.equal(s.checkpoints[3].acceptedAt, null, 'not accepted automatically')
    const zeroHash = s.checkpoints[3].inputHash
    await page.getByRole('button', { name: '상품 다시 보기' }).click()
    await page.waitForURL(BASE + '/questions/products/' + productId + '/photos')

    const png = await makeImage(page, 'image/png', 640, 480, 20, 'PNG-ONE')
    const jpeg = await makeImage(page, 'image/jpeg', 800, 600, 120, 'JPEG-TWO')
    const webp = await makeImage(page, 'image/webp', 600, 600, 240, 'WEBP-THREE')
    await page.getByLabel('제품 사진 파일 선택').setInputFiles([payload('front.png', 'image/png', png), payload('top.jpg', 'image/jpeg', jpeg), payload('side.webp', 'image/webp', webp)])
    await until(async () => (await H.state()).products[0].images.length === 3, 'three photos saved on the server')
    s = await H.state()
    const images = s.products[0].images
    const uploads = F('POST', /\/images$/)
    assert.equal(uploads.length, 3, 'one request per file')
    assert.equal(A('POST', /\/images$/).length, 3)
    assert.equal(new Set(uploads.map((u) => u.key)).size, 3, 'a new Idempotency-Key per file')
    assert.deepEqual(uploads.map((u) => u.fields.expectedProductVersion), ['3', '4', '5'], 'each response version feeds the next request (sequential)')
    assert.ok(uploads.every((u) => !u.contentTypeSet && u.fields.file.filename && !('cutCode' in u.fields)), 'no Content-Type set by the client (browser adds the boundary); file part; cutCode left to the server')
    assert.ok(A('POST', /\/images$/).every((u) => /^multipart\/form-data; boundary=/.test(u.type)), 'the browser-set multipart header carries a boundary')
    assert.deepEqual(uploads.map((u) => u.fields.file.filename), ['front.png', 'top.jpg', 'side.webp'])
    assert.deepEqual(images.map((i) => [i.originalFilename, i.contentType, i.cutCode, i.sortOrder]), [['front.png', 'image/png', 'FRONT', 0], ['top.jpg', 'image/jpeg', 'TOP', 1], ['side.webp', 'image/webp', 'SIDE', 2]])
    assert.deepEqual([s.products[0].version, s.products[0].primaryImageId], ['6', images[0].productImageId])
    assert.equal(storageFiles().length, 3, 'three files in the verification photo folder')
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM product_image'), [{ n: 3 }])
    // 서버 사진이 화면에 실제로 보인다(바이너리 응답 → object URL). 이 브라우저의 사진 저장소(IndexedDB)는 열지 않는다.
    await until(() => page.evaluate(() => [...document.querySelectorAll('ul[aria-label="올린 제품 사진"] img')].filter((img) => img.complete && img.naturalWidth > 0).length === 3), 'three thumbnails decoded')
    assert.ok(A('GET', /\/images\/\d+\/file$/).length >= 3)
    const file1 = await H.binary(images[0].imageUrl)
    assert.deepEqual([file1.status, file1.type], [200, 'image/png'])
    assert.equal(file1.base64, png.toString('base64'), 'the stored file is byte-identical to the upload')
    assert.match(file1.cache, /private/)
    assert.ok(file1.etag)
    console.log('PASS 3) 0 photos: PRODUCTS checkpoint buildable → 3 photos (PNG/JPEG/WebP) sequential multipart upload with versions 3→4→5, keys differ, bytes identical, thumbnails shown from binary')

    // 사진을 올린 뒤에는 앞서 만든 정리가 오래된 정리가 된다(서버 판정).
    assert.equal((await H.state()).checkpoints[3].status, 'STALE', 'server marks the zero-photo checkpoint stale')

    // ============ 4) 사진 교체(D-IM-04) ============
    await page.locator('ul[aria-label="올린 제품 사진"] button').first().click()
    await page.waitForURL(BASE + '/questions/products/' + productId + '/photos/' + images[0].productImageId)
    await until(() => page.evaluate(() => { const img = document.querySelector('main img'); return !!img && img.complete && img.naturalWidth === 640 }), 'original 640px photo')
    const replacement = await makeImage(page, 'image/jpeg', 500, 500, 300, 'REPLACED')
    const filesBefore = storageFiles()
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles(payload('front.png', 'image/jpeg', replacement)) // 같은 파일 이름으로 바꾼다
    await page.getByText('새 사진으로 바꿨어요. 검수를 다시 해 주세요.').waitFor()
    const put = F('PUT', /\/images\/\d+\/file$/)
    assert.equal(put.length, 1)
    assert.equal(A('PUT', /\/images\/\d+\/file$/).length, 1)
    assert.equal(put[0].key, null, 'replace takes no Idempotency-Key')
    s = await H.state()
    assert.deepEqual([put[0].fields.expectedVersion, put[0].fields.expectedProductVersion], [images[0].version, '6'], 'both versions come from the server')
    assert.equal(s.products[0].version, '7')
    assert.notEqual(s.products[0].images[0].fileReplacedAt, null)
    assert.equal(s.products[0].images[0].originalFilename, 'front.png', 'same file name as before')
    // 바뀐 이미지가 같은 URL에서도 새 내용으로 보인다.
    await until(() => page.evaluate(() => { const img = document.querySelector('main img'); return !!img && img.complete && img.naturalWidth === 500 }), 'replaced 500px photo shown from the same URL')
    const file2 = await H.binary(images[0].imageUrl)
    assert.equal(file2.type, 'image/jpeg')
    assert.equal(file2.base64, replacement.toString('base64'))
    assert.notEqual(file2.etag, file1.etag, 'the replaced photo has a new ETag')
    assert.equal(storageFiles().length, filesBefore.length + 1, 'the previous file is kept as the original; a new file was added')
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM product_image_original'), [{ n: 1 }])
    assert.equal((await H.state()).checkpoints[3].status, 'STALE')
    console.log('PASS 4) replace with the same file name: both versions sent, image shown from the same URL changed, previous file kept as original, ETag changed')

    // ============ 5) 메타데이터·요청 기록·요청안·검수 확정(D-IM-05~08) ============
    await page.getByRole('button', { name: '사진 작업으로' }).click()
    await page.waitForURL(/\/photos\/\d+\/request$/)
    const imageId = images[0].productImageId
    const versionBeforePrompt = (await H.state()).products[0].images[0].version
    await page.getByLabel('바꾸고 싶은 분위기').fill('밝은 배경에 자연스러운 그림자')
    await until(async () => A('PATCH', IMAGE_PATH).length === 1, 'debounced prompt PATCH')
    assert.deepEqual(JSON.parse(A('PATCH', IMAGE_PATH)[0].body), { expectedVersion: versionBeforePrompt, requestPrompt: '밝은 배경에 자연스러운 그림자' }, 'only the prompt, with the image version')
    await until(async () => (await H.state()).products[0].images[0].requestPrompt === '밝은 배경에 자연스러운 그림자', 'prompt committed on the server')
    s = await H.state()
    await page.getByRole('button', { name: '배경 분리 요청' }).click()
    await page.getByText('배경 분리 요청을 기록했어요.').waitFor()
    s = await H.state()
    assert.notEqual(s.products[0].images[0].cutoutRequestedAt, null)
    assert.match(s.products[0].images[0].cutoutNote, /결과 이미지는 없어요/)
    await page.getByText(s.products[0].images[0].cutoutNote).first().waitFor()
    await page.getByRole('button', { name: 'AI 합성 요청안 3개 보기' }).click()
    await page.getByText('아래는 이미지가 아닌 합성 요청안이에요.').waitFor()
    s = await H.state()
    assert.equal(s.products[0].images[0].compositionRequests.length, 3)
    assert.equal(s.products[0].images[0].selectedRequestNo, null)
    for (const request of s.products[0].images[0].compositionRequests) await page.getByText(request.title, { exact: true }).first().waitFor()
    await page.getByRole('button', { name: /요청안 2/ }).click()
    await page.getByText('요청안 2을 골랐어요.').waitFor()
    s = await H.state()
    assert.equal(s.products[0].images[0].selectedRequestNo, 1)
    assert.ok(A('PATCH', IMAGE_PATH).at(-1).body.includes('"selectedRequestNo":1'))
    await page.getByRole('button', { name: '원본 검수로' }).click()
    await page.waitForURL(/\/review$/)
    const checkboxes = page.getByRole('checkbox')
    await checkboxes.first().waitFor()
    assert.equal(await checkboxes.count(), 5)
    await page.getByRole('button', { name: '검수한 원본 저장' }).click()
    await page.getByText('형태·문양·고유 색상·디테일·빛을 원본과 비교해 확인해 주세요.').waitFor()
    assert.equal(A('POST', /review-approval$/).length, 0, 'incomplete review never reaches the server')
    for (let i = 0; i < 5; i++) await checkboxes.nth(i).check()
    await page.getByRole('button', { name: '검수한 원본 저장' }).click()
    await page.getByText(/검수한 원본을 이 상품에 확정했어요/).first().waitFor()
    s = await H.state()
    const reviewed = s.products[0].images[0]
    assert.deepEqual(reviewed.reviewChecks, { shape: true, pattern: true, color: true, detail: true, lighting: true })
    assert.notEqual(reviewed.reviewApprovedAt, null)
    const order = app.map((e) => e.method + ' ' + e.path.replace(/\d+/g, ':id'))
    assert.ok(order.lastIndexOf('PATCH /api/products/:id/images/:id') < order.lastIndexOf('POST /api/products/:id/images/:id/review-approval'), 'checks are saved before the confirm')
    assert.equal(s.products[0].primaryImageId, imageId, 'the confirmed photo is the representative photo')
    const checkPatches = A('PATCH', IMAGE_PATH).map((p) => JSON.parse(p.body)).filter((b) => b.reviewChecks)
    assert.ok(checkPatches.length >= 1 && checkPatches.every((b) => Object.keys(b).sort().join() === 'expectedVersion,reviewChecks'), 'review checks are sent alone with their own field names')
    console.log('PASS 5) prompt/cutout/compose/select/review: only changed fields, server note and requests shown, confirm after saved checks, representative photo from the server')

    // ============ 6) 상품 정리 확인 → 디자인 5항목 → 완료 → 관리 ============
    await page.getByRole('button', { name: '다른 컷 준비' }).click()
    await page.waitForURL(BASE + '/questions/products/' + productId + '/photos')
    await page.getByRole('button', { name: '디자인으로 이어가기' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/products')
    await page.getByRole('heading', { name: '첫 상품을 이렇게 소개할 수 있겠네요.' }).waitFor()
    s = await H.state()
    assert.equal(s.checkpoints[3].status, 'READY')
    assert.notEqual(s.checkpoints[3].inputHash, zeroHash, 'photo changes changed the input; the checkpoint was rebuilt')
    for (const section of s.checkpoints[3].sections) await page.getByText(section.heading, { exact: true }).first().waitFor()
    await page.getByRole('button', { name: '디자인으로' }).click()
    await page.waitForURL(/\/questions\/design\?item=0/)
    s = await H.state()
    assert.equal(s.checkpoints[3].status, 'ACCEPTED')
    for (let i = 0; i < 5; i++) {
      await page.waitForURL(new RegExp('/questions/design\\?item=' + i + '&view=choose'), { timeout: 60000 })
      await page.getByRole('button', { name: /^방향 1,/ }).click()
      await page.waitForURL(new RegExp('item=' + i + '&view=review'))
      await page.getByRole('button', { name: i === 4 ? '브랜드 준비 마치기' : '확정하고 다음 항목' }).click()
      if (i < 4) await page.waitForURL(new RegExp('/questions/design\\?item=' + (i + 1)))
    }
    await page.waitForURL(BASE + '/questions/checkpoint/design')
    await page.getByRole('heading', { name: '작가님의 브랜드 기준이 모였어요.' }).waitFor()
    await page.getByRole('button', { name: '완료 화면으로' }).click()
    await page.waitForURL(BASE + '/questions/complete')
    s = await H.state()
    assert.equal(s.status.complete, true, 'server says complete after the screens were operated')
    await page.getByText('1개 상품 · 제품 사진 3장 등록됨').waitFor()
    await page.getByRole('button', { name: '관리 화면으로 이동' }).click()
    await page.waitForURL(BASE + '/work')
    console.log('PASS 6) PRODUCTS rebuilt after photo changes → accepted → design 5 items → server complete=true → management /work')

    // 관리 화면: 대표 상품·사진이 서버 사진으로 보인다.
    await page.goto(BASE + '/assets/products')
    await until(() => page.evaluate(() => [...document.querySelectorAll('main img')].some((img) => img.complete && img.naturalWidth === 500)), 'management product photo (server replaced file)')
    await page.getByRole('heading', { name: '실서버 칠보 브로치' }).waitFor()
    await page.goto(BASE + '/workshop')
    await until(() => page.evaluate(() => [...document.querySelectorAll('main img')].some((img) => img.complete && img.naturalWidth === 500)), 'workshop board representative photo')
    // 새로고침·뒤로 가기: 서버 상태 그대로.
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/work')
    await page.goto(BASE + '/questions/products/' + productId + '/photos')
    await page.reload()
    await page.waitForURL(BASE + '/questions/products/' + productId + '/photos')
    await page.getByText('원본 검수 완료').first().waitFor()
    await page.goBack()
    console.log('PASS 6) management pages show the server representative photo; reload/back keep the server state')

    // ============ 7) 불변 조건 ============
    assert.deepEqual(errors, [], 'no page errors')
    assert.deepEqual(touches, [], 'the app never touches the browser demo storages')
    const after = await storageSnapshot(page)
    assert.deepEqual(after, before, 'existing browser onboarding/photo/work data unchanged')
    const paths = [...new Set(app.map((e) => e.method + ' ' + e.path.replace(/\d+/g, ':id')))]
    assert.ok(!paths.some((p) => p !== 'GET /api/work-projects' && /work-projects|\/results|GET \/api\/products$|GET \/api\/products\/:id$/.test(p)), 'no un-connected API calls: ' + paths.join(', '))
    console.log('PASS 7) no page errors; browser demo storages untouched (photo assets ' + Object.keys(before.photos ?? {}).length + ', work drafts, onboarding v2 identical); API calls limited to connected endpoints')
    if (process.argv.includes('--with-work')) {
      await require('../server-work/flow.cjs').workFlow(page)
      assert.deepEqual(await storageSnapshot(page), before)
      assert.ok(!app.some(e => !/^\/api\/(onboarding|creator-profile|products|ai-jobs|work-projects|results)(\/|$)/.test(e.path)), 'A부 범위 밖 호출')
    }
    console.log('API paths used: ' + paths.filter((p) => /products|images/.test(p)).join(' | '))
  } catch (error) {
    console.log('FAILURE ' + String(error.stack || error.message).split('\n').slice(0, 40).join('\n'))
    if (page) console.log('DEBUG url=' + pathOf(page) + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
