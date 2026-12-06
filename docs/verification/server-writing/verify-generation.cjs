// W1-4-2-2 상품 소개글 AI 초안 받기(EP-WR-05 접수·Idempotency-Key, D-AI-01 폴링, D-AI-02 결과 적용 중단, 종료 뒤 EP-WR-03 재조회)를
// 모의 HTTP로 확인한다(실제 서버·AI 호출 없음). 모의 서버는 API.md B13.4 EP-WR-05 판정 순서(멱등 키 → version 409 → 상품 409 → 최소 입력 422 →
// 제공자 503 → 대기열 503 → 속도 429)와 B13.6 결과 적용(문서 version·current가 접수 때와 같을 때만 current로, 아니면 이력에만)을 따른다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify-generation.cjs
// W1-4-2-3 변경(의도된 화면 변경만 고침): 성공한 초안이 현재 글이 되면 편집 칸을 그대로 두고 저장을 멈추던 동작이 편집 칸에 채우는 동작으로 바뀌었다.
// 그래서 ①정상 성공 ②B의 다시 받기 ③저장하지 않고 받기 ④재조회 실패 뒤 다시 불러오기의 ‘편집 칸 그대로·저장 멈춤·최신 본문 불러오기’ 단언을
// ‘편집 칸에 새 초안·EP-WR-08 없음·고친 입력은 이전 본문’으로 바꿨고, 이력 초안 안내 문구를 DESIGN.md 문구로 맞췄다. 접수·폴링·중단·거절 단언은 그대로다.
// 새 동작 전체(EP-WR-07·09, 경쟁·복구)는 verify-results.cjs가 확인한다.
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
    let nextDocumentId = 7000n
    let nextRevisionId = 9100n
    let nextJobId = 9007199254740100n
    let clock = Date.parse(time)
    const now = () => new Date(clock += 1000).toISOString()
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254740900n + BigInt(n)), version: '9007199254740995', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    const revisionRow = (entry, title, body, extra = {}) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId,
      revisionNo: entry.revisions.length + 1, title, body, sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: null, createdAt: now(), sourceChanged: null, ...extra })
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
    function serverSave(entry, title, body, extra) {
      const row = revisionRow(entry, title, body, extra)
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

    // ── 모의 AI 작업 ──
    // plan: 조회(D-AI-01)마다 하나씩 소비한다. 'RUNNING' | 'SUCCEEDED' | { fail: code } | 'WAIT'(그대로) | 'HOLD'(시험이 바꿀 때까지 그대로)
    const jobs = new Map()
    const keys = new Map() // Idempotency-Key → { hash, jobId }
    const generationPosts = []
    const jobGets = []
    const cancellations = []
    let nextPlan = ['RUNNING', 'SUCCEEDED']
    let nextSimulated = true
    const bump = job => { job.version = String(BigInt(job.version) + 1n); job.updatedAt = now() }
    function jobDto(job) {
      const { plan, documentId, expectedVersion, currentRevisionId, getFaults, ...dto } = job // eslint-disable-line no-unused-vars
      return { ...dto, pollAfterMs: terminal(job.status) ? 0 : 2000 }
    }
    const accepted = (job, replayed) => ({ aiJobId: job.aiJobId, purpose: job.purpose, status: job.status, statusUrl: '/api/ai-jobs/' + job.aiJobId, pollAfterMs: terminal(job.status) ? 0 : 2000, replayed })
    function finish(job, status, extra = {}) {
      Object.assign(job, { status, finishedAt: now(), ...extra })
      bump(job)
    }
    function succeed(job) {
      if (job.cancelRequestedAt) return finish(job, 'CANCELLED')
      const entry = byDocument(job.documentId)
      const sameBase = entry.document.version === job.expectedVersion && entry.document.currentRevisionId === job.currentRevisionId
      const row = revisionRow(entry, 'AI 초안 ' + job.aiJobId.slice(-3), '모의 생성 본문 ' + job.aiJobId.slice(-3), { sourceType: 'AI_GENERATED', aiJobId: job.aiJobId, sourceChanged: false })
      entry.revisions.push(row)
      // B13.6: 접수 때와 문서 version·current가 같을 때만 current로 옮기고 version을 올린다. 아니면 이력에만 남긴다.
      if (sameBase) Object.assign(entry.document, { currentRevisionId: row.contentRevisionId, version: String(BigInt(entry.document.version) + 1n), updatedAt: now() })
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
      const job = { aiJobId: String(nextJobId++), productId: entry.document.productId, purpose: 'PRODUCT_DESCRIPTION', status: 'PENDING', simulated: nextSimulated,
        modelName: nextSimulated ? 'depth-template-v1' : 'verify-model', errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: null, finishedAt: null,
        inputTokens: null, outputTokens: null, result: null, sourceChanged: false, version: '0', createdAt: now(), updatedAt: now(),
        plan: [...nextPlan], documentId: entry.document.contentDocumentId, expectedVersion, currentRevisionId: entry.document.currentRevisionId, getFaults: [] }
      jobs.set(job.aiJobId, job)
      return job
    }

    const log = []
    const revisionPosts = []
    const unexpected = []
    const errors = []
    page.on('pageerror', err => errors.push(err.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    // gen: 다음 EP-WR-05 한 번에 적용할 실패. detail: EP-WR-03 실패. cancel: 다음 D-AI-02 실패. rev: 다음 EP-WR-08 실패.
    const faults = { gen: null, detail: null, cancel: null, rev: null, insufficient: null }
    async function routeApi(route) {
      const req = route.request()
      const path = new URL(req.url()).pathname
      const method = req.method()
      log.push({ method, path, at: Date.now() })
      const reply = (data, status = 200, headers) => route.fulfill({ status, headers, json: { data, meta: state.meta } })
      const fail = (status, code, message, fieldErrors = [], details = {}, headers) => route.fulfill({ status, headers, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
      if (path === '/api/onboarding') return reply(state.data)
      if (/\/images\/\d+\/file$/.test(path)) return fail(404, 'RESOURCE_NOT_FOUND', '검증용 사진 없음')
      if (path === '/api/work-projects' && method === 'GET') {
        const rows = [...works.values()]
        return reply({ items: rows, page: 0, size: 100, totalElements: String(rows.length), totalPages: 1, hasNext: false })
      }
      if (path === '/api/results' && method === 'GET') return reply({ items: [], page: 0, size: 100, totalElements: '0', totalPages: 0, hasNext: false })
      let m = path.match(/^\/api\/work-projects\/(\d+)$/)
      if (m && works.has(m[1])) {
        const work = works.get(m[1])
        if (method === 'GET') return reply(work)
        if (method === 'PATCH') {
          const body = req.postDataJSON()
          if (body.expectedVersion !== work.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 바뀌었어요.')
          const fields = { ...body }
          delete fields.expectedVersion
          Object.assign(work, fields, { version: String(BigInt(work.version) + 1n), updatedAt: now() })
          return reply(work)
        }
      }
      m = path.match(/^\/api\/work-projects\/(\d+)\/document$/)
      if (m && works.has(m[1]) && method === 'GET') {
        const existing = documents.get(m[1])
        return reply({ workProjectId: m[1], document: existing ? detail(existing) : null })
      }
      m = path.match(/^\/api\/documents\/(\d+)$/)
      if (m && method === 'GET') {
        const fault = faults.detail
        if (fault === 'network') { faults.detail = null; return route.abort('failed') }
        const entry = byDocument(m[1])
        return entry ? reply(detail(entry)) : fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions$/)
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        revisionPosts.push({ id: m[1], body })
        const entry = byDocument(m[1])
        const fault = faults.rev
        faults.rev = null
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const current = entry.revisions.find(r => r.contentRevisionId === entry.document.currentRevisionId)
        const noop = current && current.title === body.title && current.body === body.body
        if (!noop) serverSave(entry, body.title, body.body)
        const d = detail(entry)
        return reply({ document: d.document, revision: d.currentRevision }, noop ? 200 : 201)
      }
      m = path.match(/^\/api\/documents\/(\d+)\/generations$/)
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        const key = req.headers()['idempotency-key']
        generationPosts.push({ id: m[1], body, key })
        assert.deepEqual(Object.keys(body), ['expectedVersion'], 'GenerationRequest는 expectedVersion만')
        assert.match(key ?? '', /^[A-Za-z0-9_-]{16,64}$/, 'Idempotency-Key 형식')
        const fault = faults.gen
        faults.gen = null
        if (fault === 'network') return route.abort('failed')
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        const hash = m[1] + ':' + body.expectedVersion
        const known = keys.get(key)
        if (known) {
          if (known.hash !== hash) return fail(409, 'IDEMPOTENCY_KEY_REUSED', '같은 요청 키를 다른 요청에 썼어요.')
          return reply(accepted(jobs.get(known.jobId), true), 202)
        }
        if (fault === 'keyReused') return fail(409, 'IDEMPOTENCY_KEY_REUSED', '같은 요청 키를 다른 요청에 썼어요.')
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const work = works.get(entry.document.workProjectId)
        if (entry.document.productId !== work.productId) return fail(409, 'WORK_PRODUCT_CHANGED', '작업의 상품이 바뀌었어요.', [], { documentProductId: entry.document.productId, workProductId: work.productId })
        if (fault === 'insufficient') return fail(422, 'INSUFFICIENT_INPUT', '초안을 만들 정보가 부족해요.', [{ field: 'productDetail', code: 'REQUIRED', message: '소재·제작 방식·설명 중 하나' }])
        if (fault === 'notConfigured') return fail(503, 'AI_NOT_CONFIGURED', 'AI가 설정되지 않았어요.')
        if (fault === 'queueFull') return fail(503, 'AI_QUEUE_FULL', '대기 중인 작업이 많아요.')
        if (fault === 'limited') return fail(429, 'AI_RATE_LIMITED', '요청이 많아요.', [], {}, { 'Retry-After': '3' })
        if (fault === 'tooLarge') return fail(422, 'INPUT_TOO_LARGE', '입력이 너무 커요.')
        if (fault === 'unavailable') return fail(503, 'SERVICE_UNAVAILABLE', '잠시 뒤 다시 시도해 주세요.')
        const job = createJob(entry, body.expectedVersion)
        keys.set(key, { hash, jobId: job.aiJobId })
        if (fault === 'commitThenAbort') return route.abort('failed')
        return reply(accepted(job, false), 202)
      }
      m = path.match(/^\/api\/ai-jobs\/(\d+)$/)
      if (m && method === 'GET' && jobs.has(m[1])) {
        const job = jobs.get(m[1])
        jobGets.push({ id: m[1], at: Date.now() })
        const fault = job.getFaults.shift()
        if (fault === 'network') return route.abort('failed')
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
        if (fault === 'stale') return reply({ ...jobDto(job), status: 'PENDING', startedAt: null, version: '0', pollAfterMs: 2000 })
        advance(job)
        const dto = jobDto(job)
        if (fault === 'otherDocument' && dto.result) return reply({ ...dto, result: { ...dto.result, resourceIds: { ...dto.result.resourceIds, contentDocumentId: '6999' }, url: '/api/documents/6999/revisions/' + dto.result.resourceIds.contentRevisionId } })
        if (fault === 'externalUrl' && dto.result) return reply({ ...dto, result: { ...dto.result, url: 'https://example.invalid/steal' } })
        return reply(dto)
      }
      m = path.match(/^\/api\/ai-jobs\/(\d+)\/cancellation$/)
      if (m && method === 'POST' && jobs.has(m[1])) {
        const job = jobs.get(m[1])
        cancellations.push(m[1])
        if (faults.cancel === '500') { faults.cancel = null; return fail(500, 'INTERNAL_ERROR', '서버 오류') }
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
    const waitTitle = (pattern, p = page, timeout = 15000) => until(async () => pattern.test(await jobTitle(p)), 'job title ' + pattern, timeout)
    const jobText = (p = page) => jobDialog(p).innerText()
    const inJob = (name, p = page) => jobDialog(p).getByRole('button', { name, exact: true })
    const posts = id => generationPosts.filter(r => r.id === id)
    const docId = entry => entry.document.contentDocumentId
    const record = (entry, p = page) => p.evaluate(key => sessionStorage.getItem(key), generationPrefix + docId(entry))
    const detailGets = entry => log.filter(e => e.method === 'GET' && e.path === '/api/documents/' + docId(entry)).length
    const getsOf = job => jobGets.filter(g => g.id === job.aiJobId)
    const latestJob = entry => [...jobs.values()].filter(j => j.documentId === docId(entry)).at(-1)
    const alerts = () => page.locator('[role=alert]').allInnerTexts()

    // ── 19. 문답 후보 작업 검증은 그대로(기본 목적은 문답 세 목적만, PRODUCT_DESCRIPTION·CONTENT_REVISION은 받지 않음) ──
    await page.goto(BASE + '/work')
    await page.getByRole('heading', { level: 1 }).first().waitFor()
    const validation = await page.evaluate(async () => {
      const { validAccepted, descriptionPurposes } = await import('/src/services/api/aiJobs.js')
      const ok = { aiJobId: '5', purpose: 'BRAND_LAYER', status: 'PENDING', statusUrl: '/api/ai-jobs/5', pollAfterMs: 2000, replayed: false }
      return {
        onboarding: validAccepted(ok),
        descriptionAsOnboarding: validAccepted({ ...ok, purpose: 'PRODUCT_DESCRIPTION' }),
        description: validAccepted({ ...ok, purpose: 'PRODUCT_DESCRIPTION' }, descriptionPurposes),
        onboardingAsDescription: validAccepted(ok, descriptionPurposes),
        wrongUrl: validAccepted({ ...ok, purpose: 'PRODUCT_DESCRIPTION', statusUrl: '/api/ai-jobs/6' }, descriptionPurposes),
      }
    })
    assert.deepEqual(validation, { onboarding: true, descriptionAsOnboarding: false, description: true, onboardingAsDescription: false, wrongUrl: false })
    // D-AI-01 응답을 직접 가로채 문답 목적 조회(getAiJob 기본값)와 상품 소개글 조회를 비교한다.
    const base = { productId: null, simulated: true, modelName: 'm', errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: null, finishedAt: null,
      inputTokens: null, outputTokens: null, sourceChanged: false, version: '3', createdAt: time, updatedAt: time, pollAfterMs: 0, status: 'SUCCEEDED' }
    const fakeJobs = {
      '801': { ...base, aiJobId: '801', purpose: 'DESIGN_ITEM', result: { type: 'CHOICE_CANDIDATES', resourceIds: { choiceItemId: '12', generationNo: 2 }, url: '/api/onboarding' } },
      '802': { ...base, aiJobId: '802', purpose: 'PRODUCT_DESCRIPTION', productId, result: { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: '7000', contentRevisionId: '9100' }, url: '/api/documents/7000/revisions/9100' } },
      '803': { ...base, aiJobId: '803', purpose: 'PRODUCT_DESCRIPTION', productId, result: { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: '7000', contentRevisionId: '9100' }, url: '/api/documents/7000/revisions/9101' } },
      '804': { ...base, aiJobId: '804', purpose: 'PRODUCT_DESCRIPTION', productId, result: { type: 'CHOICE_CANDIDATES', resourceIds: { choiceItemId: '12', generationNo: 2 }, url: '/api/onboarding' } },
      '805': { ...base, aiJobId: '805', purpose: 'DESIGN_ITEM', result: { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: '7000', contentRevisionId: '9100' }, url: '/api/documents/7000/revisions/9100' } },
      '806': { ...base, aiJobId: '806', purpose: 'PRODUCT_DESCRIPTION', productId: null, result: { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: '7000', contentRevisionId: '9100' }, url: '/api/documents/7000/revisions/9100' } },
    }
    for (const id of Object.keys(fakeJobs)) jobs.set(id, { ...fakeJobs[id], plan: [], getFaults: [] })
    const reads = await page.evaluate(async ([productId]) => {
      const { getAiJob } = await import('/src/services/api/aiJobs.js')
      const { getDescriptionJob } = await import('/src/services/api/productDescriptions.js')
      const client = await import('/src/services/api/client.js'); const transport = { getJson: p => client.getJson(p), sendJson: (m, p, b, o) => client.sendJson(m, p, b, o) } // UI-5B: 인증 병합 뒤 API 함수의 첫 인자(transport)
      const attempt = async (fn) => { try { await fn(); return 'ok' } catch (e) { return e.kind } }
      const expected = { documentId: '7000', productId }
      return {
        onboarding801: await attempt(() => getAiJob(transport, '801')),
        onboarding802: await attempt(() => getAiJob(transport, '802')),
        description802: await attempt(() => getDescriptionJob(transport, '802', expected)),
        otherDocument802: await attempt(() => getDescriptionJob(transport, '802', { ...expected, documentId: '7001' })),
        otherProduct802: await attempt(() => getDescriptionJob(transport, '802', { ...expected, productId: '1' })),
        description801: await attempt(() => getDescriptionJob(transport, '801', expected)),
        wrongUrl803: await attempt(() => getDescriptionJob(transport, '803', expected)),
        wrongType804: await attempt(() => getDescriptionJob(transport, '804', expected)),
        onboardingWrongType805: await attempt(() => getAiJob(transport, '805')),
        missingProduct806: await attempt(() => getDescriptionJob(transport, '806', expected)),
      }
    }, [productId])
    assert.deepEqual(reads, { onboarding801: 'ok', onboarding802: 'invalid', description802: 'ok', otherDocument802: 'invalid', otherProduct802: 'invalid',
      description801: 'invalid', wrongUrl803: 'invalid', wrongType804: 'invalid', onboardingWrongType805: 'invalid', missingProduct806: 'invalid' })
    for (const id of Object.keys(fakeJobs)) jobs.delete(id)
    console.log('PASS 17·18·19 결과 DTO: CONTENT_REVISION 검증, 다른 문서·상품·URL·유형 거절, 문답 목적 검증 유지')

    // ── 1·2·3·10·12·13·17·32. 정상 접수 202 → PENDING → RUNNING → SUCCEEDED, 연속 클릭 요청 1개, 문서 version 사용, 종료 후 폴링 중단, EP-WR-03 재조회 ──
    const workA = addWork(1, { title: '작업 A', version: '7' })
    const entryA = addDocument(workA, { revisions: [{ title: 'A 소개글', body: 'A 저장 본문' }] })
    const workB = addWork(2, { title: '작업 B' })
    const entryB = addDocument(workB, { revisions: [{ title: 'B 소개글', body: 'B 저장 본문' }] })
    await openWork(workA)
    assert.equal(await draft().isEnabled(), true)
    const before = entryA.document.version
    await draft().dblclick()
    await draft().click({ force: true }).catch(() => {})
    await waitTitle(/초안 요청을 접수했어요/)
    assert.equal(posts(docId(entryA)).length, 1, '연속 클릭은 요청 하나')
    assert.deepEqual(posts(docId(entryA))[0].body, { expectedVersion: before }, '문서 version(작업 version 아님)')
    assert.notEqual(before, workA.version)
    assert.match(await jobText(), /상품 소개글 초안 · 접수됨/, '첫 조회 전에는 접수됨(202는 완료가 아님)')
    assert.match(await jobText(), /요청 접수/)
    const jobA = latestJob(entryA)
    assert.match(await record(entryA), new RegExp('"jobId":"' + jobA.aiJobId + '"'))
    await waitTitle(/초안을 만들고 있어요/)
    assert.match(await jobText(), /모의 생성/)
    const detailBefore = detailGets(entryA)
    await waitTitle(/초안을 만들었어요/)
    assert.match(await jobText(), /현재 글로 서버에 저장됐어요/)
    assert.ok(detailGets(entryA) > detailBefore, '성공 뒤 EP-WR-03 재조회')
    const getsAtEnd = getsOf(jobA).length
    assert.equal(getsAtEnd, 2, 'PENDING(접수 응답) 뒤 RUNNING·SUCCEEDED 두 번 조회')
    const gaps = getsOf(jobA).map((g, i, all) => i ? g.at - all[i - 1].at : null).filter(Boolean)
    assert.ok(gaps.every(gap => gap >= 1800), '진행 중 2초 간격: ' + gaps)
    // W1-4-2-3: 새 초안이 현재 글이 됐으므로 편집 칸에 채운다. 서버가 이미 저장한 버전이라 EP-WR-08을 보내지 않는다.
    await inJob('확인').click()
    assert.equal(await jobDialog().count(), 0)
    await until(async () => (await bodyField().inputValue()) === '모의 생성 본문 ' + jobA.aiJobId.slice(-3), 'AI draft applied')
    assert.equal(await titleField().inputValue(), 'AI 초안 ' + jobA.aiJobId.slice(-3))
    assert.ok(!(await alerts()).some(t => /본문 저장을 멈췄어요/.test(t)))
    assert.equal(revisionPosts.filter(r => r.id === docId(entryA)).length, 0, '자동 반영은 EP-WR-08 없음')
    await sleep(4500)
    assert.equal(getsOf(jobA).length, getsAtEnd, '종료 뒤 폴링 중단')
    assert.equal(await record(entryA), null, '확인한 작업의 추적 기록 정리')
    assert.equal(await draft().isEnabled(), true)
    console.log('PASS 1·2·3·10·12·13·17·32·34 정상 접수·폴링·종료·재조회, 현재 글이 된 초안을 편집 칸에 채움(EP-WR-08 없음)')

    // ── 35. 같은 상품의 작업 B: A의 작업·결과와 섞이지 않음 ──
    await openWork(workB)
    assert.equal(await jobDialog().count(), 0)
    assert.equal(await bodyField().inputValue(), 'B 저장 본문')
    assert.equal(entryB.revisions.length, 1)
    assert.equal(await record(entryB), null)
    console.log('PASS 35 작업 A·B 분리')

    // ── 5·7·34. 미저장 본문 → 저장 후 초안 받기: EP-WR-08 저장 응답의 최신 version으로, 새 키 ──
    await bodyField().fill('B 고친 본문')
    await draft().click()
    const prompt = page.getByRole('dialog', { name: '초안을 받기 전에 확인해 주세요' })
    await prompt.waitFor()
    assert.match(await prompt.innerText(), /저장하지 않고 받으면 고친 내용은 지우지 않고/)
    await prompt.getByRole('button', { name: '돌아가기' }).click()
    assert.equal(posts(docId(entryB)).length, 0)
    assert.equal(await bodyField().inputValue(), 'B 고친 본문')
    await draft().click()
    await prompt.getByRole('button', { name: '저장 후 초안 받기' }).click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    assert.equal(revisionPosts.at(-1).body.body, 'B 고친 본문')
    assert.equal(posts(docId(entryB)).length, 1)
    assert.equal(posts(docId(entryB))[0].body.expectedVersion, '2', '저장 응답의 최신 문서 version')
    const firstKeyB = posts(docId(entryB))[0].key
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    await until(async () => /모의 생성 본문/.test(await bodyField().inputValue()), 'B applied')
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    assert.notEqual(posts(docId(entryB))[1].key, firstKeyB, '사용자 재생성은 새 키')
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    console.log('PASS 5·7 저장 후 초안 받기(최신 version), 다시 받기는 새 키')

    // ── 8·34. 저장하지 않고 초안 받기: 입력·임시 보관 유지, 서버 기준 version으로 접수. 초안이 current가 되면 저장을 멈춤 ──
    const workC = addWork(3, {})
    const entryC = addDocument(workC, { revisions: [{ title: 'C 소개글', body: 'C 저장 본문' }] })
    await openWork(workC)
    await bodyField().fill('C 미저장 입력')
    await draft().click()
    await prompt.getByRole('button', { name: '저장하지 않고 초안 받기' }).click()
    await waitTitle(/초안 요청을 접수했어요/)
    assert.deepEqual(posts(docId(entryC))[0].body, { expectedVersion: '1' })
    assert.equal(revisionPosts.filter(r => r.id === docId(entryC)).length, 0, '저장하지 않음')
    await inJob('닫고 계속 작성하기').click()
    assert.equal(await bodyField().inputValue(), 'C 미저장 입력')
    assert.match(await page.evaluate(k => sessionStorage.getItem(k), recoveryPrefix + docId(entryC)), /C 미저장 입력/)
    assert.ok(await page.getByText(/초안을 만드는 중이에요\((모의 생성|접수됨)\)/).isVisible())
    assert.equal(await draft().isEnabled(), false, '생성 중 다시 받기 막음')
    // 진행 중에 닫아 둔 대화상자는 끝나면 다시 열린다.
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    // W1-4-2-3: 새 초안을 편집 칸에 채우고, 고치던 입력은 지우지 않고 이전 본문으로 남긴다.
    await until(async () => /모의 생성 본문/.test(await bodyField().inputValue()), 'C applied')
    assert.ok(await page.getByText('이 탭에 임시 보관한 이전 본문이 있어요').isVisible())
    assert.match(await page.evaluate(k => sessionStorage.getItem(k), recoveryPrefix + docId(entryC)), /"stale":\{[^}]*"baseVersion":"1"[^}]*"fields":\{"title":"C 소개글","body":"C 미저장 입력"\}/)
    console.log('PASS 8·34 저장하지 않고 초안 받기: 입력·임시 보관 유지, 새 초안 반영 뒤 고친 입력은 이전 본문')

    // ── 생성 중 직접 저장(초안은 이력에만): 대화상자를 닫고 저장 → 결과는 버전 기록에만, 편집은 멈추지 않음 ──
    const workH = addWork(4, {})
    const entryH = addDocument(workH, { revisions: [{ title: 'H 소개글', body: 'H 저장 본문' }] })
    nextPlan = ['WAIT', 'RUNNING', 'SUCCEEDED']
    await openWork(workH)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('H 생성 중 저장')
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /저장했어요/.test(await status()), 'H saved')
    await waitTitle(/초안을 만들었어요/, page, 20000)
    assert.match(await jobText(), /기록에만 남겼어요/)
    await inJob('확인').click()
    assert.equal(await bodyField().inputValue(), 'H 생성 중 저장')
    assert.ok(!(await alerts()).some(t => /본문 저장을 멈췄어요/.test(t)))
    assert.equal(entryH.revisions.at(-1).sourceType, 'AI_GENERATED')
    assert.notEqual(entryH.document.currentRevisionId, entryH.revisions.at(-1).contentRevisionId)
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS 생성 중 직접 저장 → 초안은 이력에만, 저장한 글 유지')

    // ── 9. 저장 실패면 생성하지 않음(500 → 재조회로 미저장 확인, 409 충돌) ──
    const workD = addWork(5, {})
    const entryD = addDocument(workD, { revisions: [{ title: 'D 소개글', body: 'D 저장 본문' }] })
    await openWork(workD)
    await bodyField().fill('D 고침')
    faults.rev = '500'
    await draft().click()
    await prompt.getByRole('button', { name: '저장 후 초안 받기' }).click()
    await until(async () => (await prompt.count()) === 0, 'prompt closed')
    await until(async () => (await alerts()).some(t => /저장되지 않았어요/.test(t)), 'not saved alert')
    assert.equal(posts(docId(entryD)).length, 0, '저장 실패면 접수하지 않음')
    serverSave(entryD, 'D 다른 탭', 'D 다른 탭 본문')
    await page.locator('[role=alert]').getByRole('button', { name: '본문 다시 저장하기' }).click()
    await until(async () => (await alerts()).some(t => /먼저 저장됐어요/.test(t)), 'conflict')
    assert.equal(await draft().isEnabled(), false)
    assert.equal(posts(docId(entryD)).length, 0)
    assert.equal(await bodyField().inputValue(), 'D 고침')
    console.log('PASS 9 저장 실패·충돌이면 생성 접수 안 함, 입력 유지')

    // ── 4·6·24 응답 유실 → 같은 키·같은 본문 재전송(replayed), 새로고침 뒤 재개, 화면 이탈은 중단 아님 ──
    const workE = addWork(6, {})
    const entryE = addDocument(workE, { revisions: [{ title: 'E 소개글', body: 'E 저장 본문' }] })
    nextPlan = ['RUNNING', 'HOLD']
    await openWork(workE)
    faults.gen = 'commitThenAbort'
    await draft().click()
    await waitTitle(/접수됐는지 확인하지 못했어요/)
    assert.equal(jobs.size >= 1 && latestJob(entryE).status, 'PENDING', '서버는 이미 접수함')
    const pendingRecord = JSON.parse(await record(entryE))
    assert.equal(pendingRecord.pending.key, posts(docId(entryE))[0].key)
    // 새로고침해도 같은 키·같은 version으로 다시 보낼 수 있다.
    await openWork(workE)
    await waitTitle(/접수됐는지 확인하지 못했어요/)
    assert.match(await jobText(), /새로고침 전에 보낸/)
    await inJob('같은 요청 다시 보내기').click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    const [firstE, secondE] = posts(docId(entryE))
    assert.equal(secondE.key, firstE.key, '같은 키')
    assert.deepEqual(secondE.body, firstE.body, '같은 본문')
    assert.equal([...jobs.values()].filter(j => j.documentId === docId(entryE)).length, 1, '작업 하나')
    const jobE = latestJob(entryE)
    await waitTitle(/초안을 만들고 있어요/)
    // 다른 요청에 같은 키(문서 version이 달라진 본문) → 409 IDEMPOTENCY_KEY_REUSED
    const reused = await page.evaluate(async ([id, key]) => {
      const r = await fetch('/api/documents/' + id + '/generations', { method: 'POST', headers: { 'Content-Type': 'application/json', Accept: 'application/json', 'Idempotency-Key': key }, body: JSON.stringify({ expectedVersion: '99' }) })
      return [r.status, (await r.json()).error.code]
    }, [docId(entryE), firstE.key])
    assert.deepEqual(reused, [409, 'IDEMPOTENCY_KEY_REUSED'])
    const postsE = posts(docId(entryE)).length
    // 새로고침(진행 중): 같은 작업을 이어서 조회하고 새로 접수하지 않는다.
    await openWork(workE)
    await waitTitle(/초안을 만들고 있어요/)
    assert.equal(posts(docId(entryE)).length, postsE, '새로고침 재개는 새로 접수하지 않음')
    // 대화상자를 닫고 목록으로 나가도 중단 요청은 보내지 않는다(조회는 이어짐). 다시 열면 같은 작업 하나만 조회한다.
    await inJob('닫고 계속 작성하기').click()
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await page.waitForURL(BASE + '/work')
    const away = getsOf(jobE).length
    await sleep(4300)
    assert.ok(getsOf(jobE).length > away, '화면을 떠나도 조회는 이어짐')
    await page.goBack()
    await heading('본문을 작성해 볼까요?')
    await page.getByText(/초안을 만드는 중이에요/).waitFor()
    const reopenAt = Date.now()
    await sleep(6200)
    const windowGets = getsOf(jobE).filter(g => g.at >= reopenAt).length
    assert.ok(windowGets <= 4, '작업 ID당 폴러 하나(6초에 ' + windowGets + '번)')
    assert.equal(cancellations.length, 0, '화면 이탈은 중단이 아님')
    jobE.plan = ['SUCCEEDED']
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    console.log('PASS 4·6·24 응답 유실 후 같은 키·같은 본문, 새로고침 재개, 다른 본문의 같은 키 409, 이탈은 중단 아님, 중복 폴링 없음')

    // ── 14·15·16. 오래된 응답 무시, 조회 오류(작업 실패 아님)·backoff ──
    const workF = addWork(7, {})
    addDocument(workF, { revisions: [{ title: 'F 소개글', body: 'F 저장 본문' }] })
    nextPlan = ['RUNNING', 'HOLD']
    await openWork(workF)
    await draft().click()
    await waitTitle(/초안을 만들고 있어요/)
    const jobF = [...jobs.values()].at(-1)
    jobF.getFaults.push('stale', '500', '500')
    await until(async () => /진행 상태를 확인하지 못했어요/.test(await jobText()), 'poll error note', 15000)
    assert.match(await jobTitle(), /초안을 만들고 있어요/, '오래된 PENDING 응답으로 되돌아가지 않음, 조회 오류는 생성 실패가 아님')
    assert.match(await jobText(), /HTTP 500/)
    await until(async () => getsOf(jobF).length >= 5, 'recovered poll', 20000)
    const fg = getsOf(jobF).map(g => g.at)
    const gapsF = fg.slice(1).map((t, i) => t - fg[i])
    // 500 다음 조회는 2초(backoff 1단계), 두 번째 500 다음은 4초(2단계)
    assert.ok(gapsF[2] >= 1800 && gapsF[3] >= 3700, 'backoff: ' + gapsF)
    jobF.plan = ['SUCCEEDED']
    await until(async () => !/진행 상태를 확인하지 못했어요/.test(await jobText()), 'note cleared', 10000)
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    console.log('PASS 14·15·16 오래된 응답 무시, 조회 오류와 생성 실패 구분, backoff')

    // ── 18. 성공 결과의 문서 ID·URL이 다르면 반영하지 않음(재조회도 하지 않음) ──
    const workG = addWork(8, {})
    const entryG = addDocument(workG, { revisions: [{ title: 'G 소개글', body: 'G 저장 본문' }] })
    nextPlan = ['SUCCEEDED']
    await openWork(workG)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    const jobG = latestJob(entryG)
    jobG.getFaults.push('otherDocument')
    const gBefore = detailGets(entryG)
    await until(async () => /진행 상태를 확인하지 못했어요/.test(await jobText()), 'bad result rejected')
    assert.equal(detailGets(entryG), gBefore, '잘못된 결과로 재조회·반영 안 함')
    assert.doesNotMatch(await jobTitle(), /만들었어요/)
    await waitTitle(/초안을 만들었어요/, page, 15000)
    await inJob('확인').click()
    const workG2 = addWork(9, {})
    const entryG2 = addDocument(workG2, { revisions: [{ title: 'G2 소개글', body: 'G2 저장 본문' }] })
    await openWork(workG2)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    latestJob(entryG2).getFaults.push('externalUrl')
    await until(async () => /진행 상태를 확인하지 못했어요/.test(await jobText()), 'external url rejected')
    assert.ok(!log.some(e => /example\.invalid/.test(e.path)))
    await waitTitle(/초안을 만들었어요/, page, 15000)
    await inJob('확인').click()
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS 18 다른 문서 ID·외부 URL 결과 거절')

    // ── 11·31. FAILED: 기존 글·확정본 보존, 다시 받기는 새 키. AI 생성 표시(simulated=false) ──
    const workK = addWork(10, {})
    const entryK = addDocument(workK, { revisions: [{ title: 'K 확정', body: 'K 확정 본문' }, { title: 'K 고친 글', body: 'K 고친 본문' }], confirmed: 0 })
    const kSnapshot = JSON.stringify(detail(entryK))
    nextPlan = ['RUNNING', { fail: 'PROVIDER_TIMEOUT' }]
    nextSimulated = false
    await openWork(workK)
    await draft().click()
    await waitTitle(/초안을 만들고 있어요/)
    assert.match(await jobText(), /AI 생성/)
    assert.match(await jobText(), /비용이 발생할 수 있어요/)
    await waitTitle(/초안을 만들지 못했어요/)
    assert.match(await jobText(), /제때 응답하지 않아/)
    assert.match(await jobText(), /모의 실패 메시지/)
    assert.equal(JSON.stringify(detail(entryK)), kSnapshot, '실패 뒤 문서·확정본 그대로')
    const kKey = posts(docId(entryK))[0].key
    nextPlan = ['RUNNING', 'SUCCEEDED']
    nextSimulated = true
    await inJob('다시 받기').click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    assert.notEqual(posts(docId(entryK))[1].key, kKey)
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    assert.equal(entryK.document.confirmedRevisionId, JSON.parse(kSnapshot).document.confirmedRevisionId, '확정본 포인터 불변')
    console.log('PASS 11·31 FAILED 안내·기존 글·확정본 보존, 다시 받기 새 키, AI 생성 표시')

    // ── 20·21·22·23. 결과 적용 중단: PENDING 즉시 CANCELLED, RUNNING은 요청만 기록 → 종료까지 조회, 중단 실패 후 조회 유지 ──
    const workL = addWork(11, {})
    const entryL = addDocument(workL, { revisions: [{ title: 'L 소개글', body: 'L 저장 본문' }] })
    nextPlan = ['HOLD']
    await openWork(workL)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('결과 적용 중단').click()
    await waitTitle(/결과 적용을 중단했어요/)
    assert.equal(latestJob(entryL).status, 'CANCELLED')
    assert.doesNotMatch(await jobText(), /비용/, '모의 생성 PENDING 취소는 비용 안내 없음')
    await inJob('닫기').click()
    assert.equal(entryL.revisions.length, 1)
    nextPlan = ['RUNNING', 'HOLD']
    nextSimulated = false
    await draft().click()
    await waitTitle(/초안을 만들고 있어요/)
    const jobL = latestJob(entryL)
    faults.cancel = '500'
    await inJob('결과 적용 중단').click()
    await until(async () => /중단 요청이 전달됐는지 확인하지 못했어요/.test(await jobText()), 'cancel failure note')
    assert.match(await jobTitle(), /초안을 만들고 있어요/, '중단 실패는 상태를 바꾸지 않음')
    const lGets = getsOf(jobL).length
    await until(async () => getsOf(jobL).length > lGets, 'still polling after cancel failure', 6000)
    await inJob('결과 적용 중단').click()
    await waitTitle(/결과 적용 중단을 요청했어요/)
    assert.equal(jobL.status, 'RUNNING', '서버는 아직 RUNNING(cancelRequestedAt만)')
    assert.ok(jobL.cancelRequestedAt)
    assert.match(await jobText(), /비용이 발생할 수 있어요/)
    assert.doesNotMatch(await jobTitle(), /중단했어요/)
    await waitTitle(/결과 적용을 중단했어요/, page, 10000)
    assert.equal(jobL.status, 'CANCELLED')
    assert.match(await jobText(), /비용이 발생했을 수 있어요/)
    assert.equal(entryL.revisions.length, 1, '중단된 작업은 버전 없음')
    await inJob('닫기').click()
    nextSimulated = true
    nextPlan = ['RUNNING', 'SUCCEEDED']
    console.log('PASS 20·21·22·23 PENDING 즉시 중단, RUNNING 중단 요청과 CANCELLED 구분, 중단 실패 후 조회 유지')

    // ── 25~30·33. 접수 거절과 재조회 실패 ──
    const workM = addWork(12, {})
    const entryM = addDocument(workM, { revisions: [{ title: 'M 소개글', body: 'M 저장 본문' }] })
    await openWork(workM)
    const rejected = async (fault, pattern, again) => {
      faults.gen = fault
      await draft().click()
      await waitTitle(/초안을 요청하지 않았어요/)
      assert.match(await jobText(), pattern)
      assert.equal(await inJob('다시 받기').count(), again ? 1 : 0, fault + ' 다시 받기')
      await inJob('돌아가기').click()
      assert.equal(await record(entryM), null, '거절된 접수는 키를 남기지 않음')
    }
    await rejected('insufficient', /필요한 정보: 소재·제작 방식·상품 설명 중 하나\. 상품 정보를 채운 뒤/, false)
    await rejected('notConfigured', /설정되지 않아 접수하지 않았어요/, true)
    await rejected('queueFull', /작업이 많아 지금은 접수하지 않았어요/, true)
    await rejected('tooLarge', /너무 커서/, false)
    await rejected('keyReused', /이미 쓰여/, true)
    // 429 Retry-After: 3초 동안 다시 받기를 막는다.
    faults.gen = 'limited'
    await draft().click()
    await waitTitle(/초안을 요청하지 않았어요/)
    assert.match(await jobText(), /3초 뒤에 다시 받을 수 있어요/)
    assert.equal(await inJob('다시 받기').isDisabled(), true)
    await until(async () => await inJob('다시 받기').isEnabled(), 'retry after', 6000)
    const mPosts = posts(docId(entryM)).length
    await inJob('다시 받기').click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    assert.equal(posts(docId(entryM)).length, mPosts + 1)
    assert.notEqual(posts(docId(entryM)).at(-1).key, posts(docId(entryM)).at(-2).key)
    // 33. 성공 뒤 재조회 실패 → 다시 불러오기, 그동안 본문 저장 멈춤
    faults.detail = 'network'
    await waitTitle(/최신 소개글을 불러오지 못했어요/)
    await inJob('다시 불러오기').click()
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    // W1-4-2-3: 다시 불러온 문서로 판정해 현재 글이 된 초안을 편집 칸에 채운다(저장 멈춤이 풀림).
    await until(async () => /모의 생성 본문/.test(await bodyField().inputValue()), 'M applied after refresh retry')
    assert.ok(!(await alerts()).some(t => /본문 저장을 멈췄어요/.test(t)))
    // 503 SERVICE_UNAVAILABLE은 접수 여부를 모르는 실패: 같은 요청 다시 보내기
    faults.gen = 'unavailable'
    await draft().click()
    await waitTitle(/접수됐는지 확인하지 못했어요/)
    assert.match(await jobText(), /HTTP 503/)
    await inJob('돌아가기').click()
    assert.equal(await record(entryM), null)
    // 25. VERSION_CONFLICT: 다른 탭이 먼저 저장 → 거절 안내, 본문 충돌 안내, 입력 유지
    await bodyField().fill('M 화면 입력')
    serverSave(entryM, 'M 다른 탭', 'M 다른 탭 본문')
    await draft().click()
    await prompt.getByRole('button', { name: '저장하지 않고 초안 받기' }).click()
    await waitTitle(/초안을 요청하지 않았어요/)
    assert.match(await jobText(), /먼저 바뀌어/)
    await inJob('돌아가기').click()
    assert.ok((await alerts()).some(t => /먼저 저장됐어요/.test(t)))
    assert.equal(await bodyField().inputValue(), 'M 화면 입력')
    // 26. WORK_PRODUCT_CHANGED: 작업의 상품이 바뀜 → 편집 칸 읽기 전용, 상품 안내
    const workN = addWork(13, {})
    const entryN = addDocument(workN, { revisions: [{ title: 'N 소개글', body: 'N 저장 본문' }] })
    await openWork(workN)
    workN.productId = otherProductId
    await draft().click()
    await waitTitle(/초안을 요청하지 않았어요/)
    assert.match(await jobText(), /상품과 달라/)
    await inJob('돌아가기').click()
    assert.equal(await bodyField().getAttribute('readonly'), '')
    assert.equal(await draft().isEnabled(), false)
    assert.equal(entryN.revisions.length, 1)
    console.log('PASS 25~30·33 VERSION_CONFLICT·WORK_PRODUCT_CHANGED·INSUFFICIENT_INPUT·AI_NOT_CONFIGURED·AI_QUEUE_FULL·INPUT_TOO_LARGE·IDEMPOTENCY_KEY_REUSED·429 Retry-After·503 불명, 재조회 실패 다시 불러오기')

    // ── 화면 폭(1440·768·390·320)·키보드: 버튼 Enter로 접수, 대화상자 안 초점, Esc는 닫기(중단 아님), 닫은 뒤 초점 유지, 진행 상황 다시 보기 ──
    for (const [n, width] of [[30, 1440], [31, 768], [32, 390], [33, 320]]) {
      await page.setViewportSize({ width, height: 820 })
      const work = addWork(n, {})
      addDocument(work, { revisions: [{ title: '폭 ' + width, body: '폭 검증 본문' }] })
      nextPlan = ['RUNNING', 'HOLD']
      await openWork(work)
      await draft().focus()
      await page.keyboard.press('Enter')
      await waitTitle(/초안을 만들고 있어요/)
      const fit = await page.evaluate(() => {
        const d = document.querySelector('dialog[aria-labelledby="job-title"]').getBoundingClientRect()
        return { scroll: document.documentElement.scrollWidth <= window.innerWidth, inside: d.left >= 0 && d.right <= window.innerWidth,
          focusInDialog: !!document.activeElement?.closest('dialog[aria-labelledby="job-title"]') }
      })
      assert.deepEqual(fit, { scroll: true, inside: true, focusInDialog: true }, width + 'px')
      const cancelsBefore = cancellations.length
      await page.keyboard.press('Escape')
      await until(async () => (await jobDialog().count()) === 0, 'esc hides')
      assert.equal(cancellations.length, cancelsBefore, 'Esc는 결과 적용 중단이 아님')
      await until(async () => page.evaluate(() => document.activeElement && document.activeElement !== document.body), 'focus kept after close')
      await page.getByRole('button', { name: '진행 상황 보기' }).click()
      await waitTitle(/초안을 만들고 있어요/)
      const job = [...jobs.values()].at(-1)
      job.plan = ['SUCCEEDED']
      await waitTitle(/초안을 만들었어요/)
      await inJob('확인').click()
    }
    console.log('PASS 1440/768/390px/320px 대화상자 폭·가로 스크롤 없음, 키보드 접수·초점·Esc 닫기(중단 아님)·진행 상황 다시 보기')

    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS verify-generation (모의 HTTP, 실제 AI 호출 0건)')
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exit(1) })
