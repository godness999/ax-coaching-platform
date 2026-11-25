// ⑤ 상품·사진 — 모의 HTTP 검증(실서버 아님). 브라우저의 /api 요청을 이 파일의 fake가 API 계약대로 처리한다.
// 실서버로는 만들기 어려운 실패(사진 파일 조회 503·본문이 이미지가 아님, 서버가 처리했지만 5xx로 응답, 서버 판정 422)와
// 사진 조회의 object URL 수명·재검증 헤더·브라우저 사진 저장소 미사용을 확인한다. 정상 흐름과 응답 유실·409·부분 실패는 live.cjs·live-faults.cjs(실서버)가 확인한다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs
const { BASE, launch, open, assert, sleep, until, pathOf, harness } = require('./common.cjs')
const { seed, storageSnapshot } = require('../management-layout/lib.cjs')
const fixture = require('../server-entry/fixture.cjs')

const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
const productId = '9007199254740993'
const time = '2026-11-25T00:00:00.000000Z'
const image = (id, n) => ({ productId, productImageId: id, originalFilename: 'mock' + n + '.png', contentType: 'image/png', byteSize: String(PNG.length), sortOrder: n, cutCode: ['FRONT', 'TOP'][n],
  imageUrl: '/api/products/' + productId + '/images/' + id + '/file', requestPrompt: null, cutoutRequestedAt: null, cutoutNote: null, compositionRequests: null, selectedRequestNo: null,
  reviewChecks: { shape: false, pattern: false, color: false, detail: false, lighting: false }, reviewApprovedAt: null, fileReplacedAt: null, altText: null, version: '0', createdAt: time, updatedAt: time })

function completeState() {
  const state = fixture()
  const d = state.data
  d.status.stages.forEach((row, i) => { Object.assign(row, { ready: true, checkpointStatus: 'ACCEPTED' }); d.checkpoints[i].status = 'ACCEPTED' })
  Object.assign(d.status, { complete: true, firstBlocked: null })
  Object.assign(d.profile, { creatorName: '모의 작가', workField: '모의 공예', workshopName: '모의 공방', version: '2' })
  d.progress.brandIntroSeen = true
  for (const a of d.storyAnswers) Object.assign(a, { answerText: a.sortOrder === 4 ? '10' : '검증용 작가 이야기', valid: true, version: '1' })
  d.choiceItems.forEach((item, i) => {
    item.candidates = [0, 1, 2].map((n) => ({ choiceCandidateId: String(100 + i * 3 + n), candidateNo: n, title: '모의 ' + n, summary: '설명', originalText: '모의 선택 문장', editedText: null,
      reason: '근거', evidenceText: '근거', attributes: null, editedAt: null, createdAt: time }))
    Object.assign(item, { selectedCandidateId: item.candidates[1].choiceCandidateId, approved: true, approvedAt: time, generationNo: 1, text: '모의 선택 문장', version: '3' })
  })
  for (const c of d.checkpoints) Object.assign(c, { sections: [{ heading: '정리', body: '문단' }], inputHash: c.currentInputHash, builtAt: time, acceptedAt: time, acceptedResultId: '888', version: '2' })
  d.products = [{ productId, name: '모의 상품', material: '금속', description: null, sizeDescription: null, productionMethod: null, price: '1000', basicReady: true,
    primaryImageId: '501', images: [image('501', 0), image('502', 1)], version: '4', features: null, careInstructions: null, verificationStatus: 'UNCONFIRMED', verifiedAt: null, archivedAt: null, createdAt: time, updatedAt: time }]
  d.primaryProductId = productId
  return state
}

