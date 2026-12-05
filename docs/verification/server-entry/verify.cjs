// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs
// Add --isolated-empty only after verifying the proxy targets a dedicated empty test DB and isolated photo root.
const assert = require('node:assert/strict')
const { BASE, launch, open, seed, storageSnapshot, pathOf } = require('../management-layout/lib.cjs')
const fixture = require('./fixture.cjs')

const productId = '9007199254740993'
function stage(state, index, ready, checkpointStatus) {
  const row = state.data.status.stages[index]
  Object.assign(row, { ready, checkpointStatus })
  state.data.checkpoints[index].status = checkpointStatus
}
function complete() {
  const state = fixture()
  // Server checkpoints carry hashes and status, never the old browser signature.
  const time = state.data.profile.createdAt
  Object.assign(state.data.status, { complete: true, firstBlocked: null })
  state.data.status.stages.forEach((_, i) => stage(state, i, true, 'ACCEPTED'))
  Object.assign(state.data.profile, { creatorName: '서버 작가', workField: '금속 공예', workshopName: '서버 검증 공방', version: '2' })
  state.data.progress.brandIntroSeen = true
  for (const a of state.data.storyAnswers) Object.assign(a, { answerText: a.sortOrder === 4 ? '10' : '검증용 작가 이야기', valid: true, version: '1' })
  state.data.choiceItems.forEach((item, i) => {
    const attributes = [{ swatches: ['#000000', '#FFFFFF'] }, { typeFamily: 'sans', typeDetail: '기본' }, { symbol: 'orbit', symbolDetail: '원' },
      { ratioPreview: '1:1', layout: 0 }, { style: { gap: 16, radius: 12, padding: 32 } }]
    item.candidates = [0, 1, 2].map(n => ({ choiceCandidateId: String(100 + i * 3 + n), candidateNo: n, title: '검증 방향 ' + n,
      summary: '후보 설명', originalText: '검증을 위한 선택 문장', editedText: n === 1 ? '서버 편집 문장' : null, reason: '검증용',
      evidenceText: '검증용 근거', attributes: attributes[i - 8] ?? null, editedAt: null, createdAt: time }))
    Object.assign(item, { selectedCandidateId: item.candidates[1].choiceCandidateId, approved: true, approvedAt: time, generationNo: 1, text: '서버 편집 문장', version: '3' })
  })
  for (const c of state.data.checkpoints) Object.assign(c, { sections: [{ heading: '정리', body: '서버 정리 문단' }],
    inputHash: c.currentInputHash, builtAt: time, acceptedAt: time, acceptedResultId: '888', version: '2' })
  state.data.resultHeads.push({ resultSource: 'BRAND_DOCUMENT', documentType: 'BRAND_DOCUMENT', latestResultId: '999', latestVersion: 2, confirmedAt: time })
  state.data.primaryProductId = productId
  state.data.products.push({ productId, name: '서버 검증 상품', material: '금속', description: null, sizeDescription: null, productionMethod: null,
    price: '999999999999', basicReady: true, primaryImageId: '501', images: [
      // ⑤부터 앱은 사진의 전체 필드(API 7.1 ProductImage)를 확인한다. 값은 설명용이며 실제 사진이 아니다.
      { productId, productImageId: '501', originalFilename: 'server.jpg', contentType: 'image/jpeg', byteSize: '1024', sortOrder: 0, cutCode: 'FRONT',
        imageUrl: '/api/products/' + productId + '/images/501/file', requestPrompt: null, cutoutRequestedAt: null, cutoutNote: null, compositionRequests: null,
        selectedRequestNo: null, reviewChecks: { shape: false, pattern: false, color: false, detail: false, lighting: false }, reviewApprovedAt: null,
        fileReplacedAt: null, altText: null, version: '0', createdAt: time, updatedAt: time },
    ], version: '9007199254740994' })
  return state
}

