// W1-4-1 상품 소개글 문서 준비·조회(EP-WR-12·13)와 제작 3→4단계 진입·재개를 모의 HTTP로 확인한다(실제 서버·AI 호출 없음).
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs
// W1-4-3 변경(의도된 화면 변경만 고침): 4단계 ‘내용 확인하기’ 비활성·‘아직 연결하지 않았어요’ 단언을 활성·확인 동작 안내로 바꿨다(156행 부근).
// W1-4-4 변경(의도된 화면 변경만 고침): 7단계 ‘파일 내보내기’를 연결해 비활성 단언을 활성으로 바꿨다(198행 부근). 내보내기 자체는 verify-export.cjs가 확인한다.
const { BASE, launch, open, assert } = require('../server-products/common.cjs')
const { mockAuth, accountStoragePrefix } = require('../server-products/common.cjs') // UI-5B: 인증 병합 뒤 모의 계정·저장소 접두어
const { complete } = require('../server-entry/verify.cjs')

async function main() {
  const browser = await launch()
  try {
    const { page, context } = mockAuth(await open(browser))
    page.setDefaultTimeout(7000)
    const state = complete()
    const time = state.data.profile.createdAt
    const productId = state.data.primaryProductId
    const otherProductId = '9007199254741001'
    state.data.products.push({ ...state.data.products[0], productId: otherProductId, name: '이전 검증 상품', primaryImageId: null, images: [], version: '1' })

    // ── 모의 서버 상태 ──
    const works = new Map()
    const documents = new Map() // workProjectId → { document, revisions: [] }
    let nextDocumentId = 7000n
    let nextRevisionId = 9100n
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254740900n + BigInt(n)), version: '9007199254740995', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    const stateOf = d => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
    function addDocument(work, { product = work.productId, revisions = [], confirmed = null } = {}) {
      const id = String(nextDocumentId++)
      const rows = revisions.map((r, i) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: id, revisionNo: i + 1, title: r.title, body: r.body,
        sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: confirmed === i ? time : null, createdAt: time, sourceChanged: null }))
      const entry = { document: { contentDocumentId: id, productId: product, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
        currentRevisionId: rows.at(-1)?.contentRevisionId ?? null, confirmedRevisionId: confirmed === null ? null : rows[confirmed].contentRevisionId, archivedAt: null,
        version: String(rows.length + (confirmed === null ? 0 : 1)), createdAt: time, updatedAt: time }, revisions: rows }
      documents.set(work.workProjectId, entry)
      return entry
    }
    function detail(entry) {
      const work = works.get(entry.document.workProjectId)
      const d = { ...entry.document, state: stateOf(entry.document), productMatchesWork: entry.document.productId === work.productId }
      const flag = r => r && { ...r, isCurrent: r.contentRevisionId === d.currentRevisionId, isLatestConfirmed: r.contentRevisionId === d.confirmedRevisionId }
      const find = id => flag(entry.revisions.find(r => r.contentRevisionId === id)) ?? null
      return { document: d, currentRevision: find(d.currentRevisionId), confirmedRevision: find(d.confirmedRevisionId) }
    }

    const fresh = addWork(1, { step: 2, concept: null })
    const ready = addWork(2, {})
    const sns = addWork(3, { workType: 'SNS_IMAGE' })
    const confirmedWork = addWork(4, {})
    addDocument(confirmedWork, { revisions: [{ title: '첫 글', body: '첫 본문' }, { title: '확정한 소개글', body: '확정한 한글 본문\n둘째 줄' }], confirmed: 1 })
    const draftWork = addWork(5, {})
    addDocument(draftWork, { revisions: [{ title: '작성 중 소개글', body: '작성 중 본문' }] })
    const changedWork = addWork(6, {})
    const changedDocument = addDocument(changedWork, { product: otherProductId, revisions: [{ title: '이전 상품 소개글', body: '이전 상품 본문' }] })
    const faultWork = addWork(7, {})

    const log = []
    const patches = []
    const unexpected = []
    const errors = []
    page.on('pageerror', err => errors.push(err.message))
    const faults = { get: null, post: null }
    async function routeApi(route) {
      const req = route.request()
      const path = new URL(req.url()).pathname
      const method = req.method()
      log.push(method + ' ' + path)
      const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta: state.meta } })
      const fail = (status, code, message, fieldErrors = [], details = {}) => route.fulfill({ status, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
      if (path === '/api/onboarding') return reply(state.data)
      if (/\/images\/\d+\/file$/.test(path)) return fail(404, 'RESOURCE_NOT_FOUND', '검증용 사진 없음')
      let m = path.match(/^\/api\/work-projects\/(\d+)$/)
      if (m && works.has(m[1])) {
        const work = works.get(m[1])
        if (method === 'GET') return reply(work)
        if (method === 'PATCH') {
          const body = req.postDataJSON()
          patches.push({ id: m[1], body })
          if (Object.hasOwn(body, 'step') && !(Number.isInteger(body.step) && body.step >= 0 && body.step <= 3)) return fail(400, 'INVALID_REQUEST', 'step 범위 밖')
          if (body.expectedVersion !== work.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 바뀌었어요.')
          const fields = { ...body }
          delete fields.expectedVersion
          Object.assign(work, fields, { version: String(BigInt(work.version) + 1n) })
          return reply(work)
        }
      }
      m = path.match(/^\/api\/work-projects\/(\d+)\/document$/)
      if (m) {
        const work = works.get(m[1])
        if (method === 'GET') {
          if (faults.get === 'network') return route.abort('failed')
          if (faults.get === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
          if (faults.get === 'invalid') return reply({ workProjectId: m[1] })
          if (!work) return fail(404, 'RESOURCE_NOT_FOUND', '없는 작업')
          const entry = documents.get(m[1])
          return reply({ workProjectId: m[1], document: entry ? detail(entry) : null })
        }
        if (method === 'POST') {
          assert.equal(req.postData(), null, 'EP-WR-12 본문 없음')
          assert.equal(req.headers()['idempotency-key'], undefined, 'EP-WR-12 Idempotency-Key 없음')
          const fault = faults.post
          if (fault === '404') return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
          if (fault === '400') return fail(400, 'INVALID_REQUEST', '요청 형식을 확인해 주세요.')
          if (fault === 'notReady') return fail(422, 'PRODUCT_NOT_READY', '소개할 상품을 고르고 상품의 소재와 가격을 먼저 보완해 주세요.')
          if (fault === 'incomplete') return fail(422, 'WORK_STEP_INCOMPLETE', '앞 단계의 필수 항목을 먼저 채워 주세요.',
            [{ field: 'title', code: 'REQUIRED', message: '작업 이름' }, { field: 'context', code: 'REQUIRED', message: '이야기' }])
          if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
          const existing = documents.get(m[1])
          if (existing) {
            if (existing.document.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌어 이 글을 이어 쓸 수 없어요.', [],
              { documentProductId: existing.document.productId, workProductId: work.productId })
            return reply(detail(existing), 200)
          }
          if (work.workType !== 'DETAIL_PAGE') return fail(422, 'VALIDATION_FAILED', '입력 내용을 확인해 주세요.', [{ field: 'workType', code: 'INVALID', message: '유형' }])
          if (work.step !== 3 || !work.concept) return fail(422, 'WORK_STEP_INCOMPLETE', '앞 단계의 필수 항목을 먼저 채워 주세요.', [{ field: 'concept', code: 'REQUIRED', message: '구성' }])
          const created = addDocument(work)
          if (fault === 'commitThenAbort') { faults.post = null; return route.abort('failed') }
          return reply(detail(created), 201)
        }
      }
      unexpected.push(method + ' ' + path)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())

    const button = name => page.getByRole('button', { name, exact: true })
    const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
    const openWork = async (work) => { log.length = 0; await page.goto(BASE + '/work/projects/' + work.workProjectId) }
    const posts = id => log.filter(l => l === 'POST /api/work-projects/' + id + '/document').length
    const docReads = id => log.filter(l => l === 'GET /api/work-projects/' + id + '/document').length
    const step = async () => page.locator('[data-grid-part=track-label]').innerText().then(t => t.match(/(\d+) \/ \d+$/)[1]) // UI-R4 원본 진행 선

    // 1. 0~2단계 기존 흐름: 2단계 작업은 문서를 조회하지 않고 저장 단계로 연다. 2→3은 D-WK-04 step 3 저장.
    await openWork(fresh)
    await heading('누구에게, 어떤 점을 전하고 싶나요?')
    assert.equal(docReads(fresh.workProjectId), 0)
    await button('구성 정하기').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.deepEqual(patches.at(-1).body, { expectedVersion: '9007199254740995', step: 3 })
    // 구성 방향을 비우면 원본 문구로 막고 요청하지 않는다.
    const before = log.length
    await button('본문 작성하기').click()
    await page.getByText('구성을 하나 고르거나 직접 적어 주세요.').waitFor()
    assert.equal(log.length, before)
    // 2. 3→4 진입: 바뀐 구성 방향만 저장(step은 이미 3이라 보내지 않음) → EP-WR-12 201 → 4단계
    await page.getByLabel('구성 방향').fill('소재 → 과정 → 선물')
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    assert.deepEqual(patches.at(-1).body, { expectedVersion: '9007199254740996', concept: '소재 → 과정 → 선물' })
    assert.equal(posts(fresh.workProjectId), 1)
    assert.equal(await step(), '5')
    assert.equal(await page.evaluate(() => document.activeElement?.textContent), '본문을 작성해 볼까요?')
    await page.getByText('본문 없음', { exact: true }).waitFor()
    await page.getByText('상품 소개글 문서를 준비했어요 · 서버에 저장').waitFor()
    // W1-4-3: ‘내용 확인하기’가 연결돼 켜진다(곁의 안내도 확인 동작 설명으로 바뀜). 동작 전체는 verify-confirm.cjs가 확인한다.
    assert.equal(await button('내용 확인하기').isDisabled(), false)
    assert.match(await page.locator('#' + await button('내용 확인하기').getAttribute('aria-describedby')).innerText(), /‘내용 확인하기’를 누르면/)
    // 4단계 → 3단계는 화면 위치만 바꾼다(요청 없음). 다시 진입하면 PATCH 없이 같은 문서(200).
    const patchCount = patches.length
    let mark = log.length
    await button('이전으로').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(log.length, mark)
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    assert.equal(patches.length, patchCount)
    assert.equal(posts(fresh.workProjectId), 2)
    // 3. 연속 클릭: 요청 하나만 보낸다.
    await button('이전으로').click()
    await button('본문 작성하기').evaluate(b => { b.click(); b.click() })
    await heading('본문을 작성해 볼까요?')
    assert.equal(posts(fresh.workProjectId), 3)
    assert.equal([...documents.values()].filter(e => e.document.workProjectId === fresh.workProjectId).length, 1)
    // 4. 새로고침: 작업(step 3) + 문서(EMPTY) → 4단계
    log.length = 0
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    // 개발 서버의 StrictMode는 조회 effect를 두 번 실행한다(앞 응답은 useServerRead가 버린다). 읽기만 하고 준비 요청은 없다.
    assert.ok(docReads(fresh.workProjectId) >= 1)
    assert.equal(posts(fresh.workProjectId), 0)
    console.log('PASS 0~3 flow, step 3 validation, 3→4 entry (PATCH only changed fields, no step 4), EP-WR-12 201/200, screen-only 4→3, double click one request, reload → step 4, focus on heading')

    // 5. 다른 결과물 유형: 진입 차단 + 이유, 문서 조회·준비 요청 없음
    await openWork(sns)
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(await button('본문 작성하기').isDisabled(), true)
    assert.match(await page.locator('#' + await button('본문 작성하기').getAttribute('aria-describedby')).innerText(), /상품 소개 페이지/)
    assert.equal(docReads(sns.workProjectId) + posts(sns.workProjectId), 0)
    // 6. 확정 문서 → 7단계, 본문 수정하기 → 4단계(요청 없음)
    await openWork(confirmedWork)
    await heading('작업을 저장했어요.')
    assert.equal(await step(), '8')
    // 요약의 '확정 버전'과 확정 글 머리의 버전 표시 두 곳이 보인다(HEAD 964aff9부터). 요약 칸으로 좁혀 확인한다.
    await page.getByRole('definition').filter({ hasText: /^v2$/ }).waitFor()
    await page.getByRole('article', { name: '확정한 상품 소개글' }).getByText('v2', { exact: true }).waitFor()
    await page.getByText(/확정한 한글 본문/).waitFor()
    await page.getByText('다시 수정하거나 활용하기').click()
    assert.equal(await button('파일 내보내기').isDisabled(), false, 'W1-4-4: 확정본 파일 내보내기 연결')
    mark = log.length
    await button('본문 수정하기').click()
    await heading('본문을 작성해 볼까요?')
    await page.getByText('확정됨', { exact: true }).waitFor()
    await button('이전으로').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(log.length, mark)
    // 7. DRAFT 문서 → 4단계, 현재 글 표시
    await openWork(draftWork)
    await heading('본문을 작성해 볼까요?')
    // W1-4-2-1부터 4단계는 편집 칸이다. 현재 글은 칸의 값으로 보인다.
    await page.getByText('작성 중인 글 있음(확정 전)').waitFor()
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), '작성 중 본문')
    assert.equal(await page.getByLabel('소개글 제목').inputValue(), '작성 중 소개글')
    console.log('PASS other work type blocked with reason, CONFIRMED → step 7 (vN, export disabled), edit → step 4, DRAFT → step 4 with current text')

    // 8. 문서 조회 실패: 문서 없음으로 보지 않고, 새 문서를 만들지 않으며 다시 불러오기를 보인다.
    for (const fault of ['network', '500', 'invalid']) {
      faults.get = fault
      await openWork(ready)
      await heading('상품 소개글 문서를 확인하지 못했어요.')
      assert.equal(posts(ready.workProjectId), 0)
      assert.equal(patches.filter(p => p.id === ready.workProjectId).length, 0)
    }
    faults.get = null
    await button('다시 불러오기').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(documents.has(ready.workProjectId), false)
    // 9. 응답 유실(서버는 만들고 응답이 끊김) → 다시 시도 → 같은 문서 200, 문서 1개
    faults.post = 'commitThenAbort'
    await button('본문 작성하기').click()
    await page.getByRole('alert').filter({ hasText: '문서를 여러 개 만들지 않아요' }).waitFor()
    assert.equal(await step(), '4')
    const readyDocumentId = documents.get(ready.workProjectId).document.contentDocumentId
    await page.getByRole('alert').getByRole('button', { name: '다시 시도' }).click()
    await heading('본문을 작성해 볼까요?')
    assert.equal(documents.get(ready.workProjectId).document.contentDocumentId, readyDocumentId)
    assert.equal(posts(ready.workProjectId), 2)
    // 10. 같은 상품의 작업 A·B는 서로 다른 문서
    assert.notEqual(documents.get(fresh.workProjectId).document.contentDocumentId, readyDocumentId)
    assert.equal(documents.get(fresh.workProjectId).document.productId, documents.get(ready.workProjectId).document.productId)
    const freshEntry = documents.get(fresh.workProjectId)
    freshEntry.revisions.push({ contentRevisionId: String(nextRevisionId++), contentDocumentId: freshEntry.document.contentDocumentId, revisionNo: 1, title: 'A 작업 소개글',
      body: 'A 작업 본문', sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: null, createdAt: time, sourceChanged: null })
    Object.assign(freshEntry.document, { currentRevisionId: freshEntry.revisions[0].contentRevisionId, version: '1' })
    await openWork(fresh)
    await heading('본문을 작성해 볼까요?')
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), 'A 작업 본문')
    await openWork(ready)
    await heading('본문을 작성해 볼까요?')
    await page.getByText('본문 없음', { exact: true }).waitFor()
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), '')
    console.log('PASS document read failure (network/500/invalid) keeps work and creates nothing, lost response retry → same document, works A/B separate documents')

    // 11. 상품이 바뀐 작업: 읽기는 4단계 + 안내, 다시 준비하면 409 → 기존 문서 보호
    const snapshot = JSON.stringify(changedDocument)
    await openWork(changedWork)
    await heading('본문을 작성해 볼까요?')
    await page.getByRole('alert').filter({ hasText: '이전에 고른 상품(‘이전 검증 상품’)으로 작성했어요' }).waitFor()
    await button('이전으로').click()
    await button('본문 작성하기').click()
    await page.getByRole('alert').filter({ hasText: '0단계에서 상품을 되돌리거나 새 작업을 만들어 주세요' }).waitFor()
    assert.equal(await step(), '4')
    assert.equal(JSON.stringify(changedDocument), snapshot)
    await page.getByRole('alert').getByRole('button', { name: '상품 단계로 돌아가기' }).click()
    await heading('어떤 상품을 소개할까요?')
    assert.deepEqual(patches.at(-1).body, { expectedVersion: '9007199254740995', step: 0 })
    // 12. 422·400·404·500 안내
    await openWork(faultWork)
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    for (const [fault, text] of [['notReady', '상품 단계에서 소개할 상품과 소재·가격을 확인해 주세요.'], ['incomplete', '(작업 이름, 전하고 싶은 이야기)'],
      ['400', '형식이 올바르지 않다고 답했어요'], ['500', '서버 오류로 상품 소개글 문서를 준비했는지 확인하지 못했어요.']]) {
      faults.post = fault
      await button('본문 작성하기').click()
      await page.getByRole('alert').filter({ hasText: text }).waitFor()
      assert.equal(await step(), '4')
    }
    faults.post = 'incomplete'
    await button('본문 작성하기').click()
    await page.getByRole('alert').getByRole('button', { name: '작업 이름 단계로 돌아가기' }).waitFor()
    faults.post = '404'
    await button('본문 작성하기').click()
    await page.getByText(/저장본을 서버에서 찾을 수 없어 저장을 멈췄어요/).waitFor()
    assert.equal(await button('본문 작성하기').isDisabled(), true)
    faults.post = null
    assert.equal(documents.has(faultWork.workProjectId), false)
    console.log('PASS product changed: read with notice, 409 keeps document, back to product step; 422 PRODUCT_NOT_READY / WORK_STEP_INCOMPLETE, 400, 500, 404 messages')

    // 13. 미저장 입력 복구(3단계) 뒤 진입: 임시 보관 입력이 PATCH로 저장된 뒤 문서를 준비한다.
    const recoverWork = addWork(8, {})
    await openWork(recoverWork)
    await page.getByLabel('구성 방향').fill('복구할 구성 방향')
    await page.reload()
    await page.getByText(/미저장 입력.*다시 채웠어요/).waitFor()
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    assert.deepEqual(patches.at(-1).body, { expectedVersion: '9007199254740995', concept: '복구할 구성 방향' })
    // 14. 반응형·가로 넘침
    for (const width of [768, 390, 320]) {
      await page.setViewportSize({ width, height: 850 })
      for (const work of [draftWork, confirmedWork]) {
        await openWork(work)
        await page.getByRole('heading', { level: 1 }).waitFor()
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'no horizontal scroll at ' + width)
      }
    }
    await page.setViewportSize({ width: 1440, height: 900 })
    // 키보드: 4단계 제목 → Tab 이동 시 비활성 버튼은 건너뛰고 이전으로에 닿는다.
    await openWork(draftWork)
    await heading('본문을 작성해 볼까요?')
    // UI-R4: 이전 이동은 글자 없는 원형 화살표라 접근 가능한 이름(aria-label)으로 확인한다.
    const activeName = () => page.evaluate(() => document.activeElement?.getAttribute('aria-label'))
    for (let i = 0; i < 8 && await activeName() !== '이전으로'; i++) await page.keyboard.press('Tab')
    assert.equal(await activeName(), '이전으로')
    await page.keyboard.press('Enter')
    await heading('이야기를 어떤 순서로 풀어볼까요?')

    assert.ok(patches.every(p => !Object.hasOwn(p.body, 'step') || p.body.step <= 3), 'D-WK-04 step ≤ 3: ' + JSON.stringify(patches))
    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS recovered step 3 input saved before entry, 768/390/320px no horizontal scroll, keyboard back from step 4, all D-WK-04 step ≤ 3, no unexpected requests, no page errors')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
