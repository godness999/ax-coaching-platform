const { BASE, launch, open, assert } = require('../server-products/common.cjs')
const { complete } = require('../server-entry/verify.cjs')

async function main() {
  const browser = await launch()
  try {
    const { page, context } = await open(browser)
    page.setDefaultTimeout(7000)
    const state = complete()
    const time = state.data.profile.createdAt
    const productId = state.data.primaryProductId
    const work = i => ({ workProjectId: String(9007199254740993n + BigInt(i)), version: '9007199254740995', workType: 'WEB_LAYOUT',
      productId, productAvailable: true, title: '서버 작업 ' + i, context: null, concept: null, step: 0, status: 'DRAFT', createdAt: time, updatedAt: time })
    const works = Array.from({ length: 103 }, (_, i) => work(103 - i))
    const detail = work(104)
    const results = Array.from({ length: 103 }, (_, i) => ({ resultId: String(i + 1), documentId: '1', resultSource: 'BRAND_DOCUMENT',
      documentType: 'BRAND_DOCUMENT', title: '브랜드 문서', version: i + 1, body: '확정한 한글 본문 ' + (i + 1), confirmedAt: time }))
    state.data.resultHeads[0] = { resultSource: 'BRAND_DOCUMENT', documentType: 'BRAND_DOCUMENT', latestResultId: '103', latestVersion: 103, confirmedAt: time }
    const pages = []
    const patches = []
    const unexpected = []
    const errors = []
    page.on('pageerror', err => errors.push(err.message))
    let failure
    let empty = false
    let hidden = false
    async function routeApi(route) {
      const req = route.request()
      const url = new URL(req.url())
      const path = url.pathname
      const reply = data => route.fulfill({ json: { data, meta: state.meta } })
      const fail = (status, code, message) => route.fulfill({ status, json: { error: { code, message, fieldErrors: [], details: {} }, meta: state.meta } })
      if (path === '/api/onboarding') return reply(state.data)
      if (path === '/api/onboarding/progress' && req.method() === 'PUT') {
        const progress = req.postDataJSON()
        assert.deepEqual(progress, { lastQuestionPath: '/questions/complete' })
        Object.assign(state.data.progress, progress)
        return reply(state.data.progress)
      }
      if (/\/images\/\d+\/file$/.test(path)) return fail(404, 'NOT_FOUND', '검증용 사진 없음')
      if (path === '/api/results' || path === '/api/work-projects') {
        const index = Number(url.searchParams.get('page'))
        pages.push([path, index, url.searchParams.get('resultSource')])
        if (failure === '404') return fail(404, 'NOT_FOUND', '기록 없음')
        if (failure === 'network' || failure === 'second-page' && index === 1) return route.abort('failed')
        const rows = empty ? [] : path === '/api/results' ? results : works
        const size = 100
        return reply({ items: rows.slice(index * size, (index + 1) * size), page: index, size, totalElements: String(rows.length),
          totalPages: Math.ceil(rows.length / size), hasNext: (index + 1) * size < rows.length })
      }
      if (path === '/api/work-projects/' + detail.workProjectId) {
        if (failure === '404') return fail(404, 'NOT_FOUND', '없는 작업')
        if (failure === 'network') return route.abort('failed')
        if (req.method() === 'PATCH') {
          const body = req.postDataJSON()
          patches.push(body)
          assert.equal(body.expectedVersion, detail.version)
          if (hidden && Object.hasOwn(body, 'productId')) return fail(422, 'VALIDATION_FAILED', '숨김 상품을 선택할 수 없어요.')
          if (hidden && body.step > detail.step) return fail(422, 'PRODUCT_NOT_READY', '단계를 이동하려면 상품을 확인해 주세요.')
          const fields = { ...body }
          delete fields.expectedVersion
          Object.assign(detail, fields, { version: String(BigInt(detail.version) + 1n) })
        }
        return reply(detail)
      }
      unexpected.push(req.method() + ' ' + path)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())
    const go = path => page.goto(BASE + path)
    const click = name => page.getByRole('button', { name, exact: true }).click()
    const openDetail = () => go('/work/projects/' + detail.workProjectId)
    const waitText = text => page.getByText(text, { exact: true }).first().waitFor()
    await go('/work/library')
    await waitText('서버 작업 1')
    assert.equal(await page.locator('main li').count(), 103)
    assert.ok(pages.some(([path, i]) => path.endsWith('work-projects') && i === 1))
    failure = 'second-page'
    await page.reload()
    await page.getByRole('alert').waitFor()
    assert.equal(await page.getByText('아직 만든 작업이 없어요.').count(), 0)
    failure = null
    await click('다시 불러오기')
    await waitText('서버 작업 1')
    await openDetail()
    await page.getByRole('button', { name: /서버 검증 상품/ }).click()
    hidden = true
    await click('지금 저장하기')
    await page.getByText(/숨김 상품을 선택할 수 없어요/).waitFor()
    assert.deepEqual(patches.at(-1), { expectedVersion: '9007199254740995', productId })
    hidden = false
    await click('다음으로')
    await page.getByLabel('작업 이름').fill('숨겨진 상품에 연결한 작업')
    hidden = true
    detail.productAvailable = false
    await click('다음으로')
    await page.getByText(/단계를 이동하려면 상품을 확인/).waitFor()
    await page.getByRole('alert').getByRole('button', { name: '다시 저장하기' }).click()
    await page.getByText(/^저장했어요/).waitFor()
    assert.deepEqual(patches.at(-1), { title: '숨겨진 상품에 연결한 작업', expectedVersion: '9007199254740996' })
    await click('이전으로')
    await page.getByText(/소개할 상품을 다시 골라/).waitFor()
    assert.equal(await page.getByRole('button', { name: /서버 검증 상품/ }).count(), 0)
    for (const [fault, title] of [['404', '작업을 찾을 수 없어요.'], ['network', '작업을 열 수 없어요.']]) {
      failure = fault
      await openDetail()
      await page.getByRole('heading', { name: title }).waitFor()
    }
    failure = null
    console.log('PASS work pagination, partial failure and retry, direct detail outside list, large string version, product selection vs omission, hidden product, server validation, 404 vs network')
    for (const width of [768, 390, 320]) {
      await page.setViewportSize({ width, height: 850 })
      await go('/work/exports')
      const latest = page.locator('article').last()
      await latest.getByText('브랜드 문서 · v103 · 최신 확정본').waitFor()
      assert.equal(await page.locator('article').count(), 103)
      await page.locator('article').first().getByRole('button', { name: '내보내기' }).click()
      const dialog = page.getByRole('dialog')
      assert.equal(await dialog.getByLabel(/확정 버전/).inputValue(), '1')
      await dialog.getByLabel(/확정 버전/).selectOption('103')
      await dialog.locator('summary').click()
      await waitText('확정한 한글 본문 103')
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
      await click('닫기')
      await go('/work/new')
      await page.getByRole('button', { name: /인쇄물/ }).click()
      assert.equal(await page.getByRole('button', { name: /인쇄물/ }).getAttribute('aria-pressed'), 'true')
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
    }
    for (const path of ['/questions/complete', '/workshop']) {
      await go(path)
      if (path === '/workshop') await page.getByText('공방의 문장과 이야기').click()
      await click(path === '/workshop' ? '브랜드 문서 받기' : '브랜드 문서 내보내기')
      assert.equal(await page.getByRole('dialog').getByLabel(/확정 버전/).inputValue(), '103')
      assert.ok(pages.some(([p, i, src]) => p.endsWith('results') && i === 1 && src === 'BRAND_DOCUMENT'))
    }
    for (const fault of ['404', 'network', 'second-page']) {
      failure = fault
      await go('/assets/results')
      await page.getByRole('alert').waitFor()
      assert.equal(await page.getByText('아직 확정한 결과물이 없어요.').count(), 0)
      assert.equal(await page.locator('article').count(), 0)
    }
    empty = true
    failure = null
    await click('다시 불러오기')
    await waitText('아직 확정한 결과물이 없어요.')
    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS result pagination, historical/latest bodies and version selection, complete/workshop export, 404/network/empty, 768/390/320px, A-only requests')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
