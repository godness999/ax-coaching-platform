// UI-R0: 현재 React 화면을 원본과 같은 상태 ID·뷰포트로 캡처한다(모의 HTTP, 실제 서버·DB·AI 호출 없음, 제품 코드 변경 없음).
// 문답·상품·사진·정리·결과물은 ui-3b의 checkpoint fake(completeReady)를, 제작 작업·상품 소개글은 이 파일의 최소 fake를 쓴다.
// 비교가 공정하도록 공방·작가·상품·작업 이름과 사진 파일은 원본 예시와 같은 값을 쓴다(사진 파일은 원본 ZIP의 견본 PNG, 하네스 안에서만 사용).
// 실행(Vite 실행 중): PW_CORE=<playwright-core> BASE=http://127.0.0.1:<port> V28=<DEPTH_complete_v28> OUT=<저장소 밖> node docs/verification/ui-r0/capture-react.cjs [id필터]
const fs = require('node:fs')
const path = require('node:path')
const H = require('../ui-3b/harness.cjs')
const { measureInPage } = require('./measure.cjs')

const V28 = process.env.V28 || path.join(process.env.TEMP, 'v28x/DEPTH_complete_v28')
const OUT = process.env.OUT || path.join(process.env.TEMP, 'ui-r0')
const BASE = H.BASE
const SIZES = (process.env.SIZES || '1280x720,1920x1080,390x844').split(',').map((s) => s.split('x').map(Number))
const filter = process.argv[2] ? new RegExp(process.argv[2]) : null
const PHOTO = fs.readFileSync(path.join(V28, 'source/main/assets/images/1a3bcc80a65de0dc.png'))
const pid = H.productId
const time = '2026-12-01T01:00:00.000000Z'
const BODY = '작은 색으로 깊어지는 일상\n\n손으로 완성한 칠보 고양이 팔찌입니다. 순동 위에 유약을 올리고 불에 구워 칠보 특유의 색을 담았습니다.\n\n길이를 조절할 수 있는 끈으로 일상에서 편하게 착용할 수 있습니다.\n\n소재: 순동 칠보, 끈\n가격: 38,000원\n제작 기간은 주문 전 문의해 주세요.'

function names(fake) {
  Object.assign(fake.state.profile, { creatorName: '모아', workField: '칠보 공예', workshopName: '모아 공방', region: '경기 안성시' })
  for (const p of fake.state.products || []) Object.assign(p, { name: '칠보 고양이 팔찌', material: '순동 칠보, 끈', price: '38000' })
  fake.derive()
  // 이름을 바꾸면 ABOUT 정리 입력 해시가 바뀐다. 완료 상태 fake는 같은 값으로 다시 확인해 둔다(화면 밖 준비).
  if (fake.state.status?.complete === false && fake.state.checkpoints?.[0]?.acceptedAt) { H.acceptStage(fake, 'ABOUT'); fake.derive() }
  return fake
}

