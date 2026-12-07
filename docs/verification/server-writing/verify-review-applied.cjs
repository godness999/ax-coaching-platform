// W2-5A-1 REVIEW_APPLIED 프론트 응답 호환과 버전 조회·초안 선택 보호를 모의 HTTP로 확인한다(실제 서버·AI 호출 없음).
// 계약: API.md B13.4·B13.7·B14.9, DESIGN.md ‘제작 5단계 AI 검토·개선 제안’.
// - A부: services/api/productDescriptions.js를 브라우저에서 직접 불러 응답 검증(ContentRevision 출처 계약, EP-WR-03·06·07·08·09·10·13)을 확인한다.
// - B부: 제작 4~7단계 화면에서 REVIEW_APPLIED가 현재 글·확정본·목록 항목·지정 버전일 때의 조회·확정과, 읽기 전용 보기(EP-WR-09·EP-WR-08 없음),
//   목록·상세 출처 불일치 거절·다시 불러오기, 기존 W1 AI 초안 고르기를 확인한다.
// - C부: app/workDocumentEditor.js 훅의 selectDraft가 화면 버튼과 관계없이 AI_GENERATED가 아닌 미리보기에서 요청 전에 멈추는지 확인한다.
// - (W2-5A-2) 표시: 4·5·7단계 Summary 행(dt→dd)·버전 기록 출처 칸·버전 보기의 ‘검토 제안 반영’과 사실 확인 안내([data-source-note]), 충돌·복구 화면의
//   ‘현재 글’·‘서버의 현재 글’, 현재 글과 확정본이 다를 때의 출처 구분, REVIEW_APPLIED 확정본 내보내기(TXT)와 undefined·빈 출처 없음을 확인하고 캡처를 남긴다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 [OUT=<캡처 폴더>] node verify-review-applied.cjs
// --accessibility: PC·태블릿·모바일·확대 해당 뷰포트에서 실제 Tab·스크롤로 출처와 버튼에 접근하고 대화상자 초점 복귀를 확인한다.
const fs = require('node:fs/promises')
const path = require('node:path')
const { BASE, launch, open, assert, until } = require('../server-products/common.cjs')
const { mockAuth, accountStoragePrefix } = require('../server-products/common.cjs') // UI-5B: 인증 병합 뒤 모의 계정·저장소 접두어
// 캡처 폴더(기본: 이 폴더의 out/review-applied, Git 추적 제외 out/)
const OUT = process.env.OUT || path.join(__dirname, 'out', 'review-applied')
const { complete } = require('../server-entry/verify.cjs')

