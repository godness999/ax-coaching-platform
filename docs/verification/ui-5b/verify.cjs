// UI-5B 제작 0~7단계·상품 소개글(W1) v28 MAIN 디자인 검증(실제 Chromium + 모의 HTTP).
// 서버·DB·AI는 쓰지 않고 /api/** 를 이 파일의 fake가 API.md 계약(B13 EP-WR-03·05~10·12·13, D-WK-04, D-AI-01·02)대로 대신한다.
// 기능 계약 자체(충돌·유실·멱등·결과 판정 등)는 server-writing/verify*.cjs가 확인하고, 이 파일은 디자인·반응형·대표 동작·요청 횟수를 확인한다.
// 모의 HTTP 검증이므로 실제 서버 인증·MySQL 저장·계정 간 격리·실제 AI 호출 검증이 아니다(UI-7).
// 실행: frontend에서 `node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5198 --strictPort` 후
//   PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5198 SHOTS=<저장소 밖 폴더> node docs/verification/ui-5b/verify.cjs
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { BASE, launch, open, assert, until, sleep, mockAuth } = require('../server-products/common.cjs')
const { complete } = require('../server-entry/verify.cjs')

const SHOTS = process.env.SHOTS || path.join(os.tmpdir(), 'ui-5b-shots')
fs.mkdirSync(SHOTS, { recursive: true })
const PC = [1280, 720]
const MOBILE = [390, 844]
const SHORT = [390, 640]
const LONG = '공백없는아주긴상품이름'.repeat(12)
let passed = 0
const pass = (name) => { passed += 1; console.log('PASS ' + name) }
const terminal = s => ['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(s)
const gradient = /linear-gradient\(160deg, rgb\(28, 42, 49\) 0%, rgb\(35, 54, 62\) 55%, rgb\(48, 71, 79\) 100%\)/

// ── 모의 서버(한 Node 프로세스 안의 상태를 여러 브라우저 컨텍스트가 공유) ──
const state = complete()
const time = state.data.profile.createdAt
const productId = state.data.primaryProductId
const longProductId = '9007199254741002'
state.data.products.push({ ...state.data.products[0], productId: longProductId, name: LONG, primaryImageId: null, images: [], version: '1' })
const works = new Map()
const documents = new Map()
const byDocument = id => [...documents.values()].find(e => e.document.contentDocumentId === id)
let nextDocumentId = 7500n
let nextRevisionId = 9500n
let nextJobId = 9007199254740500n
let clock = Date.parse(time)
const now = () => new Date(clock += 1000).toISOString()
const addWork = (n, fields) => {
  const work = { workProjectId: String(9007199254745900n + BigInt(n)), version: '3', workType: 'DETAIL_PAGE', productId, productAvailable: true,
    title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
  works.set(work.workProjectId, work)
  return work
}
const revisionRow = (entry, r) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId, revisionNo: entry.revisions.length + 1,
  title: r.title, body: r.body, sourceType: r.type ?? 'MANUAL_EDIT', aiJobId: r.aiJobId ?? null, sourceChangedValue: r.sourceChanged ?? false, confirmedAt: null, createdAt: now() })
function addDocument(work, revisions = [], current = null, confirmed = null) {
  const entry = { document: { contentDocumentId: String(nextDocumentId++), productId: work.productId, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
    currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, version: String(revisions.length + (confirmed === null ? 0 : 1)), createdAt: time, updatedAt: time }, revisions: [] }
  for (const r of revisions) entry.revisions.push(revisionRow(entry, r))
  if (current !== null) entry.document.currentRevisionId = entry.revisions[current].contentRevisionId
  if (confirmed !== null) { entry.revisions[confirmed].confirmedAt = time; entry.document.confirmedRevisionId = entry.revisions[confirmed].contentRevisionId }
  documents.set(work.workProjectId, entry)
  return entry
}
const bumpDoc = entry => Object.assign(entry.document, { version: String(BigInt(entry.document.version) + 1n), updatedAt: now() })
const stateOf = d => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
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

// 모의 AI 작업: 조회(D-AI-01)마다 plan을 하나씩 소비한다. 'RUNNING' | 'SUCCEEDED' | { fail } | 'HOLD'(시험이 바꿀 때까지 그대로)
const jobs = new Map()
const keys = new Map()
let nextPlan = ['RUNNING', 'SUCCEEDED']
const bump = job => { job.version = String(BigInt(job.version) + 1n); job.updatedAt = now() }
const jobDto = (job) => { const { plan, documentId, expectedVersion, currentRevisionId, ...dto } = job; return { ...dto, pollAfterMs: terminal(job.status) ? 0 : 2000 } } // eslint-disable-line no-unused-vars
const accepted = (job, replayed) => ({ aiJobId: job.aiJobId, purpose: job.purpose, status: job.status, statusUrl: '/api/ai-jobs/' + job.aiJobId, pollAfterMs: terminal(job.status) ? 0 : 2000, replayed })
const finish = (job, status, extra = {}) => { Object.assign(job, { status, finishedAt: now(), ...extra }); bump(job) }
function succeed(job) {
  if (job.cancelRequestedAt) return finish(job, 'CANCELLED')
  const entry = byDocument(job.documentId)
  const same = entry.document.version === job.expectedVersion && entry.document.currentRevisionId === job.currentRevisionId
  const row = revisionRow(entry, { title: 'AI 초안 제목 ' + job.aiJobId.slice(-3), body: '모의 생성 본문 ' + job.aiJobId.slice(-3) + '\n두 번째 문단도 서버가 만든 글이에요.', type: 'AI_GENERATED', aiJobId: job.aiJobId })
  entry.revisions.push(row)
  if (same) { entry.document.currentRevisionId = row.contentRevisionId; bumpDoc(entry) }
  finish(job, 'SUCCEEDED', { result: { type: 'CONTENT_REVISION', resourceIds: { contentDocumentId: job.documentId, contentRevisionId: row.contentRevisionId },
    url: '/api/documents/' + job.documentId + '/revisions/' + row.contentRevisionId } })
}
function advance(job) {
  if (terminal(job.status)) return
  if (job.cancelRequestedAt && job.status === 'RUNNING') return finish(job, 'CANCELLED')
  const step = job.plan[0]
  if (step === undefined || step === 'HOLD') return
  job.plan.shift()
  if (step === 'RUNNING') { job.status = 'RUNNING'; job.startedAt = now(); bump(job); return }
  if (step === 'SUCCEEDED') return succeed(job)
  if (step.fail) return finish(job, 'FAILED', { errorCode: step.fail, errorMessage: null })
}