// ── 제작 작업·상품 소개글 최소 fake(API.md B13·D-WK 계약 형태) ──
function workFake({ empty = false } = {}) {
  const works = new Map(), docs = new Map()
  let rev = 9500n, docId = 7500n
  const add = (n, step, doc) => {
    const w = { workProjectId: String(9007199254745900n + BigInt(n)), version: '3', workType: 'DETAIL_PAGE', productId: pid, productAvailable: true,
      title: '칠보 팔찌 소개 페이지', context: '처음 칠보를 만나는 사람에게 소재와 쓰임을 전하고 싶어요.', concept: '소재와 쓰임을 먼저 보여주는 구성', step, status: 'DRAFT', createdAt: time, updatedAt: time }
    works.set(w.workProjectId, w)
    if (doc) {
      const r = { contentRevisionId: String(rev++), revisionNo: 1, title: '칠보 고양이 팔찌', body: BODY, sourceType: 'MANUAL_EDIT', aiJobId: null, sourceChangedValue: false, confirmedAt: doc === 'confirmed' ? time : null, createdAt: time }
      const d = { contentDocumentId: String(docId++), productId: pid, workProjectId: w.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
        currentRevisionId: r.contentRevisionId, confirmedRevisionId: doc === 'confirmed' ? r.contentRevisionId : null, archivedAt: null, version: doc === 'confirmed' ? '2' : '1', createdAt: time, updatedAt: time }
      r.contentDocumentId = d.contentDocumentId
      docs.set(w.workProjectId, { document: d, revisions: [r] })
    }
    return w
  }
  if (!empty) { add(0, 0); add(1, 1); add(2, 2); add(3, 3); add(4, 3, 'draft'); add(7, 3, 'confirmed') }
  const ids = [...works.keys()]
  const stateOf = (d) => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
  const dto = (e, r) => { const { sourceChangedValue, ...row } = r; return { ...row, sourceChanged: r.sourceType === 'AI_GENERATED' ? sourceChangedValue : null, isCurrent: r.contentRevisionId === e.document.currentRevisionId, isLatestConfirmed: r.contentRevisionId === e.document.confirmedRevisionId } } // eslint-disable-line no-unused-vars
  const detail = (e) => { const d = { ...e.document, state: stateOf(e.document), productMatchesWork: true }; const f = (id) => { const r = e.revisions.find((x) => x.contentRevisionId === id); return r ? dto(e, r) : null }; return { document: d, currentRevision: f(d.currentRevisionId), confirmedRevision: f(d.confirmedRevisionId) } }
  const byDoc = (id) => [...docs.values()].find((e) => e.document.contentDocumentId === id)
  const bump = (e) => { e.document.version = String(BigInt(e.document.version) + 1n) }
  async function route(r, reply, fail) {
    const req = r.request(), url = new URL(req.url()), p = url.pathname, method = req.method()
    if (p === '/api/work-projects' && method === 'GET') { const rows = [...works.values()]; return reply({ items: rows, page: 0, size: 100, totalElements: String(rows.length), totalPages: rows.length ? 1 : 0, hasNext: false }) }
    let m = p.match(/^\/api\/work-projects\/(\d+)$/)
    if (m && works.has(m[1])) {
      const w = works.get(m[1])
      if (method === 'GET') return reply(w)
      if (method === 'PATCH') { const b = req.postDataJSON(); delete b.expectedVersion; Object.assign(w, b, { version: String(BigInt(w.version) + 1n) }); return reply(w) }
    }
    m = p.match(/^\/api\/work-projects\/(\d+)\/document$/)
    if (m && works.has(m[1])) {
      if (method === 'GET') { const e = docs.get(m[1]); return reply({ workProjectId: m[1], document: e ? detail(e) : null }) }
      if (method === 'POST') { if (!docs.has(m[1])) { const d = { contentDocumentId: String(docId++), productId: pid, workProjectId: m[1], documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null, currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, version: '0', createdAt: time, updatedAt: time }; docs.set(m[1], { document: d, revisions: [] }); return reply(detail(docs.get(m[1])), 201) } return reply(detail(docs.get(m[1]))) }
    }
    m = p.match(/^\/api\/documents\/(\d+)$/)
    if (m && method === 'GET') { const e = byDoc(m[1]); return e ? reply(detail(e)) : fail(404, 'RESOURCE_NOT_FOUND', '없는 문서') }
    m = p.match(/^\/api\/documents\/(\d+)\/revisions\/(\d+)$/)
    if (m && method === 'GET') { const e = byDoc(m[1]); const row = e?.revisions.find((x) => x.contentRevisionId === m[2]); return row ? reply(dto(e, row)) : fail(404, 'RESOURCE_NOT_FOUND', '없음') }
    m = p.match(/^\/api\/documents\/(\d+)\/revisions$/)
    if (m && method === 'GET') { const e = byDoc(m[1]); const rows = [...e.revisions].reverse(); return reply({ items: rows.map((x) => dto(e, x)), page: 0, size: 20, totalElements: String(rows.length), totalPages: 1, hasNext: false }) }
    if (m && method === 'POST') { const e = byDoc(m[1]); const b = req.postDataJSON(); const row = { contentRevisionId: String(rev++), contentDocumentId: m[1], revisionNo: e.revisions.length + 1, title: b.title, body: b.body, sourceType: 'MANUAL_EDIT', aiJobId: null, sourceChangedValue: false, confirmedAt: null, createdAt: time }; e.revisions.push(row); e.document.currentRevisionId = row.contentRevisionId; bump(e); const d = detail(e); return reply({ document: d.document, revision: d.currentRevision }, 201) }
    m = p.match(/^\/api\/documents\/(\d+)\/generations$/)
    if (m && method === 'POST') return reply({ aiJobId: '9007199254740500', purpose: 'PRODUCT_DESCRIPTION', status: 'PENDING', statusUrl: '/api/ai-jobs/9007199254740500', pollAfterMs: 2000, replayed: false }, 202)
    if (p === '/api/ai-jobs/9007199254740500' && method === 'GET') return reply({ aiJobId: '9007199254740500', productId: pid, purpose: 'PRODUCT_DESCRIPTION', status: 'RUNNING', simulated: true, modelName: 'depth-template-v1', errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: time, finishedAt: null, inputTokens: null, outputTokens: null, result: null, sourceChanged: false, version: '1', createdAt: time, updatedAt: time, pollAfterMs: 2000 })
    m = p.match(/^\/api\/documents\/(\d+)\/confirmation$/)
    if (m && method === 'PUT') { const e = byDoc(m[1]); const b = req.postDataJSON(); const row = e.revisions.find((x) => x.contentRevisionId === b.contentRevisionId); row.confirmedAt = time; e.document.confirmedRevisionId = row.contentRevisionId; bump(e); return reply(detail(e)) }
    return null
  }
  return { route, ids }
}

