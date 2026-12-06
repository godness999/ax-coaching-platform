// W1-4-2-3 상품 소개글 AI 초안 결과 반영(현재 버전 판정·편집 칸 반영·미저장 입력 보호·이력 초안 보기/고르기 EP-WR-07·09·sourceChanged·경쟁·복구)을
// 모의 HTTP로 확인한다(실제 서버·AI 호출 없음). 모의 서버는 B13.4 EP-WR-07·09 판정 순서(버전 소속 404 → version 409 → 상품 409 → AI 초안 아님 422 → 이미 current no-op)와
// B13.6 결과 적용(문서 version·current·입력·상품이 접수 때와 같을 때만 current로, 아니면 이력에만, sourceChanged는 조회 때 계산)을 따른다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify-results.cjs
const { BASE, launch, open, assert, until, sleep } = require('../server-products/common.cjs')
const { mockAuth, accountStoragePrefix } = require('../server-products/common.cjs') // UI-5B: 인증 병합 뒤 모의 계정·저장소 접두어
const { complete } = require('../server-entry/verify.cjs')

const recoveryPrefix = accountStoragePrefix + 'ax-coaching-platform:depth:work-document-recovery:'
const generationPrefix = accountStoragePrefix + 'ax-coaching-platform:depth:work-document-generation:'
const terminal = s => ['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(s)

async function main() {
  const browser = await launch()
  try {
    const { page, context } = mockAuth(await open(browser))
    page.setDefaultTimeout(8000)
    const state = complete()
    const time = state.data.profile.createdAt
    const productId = state.data.primaryProductId
    const otherProductId = '9007199254741001'
    state.data.products.push({ ...state.data.products[0], productId: otherProductId, name: '이전 검증 상품', primaryImageId: null, images: [], version: '1' })

    // ── 모의 서버 상태 ──
    const works = new Map()
    const documents = new Map()
    const byDocument = id => [...documents.values()].find(e => e.document.contentDocumentId === id)
    let nextDocumentId = 7500n
    let nextRevisionId = 9500n
    let nextJobId = 9007199254740500n
    let clock = Date.parse(time)
    const now = () => new Date(clock += 1000).toISOString()
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254741900n + BigInt(n)), version: '3', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    // 입력 해시 대신 쓰는 값: 작업의 이야기·상품. 접수 때 값과 지금 값이 다르면 sourceChanged(조회 때마다 다시 계산).
    const inputsOf = entry => { const w = works.get(entry.document.workProjectId); return w.context + '|' + w.productId }
    const revisionRow = (entry, title, body, extra = {}) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId,
      revisionNo: entry.revisions.length + 1, title, body, sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: null, createdAt: now(), ...extra })
    function addDocument(work, { revisions = [], confirmed = null } = {}) {
      const entry = { document: { contentDocumentId: String(nextDocumentId++), productId: work.productId, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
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
    const bumpDoc = entry => Object.assign(entry.document, { version: String(BigInt(entry.document.version) + 1n), updatedAt: now() })
    function serverSave(entry, title, body) {
      const row = revisionRow(entry, title, body)
      entry.revisions.push(row)
      entry.document.currentRevisionId = row.contentRevisionId
      bumpDoc(entry)
      return row
    }
    const stateOf = d => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
    function revisionDto(entry, r) {
      const job = r.aiJobId ? jobs.get(r.aiJobId) : null
      return { ...r, sourceChanged: job ? job.inputs !== inputsOf(entry) : null,
        isCurrent: r.contentRevisionId === entry.document.currentRevisionId, isLatestConfirmed: r.contentRevisionId === entry.document.confirmedRevisionId }
    }
    function detail(entry) {
      const work = works.get(entry.document.workProjectId)
      const d = { ...entry.document, state: stateOf(entry.document), productMatchesWork: entry.document.productId === work.productId }
      const find = id => { const r = entry.revisions.find(x => x.contentRevisionId === id); return r ? revisionDto(entry, r) : null }
      return { document: d, currentRevision: find(d.currentRevisionId), confirmedRevision: find(d.confirmedRevisionId) }
    }

    // ── 모의 AI 작업 ──
    // plan: 조회(D-AI-01)마다 하나씩 소비한다. 'RUNNING' | 'SUCCEEDED' | { fail: code } | 'WAIT' | 'HOLD'
    const jobs = new Map()
    const keys = new Map()
    const generationPosts = []
    let nextPlan = ['RUNNING', 'SUCCEEDED']
    const bump = job => { job.version = String(BigInt(job.version) + 1n); job.updatedAt = now() }
    function jobDto(job) {
      const { plan, documentId, expectedVersion, currentRevisionId, inputs, ...dto } = job // eslint-disable-line no-unused-vars
      const entry = byDocument(documentId)
      return { ...dto, sourceChanged: inputs !== inputsOf(entry), pollAfterMs: terminal(job.status) ? 0 : 2000 }
    }
    const accepted = (job, replayed) => ({ aiJobId: job.aiJobId, purpose: job.purpose, status: job.status, statusUrl: '/api/ai-jobs/' + job.aiJobId, pollAfterMs: terminal(job.status) ? 0 : 2000, replayed })
    function finish(job, status, extra = {}) { Object.assign(job, { status, finishedAt: now(), ...extra }); bump(job) }
    function succeed(job) {
      if (job.cancelRequestedAt) return finish(job, 'CANCELLED')
      const entry = byDocument(job.documentId)
      const work = works.get(entry.document.workProjectId)
      const row = revisionRow(entry, 'AI 초안 ' + job.aiJobId.slice(-3), '모의 생성 본문 ' + job.aiJobId.slice(-3), { sourceType: 'AI_GENERATED', aiJobId: job.aiJobId })
      entry.revisions.push(row)
      // B13.6 (1)~(4): 접수 때와 문서 version·current·입력이 같고 작업 상품 = 문서 상품일 때만 current로 옮긴다. 아니면 이력에만.
      if (entry.document.version === job.expectedVersion && entry.document.currentRevisionId === job.currentRevisionId && job.inputs === inputsOf(entry) &&
        work.productId === entry.document.productId) {
        entry.document.currentRevisionId = row.contentRevisionId
        bumpDoc(entry)
      }
      finish(job, 'SUCCEEDED', { result: { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: job.documentId, contentRevisionId: row.contentRevisionId },
        url: '/api/documents/' + job.documentId + '/revisions/' + row.contentRevisionId } })
    }
    function advance(job) {
      if (terminal(job.status)) return
      if (job.cancelRequestedAt && job.status === 'RUNNING') return finish(job, 'CANCELLED')
      const step = job.plan[0]
      if (step === undefined || step === 'HOLD') return
      job.plan.shift()
      if (step === 'WAIT') return
      if (step === 'RUNNING') { job.status = 'RUNNING'; job.startedAt = now(); bump(job); return }
      if (step === 'SUCCEEDED') return succeed(job)
      if (step.fail) return finish(job, 'FAILED', { errorCode: step.fail, errorMessage: '모의 실패 메시지' })
    }
    function createJob(entry, expectedVersion) {
      const job = { aiJobId: String(nextJobId++), productId: entry.document.productId, purpose: 'PRODUCT_DESCRIPTION', status: 'PENDING', simulated: true,
        modelName: 'depth-template-v1', errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: null, finishedAt: null,
        inputTokens: null, outputTokens: null, result: null, version: '0', createdAt: now(), updatedAt: now(),
        plan: [...nextPlan], documentId: entry.document.contentDocumentId, expectedVersion, currentRevisionId: entry.document.currentRevisionId, inputs: inputsOf(entry) }
      jobs.set(job.aiJobId, job)
      return job
    }

    const log = []
    const revisionPosts = []
    const selectPuts = []
    const revisionGets = []
    const unexpected = []
    const errors = []
    page.on('pageerror', err => errors.push(err.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    // detail: 다음 EP-WR-03 하나 { hold: Promise } | { stale: 미리 받아 둔 DocumentDetail } | 'network'
    // rev: 다음 EP-WR-08 하나 { holdResponse: Promise }(서버 반영 뒤 응답만 늦춤). select: 다음 EP-WR-09 하나 'commitThenAbort' | 'abort' | '500'
    // revision: 다음 EP-WR-07 하나 'otherJob' | 'network'
    // (W1-4-5-A) select: { holdRequest: Promise }(서버 반영 전에 요청을 붙잡음). prepare: 다음 EP-WR-12 하나 { hold: Promise }(요청 때 읽은 문서를 늦게 응답)
    const faults = { detail: [], rev: null, select: null, revision: null, prepare: null }
    const preparePosts = []
    async function routeApi(route) {
      const req = route.request()
      const path = new URL(req.url()).pathname
      const method = req.method()
      log.push({ method, path, at: Date.now() })
      const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta: state.meta } })
      const fail = (status, code, message, fieldErrors = [], details = {}) => route.fulfill({ status, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
      if (path === '/api/onboarding') return reply(state.data)
      if (/\/images\/\d+\/file$/.test(path)) return fail(404, 'RESOURCE_NOT_FOUND', '검증용 사진 없음')
      if (path === '/api/work-projects' && method === 'GET') {
        const rows = [...works.values()]
        return reply({ items: rows, page: 0, size: 100, totalElements: String(rows.length), totalPages: 1, hasNext: false })
      }
      if (path === '/api/results' && method === 'GET') return reply({ items: [], page: 0, size: 100, totalElements: '0', totalPages: 0, hasNext: false })
      let m = path.match(/^\/api\/work-projects\/(\d+)$/)
      if (m && works.has(m[1]) && method === 'GET') return reply(works.get(m[1]))
      if (m && works.has(m[1]) && method === 'PATCH') {
        const work = works.get(m[1])
        const body = req.postDataJSON()
        if (body.expectedVersion !== work.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 바뀌었어요.')
        const fields = { ...body }
        delete fields.expectedVersion
        Object.assign(work, fields, { version: String(BigInt(work.version) + 1n), updatedAt: now() })
        return reply(work)
      }
      m = path.match(/^\/api\/work-projects\/(\d+)\/document$/)
      if (m && works.has(m[1]) && method === 'GET') {
        const existing = documents.get(m[1])
        return reply({ workProjectId: m[1], document: existing ? detail(existing) : null })
      }
      // EP-WR-12(이 검증의 작업은 모두 문서가 있어 200만 돌려준다). 응답은 요청을 받은 때의 문서다(늦게 도착한 응답 재현).
      if (m && works.has(m[1]) && method === 'POST' && documents.has(m[1])) {
        preparePosts.push(m[1])
        const snapshot = detail(documents.get(m[1]))
        const fault = faults.prepare
        faults.prepare = null
        if (fault?.hold) await fault.hold
        return reply(snapshot)
      }
      m = path.match(/^\/api\/documents\/(\d+)$/)
      if (m && method === 'GET') {
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        const fault = faults.detail.shift()
        if (fault === 'network') return route.abort('failed')
        if (fault?.stale) return reply(fault.stale)
        if (fault?.hold) await fault.hold
        return reply(detail(entry))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions\/(\d+)$/)
      if (m && method === 'GET') {
        revisionGets.push({ id: m[1], revisionId: m[2] })
        const fault = faults.revision
        faults.revision = null
        if (fault === 'network') return route.abort('failed')
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === m[2])
        if (!row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        const dto = revisionDto(entry, row)
        return reply(fault === 'otherJob' ? { ...dto, aiJobId: '9007199254740001' } : dto)
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions$/)
      // (W1-4-5-A) EP-WR-06: 최근 번호부터, page·size만(confirmedOnly 없음). 형식은 verify-confirm.cjs와 같다.
      if (m && method === 'GET' && byDocument(m[1])) {
        const q = new URL(req.url()).searchParams
        const pageNo = Number(q.get('page') ?? 0)
        const size = Number(q.get('size') ?? 20)
        const entry = byDocument(m[1])
        const rows = [...entry.revisions].sort((a, b) => b.revisionNo - a.revisionNo)
        const totalPages = Math.ceil(rows.length / size)
        return reply({ items: rows.slice(pageNo * size, (pageNo + 1) * size).map(r => revisionDto(entry, r)), page: pageNo, size, totalElements: String(rows.length), totalPages, hasNext: pageNo + 1 < totalPages })
      }
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        revisionPosts.push({ id: m[1], body })
        const entry = byDocument(m[1])
        const fault = faults.rev
        faults.rev = null
        if (fault?.holdRequest) await fault.holdRequest
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const work = works.get(entry.document.workProjectId)
        if (entry.document.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌었어요.', [], { documentProductId: entry.document.productId, workProductId: work.productId })
        const current = entry.revisions.find(r => r.contentRevisionId === entry.document.currentRevisionId)
        const noop = current && current.title === body.title && current.body === body.body
        if (!noop) serverSave(entry, body.title, body.body)
        const d = detail(entry)
        if (fault?.holdResponse) await fault.holdResponse
        return reply({ document: d.document, revision: d.currentRevision }, noop ? 200 : 201)
      }
      m = path.match(/^\/api\/documents\/(\d+)\/current-revision$/)
      if (m && method === 'PUT') {
        const body = req.postDataJSON()
        selectPuts.push({ id: m[1], body })
        assert.deepEqual(Object.keys(body).sort(), ['contentRevisionId', 'expectedVersion'], 'SelectGeneratedRevision은 두 필드만')
        const fault = faults.select
        faults.select = null
        if (fault === 'abort') return route.abort('failed')
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        if (fault?.holdRequest) await fault.holdRequest
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === body.contentRevisionId)
        if (!entry || !row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const work = works.get(entry.document.workProjectId)
        if (entry.document.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌었어요.', [], { documentProductId: entry.document.productId, workProductId: work.productId })
        if (row.sourceType !== 'AI_GENERATED') return fail(422, 'REVISION_NOT_AI_GENERATED', 'AI 초안이 아니에요.')
        if (entry.document.currentRevisionId !== row.contentRevisionId) {
          entry.document.currentRevisionId = row.contentRevisionId
          bumpDoc(entry)
        }
        if (fault === 'commitThenAbort') return route.abort('failed')
        return reply(detail(entry))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/generations$/)
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        const key = req.headers()['idempotency-key']
        generationPosts.push({ id: m[1], body, key })
        const entry = byDocument(m[1])
        const known = keys.get(key)
        if (known) return reply(accepted(jobs.get(known), true), 202)
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const job = createJob(entry, body.expectedVersion)
        keys.set(key, job.aiJobId)
        return reply(accepted(job, false), 202)
      }
      m = path.match(/^\/api\/ai-jobs\/(\d+)$/)
      if (m && method === 'GET' && jobs.has(m[1])) {
        const job = jobs.get(m[1])
        advance(job)
        return reply(jobDto(job))
      }
      m = path.match(/^\/api\/ai-jobs\/(\d+)\/cancellation$/)
      if (m && method === 'POST' && jobs.has(m[1])) {
        const job = jobs.get(m[1])
        if (job.status === 'PENDING') finish(job, 'CANCELLED')
        else if (job.status === 'RUNNING' && !job.cancelRequestedAt) { job.cancelRequestedAt = now(); bump(job) }
        return reply(jobDto(job))
      }
      unexpected.push(method + ' ' + path)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())

    const button = (name, p = page) => p.getByRole('button', { name, exact: true })
    const heading = (name, p = page) => p.getByRole('heading', { level: 1, name }).waitFor()
    const openWork = async (work, p = page) => { await p.goto(BASE + '/work/projects/' + work.workProjectId); await heading('본문을 작성해 볼까요?', p) }
    const titleField = (p = page) => p.getByLabel('소개글 제목', { exact: true })
    const bodyField = (p = page) => p.getByLabel('본문', { exact: true })
    const status = (p = page) => p.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const draft = (p = page) => p.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ })
    const jobDialog = (p = page) => p.locator('dialog[aria-labelledby="job-title"]')
    const jobTitle = async (p = page) => (await jobDialog(p).count()) ? p.locator('#job-title').innerText() : ''
    const waitTitle = (pattern, p = page, timeout = 20000) => until(async () => pattern.test(await jobTitle(p)), 'job title ' + pattern, timeout)
    const jobText = (p = page) => jobDialog(p).innerText()
    const inJob = (name, p = page) => jobDialog(p).getByRole('button', { name, exact: true })
    const draftDialog = () => page.getByRole('dialog', { name: '기록에 남은 AI 초안' })
    const inDraft = name => draftDialog().getByRole('button', { name, exact: true })
    const docId = entry => entry.document.contentDocumentId
    const latestJob = entry => [...jobs.values()].filter(j => j.documentId === docId(entry)).at(-1)
    const alertsText = async () => (await page.locator('[role=alert], [role=status]').allInnerTexts()).join('\n')
    const recovery = entry => page.evaluate(k => JSON.parse(sessionStorage.getItem(k) ?? 'null'), recoveryPrefix + docId(entry))
    const posts = entry => revisionPosts.filter(r => r.id === docId(entry))
    const puts = entry => selectPuts.filter(r => r.id === docId(entry))
    const aiRows = entry => entry.revisions.filter(r => r.sourceType === 'AI_GENERATED')
    const saveNow = () => page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    const aiBody = job => '모의 생성 본문 ' + job.aiJobId.slice(-3)
    const aiTitle = job => 'AI 초안 ' + job.aiJobId.slice(-3)
    // 앱 안 이동(새로고침 없이 라우터만 바꿈). 탭의 생성 추적은 이어진다.
    const spaGo = async (path, name = '본문을 작성해 볼까요?') => {
      await page.evaluate(p => { history.pushState({}, '', p); dispatchEvent(new PopStateEvent('popstate')) }, path)
      if (name) await heading(name)
    }
    let release = null
    const gate = () => new Promise(resolve => { release = resolve })

    // ── A 1~6. 성공 → 재조회 → 현재 글이면 편집 칸에 채움(EP-WR-08 없음), 버전·제목·본문 일치, 고쳐 저장하면 MANUAL_EDIT ──
    const workA = addWork(1, { title: '작업 A' })
    const entryA = addDocument(workA, { revisions: [{ title: 'A 소개글', body: 'A 저장 본문' }] })
    await openWork(workA)
    await draft().click()
    await waitTitle(/초안을 만들었어요/)
    const jobA = latestJob(entryA)
    assert.match(await jobText(), /현재 글로 서버에 저장됐어요/)
    await until(async () => /편집 칸에 새 초안을 채웠어요/.test(await jobText()), 'result note')
    await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), aiBody(jobA))
    assert.equal(await titleField().inputValue(), aiTitle(jobA))
    assert.equal(entryA.document.currentRevisionId, jobA.result.resourceIds.contentRevisionId)
    assert.equal(entryA.document.version, '2')
    assert.match(await alertsText(), /새 AI 초안\(v2\)이 이 상품 소개글의 현재 글로 서버에 저장돼 편집 칸에 채웠어요/)
    assert.match(await page.locator('main').innerText(), /현재 글\s*v2 · AI 초안/)
    assert.match(await page.locator('main').innerText(), /사실을 확인한 글이 아니에요/)
    assert.doesNotMatch(await page.locator('main').innerText(), /입력이 바뀌기 전에 만든 초안이에요/, 'sourceChanged=false면 오래된 입력 안내 없음')
    assert.equal(posts(entryA).length, 0, '자동 반영은 EP-WR-08 없음')
    assert.equal(aiRows(entryA).length, 1, 'AI_GENERATED 하나')
    assert.equal(entryA.revisions.filter(r => r.sourceType === 'MANUAL_EDIT').length, 1, 'MANUAL_EDIT 복제 없음')
    assert.match(await status(), /마지막 저장/)
    // 6. 반영된 초안을 고쳐 저장하면 새 MANUAL_EDIT가 현재 글
    await bodyField().fill(aiBody(jobA) + ' 다듬음')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'A saved')
    assert.deepEqual(posts(entryA)[0].body, { expectedVersion: '2', title: aiTitle(jobA), body: aiBody(jobA) + ' 다듬음' })
    assert.equal(entryA.revisions.at(-1).sourceType, 'MANUAL_EDIT')
    assert.equal(entryA.document.currentRevisionId, entryA.revisions.at(-1).contentRevisionId)
    console.log('PASS A1~6 현재 글이 된 초안 자동 반영(제목·본문·version 일치, EP-WR-08·복제 없음), 고쳐 저장하면 MANUAL_EDIT')

    // ── B 8·9·10. 생성 중 고친 입력 → 새 초안 반영 + 이전 본문 보존, 이전 본문 복원·버리기, 새로고침 뒤 복구 ──
    const workB = addWork(2, {})
    const entryB = addDocument(workB, { revisions: [{ title: 'B 소개글', body: 'B 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workB)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('B 생성 중 고친 본문')
    await waitTitle(/초안을 만들었어요/)
    const jobB = latestJob(entryB)
    await inJob('확인').click()
    await until(async () => (await bodyField().inputValue()) === aiBody(jobB), 'B applied')
    assert.match(await alertsText(), /고치던 입력은 지우지 않고 아래 ‘이전 본문’으로 남겼어요/)
    assert.match(await alertsText(), /이 탭에 임시 보관한 이전 본문이 있어요/)
    let rec = await recovery(entryB)
    assert.deepEqual({ input: rec.input, stale: rec.stale.fields, base: rec.stale.baseVersion }, { input: null, stale: { title: 'B 소개글', body: 'B 생성 중 고친 본문' }, base: '1' })
    assert.equal(posts(entryB).length, 0)
    // 10. 새로고침: 서버 글(초안)과 이전 본문이 그대로
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), aiBody(jobB))
    assert.match(await alertsText(), /이 탭에 임시 보관한 이전 본문이 있어요/)
    // 9. 이전 본문으로 바꾸기 → 편집 칸은 고친 본문(미저장), 버리기
    await button('이전 본문으로 바꾸기').click()
    assert.equal(await bodyField().inputValue(), 'B 생성 중 고친 본문')
    assert.match(await status(), /저장하지 않은 본문 변경/)
    assert.equal((await recovery(entryB)).stale, null)
    await button('복구한 본문 버리기').click()
    assert.equal(await bodyField().inputValue(), aiBody(jobB))
    assert.equal(await recovery(entryB), null)
    console.log('PASS B8·9·10 생성 중 고친 입력은 이전 본문으로 보존·복원·버리기, 새로고침 뒤 복구')

    // ── B 11. 이전 본문이 이미 있는데 생성 중 또 고침 → 어느 것도 덮지 않음(편집 칸 그대로·behind 안내), 정리 뒤 서버 글로 바꾸기, 새로고침에도 유지 ──
    const workK = addWork(3, {})
    const entryK = addDocument(workK, { revisions: [{ title: 'K 소개글', body: 'K 저장 본문' }] })
    await page.goto(BASE + '/work')
    await page.evaluate(([k, id]) => sessionStorage.setItem(k, JSON.stringify({ version: 1, documentId: id, input: null,
      stale: { baseVersion: '0', fields: { title: 'K 오래된 제목', body: 'K 오래된 이전 본문' }, at: '2026-11-20T00:00:00.000Z' } })), [recoveryPrefix + docId(entryK), docId(entryK)])
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workK)
    assert.match(await alertsText(), /이 탭에 임시 보관한 이전 본문이 있어요/)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('K 생성 중 새 입력')
    await waitTitle(/초안을 만들었어요/)
    const jobK = latestJob(entryK)
    assert.match(await jobText(), /편집 칸에는 저장하지 않은 입력을 그대로 두었어요/)
    await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), 'K 생성 중 새 입력', '이전 본문 자리가 차 있어 편집 칸 입력을 옮기지 않음')
    assert.equal(entryK.document.currentRevisionId, jobK.result.resourceIds.contentRevisionId)
    assert.match(await alertsText(), /편집 칸의 저장하지 않은 입력은 그대로 두었어요/)
    assert.match(await alertsText(), new RegExp(aiTitle(jobK)))
    rec = await recovery(entryK)
    assert.deepEqual({ input: rec.input.fields.body, inputBase: rec.input.baseVersion, stale: rec.stale.fields.body }, { input: 'K 생성 중 새 입력', inputBase: '1', stale: 'K 오래된 이전 본문' })
    assert.equal(await button('편집 칸을 서버 글로 바꾸기').isDisabled(), true)
    // 새로고침해도 둘 다 남고 behind 안내가 유지된다(보관한 입력 시작 version 1 ≠ 문서 version 2).
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), 'K 생성 중 새 입력')
    assert.match(await alertsText(), /이전 버전의 글에서 시작했고/)
    assert.match(await alertsText(), /K 오래된 이전 본문/)
    await button('이전 본문 버리기').click()
    await button('편집 칸을 서버 글로 바꾸기').click()
    assert.equal(await bodyField().inputValue(), aiBody(jobK))
    rec = await recovery(entryK)
    assert.deepEqual({ input: rec.input, stale: rec.stale.fields.body }, { input: null, stale: 'K 생성 중 새 입력' })
    assert.equal(posts(entryK).length, 0)
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS B11 기존 이전 본문 + 새 미저장 입력: 둘 다 보존(덮어쓰기·삭제 없음), 새로고침 유지, 정리 뒤 서버 글로 바꾸기')

    // ── C 12·14~19. 생성 중 직접 저장 → 이력에만(현재 글 유지), 초안 보기(EP-WR-07, 변경 없음), 이 초안 쓰기(EP-WR-09, 새 행 없음), no-op ──
    const workH = addWork(4, {})
    const entryH = addDocument(workH, { revisions: [{ title: 'H 소개글', body: 'H 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workH)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('H 생성 중 저장')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'H saved')
    await waitTitle(/초안을 만들었어요/)
    const jobH = latestJob(entryH)
    const draftH = jobH.result.resourceIds.contentRevisionId
    assert.match(await jobText(), /작업 중 글이나 입력이 바뀌어 새 초안은 기록에만 남겼어요/)
    assert.notEqual(entryH.document.currentRevisionId, draftH)
    await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), 'H 생성 중 저장', '저장한 글 유지')
    assert.match(await alertsText(), /작업 중 글이나 입력이 바뀌어 새 초안은 기록에만 남겼어요/)
    assert.doesNotMatch(await alertsText(), /본문 저장을 멈췄어요/)
    const before = JSON.stringify(entryH)
    await button('초안 보기').click()
    await draftDialog().waitFor()
    await until(async () => /모의 생성 본문/.test(await draftDialog().innerText()), 'preview loaded')
    assert.deepEqual(revisionGets.at(-1), { id: docId(entryH), revisionId: draftH })
    assert.match(await draftDialog().innerText(), /v3 · AI 초안/)
    assert.match(await draftDialog().innerText(), /버전 기록에만 있음/)
    assert.equal(JSON.stringify(entryH), before, '미리보기는 서버를 바꾸지 않음')
    assert.equal(puts(entryH).length, 0)
    await inDraft('닫기').click()
    assert.equal(await bodyField().inputValue(), 'H 생성 중 저장', '미리보기는 편집 칸을 바꾸지 않음')
    await button('이 초안 쓰기').click()
    await draftDialog().waitFor()
    await until(async () => (await inDraft('이 초안 쓰기').count()) > 0, 'select button')
    const versionBefore = entryH.document.version
    const rowsBefore = entryH.revisions.length
    await inDraft('이 초안 쓰기').click()
    await until(async () => (await draftDialog().count()) === 0, 'selected')
    assert.deepEqual(puts(entryH)[0].body, { expectedVersion: versionBefore, contentRevisionId: draftH }, '문서 version과 버전 ID를 구분')
    assert.equal(entryH.document.currentRevisionId, draftH)
    assert.equal(entryH.revisions.length, rowsBefore, '선택은 새 버전 행을 만들지 않음')
    assert.equal(await bodyField().inputValue(), aiBody(jobH))
    assert.match(await alertsText(), /기록에 남은 AI 초안\(v3\)을 현재 글로 골라 편집 칸에 채웠어요/)
    assert.match(await status(), /현재 글로 골랐어요/)
    assert.equal(posts(entryH).length, 1, '선택에 EP-WR-08 없음(앞의 직접 저장 1건뿐)')
    // 18·20·21. 계약 직접 확인: 같은 버전 no-op, 다른 문서의 버전 404, 직접 수정본 422
    const direct = await page.evaluate(async ([doc, version, draft, other, manual]) => {
      const api = await import('/src/services/api/productDescriptions.js')
      const client = await import('/src/services/api/client.js'); const transport = { getJson: p => client.getJson(p), sendJson: (m, p, b, o) => client.sendJson(m, p, b, o) } // UI-5B: 인증 병합 뒤 API 함수의 첫 인자(transport)
      const attempt = async (fn) => { try { const d = await fn(); return d.document.version } catch (e) { return e.status ?? e.kind } }
      return { noop: await attempt(() => api.selectGeneratedRevision(transport, doc, version, draft)), otherDoc: await attempt(() => api.selectGeneratedRevision(transport, doc, version, other)),
        manual: await attempt(() => api.selectGeneratedRevision(transport, doc, version, manual)) }
    }, [docId(entryH), entryH.document.version, draftH, entryA.revisions[0].contentRevisionId, entryH.revisions[0].contentRevisionId])
    assert.deepEqual(direct, { noop: entryH.document.version, otherDoc: 404, manual: 422 })
    assert.equal(entryH.revisions.length, rowsBefore)
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS C12·14~21 생성 중 저장 → 이력에만·현재 글 유지, 초안 보기(EP-WR-07, 변경 없음), 이 초안 쓰기(EP-WR-09, 새 행·EP-WR-08 없음), no-op·다른 문서 404·직접 수정본 422')

    // ── C 미저장 입력이 있을 때 고르기: 저장 후 고르기(저장 응답의 최신 version 사용) / 저장하지 않고 고르기(입력은 이전 본문) ──
    const workS = addWork(5, {})
    const entryS = addDocument(workS, { revisions: [{ title: 'S 소개글', body: 'S 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workS)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    serverSave(entryS, 'S 다른 탭', 'S 다른 탭 본문')
    await waitTitle(/초안을 만들었어요/)
    const jobS = latestJob(entryS)
    await inJob('확인').click()
    // 13. 다른 탭이 저장 → 초안은 이력에만, 화면 기준이 오래돼 저장을 멈춤 → 최신 본문 불러오기
    assert.match(await alertsText(), /다른 곳에서 이 상품 소개글이 바뀌었어요/)
    assert.match(await alertsText(), /기록에만 남겼어요/)
    assert.equal(await bodyField().inputValue(), 'S 저장 본문', '다른 탭의 글을 자동으로 넣지 않음')
    await button('최신 본문 불러오기').click()
    await until(async () => (await bodyField().inputValue()) === 'S 다른 탭 본문', 'S reload')
    assert.match(await alertsText(), /기록에만 남겼어요/, '이력 초안 안내는 불러온 뒤에도 남음')
    await bodyField().fill('S 고친 본문')
    await button('이 초안 쓰기').click()
    await until(async () => (await inDraft('고친 본문 저장 후 이 초안 쓰기').count()) > 0, 'dirty options')
    await inDraft('고친 본문 저장 후 이 초안 쓰기').click()
    await until(async () => (await draftDialog().count()) === 0, 'saved then selected')
    assert.equal(posts(entryS).at(-1).body.body, 'S 고친 본문')
    assert.equal(puts(entryS)[0].body.expectedVersion, '3', '저장 응답의 최신 문서 version으로 선택')
    assert.equal(entryS.document.currentRevisionId, jobS.result.resourceIds.contentRevisionId)
    assert.equal(await bodyField().inputValue(), aiBody(jobS))
    assert.equal(entryS.revisions.find(r => r.revisionNo === 4).body, 'S 고친 본문', '저장한 글은 버전 기록에 남음')
    console.log('PASS B13·C 다른 탭 저장 → 이력에만·저장 멈춤·불러오기, 미저장 입력은 저장 후 고르기(최신 version)')

    // ── C 22·23. 선택 중 version 충돌(입력 유지), 선택 응답 유실 → 다시 보내지 않고 EP-WR-03으로 확인, 재조회도 실패하면 다시 확인하기 ──
    const workV = addWork(6, {})
    const entryV = addDocument(workV, { revisions: [{ title: 'V 소개글', body: 'V 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workV)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('V 생성 중 저장')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'V saved')
    await waitTitle(/초안을 만들었어요/)
    const jobV = latestJob(entryV)
    await inJob('초안 보기').click()
    await until(async () => (await inDraft('이 초안 쓰기').count()) > 0, 'V preview')
    serverSave(entryV, 'V 다른 탭', 'V 다른 탭 본문')
    await inDraft('이 초안 쓰기').click()
    await until(async () => /먼저 바뀌어 초안을 고르지 않았어요/.test(await draftDialog().innerText()), 'select conflict')
    assert.equal(entryV.document.currentRevisionId, entryV.revisions.at(-1).contentRevisionId, '충돌이면 서버 그대로')
    await inDraft('닫기').click()
    assert.equal(await bodyField().inputValue(), 'V 생성 중 저장', '충돌 뒤 입력 유지')
    assert.match(await alertsText(), /먼저 저장됐어요/)
    assert.equal(await button('이 초안 쓰기').isDisabled(), true, '저장을 멈춘 동안 고를 수 없음')
    await button('최신 본문 불러오기').click()
    await until(async () => (await bodyField().inputValue()) === 'V 다른 탭 본문', 'V reload')
    // 23. 응답 유실: 서버는 반영했지만 응답이 끊김 → 같은 PUT을 다시 보내지 않고 EP-WR-03으로 확인
    faults.select = 'commitThenAbort'
    await button('이 초안 쓰기').click()
    await until(async () => (await inDraft('이 초안 쓰기').count()) > 0, 'V preview 2')
    const putsBefore = puts(entryV).length
    await inDraft('이 초안 쓰기').click()
    await until(async () => (await draftDialog().count()) === 0, 'verified by reread')
    assert.equal(puts(entryV).length, putsBefore + 1, '선택 요청은 한 번만')
    assert.equal(await bodyField().inputValue(), aiBody(jobV))
    // 재조회도 실패: '골랐는지 다시 확인하기'(재조회만)
    const workW = addWork(7, {})
    const entryW = addDocument(workW, { revisions: [{ title: 'W 소개글', body: 'W 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workW)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('W 생성 중 저장')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'W saved')
    await waitTitle(/초안을 만들었어요/)
    await inJob('초안 보기').click()
    await until(async () => (await inDraft('이 초안 쓰기').count()) > 0, 'W preview')
    faults.select = 'abort'
    faults.detail.push('network')
    await inDraft('이 초안 쓰기').click()
    await until(async () => (await inDraft('골랐는지 다시 확인하기').count()) > 0, 'unknown select')
    assert.match(await draftDialog().innerText(), /같은 요청을 다시 보내지 않았어요/)
    const wPuts = puts(entryW).length
    await inDraft('골랐는지 다시 확인하기').click()
    await until(async () => /고르지 않았어요/.test(await draftDialog().innerText()), 'not selected after recheck')
    assert.equal(puts(entryW).length, wPuts, '다시 확인은 EP-WR-03만')
    assert.equal(await bodyField().inputValue(), 'W 생성 중 저장')
    await inDraft('이 초안 쓰기').click()
    await until(async () => (await draftDialog().count()) === 0, 'W selected')
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS C22·23 선택 중 version 충돌(입력 유지·저장 멈춤), 응답 유실 → EP-WR-03 확인(재전송 없음), 재조회 실패 → 골랐는지 다시 확인하기')

    // ── D 24·25·29. 입력 변경 → 이력에만 + sourceChanged 안내(조회 때 최신 값), 상품 변경 → 이력에만·고르기 막음 ──
    const workP = addWork(8, {})
    const entryP = addDocument(workP, { revisions: [{ title: 'P 소개글', body: 'P 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workP)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    workP.context = '바뀐 이야기'
    await waitTitle(/초안을 만들었어요/)
    const jobP = latestJob(entryP)
    assert.match(await jobText(), /기록에만 남겼어요/)
    assert.match(await jobText(), /입력이 바뀌기 전에 만든 초안이에요/)
    await inJob('초안 보기').click()
    await until(async () => /입력이 바뀌기 전에 만든 초안이에요/.test(await draftDialog().innerText()), 'source changed in preview')
    await inDraft('닫기').click()
    // 입력을 되돌리면 서버의 sourceChanged가 false가 되고, 다시 볼 때 최신 값을 쓴다.
    workP.context = '전하고 싶은 이야기 8'
    await button('초안 보기').click()
    await until(async () => /모의 생성 본문/.test(await draftDialog().innerText()), 'preview 2')
    assert.doesNotMatch(await draftDialog().innerText(), /입력이 바뀌기 전에 만든 초안이에요/)
    workP.context = '다시 바뀐 이야기'
    await inDraft('닫기').click()
    await button('이 초안 쓰기').click()
    await until(async () => /입력이 바뀌기 전에/.test(await draftDialog().innerText()), 'preview 3')
    await inDraft('이 초안 쓰기').click()
    await until(async () => (await draftDialog().count()) === 0, 'P selected')
    assert.match(await page.locator('main').innerText(), /현재 글\(v2\)은 AI 초안이에요\..*입력이 바뀌기 전에 만든 초안이에요/s)
    assert.equal(entryP.document.currentRevisionId, jobP.result.resourceIds.contentRevisionId)
    // 29. 생성 중 작업 상품 변경 → 이력에만, 상품 안내·편집 잠금, 고르기 막음
    const workQ = addWork(9, {})
    const entryQ = addDocument(workQ, { revisions: [{ title: 'Q 소개글', body: 'Q 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workQ)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    workQ.productId = otherProductId
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    assert.equal(entryQ.document.currentRevisionId, entryQ.revisions[0].contentRevisionId)
    assert.equal(await bodyField().getAttribute('readonly'), '', '상품이 바뀐 문서는 편집 잠금')
    assert.match(await alertsText(), /이전에 고른 상품/)
    assert.equal(await button('이 초안 쓰기').isDisabled(), true, '상품이 바뀐 작업은 안내에서도 고를 수 없음')
    await button('초안 보기').click()
    await until(async () => (await inDraft('이 초안 쓰기').count()) > 0, 'Q preview')
    assert.equal(await inDraft('이 초안 쓰기').isDisabled(), true)
    assert.match(await draftDialog().innerText(), /상품이 바뀐 작업이라 초안을 고를 수 없어요/)
    await inDraft('닫기').click()
    assert.equal(puts(entryQ).length, 0)
    workQ.productId = productId
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS D24·25·29 입력 변경 → 이력에만·sourceChanged 안내(조회 때 최신 값), 상품 변경 → 이력에만·편집 잠금·고르기 막음')

    // ── D 26·27·28. 확정본 보존(DRAFT_WITH_CONFIRMED_VERSION), FAILED·CANCELLED는 기존 글·입력 유지 ──
    const workF = addWork(10, {})
    const entryF = addDocument(workF, { revisions: [{ title: 'F 확정 제목', body: 'F 확정 본문' }], confirmed: 0 })
    const confirmedF = { ...entryF.revisions[0] }
    await page.goto(BASE + '/work/projects/' + workF.workProjectId)
    await page.getByRole('heading', { level: 1, name: '작업을 저장했어요.' }).waitFor()
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading('본문을 작성해 볼까요?')
    await draft().click()
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    const jobF = latestJob(entryF)
    await until(async () => (await bodyField().inputValue()) === aiBody(jobF), 'F applied')
    assert.equal(entryF.document.confirmedRevisionId, confirmedF.contentRevisionId)
    assert.deepEqual(entryF.revisions[0], confirmedF, '확정본·confirmedAt 그대로')
    assert.match(await page.locator('main').innerText(), /확정본 뒤에 고친 글 있음/)
    assert.match(await page.locator('main').innerText(), /확정본\s*v1/)
    assert.match(await page.locator('main').innerText(), /확정본 v1은 그대로 보관돼 있어요/)
    // 27. FAILED
    nextPlan = ['RUNNING', { fail: 'INVALID_AI_OUTPUT' }]
    await bodyField().fill('F 실패 동안 입력')
    await draft().click()
    await button('저장하지 않고 초안 받기').click()
    await waitTitle(/초안을 만들지 못했어요/)
    await inJob('닫기').click()
    assert.equal(await bodyField().inputValue(), 'F 실패 동안 입력')
    assert.equal(entryF.document.currentRevisionId, jobF.result.resourceIds.contentRevisionId)
    assert.equal(entryF.revisions.length, 2, '실패는 버전 없음')
    // 28. CANCELLED
    nextPlan = ['RUNNING', 'HOLD']
    await draft().click()
    await button('저장하지 않고 초안 받기').click()
    await waitTitle(/초안을 만들고 있어요/)
    await inJob('결과 적용 중단').click()
    await waitTitle(/결과 적용을 중단했어요/)
    await inJob('닫기').click()
    assert.equal(await bodyField().inputValue(), 'F 실패 동안 입력')
    assert.equal(entryF.revisions.length, 2, '중단은 버전 없음')
    assert.equal(entryF.document.confirmedRevisionId, confirmedF.contentRevisionId)
    assert.doesNotMatch(await alertsText(), /기록에만 남겼어요|편집 칸에 채웠어요/)
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS D26·27·28 확정본·confirmedAt 보존(DRAFT_WITH_CONFIRMED_VERSION), FAILED·CANCELLED는 글·입력·확정본 유지')

    // ── E 30·31. 결과 재조회와 직접 저장 경쟁: 저장 응답 전에 도착한 결과는 저장 뒤 처리, 오래된 재조회 응답은 최신 기준을 덮지 않음 ──
    const workR = addWork(11, {})
    const entryR = addDocument(workR, { revisions: [{ title: 'R 소개글', body: 'R 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workR)
    await draft().click()
    await waitTitle(/초안을 만들고 있어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('R 저장 중 결과 도착')
    faults.rev = { holdResponse: gate() }
    await saveNow()
    await until(async () => posts(entryR).length === 1 && entryR.document.version === '2', 'R save applied on server')
    latestJob(entryR).plan = ['SUCCEEDED']
    await waitTitle(/초안을 만들었어요/)
    await sleep(300)
    release()
    await until(async () => /저장했어요/.test(await status()), 'R saved')
    await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), 'R 저장 중 결과 도착')
    assert.doesNotMatch(await alertsText(), /본문 저장을 멈췄어요/, '저장 뒤 처리해 오래된 기준으로 판정하지 않음')
    assert.match(await alertsText(), /기록에만 남겼어요/)
    // 31. 오래된 재조회 응답: 저장 전의 문서가 늦게 도착해도 저장한 글을 덮지 않는다.
    const workO = addWork(12, {})
    const entryO = addDocument(workO, { revisions: [{ title: 'O 소개글', body: 'O 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workO)
    const staleDetail = detail(entryO)
    await draft().click()
    await waitTitle(/초안을 만들고 있어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('O 저장한 글')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'O saved')
    faults.detail.push({ stale: staleDetail })
    latestJob(entryO).plan = ['SUCCEEDED']
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), 'O 저장한 글')
    assert.doesNotMatch(await alertsText(), /본문 저장을 멈췄어요/)
    assert.match(await alertsText(), /기록에만 남겼어요/)
    await bodyField().fill('O 다시 저장')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'O saved again')
    assert.equal(posts(entryO).at(-1).body.expectedVersion, '2', '최신 기준 version으로 저장')
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS E30·31 결과 재조회·직접 저장 경쟁(저장 뒤 판정), 오래된 재조회 응답이 최신 기준을 덮지 않음')

    // ── W1-4-5-A G1. 이력 초안 고르기(EP-WR-09) 처리 중에 다른 작업의 결과 재조회(같은 version)가 도착 ──
    // 저장·고르기 중 도착한 결과를 고르기 뒤에 판정하지 않으면(deferral 제거 mutation) 재조회가 같은 version의 새 기준 객체로 바꿔,
    // 서버에서 성공한 고르기가 화면에 반영되지 않는다(대화상자가 그대로, 편집 칸·version이 이전 글 → 다음 저장이 409).
    const workG = addWork(17, {})
    const entryG = addDocument(workG, { revisions: [{ title: 'G 소개글', body: 'G 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workG)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('G 생성 중 저장')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'G saved')
    const jobG1 = latestJob(entryG)
    jobG1.plan = ['SUCCEEDED']
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    const draftG1 = jobG1.result.resourceIds.contentRevisionId
    assert.notEqual(entryG.document.currentRevisionId, draftG1, 'G1 초안은 기록에만')
    assert.equal(entryG.document.version, '2')
    // 두 번째 작업: 결과가 기록에만 남도록(B13.6 조건 불충족) 모의 서버의 접수 version을 바꾼다. 결과 적용은 문서 version을 바꾸지 않는다.
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    const jobG2 = latestJob(entryG)
    assert.notEqual(jobG2.aiJobId, jobG1.aiJobId)
    jobG2.expectedVersion = 'history-only'
    // 새 초안을 요청하면 앞 작업의 결과 안내는 내려간다. 버전 기록(EP-WR-06)의 AI 초안(G1) ‘내용 보기’로 연다.
    await page.getByRole('button', { name: '버전 기록 보기' }).click()
    await page.getByRole('button', { name: 'v3 내용 보기' }).click()
    const historyDialog = () => page.getByRole('dialog', { name: '저장된 버전 보기' })
    await until(async () => (await historyDialog().count()) > 0 && (await historyDialog().innerText()).includes(aiBody(jobG1)), 'G1 draft from history')
    await until(async () => (await button('이 초안 쓰기', historyDialog()).count()) > 0 && !(await button('이 초안 쓰기', historyDialog()).isDisabled()), 'G select ready')
    faults.select = { holdRequest: gate() }
    const putsG = puts(entryG).length
    await button('이 초안 쓰기', historyDialog()).click()
    await until(async () => puts(entryG).length === putsG + 1, 'G select sent')
    const gReadsBefore = log.filter(e => e.method === 'GET' && e.path === '/api/documents/' + docId(entryG)).length
    jobG2.plan = ['SUCCEEDED']
    await until(async () => jobG2.status === 'SUCCEEDED', 'G2 done')
    await until(async () => log.filter(e => e.method === 'GET' && e.path === '/api/documents/' + docId(entryG)).length > gReadsBefore, 'G2 refresh read (same version as the screen)')
    await sleep(500)
    assert.equal(entryG.document.version, '2', '고르기 반영 전 재조회는 같은 version')
    release()
    await until(async () => (await bodyField().inputValue()) === aiBody(jobG1), 'selected draft fills the editor')
    assert.equal(await historyDialog().count(), 0, '고르기 성공 뒤 미리보기 닫힘')
    assert.equal(entryG.document.currentRevisionId, draftG1)
    assert.equal(entryG.document.version, '3')
    if (await jobDialog().count()) await inJob('확인').click()
    // 고르기 뒤에 판정한 G2 결과는 기록에만 남은 초안 안내로 바뀐다(G2는 현재 글이 아님). 저장 멈춤 없음.
    assert.match(await alertsText(), /새 초안은 기록에만 남겼어요/)
    assert.doesNotMatch(await alertsText(), /본문 저장을 멈췄어요/)
    await bodyField().fill(aiBody(jobG1) + ' 고른 뒤 고침')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'G saved after select')
    assert.equal(posts(entryG).at(-1).body.expectedVersion, '3', '고른 뒤의 version으로 저장(409 없음)')
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS G1 이력 초안 고르기 중 다른 작업 결과 재조회(같은 version) 도착: 고르기 결과 반영·version 3으로 이어 저장(저장·고르기 중 결과는 그 뒤 판정)')

    // ── W1-4-5-A G2. 3→4 다시 진입(EP-WR-12) 응답이 늦게 오는 동안 AI 초안이 현재 글로 반영 → 늦은 진입 응답(오래된 version)이 편집 칸·기준을 되돌리지 않음 ──
    const workN = addWork(18, {})
    const entryN = addDocument(workN, { revisions: [{ title: 'N 소개글', body: 'N 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workN)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await button('이전으로').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    faults.prepare = { hold: gate() }
    await button('본문 작성하기').click()
    await until(async () => preparePosts.includes(workN.workProjectId), 'P prepare sent')
    const jobN = latestJob(entryN)
    jobN.plan = ['SUCCEEDED']
    await waitTitle(/초안을 만들었어요/)
    await until(async () => /편집 칸에 새 초안을 채웠어요/.test(await jobText()), 'P draft applied while entry pending')
    assert.equal(entryN.document.version, '2')
    release()
    await heading('본문을 작성해 볼까요?')
    await sleep(300)
    if (await jobDialog().count()) await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), aiBody(jobN), '늦게 온 진입 응답(v1)이 반영된 초안(v2)을 되돌리지 않음')
    assert.equal(await titleField().inputValue(), aiTitle(jobN))
    assert.match(await page.locator('main').innerText(), /현재 글\s*v2 · AI 초안/)
    await bodyField().fill(aiBody(jobN) + ' 다듬음')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'P saved')
    assert.equal(posts(entryN).at(-1).body.expectedVersion, '2', '최신 기준 version으로 저장(409 없음)')
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS G2 3→4 진입 응답이 늦게 와도(오래된 version) 반영된 AI 초안·기준 version을 되돌리지 않음')

    // ── W1-4-5-A G3. 직접 저장 요청이 서버에 닿기 전에 AI 초안이 현재 글이 됨 → 저장 409 뒤 결과 판정 ──
    // 저장 중 도착한 결과는 저장이 끝난 뒤 판정한다: 편집 칸에는 사용자가 고친 입력이 그대로 있고(충돌 안내 + 최신 본문을 불러오라는 안내),
    // ‘최신 본문 불러오기’에서 초안을 채우고 고친 입력은 이전 본문으로 남는다. 판정하지 않고 곧바로 반영하면 초안 반영 안내와 ‘다른 곳에서 먼저 저장’ 충돌이 함께 보인다.
    const workU = addWork(19, {})
    const entryU = addDocument(workU, { revisions: [{ title: 'U 소개글', body: 'U 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workU)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('U 고친 입력')
    faults.rev = { holdRequest: gate() }
    await saveNow()
    await until(async () => posts(entryU).length === 1, 'Q save sent')
    const jobU = latestJob(entryU)
    jobU.plan = ['SUCCEEDED']
    await until(async () => jobU.status === 'SUCCEEDED' && entryU.document.currentRevisionId === jobU.result.resourceIds.contentRevisionId, 'Q draft current on server first')
    await waitTitle(/초안을 만들었어요/)
    await sleep(500)
    release()
    await until(async () => /다른 탭이나 기기에서 이 상품 소개글이 먼저 저장됐어요/.test(await alertsText()), 'Q conflict')
    await sleep(300)
    if (await jobDialog().count()) await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), 'U 고친 입력', '저장 뒤 판정: 고친 입력은 편집 칸에 그대로')
    assert.match(await alertsText(), /새 AI 초안이 서버의 현재 글로 저장됐어요/)
    assert.doesNotMatch(await alertsText(), /편집 칸에 채웠어요/)
    assert.equal(entryU.revisions.filter(r => r.sourceType === 'MANUAL_EDIT').length, 1, '409라 새 MANUAL_EDIT 없음')
    await button('최신 본문 불러오기').click()
    await until(async () => (await bodyField().inputValue()) === aiBody(jobU), 'Q draft after reload')
    assert.equal((await recovery(entryU)).stale.fields.body, 'U 고친 입력', '고친 입력은 이전 본문으로')
    assert.doesNotMatch(await alertsText(), /먼저 저장됐어요/)
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS G3 저장 요청 전에 AI 초안이 현재 글이 된 경쟁: 409 뒤 판정(고친 입력 편집 칸 유지·대기 안내), 최신 본문 불러오기로 초안 반영·고친 입력 이전 본문')

    // ── E 32·33·34. 재조회 실패 → 다시 불러오기로 반영, 새로고침 뒤 추적 작업 종료 반영(복구 입력은 이전 본문), 같은 결과 반복 처리 안전 ──
    const workT = addWork(13, {})
    const entryT = addDocument(workT, { revisions: [{ title: 'T 소개글', body: 'T 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workT)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('T 새로고침 전 입력')
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), 'T 새로고침 전 입력', '새로고침 뒤 미저장 입력 복구')
    const jobT = latestJob(entryT)
    jobT.plan = ['SUCCEEDED']
    faults.detail.push('network')
    await waitTitle(/최신 소개글을 불러오지 못했어요/)
    assert.equal(jobT.status, 'SUCCEEDED', '재조회 실패여도 작업 성공 유지')
    await inJob('닫기').click()
    assert.match(await alertsText(), /서버의 최신 상품 소개글을 확인하지 못해/)
    const tPosts = posts(entryT).length
    await saveNow().catch(() => {})
    await sleep(300)
    assert.equal(posts(entryT).length, tPosts, '확인 전에는 오래된 기준으로 저장하지 않음')
    // ‘최신 본문 불러오기’: 작업이 끝난 뒤 읽은 서버 글로 다시 판정해 반영한다.
    await button('최신 본문 불러오기').click()
    await until(async () => (await bodyField().inputValue()) === aiBody(jobT), 'T applied after reload')
    assert.match(await alertsText(), /이 탭에 임시 보관한 이전 본문이 있어요/)
    assert.equal((await recovery(entryT)).stale.fields.body, 'T 새로고침 전 입력')
    // 34. 다른 화면에 갔다 와도(같은 결과를 다시 받아도) 입력을 다시 옮기거나 새 버전을 만들지 않는다.
    const recBefore = JSON.stringify((await recovery(entryT)).stale)
    const rowsT = entryT.revisions.length
    await spaGo('/work', null)
    await page.getByRole('heading', { level: 1 }).first().waitFor()
    await spaGo('/work/projects/' + workT.workProjectId)
    await sleep(500)
    assert.equal(await bodyField().inputValue(), aiBody(jobT))
    assert.equal(JSON.stringify((await recovery(entryT)).stale), recBefore)
    assert.equal(entryT.revisions.length, rowsT)
    assert.equal(posts(entryT).length, tPosts)
    assert.doesNotMatch(await alertsText(), /기록에만 남겼어요/)
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    await sleep(500)
    assert.equal(JSON.stringify((await recovery(entryT)).stale), recBefore, '새로고침 뒤 같은 결과 다시 처리해도 그대로')
    assert.equal(entryT.revisions.length, rowsT)
    console.log('PASS E32·33·34 재조회 실패(작업 성공 유지·저장 멈춤)·다시 불러오기 반영, 새로고침 뒤 종료 반영·복구 입력 보존, 같은 결과 반복 처리 안전')

    // ── E 35·36. 작업 A·B 분리, 화면 이탈 뒤 이전 작업 응답이 다른 문서에 반영되지 않음 ──
    const workX = addWork(14, { title: '작업 X' })
    const entryX = addDocument(workX, { revisions: [{ title: 'X 소개글', body: 'X 저장 본문' }] })
    const workY = addWork(15, { title: '작업 Y' })
    const entryY = addDocument(workY, { revisions: [{ title: 'Y 소개글', body: 'Y 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'HOLD']
    await openWork(workX)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await spaGo('/work/projects/' + workY.workProjectId)
    await bodyField().fill('Y 입력')
    const jobX = latestJob(entryX)
    jobX.plan = ['RUNNING', 'SUCCEEDED']
    await until(async () => jobX.status === 'SUCCEEDED', 'X done while on Y', 20000)
    await sleep(800)
    assert.equal(await bodyField().inputValue(), 'Y 입력', 'X 결과가 Y 편집 칸에 반영되지 않음')
    assert.equal(await jobDialog().count(), 0, 'Y 화면에 X 대화상자 없음')
    assert.equal(entryY.revisions.length, 1)
    assert.equal(JSON.parse(await page.evaluate(k => sessionStorage.getItem(k), recoveryPrefix + docId(entryY))).input.fields.body, 'Y 입력')
    assert.equal(await page.evaluate(k => sessionStorage.getItem(k), recoveryPrefix + docId(entryX)), null)
    await spaGo('/work/projects/' + workX.workProjectId)
    await until(async () => (await bodyField().inputValue()) === aiBody(jobX), 'X shows its draft on return')
    assert.equal(await page.evaluate(k => sessionStorage.getItem(k), generationPrefix + docId(entryY)), null)
    console.log('PASS E35·36 작업·문서 A·B 분리, 다른 화면에서 끝난 작업이 그 문서에만 반영')

    // ── 결과 관계 검증: 다른 작업의 버전은 미리보기에 보이지 않음 ──
    const workZ = addWork(16, {})
    const entryZ = addDocument(workZ, { revisions: [{ title: 'Z 소개글', body: 'Z 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workZ)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('Z 저장')
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'Z saved')
    await waitTitle(/초안을 만들었어요/)
    faults.revision = 'otherJob'
    await inJob('초안 보기').click()
    await until(async () => /이 초안 작업의 결과가 아니라 보여드리지 않았어요/.test(await draftDialog().innerText()), 'other job rejected')
    assert.doesNotMatch(await draftDialog().innerText(), /모의 생성 본문/)
    assert.equal(await inDraft('이 초안 쓰기').count(), 0)
    await inDraft('다시 불러오기').click()
    await until(async () => /모의 생성 본문/.test(await draftDialog().innerText()), 'retry preview')
    // 키보드: 대화상자 안 초점, Esc 닫기
    assert.ok(await page.evaluate(() => !!document.activeElement?.closest('dialog')))
    await page.keyboard.press('Escape')
    await until(async () => (await draftDialog().count()) === 0, 'esc closes preview')
    assert.equal(puts(entryZ).length, 0)
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS 다른 작업의 버전은 반영·표시하지 않음, 미리보기 다시 불러오기·키보드 Esc')

    // ── 화면 폭(1440·768·390·320): 이력 초안 안내·미리보기 대화상자 가로 스크롤 없음 ──
    for (const [n, width] of [[30, 1440], [31, 768], [32, 390], [33, 320]]) {
      await page.setViewportSize({ width, height: 820 })
      const work = addWork(n, {})
      const entry = addDocument(work, { revisions: [{ title: '폭 ' + width, body: '폭 검증 본문' }] })
      nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
      await openWork(work)
      await draft().click()
      await waitTitle(/초안 요청을 접수했어요/)
      await inJob('닫고 계속 작성하기').click()
      serverSave(entry, '폭 다른 탭', '폭 다른 탭 본문 '.repeat(30))
      await waitTitle(/초안을 만들었어요/)
      await inJob('확인').click()
      await button('최신 본문 불러오기').click()
      await until(async () => /폭 다른 탭 본문/.test(await bodyField().inputValue()), 'width reload')
      await button('초안 보기').click()
      await until(async () => /모의 생성 본문/.test(await draftDialog().innerText()), 'width preview')
      const fit = await page.evaluate(() => {
        const d = [...document.querySelectorAll('dialog')].find(x => x.open).getBoundingClientRect()
        return { scroll: document.documentElement.scrollWidth <= window.innerWidth, inside: d.left >= 0 && d.right <= window.innerWidth + 0.5 }
      })
      assert.deepEqual(fit, { scroll: true, inside: true }, width + 'px')
      await inDraft('닫기').click()
    }
    console.log('PASS 1440/768/390/320px 이력 초안 안내·미리보기 가로 스크롤 없음')

    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS verify-results (모의 HTTP, 실제 AI 호출 0건)')
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exit(1) })