const log = []
const unexpected = []
const faults = { rev: null }
async function routeApi(route) {
  const req = route.request()
  const url = new URL(req.url())
  const p = url.pathname
  const method = req.method()
  log.push({ method, path: p, at: Date.now() })
  const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta: state.meta } })
  const fail = (status, code, message, fieldErrors = [], details = {}) => route.fulfill({ status, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
  if (p === '/api/onboarding') return reply(state.data)
  if (/\/images\/\d+\/file$/.test(p)) return fail(404, 'RESOURCE_NOT_FOUND', '검증용 사진 없음')
  if (p === '/api/work-projects' && method === 'GET') { const rows = [...works.values()]; return reply({ items: rows, page: 0, size: 100, totalElements: String(rows.length), totalPages: 1, hasNext: false }) }
  if (p === '/api/results' && method === 'GET') return reply({ items: [], page: 0, size: 100, totalElements: '0', totalPages: 0, hasNext: false })
  let m = p.match(/^\/api\/work-projects\/(\d+)$/)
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
  m = p.match(/^\/api\/work-projects\/(\d+)\/document$/)
  if (m && works.has(m[1])) {
    if (method === 'GET') { const e = documents.get(m[1]); return reply({ workProjectId: m[1], document: e ? detail(e) : null }) }
    if (method === 'POST') {
      if (documents.has(m[1])) return reply(detail(documents.get(m[1])))
      return reply(detail(addDocument(works.get(m[1]))), 201)
    }
  }
  m = p.match(/^\/api\/documents\/(\d+)$/)
  if (m && method === 'GET') { const e = byDocument(m[1]); return e ? reply(detail(e)) : fail(404, 'RESOURCE_NOT_FOUND', '없는 문서') }
  m = p.match(/^\/api\/documents\/(\d+)\/revisions\/(\d+)$/)
  if (m && method === 'GET') {
    const e = byDocument(m[1]); const row = e?.revisions.find(r => r.contentRevisionId === m[2])
    return row ? reply(revisionDto(e, row)) : fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
  }
  m = p.match(/^\/api\/documents\/(\d+)\/revisions$/)
  if (m && method === 'GET') {
    const e = byDocument(m[1])
    const page = Number(url.searchParams.get('page') ?? 0), size = Number(url.searchParams.get('size') ?? 20)
    let rows = [...e.revisions].sort((a, b) => b.revisionNo - a.revisionNo)
    if (url.searchParams.get('confirmedOnly') === 'true') rows = rows.filter(r => r.confirmedAt)
    const totalPages = Math.ceil(rows.length / size)
    return reply({ items: rows.slice(page * size, (page + 1) * size).map(r => revisionDto(e, r)), page, size, totalElements: String(rows.length), totalPages, hasNext: page + 1 < totalPages })
  }
  if (m && method === 'POST') {
    const body = req.postDataJSON()
    const e = byDocument(m[1])
    const fault = faults.rev
    faults.rev = null
    if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류')
    if (fault === '422') return fail(422, 'VALIDATION_FAILED', '서버가 본문을 받아들이지 않았어요. ' + '오류 안내가 길어도 화면 안에서 줄을 바꿔 보여야 해요. '.repeat(3), [{ field: 'body', code: 'INVALID', message: '본문을 확인해 주세요. ' + '긴칸오류안내'.repeat(20) }])
    if (body.expectedVersion !== e.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: e.document.version })
    const current = e.revisions.find(r => r.contentRevisionId === e.document.currentRevisionId)
    const noop = current && current.title === body.title && current.body === body.body
    if (!noop) { const row = revisionRow(e, { title: body.title, body: body.body }); e.revisions.push(row); e.document.currentRevisionId = row.contentRevisionId; bumpDoc(e) }
    const d = detail(e)
    return reply({ document: d.document, revision: d.currentRevision }, noop ? 200 : 201)
  }
  m = p.match(/^\/api\/documents\/(\d+)\/confirmation$/)
  if (m && method === 'PUT') {
    const body = req.postDataJSON()
    const e = byDocument(m[1]); const d = e.document
    const row = e.revisions.find(r => r.contentRevisionId === body.contentRevisionId)
    if (body.expectedVersion !== d.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: d.version })
    if (body.contentRevisionId !== d.currentRevisionId) return fail(409, 'CURRENT_REVISION_CHANGED', '현재 글이 아니에요.')
    if (!row.confirmedAt) row.confirmedAt = now()
    d.confirmedRevisionId = row.contentRevisionId
    bumpDoc(e)
    return reply(detail(e))
  }
  m = p.match(/^\/api\/documents\/(\d+)\/generations$/)
  if (m && method === 'POST') {
    const body = req.postDataJSON()
    const key = req.headers()['idempotency-key']
    assert.deepEqual(Object.keys(body), ['expectedVersion'])
    const e = byDocument(m[1])
    const known = keys.get(key)
    if (known) return reply(accepted(jobs.get(known), true), 202)
    if (body.expectedVersion !== e.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: e.document.version })
    const job = { aiJobId: String(nextJobId++), productId: e.document.productId, purpose: 'PRODUCT_DESCRIPTION', status: 'PENDING', simulated: true, modelName: 'depth-template-v1',
      errorCode: null, errorMessage: null, cancelRequestedAt: null, startedAt: null, finishedAt: null, inputTokens: null, outputTokens: null, result: null, sourceChanged: false,
      version: '0', createdAt: now(), updatedAt: now(), plan: [...nextPlan], documentId: e.document.contentDocumentId, expectedVersion: body.expectedVersion, currentRevisionId: e.document.currentRevisionId }
    jobs.set(job.aiJobId, job)
    keys.set(key, job.aiJobId)
    return reply(accepted(job, false), 202)
  }
  m = p.match(/^\/api\/ai-jobs\/(\d+)$/)
  if (m && method === 'GET' && jobs.has(m[1])) { const job = jobs.get(m[1]); advance(job); return reply(jobDto(job)) }
  m = p.match(/^\/api\/ai-jobs\/(\d+)\/cancellation$/)
  if (m && method === 'POST' && jobs.has(m[1])) {
    const job = jobs.get(m[1])
    if (job.status === 'PENDING') finish(job, 'CANCELLED')
    else if (job.status === 'RUNNING' && !job.cancelRequestedAt) { job.cancelRequestedAt = now(); bump(job) }
    return reply(jobDto(job))
  }
  unexpected.push(method + ' ' + p)
  return route.abort()
}