// 문답 결과물(D-RS-01): 확정본 두 개와 그 머리 정보를 같은 값으로 맞춘다(readResultHistory 일치 검사).
function seedResults(fake) {
  const at = '2026-12-01T03:00:00Z'
  const rows = [
    { resultId: '9100', documentId: '800', resultSource: 'BRAND_DOCUMENT', documentType: 'BRAND_DOCUMENT', title: '모아 공방 브랜드 문서', version: 1, body: '모아 공방의 브랜드 기준 정리(검증용 문장).', confirmedAt: at },
    { resultId: '9101', documentId: '805', resultSource: 'CHECKPOINT_ABOUT', documentType: 'STAGE_SUMMARY', title: '작가 소개 정리', version: 1, body: '작가 소개 정리 확정본(검증용 문장).', confirmedAt: at },
  ]
  fake.state.resultHeads = rows.map((r) => ({ latestResultId: r.resultId, resultSource: r.resultSource, latestVersion: r.version }))
  return rows
}

async function session(browser, size, { fake, work, anon = false, results = [] }) {
  const context = await browser.newContext({ viewport: { width: size[0], height: size[1] }, deviceScaleFactor: 1 })
  const page = await context.newPage()
  page.setDefaultTimeout(9000)
  const errors = [], calls = []
  page.on('pageerror', (e) => errors.push(e.message))
  await context.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const key = request.method() + ' ' + pathname
    calls.push(key)
    const meta = { requestId: 'ui-r0', replayed: false }
    const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta } })
    const fail = (status, code, message) => route.fulfill({ status, json: { error: { code, message, fieldErrors: [], details: {} }, meta } })
    if (key === 'GET /api/auth/csrf') return reply({ headerName: 'X-CSRF-TOKEN', token: 'tok123' })
    if (key === 'GET /api/auth/me') return anon ? fail(401, 'UNAUTHENTICATED', '로그인이 필요해요.') : reply(H.account)
    if (/^GET \/api\/products\/\d+\/images\/\d+\/file$/.test(key)) return route.fulfill({ status: 200, contentType: 'image/png', body: PHOTO })
    if (key === 'GET /api/results') return reply({ items: results, page: 0, size: 100, totalElements: String(results.length), totalPages: results.length ? 1 : 0, hasNext: false })
    if (work) { const done = await work.route(route, reply, fail); if (done !== null) return }
    if (key === 'GET /api/work-projects') return reply({ items: [], page: 0, size: 100, totalElements: '0', totalPages: 0, hasNext: false })
    return fake.route(route)
  })
  return { context, page, errors, calls }
}

