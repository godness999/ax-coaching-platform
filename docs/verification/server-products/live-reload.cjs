// ⑤ 실서버 검증 3: 결과 불명 사진 업로드 뒤 새로고침. live.cjs(·live-faults.cjs)가 끝난 같은 격리 서버·DB에서 이어서 실행한다(온보딩 완료 상태 필요).
// 서버는 사진을 저장했지만 브라우저만 응답을 잃은 뒤(route.fetch → abort) 새로고침하면:
//  - D-ON-01로 다시 읽은 서버 사진이 보이고, 결과 불명 기록(파일 없음)이 서버 목록부터 확인하라고 안내하며, 자동으로 다시 올리지 않는다.
//  - 같은 파일을 다시 고르면 처음 요청의 키·version으로 보내 서버가 기존 사진을 돌려준다(중복 없음).
//  - 이름·크기·수정 시각이 같지만 내용이 다른 파일이면 서버가 키 재사용을 409로 거절하고(중복 없음), 사용자가 다시 올릴 때만 새 키로 새 사진이 된다.
// 파일은 디스크의 실제 파일로 골라 수정 시각이 고정되게 한다(브라우저가 같은 파일을 다시 고를 때와 같음).
// PW_CORE=<playwright-core> STORAGE=<사진 폴더> BASE=http://127.0.0.1:5187 node live-reload.cjs --isolated
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { BASE, launch, open, assert, until, pathOf, makeImage, harness, recordApp, recordForms, formCalls, calls, dbRows, storageFiles } = require('./common.cjs')
const { seed, storageSnapshot } = require('../management-layout/lib.cjs')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  if (!process.env.STORAGE) throw new Error('STORAGE(검증 전용 사진 폴더)를 지정하세요.')
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'depth-reload-'))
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
    const F = (method, pattern) => formCalls(forms, method, pattern)
    const S = async () => H.state()

    await page.goto(BASE + '/depth-symbol.svg')
    assert.equal((await S()).status.complete, true, 'precondition: live.cjs finished (onboarding complete)')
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

    // 이 검증 전용 상품(화면 밖 준비: 이미 검증한 생성 흐름을 반복하지 않는다)
    let r = await H.json('POST', '/api/products', { name: '새로고침 검증 상품', material: '검증 소재', price: '15000' }, { 'Idempotency-Key': 'reload-product-' + Date.now() })
    assert.ok([200, 201].includes(r.status))
    const productId = r.body.data.productId
    const productOf = async () => (await S()).products.find((p) => p.productId === productId)
    const rows = () => dbRows('SELECT COUNT(*) AS n FROM product_image WHERE product_id = ' + Number(productId))[0].n
    const recordKey = 'ax-coaching-platform:server-draft:v1:product-uploads:' + productId
    const record = () => page.evaluate((key) => sessionStorage.getItem(key), recordKey)
    const photosPath = '/questions/products/' + productId + '/photos'
    const openPhotos = async () => {
      await page.goto(BASE + photosPath)
      await page.getByRole('heading', { name: '지금 있는 제품 사진을 올려주세요.' }).waitFor()
    }
    const uploadRows = () => page.locator('ul[aria-label="사진 올리기 결과"] li')
    const injected = [] // 응답을 버리기 전 서버가 실제로 돌려준 상태(주입이 서버까지 닿았는지 확인)
    // 디스크 파일 multipart는 Playwright route가 다시 보낼 때 파일 내용이 빠진다(서버 422). 그래서 요청은 브라우저가 그대로 보내게 두고,
    // CDP Fetch의 응답 단계에서 서버 응답을 받은 뒤 브라우저 쪽만 실패시킨다(서버 처리 완료 + 응답 유실).
    const cdp = await context.newCDPSession(page)
    const loseNextUpload = async () => {
      let done = false
      const paused = async ({ requestId, request, responseStatusCode }) => {
        if (!done && request.method === 'POST' && /\/images$/.test(new URL(request.url).pathname) && responseStatusCode !== undefined) {
          done = true
          injected.push(String(responseStatusCode))
          await cdp.send('Fetch.failRequest', { requestId, errorReason: 'Failed' })
        } else await cdp.send('Fetch.continueRequest', { requestId }).catch(() => {})
      }
      cdp.on('Fetch.requestPaused', paused)
      await cdp.send('Fetch.enable', { patterns: [{ urlPattern: '*/api/products/*/images', requestStage: 'Response' }] })
      return async () => { await cdp.send('Fetch.disable'); cdp.off('Fetch.requestPaused', paused) }
    }

    // ============ R1) 응답 유실 → 새로고침 → 서버 목록 확인, 자동 재업로드 없음 ============
    const fileA = path.join(dir, 'reload-a.png')
    fs.writeFileSync(fileA, await makeImage(page, 'image/png', 360, 300, 50, 'RELOAD-A'))
    await openPhotos()
    let unroute = await loseNextUpload()
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(fileA)
    await page.getByText(/서버가 사진을 받았는지 확인하지 못했어요/).waitFor()
    await unroute()
    assert.equal(injected[0], '201', 'the server created the photo for the request whose response was dropped')
    assert.equal(rows(), 1, 'the server stored the photo although the browser lost the response')
    const filesAfterA = storageFiles().length
    const first = F('POST', /\/images$/).at(-1)
    const saved = JSON.parse(await record())
    assert.equal(saved.v, 1)
    assert.deepEqual(saved.entries.map((e) => [e.name, e.size, e.key, e.expectedVersion]), [['reload-a.png', fs.statSync(fileA).size, first.key, first.fields.expectedProductVersion]],
      'only the request facts are kept for this tab (name, size, key, version)')
    assert.ok((await record()).length < 600, 'no file bytes are stored')
    const uploadsBefore = calls(app, 'POST', /\/images$/).length
    await page.reload()
    await page.getByRole('heading', { name: '지금 있는 제품 사진을 올려주세요.' }).waitFor()
    await page.getByText(/새로고침 전에 올리던 사진이에요/).waitFor()
    await page.getByText('서버 사진 목록에 같은 이름·크기의 사진이 있어요. 이미 저장됐을 수 있어요.').waitFor()
    await until(() => page.evaluate(() => [...document.querySelectorAll('ul[aria-label="올린 제품 사진"] img')].filter((img) => img.complete && img.naturalWidth === 360).length === 1),
      'the photo saved on the server is shown after the reload (D-ON-01)')
    await page.waitForTimeout(800)
    assert.equal(calls(app, 'POST', /\/images$/).length, uploadsBefore, 'nothing is re-uploaded automatically after the reload')
    assert.equal(await uploadRows().getByRole('button', { name: /같은 요청으로 다시 확인|다시 올리기/ }).count(), 0, 'no resend button without the file')
    console.log('PASS R1) lost response → reload: server photo shown from D-ON-01, recovered "unknown" note points to the server list, no automatic re-upload, no file bytes kept')

    // ============ R2) 같은 파일을 다시 고름 → 같은 키·version → 서버가 기존 사진을 돌려줌(중복 없음) ============
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(fileA)
    await uploadRows().filter({ hasText: 'reload-a.png' }).getByText('이미 저장된 사진이에요.').waitFor()
    const again = F('POST', /\/images$/).at(-1)
    assert.equal(again.key, first.key, 'the same file reuses the original key')
    assert.equal(again.fields.expectedProductVersion, first.fields.expectedProductVersion, 'and the original request version')
    assert.equal(again.fields.file.size, first.fields.file.size)
    assert.equal(rows(), 1, 'no duplicate row')
    assert.equal(storageFiles().length, filesAfterA, 'no duplicate file')
    assert.equal(await record(), null, 'the recovered record is cleared once the outcome is known')
    console.log('PASS R2) re-selecting the same file sends the original key/version → server replays the stored photo; no duplicate row or file; record cleared')

    // ============ R3) 이름·크기·수정 시각이 같지만 내용이 다른 파일 → 키를 잘못 재사용해도 서버가 409로 막음, 다시 올릴 때만 새 키 ============
    const fileB = path.join(dir, 'reload-b.png')
    const bytesB = await makeImage(page, 'image/png', 360, 300, 140, 'RELOAD-B')
    fs.writeFileSync(fileB, bytesB)
    unroute = await loseNextUpload()
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(fileB)
    await page.getByText(/서버가 사진을 받았는지 확인하지 못했어요/).waitFor()
    await unroute()
    assert.equal(rows(), 2)
    const firstB = F('POST', /\/images$/).at(-1)
    // 같은 길이의 다른 바이트로 바꾸고 수정 시각을 되돌린다(이름·크기·수정 시각만으로는 같은 파일인지 보장할 수 없는 경우).
    const changed = Buffer.from(bytesB)
    changed[changed.length - 20] ^= 0xff
    // 브라우저가 기록한 수정 시각(정수 ms)을 그대로 쓴다. 파일 시스템의 ms 이하 값으로 되돌리면 반올림 차이로 메타데이터가 달라질 수 있다.
    const recordedAt = JSON.parse(await record()).entries.find((e) => e.name === 'reload-b.png').lastModified
    fs.writeFileSync(fileB, changed)
    fs.utimesSync(fileB, new Date(recordedAt), new Date(recordedAt))
    await page.reload()
    await page.getByText(/새로고침 전에 올리던 사진이에요/).waitFor()
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(fileB)
    await page.getByText(/새로고침 전에 올리던 파일과 내용이 달라 같은 요청으로 확인할 수 없어요/).waitFor()
    const secondB = F('POST', /\/images$/).at(-1)
    assert.equal(secondB.key, firstB.key, 'the metadata matched, so the original key was tried')
    assert.equal(rows(), 2, 'the server refused the different content under the old key (no new row)')
    // 사용자가 '다시 올리기'를 고르면 그때 새 키로 새 사진이 된다(의도한 저장).
    await uploadRows().filter({ hasText: 'reload-b.png' }).getByRole('button', { name: '다시 올리기' }).click()
    await uploadRows().filter({ hasText: 'reload-b.png' }).getByText('서버에 저장했어요.').waitFor()
    assert.notEqual(F('POST', /\/images$/).at(-1).key, firstB.key, 'a new key only after the user chose to upload again')
    assert.equal(rows(), 3)
    console.log('PASS R3) same name/size/mtime but different bytes: old key tried → server 409 (no row), explained; a new key only when the user uploads again')

    // ============ R4) 결과 불명 기록은 사용자가 서버 목록을 확인한 뒤 지울 수 있다 ============
    const fileC = path.join(dir, 'reload-c.png')
    fs.writeFileSync(fileC, await makeImage(page, 'image/png', 300, 300, 260, 'RELOAD-C'))
    unroute = await loseNextUpload()
    await page.getByLabel('제품 사진 파일 선택').setInputFiles(fileC)
    await page.getByText(/서버가 사진을 받았는지 확인하지 못했어요/).waitFor()
    await unroute()
    await page.reload()
    await page.getByText(/새로고침 전에 올리던 사진이에요/).waitFor()
    await uploadRows().filter({ hasText: 'reload-c.png' }).getByRole('button', { name: '서버 목록을 확인했어요' }).click()
    await until(async () => (await record()) === null, 'record removed')
    await page.reload()
    await page.getByRole('heading', { name: '지금 있는 제품 사진을 올려주세요.' }).waitFor()
    await page.waitForTimeout(500)
    assert.equal(await page.getByText(/새로고침 전에 올리던 사진이에요/).count(), 0, 'the note does not come back')
    assert.equal(rows(), 4, 'dismissing the note did not create or delete anything')
    assert.equal((await productOf()).images.length, 4)
    console.log('PASS R4) the user can clear the recovered note after checking the server list; nothing is created or deleted')

    // 근거(서버 계약): 같은 바이트라도 키가 다르면 서버는 새 사진으로 저장한다. 그래서 새로고침 뒤 같은 파일은 처음 키로 확인해야 한다.
    r = await H.json('POST', '/api/products', { name: '중복 근거 상품' }, { 'Idempotency-Key': 'reload-dup-product-' + Date.now() })
    const dupId = r.body.data.productId
    const same = fs.readFileSync(fileA)
    const k = 'reload-dup-' + Date.now()
    r = await H.form('POST', '/api/products/' + dupId + '/images', { expectedProductVersion: '0' }, { name: 'reload-a.png', type: 'image/png', buffer: same }, { 'Idempotency-Key': k + '-1' })
    assert.equal(r.status, 201)
    r = await H.form('POST', '/api/products/' + dupId + '/images', { expectedProductVersion: '1' }, { name: 'reload-a.png', type: 'image/png', buffer: same }, { 'Idempotency-Key': k + '-2' })
    assert.equal(r.status, 201)
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM product_image WHERE product_id = ' + Number(dupId))[0].n, 2, 'same bytes + a new key = a second photo (the risk the recovery prevents)')
    console.log('PASS R0) contract evidence: the same bytes under a new key become a second photo, so the recovered request must reuse its own key')

    assert.deepEqual(errors, [])
    assert.deepEqual(touches, [], 'no access to the browser demo storages')
    assert.deepEqual(await storageSnapshot(page), stored, 'existing browser data unchanged')
    console.log('PASS R5) no page errors; demo storages untouched; only the server-draft namespace was used')
  } catch (error) {
    console.log('FAILURE ' + String(error.stack || error.message).split('\n').slice(0, 30).join('\n'))
    if (page) console.log('DEBUG url=' + pathOf(page) + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
    fs.rmSync(dir, { recursive: true, force: true })
  }
}
main()