const writes = (from = 0) => log.slice(from).filter(e => e.method !== 'GET')
const kinds = (from = 0) => writes(from).map(e => e.method + ' ' + e.path.replace(/\d{3,}/g, ':id'))
const aiPosts = (from = 0) => writes(from).filter(e => /\/generations$/.test(e.path))
const reviewCalls = () => log.filter(e => /\/reviews|\/apply$|\/suggestions/.test(e.path))

async function session(browser, [w, h], extra = {}) {
  const opened = mockAuth(await open(browser, w, h, extra))
  const { page, context, issues } = opened
  page.setDefaultTimeout(9000)
  page.on('dialog', d => d.accept().catch(() => {}))
  await context.route('**/api/**', r => new URL(r.request().url()).pathname.startsWith('/api/') ? routeApi(r) : r.continue())
  return { page, context, issues }
}

// ── 화면 도우미 ──
const h1 = (page, name) => page.getByRole('heading', { level: 1, name }).waitFor()
const button = (page, name) => page.getByRole('button', { name, exact: true })
const STATUS_ROW = '[aria-label="저장 상태와 다음 동작"]' // UI-R4(EX-09): 푸터 대신 본문 슬롯 맨 아래 줄
const status = (page) => page.locator(STATUS_ROW + ' [aria-live]').innerText()
const jobDialog = (page) => page.locator('dialog[aria-labelledby="job-title"]')
const jobTitle = async (page) => (await jobDialog(page).count()) ? page.locator('#job-title').innerText() : ''
const waitJob = (page, pattern, timeout = 15000) => until(async () => pattern.test(await jobTitle(page)), 'job ' + pattern, timeout)
const openWork = async (page, work, title) => { await page.goto(BASE + '/work/projects/' + work.workProjectId); await h1(page, title); await sleep(250) }
// UI-R4: 원본 진행 선(TaskProgress). 현재 단계는 트랙의 '이름 · n / N' 글과 현재 점(data-current)이다.
const stepNow = async (page) => (await page.locator('[data-grid-part=track-label]').innerText()).match(/(\d+) \/ \d+$/)[1]
async function shot(page, name, full = true) {
  await page.evaluate(() => window.scrollTo(0, 0))
  await sleep(120)
  await page.screenshot({ path: path.join(SHOTS, name + '.png'), fullPage: full })
}

// MAIN 테마·SUITE·html/body 테마 없음
async function themeOf(page) {
  return page.evaluate(() => {
    const shell = document.querySelector('[data-grid-variant=task]')
    const s = getComputedStyle(shell)
    return { theme: shell.getAttribute('data-depth-theme'), image: s.backgroundImage, font: getComputedStyle(document.querySelector('main#main-content h1')).fontFamily,
      root: document.documentElement.getAttribute('data-depth-theme') + '|' + document.body.getAttribute('data-depth-theme'), suite: document.fonts.check('16px SUITE') }
  })
}
const noHorizontalScroll = (page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)
const overflowing = (page) => page.evaluate(() => {
  const w = document.documentElement.clientWidth
  return [...document.querySelectorAll('main *, footer *, dialog[open] *')].filter((el) => {
    const r = el.getBoundingClientRect(), s = getComputedStyle(el)
    if (!r.width || s.visibility === 'hidden' || el.closest('.sr-only, details:not([open]) > div')) return false
    return r.right > w + 1 || r.left < -1
  }).slice(0, 5).map((el) => el.tagName + '.' + String(el.className).slice(0, 40) + ' ' + Math.round(el.getBoundingClientRect().right))
})
// UI-R4: 그리드 슬롯(진행·제목·설명·내비게이션·본문)이 서로 겹치지 않고, 저장 상태·주 동작 줄이 화면 안에서 본문 스크롤 칸 아래에 있는지
const layoutClear = (page) => page.evaluate(() => {
  window.scrollTo(0, document.documentElement.scrollHeight) // 캔버스 위의 서버 안내 띠(EX-01, 미승인이라 그대로) 높이만큼 문서가 길다
  const rect = (el) => el && el.getBoundingClientRect()
  const slots = ['progress', 'title', 'description', 'navigation', 'content'].map((role) => [role, rect(document.querySelector('[data-grid-slot="' + role + '"]'))]).filter(([, r]) => r)
  const overlaps = []
  for (let i = 0; i < slots.length; i += 1) for (let j = i + 1; j < slots.length; j += 1) {
    const [an, a] = slots[i], [bn, b] = slots[j]
    // 설명과 내비게이션은 원본에서 같은 5행을 위아래로 나눠 쓴다(설명 위·내비 아래)
    const sameRow = (an === 'description' && bn === 'navigation')
    const x = a.left < b.right - 1 && b.left < a.right - 1, y = a.top < b.bottom - 1 && b.top < a.bottom - 1
    if (x && y && !sameRow) overlaps.push(an + '×' + bn)
    if (x && y && sameRow) { const d = document.querySelector('[data-grid-slot="description"]'); const dh = [...d.childNodes].length ? d.scrollHeight : 0; if (a.top + dh > b.top + 1) overlaps.push('설명×내비 ' + Math.round(a.top + dh) + '>' + Math.round(b.top)) }
  }
  const row = document.querySelector('[aria-label="저장 상태와 다음 동작"]')
  const scroller = row ? row.previousElementSibling : null
  const r = rect(row)
  const content = rect(document.querySelector('[data-grid-slot="content"]'))
  const nav = rect(document.querySelector('[data-grid-slot="navigation"]'))
  return { overlaps, vh: innerHeight, rowBottom: r ? Math.round(r.bottom) : null, rowInContent: !r || (r.bottom <= content.bottom + 1 && r.top >= content.top - 1),
    scrollerAboveRow: !r || !scroller || scroller.getBoundingClientRect().bottom <= r.top + 1, navBottom: Math.round(nav.bottom), contentTop: Math.round(content.top) }
})
// 보이는 글자의 WCAG 대비(UI-4A~5A와 같은 방식: 그라데이션은 3지점, 반투명 표면은 겹쳐 계산)
const contrast = (page, scope) => page.evaluate((scopeSelector) => {
  const STOPS = [[28, 42, 49], [35, 54, 62], [48, 71, 79]]
  const num = (c) => { const m = c.match(/-?\d*\.?\d+(?:e-?\d+)?/g)?.map(Number) || []; return c.startsWith('color(') ? [m[0] * 255, m[1] * 255, m[2] * 255, m.length > 3 ? m[3] : 1] : [m[0], m[1], m[2], m.length > 3 ? m[3] : 1] }
  const lum = ([r, g, b]) => { const f = (v) => { v /= 255; return v <= .03928 ? v / 12.92 : ((v + .055) / 1.055) ** 2.4 }; return .2126 * f(r) + .7152 * f(g) + .0722 * f(b) }
  const over = (top, bottom) => { const a = top[3]; return [top[0] * a + bottom[0] * (1 - a), top[1] * a + bottom[1] * (1 - a), top[2] * a + bottom[2] * (1 - a), 1] }
  function layers(el) {
    const list = []
    for (let n = el; n; n = n.parentElement) {
      const s = getComputedStyle(n)
      if (s.backgroundImage.includes('url(')) return null
      if (s.backgroundImage.includes('gradient')) { list.push('G'); break }
      const c = num(s.backgroundColor)
      if (c[3] > 0) { list.push(c); if (c[3] >= 1) break }
    }
    return list
  }
  const fails = []
  let checked = 0
  for (const el of document.querySelectorAll(scopeSelector + ' *')) {
    if (![...el.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim())) continue
    if (el.closest('[inert],[aria-hidden="true"],.sr-only') || el.matches(':disabled') || el.closest('[disabled]')) continue
    const s = getComputedStyle(el)
    if (s.visibility === 'hidden' || s.display === 'none' || !el.getClientRects().length) continue
    const l = layers(el)
    if (!l) continue
    let opacity = 1
    for (let n = el; n; n = n.parentElement) opacity *= Number(getComputedStyle(n).opacity)
    if (opacity === 0) continue // 마우스·초점이 올라올 때만 보이는 진행 번호(UI-R4 원본 진행 선)
    const fg = num(s.color); fg[3] *= opacity
    const bases = l.includes('G') ? STOPS : (!l.length || l[l.length - 1][3] < 1 ? [[255, 255, 255]] : [null])
    const ratios = bases.map((base) => {
      let color = base ? [...base, 1] : null
      for (let i = l.length - 1; i >= 0; i -= 1) { if (l[i] === 'G') continue; color = color ? over(l[i], color) : l[i] }
      const a = lum(over(fg, color)), b = lum(color)
      return (Math.max(a, b) + .05) / (Math.min(a, b) + .05)
    })
    checked += 1
    const size = parseFloat(s.fontSize), large = size >= 24 || (size >= 18.66 && Number(s.fontWeight) >= 700)
    const min = Math.min(...ratios)
    if (min < (large ? 3 : 4.5)) fails.push({ text: el.textContent.trim().slice(0, 30), ratio: Math.round(min * 100) / 100, size })
  }
  return { checked, fails }
}, scope)