const settle = async (page, ms = 1000) => { await page.waitForLoadState('networkidle').catch(() => {}); await page.evaluate(() => document.fonts.ready); await page.waitForTimeout(ms) }
const clickText = async (page, re) => { const b = page.getByRole('button', { name: re }).first(); if (await b.count()) await b.click(); return b.count() }
const nextFooter = (page) => page.locator('footer nav button').last().click()

// 상태 ID는 fixtures-original.cjs와 같다. fake: 'complete'(기본) | 'new' | 'brand'
const W = workFake().ids // 순서: step0, step1, step2, step3, step3+초안, step3+확정
const F = (id, url, opts = {}) => ({ id, url, ...opts })
const fixtures = [
  F('a-login', '/login', { anon: true, fake: 'new' }),
  ...[1, 3, 5, 7].map((s) => F('o-welcome-' + s + 's', '/questions/welcome', { fake: 'new', wait: s * 1000 })),
  ...[0, 1, 4, 5].map((i) => F('o-about-' + i, '/questions/about?step=' + i)),
  F('o-story-0', '/questions/start?q=0'),
  F('o-story-0-summary', '/questions/start?q=0&pane=summary'),
  F('o-direction-choose', '/questions/start?view=choose'),
  F('o-direction-review', '/questions/start?view=review'),
  F('o-brand-intro-0', '/questions/brand?intro=0'),
  F('o-brand-0-choose', '/questions/brand?item=0&view=choose'),
  F('o-brand-0-review', '/questions/brand?item=0&view=review'),
  ...[0, 1, 2, 3, 4].map((i) => F('o-design-' + i + '-choose', '/questions/design?item=' + i + '&view=choose')),
  F('o-design-2-review', '/questions/design?item=2&view=review'),
  F('o-products', '/questions/products'),
  F('o-product', '/questions/products/' + pid),
  F('o-product-details-0', '/questions/products/' + pid + '/details/0'),
  F('o-photos', '/questions/products/' + pid + '/photos'),
  F('o-photo', '/questions/products/' + pid + '/photos/501'),
  F('o-photo-request', '/questions/products/' + pid + '/photos/501/request'),
  F('o-photo-review', '/questions/products/' + pid + '/photos/501/review'),
  F('o-checkpoint-about', '/questions/checkpoint/about'),
  F('o-checkpoint-design', '/questions/checkpoint/design'),
  F('o-complete', '/questions/complete'),
  F('o-loading', '/questions/start?q=4', { fake: 'story', wait: 500, act: async (page) => { for (let i = 0; i < 4 && !(await page.locator('#job-title').count()); i++) { await page.locator('nav[aria-label="이야기 이동"] button').last().click(); await page.waitForTimeout(700) } } }),
  F('m-ai-loading', '/work/projects/' + W[4], { wait: 700, act: async (page) => { await clickText(page, /초안/) } }),
  F('m-home', '/home'),
  F('m-home-empty', '/home', { emptyWork: true }),
  F('m-work', '/work'),
  F('m-work-empty', '/work', { emptyWork: true }),
  F('m-library', '/work/library'),
  F('m-new', '/work/new'),
  F('m-project-0', '/work/projects/' + W[0]),
  F('m-project-1', '/work/projects/' + W[1]),
  F('m-project-2', '/work/projects/' + W[2]),
  F('m-project-3', '/work/projects/' + W[3]),
  F('m-project-4', '/work/projects/' + W[4]),
  F('m-project-5', '/work/projects/' + W[4], { act: async (page) => { await nextFooter(page); await page.waitForTimeout(900) } }),
  F('m-project-6', '/work/projects/' + W[4], { act: async (page) => { await nextFooter(page); await page.waitForTimeout(900); await nextFooter(page); await page.waitForTimeout(900) } }),
  F('m-project-7', '/work/projects/' + W[5]),
  F('m-exports', '/work/exports', { results: true }),
  F('m-exports-empty', '/work/exports'),
  F('m-export-0', '/work/exports', { results: true, act: async (page) => { await clickText(page, /^내보내기/) } }),
  F('m-products', '/assets/products'),
  F('m-product-0', '/assets/products/' + pid),
  F('m-photo-0', '/assets/products/' + pid + '/photos/501'),
  F('m-publishing', '/work/publishing'),
  F('m-publishing-empty', '/work/publishing'),
  F('m-calendar', '/work/calendar'),
  F('m-messages', '/work/messages'),
  F('m-message-0', '/work/messages/message-1'),
  F('m-approvals', '/work/approvals'),
  F('m-approvals-empty', '/work/approvals'),
  F('m-sales', '/growth/sales'),
  F('m-sales-empty', '/growth/sales'),
  F('m-customers', '/growth/sales?tab=customer'),
  F('m-report-0', '/growth/report'),
  F('m-channels', '/settings/channels'),
  F('m-opportunities', '/growth/opportunities'),
  F('m-opportunities-empty', '/growth/opportunities'),
  F('m-opportunity-0', '/growth/opportunities/op-1'),
  F('m-documents', '/growth/documents'),
  F('m-document-new', '/growth/documents/new'),
  F('m-workshop', '/workshop'),
  F('m-workshop-empty', '/workshop'),
  F('m-brand-edit', '/brand/document?edit=1'),
  F('m-design', '/brand/design'),
  F('m-changes', '/brand/changes'),
  F('m-profile', '/account/settings/profile'),
  F('m-billing', '/settings/billing'),
  F('m-support', '/help/inquiries'),
  F('m-dlg-settings', '/workshop?panel=settings'),
  F('m-dlg-help', '/workshop?panel=help'),
  F('m-dlg-notifications', '/home', { act: async (page) => { await clickText(page, /알림/) } }),
  F('m-nav-open', '/home', { act: async (page, [w, h]) => { if (w > 700) { await page.mouse.move(12, h / 2); await page.mouse.move(14, h / 2 + 2) } } }),
]

