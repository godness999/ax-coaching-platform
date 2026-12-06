// W1-4-2-1 상품 소개글 본문 편집·직접 저장(EP-WR-08)·재조회(EP-WR-03)·미저장 본문 임시 보관을 모의 HTTP로 확인한다(실제 서버·AI 호출 없음).
// 모의 서버는 API.md B13.4 EP-WR-08 판정 순서(DTO 422 → version 409 → 상품 409 → no-op 200 → 201)를 따른다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify-editor.cjs
// 2026-11-27 보완: 모의 서버에 D-WK-01 작업 목록(GET /api/work-projects)이 없어, /work로 이동한 뒤 WorkPage의 목록 조회가 다음 page.goto보다
// 먼저 라우트에 닿으면(타이밍에 따라) unexpected로 남아 간헐적으로 실패했다(W1-4-2-1부터 있던 검증 결함). 계약 형태의 목록 응답을 더하고 요청 형식을 확인한다.
const { BASE, launch, open, assert, until } = require('../server-products/common.cjs')
const { mockAuth, accountStoragePrefix } = require('../server-products/common.cjs') // UI-5B: 인증 병합 뒤 모의 계정·저장소 접두어
const { complete } = require('../server-entry/verify.cjs')

const recoveryPrefix = accountStoragePrefix + 'ax-coaching-platform:depth:work-document-recovery:'
const workRecoveryPrefix = accountStoragePrefix + 'ax-coaching-platform:server-work:recovery:'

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
    const byDocument = id => [...documents.values()].find(e => e.document.contentDocumentId === id)
    let nextDocumentId = 7000n
    let nextRevisionId = 9100n
    let clock = Date.parse(time)
    const now = () => new Date(clock += 1000).toISOString()
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254740900n + BigInt(n)), version: '9007199254740995', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    const revisionRow = (entry, title, body) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId,
      revisionNo: entry.revisions.length + 1, title, body, sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: null, createdAt: now(), sourceChanged: null })
    function addDocument(work, { product = work.productId, revisions = [], confirmed = null } = {}) {
      const entry = { document: { contentDocumentId: String(nextDocumentId++), productId: product, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
        currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, version: '0', createdAt: time, updatedAt: time }, revisions: [] }
      for (const r of revisions) entry.revisions.push(revisionRow(entry, r.title, r.body))
      if (entry.revisions.length) Object.assign(entry.document, { currentRevisionId: entry.revisions.at(-1).contentRevisionId, version: String(entry.revisions.length) })
      if (confirmed !== null) {
        entry.revisions[confirmed].confirmedAt = time
        Object.assign(entry.document, { confirmedRevisionId: entry.revisions[confirmed].contentRevisionId, version: String(BigInt(entry.document.version) + 1n) })
      }
      documents.set(work.workProjectId, entry)
      return entry
    }
    // 서버 쪽에서(다른 탭·기기처럼) 새 직접 수정본을 저장한다.
    function serverSave(entry, title, body) {
      const row = revisionRow(entry, title, body)
      entry.revisions.push(row)
      Object.assign(entry.document, { currentRevisionId: row.contentRevisionId, version: String(BigInt(entry.document.version) + 1n), updatedAt: now() })
      return row
    }
    const stateOf = d => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
    function detail(entry) {
      const work = works.get(entry.document.workProjectId)
      const d = { ...entry.document, state: stateOf(entry.document), productMatchesWork: entry.document.productId === work.productId }
      const flag = r => r && { ...r, isCurrent: r.contentRevisionId === d.currentRevisionId, isLatestConfirmed: r.contentRevisionId === d.confirmedRevisionId }
      const find = id => flag(entry.revisions.find(r => r.contentRevisionId === id)) ?? null
      return { document: d, currentRevision: find(d.currentRevisionId), confirmedRevision: find(d.confirmedRevisionId) }
    }
    const lone = /[\uD800-\uDBFF](?![\uDC00-\uDFFF])|(?<![\uD800-\uDBFF])[\uDC00-\uDFFF]/

    const emptyWork = addWork(1, { title: '빈 문서 작업' })
    const emptyEntry = addDocument(emptyWork)
    const confirmedWork = addWork(2, {})
    const confirmedEntry = addDocument(confirmedWork, { revisions: [{ title: '첫 글', body: '첫 본문' }, { title: '확정한 소개글', body: '확정한 한글 본문\n둘째 줄' }], confirmed: 1 })
    const workA = addWork(3, {})
    const entryA = addDocument(workA, { revisions: [{ title: 'A 소개글', body: 'A 저장 본문' }] })
    const workB = addWork(4, {})
    const entryB = addDocument(workB, { revisions: [{ title: 'B 소개글', body: 'B 저장 본문' }] })
    const workC = addWork(5, {})
    const entryC = addDocument(workC, { revisions: [{ title: 'C 소개글', body: 'C 저장 본문' }] })
    const workD = addWork(6, {})
    const entryD = addDocument(workD, { revisions: [{ title: 'D 소개글', body: 'D 저장 본문' }] })
    const changedWork = addWork(7, {})
    const changedEntry = addDocument(changedWork, { product: otherProductId, revisions: [{ title: '이전 상품 소개글', body: '이전 상품 본문' }] })
    const flipWork = addWork(8, {})
    const flipEntry = addDocument(flipWork, { revisions: [{ title: '상품 바뀔 소개글', body: '상품 바뀔 본문' }] })
    const freshWork = addWork(9, { step: 2, concept: null })
    const limitWork = addWork(10, {})
    const limitEntry = addDocument(limitWork)

    const log = []
    const revisionPosts = []
    const patches = []
    const unexpected = []
    const listReads = []
    const errors = []
    const dialogs = []
    page.on('pageerror', err => errors.push(err.message))
    page.on('dialog', d => { dialogs.push(d.type()); d.accept().catch(() => {}) })
    const faults = { rev: null, detail: null }
    let release = null
    async function routeApi(route) {
      const req = route.request()
      const path = new URL(req.url()).pathname
      const method = req.method()
      log.push(method + ' ' + path)
      const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta: state.meta } })
      const fail = (status, code, message, fieldErrors = [], details = {}) => route.fulfill({ status, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
      if (path === '/api/onboarding') return reply(state.data)
      if (/\/images\/\d+\/file$/.test(path)) return fail(404, 'RESOURCE_NOT_FOUND', '검증용 사진 없음')
      // D-WK-01 작업 목록: /work(WorkPage)가 열릴 때마다 부르는 정상 요청이다. 이 검증은 ‘나중에 이어하기’ 등으로 /work에 여러 번 가므로
      // 계약 형태(Page, 고정 정렬 없이 모의 작업 전체)로 답한다. 정의되지 않은 query는 그대로 unexpected로 남긴다.
      if (path === '/api/work-projects' && method === 'GET') {
        const query = new URL(req.url()).searchParams
        const pageNo = Number(query.get('page'))
        const size = Number(query.get('size'))
        if ([...query.keys()].every(k => k === 'page' || k === 'size') && Number.isInteger(pageNo) && pageNo >= 0 && Number.isInteger(size) && size >= 1 && size <= 100) {
          listReads.push(pageNo + ':' + size)
          const rows = [...works.values()]
          const totalPages = Math.ceil(rows.length / size)
          return reply({ items: rows.slice(pageNo * size, pageNo * size + size), page: pageNo, size, totalElements: String(rows.length), totalPages, hasNext: pageNo + 1 < totalPages })
        }
      }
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
          Object.assign(work, fields, { version: String(BigInt(work.version) + 1n), updatedAt: now() })
          return reply(work)
        }
      }
      m = path.match(/^\/api\/work-projects\/(\d+)\/document$/)
      if (m && works.has(m[1])) {
        const work = works.get(m[1])
        const existing = documents.get(m[1])
        if (method === 'GET') return reply({ workProjectId: m[1], document: existing ? detail(existing) : null })
        if (method === 'POST') {
          if (existing) {
            if (existing.document.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌어 이 글을 이어 쓸 수 없어요.', [], { documentProductId: existing.document.productId, workProductId: work.productId })
            return reply(detail(existing), 200)
          }
          if (work.step !== 3 || !work.concept) return fail(422, 'WORK_STEP_INCOMPLETE', '앞 단계의 필수 항목을 먼저 채워 주세요.', [{ field: 'concept', code: 'REQUIRED', message: '구성' }])
          return reply(detail(addDocument(work)), 201)
        }
      }
      m = path.match(/^\/api\/documents\/(\d+)$/)
      if (m && method === 'GET') {
        if (faults.detail === 'network') return route.abort('failed')
        if (faults.detail === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        const entry = byDocument(m[1])
        return entry ? reply(detail(entry)) : fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions$/)
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        revisionPosts.push({ id: m[1], body })
        assert.deepEqual(Object.keys(body).sort(), ['body', 'expectedVersion', 'title'], 'RevisionCreate 필드만')
        const fault = faults.rev
        if (fault === 'hold') { faults.rev = null; await new Promise(resolve => { release = resolve }) }
        if (fault === 'abort') { faults.rev = null; return route.abort('failed') }
        if (fault === '500') { faults.rev = null; return fail(500, 'INTERNAL_ERROR', '서버 오류') }
        if (fault === '404') { faults.rev = null; return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.') }
        if (fault === '422') { faults.rev = null; return fail(422, 'VALIDATION_FAILED', '입력 내용을 확인해 주세요.', [{ field: 'body', code: 'VALIDATION_FAILED', message: '서버가 거절한 본문이에요.' }]) }
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        const fieldErrors = []
        if (typeof body.title !== 'string' || !body.title.trim() || body.title.length > 300 || lone.test(body.title)) fieldErrors.push({ field: 'title', code: 'VALIDATION_FAILED', message: '제목 오류' })
        if (typeof body.body !== 'string' || !body.body.trim() || body.body.length > 50000 || lone.test(body.body) || Buffer.byteLength(body.body) > 200000) fieldErrors.push({ field: 'body', code: 'VALIDATION_FAILED', message: '본문 오류' })
        if (fieldErrors.length) return fail(422, 'VALIDATION_FAILED', '입력 내용을 확인해 주세요.', fieldErrors)
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요. 최신 내용을 확인해 주세요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const work = works.get(entry.document.workProjectId)
        if (entry.document.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌어 이 글을 이어 쓸 수 없어요.', [], { documentProductId: entry.document.productId, workProductId: work.productId })
        const current = entry.revisions.find(r => r.contentRevisionId === entry.document.currentRevisionId)
        const noop = current && current.title === body.title && current.body === body.body
        if (!noop) serverSave(entry, body.title, body.body)
        const d = detail(entry)
        if (fault === 'commitThenAbort') { faults.rev = null; return route.abort('failed') }
        if (fault === 'commitThenInvalid') { faults.rev = null; return reply({ document: d.document }, 201) }
        return reply({ document: d.document, revision: d.currentRevision }, noop ? 200 : 201)
      }
      unexpected.push(method + ' ' + path)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())

    const button = (name, p = page) => p.getByRole('button', { name, exact: true })
    const heading = (name, p = page) => p.getByRole('heading', { level: 1, name }).waitFor()
    const openWork = async (work, p = page) => { await p.goto(BASE + '/work/projects/' + work.workProjectId); await p.getByRole('heading', { level: 1 }).waitFor() }
    const titleField = (p = page) => p.getByLabel('소개글 제목', { exact: true })
    const bodyField = (p = page) => p.getByLabel('본문', { exact: true })
    const status = (p = page) => p.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const saveNow = (p = page) => p.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기', exact: true })
    const posts = id => revisionPosts.filter(r => r.id === id)
    const docId = entry => entry.document.contentDocumentId
    const recovery = (entry, p = page) => p.evaluate(key => sessionStorage.getItem(key), recoveryPrefix + docId(entry))
    const savedStatus = (p = page) => until(async () => /저장했어요/.test(await status(p)), 'saved status')
    // 칸의 maxLength를 거치지 않고 값을 넣는다(복구 입력·붙여넣기 잘림 등 칸 제한 밖의 값). React onChange가 받도록 input 이벤트를 보낸다.
    const setRaw = (locator, value) => locator.evaluate((el, v) => {
      const proto = el instanceof HTMLTextAreaElement ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype
      Object.getOwnPropertyDescriptor(proto, 'value').set.call(el, v)
      el.dispatchEvent(new Event('input', { bubbles: true }))
    }, value)
    const fieldError = (id) => page.locator('#' + id + '-error').innerText()
    const activeId = () => page.evaluate(() => document.activeElement?.id)

    // ── 1·5·6. 빈 문서: 작업 이름으로 시작, 입력 제한, 첫 저장 MANUAL_EDIT v1, 앞뒤 공백·줄바꿈 보존 ──
    await openWork(emptyWork)
    await heading('본문을 작성해 볼까요?')
    assert.equal(await titleField().inputValue(), '빈 문서 작업')
    assert.equal(await bodyField().inputValue(), '')
    assert.equal(await titleField().getAttribute('maxlength'), '300')
    assert.equal(await bodyField().getAttribute('maxlength'), '50000')
    assert.equal(await saveNow().count(), 0, '변경 없으면 지금 저장하기 없음')
    await bodyField().fill('   \n  ')
    await saveNow().click()
    assert.equal(await fieldError('work-document-body'), '본문을 입력해 주세요.')
    assert.equal(await activeId(), 'work-document-body')
    assert.equal(await bodyField().getAttribute('aria-invalid'), 'true')
    await titleField().fill('   ')
    await bodyField().fill('본문')
    await saveNow().click()
    assert.equal(await fieldError('work-document-title'), '소개글 제목을 적어 주세요.')
    assert.equal(await activeId(), 'work-document-title')
    await setRaw(titleField(), '가'.repeat(301))
    await saveNow().click()
    assert.match(await fieldError('work-document-title'), /300자 이하/)
    await setRaw(titleField(), '제목 \uD800')
    await saveNow().click()
    assert.match(await fieldError('work-document-title'), /깨진 문자/)
    await titleField().fill('제목')
    await setRaw(bodyField(), 'ㄱ'.repeat(50001))
    await saveNow().click()
    assert.match(await fieldError('work-document-body'), /50,000자 이하/)
    await setRaw(bodyField(), '본문 \uDC00 끝')
    await saveNow().click()
    assert.match(await fieldError('work-document-body'), /깨진 문자/)
    assert.equal(posts(docId(emptyEntry)).length, 0, '입력 오류는 요청하지 않음')
    const firstTitle = '  첫 소개글 제목 '
    const firstBody = '\n  첫 줄 본문  \n\n둘째 단락\n'
    await titleField().fill(firstTitle)
    await bodyField().fill(firstBody)
    await saveNow().click()
    await savedStatus()
    assert.deepEqual(posts(docId(emptyEntry)).map(p => p.body), [{ expectedVersion: '0', title: firstTitle, body: firstBody }])
    assert.deepEqual(emptyEntry.revisions.map(r => [r.revisionNo, r.sourceType, r.title, r.body]), [[1, 'MANUAL_EDIT', firstTitle, firstBody]])
    await page.getByText('작성 중인 글 있음(확정 전)').waitFor()
    await page.getByText('v1 · 직접 작성').waitFor()
    assert.equal(works.get(emptyWork.workProjectId).title, '빈 문서 작업', '소개글 제목은 작업 이름을 바꾸지 않음')
    assert.equal(patches.filter(p => p.id === emptyWork.workProjectId).length, 0, '본문만 바뀌면 D-WK-04 없음')
    assert.equal(await recovery(emptyEntry), null, '저장한 입력은 임시 보관에서 지움')
    // 4. 재조회: 새로고침하면 서버의 글을 글자 그대로 채운다.
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await titleField().inputValue(), firstTitle)
    assert.equal(await bodyField().inputValue(), firstBody)
    assert.equal(await page.getByText(/다시 채웠어요/).count(), 0)
    console.log('PASS empty document starts with work title; blank/301/lone-surrogate title, blank/50,001/lone-surrogate body blocked client-side (no request, focus, aria-invalid); first save 201 MANUAL_EDIT v1 with exact whitespace; work title/PATCH untouched; reload shows exact text')

    // ── 2·3·7·8. 같은 글은 요청 없음, 바꾸면 새 버전, 연속 클릭 1요청, 저장 중 추가 입력 보존 ──
    await bodyField().fill(firstBody + 'x')
    await bodyField().fill(firstBody)
    assert.equal(await saveNow().count(), 0)
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await page.waitForURL(BASE + '/work')
    assert.equal(posts(docId(emptyEntry)).length, 1, '같은 제목·본문은 EP-WR-08을 보내지 않음')
    await openWork(emptyWork)
    await bodyField().fill('둘째 버전 본문')
    await saveNow().click()
    await savedStatus()
    assert.equal(posts(docId(emptyEntry)).at(-1).body.expectedVersion, '1')
    await page.getByText('v2 · 직접 작성').waitFor()
    await bodyField().fill('셋째 버전 본문')
    await saveNow().evaluate(b => { b.click(); b.click() })
    await savedStatus()
    assert.equal(posts(docId(emptyEntry)).length, 3, '연속 클릭은 요청 하나')
    faults.rev = 'hold'
    await bodyField().fill('보낸 본문')
    await saveNow().click()
    await until(() => release !== null, 'held request')
    assert.match(await status(), /저장하는 중이에요/)
    await bodyField().fill('보낸 본문 + 저장 중에 더 쓴 내용')
    release()
    release = null
    await until(async () => /저장하지 않은 본문 변경이 있어요/.test(await status()), 'still dirty after late response')
    assert.equal(await bodyField().inputValue(), '보낸 본문 + 저장 중에 더 쓴 내용', '늦은 응답이 새 입력을 덮지 않음')
    assert.equal(emptyEntry.revisions.at(-1).body, '보낸 본문')
    const kept = JSON.parse(await recovery(emptyEntry))
    assert.equal(kept.input.baseVersion, emptyEntry.document.version, '보낸 뒤 고친 입력은 새 저장본 기준으로 임시 보관')
    assert.equal(kept.input.fields.body, '보낸 본문 + 저장 중에 더 쓴 내용')
    await saveNow().click()
    await savedStatus()
    assert.equal(await recovery(emptyEntry), null)
    console.log('PASS unchanged text sends nothing; changed text 201 with current version; double click → 1 POST; edit during in-flight save kept as unsaved input re-based on the new version')

    // ── 12·16. 미저장 입력 새로고침 복구, 뒤로·앞으로, 이탈 대화상자, beforeunload ──
    await bodyField().fill('새로고침 전 입력')
    dialogs.length = 0
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.ok(dialogs.includes('beforeunload'), 'beforeunload 확인: ' + dialogs)
    await page.getByText(/미저장 본문.*다시 채웠어요/).waitFor()
    assert.equal(await bodyField().inputValue(), '새로고침 전 입력')
    assert.match(await status(), /저장하지 않은 본문 변경이 있어요 · 이 탭에만 임시 보관 중이며 저장된 것은 아니에요/)
    await button('복구한 본문 버리기').click()
    assert.equal(await bodyField().inputValue(), '보낸 본문 + 저장 중에 더 쓴 내용')
    assert.equal(await recovery(emptyEntry), null)
    await page.goto(BASE + '/work')
    await openWork(emptyWork)
    await bodyField().fill('뒤로 가기 전 입력')
    await page.goBack()
    await page.waitForURL(BASE + '/work')
    await page.goForward()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), '뒤로 가기 전 입력')
    await page.getByText(/미저장 본문.*다시 채웠어요/).waitFor()
    const revisionsBefore = emptyEntry.revisions.length
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await page.getByRole('dialog').getByText('상품 소개글 제목·본문은 저장되지 않고').waitFor()
    await button('계속 작성하기').click()
    assert.equal(await page.getByRole('dialog').count(), 0)
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await button('저장하지 않고 나가기').click()
    await page.waitForURL(BASE + '/work')
    assert.equal(await recovery(emptyEntry), null, '저장하지 않고 나가기는 임시 보관 입력을 지움')
    assert.equal(emptyEntry.revisions.length, revisionsBefore, '서버 저장본은 그대로')
    await openWork(emptyWork)
    assert.equal(await bodyField().inputValue(), '보낸 본문 + 저장 중에 더 쓴 내용')
    await bodyField().fill('   ')
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await button('저장하고 나가기').click()
    await page.getByRole('dialog').getByRole('alert').filter({ hasText: '본문을 저장할 수 없어 나가지 않았어요. 본문을 입력해 주세요.' }).waitFor()
    assert.ok(page.url().includes('/work/projects/'))
    await button('계속 작성하기').click()
    await bodyField().fill('저장하고 나간 본문')
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await button('저장하고 나가기').click()
    await page.waitForURL(BASE + '/work')
    assert.equal(emptyEntry.revisions.at(-1).body, '저장하고 나간 본문')
    console.log('PASS reload restores unsaved body (beforeunload shown, status not saved), discard restored; back/forward restores; exit dialog keep/discard (clears tab input, server unchanged)/save-invalid stays with message/save-and-exit 201')

    // ── 13. baseVersion이 다른 입력은 자동 적용하지 않음 ──
    await openWork(workA)
    await bodyField().fill('A 이전 입력')
    serverSave(entryA, 'A 소개글', 'A 다른 곳에서 고친 본문')
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), 'A 다른 곳에서 고친 본문')
    await page.getByText(/이전 본문이 있어요/).waitFor()
    assert.doesNotMatch(await status(), /저장하지 않은/)
    await button('이전 본문으로 바꾸기').click()
    assert.equal(await bodyField().inputValue(), 'A 이전 입력')
    await saveNow().click()
    await savedStatus()
    assert.equal(posts(docId(entryA)).at(-1).body.expectedVersion, '2')
    console.log('PASS recovered input from an older document version goes to “이전 본문” (not auto-applied); apply then save with the latest version')

    // ── 14. 문서 A·B 임시 보관 분리 ──
    await bodyField().fill('A 미저장')
    await openWork(workB)
    assert.equal(await bodyField().inputValue(), 'B 저장 본문')
    assert.equal(await page.getByText(/다시 채웠어요/).count(), 0)
    await bodyField().fill('B 미저장')
    await openWork(workA)
    assert.equal(await bodyField().inputValue(), 'A 미저장')
    const keys = await page.evaluate(prefix => Object.keys(sessionStorage).filter(k => k.startsWith(prefix)).sort(), recoveryPrefix)
    assert.deepEqual(keys, [recoveryPrefix + docId(entryA), recoveryPrefix + docId(entryB)].sort())
    assert.equal(JSON.parse(await recovery(entryA)).documentId, docId(entryA))
    assert.equal(JSON.parse(await recovery(entryB)).input.fields.body, 'B 미저장')
    assert.deepEqual(await page.evaluate(prefix => Object.keys(sessionStorage).filter(k => k.startsWith(prefix)), workRecoveryPrefix), [], '제작 준비 정보 임시 보관 키는 만들지 않음')
    console.log('PASS documents A/B keep separate tab inputs (keys by document ID), no work-recovery keys written by body edits')

    // ── 15. sessionStorage 실패·손상 ──
    await page.evaluate(() => { window.__setItem = Storage.prototype.setItem; Storage.prototype.setItem = function () { throw new DOMException('full', 'QuotaExceededError') } })
    await bodyField().fill('A 보관 실패 입력')
    await page.getByRole('alert').filter({ hasText: '브라우저 저장 공간 부족' }).waitFor()
    assert.match(await status(), /임시 보관도 하지 못했어요/)
    await page.evaluate(() => { Storage.prototype.setItem = window.__setItem })
    await bodyField().fill('A 보관 회복 입력')
    await until(async () => await page.getByRole('alert').filter({ hasText: '브라우저 저장 공간 부족' }).count() === 0, 'quota alert cleared')
    await page.evaluate(key => sessionStorage.setItem(key, '{broken'), recoveryPrefix + docId(entryA))
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    await page.getByRole('alert').filter({ hasText: '읽을 수 없어 채우지 않았어요' }).waitFor()
    assert.equal(await bodyField().inputValue(), 'A 이전 입력')
    await bodyField().fill('손상 뒤 입력')
    assert.equal(await recovery(entryA), '{broken', '읽을 수 없는 보관 입력은 지우기 전까지 덮어쓰지 않음')
    await button('읽을 수 없는 임시 보관 본문 지우기').click()
    assert.equal(JSON.parse(await recovery(entryA)).input.fields.body, '손상 뒤 입력')
    await button('읽을 수 없는 임시 보관 본문 지우기').waitFor({ state: 'detached' })
    console.log('PASS sessionStorage quota failure announced (status + alert) and cleared after recovery; corrupted entry not auto-deleted or overwritten until the user clears it')

    // ── 9·10·19. 두 탭 같은 version 저장 → 늦은 탭 409, 입력 보존, 자동 재전송 없음, 재조회 실패, 최신 본문 불러오기 ──
    const page2 = await context.newPage()
    page2.on('dialog', d => d.accept().catch(() => {}))
    await openWork(workC)
    await openWork(workC, page2)
    await bodyField().fill('탭1 본문')
    await bodyField(page2).fill('탭2 본문')
    await saveNow().click()
    await savedStatus()
    await saveNow(page2).click()
    await page2.getByRole('alert').filter({ hasText: '먼저 저장됐어요' }).waitFor()
    assert.equal(await bodyField(page2).inputValue(), '탭2 본문')
    assert.match(await status(page2), /본문 저장을 멈췄어요/)
    assert.equal(await saveNow(page2).count(), 0)
    assert.equal(posts(docId(entryC)).length, 2, '늦은 탭은 자동으로 다시 보내지 않음')
    assert.equal(entryC.revisions.at(-1).body, '탭1 본문')
    await page2.getByRole('link', { name: '나중에 이어하기' }).click()
    assert.equal(await button('저장하고 나가기', page2).count(), 0)
    await button('계속 작성하기', page2).click()
    faults.detail = '500'
    await button('최신 본문 불러오기', page2).click()
    await page2.getByRole('alert').filter({ hasText: '최신 본문을 불러오지 못했어요' }).waitFor()
    assert.equal(await bodyField(page2).inputValue(), '탭2 본문')
    faults.detail = null
    await button('최신 본문 불러오기', page2).click()
    await until(async () => await bodyField(page2).inputValue() === '탭1 본문', 'latest text loaded')
    await page2.getByText(/이전 본문이 있어요/).waitFor()
    await button('이전 본문 버리기', page2).click()
    assert.equal(await page2.getByText(/이전 본문이 있어요/).count(), 0)
    assert.equal(await page2.evaluate(key => sessionStorage.getItem(key), recoveryPrefix + docId(entryC)), null)
    assert.equal(posts(docId(entryC)).length, 2)
    await page2.close()
    console.log('PASS two tabs same version: first 201, late tab 409 keeps input, no resend, save-and-exit hidden; reload failure keeps input; reload latest → input as “이전 본문”, discard')

    // ── 11. 응답 유실: 자동 재전송 없이 EP-WR-03으로 확인 ──
    await openWork(workD)
    const detailReads = () => log.filter(l => l === 'GET /api/documents/' + docId(entryD)).length
    let reads = detailReads()
    faults.rev = 'commitThenAbort'
    await bodyField().fill('유실 응답 본문')
    await saveNow().click()
    await savedStatus()
    assert.equal(posts(docId(entryD)).length, 1)
    assert.equal(detailReads(), reads + 1)
    assert.equal(entryD.revisions.at(-1).body, '유실 응답 본문')
    faults.rev = 'commitThenInvalid'
    await bodyField().fill('형식 오류 응답 본문')
    await saveNow().click()
    await savedStatus()
    assert.equal(posts(docId(entryD)).length, 2)
    for (const fault of ['abort', '500']) {
      faults.rev = fault
      await bodyField().fill('반영 안 된 본문 ' + fault)
      await saveNow().click()
      await page.getByRole('alert').filter({ hasText: '이번 본문은 저장되지 않았어요' }).waitFor()
      assert.equal(await bodyField().inputValue(), '반영 안 된 본문 ' + fault)
      const count = posts(docId(entryD)).length
      await button('본문 다시 저장하기').click()
      await savedStatus()
      assert.equal(posts(docId(entryD)).length, count + 1, '사용자가 누른 다시 저장하기 한 번')
      assert.equal(entryD.revisions.at(-1).body, '반영 안 된 본문 ' + fault)
    }
    faults.rev = 'commitThenAbort'
    faults.detail = 'network'
    await bodyField().fill('확인 못 한 본문')
    await saveNow().click()
    await page.getByRole('alert').filter({ hasText: '저장됐는지 알 수 없어요' }).waitFor()
    assert.match(await status(), /본문 저장을 멈췄어요/)
    const count = posts(docId(entryD)).length
    faults.detail = null
    reads = detailReads()
    await button('저장됐는지 다시 확인하기').click()
    await savedStatus()
    assert.equal(posts(docId(entryD)).length, count, '확인은 재조회만')
    assert.equal(detailReads(), reads + 1)
    assert.equal(entryD.revisions.filter(r => r.body === '확인 못 한 본문').length, 1)
    // 404: 저장 중단, 입력 보존, 새 문서 만들지 않음
    faults.rev = '404'
    await bodyField().fill('문서 없음 입력')
    await saveNow().click()
    await page.getByRole('alert').filter({ hasText: '문서를 서버에서 찾을 수 없어 본문 저장을 멈췄어요' }).waitFor()
    assert.equal(await bodyField().inputValue(), '문서 없음 입력')
    assert.equal(log.filter(l => l === 'POST /api/work-projects/' + workD.workProjectId + '/document').length, 0)
    // 서버 422(화면 검사와 다른 거절): 칸 오류와 입력 보존
    await openWork(workD)
    await button('복구한 본문 버리기').click()
    faults.rev = '422'
    await bodyField().fill('서버가 거절할 본문')
    await saveNow().click()
    await page.getByRole('alert').filter({ hasText: '표시한 칸을 고친 뒤 다시 저장해 주세요' }).waitFor()
    assert.equal(await fieldError('work-document-body'), '서버가 거절한 본문이에요.')
    assert.equal(await bodyField().inputValue(), '서버가 거절할 본문')
    console.log('PASS lost response after commit (abort / malformed 201) → one EP-WR-03 read → saved, no resend; not committed (abort / 500) → “not saved” + manual retry; read also failing → unverified + recheck by read only; 404 stops without creating a document; server 422 field error keeps input')

    // ── 17. 확정본 수정: 기존 확정본·confirmedAt 보존, 새 MANUAL_EDIT, DRAFT_WITH_CONFIRMED_VERSION ──
    const confirmedBefore = JSON.stringify(confirmedEntry.revisions[1])
    await openWork(confirmedWork)
    await heading('작업을 저장했어요.')
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading('본문을 작성해 볼까요?')
    await page.getByText('아래 글은 확정한 글(v2)이에요.', { exact: false }).waitFor()
    assert.equal(await bodyField().inputValue(), '확정한 한글 본문\n둘째 줄')
    await bodyField().fill('확정 뒤 고친 본문')
    await saveNow().click()
    await savedStatus()
    assert.deepEqual(posts(docId(confirmedEntry)).map(p => p.body.expectedVersion), ['3'])
    assert.equal(confirmedEntry.document.confirmedRevisionId, confirmedEntry.revisions[1].contentRevisionId)
    assert.equal(JSON.stringify(confirmedEntry.revisions[1]), confirmedBefore, '확정본 제목·본문·confirmedAt 그대로')
    await page.getByText('확정본 뒤에 고친 글 있음').waitFor()
    await page.getByText('v3 · 직접 작성').waitFor()
    await page.getByText(/^v2 · .* 확정$/).waitFor()
    await page.getByText('확정본 v2 보기').click()
    await page.getByRole('article', { name: '확정한 상품 소개글' }).getByText(/확정한 한글 본문/).waitFor()
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), '확정 뒤 고친 본문')
    await page.getByText('확정본 뒤에 고친 글 있음').waitFor()
    console.log('PASS confirmed document edit: new MANUAL_EDIT v3 (expectedVersion 3), confirmed pointer/version/confirmedAt unchanged, state DRAFT_WITH_CONFIRMED_VERSION shown separately with confirmed text; reload stays on step 4')

    // ── 18. 상품이 바뀐 작업: 읽기 전용, 409 WORK_PRODUCT_CHANGED에도 기존 글 보존 ──
    await openWork(changedWork)
    await heading('본문을 작성해 볼까요?')
    await page.getByRole('alert').filter({ hasText: '그동안 본문은 고치거나 저장할 수 없어요' }).waitFor()
    assert.equal(await bodyField().getAttribute('readonly'), '')
    assert.equal(await titleField().getAttribute('readonly'), '')
    assert.equal(posts(docId(changedEntry)).length, 0)
    const flipSnapshot = JSON.stringify(flipEntry)
    await openWork(flipWork)
    await bodyField().fill('상품이 바뀐 뒤 입력')
    works.get(flipWork.workProjectId).productId = otherProductId
    await saveNow().click()
    await page.getByRole('alert').filter({ hasText: '이전에 고른 상품' }).waitFor()
    assert.equal(await bodyField().getAttribute('readonly'), '')
    assert.equal(await bodyField().inputValue(), '상품이 바뀐 뒤 입력')
    assert.equal(JSON.stringify(flipEntry), flipSnapshot)
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    assert.equal(await button('저장하고 나가기').count(), 0)
    await button('계속 작성하기').click()
    works.get(flipWork.workProjectId).productId = productId
    console.log('PASS product changed: fields read-only with notice; 409 WORK_PRODUCT_CHANGED blocks edit/save, keeps input and document, save-and-exit hidden')

    // ── 경계값: 제목 300자·본문 50,000자(4바이트 문자 포함)는 저장된다 ──
    await openWork(limitWork)
    const longTitle = '가'.repeat(299) + '끝'
    const longBody = '😀'.repeat(100) + 'ㄱ'.repeat(49800)
    await setRaw(titleField(), longTitle)
    await setRaw(bodyField(), longBody)
    await saveNow().click()
    await savedStatus()
    assert.equal(limitEntry.revisions[0].title, longTitle)
    assert.equal(limitEntry.revisions[0].body.length, 50000)
    console.log('PASS boundary: 300-unit title and 50,000-unit body (with surrogate pairs) saved')

    // ── 20·21. 0~3단계 회귀: 2→3→4 진입, 4→3 화면 이동, 3단계에서 본문만 저장, 다시 진입 ──
    await openWork(freshWork)
    await button('구성 정하기').click()
    await page.getByLabel('구성 방향').fill('소재 → 과정')
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    const freshEntry = documents.get(freshWork.workProjectId)
    await bodyField().fill('3단계에서 저장할 본문')
    let mark = log.length
    await button('이전으로').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(log.length, mark, '4→3은 요청 없음')
    assert.match(await status(), /저장하지 않은 본문 변경이 있어요/)
    const patchCount = patches.length
    await saveNow().click()
    await savedStatus()
    assert.equal(patches.length, patchCount, '본문만 바뀌면 작업 PATCH 없음')
    assert.equal(freshEntry.revisions.at(-1).body, '3단계에서 저장할 본문')
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), '3단계에서 저장할 본문')
    assert.equal(works.get(freshWork.workProjectId).step, 3)
    console.log('PASS 0~3 regression: 2→3 PATCH step 3, 3→4 entry, screen-only 4→3 keeps body input, save body from step 3 without PATCH, re-entry keeps saved text, server work.step 3')

    // ── 반응형·키보드 ──
    for (const width of [768, 390, 320]) {
      await page.setViewportSize({ width, height: 850 })
      await openWork(confirmedWork)
      await heading('본문을 작성해 볼까요?')
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'no horizontal scroll at ' + width)
    }
    await page.setViewportSize({ width: 1440, height: 900 })
    await openWork(workB)
    await button('복구한 본문 버리기').click()
    await page.getByRole('heading', { level: 1 }).focus()
    for (let i = 0; i < 6 && await activeId() !== 'work-document-title'; i++) await page.keyboard.press('Tab')
    assert.equal(await activeId(), 'work-document-title')
    await page.keyboard.press('Tab')
    assert.equal(await activeId(), 'work-document-body')
    await page.keyboard.press('End')
    await page.keyboard.type(' 키보드')
    assert.equal(await bodyField().inputValue(), 'B 저장 본문 키보드')

    assert.ok(patches.every(p => !Object.hasOwn(p.body, 'step') || p.body.step <= 3), 'D-WK-04 step ≤ 3')
    assert.ok([...works.values()].every(w => w.step <= 3))
    assert.ok(!log.some(l => /generations|ai-jobs|current-revision|confirmation|\/revisions\/\d+|GET \/api\/documents\/\d+\/revisions/.test(l)), 'no W1-4-2-2+ calls')
    assert.ok(listReads.every(r => r === "0:100"), "작업 목록은 page=0&size=100 한 페이지씩: " + listReads)
    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS 768/390/320px no horizontal scroll, keyboard Tab heading → title → body and typing, D-WK-04 step ≤ 3, no AI/history/confirm calls, no unexpected requests, no page errors')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