async function design(page, label, { dialog = false } = {}) {
  const t = await themeOf(page)
  assert.equal(t.theme, 'main', label + ' MAIN 테마')
  assert.match(t.image, gradient, label + ' MAIN 그라데이션')
  assert.match(t.font, /SUITE/i, label + ' SUITE')
  assert.ok(t.suite, label + ' SUITE 로드')
  assert.equal(t.root, 'null|null', label + ' html/body 테마 없음')
  assert.ok(await noHorizontalScroll(page), label + ' 가로 스크롤 없음')
  assert.deepEqual(await overflowing(page), [], label + ' 화면 밖으로 나간 요소 없음')
  for (const scope of dialog ? ['dialog[open]'] : ['main#main-content']) {
    const c = await contrast(page, scope)
    assert.ok(c.checked > 0, label + ' 대비 검사 대상')
    assert.deepEqual(c.fails, [], label + ' ' + scope + ' 글자 대비 AA')
  }
  if (!dialog) {
    const f = await layoutClear(page)
    assert.deepEqual(f.overlaps, [], label + ' 슬롯이 서로 겹치지 않음 ' + JSON.stringify(f))
    assert.ok(f.rowInContent && f.scrollerAboveRow, label + ' 저장 상태·주 동작 줄이 본문 슬롯 맨 아래에 있고 스크롤 칸을 가리지 않음 ' + JSON.stringify(f))
    assert.ok(f.rowBottom === null || f.rowBottom <= f.vh + 1, label + ' 저장 상태·주 동작 줄이 화면 안 ' + JSON.stringify(f))
  }
}

