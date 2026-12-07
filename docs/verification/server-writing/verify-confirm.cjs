// W1-4-3 상품 소개글 전체 버전 기록(EP-WR-06)·과거 버전 보기(EP-WR-07)·목록의 AI 초안 선택(EP-WR-09)과 4→5 내용 확인·5단계 확정(EP-WR-10)·6단계 최소 화면을
// 모의 HTTP로 확인한다(실제 서버·AI 호출 없음). 모의 서버는 B13.4 EP-WR-06(정렬 revisionNo DESC, page·size·confirmedOnly)과
// EP-WR-10 판정 순서(버전 소속 404 → 반복 응답 200 → version 409 → DOCUMENT_EMPTY → CURRENT_REVISION_CHANGED → 상품 409 → confirmedAt 최초 1회·확정 포인터 이동)를 따른다.
// AI 작업·EP-WR-03·07·08·09 모의는 verify-results.cjs와 같다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify-confirm.cjs
// W1-4-4 변경(의도된 화면 변경만 고침): 6단계 ‘파일로 받기’를 연결해 비활성·‘아직 연결하지 않았어요’ 단언을 활성으로, 7단계 요약의 ‘저장 버전’을 ‘확정 버전’으로 바꿨다(401행 부근).
const { BASE, launch, open, assert, until } = require('../server-products/common.cjs')
const { mockAuth, accountStoragePrefix } = require('../server-products/common.cjs') // UI-5B: 인증 병합 뒤 모의 계정·저장소 접두어
const { complete } = require('../server-entry/verify.cjs')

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
    let nextDocumentId = 8500n
    let nextRevisionId = 19500n
    let nextJobId = 9007199254741500n
    let clock = Date.parse(time)
    const now = () => new Date(clock += 1000).toISOString()
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254742900n + BigInt(n)), version: '3', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    const inputsOf = entry => { const w = works.get(entry.document.workProjectId); return w.context + '|' + w.productId }
    const revisionRow = (entry, title, body, extra = {}) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId,
      revisionNo: entry.revisions.length + 1, title, body, sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: null, createdAt: now(), ...extra })
    function addDocument(work, { revisions = [], confirmed = null } = {}) {
      const entry = { document: { contentDocumentId: String(nextDocumentId++), productId: work.productId, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
        currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, version: '0', createdAt: time, updatedAt: time }, revisions: [] }
      for (const r of revisions) entry.revisions.push(revisionRow(entry, r.title, r.body))
      if (entry.revisions.length) Object.assign(entry.document, { currentRevisionId: entry.revisions.at(-1).contentRevisionId, version: String(entry.revisions.length) })
      if (confirmed !== null) {
        entry.revisions[confirmed].confirmedAt = now()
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

    // ── 모의 AI 작업(verify-results.cjs와 같음) ──
    const jobs = new Map()
    const keys = new Map()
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
    }
    function createJob(entry, expectedVersion) {
      const job = { aiJobId: String(nextJobId++), productId: entry.document.productId, purpose: 'PRODUCT_DESCRIPTION', status: 'PENDING', simulated: true,
        modelName: 'depth-template-v1', errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: null, finishedAt: null,
        inputTokens: null, outputTokens: null, result: null, version: '0', createdAt: now(), updatedAt: now(),
        plan: [...nextPlan], documentId: entry.document.contentDocumentId, expectedVersion, currentRevisionId: entry.document.currentRevisionId, inputs: inputsOf(entry) }
      jobs.set(job.aiJobId, job)
      return job
    }
    // 이력에 이미 있는 AI 초안 행(끝난 작업)을 만든다. inputs를 다르게 주면 sourceChanged=true로 보인다.
    function addAiRow(entry, { current = false, inputs } = {}) {
      const job = createJob(entry, entry.document.version)
      Object.assign(job, { status: 'SUCCEEDED', plan: [], startedAt: now(), finishedAt: now(), inputs: inputs ?? inputsOf(entry) })
      const row = revisionRow(entry, 'AI 기록 초안 ' + job.aiJobId.slice(-3), 'AI 기록 본문 ' + job.aiJobId.slice(-3), { sourceType: 'AI_GENERATED', aiJobId: job.aiJobId })
      entry.revisions.push(row)
      job.result = { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: entry.document.contentDocumentId, contentRevisionId: row.contentRevisionId },
        url: '/api/documents/' + entry.document.contentDocumentId + '/revisions/' + row.contentRevisionId }
      if (current) { entry.document.currentRevisionId = row.contentRevisionId; bumpDoc(entry) }
      return row
    }

    const log = []
    const revisionPosts = []
    const selectPuts = []
    const confirmPuts = []
    const listGets = []
    const workPatches = []
    const unexpected = []
    const errors = []
    page.on('pageerror', err => errors.push(err.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    // detail: 다음 EP-WR-03 하나 'network' | { hold }. rev: 다음 EP-WR-08 하나 { holdResponse } | 'conflictFirst'.
    // list: 다음 EP-WR-06 하나 'network' | '500' | 'otherDoc' | { hold }.
    // confirm: 다음 EP-WR-10 하나 'abort' | '500' | '404' | 'CURRENT_REVISION_CHANGED' | 'DOCUMENT_EMPTY' | 'commitThenAbort' | 'commitThenSaveThenAbort' | { hold }
    const faults = { detail: [], rev: null, list: [], confirm: null }
    async function routeApi(route) {
      const req = route.request()
      const url = new URL(req.url())
      const path = url.pathname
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
      if (path === '/api/results') {
        if (method !== 'GET') unexpected.push(method + ' ' + path)
        return reply({ items: [], page: 0, size: 100, totalElements: '0', totalPages: 0, hasNext: false })
      }
      let m = path.match(/^\/api\/work-projects\/(\d+)$/)
      if (m && works.has(m[1]) && method === 'GET') return reply(works.get(m[1]))
      if (m && works.has(m[1]) && method === 'PATCH') {
        const work = works.get(m[1])
        const body = req.postDataJSON()
        workPatches.push(body)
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
      m = path.match(/^\/api\/documents\/(\d+)$/)
      if (m && method === 'GET') {
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        const fault = faults.detail.shift()
        if (fault === 'network') return route.abort('failed')
        if (fault?.hold) await fault.hold
        return reply(detail(entry))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions\/(\d+)$/)
      if (m && method === 'GET') {
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === m[2])
        if (!row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        return reply(revisionDto(entry, row))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions$/)
      if (m && method === 'GET') {
        const params = [...url.searchParams.keys()]
        assert.ok(params.every(k => ['page', 'size', 'confirmedOnly'].includes(k)) && new Set(params).size === params.length, 'EP-WR-06 query: ' + url.search)
        listGets.push({ id: m[1], search: url.search })
        const fault = faults.list.shift()
        if (fault === 'network') return route.abort('failed')
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        if (fault?.hold) await fault.hold
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        const pageNo = Number(url.searchParams.get('page') ?? 0)
        const size = Number(url.searchParams.get('size') ?? 20)
        const confirmedOnly = url.searchParams.get('confirmedOnly') === 'true'
        let rows = [...entry.revisions].sort((a, b) => b.revisionNo - a.revisionNo || (BigInt(b.contentRevisionId) > BigInt(a.contentRevisionId) ? 1 : -1))
        if (confirmedOnly) rows = rows.filter(r => r.confirmedAt)
        const totalPages = Math.ceil(rows.length / size)
        const items = rows.slice(pageNo * size, pageNo * size + size).map(r => revisionDto(entry, r))
        if (fault === 'otherDoc' && items.length) items[0] = { ...items[0], contentDocumentId: '1' }
        return reply({ items, page: pageNo, size, totalElements: String(rows.length), totalPages, hasNext: pageNo + 1 < totalPages })
      }
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        revisionPosts.push({ id: m[1], body })
        const entry = byDocument(m[1])
        const fault = faults.rev
        faults.rev = null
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
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === body.contentRevisionId)
        if (!entry || !row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        if (row.sourceType !== 'AI_GENERATED') return fail(422, 'REVISION_NOT_AI_GENERATED', 'AI 초안이 아니에요.')
        if (entry.document.currentRevisionId !== row.contentRevisionId) {
          entry.document.currentRevisionId = row.contentRevisionId
          bumpDoc(entry)
        }
        return reply(detail(entry))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/confirmation$/)
      if (m && method === 'PUT') {
        const body = req.postDataJSON()
        confirmPuts.push({ id: m[1], body, at: Date.now() })
        assert.deepEqual(Object.keys(body).sort(), ['contentRevisionId', 'expectedVersion'], 'ConfirmRevision은 두 필드만')
        const fault = faults.confirm
        faults.confirm = null
        if (fault?.hold) await fault.hold
        if (fault === 'abort') return route.abort('failed')
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        if (fault === '404') return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        if (fault === 'CURRENT_REVISION_CHANGED' || fault === 'DOCUMENT_EMPTY') return fail(409, fault, '확정할 수 없어요.')
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === body.contentRevisionId)
        if (!entry || !row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        const d = entry.document
        const repeat = d.currentRevisionId === row.contentRevisionId && d.confirmedRevisionId === row.contentRevisionId && row.confirmedAt
        if (!repeat) {
          if (body.expectedVersion !== d.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: d.version })
          if (!d.currentRevisionId) return fail(409, 'DOCUMENT_EMPTY', '확정할 글이 없어요.')
          if (body.contentRevisionId !== d.currentRevisionId) return fail(409, 'CURRENT_REVISION_CHANGED', '현재 글이 아니에요.')
          const work = works.get(d.workProjectId)
          if (d.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌었어요.', [], { documentProductId: d.productId, workProductId: work.productId })
          if (!row.confirmedAt) row.confirmedAt = now()
          d.confirmedRevisionId = row.contentRevisionId
          bumpDoc(entry)
        }
        if (fault === 'commitThenAbort') return route.abort('failed')
        if (fault === 'commitThenSaveThenAbort') { serverSave(entry, '확정 뒤 다른 탭 제목', '확정 뒤 다른 탭 본문'); return route.abort('failed') }
        return reply(detail(entry))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/generations$/)
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        const key = req.headers()['idempotency-key']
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
      // W2-5B·W3-2 시험 지원(기대값 불변): 5단계 검토 목록(EP-RV-02)·3단계 구성 제안(EP-WC-02) 조회는 빈 상태로 답한다(쓰기·AI 접수 아님).
      m = path.match(/^\/api\/documents\/(\d+)\/reviews$/)
      if (m && method === 'GET') {
        return reply({ items: [], page: Number(url.searchParams.get('page') || 0), size: Number(url.searchParams.get('size') || 20), totalElements: '0', totalPages: 0, hasNext: false })
      }
      m = path.match(/^\/api\/work-projects\/(\d+)\/composition-suggestions$/)
      if (m && method === 'GET' && works.has(m[1])) {
        return reply({ workProjectId: m[1], workVersion: works.get(m[1]).version, aiJobId: null, simulated: false, sourceChanged: false, createdAt: null, candidates: [] })
      }
      unexpected.push(method + ' ' + path)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())

    const button = (name, p = page) => p.getByRole('button', { name, exact: true })
    const h1 = () => page.locator('h1').innerText()
    const heading = (name) => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const openWork = async (work, name = step4) => { await page.goto(BASE + '/work/projects/' + work.workProjectId); await heading(name) }
    const titleField = () => page.getByLabel('소개글 제목', { exact: true })
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const status = () => page.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const back = () => page.locator('nav[aria-label="작업 단계 이동"] [data-direction=previous]')
    const draft = () => page.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ })
    const jobDialog = () => page.locator('dialog[aria-labelledby="job-title"]')
    const jobTitle = async () => (await jobDialog().count()) ? page.locator('#job-title').innerText() : ''
    const waitTitle = (pattern, timeout = 20000) => until(async () => pattern.test(await jobTitle()), 'job title ' + pattern, timeout)
    const inJob = name => jobDialog().getByRole('button', { name, exact: true })
    const versionDialog = () => page.getByRole('dialog', { name: '저장된 버전 보기' })
    const inVersion = name => versionDialog().getByRole('button', { name, exact: true })
    const historyToggle = () => page.getByRole('button', { name: /^버전 기록 (보기|닫기)$/ })
    const historyRows = () => page.locator('section[aria-label="버전 기록"] ol > li')
    const historyText = () => page.locator('section[aria-label="버전 기록"]').innerText()
    const mainText = () => page.locator('main').innerText()
    const docId = entry => entry.document.contentDocumentId
    const posts = entry => revisionPosts.filter(r => r.id === docId(entry))
    const confirms = entry => confirmPuts.filter(r => r.id === docId(entry))
    const lists = entry => listGets.filter(r => r.id === docId(entry))
    const latestJob = entry => [...jobs.values()].filter(j => j.documentId === docId(entry)).at(-1)
    const openHistory = async () => {
      if ((await historyToggle().innerText()) === '버전 기록 닫기') await historyToggle().click()
      await historyToggle().click()
      await until(async () => !/버전 기록을 불러오고 있어요/.test(await historyText()), 'history loaded')
    }
    const rowTexts = async () => historyRows().allInnerTexts()
    const spaGo = async (path, name = step4) => {
      await page.evaluate(p => { history.pushState({}, '', p); dispatchEvent(new PopStateEvent('popstate')) }, path)
      if (name) await heading(name)
    }
    const snapshot = entry => JSON.stringify({ d: entry.document, r: entry.revisions })

    // ── A1·A12. 빈 문서의 빈 목록(오류와 구분), 목록 조회 실패·재시도 ──
    const work1 = addWork(1, { title: '빈 문서 작업' })
    const entry1 = addDocument(work1)
    await openWork(work1)
    faults.list.push('500')
    await openHistory()
    assert.match(await historyText(), /버전 기록이 없다는 뜻은 아니에요/)
    assert.doesNotMatch(await historyText(), /아직 저장한 버전이 없어요/, '조회 실패를 빈 목록으로 보이지 않음')
    await button('버전 기록 다시 불러오기').click()
    await until(async () => /아직 저장한 버전이 없어요/.test(await historyText()), 'empty list')
    assert.equal(lists(entry1).at(-1).search, '?page=0&size=20', '기본 page·size, 정렬·confirmedOnly 파라미터 없음')
    await button('확정 이력').click()
    await until(async () => /아직 확정한 버전이 없어요/.test(await historyText()), 'empty confirmed list')
    assert.equal(lists(entry1).at(-1).search, '?page=0&size=20&confirmedOnly=true')
    faults.list.push('network')
    await button('전체 버전').click()
    await until(async () => /버전 기록이 없다는 뜻은 아니에요/.test(await historyText()), 'network failure shown')
    console.log('PASS A1·A12 빈 목록(전체·확정 이력) 표시, 500·통신 실패는 빈 목록이 아닌 오류와 다시 불러오기')

    // ── B16·B17. 빈 본문·제목 검사(EP-WR-08·10 없음) ──
    await next().click()
    await until(async () => /직접 본문을 작성하거나 초안을 받아주세요/.test(await mainText()), 'empty body message')
    assert.equal(await page.evaluate(() => document.activeElement?.id), 'work-document-body')
    await bodyField().fill('본문만 있음')
    await titleField().fill('   ')
    await next().click()
    await until(async () => /소개글 제목을 적어 주세요/.test(await mainText()), 'title error')
    assert.equal(await page.evaluate(() => document.activeElement?.id), 'work-document-title')
    assert.equal(posts(entry1).length + confirms(entry1).length, 0)
    assert.equal(await h1(), step4)
    console.log('PASS B16·B17 빈 본문(원본 문구)·빈 제목은 칸 오류와 초점, 저장·확정 요청 없음')

    // ── B18·B23·B24·C27·C29~31·C34·C35. 미저장 본문 저장 뒤 진입 → 상품 정보·읽기 전용 → 직접 작성본 최초 확정 → 6단계 → 7단계 ──
    await titleField().fill('첫 소개글 제목')
    await bodyField().fill('첫 소개글 본문\n둘째 줄')
    await next().click()
    await heading(step5)
    assert.equal(posts(entry1).length, 1, '미저장 본문은 EP-WR-08 한 번')
    assert.deepEqual(posts(entry1)[0].body, { expectedVersion: '0', title: '첫 소개글 제목', body: '첫 소개글 본문\n둘째 줄' })
    const main5 = await mainText()
    assert.match(main5, /상품 이름\s*서버 검증 상품/)
    assert.match(main5, /소재\s*금속/)
    assert.match(main5, /크기\s*입력하지 않았어요/, '크기 미입력은 채우지 않음')
    assert.match(main5, /가격\s*999,999,999,999원/, '가격은 10진 문자열 그대로(정밀도 손실 없음)')
    assert.match(main5, /입력하지 않은 경력·수상·효능·함량이 들어 있지 않은지 확인해 주세요/)
    assert.match(main5, /확인할 글\s*v1 · 직접 작성·수정/)
    assert.equal(await page.locator('main textarea, main input').count(), 0, '5단계는 읽기 전용')
    assert.equal(await page.locator('main article h2').innerText(), '첫 소개글 제목')
    assert.equal(await page.locator('main article p').innerText(), '첫 소개글 본문\n둘째 줄')
    assert.equal(await next().innerText(), '이 버전으로 확정하기')
    const rowsBefore = entry1.revisions.length
    await next().click()
    await heading(step6)
    assert.deepEqual(confirms(entry1)[0].body, { expectedVersion: '1', contentRevisionId: entry1.revisions[0].contentRevisionId })
    assert.equal(stateOf(entry1.document), 'CONFIRMED')
    assert.equal(entry1.document.confirmedRevisionId, entry1.document.currentRevisionId)
    const firstConfirmedAt = entry1.revisions[0].confirmedAt
    assert.ok(firstConfirmedAt)
    assert.equal(entry1.revisions.length, rowsBefore, '확정은 버전을 만들지 않음')
    assert.match(await status(), /확정했어요/)
    assert.ok(!(await page.getByRole('button', { name: /^파일로 받기/ }).isDisabled()), 'W1-4-4: 파일로 받기 연결')
    assert.ok(await page.getByRole('button', { name: /^판매 채널에 활용하기/ }).isDisabled())
    assert.equal(await page.getByRole('button', { name: /^저장하고 마치기/ }).getAttribute('aria-pressed'), 'true', '기본 선택은 저장하고 마치기')
    await next().click()
    await heading(step7)
    assert.match(await mainText(), /확정 버전\s*v1/)
    assert.ok(workPatches.every(b => b.step === undefined || b.step <= 3), 'D-WK-04 step ≤ 3')
    console.log('PASS B18·B23·B24·C27·C29~31·C34·C35 저장 뒤 확인(상품 정보·읽기 전용), 직접 작성본 확정(새 버전 없음·confirmedAt) → 6 → 7단계')

    // ── C32·B19. 같은 버전 반복 확정 no-op, 바뀐 것이 없으면 다시 저장하지 않음 ──
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading(step4)
    const versionBefore = entry1.document.version
    await next().click()
    await heading(step5)
    assert.equal(posts(entry1).length, 1, '현재 글과 같으면 EP-WR-08 없음')
    assert.match(await mainText(), /이 글은 이미 확정본이에요/)
    await next().click()
    await heading(step6)
    assert.equal(entry1.document.version, versionBefore, '반복 확정은 version 그대로')
    assert.equal(entry1.revisions[0].confirmedAt, firstConfirmedAt)
    console.log('PASS C32·B19 같은 글은 재저장 없음, 반복 확정 200(version·confirmedAt 그대로)')

    // ── F57. 확정 뒤 새로고침 → 7단계 ──
    await page.reload()
    await heading(step7)
    console.log('PASS F57 확정 뒤 새로고침하면 7단계')

    // ── E50~53·F58. 확정본 수정 → DRAFT_WITH_CONFIRMED_VERSION(4단계 복원) → 재확정(포인터만 이동, 이전 confirmedAt 보존) → 확정 이력 ──
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading(step4)
    await bodyField().fill('확정 뒤 고친 본문')
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /저장했어요/.test(await status()), 'saved after confirm')
    assert.equal(stateOf(entry1.document), 'DRAFT_WITH_CONFIRMED_VERSION')
    await page.reload()
    await heading(step4)
    assert.match(await mainText(), /확정본 v1은 그대로 보관돼 있어요/)
    await next().click()
    await heading(step5)
    assert.match(await mainText(), /지금 확정본 v1은 내용과 확정 시각 그대로 확정 이력에 남아요/)
    await next().click()
    await heading(step6)
    assert.equal(entry1.document.confirmedRevisionId, entry1.revisions[1].contentRevisionId)
    assert.equal(entry1.revisions[0].confirmedAt, firstConfirmedAt, '이전 확정본 confirmedAt 보존')
    assert.equal(entry1.revisions[0].body, '첫 소개글 본문\n둘째 줄')
    await back().click()
    await heading(step4)
    await openHistory()
    await button('확정 이력').click()
    await until(async () => (await historyRows().count()) === 2, 'confirmed history 2')
    const confirmedRows = await rowTexts()
    assert.match(confirmedRows[0], /v2[\s\S]*현재 글[\s\S]*최신 확정본/)
    assert.match(confirmedRows[1], /v1[\s\S]*과거 확정본/)
    assert.doesNotMatch(confirmedRows[1], /현재 글|최신 확정본/)
    console.log('PASS E50~53·F58 확정 뒤 수정은 새 버전·4단계 복원, 재확정은 포인터만 이동·이전 confirmedAt 보존, 확정 이력에 과거·최신 확정본 구분')

    // ── A2~A9. 직접·AI 버전 목록, 정렬, 현재 글 ≠ 가장 큰 번호, 미리보기 후 포인터 불변 ──
    const work2 = addWork(2, { title: '이력 작업' })
    const entry2 = addDocument(work2, { revisions: [{ title: '첫 직접', body: '첫 직접 본문' }] })
    addAiRow(entry2, { inputs: 'old|' + productId })
    serverSave(entry2, '과거 확정', '과거 확정 본문')
    entry2.revisions[2].confirmedAt = now()
    entry2.document.confirmedRevisionId = entry2.revisions[2].contentRevisionId
    bumpDoc(entry2)
    serverSave(entry2, '최신 확정', '최신 확정 본문')
    entry2.revisions[3].confirmedAt = now()
    entry2.document.confirmedRevisionId = entry2.revisions[3].contentRevisionId
    bumpDoc(entry2)
    serverSave(entry2, '마지막 직접', '마지막 직접 본문')
    const aiCurrent = addAiRow(entry2, { current: false })
    entry2.document.currentRevisionId = entry2.revisions[2 - 1].contentRevisionId
    bumpDoc(entry2)
    // 지금: v1 직접, v2 AI(sourceChanged, 현재 글), v3 과거 확정, v4 최신 확정, v5 직접, v6 AI(기록에만)
    await openWork(work2)
    await openHistory()
    const rows2 = await rowTexts()
    assert.deepEqual(rows2.map(t => t.match(/^v(\d+)/)[1]), ['6', '5', '4', '3', '2', '1'], 'revisionNo DESC')
    assert.match(rows2[0], /AI 초안\(사실 확인 전\)[\s\S]*버전 기록에만 있는 AI 초안/)
    assert.doesNotMatch(rows2[0], /현재 글/, '가장 큰 번호를 현재 글로 보지 않음')
    assert.match(rows2[4], /v2[\s\S]*현재 글[\s\S]*입력이 바뀌기 전에 만든 초안/)
    assert.match(rows2[2], /v4[\s\S]*최신 확정본/)
    assert.match(rows2[3], /v3[\s\S]*과거 확정본/)
    assert.match(rows2[1], /v5[\s\S]*직접 작성·수정/)
    const before2 = snapshot(entry2)
    const formBefore = await bodyField().inputValue()
    await historyRows().nth(1).getByRole('button').click()
    await until(async () => /마지막 직접 본문/.test(await versionDialog().innerText()), 'manual preview')
    assert.equal(await inVersion('이 초안 쓰기').count(), 0, '직접 작성본은 고르기 없음')
    assert.match(await versionDialog().innerText(), /현재 글로 되돌리는 기능은 없으니/)
    await inVersion('닫기').click()
    await historyRows().nth(3).getByRole('button').click()
    await until(async () => /과거 확정 본문/.test(await versionDialog().innerText()), 'past confirmed preview')
    assert.match(await versionDialog().innerText(), /과거 확정본/)
    await inVersion('닫기').click()
    assert.equal(snapshot(entry2), before2, '미리보기는 서버 상태 불변')
    assert.equal(await bodyField().inputValue(), formBefore, '미리보기는 편집 칸 불변')
    assert.equal(selectPuts.length + confirmPuts.filter(c => c.id === docId(entry2)).length, 0)
    console.log('PASS A2~A9 직접·AI 버전 목록(번호 내림차순), 현재 글은 isCurrent로(가장 큰 번호 아님), 과거·최신 확정본·기록에만·sourceChanged 구분, 미리보기는 포인터·편집 칸 불변')

    // ── A10·C. 목록의 AI 초안 고르기(EP-WR-09, 최신 version) → 목록 갱신 ──
    const listsBefore = lists(entry2).length
    const version2 = entry2.document.version
    await historyRows().nth(0).getByRole('button').click()
    await until(async () => /AI 기록 본문/.test(await versionDialog().innerText()), 'ai preview')
    await inVersion('이 초안 쓰기').click()
    await until(async () => entry2.document.currentRevisionId === aiCurrent.contentRevisionId, 'selected')
    assert.deepEqual(selectPuts.at(-1).body, { expectedVersion: version2, contentRevisionId: aiCurrent.contentRevisionId })
    await until(async () => (await bodyField().inputValue()) === aiCurrent.body, 'editor shows selected')
    await until(async () => lists(entry2).length > listsBefore && /현재 글/.test((await rowTexts())[0] ?? ''), 'list refreshed after select')
    assert.equal(entry2.document.confirmedRevisionId, entry2.revisions[3].contentRevisionId, '확정본 그대로')
    console.log('PASS A10 목록의 AI 초안 선택(EP-WR-09, 화면 기준 문서 version), 성공 뒤 목록 다시 읽기·확정본 보존')

    // ── A11. 다른 문서의 버전이 섞인 응답 거절 ──
    faults.list.push('otherDoc')
    await openHistory()
    assert.match(await historyText(), /서버 응답의 형식을 확인할 수 없어요[\s\S]*버전 기록이 없다는 뜻은 아니에요/)
    assert.equal(await historyRows().count(), 0)
    await button('버전 기록 다시 불러오기').click()
    await until(async () => (await historyRows().count()) === 6, 'retry ok')
    console.log('PASS A11 다른 문서 소속 항목이 있는 목록은 보이지 않고 다시 불러오기')

    // ── A4. 페이지네이션(20개씩, 다음·이전 페이지) ──
    const work3 = addWork(3, { title: '긴 이력 작업' })
    const entry3 = addDocument(work3, { revisions: Array.from({ length: 23 }, (_, i) => ({ title: '긴 제목 ' + (i + 1), body: '본문 ' + (i + 1) })) })
    await openWork(work3)
    await openHistory()
    assert.equal(await historyRows().count(), 20)
    assert.match(await historyText(), /1 \/ 2 페이지 · 모두 23개/)
    await button('다음 페이지').click()
    await until(async () => (await historyRows().count()) === 3, 'page 2')
    assert.equal(lists(entry3).at(-1).search, '?page=1&size=20')
    assert.deepEqual((await rowTexts()).map(t => t.match(/^v(\d+)/)[1]), ['3', '2', '1'])
    assert.ok(await button('다음 페이지').isDisabled())
    await button('이전 페이지').click()
    await until(async () => (await historyRows().count()) === 20, 'page 1 again')
    console.log('PASS A4 20개씩 페이지(다음·이전), 무제한 요청 없음')

    // ── A15. 다른 문서로 옮긴 뒤 늦게 온 앞 문서의 목록 응답은 버림 ──
    let releaseList
    faults.list.push({ hold: new Promise(resolve => { releaseList = resolve }) })
    await historyToggle().click()
    await historyToggle().click()
    await until(async () => lists(entry3).length > 0 && /불러오고 있어요/.test(await historyText()), 'held list')
    await spaGo('/work/projects/' + work2.workProjectId)
    await openHistory()
    releaseList()
    await page.waitForTimeout(400)
    const texts15 = (await rowTexts()).join('\n')
    assert.doesNotMatch(texts15, /긴 제목/, '앞 문서 목록이 섞이지 않음')
    assert.equal(await historyRows().count(), 6)
    console.log('PASS A15 다른 문서로 이동한 뒤 늦게 온 앞 문서의 목록 응답을 반영하지 않음')

    // ── A13·A14. 같은 문서 version에서 이력에 AI 초안이 더해지면 목록 다시 읽기, 새로고침 뒤에도 목록에서 찾아 고름 ──
    const work4 = addWork(4, { title: '이력 갱신 작업' })
    const entry4 = addDocument(work4, { revisions: [{ title: '갱신 소개글', body: '갱신 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(work4)
    await openHistory()
    assert.equal(await historyRows().count(), 1)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    work4.context = '바뀐 이야기' // 입력이 바뀌어 초안은 이력에만(문서 version 그대로)
    const version4 = entry4.document.version
    await until(async () => (await historyRows().count()) === 2, 'history refreshed without version change', 20000)
    assert.equal(entry4.document.version, version4, '문서 version 그대로')
    assert.match((await rowTexts())[0], /버전 기록에만 있는 AI 초안[\s\S]*입력이 바뀌기 전에 만든 초안/)
    if (await jobDialog().count()) await inJob('확인').click().catch(() => {})
    await page.reload()
    await heading(step4)
    assert.doesNotMatch(await mainText(), /기록에만 남겼어요/, '새로고침 뒤 결과 안내는 없음')
    await openHistory()
    await historyRows().nth(0).getByRole('button').click()
    await until(async () => /모의 생성 본문/.test(await versionDialog().innerText()), 'history preview after reload')
    assert.match(await versionDialog().innerText(), /입력이 바뀌기 전에 만든 초안이에요/)
    await inVersion('이 초안 쓰기').click()
    await until(async () => entry4.document.currentRevisionId === latestJob(entry4).result.resourceIds.contentRevisionId, 'selected after reload')
    console.log('PASS A13·A14 같은 version에서 이력 초안이 더해지면 목록 다시 읽기, 새로고침 뒤 목록에서 찾아 고르기(sourceChanged 안내)')

    // ── B22·C28. 이미 AI_GENERATED인 현재 글은 저장 없이 확인, AI 초안 확정 ──
    const posts4 = posts(entry4).length
    await next().click()
    await heading(step5)
    assert.equal(posts(entry4).length, posts4, 'AI 초안을 MANUAL_EDIT로 복제하지 않음')
    assert.match(await mainText(), /확인할 글\s*v2 · AI 초안/)
    assert.match(await mainText(), /사실을 확인한 글이 아니에요/)
    assert.match(await mainText(), /입력이 바뀌기 전에 만든 초안이에요/)
    await next().click()
    await heading(step6)
    assert.equal(entry4.document.confirmedRevisionId, latestJob(entry4).result.resourceIds.contentRevisionId)
    console.log('PASS B22·C28 AI 초안 현재 글은 재저장 없이 확인·확정')

    // ── B25·F56. 5→4 복귀(요청 없음·본문 유지), 5단계 새로고침은 4단계 ──
    const work5 = addWork(5, { title: '복귀 작업' })
    const entry5 = addDocument(work5, { revisions: [{ title: '복귀 제목', body: '복귀 본문' }] })
    await openWork(work5)
    await next().click()
    await heading(step5)
    const calls = log.length
    await back().click()
    await heading(step4)
    assert.equal(await bodyField().inputValue(), '복귀 본문')
    assert.equal(log.slice(calls).filter(e => e.method !== 'GET').length, 0, '5→4는 쓰기 요청 없음')
    await next().click()
    await heading(step5)
    await page.reload()
    await heading(step4)
    assert.equal(confirms(entry5).length, 0)
    console.log('PASS B25·F56 5→4 복귀는 요청 없이 본문 유지, 5단계 새로고침은 4단계')

    // ── B20·B21. 저장 충돌이면 4단계에 남음(확정 요청 없음) ──
    await bodyField().fill('복귀 본문 고침')
    serverSave(entry5, '다른 탭 제목', '다른 탭 본문')
    await next().click()
    await until(async () => /다른 탭이나 기기에서 이 상품 소개글이 먼저 저장됐어요/.test(await mainText()), 'conflict')
    assert.equal(await h1(), step4)
    assert.equal(confirms(entry5).length, 0)
    assert.ok(await next().isDisabled(), '충돌 중 내용 확인하기 비활성')
    await button('최신 본문 불러오기').click()
    await until(async () => (await bodyField().inputValue()) === '다른 탭 본문', 'reloaded')
    await button('이전 본문 버리기').click()
    console.log('PASS B20·B21 저장 충돌은 4단계에 남고 확정 요청 없음')

    // ── B26. 저장 중 추가 입력은 반영 전 확인 화면으로 넘어가지 않음 ──
    let releaseSave
    faults.rev = { holdResponse: new Promise(resolve => { releaseSave = resolve }) }
    await bodyField().fill('저장 중 1')
    await next().click()
    await until(async () => posts(entry5).length === 2, 'save sent')
    await bodyField().fill('저장 중 1 + 더 고침')
    releaseSave()
    await until(async () => /저장하는 동안 고친 내용이 있어 확인 화면으로 넘어가지 않았어요/.test(await mainText()), 'typed during save')
    assert.equal(await h1(), step4)
    assert.equal(await bodyField().inputValue(), '저장 중 1 + 더 고침')
    await next().click()
    await heading(step5)
    assert.equal(posts(entry5).at(-1).body.body, '저장 중 1 + 더 고침')
    assert.match(await page.locator('main article').innerText(), /저장 중 1 \+ 더 고침/)
    console.log('PASS B26 저장 중 고친 입력은 다시 저장한 뒤에만 확인 화면')

    // ── D37·D44·D46. 확인 화면에서 다른 탭 저장 → VERSION_CONFLICT → 4단계에 최신 글, 자동 재시도 없음 ──
    const reviewed = entry5.document.currentRevisionId
    const reviewedVersion = entry5.document.version
    serverSave(entry5, '확인 중 다른 탭', '확인 중 다른 탭 본문')
    await next().click()
    await heading(step4)
    assert.equal(confirms(entry5).length, 1, '자동 재시도 없음')
    assert.deepEqual(confirms(entry5)[0].body, { expectedVersion: reviewedVersion, contentRevisionId: reviewed }, '확인한 값 그대로(최신 값으로 바꾸지 않음)')
    assert.match(await mainText(), /확인하는 동안 다른 곳에서 이 상품 소개글이 바뀌어 확정하지 않았어요/)
    assert.equal(await bodyField().inputValue(), '확인 중 다른 탭 본문')
    assert.equal(entry5.document.confirmedRevisionId, null)
    console.log('PASS D37·D44·D46 확인 뒤 다른 탭 저장은 409, 확인한 version·버전 그대로 보냄, 4단계에 최신 글, 자동 재시도 없음')

    // ── D38·D39. CURRENT_REVISION_CHANGED·DOCUMENT_EMPTY ──
    for (const code of ['CURRENT_REVISION_CHANGED', 'DOCUMENT_EMPTY']) {
      await next().click()
      await heading(step5)
      faults.confirm = code
      await next().click()
      await heading(step4)
      assert.match(await mainText(), code === 'DOCUMENT_EMPTY' ? /확정할 현재 글이 없어 확정하지 않았어요/ : /이제 이 상품 소개글의 현재 글이 아니라 확정하지 않았어요/)
    }
    assert.equal(entry5.document.confirmedRevisionId, null)
    console.log('PASS D38·D39 CURRENT_REVISION_CHANGED·DOCUMENT_EMPTY는 4단계에서 다시 확인')

    // ── D42. 확정 응답 유실(서버는 확정) → EP-WR-03으로 확정 확인 → 6단계, 요청 1번 ──
    await next().click()
    await heading(step5)
    faults.confirm = 'commitThenAbort'
    const confirmsBefore = confirms(entry5).length
    await next().click()
    await heading(step6)
    assert.equal(confirms(entry5).length, confirmsBefore + 1, '같은 요청 자동 재전송 없음')
    assert.equal(stateOf(entry5.document), 'CONFIRMED')
    console.log('PASS D42 확정 응답 유실 → 재조회로 확정 확인 → 6단계(재전송 없음)')

    // ── D42b·D43. 유실(서버 미확정) → 미확정 안내·다시 확정 / 재조회도 실패 → 확인하기·명시적 재시도 ──
    await back().click()
    await heading(step4)
    await bodyField().fill('유실 검증 본문')
    await next().click()
    await heading(step5)
    faults.confirm = 'abort'
    await next().click()
    await until(async () => /이 버전은 확정되지 않았어요/.test(await mainText()), 'not confirmed')
    assert.equal(await h1(), step5)
    assert.ok(!(await next().isDisabled()))
    faults.confirm = 'commitThenAbort'
    faults.detail.push('network')
    await next().click()
    await until(async () => /확정됐는지 알 수 없어요/.test(await mainText()), 'unknown')
    assert.equal(await h1(), step5)
    const unknownCount = confirms(entry5).length
    await button('확정됐는지 다시 확인하기').click()
    await heading(step6)
    assert.equal(confirms(entry5).length, unknownCount, '다시 확인은 조회만')
    console.log('PASS D42b·D43 서버 미확정이면 안내·다시 확정, 재조회 실패면 ‘확정됐는지 다시 확인하기’(조회만)로 6단계')

    // 명시적 재시도: 응답을 모른 채 다시 누르면 같은 값으로 보내고 반복 응답 200
    await back().click()
    await heading(step4)
    await bodyField().fill('명시적 재시도 본문')
    await next().click()
    await heading(step5)
    faults.confirm = 'commitThenAbort'
    faults.detail.push('network')
    await next().click()
    await until(async () => /확정됐는지 알 수 없어요/.test(await mainText()), 'unknown 2')
    const retryBody = confirms(entry5).at(-1).body
    const v43 = entry5.document.version
    await next().click()
    await heading(step6)
    assert.deepEqual(confirms(entry5).at(-1).body, retryBody, '같은 요청')
    assert.equal(entry5.document.version, v43, '반복 응답은 version 그대로')
    console.log('PASS D43b 응답 불명 뒤 사용자의 명시적 재시도는 같은 값, 서버 반복 응답 200으로 6단계')

    // ── 확정은 됐지만 그 뒤 현재 글이 바뀜(유실) → 4단계, 두 상태 구분 ──
    await back().click()
    await heading(step4)
    await bodyField().fill('확정 후 변경 검증')
    await next().click()
    await heading(step5)
    faults.confirm = 'commitThenSaveThenAbort'
    const confirmedTarget = entry5.document.currentRevisionId
    await next().click()
    await heading(step4)
    assert.equal(entry5.document.confirmedRevisionId, confirmedTarget)
    assert.notEqual(entry5.document.currentRevisionId, confirmedTarget)
    assert.match(await mainText(), /확정됐어요\. 그 뒤 다른 곳에서 현재 글이 바뀌어/)
    assert.equal(await bodyField().inputValue(), '확정 뒤 다른 탭 본문')
    console.log('PASS D42c 확정 뒤 현재 글이 바뀐 유실은 확정과 최신 글을 구분해 4단계')

    // ── C33. 연속 클릭은 요청 하나, 진행 중 표시 ──
    await next().click()
    await heading(step5)
    let releaseConfirm
    faults.confirm = { hold: new Promise(resolve => { releaseConfirm = resolve }) }
    const c33 = confirms(entry5).length
    await next().click()
    await until(async () => /이 버전을 확정하는 중이에요/.test(await status()), 'confirming status')
    assert.ok(await next().isDisabled())
    await next().click({ force: true }).catch(() => {})
    await page.keyboard.press('Enter')
    releaseConfirm()
    await heading(step6)
    assert.equal(confirms(entry5).length, c33 + 1, '연속 클릭 요청 1개')
    console.log('PASS C33 확정 연속 클릭은 요청 하나, 진행 중 표시·버튼 비활성')

    // ── D40·D41. WORK_PRODUCT_CHANGED·404 ──
    const work6 = addWork(6, { title: '상품 변경 작업' })
    const entry6 = addDocument(work6, { revisions: [{ title: '상품 제목', body: '상품 본문' }], confirmed: 0 })
    serverSave(entry6, '확정 뒤 글', '확정 뒤 글 본문')
    await openWork(work6)
    await next().click()
    await heading(step5)
    const snap6 = snapshot(entry6)
    work6.productId = otherProductId
    await next().click()
    await until(async () => /작업에 고른 상품이 이 소개글의 상품과 달라 확정하지 않았어요/.test(await mainText()), 'product changed')
    assert.equal(await h1(), step5)
    assert.ok(await next().isDisabled())
    assert.ok(await button('상품 단계로 돌아가기').count())
    assert.equal(snapshot(entry6), snap6, '문서·확정본 보존')
    work6.productId = productId
    const work7 = addWork(7, { title: '없는 문서 작업' })
    const entry7 = addDocument(work7, { revisions: [{ title: '없는 제목', body: '없는 본문' }] })
    await openWork(work7)
    await next().click()
    await heading(step5)
    faults.confirm = '404'
    await next().click()
    await until(async () => /문서를 서버에서 찾을 수 없어 본문 저장을 멈췄어요/.test(await mainText()), 'missing')
    assert.equal(await h1(), step5)
    assert.equal(entry7.document.confirmedRevisionId, null)
    assert.equal(documents.size, 7, '새 문서 만들지 않음')
    console.log('PASS D40·D41 상품 변경 409는 5단계에서 멈춤·문서 보존, 404는 확정 중단·새 문서 없음')

    // ── E47·E48. AI 생성 중 확정 → 확정 뒤 도착한 초안은 이력에만, 확정본 유지, 목록에서 찾음 ──
    const work8 = addWork(8, { title: '경쟁 작업' })
    const entry8 = addDocument(work8, { revisions: [{ title: '경쟁 제목', body: '경쟁 본문' }] })
    nextPlan = ['WAIT', 'WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(work8)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await next().click()
    await heading(step5)
    assert.match(await mainText(), /이 소개글의 초안을 만드는 중이에요/)
    const reviewed8 = entry8.document.currentRevisionId
    await next().click()
    await heading(step6)
    await waitTitle(/초안을 만들었어요/)
    assert.equal(entry8.document.confirmedRevisionId, reviewed8, '확정본 유지')
    assert.equal(entry8.document.currentRevisionId, reviewed8, '늦은 초안은 이력에만')
    await inJob('확인').click()
    await back().click()
    await heading(step4)
    await openHistory()
    assert.match((await rowTexts())[0], /v2[\s\S]*버전 기록에만 있는 AI 초안/)
    console.log('PASS E47·E48 AI 생성 중 확정 가능, 확정 뒤 도착한 초안은 이력에만·확정본 유지·목록에서 확인')

    // ── E49·D45. 확인 화면에 있는 동안 AI 초안이 현재 글이 되면 그 확인은 무효(자동 확정 없음) ──
    const work9 = addWork(9, { title: '확인 중 생성 작업' })
    const entry9 = addDocument(work9, { revisions: [{ title: '확인 중 제목', body: '확인 중 본문' }] })
    nextPlan = ['WAIT', 'WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(work9)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    // 서버가 접수 뒤의 확인과 무관하게 초안을 현재 글로 올리도록 version·current를 접수 때와 같게 둔다(확인은 쓰기를 하지 않음).
    await next().click()
    await heading(step5)
    await waitTitle(/초안을 만들었어요/, 30000)
    await inJob('확인').click()
    await until(async () => /확인하는 동안 서버의 상품 소개글이 바뀌었어요/.test(await mainText()), 'review invalid')
    assert.ok(await next().isDisabled(), '무효가 된 확인으로는 확정 불가')
    assert.equal(confirms(entry9).length, 0)
    assert.match(await page.locator('main article').innerText(), /확인 중 본문/, '확인 중인 글을 몰래 바꾸지 않음')
    await button('본문 단계로 돌아가기').click()
    await heading(step4)
    assert.equal(await bodyField().inputValue(), '모의 생성 본문 ' + latestJob(entry9).aiJobId.slice(-3))
    console.log('PASS E49·D45 확인 중 AI 초안이 현재 글이 되면 확인 무효·확정 비활성·확인 중인 글 유지, 4단계에서 새 글')

    // ── F59·F61. 0~3단계와 다른 유형 유지 ──
    const work10 = addWork(10, { title: 'SNS 작업', workType: 'SNS_IMAGE' })
    await page.goto(BASE + '/work/projects/' + work10.workProjectId)
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.ok(await page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').isDisabled())
    assert.ok(workPatches.every(b => b.step === undefined || b.step <= 3))
    console.log('PASS F59~F61 다른 유형은 본문 단계 비활성, D-WK-04 step ≤ 3')

    // ── F64. 폭별 가로 스크롤 없음(5단계·버전 기록), 키보드 조작 ──
    const work11 = addWork(11, { title: '폭 검증 작업 '.repeat(4) })
    const entry11 = addDocument(work11, { revisions: [{ title: '아주 긴 제목 '.repeat(12), body: '아주 긴 본문 '.repeat(200) }] })
    addAiRow(entry11)
    for (const width of [1440, 768, 390, 320]) {
      await page.setViewportSize({ width, height: 820 })
      await openWork(work11)
      await historyToggle().focus()
      await page.keyboard.press('Enter')
      await until(async () => (await historyRows().count()) === 2, 'keyboard open ' + width)
      const fit4 = await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)
      await next().focus()
      await page.keyboard.press('Enter')
      await heading(step5)
      const fit5 = await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)
      assert.deepEqual({ fit4, fit5 }, { fit4: true, fit5: true }, width + 'px')
    }
    await page.setViewportSize({ width: 1440, height: 900 })
    console.log('PASS F64 1440/768/390/320px 버전 기록·5단계 가로 스크롤 없음, 키보드(Enter)로 기록 펼치기·확인 진입')

    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS verify-confirm (모의 HTTP, 실제 AI 호출 0건)')
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exit(1) })