async function main() {
  const browser = await launch()
  try {
    const { page, context } = await open(browser)
    page.setDefaultTimeout(8000)
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    await seed(page, { photo: true, drafts: [{ title: '시연 초안' }] })
    const extraKeys = await page.evaluate(() => {
      const keys = ['ax-coaching-platform:depth:onboarding:v1-backup', 'ax-coaching-platform:depth:onboarding:unreadable-123',
        'ax-coaching-platform:depth:work-drafts', 'ax-coaching-platform:depth:work-drafts:unreadable-456']
      keys.forEach(k => localStorage.setItem(k, 'original:' + k))
      sessionStorage.setItem('ax-coaching-platform:depth:work-draft-recovery:work-test', 'unsaved')
      return keys
    })
    const before = await storageSnapshot(page)
    const touches = []
    await page.exposeFunction('recordStorageAccess', name => touches.push(name))
    await page.addInitScript(() => {
      for (const [proto, names] of [[Storage.prototype, ['getItem', 'setItem', 'clear', 'removeItem']], [IDBFactory.prototype, ['open', 'deleteDatabase']]]) {
        for (const name of names) {
          const original = proto[name]
          proto[name] = function (...args) {
            // ② 서버 저장 대기 입력의 탭 임시 보관(ax-coaching-platform:server-draft:*)은 시연 자료가 아니므로 제외한다.
            if (name === 'open' || name === 'deleteDatabase' || name === 'clear' || String(args[0]).startsWith('ax-coaching-platform:depth')) window.recordStorageAccess(name)
            return original.apply(this, args)
          }
        }
      }
    })
    let respond
    let served = null
    let calls = 0
    const requests = []
    await page.route(BASE + '/api/**', async route => {
      const { pathname } = new URL(route.request().url())
      requests.push(route.request().method() + ' ' + pathname)
      // ②부터 문답 위치 저장(D-ON-02)이 이동마다 나간다. 이 스크립트는 진입 판정만 보므로 받은 그대로 돌려준다.
      if (route.request().method() === 'PUT' && pathname === '/api/onboarding/progress') {
        const body = JSON.parse(route.request().postData())
        const progress = served ?? fixture().data.progress
        return route.fulfill({ json: { data: { ...progress, ...body, positions: { ...progress.positions, ...body.positions } }, meta: fixture().meta } })
      }
      if (pathname !== '/api/onboarding') return route.abort()
      calls++
      await respond(route)
    })
    const json = (body, status = 200) => { served = body?.data?.progress ?? served; respond = route => route.fulfill({ json: body, status }) }
    // extraGets: ④부터 정리 화면은 진입할 때 D-ON-01을 한 번 더 읽는다(입력 저장 뒤 서버 상태 확인). 그 밖의 화면은 마운트당 GET 한 번이다.
    const go = async (from, to, heading, extraGets = 0) => {
      const previous = calls
      await page.goto(BASE + from)
      await page.getByRole('heading', { name: heading, exact: true }).first().waitFor()
      assert.equal(pathOf(page), to)
      const deadline = Date.now() + 5000
      while (calls < previous + 1 + extraGets && Date.now() < deadline) await new Promise(resolve => setTimeout(resolve, 50))
      await new Promise(resolve => setTimeout(resolve, 300))
      assert.equal(calls, previous + 1 + extraGets, 'one GET per mount, including StrictMode')
    }

    let release
    respond = async route => {
      await new Promise(resolve => { release = resolve })
      await route.fulfill({ json: fixture() })
    }
    await page.goto(BASE + '/work/library')
    await page.getByText('문답을 불러오고 있어요.', { exact: true }).waitFor()
    assert.equal(pathOf(page), '/work/library')
    assert.equal(calls, 1)
    release()
    await page.waitForURL(BASE + '/questions/welcome')
    await page.getByText(/기존 시연용 저장소가 있어요/).waitFor()
    await page.getByRole('link', { name: '작가님 이야기 시작하기' }).click()
    await page.getByRole('heading', { name: /어떤 이름/ }).waitFor()
    // ②: 작가 소개는 서버 저장으로 연결되었다. 화면을 여는 것만으로는 쓰기 요청을 보내지 않는다.
    assert.ok(await page.locator('input[name="artistName"]:read-write').count() > 0)
    assert.ok(!requests.some(r => r.startsWith('PATCH')), 'opening the editor writes nothing')
    console.log('PASS loading, one GET, empty server, welcome → editable about without writes')

    const partial = fixture()
    partial.data.profile.creatorName = '서버 작가'
    partial.data.profile.version = '2'
    json(partial)
    await go('/', '/questions/about?step=0', '어떤 이름으로, 어떤 작업을 하고 계신가요?')
    assert.equal(await page.locator('input[name="artistName"]').inputValue(), '서버 작가')
    stage(partial, 0, true, 'NEEDS_RECHECK')
    partial.data.status.firstBlocked.reason = 'NOT_ACCEPTED'
    partial.data.progress.lastQuestionPath = '/questions/about?step=999'
    json(partial)
    await go('/', '/questions/about?step=6', '작품을 더 볼 수 있는 곳이 있나요?')
    // ④: 다시 확인할 정리는 입력이 바뀌었으므로 내용을 보여주지 않고 새로 만든다(이 fake는 D-CP-01을 받지 않아 만들기가 실패하고, 반영 여부를 모르는 실패는 D-ON-01로 한 번 더 확인하므로 GET이 진입 때 두 번 더 나간다).
    await go('/questions/design', '/questions/checkpoint/about', '지금까지의 내용을 정리하고 있어요.', 2)
    await go('/work', '/questions/checkpoint/about', '지금까지의 내용을 정리하고 있어요.', 2)
    await go('/whatever?panel=recovery', '/questions/about?step=6', '작품을 더 볼 수 있는 곳이 있나요?')
    console.log('PASS saved position, step bounds, firstBlocked and recovery')

    const done = complete()
    json(done)
    await go('/', '/home', '서버 작가 작가님, 반가워요.')
    await go('/work', '/work', '제작')
    assert.equal(await page.getByRole('link', { name: '새 작업 만들기', exact: true }).getAttribute('href'), '/work/new')
    await go('/growth/sales?tab=쿠팡', '/growth/sales?tab=쿠팡', '판매')
    await page.reload()
    await page.getByRole('heading', { name: '판매', exact: true }).waitFor()
    assert.equal(pathOf(page), '/growth/sales?tab=쿠팡')
    await go('/home', '/home', '서버 작가 작가님, 반가워요.')
    await go('/brand/document?panel=profile', '/workshop?panel=settings', '서버 검증 공방 · 설정')
    await page.getByRole('dialog').waitFor()
    await go('/products', '/assets/products', '상품과 사진')
    await page.getByText('999999999999원', { exact: true }).waitFor()
    // ⑤부터 상품·사진은 서버 연동 화면이다(읽기 전용 임시 화면 대신). 서버 값이 입력 칸에 그대로 보인다.
    await go('/questions/products/' + productId, '/questions/products/' + productId, '이 브랜드의 어떤 작품을 소개할까요?')
    assert.equal(await page.locator('input[name="name"]').inputValue(), '서버 검증 상품')
    assert.equal(await page.locator('input[name="price"]').inputValue(), '999999999999')
    await go('/questions/products/' + productId + '/photos/501/review', '/questions/products/' + productId + '/photos/501/review', '원본 사진을 확인해 볼까요?')
    // 이 fake는 사진 파일(D-IM-03)을 주지 않는다. 깨진 이미지나 이 브라우저의 시연 사진 대신 오류와 다시 불러오기를 보인다.
    await page.getByText('사진을 불러오지 못했어요.', { exact: false }).first().waitFor()
    assert.equal(await page.locator('main img').count(), 0)
    // ③ 이후 후보 화면은 서버 연동 원본 화면(시작한 이야기 확인)이다. 서버 편집 문장을 그대로 보여준다.
    await go('/questions/brand?item=2&view=review', '/questions/brand?item=2&view=review', '시작한 이야기를 이렇게 정할까요?')
    await page.getByText('서버 편집 문장', { exact: true }).waitFor()
    await go('/questions/complete', '/questions/complete', '브랜드를 사용할 준비가 되었어요.')
    await page.getByRole('button', { name: '견본 확인' }).click()
    await page.getByRole('dialog').waitFor()
    await page.getByRole('button', { name: '닫기', exact: true }).last().click()
    await page.getByRole('button', { name: '관리 화면으로 이동' }).click()
    await page.waitForURL(BASE + '/home')
    await go('/work/projects/a', '/work/projects/a', '작업 주소를 확인해 주세요.')
    await go('/work/new', '/work/new', '무엇을 만들고 싶나요?')
    await go('/work/library', '/work/library', '모든 작업')
    await go('/work/unknown', '/work/unknown', '페이지를 찾을 수 없어요')
    const reopened = structuredClone(done)
    stage(reopened, 1, false, 'NEEDS_RECHECK')
    reopened.data.status.complete = false
    reopened.data.status.firstBlocked = { stageKey: 'START', reason: 'NOT_READY' }
    reopened.data.progress.lastQuestionPath = '/questions/complete'
    reopened.data.progress.positions.START = '?q=3&pane=detail'
    json(reopened)
    await go('/workshop', '/questions/start?q=3&pane=detail', '좋아하는 브랜드나 분위기가 있나요?')
    console.log('PASS completion, direct access and reload, aliases, 404, pending work, decimal strings')

    const error = code => ({ error: { code, message: '조회 실패', fieldErrors: [], details: {} }, meta: fixture().meta })
    for (const [setup, message] of [
      [() => json(error('INITIALIZATION_REQUIRED'), 503), /기본 자료/],
      [() => json(error('INTERNAL_ERROR'), 500), /HTTP 500/],
      [() => { respond = route => route.abort('failed') }, /연결할 수 없어요/],
      [() => { respond = route => route.fulfill({ body: '<html>', contentType: 'text/html' }) }, /응답의 형식/],
      [() => json({ data: {}, meta: fixture().meta }), /응답의 형식/],
      [() => json({ ...fixture(), error: error('INTERNAL_ERROR').error }), /응답의 형식/],
      [() => { const bad = fixture(); bad.data.status.stages.pop(); json(bad) }, /응답의 형식/],
    ]) {
      setup()
      await go('/growth/sales', '/growth/sales', '서버 문답을 열 수 없어요.')
      assert.match(await page.getByRole('alert').innerText(), message)
      const previous = calls
      json(done)
      await page.getByRole('button', { name: '다시 시도' }).click()
      await page.getByRole('heading', { name: '판매', exact: true }).waitFor()
      assert.equal(pathOf(page), '/growth/sales')
      assert.equal(calls, previous + 1)
    }
    console.log('PASS initialization, HTTP, network, invalid responses, retry at original URL')

    const race = await page.evaluate(async ([old, latest]) => {
      const { createOnboardingStore } = await import('/src/app/onboardingState.js')
      const { onboardingView } = await import('/src/services/api/onboarding.js')
      const waiting = []
      const store = createOnboardingStore(() => new Promise(resolve => waiting.push(resolve)))
      const a = store.load()
      store.load()
      await Promise.resolve()
      store.disconnect()
      const b = store.load()
      await Promise.resolve()
      waiting[1](onboardingView(latest.data))
      await b
      waiting[0](onboardingView(old.data))
      await a
      return [waiting.length, store.getSnapshot().entryPath, store.getSnapshot().data.products[0].version]
    }, [partial, done])
    assert.deepEqual(race, [2, '/home', '9007199254740994'])
    assert.deepEqual(errors, [])
    assert.deepEqual(touches, [], 'app must never read/write business records')
    // ④: 다시 확인할 정리 화면의 진입은 D-CP-01(ABOUT)을 요청한다. ⑤: 상품 화면·관리 화면은 서버 사진 파일(D-IM-03)만 읽는다. 그 밖의 API는 나가지 않는다.
    assert.deepEqual([...new Set(requests)].filter(r => r !== 'GET /api/work-projects' && r !== 'PUT /api/onboarding/progress' && r !== 'GET /api/products/' + productId + '/images/501/file'),
      ['GET /api/onboarding', 'POST /api/onboarding/checkpoints/ABOUT/build'])
    assert.deepEqual(await storageSnapshot(page), before)
    assert.equal(await page.evaluate(keys => keys.every(k => localStorage.getItem(k) === 'original:' + k) &&
      sessionStorage.getItem('ax-coaching-platform:depth:work-draft-recovery:work-test') === 'unsaved', extraKeys), true)
    console.log('PASS stale response, no data access/migration/changes, no other API')
    await context.close()

    const fresh = await open(browser)
    await fresh.page.route(BASE + '/api/onboarding', route => route.fulfill({ json: fixture() }))
    await fresh.page.goto(BASE)
    await fresh.page.waitForURL(BASE + '/questions/welcome')
    assert.deepEqual(await fresh.page.evaluate(() => indexedDB.databases()), [])
    assert.equal(await fresh.page.evaluate(() => localStorage.length), 0)
    await fresh.page.addInitScript(() => {
      Object.defineProperty(window, 'localStorage', { get() { throw new Error('unavailable') } })
      IDBFactory.prototype.databases = undefined
    })
    await fresh.page.reload()
    await fresh.page.getByText(/유무를 확인할 수 없어요/).waitFor()
    await fresh.context.close()
    console.log('PASS fresh storage stays empty, unavailable storage reported as unknown')

    if (process.argv.includes('--isolated-empty')) {
      const live = await open(browser)
      const response = live.page.waitForResponse(r => new URL(r.url()).pathname === '/api/onboarding')
      await live.page.goto(BASE + '/')
      assert.equal((await response).status(), 200)
      await live.page.waitForURL(BASE + '/questions/welcome')
      await live.page.getByRole('link', { name: '작가님 이야기 시작하기' }).waitFor()
      await live.context.close()
      console.log('PASS real Vite proxy → isolated Spring/MySQL D-ON-01 → welcome')
    }
  } finally {
    await browser.close()
  }
}
module.exports = { complete }
if (require.main === module) main().catch(error => { console.error(error); process.exitCode = 1 })