async function main() {
  const browser = await launch()
  let page
  try {
    const opened = await open(browser)
    page = opened.page
    page.setDefaultTimeout(9000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    await seed(page, { photo: true, drafts: [{ title: '시연 초안' }] })
    const before = await storageSnapshot(page)
    const touches = []
    await page.exposeFunction('recordStorageAccess', (name) => touches.push(name))
    await page.addInitScript(() => {
      for (const [proto, names] of [[Storage.prototype, ['getItem', 'setItem', 'clear', 'removeItem']], [IDBFactory.prototype, ['open', 'deleteDatabase']]]) {
        for (const name of names) {
          const original = proto[name]
          proto[name] = function (...args) {
            if (name === 'open' || name === 'deleteDatabase' || name === 'clear' || String(args[0]).startsWith('ax-coaching-platform:depth')) window.recordStorageAccess(name + ':' + args[0])
            return original.apply(this, args)
          }
        }
      }
      const create = URL.createObjectURL.bind(URL)
      const revoke = URL.revokeObjectURL.bind(URL)
      window.__urls = { created: 0, revoked: 0 }
      // 사진 파일 조회의 fetch 캐시 모드(재검증 헤더는 브라우저 네트워크 계층이 붙여 route에서 보이지 않으므로 호출 인자로 확인한다).
      window.__fileCache = []
      const fetchOriginal = window.fetch
      window.fetch = function (input, init = {}) {
        if (/\/file$/.test(String(input))) window.__fileCache.push(init.cache ?? 'default')
        return fetchOriginal.call(this, input, init)
      }
      URL.createObjectURL = (blob) => { window.__urls.created++; return create(blob) }
      URL.revokeObjectURL = (url) => { window.__urls.revoked++; return revoke(url) }
    })

    const state = completeState()
    const control = { file: 'ok', create: 'ok', patch: 'ok', put: 'ok', approve: 'ok' }
    const log = []
    let nextProduct = 9100
    const created = new Map()
    const meta = () => ({ requestId: 'req_mock_' + log.length, replayed: false })
    const fail = (status, code, message, fieldErrors = []) => ({ status, json: { error: { code, message, fieldErrors, details: {} }, meta: meta() } })
    const bump = (row) => { row.version = String(BigInt(row.version) + 1n) }
    const product = () => state.data.products[0]
    const head = (p) => ({ productId: p.productId, version: p.version, basicReady: p.basicReady, primaryImageId: p.primaryImageId })

    await page.route(BASE + '/api/**', async (route) => {
      const request = route.request()
      const { pathname } = new URL(request.url())
      const method = request.method()
      const entry = { method, pathname, headers: request.headers(), body: request.postData() }
      log.push(entry)
      const ok = (data, status = 200, replayed = false) => route.fulfill({ status, json: { data, meta: { ...meta(), replayed } } })
      const send = (result) => route.fulfill({ status: result.status, json: result.json })
      if (method === 'PUT' && pathname === '/api/onboarding/progress') return ok({ ...state.data.progress, ...JSON.parse(entry.body) })
      if (method === 'GET' && pathname === '/api/onboarding') return ok(state.data)
      if (method === 'POST' && pathname === '/api/products') {
        const key = entry.headers['idempotency-key']
        const body = JSON.parse(entry.body)
        if (control.create === 'drop') { control.create = 'ok'; created.set(key, { body, p: null }); return route.abort('failed') }
        if (control.create === '500') { control.create = 'ok'; return send(fail(500, 'INTERNAL_ERROR', '서버에서 문제가 생겼어요.')) }
        if (control.create === '422') return send(fail(422, 'VALIDATION_FAILED', '입력을 확인해 주세요.', [{ field: 'name', code: 'SIZE', message: '이름은 200자 이하예요.' }]))
        const had = created.get(key)
        if (had?.p) return ok(had.p, 200, true)
        const p = { ...product(), productId: String(nextProduct++), name: body.name ?? null, material: body.material ?? null, price: null, basicReady: false, primaryImageId: null, images: [], version: '0' }
        created.set(key, { body, p })
        state.data.products.push(p)
        return ok(p, 201)
      }
      const patch = pathname.match(/^\/api\/products\/(\d+)$/)
      if (method === 'PATCH' && patch) {
        const body = JSON.parse(entry.body)
        const p = state.data.products.find((row) => row.productId === patch[1])
        if (body.expectedVersion !== p.version) return send(fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.'))
        if (control.patch === '500-not-applied') { control.patch = 'ok'; return send(fail(500, 'INTERNAL_ERROR', '서버에서 문제가 생겼어요.')) }
        const { expectedVersion, ...changes } = body
        Object.assign(p, changes)
        bump(p)
        if (control.patch === '500-applied') { control.patch = 'ok'; return send(fail(500, 'INTERNAL_ERROR', '서버에서 문제가 생겼어요.')) }
        return ok(p)
      }
      const file = pathname.match(/^\/api\/products\/(\d+)\/images\/(\d+)\/file$/)
      if (file && method === 'GET') {
        if (control.file === '503') return send(fail(503, 'SERVICE_UNAVAILABLE', '잠시 후 다시 시도해 주세요.'))
        if (control.file === 'html') return route.fulfill({ status: 200, contentType: 'text/html', body: '<html>not an image</html>' })
        if (control.file === 'drop') return route.abort('failed')
        return route.fulfill({ status: 200, contentType: 'image/png', headers: { 'cache-control': 'private, max-age=300', etag: '"mock"' }, body: PNG })
      }
      if (file && method === 'PUT') {
        if (control.put === 'drop-not-applied') { control.put = 'ok'; return route.abort('failed') }
        return send(fail(500, 'INTERNAL_ERROR', '서버에서 문제가 생겼어요.'))
      }
      const approve = pathname.match(/^\/api\/products\/(\d+)\/images\/(\d+)\/review-approval$/)
      if (approve && method === 'POST') return send(fail(422, 'PHOTO_REVIEW_INCOMPLETE', '검수 항목을 모두 확인해 주세요.'))
      const imagePatch = pathname.match(/^\/api\/products\/(\d+)\/images\/(\d+)$/)
      if (imagePatch && method === 'PATCH') {
        const body = JSON.parse(entry.body)
        const img = product().images.find((row) => row.productImageId === imagePatch[2])
        if (body.expectedVersion !== img.version) return send(fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.'))
        if (body.reviewChecks) Object.assign(img.reviewChecks, body.reviewChecks)
        bump(img)
        return ok({ image: img, product: head(product()) })
      }
      return route.abort()
    })
    const calls = (method, pattern) => log.filter((e) => e.method === method && pattern.test(e.pathname))
    const photoFile = new RegExp('/images/501/file$')
    const heading = (name) => page.getByRole('heading', { name }).waitFor()

    // ============ M1) 사진 조회(D-IM-03) 실패: 깨진 이미지 대신 오류·다시 불러오기, 브라우저 사진으로 대체하지 않는다 ============
    for (const mode of ['503', 'html', 'drop']) {
      control.file = mode
      await page.goto(BASE + '/questions/products/' + productId + '/photos/501')
      await heading('올린 사진을 확인해 볼까요?')
      await page.getByText('사진을 불러오지 못했어요.').first().waitFor()
      assert.equal(await page.locator('main img').count(), 0, mode + ': no broken <img>')
      assert.equal(await page.getByRole('button', { name: '사진 다시 불러오기' }).count(), 1)
      if (mode === '503') await page.getByText(/잠시 후 다시 시도해 주세요/).first().waitFor()
      control.file = 'ok'
      await page.getByRole('button', { name: '사진 다시 불러오기' }).click()
      await until(() => page.evaluate(() => { const img = document.querySelector('main img'); return !!img && img.complete && img.naturalWidth === 1 }), mode + ': retry shows the image')
    }
    const fileGets = calls('GET', photoFile)
    assert.ok(fileGets.length >= 6)
    const modes = await page.evaluate(() => window.__fileCache)
    assert.ok(modes.length >= 2 && modes.every((mode) => mode === 'no-cache'), 'each photo read revalidates with the server (no stale same-URL copy): ' + [...new Set(modes)].join(','))
    await page.goto(BASE + '/questions/products/' + productId + '/photos')
    await heading('지금 있는 제품 사진을 올려주세요.')
    await until(() => page.evaluate(() => document.querySelectorAll('ul[aria-label="올린 제품 사진"] img').length === 2), 'two server thumbnails')
    const urls = await page.evaluate(() => window.__urls)
    assert.ok(urls.created >= 2, 'object URLs made for the two thumbnails')
    // 같은 앱 안에서 사진이 없는 화면으로 옮기면 만든 object URL을 모두 해제한다.
    await page.getByRole('button', { name: '이전으로' }).click()
    await heading('작품을 한마디로 소개한다면요?')
    await sleep(300)
    const urls2 = await page.evaluate(() => window.__urls)
    assert.equal(urls2.revoked, urls2.created, 'every object URL is revoked when its screen unmounts (' + JSON.stringify(urls2) + ')')
    console.log('PASS M1) photo read 503 / not-an-image / network failure: error + retry (no <img>, no browser-photo fallback), retry shows the server image; reads use cache: no-cache (revalidate); object URLs all revoked')

    // ============ M2) 상품 만들기 실패: 5xx는 결과 불명(같은 키·본문 재확인), 422는 확정 실패(다음 시도는 새 키) ============
    await page.goto(BASE + '/questions/products')
    await heading('어떤 작품을 먼저 소개할까요?')
    control.create = '500'
    await page.getByRole('button', { name: '새 상품 준비하기' }).click()
    await page.getByText(/서버가 상품을 만들었는지 확인하지 못했어요/).waitFor()
    await page.getByRole('button', { name: '같은 요청으로 다시 확인하기' }).click()
    await page.waitForURL(/\/questions\/products\/91\d\d$/)
    const posts = calls('POST', /^\/api\/products$/)
    assert.equal(posts.length, 2)
    assert.equal(posts[0].headers['idempotency-key'], posts[1].headers['idempotency-key'])
    assert.equal(posts[0].body, posts[1].body)
    await page.goto(BASE + '/questions/products')
    control.create = '422'
    await page.getByRole('button', { name: '새 상품 준비하기' }).click()
    await page.getByText(/이름은 200자 이하예요/).waitFor()
    assert.equal(await page.getByRole('button', { name: '같은 요청으로 다시 확인하기' }).count(), 0, 'a definite failure has no "same request" recheck')
    control.create = 'ok'
    await page.getByRole('button', { name: '새 상품 준비하기' }).click()
    await page.waitForURL(/\/questions\/products\/91\d\d$/)
    const keys = calls('POST', /^\/api\/products$/).map((e) => e.headers['idempotency-key'])
    assert.equal(new Set(keys).size, 3, 'a new user action after a definite failure uses a new key: ' + keys.length)
    console.log('PASS M2) create: 5xx → unknown → same key/body recheck; 422 → failure message, no recheck, the next action uses a new key')

    // ============ M3) 상품 저장 결과 불명(5xx): 재조회로 반영 여부 판단, 입력 보존 ============
    await page.goto(BASE + '/questions/products/' + productId)
    await heading('이 브랜드의 어떤 작품을 소개할까요?')
    control.patch = '500-applied'
    await page.locator('input[name="name"]').fill('서버가 처리한 이름')
    await page.getByText('서버에 저장했어요.').waitFor()
    assert.equal(calls('PATCH', new RegExp('^/api/products/' + productId + '$')).length, 1, 'applied-but-5xx is confirmed by re-reading, not resent')
    assert.equal(product().name, '서버가 처리한 이름')
    control.patch = '500-not-applied'
    await page.locator('input[name="name"]').fill('처리되지 않은 이름')
    await page.getByText(/저장하지 못했어요/).first().waitFor()
    assert.equal(await page.locator('input[name="name"]').inputValue(), '처리되지 않은 이름', 'the input stays')
    assert.equal(product().name, '서버가 처리한 이름')
    const retriesBefore = calls('PATCH', new RegExp('^/api/products/' + productId + '$')).length
    await page.getByRole('button', { name: '다시 저장하기' }).click()
    await until(() => product().name === '처리되지 않은 이름', 'retry applied')
    assert.equal(calls('PATCH', new RegExp('^/api/products/' + productId + '$')).length, retriesBefore + 1)
    console.log('PASS M3) product save 5xx: applied → confirmed by re-read without resend; not applied → input kept, "save again" works')

    // ============ M4) 교체 결과 불명·미반영: 자동 재전송 없이 서버 상태를 확인하고 기존 사진 유지 ============
    await page.goto(BASE + '/questions/products/' + productId + '/photos/502')
    await heading('올린 사진을 확인해 볼까요?')
    await until(() => page.evaluate(() => { const img = document.querySelector('main img'); return !!img && img.complete && img.naturalWidth === 1 }), 'photo shown')
    control.put = 'drop-not-applied'
    const putsBefore = calls('PUT', /\/file$/).length
    await page.getByLabel('사진 바꾸기 파일 선택').setInputFiles({ name: 'new.png', mimeType: 'image/png', buffer: PNG })
    await page.getByText(/서버에 반영되지 않았어요/).waitFor()
    assert.equal(calls('PUT', /\/file$/).length, putsBefore + 1, 'replace is not resent')
    assert.equal(product().images[1].fileReplacedAt, null)
    assert.equal(await page.locator('main img').count(), 1, 'the previous photo stays on screen')
    // 서버가 검수 미완료로 거절하면 서버의 안내를 그대로 보이고 확정으로 표시하지 않는다.
    await page.goto(BASE + '/questions/products/' + productId + '/photos/501/review')
    await page.getByRole('checkbox').first().waitFor()
    for (let i = 0; i < 5; i++) await page.getByRole('checkbox').nth(i).check()
    await until(() => Object.values(product().images[0].reviewChecks).every(Boolean), 'checks saved')
    await page.getByRole('button', { name: '검수한 원본 저장' }).click()
    await page.getByText('검수 항목을 모두 확인해 주세요.').waitFor()
    assert.equal(await page.getByText(/검수한 원본을 이 상품에 확정했어요/).count(), 0, 'no confirmed notice without a server success')
    console.log('PASS M4) replace not applied: one PUT, server unchanged, old photo kept on screen; server PHOTO_REVIEW_INCOMPLETE shown, never displayed as confirmed')

    // ============ M5) 저장 위치·시연 저장소 ============
    const keysNow = await page.evaluate(() => Object.keys(sessionStorage))
    assert.ok(keysNow.every((k) => k.startsWith('ax-coaching-platform:server-draft:v1:') || !k.includes('depth')), keysNow.join(','))
    assert.deepEqual(touches, [], 'no access to the browser demo storages')
    assert.deepEqual(await storageSnapshot(page), before, 'existing browser data unchanged (the seeded demo photo is never used for server photos)')
    assert.deepEqual(errors, [])
    const paths = [...new Set(log.map((e) => e.method + ' ' + e.pathname.replace(/\d+/g, ':id')))]
    assert.ok(!paths.some((p) => /work-projects|\/results|GET \/api\/products$/.test(p)))
    console.log('PASS M5) drafts only under the server-draft namespace; demo storages untouched; no un-connected API; no page errors')
    void pathOf
    void harness
  } catch (error) {
    console.log('FAILURE ' + String(error.stack || error.message).split('\n').slice(0, 25).join('\n'))
    if (page) console.log('DEBUG url=' + pathOf(page) + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