async function main() {
  const browser = await launch()
  const errors = []
  try {
    // ── 작업 준비 ──
    const workA = addWork(1, { step: 0, productId: null, title: '겨울 선물 소개 작업', context: null, concept: null })
    const workB = addWork(2, { title: '검토 반영본이 있는 소개글 작업' })
    const docB = addDocument(workB, [
      { title: '직접 쓴 첫 제목', body: '직접 쓴 첫 본문이에요.\n두 번째 줄.' },
      { title: 'AI 초안 제목', body: 'AI가 만든 초안 본문이에요.', type: 'AI_GENERATED', aiJobId: '9007199254740400' },
      { title: '검토 제안을 반영한 제목', body: '검토 제안을 반영한 본문이에요.\n바뀐 문장의 사실은 직접 확인해야 해요.', type: 'REVIEW_APPLIED' },
    ], 2, 0)
    const workC = addWork(3, { workType: 'SNS_IMAGE', title: 'SNS 한 장 작업' })
    const workD = addWork(4, { step: 0, productId: null, title: '모바일 확인용 작업', context: null, concept: null })

    // ═══ 1. PC: 0~3단계 이동·저장·차단, 3→4 문서 준비 ═══
    const { page, issues } = await session(browser, PC)
    page.on('pageerror', e => errors.push(e.message))
    const startA = log.length
    await openWork(page, workA, '어떤 상품을 소개할까요?')
    assert.equal(await stepNow(page), '1')
    const dots = await page.locator('[data-grid-part=stage]').evaluateAll(s => s.map(n => n.hasAttribute('data-current')))
    assert.deepEqual(dots, [true, false, false, false, false, false, false, false], '진행 점 8개 · 현재 단계만 표시(지나온 단계 완료 표시 없음)')
    assert.match(await page.locator('[data-grid-part=track-label]').innerText(), /1 \/ 8$/)
    const center = await page.locator('main#main-content h1').evaluate(el => getComputedStyle(el).textAlign)
    assert.equal(center, 'center', '원본처럼 제목 가운데')
    const col = await page.evaluate(() => { const r = document.querySelector('main#main-content h1').getBoundingClientRect(); return { l: Math.round(r.left), w: Math.round(r.width), vw: innerWidth } })
    assert.ok(col.w > 600 && col.w < 720 && Math.abs(col.l - (col.vw - col.w - col.l)) < 4, '1280에서 가운데 8열 ' + JSON.stringify(col))
    assert.ok(await page.getByRole('button', { name: new RegExp(LONG.slice(0, 20)) }).isVisible(), '긴 상품 이름 줄바꿈 표시')
    await design(page, '0단계 PC')
    await shot(page, 'step0-pc')
    assert.deepEqual(writes(startA), [], '화면 진입만으로 쓰기 없음')
    // 기존 차단: 상품을 고르지 않고 다음 → 단계 오류(저장 요청 없음)
    await button(page, '다음으로').click()
    await page.locator('#work-step-error').waitFor()
    assert.deepEqual(writes(startA), [], '고르지 않은 다음은 저장하지 않음')
    await page.getByRole('group', { name: '소개할 상품 선택' }).getByRole('button').first().click()
    assert.equal(await page.getByRole('group', { name: '소개할 상품 선택' }).getByRole('button').first().getAttribute('aria-pressed'), 'true')
    await button(page, '다음으로').click()
    await h1(page, '이 작업을 뭐라고 부를까요?')
    assert.equal(await stepNow(page), '2')
    await design(page, '1단계 PC')
    await shot(page, 'step1-pc')
    await page.getByLabel('작업 이름', { exact: true }).fill('겨울 선물 소개 작업 · 칠보 팔찌')
    await button(page, '다음으로').click()
    await h1(page, '누구에게, 어떤 점을 전하고 싶나요?')
    await page.getByLabel('전하고 싶은 이야기', { exact: true }).fill('작은 선물을 찾는 분께 직접 구운 칠보의 색을 소개하고 싶어요.')
    await sleep(350) // 입력 칸 배경·글자 전환(.15s)이 끝난 뒤 잰다
    await design(page, '2단계 PC')
    await shot(page, 'step2-pc')
    await button(page, '구성 정하기').click()
    await h1(page, '이야기를 어떤 순서로 풀어볼까요?')
    const suggest = button(page, '구성 제안 받기')
    assert.ok(await suggest.isDisabled(), 'AI 구성 제안은 기존처럼 비활성')
    assert.match(await page.locator('#work-suggest-note').innerText(), /아직 연결하지 않았어요/)
    await page.getByLabel('구성 방향', { exact: true }).fill('소재의 특징 → 만드는 과정 → 선물로 쓰는 장면')
    await sleep(350) // 입력 칸 배경·글자 전환(.15s)이 끝난 뒤 잰다
    await design(page, '3단계 PC')
    await shot(page, 'step3-pc')
    const patches = kinds(startA)
    assert.deepEqual(patches, ['PATCH /api/work-projects/:id', 'PATCH /api/work-projects/:id', 'PATCH /api/work-projects/:id'], '0→1·1→2·2→3 저장 3건: ' + patches)
    assert.equal(workA.step, 3)
    // 새로고침 뒤 저장 데이터·단계 복원(3단계 입력은 이 탭 임시 보관에서 다시 채움)
    await page.reload()
    await h1(page, '이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(await page.getByLabel('구성 방향', { exact: true }).inputValue(), '소재의 특징 → 만드는 과정 → 선물로 쓰는 장면', '미저장 입력 복구')
    assert.match(await page.locator('main').innerText(), /임시 보관한 미저장 입력/)
    const before4 = log.length
    await button(page, '본문 작성하기').dblclick()
    await h1(page, '본문을 작성해 볼까요?')
    assert.deepEqual(kinds(before4), ['PATCH /api/work-projects/:id', 'POST /api/work-projects/:id/document'], '3→4: 준비 정보 저장 + 문서 준비 각 1건(연속 클릭 1회): ' + kinds(before4))
    assert.equal(workA.step, 3, '서버 작업 step은 3 그대로')
    pass('0~3단계: MAIN·SUITE·8열·진행 점(현재만)·대비·슬롯 배치, 상품 미선택 차단, 단계 저장 PATCH 3건, 새로고침 복구, 3→4 PATCH+문서 준비(연속 클릭 1회), 구성 제안 비활성 유지')

    // ═══ 2. 4단계 편집·저장·실패·새로고침 ═══
    assert.equal(await stepNow(page), '5')
    await design(page, '4단계 PC(빈 문서)')
    await shot(page, 'step4-empty-pc')
    const title = page.getByLabel('소개글 제목', { exact: true })
    const body = page.getByLabel('본문', { exact: true })
    assert.equal(await title.inputValue(), '겨울 선물 소개 작업 · 칠보 팔찌', '제목은 작업 이름으로 채움')
    await body.click()
    await sleep(350) // 배경·글자 전환(.15s)이 끝난 뒤 잰다
    const focused = await body.evaluate(el => { const s = getComputedStyle(el); return { bg: s.backgroundColor, color: s.color, active: document.activeElement === el } })
    assert.deepEqual(focused, { bg: 'rgb(255, 255, 255)', color: 'rgb(23, 53, 65)', active: true }, '편집 칸 초점: 흰 바탕·어두운 글자(가독성)')
    await body.fill('직접 구운 칠보의 색을 담은 팔찌예요.\n작은 선물로 좋아요.')
    assert.match(await status(page), /저장하지 않은 본문 변경이 있어요/)
    const beforeSave = log.length
    await button(page, '지금 저장하기').click()
    await until(async () => /저장했어요/.test(await status(page)), 'saved')
    assert.deepEqual(kinds(beforeSave), ['POST /api/documents/:id/revisions'], '본문 저장 1건(작업 PATCH 없음)')
    await page.reload()
    await h1(page, '본문을 작성해 볼까요?')
    assert.equal(await body.inputValue(), '직접 구운 칠보의 색을 담은 팔찌예요.\n작은 선물로 좋아요.', '새로고침 뒤 서버 본문 복원')
    assert.match(await page.locator('main').innerText(), /현재 글\s*v1 · 직접 작성/)
    // 저장 실패: 완료처럼 보이지 않음
    await body.fill('직접 구운 칠보의 색을 담은 팔찌예요.\n작은 선물로 좋아요.\n실패할 저장.')
    faults.rev = '500'
    await button(page, '지금 저장하기').click()
    await until(async () => /본문을 저장하지 못했어요/.test(await status(page)), 'save failed status')
    assert.ok(!/저장했어요/.test(await status(page)), '실패를 저장 완료로 표시하지 않음')
    await page.locator('[role=alert]').filter({ hasText: '이번 본문은 저장되지 않았어요' }).waitFor()
    await design(page, '4단계 저장 실패(500 → 확인) PC')
    await shot(page, 'step4-save-failed-pc')
    faults.rev = '422'
    await button(page, '지금 저장하기').click()
    await page.locator('[role=alert]').filter({ hasText: '서버가 본문을 받아들이지 않았어요' }).waitFor()
    assert.equal(await body.getAttribute('aria-invalid'), 'true', '칸 오류 표시')
    assert.match(await page.locator('#work-document-body-error').innerText(), /본문을 확인해 주세요/)
    await design(page, '4단계 저장 거절(긴 오류) PC')
    await shot(page, 'step4-save-rejected-long-pc')
    await button(page, '지금 저장하기').click()
    await until(async () => /저장했어요/.test(await status(page)), 'retry saved')
    pass('4단계: 편집 칸 MAIN(초점 흰 바탕), 직접 저장 1건·새로고침 복원, 저장 실패(500 → 서버 확인 ‘저장되지 않음’)·거절(422 긴 오류·칸 오류) 상태, 완료로 표시하지 않음, 재시도 저장')

    // ═══ 3. AI 초안: 접수·대기·실행·성공·실패·미저장 보호·중단 ═══
    const beforeAi = log.length
    nextPlan = ['HOLD']
    await button(page, '초안 다시 제안 받기').dblclick()
    await waitJob(page, /초안 요청을 접수했어요/).catch(async (err) => { await shot(page, 'FAIL-ai-open'); console.log('DEBUG', JSON.stringify(log.slice(beforeAi).map(e => e.method + ' ' + e.path + ' ' + (e.status || '')))); throw err })
    assert.equal(aiPosts(beforeAi).length, 1, '연속 클릭에도 초안 요청 1건')
    const job1 = [...jobs.values()].at(-1)
    const loader = await jobDialog(page).evaluate(el => { const r = el.getBoundingClientRect(); return { w: Math.round(r.width), h: Math.round(r.height), bg: getComputedStyle(el).backgroundImage } })
    assert.ok(loader.w >= 1270 && loader.h >= 710 && gradient.test(loader.bg), 'AI 진행은 MAIN 전체 화면 처리 화면 ' + JSON.stringify(loader))
    assert.ok(!(await jobDialog(page).innerText()).match(/\d+\s*%|남은 시간|초 남음/), '가짜 진행률·남은 시간 없음')
    const stages = await jobDialog(page).locator('ol li').evaluateAll(l => l.map(n => n.dataset.state))
    assert.deepEqual(stages, ['active', 'waiting', 'waiting'], '대기(PENDING): 접수 단계만 진행 중')
    await design(page, 'AI 대기', { dialog: true })
    await shot(page, 'ai-pending-pc', false)
    job1.plan = ['RUNNING', 'HOLD']
    await waitJob(page, /초안을 만들고 있어요/)
    assert.deepEqual(await jobDialog(page).locator('ol li').evaluateAll(l => l.map(n => n.dataset.state)), ['done', 'active', 'waiting'], '실행(RUNNING) 단계 표시')
    await shot(page, 'ai-running-pc', false)
    job1.plan = ['SUCCEEDED']
    await waitJob(page, /초안을 만들었어요/)
    await design(page, 'AI 성공', { dialog: true })
    await shot(page, 'ai-succeeded-pc', false)
    await jobDialog(page).getByRole('button', { name: '확인', exact: true }).click()
    await until(async () => (await body.inputValue()).startsWith('모의 생성 본문'), 'editor filled')
    assert.match(await page.locator('main').innerText(), /AI 초안이에요/, 'AI 초안 사실 확인 안내')
    await design(page, 'AI 결과 반영 PC')
    await shot(page, 'ai-result-pc')
    // 실패
    nextPlan = [{ fail: 'PROVIDER_UNAVAILABLE' }]
    await button(page, '초안 다시 제안 받기').click()
    await waitJob(page, /초안을 만들지 못했어요/)
    assert.equal(await jobDialog(page).getAttribute('data-state'), 'error')
    assert.match(await jobDialog(page).innerText(), /생성 서비스를 쓸 수 없어/)
    await design(page, 'AI 실패', { dialog: true })
    await shot(page, 'ai-failed-pc', false)
    await jobDialog(page).getByRole('button', { name: '닫기', exact: true }).click()
    await until(async () => (await jobDialog(page).count()) === 0, 'closed')
    // 미저장 입력 보호: 저장하지 않고 받기 → 새 초안이 편집 칸, 고친 입력은 이전 본문으로
    await body.fill('고치던 입력이에요. 저장하지 않았어요.')
    nextPlan = ['SUCCEEDED']
    const beforePrompt = log.length
    await button(page, '초안 다시 제안 받기').click()
    const prompt = page.locator('dialog[open]').filter({ hasText: '초안을 받기 전에 확인해 주세요' })
    await prompt.waitFor()
    await design(page, '초안 전 확인', { dialog: true })
    await shot(page, 'ai-unsaved-prompt-pc', false)
    await prompt.getByRole('button', { name: '저장하지 않고 초안 받기', exact: true }).click()
    await waitJob(page, /초안을 만들었어요/)
    await jobDialog(page).getByRole('button', { name: '확인', exact: true }).click()
    await until(async () => (await body.inputValue()).startsWith('모의 생성 본문'), 'editor filled 2')
    assert.match(await page.locator('main').innerText(), /이전 본문/, '고친 입력은 이전 본문으로 보존')
    assert.match(await page.locator('main').innerText(), /고치던 입력이에요/)
    assert.deepEqual(kinds(beforePrompt).filter(k => /revisions/.test(k)), [], '저장하지 않고 받기: 본문 저장 요청 없음')
    await shot(page, 'ai-kept-previous-pc')
    // 중단: 대기 중 결과 적용 중단 → CANCELLED
    nextPlan = ['HOLD']
    await button(page, '초안 다시 제안 받기').click()
    const maybePrompt = page.locator('dialog[open]').filter({ hasText: '초안을 받기 전에 확인해 주세요' })
    if (await maybePrompt.count()) await maybePrompt.getByRole('button', { name: '저장하지 않고 초안 받기', exact: true }).click()
    await waitJob(page, /초안 요청을 접수했어요/)
    await page.emulateMedia({ reducedMotion: 'reduce' })
    const anim = await jobDialog(page).locator('polygon').first().evaluate(el => getComputedStyle(el).animationName)
    assert.equal(anim, 'none', '모션 감소: 회전 장식 멈춤')
    await page.emulateMedia({ reducedMotion: 'no-preference' })
    const beforeCancel = log.length
    await jobDialog(page).getByRole('button', { name: '결과 적용 중단', exact: true }).click()
    await waitJob(page, /결과 적용을 중단했어요/)
    assert.deepEqual(kinds(beforeCancel).filter(k => k.startsWith('POST')), ['POST /api/ai-jobs/:id/cancellation'], '중단 요청 1건')
    await shot(page, 'ai-cancelled-pc', false)
    await jobDialog(page).getByRole('button', { name: '닫기', exact: true }).click()
    assert.equal(aiPosts(beforeAi).length, 4, '사용자 조작 AI 초안 요청 4건(성공·실패·미저장 보호·중단)')
    pass('AI 초안: MAIN 전체 화면 처리(가짜 진행률 없음, 대기·실행 단계 = 서버 상태), 성공 반영·사실 확인 안내, 실패·닫기, 미저장 입력 보호(이전 본문·저장 0건), 중단 CANCELLED, 연속 클릭 1건, 모션 감소')

    // ═══ 4. 버전 기록·REVIEW_APPLIED·5~7단계 ═══
    const beforeB = log.length
    await openWork(page, workB, '본문을 작성해 볼까요?')
    assert.match(await page.locator('main').innerText(), /현재 글\s*v3 · 검토 제안 반영/, 'REVIEW_APPLIED 출처 표시')
    assert.ok(await page.locator('[data-source-note="REVIEW_APPLIED"]').isVisible(), '검토 반영 사실 확인 안내')
    await page.getByRole('button', { name: '버전 기록 보기', exact: true }).click()
    await page.locator('ol li').nth(2).waitFor()
    const rows = await page.locator('section[aria-label="버전 기록"] ol > li').evaluateAll(l => l.map(n => n.innerText.replace(/\s+/g, ' ')))
    assert.match(rows[0], /^v3 .*검토 제안 반영.*현재 글/)
    assert.match(rows[1], /^v2 .*AI 초안\(사실 확인 전\)/)
    assert.match(rows[2], /^v1 .*직접 작성·수정.*최신 확정본/)
    await design(page, '버전 기록 PC')
    await page.locator('section[aria-label="버전 기록"]').scrollIntoViewIfNeeded()
    await page.screenshot({ path: path.join(SHOTS, 'history-pc.png'), fullPage: true })
    await page.getByRole('button', { name: 'v3 내용 보기', exact: true }).click()
    const versionDialog = page.locator('dialog[open]').filter({ hasText: '저장된 버전 보기' })
    await versionDialog.locator('[data-source-note="REVIEW_APPLIED"]').waitFor()
    assert.equal(await versionDialog.getByRole('button', { name: /이 초안 쓰기/ }).count(), 0, 'REVIEW_APPLIED는 읽기 전용(고르기 없음)')
    assert.match(await versionDialog.innerText(), /v3 · 검토 제안 반영/)
    await design(page, 'REVIEW_APPLIED 상세', { dialog: true })
    await shot(page, 'review-applied-detail-pc', false)
    await versionDialog.getByRole('button', { name: '닫기', exact: true }).last().click()
    assert.deepEqual(writes(beforeB), [], '열기·버전 기록·버전 보기만으로 쓰기 없음')
    const beforeReview = log.length
    await button(page, '내용 확인하기').click()
    await h1(page, '내용이 실제 상품과 맞나요?')
    assert.deepEqual(writes(beforeReview), [], '바뀐 것 없는 4→5는 쓰기 없음')
    assert.equal(await stepNow(page), '6')
    await design(page, '5단계 PC')
    await shot(page, 'step5-pc')
    await button(page, '이 버전으로 확정하기').click()
    await h1(page, '어떻게 활용할까요?')
    assert.deepEqual(kinds(beforeReview), ['PUT /api/documents/:id/confirmation'], '확정 1건')
    assert.equal(docB.document.confirmedRevisionId, docB.document.currentRevisionId, '검토 반영본을 사용자가 확정')
    assert.match(await status(page), /확정했어요/)
    await design(page, '6단계 PC')
    await shot(page, 'step6-pc')
    await page.getByRole('group', { name: '확정한 소개글 활용 방법' }).getByRole('button', { name: /파일로 받기/ }).click()
    await button(page, '계속하기').click()
    await h1(page, '작업을 저장했어요.')
    const exportDialog = page.locator('dialog[open]')
    await exportDialog.waitFor()
    await sleep(400)
    await shot(page, 'step7-export-dialog-pc', false)
    // 내보내기 기능 보존: 확정본 대상 → 다음으로 → 파일 받기가 브라우저 파일을 만든다(쓰기 요청 없음)
    const beforeFile = log.length
    await exportDialog.getByRole('button', { name: '다음으로', exact: true }).click()
    const [file] = await Promise.all([page.waitForEvent('download'), exportDialog.getByRole('button', { name: '파일 받기', exact: true }).click()])
    assert.match(file.suggestedFilename(), /\.(zip|txt|html|pdf|svg|png)$/i, '확정본 파일 생성: ' + file.suggestedFilename())
    assert.deepEqual(writes(beforeFile), [], '내보내기는 서버에 쓰지 않음')
    await page.keyboard.press('Escape')
    await until(async () => (await page.locator('dialog[open]').count()) === 0, 'export closed')
    await page.locator('summary').filter({ hasText: '다시 수정하거나 활용하기' }).click()
    assert.ok(await button(page, '파일 내보내기').isEnabled(), '7단계 내보내기 진입 가능')
    assert.ok(await button(page, '채널에 활용하기').isDisabled(), '채널 활용은 비활성 유지')
    await design(page, '7단계 PC')
    await shot(page, 'step7-pc')
    pass('버전 기록(REVIEW_APPLIED·AI·직접 출처, 현재 글·확정본 꼬리표), REVIEW_APPLIED 상세 읽기 전용·사실 확인 안내, 5단계 확인(쓰기 0)·확정 PUT 1건·6단계 활용·7단계 완료와 내보내기 창 진입')

    // ═══ 5. 기존 차단·키보드·나가기 ═══
    await openWork(page, workC, '이야기를 어떤 순서로 풀어볼까요?')
    assert.ok(await button(page, '본문 작성하기').isDisabled(), '상품 소개 페이지가 아닌 유형은 본문 단계 차단')
    assert.match(await page.locator('#work-next-note').innerText(), /상품 소개 페이지/)
    await openWork(page, workA, '본문을 작성해 볼까요?')
    await page.locator('main#main-content h1').focus()
    let reached = null
    for (let i = 0; i < 40 && !reached; i += 1) {
      await page.keyboard.press('Tab')
      reached = await page.evaluate(() => document.activeElement?.closest('[aria-label="저장 상태와 다음 동작"]') && document.activeElement.textContent.includes('내용 확인하기') ? getComputedStyle(document.activeElement).outlineStyle : null)
    }
    assert.equal(reached, 'solid', 'Tab으로 다음 버튼까지 닿고 초점 윤곽 표시')
    const beforeExit = log.length
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    await page.waitForURL(BASE + '/work')
    assert.deepEqual(writes(beforeExit), [], '바뀐 것 없는 나가기는 쓰기 없음')
    await openWork(page, workA, '본문을 작성해 볼까요?')
    await body.fill('나가기 전에 고친 본문')
    await page.getByRole('link', { name: '나중에 이어하기' }).click()
    const leave = page.locator('dialog[open]').filter({ hasText: '저장하지 않은 변경이 있어요' })
    await leave.waitFor()
    await design(page, '나가기 확인', { dialog: true })
    await shot(page, 'leave-dialog-pc', false)
    await leave.getByRole('button', { name: '저장하지 않고 나가기', exact: true }).click()
    await page.waitForURL(BASE + '/work')
    await openWork(page, workA, '본문을 작성해 볼까요?')
    assert.ok((await body.inputValue()).startsWith('모의 생성 본문'), '작업 재개: 서버의 현재 글과 4단계로 복원')
    pass('기존 차단(다른 유형 본문 단계), Tab 이동·초점 윤곽, 나중에 이어하기(쓰기 0)·이탈 확인·재개 시 단계·데이터 복원')
    assert.deepEqual(issues.filter(i => !/Failed to load resource/.test(i)), [], 'PC 콘솔 오류 없음')

    // ═══ 6. 모바일·낮은 화면 ═══
    for (const [size, name] of [[MOBILE, 'mobile'], [SHORT, 'short']]) {
      const s = await session(browser, size)
      s.page.on('pageerror', e => errors.push(e.message))
      const start = log.length
      await openWork(s.page, workD, '어떤 상품을 소개할까요?')
      await design(s.page, '0단계 ' + name)
      await shot(s.page, 'step0-' + name)
      await openWork(s.page, workA, '본문을 작성해 볼까요?')
      await design(s.page, '4단계 ' + name)
      const box = await s.page.getByLabel('본문', { exact: true }).boundingBox()
      await shot(s.page, 'step4-' + name)
      assert.ok(box.width >= size[0] - 70, name + ' 편집 칸 폭 ' + box.width) // 16px 여백 + 편집 카드 안쪽 여백
      await s.page.getByRole('button', { name: '버전 기록 보기', exact: true }).click()
      await s.page.locator('section[aria-label="버전 기록"] ol > li').first().waitFor()
      await design(s.page, '버전 기록 ' + name)
      await openWork(s.page, workB, '작업을 저장했어요.')
      await design(s.page, '7단계 ' + name)
      await shot(s.page, 'step7-' + name)
      assert.deepEqual(writes(start), [], name + ' 진입·탐색만으로 쓰기 없음')
      await s.page.context().close()
    }
    pass('390×844·390×640: 0·4·7단계와 버전 기록 MAIN, 가로 스크롤·잘림 없음, 슬롯 비겹침·저장 상태·주 동작 줄 화면 안, 대비 AA, 탐색 쓰기 0')

    // ═══ 7. 요청 집계 ═══
    const all = kinds(0)
    const count = (re) => all.filter(k => re.test(k)).length
    const summary = { workPatch: count(/^PATCH \/api\/work-projects/), documentPrepare: count(/document$/), revisionSave: count(/revisions$/), aiGeneration: count(/generations$/),
      aiCancel: count(/cancellation$/), confirm: count(/confirmation$/), select: count(/current-revision$/), review: reviewCalls().length }
    console.log('REQUESTS ' + JSON.stringify(summary))
    assert.deepEqual(summary, { workPatch: 4, documentPrepare: 1, revisionSave: 4, aiGeneration: 4, aiCancel: 1, confirm: 1, select: 0, review: 0 })
    assert.deepEqual(unexpected, [], '정의되지 않은 요청 없음')
    assert.deepEqual(errors, [], '페이지 오류 없음')
    pass('요청 집계: 작업 저장 4·문서 준비 1·본문 저장 4(실패 500·422 각 1 포함)·AI 초안 4·중단 1·확정 1·고르기 0·검토 API 0, 정의되지 않은 요청·페이지 오류 없음(실제 외부 AI 호출 없음: 모의 HTTP)')
    console.log(passed + ' PASS · SHOTS ' + SHOTS)
  } finally {
    await browser.close()
  }
}

main().catch((err) => { console.error(err); process.exit(1) })