async function main() {
  const browser = await launch()
  try {
    const { page, context } = mockAuth(await open(browser))
    page.setDefaultTimeout(8000)
    const state = complete()
    const time = state.data.profile.createdAt
    const productId = state.data.primaryProductId

    // ── 모의 서버 상태 ──
    const works = new Map()
    const documents = new Map()
    const byDocument = id => [...documents.values()].find(e => e.document.contentDocumentId === id)
    let nextDocumentId = 7700n
    let nextRevisionId = 9700n
    let clock = Date.parse(time)
    const now = () => new Date(clock += 1000).toISOString()
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254742900n + BigInt(n)), version: '3', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    // revisions: [{ title, body, type?, aiJobId?, sourceChanged?, confirmedAt? }], current·confirmed: 배열 위치(없으면 null)
    function addDocument(work, revisions, current, confirmed = null) {
      const entry = { document: { contentDocumentId: String(nextDocumentId++), productId: work.productId, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
        currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, version: String(revisions.length + (confirmed === null ? 0 : 1)), createdAt: time, updatedAt: time }, revisions: [] }
      revisions.forEach((r, i) => entry.revisions.push({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId, revisionNo: i + 1,
        title: r.title, body: r.body, sourceType: r.type ?? 'MANUAL_EDIT', aiJobId: r.aiJobId ?? null, sourceChangedValue: r.sourceChanged ?? false,
        confirmedAt: r.confirmedAt ?? null, createdAt: now() }))
      if (current !== null) entry.document.currentRevisionId = entry.revisions[current].contentRevisionId
      if (confirmed !== null) {
        entry.revisions[confirmed].confirmedAt ??= time
        entry.document.confirmedRevisionId = entry.revisions[confirmed].contentRevisionId
      }
      documents.set(work.workProjectId, entry)
      return entry
    }
    const bumpDoc = entry => Object.assign(entry.document, { version: String(BigInt(entry.document.version) + 1n), updatedAt: now() })
    const stateOf = d => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
    // B14.9: AI_GENERATED만 sourceChanged가 boolean이고, MANUAL_EDIT·REVIEW_APPLIED는 aiJobId·sourceChanged 모두 null이다.
    function revisionDto(entry, r) {
      const { sourceChangedValue, ...row } = r
      return { ...row, sourceChanged: r.sourceType === 'AI_GENERATED' ? sourceChangedValue : null,
        isCurrent: r.contentRevisionId === entry.document.currentRevisionId, isLatestConfirmed: r.contentRevisionId === entry.document.confirmedRevisionId }
    }
    function detail(entry) {
      const work = works.get(entry.document.workProjectId)
      const d = { ...entry.document, state: stateOf(entry.document), productMatchesWork: entry.document.productId === work.productId }
      const find = id => { const r = entry.revisions.find(x => x.contentRevisionId === id); return r ? revisionDto(entry, r) : null }
      return { document: d, currentRevision: find(d.currentRevisionId), confirmedRevision: find(d.confirmedRevisionId) }
    }

    const revisionPosts = []
    const selectPuts = []
    const confirmPuts = []
    const revisionGets = []
    const listGets = []
    const unexpected = []
    const errors = []
    const formatErrors = []
    page.on('pageerror', err => errors.push(err.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    // canned: A부의 직접 호출에 돌려줄 응답 { 'METHOD /path': { status, data } } (한 번 쓰면 지운다)
    const canned = new Map()
    // revisionFault: 다음 EP-WR-07 하나의 응답을 바꾼다(목록·상세 출처 불일치 재현) row => dto
    let revisionFault = null
    async function routeApi(route) {
      const req = route.request()
      const url = new URL(req.url())
      const path = url.pathname
      const method = req.method()
      const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta: state.meta } })
      const fail = (status, code, message, fieldErrors = [], details = {}) => route.fulfill({ status, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
      const key = method + ' ' + path
      if (canned.has(key)) {
        const c = canned.get(key)
        canned.delete(key)
        return reply(c.data, c.status ?? 200)
      }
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
      if (m && works.has(m[1]) && method === 'POST' && documents.has(m[1])) return reply(detail(documents.get(m[1])))
      m = path.match(/^\/api\/documents\/(\d+)$/)
      if (m && method === 'GET') {
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        return reply(detail(entry))
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions\/(\d+)$/)
      if (m && method === 'GET') {
        revisionGets.push({ id: m[1], revisionId: m[2] })
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === m[2])
        if (!row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        const fault = revisionFault
        revisionFault = null
        const dto = revisionDto(entry, row)
        return reply(fault ? fault(dto) : dto)
      }
      m = path.match(/^\/api\/documents\/(\d+)\/revisions$/)
      if (m && method === 'GET') {
        listGets.push({ id: m[1], search: url.search })
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        const pageNo = Number(url.searchParams.get('page') ?? 0)
        const size = Number(url.searchParams.get('size') ?? 20)
        const confirmedOnly = url.searchParams.get('confirmedOnly') === 'true'
        let rows = [...entry.revisions].sort((a, b) => b.revisionNo - a.revisionNo)
        if (confirmedOnly) rows = rows.filter(r => r.confirmedAt)
        const totalPages = Math.ceil(rows.length / size)
        return reply({ items: rows.slice(pageNo * size, (pageNo + 1) * size).map(r => revisionDto(entry, r)), page: pageNo, size, totalElements: String(rows.length), totalPages, hasNext: pageNo + 1 < totalPages })
      }
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        revisionPosts.push({ id: m[1], body })
        const entry = byDocument(m[1])
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const current = entry.revisions.find(r => r.contentRevisionId === entry.document.currentRevisionId)
        const noop = current && current.title === body.title && current.body === body.body
        if (!noop) {
          const row = { contentRevisionId: String(nextRevisionId++), contentDocumentId: m[1], revisionNo: entry.revisions.length + 1, title: body.title, body: body.body,
            sourceType: 'MANUAL_EDIT', aiJobId: null, sourceChangedValue: false, confirmedAt: null, createdAt: now() }
          entry.revisions.push(row)
          entry.document.currentRevisionId = row.contentRevisionId
          bumpDoc(entry)
        }
        const d = detail(entry)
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
        confirmPuts.push({ id: m[1], body })
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === body.contentRevisionId)
        if (!entry || !row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        const d = entry.document
        const repeat = d.currentRevisionId === row.contentRevisionId && d.confirmedRevisionId === row.contentRevisionId && row.confirmedAt
        if (!repeat) {
          if (body.expectedVersion !== d.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: d.version })
          if (body.contentRevisionId !== d.currentRevisionId) return fail(409, 'CURRENT_REVISION_CHANGED', '현재 글이 아니에요.')
          if (!row.confirmedAt) row.confirmedAt = now()
          d.confirmedRevisionId = row.contentRevisionId
          bumpDoc(entry)
        }
        return reply(detail(entry))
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
      // AI 초안 생성·작업 조회는 이 검증에서 부르지 않는다(실제·모의 AI 호출 0회를 확인하려고 예기치 않은 요청으로 기록).
      unexpected.push(method + ' ' + path)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())

    // ════════════════ A부. 응답 검증(productDescriptions.js 직접 호출) ════════════════
    await page.goto(BASE + '/depth-symbol.svg')
    const docA = '7600'
    const otherDoc = '7601'
    const rev = (id, no, type, extra = {}) => ({ contentRevisionId: id, contentDocumentId: docA, revisionNo: no, title: '제목 ' + no, body: '본문 ' + no,
      sourceType: type, aiJobId: type === 'AI_GENERATED' ? '9007199254740777' : null, sourceChanged: type === 'AI_GENERATED' ? false : null,
      confirmedAt: null, createdAt: time, isCurrent: false, isLatestConfirmed: false, ...extra })
    const docDto = (extra = {}) => ({ contentDocumentId: docA, productId, workProjectId: '9007199254742999', documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
      currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, state: 'EMPTY', productMatchesWork: true, version: '0', createdAt: time, updatedAt: time, ...extra })
    // fn: productDescriptions.js의 내보낸 함수 이름, args: 인자 배열. 결과 'ok:<요약>' | 'invalid' | 'http:<status>' | 'error:<message>'
    const call = (fn, args) => page.evaluate(async ([fn, args]) => {
      const M = await import('/src/services/api/productDescriptions.js')
      const client = await import('/src/services/api/client.js'); const transport = { getJson: p => client.getJson(p), sendJson: (m, p, b, o) => client.sendJson(m, p, b, o) } // UI-5B: 인증 병합 뒤 API 함수의 첫 인자(transport)
      try {
        const r = await M[fn](transport, ...args)
        return 'ok:' + JSON.stringify(r).length
      } catch (err) {
        return err?.kind === 'invalid' ? 'invalid' : err?.kind === 'http' ? 'http:' + err.status : 'error:' + (err?.message ?? String(err))
      }
    }, [fn, args])
    const revisionCase = async (dto) => {
      canned.set('GET /api/documents/' + docA + '/revisions/9800', { data: dto })
      return call('getDocumentRevision', [docA, '9800'])
    }

    // A1~A3: 세 출처의 정상 응답(EP-WR-07)
    assert.match(await revisionCase(rev('9800', 1, 'AI_GENERATED')), /^ok:/, '1 AI_GENERATED 정상')
    assert.match(await revisionCase(rev('9800', 1, 'AI_GENERATED', { sourceChanged: true })), /^ok:/, '1 AI_GENERATED sourceChanged=true 정상')
    assert.match(await revisionCase(rev('9800', 1, 'MANUAL_EDIT')), /^ok:/, '2 MANUAL_EDIT 정상')
    assert.match(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED')), /^ok:/, '3 REVIEW_APPLIED 정상')
    assert.match(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED', { confirmedAt: time, isLatestConfirmed: true })), /^ok:/, '3 확정된 REVIEW_APPLIED 정상')
    console.log('PASS A1~A3 EP-WR-07 AI_GENERATED(sourceChanged true/false)·MANUAL_EDIT·REVIEW_APPLIED(확정 포함) 정상 응답 허용')

    // A4: REVIEW_APPLIED의 잘못된 aiJobId(값 있음·숫자·0·빈 문자열·누락)
    for (const [label, aiJobId] of [['ID 문자열', '9007199254740777'], ['숫자', 12], ['"0"', '0'], ['빈 문자열', ''], ['false', false]]) {
      assert.equal(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED', { aiJobId })), 'invalid', '4 REVIEW_APPLIED aiJobId ' + label + ' 거절')
    }
    const noJob = rev('9800', 1, 'REVIEW_APPLIED')
    delete noJob.aiJobId
    assert.equal(await revisionCase(noJob), 'invalid', '4 REVIEW_APPLIED aiJobId 누락은 null로 보지 않음')
    console.log('PASS A4 REVIEW_APPLIED aiJobId가 null이 아니면(작업 ID·숫자·"0"·빈 값·false) 또는 누락이면 거절')

    // A5: REVIEW_APPLIED의 잘못된 sourceChanged(true·false·문자열·누락)
    for (const [label, sourceChanged] of [['true', true], ['false', false], ['"false"', 'false'], ['0', 0]]) {
      assert.equal(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED', { sourceChanged })), 'invalid', '5 REVIEW_APPLIED sourceChanged ' + label + ' 거절')
    }
    const noChanged = rev('9800', 1, 'REVIEW_APPLIED')
    delete noChanged.sourceChanged
    assert.equal(await revisionCase(noChanged), 'invalid', '5 REVIEW_APPLIED sourceChanged 누락 거절')
    console.log('PASS A5 REVIEW_APPLIED sourceChanged가 null이 아니면(true·false·"false"·0) 또는 누락이면 거절')

    // A6: 필수 필드 누락·미지원 sourceType·기존 W1 출처 계약·소속 검증 유지
    for (const field of ['contentRevisionId', 'contentDocumentId', 'revisionNo', 'title', 'body', 'sourceType', 'confirmedAt', 'createdAt', 'isCurrent', 'isLatestConfirmed']) {
      const dto = rev('9800', 1, 'REVIEW_APPLIED')
      delete dto[field]
      assert.equal(await revisionCase(dto), 'invalid', '6 REVIEW_APPLIED ' + field + ' 누락 거절')
    }
    for (const type of ['COMPOSED', 'review_applied', 'REVIEW', 'toString', 'constructor', '__proto__', '', null, 3]) {
      assert.equal(await revisionCase(rev('9800', 1, type)), 'invalid', '6 미지원 sourceType ' + JSON.stringify(type) + ' 거절')
    }
    assert.equal(await revisionCase(rev('9800', 1, 'AI_GENERATED', { aiJobId: null })), 'invalid', '6 AI_GENERATED aiJobId null 거절(기존)')
    assert.equal(await revisionCase(rev('9800', 1, 'AI_GENERATED', { sourceChanged: null })), 'invalid', '6 AI_GENERATED sourceChanged null 거절(기존)')
    assert.equal(await revisionCase(rev('9800', 1, 'MANUAL_EDIT', { aiJobId: '9007199254740777' })), 'invalid', '6 MANUAL_EDIT aiJobId 값 거절(기존)')
    assert.equal(await revisionCase(rev('9800', 1, 'MANUAL_EDIT', { sourceChanged: false })), 'invalid', '6 MANUAL_EDIT sourceChanged 값 거절(기존)')
    const manualNoJob = rev('9800', 1, 'MANUAL_EDIT')
    delete manualNoJob.aiJobId
    assert.equal(await revisionCase(manualNoJob), 'invalid', '6 MANUAL_EDIT aiJobId 누락 거절')
    assert.equal(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED', { contentDocumentId: otherDoc })), 'invalid', '6 다른 문서의 REVIEW_APPLIED 거절(소속)')
    assert.equal(await revisionCase(rev('9801', 1, 'REVIEW_APPLIED')), 'invalid', '6 요청과 다른 버전 ID 거절')
    assert.equal(await revisionCase(rev('9800', 0, 'REVIEW_APPLIED')), 'invalid', '6 revisionNo 0 거절')
    assert.equal(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED', { createdAt: 'not-a-date' })), 'invalid', '6 날짜 형식 거절')
    assert.equal(await revisionCase(rev('9800', 1, 'REVIEW_APPLIED', { confirmedAt: 'x' })), 'invalid', '6 confirmedAt 형식 거절')
    console.log('PASS A6 필수 필드 10개 누락·미지원 sourceType 9종(상속 속성 이름 포함)·기존 AI/MANUAL 계약 위반·다른 문서·다른 ID·번호·날짜 형식 거절')

    // A7·A8: 문서 상세(EP-WR-03)·작업의 문서(EP-WR-13)에서 REVIEW_APPLIED가 현재 글·확정본
    const raCurrent = rev('9810', 2, 'REVIEW_APPLIED', { isCurrent: true })
    const draftDetail = { document: docDto({ currentRevisionId: '9810', state: 'DRAFT', version: '2' }), currentRevision: raCurrent, confirmedRevision: null }
    canned.set('GET /api/documents/' + docA, { data: draftDetail })
    assert.match(await call('getDocumentDetail', [docA]), /^ok:/, '7 EP-WR-03 현재 글 REVIEW_APPLIED')
    canned.set('GET /api/work-projects/9007199254742999/document', { data: { workProjectId: '9007199254742999', document: draftDetail } })
    assert.match(await call('getWorkDocument', ['9007199254742999']), /^ok:/, '7 EP-WR-13 현재 글 REVIEW_APPLIED')
    const raConfirmed = rev('9811', 3, 'REVIEW_APPLIED', { isCurrent: true, isLatestConfirmed: true, confirmedAt: time })
    const confirmedDetail = { document: docDto({ currentRevisionId: '9811', confirmedRevisionId: '9811', state: 'CONFIRMED', version: '4' }), currentRevision: raConfirmed, confirmedRevision: raConfirmed }
    canned.set('GET /api/documents/' + docA, { data: confirmedDetail })
    assert.match(await call('getDocumentDetail', [docA]), /^ok:/, '8 EP-WR-03 확정본 REVIEW_APPLIED')
    const raPastConfirmed = rev('9812', 2, 'REVIEW_APPLIED', { isLatestConfirmed: true, confirmedAt: time })
    const mixedDetail = { document: docDto({ currentRevisionId: '9813', confirmedRevisionId: '9812', state: 'DRAFT_WITH_CONFIRMED_VERSION', version: '4' }),
      currentRevision: rev('9813', 3, 'MANUAL_EDIT', { isCurrent: true }), confirmedRevision: raPastConfirmed }
    canned.set('GET /api/work-projects/9007199254742999/document', { data: { workProjectId: '9007199254742999', document: mixedDetail } })
    assert.match(await call('getWorkDocument', ['9007199254742999']), /^ok:/, '8 EP-WR-13 확정본 REVIEW_APPLIED·현재 글 MANUAL_EDIT')
    // 포인터 검증은 그대로: REVIEW_APPLIED 현재 글의 isCurrent=false, 확정본의 confirmedAt null은 거절
    canned.set('GET /api/documents/' + docA, { data: { ...draftDetail, currentRevision: { ...raCurrent, isCurrent: false } } })
    assert.equal(await call('getDocumentDetail', [docA]), 'invalid', '7 현재 글 isCurrent 불일치 거절(기존)')
    canned.set('GET /api/documents/' + docA, { data: { ...confirmedDetail, confirmedRevision: { ...raConfirmed, confirmedAt: null }, currentRevision: { ...raConfirmed, confirmedAt: null } } })
    assert.equal(await call('getDocumentDetail', [docA]), 'invalid', '8 확정본 confirmedAt null 거절(기존)')
    canned.set('GET /api/documents/' + docA, { data: { ...draftDetail, currentRevision: { ...raCurrent, aiJobId: '9007199254740777' } } })
    assert.equal(await call('getDocumentDetail', [docA]), 'invalid', '7 현재 글 REVIEW_APPLIED의 aiJobId 값 거절')
    console.log('PASS A7·A8 EP-WR-03·13 REVIEW_APPLIED 현재 글·최신 확정본·과거 확정본 허용, 포인터·confirmedAt·aiJobId 검증 유지')

    // A9: 혼합 목록(EP-WR-06 전체·확정 이력)
    const mixed = [rev('9824', 4, 'REVIEW_APPLIED', { isCurrent: true }), rev('9823', 3, 'AI_GENERATED', { sourceChanged: true }),
      rev('9822', 2, 'REVIEW_APPLIED', { confirmedAt: time, isLatestConfirmed: true }), rev('9821', 1, 'MANUAL_EDIT', { confirmedAt: time })]
    canned.set('GET /api/documents/' + docA + '/revisions', { data: { items: mixed, page: 0, size: 20, totalElements: '4', totalPages: 1, hasNext: false } })
    assert.match(await call('listDocumentRevisions', [docA, {}]), /^ok:/, '9 혼합 목록')
    canned.set('GET /api/documents/' + docA + '/revisions', { data: { items: [mixed[2], mixed[3]], page: 0, size: 20, totalElements: '2', totalPages: 1, hasNext: false } })
    assert.match(await call('listDocumentRevisions', [docA, { confirmedOnly: true }]), /^ok:/, '9 확정 이력의 REVIEW_APPLIED')
    canned.set('GET /api/documents/' + docA + '/revisions', { data: { items: [mixed[0], { ...mixed[1], sourceType: 'REVIEW_APPLIED' }, mixed[2], mixed[3]], page: 0, size: 20, totalElements: '4', totalPages: 1, hasNext: false } })
    assert.equal(await call('listDocumentRevisions', [docA, {}]), 'invalid', '9 목록 한 항목의 REVIEW_APPLIED aiJobId 값 거절')
    console.log('PASS A9 EP-WR-06 REVIEW_APPLIED·AI_GENERATED·MANUAL_EDIT 혼합 목록·확정 이력 허용, 항목 하나라도 계약 위반이면 거절')

    // A11·A12: EP-WR-08 no-op 200은 REVIEW_APPLIED 허용, 201은 MANUAL_EDIT만
    const saveBody = { title: '제목 2', body: '본문 2' }
    const savePath = 'POST /api/documents/' + docA + '/revisions'
    canned.set(savePath, { status: 200, data: { document: draftDetail.document, revision: raCurrent } })
    assert.match(await call('saveDocumentRevision', [docA, '2', saveBody]), /^ok:/, '11 EP-WR-08 no-op 200 REVIEW_APPLIED')
    canned.set(savePath, { status: 201, data: { document: { ...draftDetail.document, version: '3' }, revision: raCurrent } })
    assert.equal(await call('saveDocumentRevision', [docA, '2', saveBody]), 'invalid', '12 EP-WR-08 201 REVIEW_APPLIED 거절')
    const created = rev('9814', 3, 'MANUAL_EDIT', { isCurrent: true, title: '제목 2', body: '본문 2' })
    canned.set(savePath, { status: 201, data: { document: { ...draftDetail.document, currentRevisionId: '9814', version: '3' }, revision: created } })
    assert.match(await call('saveDocumentRevision', [docA, '2', saveBody]), /^ok:/, '12 EP-WR-08 201 MANUAL_EDIT 정상(기존)')
    canned.set(savePath, { status: 201, data: { document: { ...draftDetail.document, currentRevisionId: '9814', version: '3' }, revision: { ...created, sourceType: 'AI_GENERATED', aiJobId: '9007199254740777', sourceChanged: false } } })
    assert.equal(await call('saveDocumentRevision', [docA, '2', saveBody]), 'invalid', '12 EP-WR-08 201 AI_GENERATED 거절(기존)')
    canned.set(savePath, { status: 200, data: { document: { ...draftDetail.document, version: '3' }, revision: raCurrent } })
    assert.equal(await call('saveDocumentRevision', [docA, '2', saveBody]), 'invalid', '11 no-op 200인데 version이 바뀌면 거절(기존)')
    console.log('PASS A11·A12 EP-WR-08 no-op 200은 현재 글 REVIEW_APPLIED 허용, 201은 MANUAL_EDIT만(REVIEW_APPLIED·AI_GENERATED 거절), no-op version 검사 유지')

    // A13: EP-WR-09는 AI_GENERATED만, EP-WR-10은 REVIEW_APPLIED 확정 허용
    const selectPath = 'PUT /api/documents/' + docA + '/current-revision'
    canned.set(selectPath, { data: { document: docDto({ currentRevisionId: '9810', state: 'DRAFT', version: '3' }), currentRevision: raCurrent, confirmedRevision: null } })
    assert.equal(await call('selectGeneratedRevision', [docA, '2', '9810']), 'invalid', '13 EP-WR-09 응답 현재 글 REVIEW_APPLIED 거절')
    const aiCurrent = rev('9815', 3, 'AI_GENERATED', { isCurrent: true })
    canned.set(selectPath, { data: { document: docDto({ currentRevisionId: '9815', state: 'DRAFT', version: '3' }), currentRevision: aiCurrent, confirmedRevision: null } })
    assert.match(await call('selectGeneratedRevision', [docA, '2', '9815']), /^ok:/, '13 EP-WR-09 AI_GENERATED 정상(기존)')
    canned.set('PUT /api/documents/' + docA + '/confirmation', { data: confirmedDetail })
    assert.match(await call('confirmDocumentRevision', [docA, '3', '9811']), /^ok:/, 'EP-WR-10 REVIEW_APPLIED 확정 응답')
    assert.equal(selectPuts.length + revisionPosts.length + confirmPuts.length, 0, 'A부 요청은 모두 준비된 응답으로만')
    console.log('PASS A13 EP-WR-09 응답은 AI_GENERATED만(REVIEW_APPLIED 거절), EP-WR-10 REVIEW_APPLIED 확정 응답 허용')

    // ════════════════ B부. 화면(제작 4~7단계) ════════════════
    const button = name => page.getByRole('button', { name, exact: true })
    const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const openWork = async (work, name = step4) => { await page.goto(BASE + '/work/projects/' + work.workProjectId); await heading(name) }
    const titleField = () => page.getByLabel('소개글 제목', { exact: true })
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const mainText = () => page.locator('main').innerText()
    const versionDialog = () => page.getByRole('dialog', { name: '저장된 버전 보기' })
    const inVersion = name => versionDialog().getByRole('button', { name, exact: true })
    const selectButtons = () => versionDialog().getByRole('button', { name: /이 초안 쓰기/ })
    const historyToggle = () => page.getByRole('button', { name: /^버전 기록 (보기|닫기)$/ })
    const historyRows = () => page.locator('section[aria-label="버전 기록"] ol > li')
    const historyText = () => page.locator('section[aria-label="버전 기록"]').innerText()
    const rowButton = no => page.getByRole('button', { name: 'v' + no + ' 내용 보기', exact: true })
    const openHistory = async () => {
      if ((await historyToggle().innerText()) === '버전 기록 닫기') await historyToggle().click()
      await historyToggle().click()
      await until(async () => !/버전 기록을 불러오고 있어요/.test(await historyText()), 'history loaded')
    }
    const docId = entry => entry.document.contentDocumentId
    const snapshot = entry => JSON.stringify({ d: entry.document, r: entry.revisions })
    const writes = entry => revisionPosts.filter(r => r.id === docId(entry)).length + selectPuts.filter(r => r.id === docId(entry)).length + confirmPuts.filter(r => r.id === docId(entry)).length
    // 응답 형식 오류 안내가 화면에 있으면 기록한다(REVIEW_APPLIED를 형식 오류로 거절하던 이전 동작의 증상).
    const noFormatError = async label => {
      const text = await page.locator('body').innerText()
      if (/형식을 확인할 수 없|응답의? 형식/.test(text)) formatErrors.push(label)
      assert.doesNotMatch(text, /형식을 확인할 수 없|응답의? 형식/, label + ': 응답 형식 오류 없음')
    }

    // ── (W2-5A-2) 표시 검증 도구 ──
    const reviewLabel = '검토 제안 반영'
    const reviewNote = 'AI 검토 제안을 반영한 글이에요. 바뀐 문장의 사실을 직접 확인해 주세요.'
    // Summary(dl) 한 행의 값(dd)을 dt 글자로 정확히 찾는다. 화면 전체 문자열 검색 대신 출처 표시 요소만 본다. root: 찾을 범위(기본 main)
    const summaryValue = async (label, root = page.locator('main')) => {
      const row = root.locator('dl > div').filter({ has: page.locator('dt').getByText(label, { exact: true }) })
      assert.equal(await row.count(), 1, label + ' 행은 하나')
      return row.locator('dd').innerText()
    }
    // 검토 반영본의 사실 확인 안내 요소(4·5단계·버전 보기에서 data-source-note="REVIEW_APPLIED")
    const sourceNotes = (root = page.locator('main')) => root.locator('[data-source-note="REVIEW_APPLIED"]')
    // 버전 기록 한 항목의 출처·저장 시각 줄(‘출처 · 시각 저장’)
    const historyMeta = no => historyRows().filter({ has: rowButton(no) }).locator('p').first().innerText()
    // undefined·NaN 글자, 빈 출처(줄 머리의 ‘ · ’, ‘ ·  · ’, ‘vN · ’로 끝남)가 없는지
    const noBlankSource = async (label, root = page.locator('main')) => {
      const text = await root.innerText()
      assert.doesNotMatch(text, /undefined|NaN/, label + ': undefined·NaN 표시 없음')
      assert.doesNotMatch(text, /(^|\n)\s*·|·\s*·|v\d+ · *(\n|$)/, label + ': 빈 출처 표시 없음')
    }
    const shots = []
    const shot = async name => {
      await fs.mkdir(OUT, { recursive: true })
      const file = path.join(OUT, name + '.png')
      await page.screenshot({ path: file, fullPage: true })
      shots.push(file)
    }
    const aiNoticeIn4 = () => page.locator('main p').filter({ hasText: /^현재 글\(v\d+\)은 AI 초안이에요/ })
    // 다른 탭이 서버에 새 버전을 만든 상황(검토 반영 또는 직접 수정, current 이동·문서 version +1)
    const serverRow = (entry, title, body, sourceType) => {
      const row = { contentRevisionId: String(nextRevisionId++), contentDocumentId: docId(entry), revisionNo: entry.revisions.length + 1, title, body,
        sourceType, aiJobId: null, sourceChangedValue: false, confirmedAt: null, createdAt: now() }
      entry.revisions.push(row)
      entry.document.currentRevisionId = row.contentRevisionId
      bumpDoc(entry)
      return row
    }

    // ── B7·B9·B10·B14·B15. 현재 글 REVIEW_APPLIED, 혼합 목록, 읽기 전용 보기(EP-WR-09·08 없음), 포인터·편집 칸 불변 ──
    const work1 = addWork(1, { title: '검토 반영 현재 글' })
    const entry1 = addDocument(work1, [
      { title: '직접 제목', body: '직접 작성 본문' },
      { title: 'AI 제목', body: 'AI 기록 본문', type: 'AI_GENERATED', aiJobId: '9007199254740601' },
      { title: '반영 제목 1', body: '지난 검토 반영 본문', type: 'REVIEW_APPLIED' },
      { title: '반영 제목 2', body: '현재 검토 반영 본문', type: 'REVIEW_APPLIED' },
    ], 3)
    await openWork(work1)
    await noFormatError('B7 현재 글 REVIEW_APPLIED 4단계')
    assert.equal(await titleField().inputValue(), '반영 제목 2', '현재 글(REVIEW_APPLIED) 제목이 편집 칸에')
    assert.equal(await bodyField().inputValue(), '현재 검토 반영 본문', '현재 글(REVIEW_APPLIED) 본문이 편집 칸에')
    assert.doesNotMatch(await mainText(), /현재 글\(v4\)은 AI 초안이에요/, 'REVIEW_APPLIED를 AI 초안으로 안내하지 않음')
    // (W2-5A-2) 1·2: 4단계 현재 글 출처와 사실 확인 안내
    assert.equal(await summaryValue('현재 글'), 'v4 · ' + reviewLabel, '1 4단계 현재 글 출처')
    assert.equal(await summaryValue('확정본'), '아직 없어요')
    assert.equal(await sourceNotes().count(), 1, '2 사실 확인 안내 하나')
    assert.equal(await sourceNotes().innerText(), reviewNote, '2 4단계 사실 확인 안내 문구')
    assert.equal(await aiNoticeIn4().count(), 0, 'AI 초안 안내 없음')
    await noBlankSource('B7 4단계')
    await shot('step4-current-review-applied')
    console.log('PASS B7·1·2 현재 글이 REVIEW_APPLIED인 문서(EP-WR-13) 4단계: 편집 칸 채움, ‘현재 글 v4 · 검토 제안 반영’·사실 확인 안내, 형식 오류·AI 초안 안내·undefined 없음')

    await openHistory()
    await noFormatError('B9 혼합 목록')
    const rows = await historyRows().allInnerTexts()
    assert.deepEqual(rows.map(t => t.match(/^v(\d+)/)[1]), ['4', '3', '2', '1'], 'revisionNo DESC')
    assert.match(rows[0], /현재 글/)
    assert.doesNotMatch(rows[0], /버전 기록에만 있는 AI 초안|입력이 바뀌기 전에 만든 초안/, 'REVIEW_APPLIED에 AI 초안 표시 없음')
    assert.doesNotMatch(rows[1], /AI 초안/, '지난 REVIEW_APPLIED에 AI 초안 표시 없음')
    assert.match(rows[2], /AI 초안\(사실 확인 전\)[\s\S]*버전 기록에만 있는 AI 초안/)
    assert.match(rows[3], /직접 작성·수정/)
    // (W2-5A-2) 9: 항목별 출처 칸(현재 글 여부는 출처가 아니라 isCurrent 꼬리표로만)
    for (const [no, label] of [[4, reviewLabel], [3, reviewLabel], [2, 'AI 초안(사실 확인 전)'], [1, '직접 작성·수정']]) {
      const meta = await historyMeta(no)
      assert.ok(meta.startsWith(label + ' · ') && meta.endsWith(' 저장'), '9 v' + no + ' 출처 칸: ' + meta)
    }
    assert.doesNotMatch(rows[1], /현재 글|확정본/, '지난 REVIEW_APPLIED(v3)는 현재 글·확정본 꼬리표 없음')
    await noBlankSource('B9 전체 버전 기록', page.locator('section[aria-label="버전 기록"]'))
    await shot('history-all-mixed')
    console.log('PASS B9 EP-WR-06 혼합 목록(REVIEW_APPLIED 2·AI·직접) 표시, 현재 글은 isCurrent로, REVIEW_APPLIED에 AI 초안 꼬리표 없음')

    // 편집 칸에 미저장 입력을 만든 뒤 REVIEW_APPLIED 버전을 본다(저장 후/저장하지 않고 이 초안 쓰기가 나타나면 안 되는 상황)
    await bodyField().fill('작가가 고치던 미저장 본문')
    const before1 = snapshot(entry1)
    const gets1 = revisionGets.length
    await rowButton(3).click()
    await until(async () => /지난 검토 반영 본문/.test(await versionDialog().innerText()), 'past review-applied preview')
    assert.equal(revisionGets.length, gets1 + 1, 'EP-WR-07 한 번')
    const dialog3 = await versionDialog().innerText()
    assert.match(dialog3, /v3 · 검토 제안 반영/, '출처 이름이 AI 초안·직접 작성이 아님')
    assert.doesNotMatch(dialog3, /사실을 확인한 글이 아니에요|입력이 바뀌기 전에 만든 초안/, 'AI 초안 주의 문구 없음')
    assert.match(dialog3, /이 버전은 여기서 읽기만 할 수 있어요/)
    // (W2-5A-2) 11: 버전 보기의 출처와 사실 확인 안내
    assert.equal(await summaryValue('버전', versionDialog()), 'v3 · ' + reviewLabel, '11 버전 보기 출처')
    assert.equal(await summaryValue('상태', versionDialog()), '버전 기록에만 있음')
    assert.equal(await sourceNotes(versionDialog()).innerText(), reviewNote, '11 버전 보기 사실 확인 안내')
    await noBlankSource('B10 버전 보기', versionDialog())
    await shot('version-dialog-review-applied')
    assert.equal(await selectButtons().count(), 0, '14 이 초안 쓰기·저장 후/저장하지 않고 이 초안 쓰기 없음')
    // 대화상자 머리의 닫기 단추와 아래 닫기 단추만 있다(그 밖의 동작 없음).
    assert.deepEqual([...new Set(await versionDialog().getByRole('button').evaluateAll(els => els.map(e => e.getAttribute('aria-label') || e.innerText.trim())))].sort(), ['닫기', '저장된 버전 보기 닫기'], '읽기 전용: 닫기만')
    await inVersion('닫기').click()
    await rowButton(4).click()
    await until(async () => /현재 검토 반영 본문/.test(await versionDialog().innerText()), 'current review-applied preview')
    assert.match(await versionDialog().innerText(), /이 버전은 이 상품 소개글의 현재 글이에요/)
    assert.equal(await selectButtons().count(), 0, '14 현재 글 REVIEW_APPLIED에도 고르기 없음')
    assert.equal(await summaryValue('버전', versionDialog()), 'v4 · ' + reviewLabel)
    assert.equal(await summaryValue('상태', versionDialog()), '현재 글')
    assert.equal(await sourceNotes(versionDialog()).count(), 1)
    await inVersion('닫기').click()
    assert.equal(snapshot(entry1), before1, '15 상세 조회 전후 서버 문서 version·currentRevisionId·confirmedRevisionId 불변')
    assert.equal(writes(entry1), 0, '14 EP-WR-08·09·10 요청 0회')
    assert.equal(await bodyField().inputValue(), '작가가 고치던 미저장 본문', '15 편집 칸 입력 불변')
    assert.equal(await titleField().inputValue(), '반영 제목 2')
    console.log('PASS B10·B14·B15 REVIEW_APPLIED 버전 상세(EP-WR-07, 지난·현재) 읽기 전용 표시, 고르기 버튼·EP-WR-08·09 0회, 서버 포인터·version·편집 칸 불변')

    // ── 목록·상세 출처 불일치는 보여주지 않고 다시 불러오기(목록의 출처를 그대로 넘김) ──
    revisionFault = dto => ({ ...dto, sourceType: 'MANUAL_EDIT' })
    await rowButton(3).click()
    await until(async () => /종류가 버전 기록과 달라/.test(await versionDialog().innerText()), 'mismatch REVIEW_APPLIED→MANUAL_EDIT')
    assert.doesNotMatch(await versionDialog().innerText(), /지난 검토 반영 본문/, '불일치 버전 본문을 보이지 않음')
    await inVersion('다시 불러오기').click()
    await until(async () => /지난 검토 반영 본문/.test(await versionDialog().innerText()), 'retry keeps expected REVIEW_APPLIED')
    assert.equal(await selectButtons().count(), 0)
    await inVersion('닫기').click()
    revisionFault = dto => ({ ...dto, sourceType: 'REVIEW_APPLIED' })
    await rowButton(1).click()
    await until(async () => /종류가 버전 기록과 달라/.test(await versionDialog().innerText()), 'mismatch MANUAL_EDIT→REVIEW_APPLIED')
    await inVersion('닫기').click()
    revisionFault = dto => ({ ...dto, sourceType: 'REVIEW_APPLIED', aiJobId: null, sourceChanged: null })
    await rowButton(2).click()
    await until(async () => /이 초안 작업의 결과가 아니라/.test(await versionDialog().innerText()), 'mismatch AI_GENERATED→REVIEW_APPLIED')
    assert.equal(await selectButtons().count(), 0, 'AI 목록 항목이 REVIEW_APPLIED로 오면 고르기 없음')
    await inVersion('닫기').click()
    assert.equal(writes(entry1), 0)
    assert.equal(snapshot(entry1), before1)
    console.log('PASS B10 목록·상세 출처 불일치(REVIEW_APPLIED↔MANUAL_EDIT, AI_GENERATED→REVIEW_APPLIED)는 보이지 않고 다시 불러오기는 목록 출처를 유지, 요청 0회')

    // ── (W2-5A-2) 15. 기존 MANUAL_EDIT 버전 보기 문구 유지(검토 안내 없음) ──
    await rowButton(1).click()
    await until(async () => /직접 작성 본문/.test(await versionDialog().innerText()), 'manual preview')
    assert.equal(await summaryValue('버전', versionDialog()), 'v1 · 직접 작성·수정')
    assert.match(await versionDialog().innerText(), /직접 작성·수정한 지난 버전은 여기서 읽기만 할 수 있어요/)
    assert.equal(await sourceNotes(versionDialog()).count(), 0, 'MANUAL_EDIT에 검토 안내 없음')
    assert.equal(await selectButtons().count(), 0)
    await inVersion('닫기').click()
    assert.equal(writes(entry1), 0)
    console.log('PASS 15 MANUAL_EDIT 버전 보기: ‘v1 · 직접 작성·수정’·기존 읽기 전용 문구 그대로, 검토 안내·고르기 없음')

    // ── B16. 기존 W1 AI 초안 고르기(미저장 입력 저장 후 이 초안 쓰기, EP-WR-08 201 → EP-WR-09) ──
    const aiRow = entry1.revisions[1]
    await rowButton(2).click()
    await until(async () => /AI 기록 본문/.test(await versionDialog().innerText()), 'ai preview')
    assert.match(await versionDialog().innerText(), /v2 · AI 초안/)
    assert.equal(await summaryValue('버전', versionDialog()), 'v2 · AI 초안', '15 AI_GENERATED 버전 보기 출처 그대로')
    assert.match(await versionDialog().innerText(), /사실을 확인한 글이 아니에요/, '15 AI 초안 주의 문구 그대로')
    assert.equal(await sourceNotes(versionDialog()).count(), 0, 'AI 초안에 검토 안내 없음')
    assert.equal(await inVersion('고친 본문 저장 후 이 초안 쓰기').count(), 1, 'AI 초안에는 저장 후 쓰기')
    assert.equal(await inVersion('저장하지 않고 이 초안 쓰기').count(), 1, 'AI 초안에는 저장하지 않고 쓰기')
    const version1 = entry1.document.version
    await inVersion('고친 본문 저장 후 이 초안 쓰기').click()
    await until(async () => entry1.document.currentRevisionId === aiRow.contentRevisionId, 'ai draft selected')
    assert.equal(revisionPosts.filter(r => r.id === docId(entry1)).length, 1, '미저장 입력은 EP-WR-08 한 번')
    assert.equal(entry1.revisions.at(-1).sourceType, 'MANUAL_EDIT')
    assert.equal(entry1.revisions.at(-1).body, '작가가 고치던 미저장 본문')
    assert.deepEqual(selectPuts.at(-1).body, { expectedVersion: String(BigInt(version1) + 1n), contentRevisionId: aiRow.contentRevisionId })
    await until(async () => (await bodyField().inputValue()) === 'AI 기록 본문', 'editor shows selected ai draft')
    await noFormatError('B16 AI 초안 고르기')
    // (W2-5A-2) 15: AI 초안이 현재 글이 되면 기존 AI 초안 표시·안내, 검토 안내 없음
    await until(async () => (await summaryValue('현재 글')) === 'v2 · AI 초안', 'current row ai')
    assert.equal(await aiNoticeIn4().count(), 1, '15 4단계 AI 초안 안내 그대로')
    assert.equal(await sourceNotes().count(), 0, 'AI 초안 현재 글에 검토 안내 없음')
    console.log('PASS B16 기존 W1 AI 초안 보기·고르기(저장 후 이 초안 쓰기: EP-WR-08 201 MANUAL_EDIT → EP-WR-09 최신 version) 정상')

    // ── (W2-5A-2) 3. 충돌·복구: 다른 탭이 REVIEW_APPLIED를 현재 글로 만든 뒤 저장 409 → ‘최신 본문 불러오기’ ──
    const work6 = addWork(6, { title: '충돌 뒤 검토 반영' })
    const entry6 = addDocument(work6, [{ title: 'C 직접 제목', body: 'C 직접 본문' }], 0)
    await openWork(work6)
    assert.equal(await summaryValue('현재 글'), 'v1 · 직접 작성', '15 기존 MANUAL_EDIT 4단계 표시 그대로')
    await bodyField().fill('C 이 탭에서 고친 본문')
    serverRow(entry6, 'C 반영 제목', 'C 다른 탭의 검토 반영 본문', 'REVIEW_APPLIED')
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /다른 탭이나 기기에서 이 상품 소개글이 먼저 저장됐어요/.test(await mainText()), 'conflict alert')
    assert.equal(revisionPosts.filter(r => r.id === docId(entry6)).length, 1, 'EP-WR-08 한 번(409)')
    assert.equal(entry6.revisions.length, 2, '409는 버전을 만들지 않음')
    await button('최신 본문 불러오기').click()
    await until(async () => (await summaryValue('현재 글')) === 'v2 · ' + reviewLabel, 'reloaded current row')
    assert.equal(await bodyField().inputValue(), 'C 다른 탭의 검토 반영 본문')
    assert.equal(await sourceNotes().innerText(), reviewNote, '3 복구 뒤 사실 확인 안내')
    assert.match(await mainText(), /이 탭에 임시 보관한 이전 본문이 있어요/, '고친 본문은 이전 본문으로 보존')
    assert.match(await mainText(), /C 이 탭에서 고친 본문/)
    await noBlankSource('3 충돌 뒤 4단계')
    await shot('step4-conflict-reloaded-review-applied')
    // 서버의 현재 글 요약(behind 안내): 이 탭의 보관 입력은 version 1에서 시작, 이전 본문 자리도 차 있음 → 서버 글은 요약으로만 보인다.
    const work7 = addWork(7, { title: '서버의 현재 글 검토 반영' })
    const entry7 = addDocument(work7, [{ title: 'D 직접 제목', body: 'D 직접 본문' }, { title: 'D 반영 제목', body: 'D 서버의 검토 반영 본문', type: 'REVIEW_APPLIED' }], 1)
    await page.evaluate(([k, id]) => sessionStorage.setItem(k, JSON.stringify({ version: 1, documentId: id,
      input: { baseVersion: '1', fields: { title: 'D 직접 제목', body: 'D 이 탭의 입력' }, at: '2026-11-20T00:00:00.000Z' },
      stale: { baseVersion: '0', fields: { title: 'D 오래된 제목', body: 'D 오래된 이전 본문' }, at: '2026-11-19T00:00:00.000Z' } })),
    [accountStoragePrefix + 'ax-coaching-platform:depth:work-document-recovery:' + docId(entry7), docId(entry7)])
    await openWork(work7)
    const behind = page.locator('[role=alert]').filter({ hasText: '이전 버전의 글에서 시작했고' })
    await behind.waitFor()
    assert.equal(await summaryValue('서버의 현재 글', behind), 'v2 · ' + reviewLabel, '3 서버의 현재 글 출처')
    assert.equal(await summaryValue('현재 글'), 'v2 · ' + reviewLabel)
    assert.equal(await bodyField().inputValue(), 'D 이 탭의 입력', '보관 입력 그대로')
    await noBlankSource('3 behind 안내', behind)
    await shot('step4-behind-server-current-review-applied')
    assert.equal(writes(entry7), 0)
    console.log('PASS 3 충돌(409) 뒤 최신 본문 불러오기: ‘현재 글 v2 · 검토 제안 반영’·사실 확인 안내·고친 본문은 이전 본문, 보관 입력이 뒤처진 경우 ‘서버의 현재 글 v2 · 검토 제안 반영’')

    // ── B8. 확정본이 REVIEW_APPLIED인 문서(CONFIRMED, DRAFT_WITH_CONFIRMED_VERSION) 조회·확정 이력 ──
    const work2 = addWork(2, { title: '검토 반영 확정본' })
    const entry2 = addDocument(work2, [{ title: '직접 제목', body: '첫 본문' }, { title: '확정 반영 제목', body: '확정된 검토 반영 본문', type: 'REVIEW_APPLIED' }], 1, 1)
    // CONFIRMED 문서는 7단계(완료)로 연다(workEntryStep). 그 뒤 ‘본문 수정하기’로 4단계 편집 칸도 확인한다.
    await openWork(work2, step7)
    await noFormatError('B8 CONFIRMED REVIEW_APPLIED 7단계')
    assert.match(await mainText(), /확정 버전\s*v2/)
    assert.match(await mainText(), /확정 반영 제목/)
    // (W2-5A-2) 7: 7단계 확정본 출처
    assert.equal(await summaryValue('확정 버전'), 'v2')
    assert.equal(await summaryValue('확정 글 출처'), reviewLabel, '7 7단계 확정본 출처')
    assert.equal(await summaryValue('확정 글 제목'), '확정 반영 제목')
    await noBlankSource('B8 7단계')
    await shot('step7-confirmed-review-applied')
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading(step4)
    assert.equal(await bodyField().inputValue(), '확정된 검토 반영 본문')
    assert.equal(await summaryValue('현재 글'), 'v2 · ' + reviewLabel)
    assert.match(await summaryValue('확정본'), new RegExp('^v2 · ' + reviewLabel + ' · .+ 확정$'), '4단계 확정본 출처')
    assert.equal(await sourceNotes().count(), 1)
    const work3 = addWork(3, { title: '검토 반영 과거 확정본' })
    const entry3 = addDocument(work3, [{ title: '확정 반영 제목', body: '과거 확정 반영 본문', type: 'REVIEW_APPLIED' }, { title: '그 뒤 직접 제목', body: '그 뒤 직접 본문' }], 1, 0)
    await openWork(work3)
    await noFormatError('B8 DRAFT_WITH_CONFIRMED_VERSION')
    assert.equal(await bodyField().inputValue(), '그 뒤 직접 본문')
    // (W2-5A-2) 8: 4단계에서 현재 글(직접)과 확정본(검토 반영)의 출처 구분, 현재 글이 아니므로 검토 안내 없음
    assert.equal(await summaryValue('현재 글'), 'v2 · 직접 작성', '8 현재 글은 자기 출처')
    assert.match(await summaryValue('확정본'), new RegExp('^v1 · ' + reviewLabel + ' · .+ 확정$'), '8 확정본은 자기 출처')
    assert.equal(await sourceNotes().count(), 0, '현재 글이 검토 반영본이 아니면 안내 없음')
    await noBlankSource('8 4단계')
    await shot('step4-current-manual-confirmed-review-applied')
    await openHistory()
    await button('확정 이력').click()
    await until(async () => /과거 확정 반영 본문|확정 반영 제목/.test(await historyText()) && !/불러오고 있어요/.test(await historyText()), 'confirmed-only list')
    assert.equal(listGets.filter(l => l.id === docId(entry3)).at(-1).search, '?page=0&size=20&confirmedOnly=true')
    assert.match((await historyRows().allInnerTexts())[0], /v1[\s\S]*최신 확정본/)
    // (W2-5A-2) 10: 확정 이력의 출처 칸
    assert.equal(await historyRows().count(), 1)
    assert.ok((await historyMeta(1)).startsWith(reviewLabel + ' · '), '10 확정 이력 출처 칸')
    await noBlankSource('10 확정 이력', page.locator('section[aria-label="버전 기록"]'))
    await shot('history-confirmed-review-applied')
    await rowButton(1).click()
    await until(async () => /과거 확정 반영 본문/.test(await versionDialog().innerText()), 'confirmed review-applied preview')
    assert.match(await versionDialog().innerText(), /최신 확정본/)
    assert.equal(await selectButtons().count(), 0)
    await inVersion('닫기').click()
    assert.equal(writes(entry2) + writes(entry3), 0)
    console.log('PASS B8 확정본이 REVIEW_APPLIED인 문서(CONFIRMED·DRAFT_WITH_CONFIRMED_VERSION) 진입, 확정 이력 목록·상세 읽기 전용')

    // ── EP-WR-10. 현재 글 REVIEW_APPLIED 4→5→확정→6→7 (EP-WR-08 없이 확인 대상 고정) ──
    const work4 = addWork(4, { title: '검토 반영 확정하기' })
    const entry4 = addDocument(work4, [{ title: '직접 제목', body: '첫 본문' }, { title: '확정할 반영 제목', body: '확정할 검토 반영 본문', type: 'REVIEW_APPLIED' }], 1)
    await openWork(work4)
    await next().click()
    await heading(step5)
    await noFormatError('5단계 REVIEW_APPLIED')
    assert.equal(revisionPosts.filter(r => r.id === docId(entry4)).length, 0, '현재 글과 같으면 EP-WR-08 없음(REVIEW_APPLIED를 MANUAL_EDIT로 복제하지 않음)')
    assert.equal(await page.locator('main article p').innerText(), '확정할 검토 반영 본문')
    // (W2-5A-2) 4·5: 5단계 확인 대상 출처·사실 확인 안내(AI 초안 안내와 구분)
    assert.match(await summaryValue('확인할 글'), new RegExp('^v2 · ' + reviewLabel + ' · .+ 저장$'), '4 5단계 확인할 글 출처')
    assert.equal(await sourceNotes().innerText(), reviewNote, '5 5단계 사실 확인 안내')
    assert.equal(await page.locator('main p').filter({ hasText: /^이 글은 AI 초안이에요/ }).count(), 0, 'AI 초안 안내 없음')
    await noBlankSource('5단계')
    await shot('step5-review-applied')
    await next().click()
    await heading(step6)
    assert.deepEqual(confirmPuts.filter(c => c.id === docId(entry4))[0].body, { expectedVersion: '2', contentRevisionId: entry4.revisions[1].contentRevisionId })
    assert.equal(entry4.document.confirmedRevisionId, entry4.revisions[1].contentRevisionId)
    assert.ok(entry4.revisions[1].confirmedAt)
    assert.equal(entry4.revisions.length, 2, '확정은 새 버전을 만들지 않음')
    await next().click()
    await heading(step7)
    await noFormatError('7단계 REVIEW_APPLIED 확정본')
    assert.match(await mainText(), /확정 버전\s*v2/)
    assert.equal(await summaryValue('확정 글 출처'), reviewLabel)
    console.log('PASS 4·5·6 EP-WR-10 현재 글 REVIEW_APPLIED를 4→5(EP-WR-08 없음, ‘확인할 글 v2 · 검토 제안 반영’·사실 확인 안내)→확정(expectedVersion·버전 ID)→6→7(‘확정 글 출처 검토 제안 반영’), 새 버전 없음')

    // ── (W2-5A-2) 13. REVIEW_APPLIED 확정본 내보내기(TXT, 기존 내보내기 창·쓰기 요청 없음) ──
    const exportDialog = () => page.getByRole('dialog', { name: '상품 소개글 내보내기' })
    // W2-5B-R1: UI-5C(1133d50)의 3단계 내보내기 마법사(형식 고르기 → 다음으로 → 파일 받기)에 맞춰 조작 절차만 고쳤다. 대상·본문·파일 이름·쓰기 0회 기대값은 그대로다.
    const exportNext = () => exportDialog().getByRole('button', { name: '다음으로', exact: true })
    const runExport = () => exportDialog().getByRole('button', { name: '파일 받기', exact: true })
    const openMore = async () => { const more = page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }); if ((await more.getAttribute('open')) === null) await more.locator('summary').click() }
    const openExport = async () => {
      await openMore()
      await button('파일 내보내기').click()
      await exportDialog().waitFor()
      await until(async () => /내보낼 확정본/.test(await exportDialog().innerText()) && !(await exportNext().isDisabled()), 'export ready')
    }
    const closeExport = async () => { await page.keyboard.press('Escape'); await exportDialog().waitFor({ state: 'detached' }) }
    const writes4 = writes(entry4)
    await openExport()
    // 이전 창의 ‘유형 배지(상품 소개글)·확정 v2’는 마법사에서 ‘창 이름 상품 소개글 내보내기’와 ‘제목 · 확정 v2’ 대상 줄로 바뀌었다.
    assert.match(await exportDialog().innerText(), /확정할 반영 제목 · 확정 v2/)
    const txtFormat = exportDialog().getByRole('group', { name: '파일 형식' }).getByRole('button', { name: /TXT 문서/ })
    await txtFormat.click()
    assert.equal(await txtFormat.getAttribute('aria-pressed'), 'true', 'TXT 형식 선택')
    await exportNext().click()
    await until(async () => !(await runExport().isDisabled()), 'export step 2')
    const downloadEvent = page.waitForEvent('download', { timeout: 90000 })
    await runExport().click()
    const downloaded = await downloadEvent
    const txt = await fs.readFile(await downloaded.path(), 'utf8')
    assert.equal(txt, '확정할 검토 반영 본문', '13 TXT = REVIEW_APPLIED 확정본 본문')
    assert.ok(downloaded.suggestedFilename().endsWith('_v2.txt'), '파일 이름: ' + downloaded.suggestedFilename())
    await until(async () => /다운로드를 브라우저에 요청했어요/.test(await exportDialog().innerText()), 'download requested message')
    await shot('step7-export-review-applied')
    await closeExport()
    assert.equal(writes(entry4), writes4, '13 내보내기는 쓰기 요청 없음')
    console.log('PASS 13 REVIEW_APPLIED 확정본 내보내기: 창에 ‘확정 v2’, TXT 본문 = 확정본, 파일 이름 _v2, 쓰기 요청 0회')

    // ── (W2-5A-2) 8. 7단계에서 현재 글(다른 탭의 직접 수정)과 확정본(검토 반영)이 다를 때 출처 구분 ──
    serverRow(entry4, '다른 탭 직접 제목', '다른 탭 직접 본문', 'MANUAL_EDIT')
    await openExport()
    await closeExport()
    await button('최신 상태 불러오기').click()
    await until(async () => /확정한 뒤 저장한 현재 글 v3/.test(await mainText()), 'reloaded draft-with-confirmed')
    assert.equal(await summaryValue('확정 버전'), 'v2')
    assert.equal(await summaryValue('확정 글 출처'), reviewLabel, '8 확정본 출처는 확정본(v2) 것')
    assert.match(await page.locator('main p[role=note]').innerText(), /확정한 뒤 저장한 현재 글 v3\(직접 작성·수정\)이 있어요/, '8 현재 글은 자기 출처로 따로')
    await noBlankSource('8 7단계')
    await shot('step7-confirmed-review-applied-current-manual')
    console.log('PASS 7·8 7단계: 확정 글 출처는 확정본 v2(검토 제안 반영), 확정 뒤 현재 글 v3은 ‘직접 작성·수정’으로 구분')

    if (process.argv.includes('--accessibility')) {
      const sizes = [[1440, 900], [768, 1024], [375, 812], [720, 450], [384, 512], [320, 256]]
      const summaryRow = label => page.locator('main dl > div').filter({ has: page.getByText(label, { exact: true }) }).locator('dd')
      const verifyLayout = async (scope = page) => {
        const problems = await scope.locator('button, a[href], summary, input, textarea, [aria-describedby]').evaluateAll(elements => {
          const width = document.documentElement.clientWidth
          const errors = []
          if (document.documentElement.scrollWidth > width) errors.push('가로 스크롤')
          for (const element of elements) {
            const bounds = element.getBoundingClientRect()
            if (!bounds.width || !bounds.height) continue
            if (bounds.left < -1 || bounds.right > width + 1) errors.push('화면 폭 밖: ' + (element.textContent || element.tagName).trim())
            for (const id of (element.getAttribute('aria-describedby') ?? '').split(/\s+/).filter(Boolean)) {
              if (!document.getElementById(id)?.textContent.trim()) errors.push('aria-describedby: ' + id)
            }
          }
          return errors
        })
        assert.deepEqual(problems, [])
      }
      const reachesScreen = (locator, scroll = false) => locator.evaluate((element, shouldScroll) => {
        if (shouldScroll) element.scrollIntoView({ block: 'center', inline: 'nearest' })
        const bounds = element.getBoundingClientRect()
        const x = (bounds.left + bounds.right) / 2
        const top = Math.max(0, bounds.top)
        const footer = document.querySelector('[aria-label="저장 상태와 다음 동작"]') // UI-R4: 푸터 대신 본문 슬롯 맨 아래 줄
        const usableBottom = footer && !element.closest('[aria-label="저장 상태와 다음 동작"], dialog') ? footer.getBoundingClientRect().top : innerHeight
        const bottom = Math.min(usableBottom, bounds.bottom)
        if (bottom <= top) return false
        return [0.25, 0.5, 0.75].some(fraction => element.contains(document.elementFromPoint(x, top + (bottom - top) * fraction)))
      }, scroll)
      const readText = async (locator, expected) => {
        assert.match(await locator.innerText(), expected)
        assert.ok(await reachesScreen(locator, true), '스크롤 뒤에도 텍스트에 접근할 수 없음: ' + expected)
        const fits = await locator.evaluate(element => {
          const range = document.createRange()
          range.selectNodeContents(element)
          const width = document.documentElement.clientWidth
          return [...range.getClientRects()].every(rect => rect.left >= 0 && rect.right <= width + 1)
            && element.scrollWidth <= element.clientWidth + 1 && element.scrollHeight <= element.clientHeight + 1
        })
        assert.ok(fits, '출처 또는 안내 잘림: ' + expected)
      }
      const active = locator => locator.evaluate(element => document.activeElement === element)
      const tabTo = async locator => {
        for (let i = 0; i < 45 && !await active(locator); i++) await page.keyboard.press('Tab')
        const name = await locator.evaluate(element => element.getAttribute('aria-label') || element.labels?.[0]?.textContent || element.textContent)
        assert.ok(await active(locator), 'Tab으로 도달할 수 없음: ' + name)
        if (!await reachesScreen(locator)) {
          const positions = await locator.evaluate(element => ({ control: element.getBoundingClientRect().toJSON(), footerTop: document.querySelector('[aria-label="저장 상태와 다음 동작"]')?.getBoundingClientRect().top, scrollY, innerHeight }))
          assert.fail('Tab 초점이 가려짐: ' + name + ' ' + JSON.stringify(positions))
        }
      }
      const dialogTitle = () => versionDialog().getByRole('heading', { name: '저장된 버전 보기' })
      for (let i = 0; i < sizes.length; i++) {
        const [width, height] = sizes[i]
        const label = `${width}x${height}`
        await page.setViewportSize({ width, height })
        const work = addWork(100 + i, { title: '검토 반영 뷰포트 ' + label })
        addDocument(work, [
          { title: '먼저 확정한 반영 제목', body: '먼저 확정한 본문', type: 'REVIEW_APPLIED' },
          { title: '지금 검토 반영한 제목', body: '지금 검토 반영한 본문', type: 'REVIEW_APPLIED' },
        ], 1, 0)
        await openWork(work)
        await verifyLayout()
        await readText(summaryRow('현재 글'), /v2 · 검토 제안 반영/)
        await readText(summaryRow('확정본'), /v1 · 검토 제안 반영/)
        await readText(sourceNotes(), /바뀐 문장의 사실을 직접 확인해 주세요/)
        await tabTo(titleField())
        await tabTo(bodyField())
        assert.ok(await reachesScreen(bodyField(), true), '스크롤 후 본문 입력 칸에 접근할 수 없음')
        const originalBody = await bodyField().inputValue()
        await page.keyboard.press('End')
        await page.keyboard.type('!')
        assert.equal(await bodyField().inputValue(), originalBody + '!')
        await page.keyboard.press('Backspace')
        assert.equal(await bodyField().inputValue(), originalBody)
        await tabTo(historyToggle())
        await page.keyboard.press('Enter')
        await rowButton(2).waitFor()
        await verifyLayout()
        await readText(historyRows().first().locator('p'), /검토 제안 반영/)
        await tabTo(rowButton(2))
        assert.ok(await rowButton(2).getAttribute('aria-describedby'))
        await page.keyboard.press('Enter')
        await sourceNotes(versionDialog()).waitFor()
        assert.ok(await active(dialogTitle()), '버전 상세를 열면 제목에 초점')
        await verifyLayout(versionDialog())
        await readText(sourceNotes(versionDialog()), /바뀐 문장의 사실을 직접 확인해 주세요/)
        await tabTo(versionDialog().getByRole('button', { name: '저장된 버전 보기 닫기' }))
        assert.equal(await selectButtons().count(), 0)
        await page.keyboard.press('Escape')
        await versionDialog().waitFor({ state: 'detached' })
        await until(() => active(rowButton(2)), '버전 상세를 연 버튼으로 초점 복귀')
        assert.ok(await reachesScreen(rowButton(2)), '복귀한 초점이 하단 바에 가려짐')
        await page.keyboard.press('Shift+Tab')
        assert.ok(await active(button('확정 이력')))
        await page.keyboard.press('Enter')
        await rowButton(1).waitFor()
        await until(async () => await rowButton(2).count() === 0, '확정 이력만 표시')
        await readText(historyRows().first().locator('p'), /검토 제안 반영/)
        await tabTo(rowButton(1))
        await verifyLayout()
        await tabTo(next())
        await page.keyboard.press('Enter')
        await heading(step5)
        assert.ok(await active(page.getByRole('heading', { name: step5 })))
        await verifyLayout()
        await readText(summaryRow('확인할 글'), /v2 · 검토 제안 반영/)
        await readText(sourceNotes(), /바뀐 문장의 사실을 직접 확인해 주세요/)
        await tabTo(next())
        await page.keyboard.press('Enter')
        await heading(step6)
        await tabTo(next())
        await page.keyboard.press('Enter')
        await heading(step7)
        assert.ok(await active(page.getByRole('heading', { name: step7 })))
        await readText(summaryRow('확정 글 출처'), /검토 제안 반영/)
        await tabTo(page.getByText('다시 수정하거나 활용하기', { exact: true }))
        await page.keyboard.press('Enter')
        await tabTo(button('본문 수정하기'))
        await tabTo(button('파일 내보내기'))
        await verifyLayout()
        await shot('accessibility-' + label)
        console.log('PASS 접근성 ' + label + ' 4·5·7단계 출처, 전체·확정 이력, 버전 상세, Tab·Esc·초점 복귀, 고정 하단 바 및 aria-describedby')
      }
    }

    // ════════════════ C부. 상태 관리 계층(selectDraft) 요청 전 차단 ════════════════
    // 화면 버튼은 B부에서 숨겨짐을 확인했다. 여기서는 훅을 직접 렌더링해, 버튼이 없어도 selectDraft가 AI_GENERATED가 아닌 미리보기에서
    // EP-WR-08(저장 후 쓰기)·EP-WR-09를 보내지 않는지 확인한다. 같은 React 인스턴스를 쓰려고 Vite가 변환한 모듈의 의존 URL을 읽는다.
    const work5 = addWork(5, { title: '훅 차단 확인' })
    const entry5 = addDocument(work5, [{ title: 'AI 제목', body: 'AI 본문', type: 'AI_GENERATED', aiJobId: '9007199254740602' },
      { title: '반영 제목', body: '반영 본문', type: 'REVIEW_APPLIED' }, { title: '직접 제목', body: '직접 본문' }], 2)
    const before5 = snapshot(entry5)
    // React DOM은 HTML 문서가 필요하다. 앱을 부팅하지 않는 같은 출처의 빈 HTML을 검증 경로로만 돌려준다(Vite 모듈 import는 그대로).
    await context.route(BASE + '/__verify-probe', r => r.fulfill({ contentType: 'text/html; charset=utf-8', body: '<!doctype html><meta charset="utf-8"><title>probe</title><body></body>' }))
    await page.goto(BASE + '/__verify-probe')
    const probe = await page.evaluate(async ({ detail, reviewId, manualId, aiId }) => {
      const wait = async (check, label) => { for (let i = 0; i < 200; i++) { if (check()) return; await new Promise(r => setTimeout(r, 25)) } throw new Error('timeout ' + label) }
      const editorSrc = await (await fetch('/src/app/workDocumentEditor.js')).text()
      const mainSrc = await (await fetch('/src/main.jsx')).text()
      const reactUrl = editorSrc.match(/"(\/node_modules\/\.vite\/deps\/react\.js[^"]*)"/)[1]
      const domUrl = mainSrc.match(/"(\/node_modules\/\.vite\/deps\/react-dom_client\.js[^"]*)"/)[1]
      const reactMod = await import(reactUrl)
      const React = reactMod.default ?? reactMod
      const domMod = await import(domUrl)
      const createRoot = domMod.createRoot ?? domMod.default.createRoot
      const E = await import('/src/app/workDocumentEditor.js')
      const el = document.createElement('div')
      document.body.append(el)
      function Probe() { window.__probe = E.useWorkDocumentEditor(detail, '훅 차단 확인'); return null }
      // UI-5B: 인증 병합 뒤 훅은 AuthContext의 세션(useSession)을 읽는다. 앱과 같은 방식(createSessionTransport + bindBusinessApi)으로 모의 계정 세션을 공급한다.
      const A = await import('/src/app/authState.js')
      const S = await import('/src/services/api/session.js')
      const B = await import('/src/services/api/business.js')
      const auth = await import('/src/services/api/auth.js')
      const session = S.createSessionTransport({ accountId: '1', loginId: 'tester', creatorProfileId: '1', sessionContext: '11111111-1111-1111-1111-111111111111' }, auth.fetchCsrf, () => {})
      session.api = B.bindBusinessApi(session)
      createRoot(el).render(React.createElement(A.AuthContext.Provider, { value: { phase: 'authenticated', session } }, React.createElement(Probe)))
      await wait(() => window.__probe?.detail, 'mount')
      const p = () => window.__probe
      const out = {}
      p().setField('body', '훅의 미저장 본문')
      await wait(() => p().dirty, 'dirty')
      // 읽기 전용 출처가 아닌 값으로 작업 ID 없이 열기: 요청 없이 멈춤
      await p().openDraft(null, aiId, 'history', 'AI_GENERATED')
      out.openAiWithoutJob = p().draftView
      await p().openDraft(null, reviewId, 'history', 'COMPOSED')
      out.openComposed = p().draftView
      // REVIEW_APPLIED 읽기 전용 보기 → ready
      await p().openDraft(null, reviewId, 'history', 'REVIEW_APPLIED')
      await wait(() => p().draftView?.phase === 'ready', 'review ready')
      out.reviewView = { phase: p().draftView.phase, sourceType: p().draftView.revision.sourceType, expectedType: p().draftView.expectedType }
      out.selectSave = await p().selectDraft('save', '직접 제목')
      out.selectKeep = await p().selectDraft('keep', '직접 제목')
      out.selectPlain = await p().selectDraft('plain', '직접 제목')
      out.recheck = await p().recheckSelect('직접 제목')
      out.afterReview = { dirty: p().dirty, body: p().form.body, version: p().detail.document.version, current: p().detail.document.currentRevisionId, saving: p().saving }
      // 생략한 sourceType은 이전과 같이 MANUAL_EDIT로 본다(호환)
      await p().openDraft(null, manualId)
      await wait(() => p().draftView?.phase === 'ready', 'manual ready')
      out.manualExpected = p().draftView.expectedType
      out.selectManual = await p().selectDraft('save', '직접 제목')
      out.afterManual = { dirty: p().dirty, body: p().form.body, version: p().detail.document.version, current: p().detail.document.currentRevisionId }
      p().closeDraft()
      return out
    }, { detail: detail(entry5), reviewId: entry5.revisions[1].contentRevisionId, manualId: entry5.revisions[2].contentRevisionId, aiId: entry5.revisions[0].contentRevisionId })
    assert.equal(probe.openAiWithoutJob, null, '작업 ID 없이 AI_GENERATED로 열기는 요청 없이 멈춤')
    assert.equal(probe.openComposed, null, '읽기 전용이 아닌 출처는 요청 없이 멈춤')
    assert.deepEqual(probe.reviewView, { phase: 'ready', sourceType: 'REVIEW_APPLIED', expectedType: 'REVIEW_APPLIED' })
    assert.deepEqual([probe.selectSave, probe.selectKeep, probe.selectPlain, probe.recheck], [false, false, false, false], 'REVIEW_APPLIED selectDraft·recheck 모두 거절')
    assert.equal(probe.manualExpected, 'MANUAL_EDIT')
    assert.equal(probe.selectManual, false, 'MANUAL_EDIT selectDraft 거절')
    for (const after of [probe.afterReview, probe.afterManual]) {
      assert.equal(after.dirty, true, '편집 칸 미저장 입력 유지')
      assert.equal(after.body, '훅의 미저장 본문')
      assert.equal(after.version, entry5.document.version, '기준 문서 version 불변')
      assert.equal(after.current, entry5.document.currentRevisionId, '기준 문서 currentRevisionId 불변')
    }
    assert.equal(writes(entry5), 0, '훅 계층: EP-WR-08·09·10 요청 0회')
    assert.equal(snapshot(entry5), before5)
    assert.equal(revisionGets.filter(g => g.id === docId(entry5)).length, 2, 'EP-WR-07은 읽기 전용 보기 2번만(멈춘 열기는 요청 없음)')
    console.log('PASS C selectDraft(save·keep·plain)·recheckSelect는 REVIEW_APPLIED·MANUAL_EDIT 미리보기에서 요청 전에 false, 작업 ID 없는 AI·미지원 출처 열기는 요청 없음, 입력·포인터 불변')

    // ── 공통 ──
    assert.deepEqual(unexpected, [], '예기치 않은 요청(AI 생성·작업 조회 포함) 없음: ' + unexpected.join(', '))
    assert.deepEqual(errors, [], 'pageerror 없음: ' + errors.join(' | '))
    assert.deepEqual(formatErrors, [])
    console.log('PASS 공통 AI 생성(EP-WR-05)·작업 조회(D-AI-01) 요청 0회, 예기치 않은 요청·pageerror 없음')
    console.log('SHOTS ' + shots.length + '장: ' + OUT)
  } finally {
    await browser.close()
  }
}

main().catch(err => { console.error(err); process.exit(1) })