function makeFake(kind) {
  if (kind === 'new') return names(H.newFake())
  if (kind === 'story') { const f = names(H.newFake()); H.acceptStage(f, 'ABOUT'); f.state.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '처음 칠보를 만난 날의 이야기 ' + i, summaryText: i === 4 ? '10' : '처음 칠보를 만난 날의 이야기 ' + i, version: '1' })); f.derive(); return f }
  return names(H.completeReady())
}

async function main() {
  const browser = await H.launch()
  const summary = []
  try {
    for (const size of SIZES) {
      const dir = path.join(OUT, 'react', size.join('x'))
      fs.mkdirSync(dir, { recursive: true })
      for (const f of fixtures) {
        if (filter && !filter.test(f.id)) continue
        const fake = makeFake(f.fake)
        const s = await session(browser, size, { fake, work: workFake({ empty: !!f.emptyWork }), anon: f.anon, results: f.results ? seedResults(fake) : [] })
        try {
          await s.page.mouse.move(size[0] / 2, size[1] - 5)
          await s.page.goto(BASE + f.url)
          await settle(s.page, f.act ? 900 : (f.wait ?? 1100))
          if (f.act) { await f.act(s.page, size); await settle(s.page, f.wait ?? 900) }
          const m = await s.page.evaluate(measureInPage)
          await s.page.screenshot({ path: path.join(dir, f.id + '.png'), fullPage: false })
          await s.page.screenshot({ path: path.join(dir, f.id + '.full.png'), fullPage: true })
          const writes = s.calls.filter((c) => !c.startsWith('GET '))
          fs.writeFileSync(path.join(dir, f.id + '.json'), JSON.stringify({ id: f.id, errors: s.errors, writes, ...m }, null, 1))
          summary.push({ size: size.join('x'), id: f.id, ok: true, url: m.url, errors: s.errors.length, writes })
        } catch (e) {
          summary.push({ size: size.join('x'), id: f.id, ok: false, error: String(e.message).slice(0, 200) })
          console.log('FAIL', size.join('x'), f.id, String(e.message).slice(0, 160))
        } finally { await s.context.close() }
      }
      console.log('done', size.join('x'))
    }
  } finally { await browser.close() }
  fs.writeFileSync(path.join(OUT, 'react-summary-' + (process.env.SIZES || 'all') + '.json'), JSON.stringify(summary, null, 1))
  console.log('fixtures', summary.length, 'failed', summary.filter((s) => !s.ok).length)
}
if (require.main === module) main().catch((e) => { console.error(e); process.exit(1) })
module.exports = { session, workFake, makeFake, seedResults, settle, W }
