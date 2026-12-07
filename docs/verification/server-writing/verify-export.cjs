// W1-4-4 상품 소개글 6단계 활용·7단계 완료·서버 확정본 내보내기(ExportDialog·exportService 재사용)를 모의 HTTP로 확인한다(실제 서버·AI 호출 없음).
// 모의 서버의 EP-WR-03·06·07·08·10·13과 D-WK-01·03·04는 verify-confirm.cjs와 같은 판정 순서를 따른다(AI 작업은 이 검증에서 부르지 않는다).
// 내보낸 파일은 Playwright 임시 다운로드 경로에서 실제 바이트를 읽어 서버 확정본과 비교한다. 화면 비교 스크린샷은 OS 임시 폴더(OUT_EXPORT로 바꿀 수 있음)에 남긴다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify-export.cjs
const fs = require('node:fs/promises')
const os = require('node:os')
const path = require('node:path')
const { BASE, launch, open, assert, until } = require('../server-products/common.cjs')
const { mockAuth, accountStoragePrefix } = require('../server-products/common.cjs') // UI-5B: 인증 병합 뒤 모의 계정·저장소 접두어
const { ORIGINAL } = require('../management-layout/lib.cjs')
const { complete } = require('../server-entry/verify.cjs')

const OUT = process.env.OUT_EXPORT || path.join(os.tmpdir(), 'ax-verify-export')

// exportService.makeZip이 만드는 UTF-8 STORE 항목(server-work/exports.cjs와 같음)
function unzip(bytes) {
  const files = new Map()
  let offset = 0
  while (bytes.readUInt32LE(offset) === 0x04034b50) {
    assert.equal(bytes.readUInt16LE(offset + 8), 0)
    const size = bytes.readUInt32LE(offset + 18)
    const start = offset + 30
    const end = start + bytes.readUInt16LE(offset + 26)
    const data = end + bytes.readUInt16LE(offset + 28)
    files.set(bytes.toString('utf8', start, end), bytes.subarray(data, data + size))
    offset = data + size
  }
  return files
}

async function main() {
  await fs.mkdir(OUT, { recursive: true })
  const browser = await launch()
  try {
    const { page, context } = mockAuth(await open(browser))
    page.setDefaultTimeout(10000)
    await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: BASE })
    const state = complete()
    const time = state.data.profile.createdAt
    const productId = state.data.primaryProductId

    // ── 모의 서버 상태 ──
    const works = new Map()
    const documents = new Map()
    const byDocument = id => [...documents.values()].find(e => e.document.contentDocumentId === id)
    let nextDocumentId = 8700n
    let nextRevisionId = 29500n
    let clock = Date.parse(time)
    const now = () => new Date(clock += 61000).toISOString()
    const addWork = (n, fields) => {
      const work = { workProjectId: String(9007199254743900n + BigInt(n)), version: '3', workType: 'DETAIL_PAGE', productId, productAvailable: true,
        title: '작업 ' + n, context: '전하고 싶은 이야기 ' + n, concept: '구성 방향 ' + n, step: 3, status: 'DRAFT', createdAt: time, updatedAt: time, ...fields }
      works.set(work.workProjectId, work)
      return work
    }
    const revisionRow = (entry, title, body) => ({ contentRevisionId: String(nextRevisionId++), contentDocumentId: entry.document.contentDocumentId,
      revisionNo: entry.revisions.length + 1, title, body, sourceType: 'MANUAL_EDIT', aiJobId: null, confirmedAt: null, createdAt: now() })
    const bumpDoc = entry => Object.assign(entry.document, { version: String(BigInt(entry.document.version) + 1n), updatedAt: now() })
    function serverSave(entry, title, body) {
      const row = revisionRow(entry, title, body)
      entry.revisions.push(row)
      entry.document.currentRevisionId = row.contentRevisionId
      bumpDoc(entry)
      return row
    }
    function serverConfirm(entry) {
      const row = entry.revisions.find(r => r.contentRevisionId === entry.document.currentRevisionId)
      if (!row.confirmedAt) row.confirmedAt = now()
      entry.document.confirmedRevisionId = row.contentRevisionId
      bumpDoc(entry)
      return row
    }
    function addDocument(work, { revisions = [], confirm = false } = {}) {
      const entry = { document: { contentDocumentId: String(nextDocumentId++), productId: work.productId, workProjectId: work.workProjectId, documentType: 'PRODUCT_DESCRIPTION', fundingPlanId: null,
        currentRevisionId: null, confirmedRevisionId: null, archivedAt: null, version: '0', createdAt: time, updatedAt: time }, revisions: [] }
      documents.set(work.workProjectId, entry)
      for (const r of revisions) serverSave(entry, r.title, r.body)
      if (confirm) serverConfirm(entry)
      return entry
    }
    const stateOf = d => d.currentRevisionId === null ? 'EMPTY' : d.confirmedRevisionId === null ? 'DRAFT' : d.currentRevisionId === d.confirmedRevisionId ? 'CONFIRMED' : 'DRAFT_WITH_CONFIRMED_VERSION'
    const revisionDto = (entry, r) => ({ ...r, sourceChanged: null, isCurrent: r.contentRevisionId === entry.document.currentRevisionId, isLatestConfirmed: r.contentRevisionId === entry.document.confirmedRevisionId })
    function detail(entry) {
      const work = works.get(entry.document.workProjectId)
      const d = { ...entry.document, state: stateOf(entry.document), productMatchesWork: entry.document.productId === work.productId }
      const find = id => { const r = entry.revisions.find(x => x.contentRevisionId === id); return r ? revisionDto(entry, r) : null }
      return { document: d, currentRevision: find(d.currentRevisionId), confirmedRevision: find(d.confirmedRevisionId) }
    }
    const confirmedOf = entry => entry.revisions.find(r => r.contentRevisionId === entry.document.confirmedRevisionId)

    const log = []
    const writes = []
    const detailReads = []
    const unexpected = []
    const errors = []
    page.on('pageerror', err => errors.push(err.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    // detail: 다음 EP-WR-03 하나 'network' | '500' | 'foreign' | 'unconfirmed' | { hold, snapshot }
    // detailMode: 지울 때까지 모든 EP-WR-03에 적용(창의 첫 조회는 개발 StrictMode가 두 번 보내 앞 응답을 버리므로 한 번짜리 장애로는 재현되지 않음)
    const faults = { detail: [], detailMode: null }
    async function routeApi(route) {
      const req = route.request()
      const url = new URL(req.url())
      const p = url.pathname
      const method = req.method()
      log.push(method + ' ' + p)
      if (method !== 'GET') writes.push({ method, path: p, body: req.postDataJSON?.() ?? null })
      const reply = (data, status = 200) => route.fulfill({ status, json: { data, meta: state.meta } })
      const fail = (status, code, message, fieldErrors = [], details = {}) => route.fulfill({ status, json: { error: { code, message, fieldErrors, details }, meta: state.meta } })
      if (p === '/api/onboarding' && method === 'GET') return reply(state.data)
      if (/\/images\/\d+\/file$/.test(p)) return fail(404, 'RESOURCE_NOT_FOUND', '검증용 사진 없음')
      if (p === '/api/work-projects' && method === 'GET') {
        const rows = [...works.values()]
        return reply({ items: rows, page: 0, size: 100, totalElements: String(rows.length), totalPages: 1, hasNext: false })
      }
      if (p === '/api/results' && method === 'GET') return reply({ items: [], page: 0, size: 100, totalElements: '0', totalPages: 0, hasNext: false })
      let m = p.match(/^\/api\/work-projects\/(\d+)$/)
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
      m = p.match(/^\/api\/work-projects\/(\d+)\/document$/)
      if (m && works.has(m[1]) && method === 'GET') {
        const existing = documents.get(m[1])
        return reply({ workProjectId: m[1], document: existing ? detail(existing) : null })
      }
      m = p.match(/^\/api\/documents\/(\d+)$/)
      if (m && method === 'GET') {
        detailReads.push(m[1])
        const entry = byDocument(m[1])
        if (!entry) return fail(404, 'RESOURCE_NOT_FOUND', '없는 문서')
        const fault = faults.detail.shift() ?? faults.detailMode
        if (fault === 'network') return route.abort('failed')
        if (fault === '500') return fail(500, 'INTERNAL_ERROR', '서버 오류가 났어요.')
        if (fault?.hold) { const snap = fault.snapshot ?? detail(entry); await fault.hold; return reply(snap) }
        const d = detail(entry)
        if (fault === 'foreign') { const other = [...works.keys()].find(k => k !== d.document.workProjectId); d.document.workProjectId = other }
        if (fault === 'unconfirmed') {
          Object.assign(d.document, { confirmedRevisionId: null, state: 'DRAFT' })
          d.currentRevision = { ...d.currentRevision, isLatestConfirmed: false }
          d.confirmedRevision = null
        }
        return reply(d)
      }
      m = p.match(/^\/api\/documents\/(\d+)\/revisions\/(\d+)$/)
      if (m && method === 'GET') {
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === m[2])
        if (!row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        return reply(revisionDto(entry, row))
      }
      m = p.match(/^\/api\/documents\/(\d+)\/revisions$/)
      if (m && method === 'GET') {
        const entry = byDocument(m[1])
        const pageNo = Number(url.searchParams.get('page') ?? 0)
        const size = Number(url.searchParams.get('size') ?? 20)
        let rows = [...entry.revisions].sort((a, b) => b.revisionNo - a.revisionNo)
        if (url.searchParams.get('confirmedOnly') === 'true') rows = rows.filter(r => r.confirmedAt)
        const totalPages = Math.ceil(rows.length / size)
        return reply({ items: rows.slice(pageNo * size, pageNo * size + size).map(r => revisionDto(entry, r)), page: pageNo, size, totalElements: String(rows.length), totalPages, hasNext: pageNo + 1 < totalPages })
      }
      if (m && method === 'POST') {
        const body = req.postDataJSON()
        const entry = byDocument(m[1])
        if (body.expectedVersion !== entry.document.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 저장했어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: entry.document.version })
        const current = entry.revisions.find(r => r.contentRevisionId === entry.document.currentRevisionId)
        const noop = current && current.title === body.title && current.body === body.body
        if (!noop) serverSave(entry, body.title, body.body)
        const d = detail(entry)
        return reply({ document: d.document, revision: d.currentRevision }, noop ? 200 : 201)
      }
      m = p.match(/^\/api\/documents\/(\d+)\/confirmation$/)
      if (m && method === 'PUT') {
        const body = req.postDataJSON()
        const entry = byDocument(m[1])
        const row = entry?.revisions.find(r => r.contentRevisionId === body.contentRevisionId)
        if (!entry || !row) return fail(404, 'RESOURCE_NOT_FOUND', '요청한 자료를 찾을 수 없어요.')
        const d = entry.document
        const repeat = d.currentRevisionId === row.contentRevisionId && d.confirmedRevisionId === row.contentRevisionId && row.confirmedAt
        if (!repeat) {
          if (body.expectedVersion !== d.version) return fail(409, 'VERSION_CONFLICT', '다른 곳에서 먼저 바뀌었어요.', [], { resourceType: 'CONTENT_DOCUMENT', resourceId: m[1], currentVersion: d.version })
          if (body.contentRevisionId !== d.currentRevisionId) return fail(409, 'CURRENT_REVISION_CHANGED', '현재 글이 아니에요.')
          serverConfirm(entry)
        }
        return reply(detail(entry))
      }
      // UI-7E: W2-5B·W3-2 이후 화면이 읽는 AI 검토 목록(EP-RV-02)과 구성 제안(EP-WC-02)은 이 검증에서 빈 응답이다(AI 요청은 여전히 0건).
      m = p.match(/^\/api\/documents\/(\d+)\/reviews$/)
      if (m && method === 'GET') return reply({ items: [], page: 0, size: 20, totalElements: '0', totalPages: 0, hasNext: false })
      m = p.match(/^\/api\/work-projects\/(\d+)\/composition-suggestions$/)
      if (m && method === 'GET' && works.has(m[1])) return reply({ workProjectId: m[1], workVersion: works.get(m[1]).version, aiJobId: null, simulated: false, sourceChanged: false, createdAt: null, candidates: [] })
      unexpected.push(method + ' ' + p)
      return route.abort()
    }
    await context.route('**/api/**', route => new URL(route.request().url()).pathname.startsWith('/api/') ? routeApi(route) : route.continue())

    // ── 화면 도구 ──
    const button = (name, scope = page) => scope.getByRole('button', { name, exact: true })
    const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const openWork = async (work, name) => { await page.goto(BASE + '/work/projects/' + work.workProjectId); await heading(name) }
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const back = () => page.locator('nav[aria-label="작업 단계 이동"] [data-direction=previous]')
    const status = () => page.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const mainText = () => page.locator('main').innerText()
    const exportDialog = () => page.getByRole('dialog', { name: '상품 소개글 내보내기' })
    const inDialog = name => button(name, exportDialog())
    // UI-7E: 내보내기 창이 3단계 마법사(형식 → 옵션·본문 확인 → 파일 받기)로 바뀌어, 예전의 한 화면 조작을 같은 순서의 단계 이동으로 옮겼다.
    const FORMAT_LABEL = { PDF: 'PDF 문서', HTML: 'HTML 문서', ZIP: '전체 자료 ZIP', PNG: 'PNG 이미지', SVG: 'SVG 이미지', TXT: 'TXT 문서', 복사: '텍스트 복사' }
    const toFormats = async () => { while (await inDialog('이전으로').count()) await inDialog('이전으로').click() }
    const startButton = () => exportDialog().getByRole('button', { name: /^(파일 받기|다시 시도|다시 받기)$/ })
    const runExport = () => ({
      click: async () => { if (await inDialog('다음으로').count()) await inDialog('다음으로').click(); await startButton().click() },
      // 확정본을 확인하지 못했거나 대상이 막힌 창에는 진행 버튼 자체가 없다(= 내보낼 수 없음).
      isDisabled: async () => (await inDialog('다음으로').count()) ? inDialog('다음으로').isDisabled() : (await startButton().count()) ? startButton().isDisabled() : true,
    })
    const dialogText = () => exportDialog().innerText()
    const format = async value => { await toFormats(); await exportDialog().getByRole('group', { name: '파일 형식' }).getByRole('button', { name: new RegExp('^' + FORMAT_LABEL[value]) }).click() }
    const formatPressed = async () => { await toFormats(); return exportDialog().getByRole('group', { name: '파일 형식' }).locator('button[aria-pressed=true]').innerText() }
    // 이미지 비율: PNG·SVG는 단계 2의 비율 버튼, ZIP은 단계 2의 ‘기록할 이미지 비율’ 선택 칸이다.
    const setRatio = async value => {
      if (await inDialog('다음으로').count()) await inDialog('다음으로').click()
      const group = exportDialog().getByRole('group', { name: '이미지 비율' })
      if (await group.count()) await group.getByRole('button', { name: new RegExp('^' + value + '$') }).click()
      else await exportDialog().getByLabel('기록할 이미지 비율').selectOption(value)
    }
    const ready = () => until(async () => /내보낼 확정본/.test(await dialogText()) && !(await runExport().isDisabled()), 'export target ready')
    const openMore = async () => { const more = page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }); if ((await more.getAttribute('open')) === null) await more.locator('summary').click() }
    const openExport = async () => { await openMore(); await button('파일 내보내기').click(); await exportDialog().waitFor(); await ready() }
    const closeExport = async () => { await page.keyboard.press('Escape'); await exportDialog().waitFor({ state: 'detached' }) }
    const activeText = () => page.evaluate(() => document.activeElement?.innerText ?? '')
    const noHorizontalScroll = async label => {
      const [sw, cw] = await page.evaluate(() => [document.documentElement.scrollWidth, document.documentElement.clientWidth])
      assert.ok(sw <= cw, label + ': scrollWidth ' + sw + ' > ' + cw)
    }
    async function download(fmt, ratio) {
      if (fmt) await format(fmt)
      else await toFormats()
      if (ratio) await setRatio(ratio)
      const event = page.waitForEvent('download', { timeout: 90000 })
      await runExport().click()
      const d = await event
      const bytes = await fs.readFile(await d.path())
      await until(async () => /다운로드를 브라우저에 요청했어요/.test(await dialogText()), 'download requested message')
      return { name: d.suggestedFilename(), bytes }
    }
    const docWrites = () => writes.filter(w => w.path.startsWith('/api/documents/') || w.path.startsWith('/api/ai-jobs'))
    const parseHtml = html => page.evaluate(h => { const d = new DOMParser().parseFromString(h, 'text/html'); return { title: d.title, h1: d.querySelector('h1').textContent, p: d.querySelector('p').textContent, brs: d.querySelectorAll('p br').length, scripts: d.querySelectorAll('script').length, imgs: d.querySelectorAll('img').length, footer: d.querySelector('footer').textContent } }, html)
    // W1-4-5-A: 긴 제목은 여러 줄(<text font-size="36"> 여러 개)이 될 수 있어 제목·본문(28)·버전(18)을 글자 크기로 나눠 읽는다(한 줄 제목은 이전 판정과 같음).
    const parseSvgs = svgs => page.evaluate(list => list.map(s => { const d = new DOMParser().parseFromString(s, 'image/svg+xml'); const of = size => Array.from(d.querySelectorAll('text[font-size="' + size + '"]')).map(t => t.textContent); const texts = Array.from(d.querySelectorAll('text')).map(t => t.textContent); return { error: !!d.querySelector('parsererror'), scripts: d.querySelectorAll('script').length, title: of(36).join(''), titleLines: of(36).length, body: of(28).join(''), last: texts.at(-1) } }), svgs)
    // 실제로 그려 본 글자 상자(getBBox)가 이미지 안에 있고 줄끼리 겹치지 않는지, PNG와 같은 글꼴(canvas measureText)로도 폭 안에 드는지 확인한다.
    const svgFit = svgs => page.evaluate(async list => {
      await document.fonts.ready
      const ctx = document.createElement('canvas').getContext('2d')
      return list.map(s => {
        const holder = document.createElement('div')
        holder.style.cssText = 'position:absolute;left:-20000px;top:0'
        holder.innerHTML = s
        document.body.append(holder)
        const svg = holder.querySelector('svg')
        const w = Number(svg.getAttribute('width'))
        const h = Number(svg.getAttribute('height'))
        const texts = Array.from(svg.querySelectorAll('text')).filter(t => t.textContent !== '')
        const boxes = texts.map(t => { const b = t.getBBox(); return { y1: b.y, y2: b.y + b.height, x1: b.x, x2: b.x + b.width } })
        const canvasRight = Math.max(...texts.map(t => { ctx.font = (t.getAttribute('font-weight') ?? '400') + ' ' + t.getAttribute('font-size') + 'px SUITE, sans-serif'; return 72 + ctx.measureText(t.textContent).width }))
        holder.remove()
        const sorted = [...boxes].sort((a, b) => a.y1 - b.y1)
        return { inside: boxes.every(b => b.x1 >= 0 && b.x2 <= w && b.y1 >= 0 && b.y2 <= h), overlap: sorted.some((b, i) => i > 0 && b.y1 < sorted[i - 1].y2 - 1),
          right: Math.round(Math.max(...boxes.map(b => b.x2))), canvasInside: canvasRight <= w, w }
      })
    }, svgs)
    const forbidden = /[\\/:*?"<>|\u0000-\u001f]/ // eslint-disable-line no-control-regex

    // ── 자료 ──
    const titleA = '칠보 팔찌 <b>"겨울"</b> & \'Gift\' 2026 / 50% 할인? 🎁👩‍🎨'
    const bodyA = '첫 줄 Hello 123 ~!@#$%^&*()_+{}|:"<>?\n\n<script>window.__xss=1</script>\n<img src=x onerror="window.__xss=2">\n이모지 🎨🧵✨ 끝\n   앞 공백 세 칸\n\n\n마지막 줄'
    const workA = addWork(1, { title: '작업 A 칠보 팔찌 소개' })
    const entryA = addDocument(workA, { revisions: [{ title: titleA, body: bodyA }] })
    const workB = addWork(2, { title: '작업 B 같은 상품' })
    const entryB = addDocument(workB, { revisions: [{ title: 'B 확정 제목', body: 'B 확정 본문\n둘째 줄' }], confirm: true })
    const longTitle = '긴제목'.repeat(100)
    const longLines = Array.from({ length: 400 }, (_, i) => i % 9 === 8 ? '' : (i + 1) + '번째 줄: 직접 구운 칠보의 색과 결을 담은 설명이에요. 🔥 ' + 'ABCdef0123'.repeat(i % 4))
    const longBody = longLines.join('\n')
    assert.ok(longTitle.length === 300 && longBody.length <= 50000 && Buffer.byteLength(longBody) <= 200000, '상한 안의 긴 제목·본문')
    const workC = addWork(3, { title: '아주긴작업이름'.repeat(20) })
    const entryC = addDocument(workC, { revisions: [{ title: longTitle, body: longBody }], confirm: true })
    const workD = addWork(4, { title: '작업 D 확정 전' })
    addDocument(workD, { revisions: [{ title: 'D 작성 중', body: 'D 작성 중 본문' }] })
    // W1-4-5-A: 공백 없는 긴 영문·한글·이모지 제목(300 UTF-16 이하, 가운데 두 칸 공백), 들여쓰기·탭·여러 칸 공백·빈 줄·긴 문자열·제어 문자(VT) 본문
    const titleE = 'Supercalifragilistic'.repeat(5) + '  두 칸  ' + '가나다라마바사아자차'.repeat(9) + '🎁👩‍🎨✨'.repeat(10)
    const bodyE = '  들여쓰기 두 칸\n\t탭 들여쓰기\n여러   칸    공백\n\n\n빈 줄 둘 뒤\n' + 'x'.repeat(400) + '\n제어\u000B문자\n끝 공백   '
    assert.ok(titleE.length <= 300, 'titleE ' + titleE.length)
    const workE = addWork(5, { title: '작업 E 공백·긴 제목' })
    const entryE = addDocument(workE, { revisions: [{ title: titleE, body: bodyE }], confirm: true })

    // ── 19·22·23. A: 4 → 5 → 확정 → 6단계(활용 선택지·판매 채널 비활성·이전 이동) ──
    await openWork(workA, step4)
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    assert.equal(stateOf(entryA.document), 'CONFIRMED')
    const confirmedA1 = JSON.stringify(confirmedOf(entryA))
    const download6 = page.getByRole('button', { name: /^파일로 받기/ })
    const publish6 = page.getByRole('button', { name: /^판매 채널에 활용하기/ })
    const later6 = page.getByRole('button', { name: /^저장하고 마치기/ })
    assert.ok(!(await download6.isDisabled()))
    assert.ok(await publish6.isDisabled())
    assert.match(await page.locator('#' + await publish6.getAttribute('aria-describedby')).innerText(), /판매 채널 연결은 아직 준비 중이에요\. 이 소개글을 채널에 올리거나 보내지 않아요\./)
    assert.equal(await later6.getAttribute('aria-pressed'), 'true')
    assert.match(await page.locator('#' + await next().getAttribute('aria-describedby')).innerText(), /완료 화면으로 가요/)
    await download6.click()
    assert.match(await page.locator('#' + await next().getAttribute('aria-describedby')).innerText(), /내보내기 창을 열어요.*v1만/)
    let mark = log.length
    await back().click()
    await heading(step4)
    assert.equal(log.length, mark, '6→4 이전 이동은 요청 없음')
    assert.equal(JSON.stringify(confirmedOf(entryA)), confirmedA1, '이전 이동은 확정본 그대로')
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    console.log('PASS 19·22·23 확정 뒤 6단계: 파일로 받기 활성·판매 채널 비활성(aria-describedby 이유)·기본 저장하고 마치기, 6→4 요청 없음·확정본 유지')

    // ── 24·20. 파일로 받기 → 계속하기 → 7단계 + 내보내기 창(제목 초점 뒤 창, 닫으면 7단계 제목으로) ──
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    const writesBefore67 = writes.length
    const readsBefore = detailReads.length
    await next().click()
    await exportDialog().waitFor()
    assert.equal(await page.locator('h1').innerText(), step7)
    await ready()
    // 개발 서버의 StrictMode는 마운트 effect를 한 번 더 실행한다(useServerRead가 앞 응답을 무시). 운영 빌드에서는 한 번이다.
    const openReads = detailReads.length - readsBefore
    assert.ok(openReads >= 1 && openReads <= 2, '창을 열 때 EP-WR-03(StrictMode 포함 최대 2): ' + openReads)
    assert.equal(await page.evaluate(() => document.activeElement?.closest('dialog') !== null && document.activeElement.tagName), 'H2', '창 제목에 초점')
    assert.match(await dialogText(), /내보낼 확정본\s*v1 · .* 확정/)
    assert.match(await dialogText(), /상품 소개글.*확정 v1/s) // UI-7E: 마법사 1단계 대상 줄(‘<제목> · 확정 v1’)
    assert.equal(await exportDialog().getByLabel('결과물').count(), 0, '결과물·확정 버전 선택 없음(결과물 목록 아님)')
    assert.equal(await exportDialog().getByLabel('확정 버전').count(), 0)
    await closeExport()
    // Dialog는 닫힌 뒤 setTimeout(0)으로 연 곳에 초점을 돌려준다(기존 공통 Dialog 동작).
    await until(async () => (await page.evaluate(() => document.activeElement?.tagName + ':' + document.activeElement?.innerText)) === 'H1:' + step7, '창을 닫으면 7단계 제목으로 초점')
    assert.equal(writes.length, writesBefore67, '6→7·내보내기 창은 쓰기 요청 없음')
    console.log('PASS 24·20·51·52 파일로 받기 → 7단계와 내보내기 창(열 때 EP-WR-03 조회, 창 제목 초점), Esc 닫기 → 7단계 제목 초점, 쓰기 0건')

    // ── 25. 완료 화면 정보 ──
    const cA = confirmedOf(entryA)
    const expectedAt = await page.evaluate(v => new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit' }).format(new Date(v)), cA.confirmedAt)
    const m7 = await mainText()
    assert.match(m7, /작업\s*작업 A 칠보 팔찌 소개/)
    assert.match(m7, /결과물\s*상세페이지 · 상품 소개글/)
    assert.ok(/확정 글 제목/.test(m7) && m7.includes(titleA), '확정 글 제목')
    assert.match(m7, /확정 버전\s*v1/)
    assert.ok(m7.includes(expectedAt), '확정 시각(Asia/Seoul) ' + expectedAt)
    assert.equal(await page.locator('main article[aria-label="확정한 상품 소개글"] p').textContent(), bodyA)
    assert.equal(await page.evaluate(() => window.__xss), undefined, '본문의 HTML이 화면에서 실행되지 않음')
    assert.equal(await next().innerText(), '작업 목록으로')
    console.log('PASS 25 완료 화면: 작업·결과물·확정 글 제목·확정 버전 v1·확정 시각(Asia/Seoul)·확정 본문, 본문 HTML 비실행')

    // ── 1·2·5·6·7·14·16·17 형식별 실제 파일: A ──
    await openExport()
    const writesBeforeA = docWrites().length
    let file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), bodyA, 'TXT = 확정 본문 그대로')
    assert.ok(file.name.endsWith('_v1.txt') && !forbidden.test(file.name), 'TXT 파일 이름: ' + file.name)
    // Chromium은 다운로드 이름의 결합 문자(ZWJ, U+200D)를 '_'로 바꾼다(브라우저 동작). 한글·이모지 자체는 남는다.
    assert.ok(file.name.includes('칠보 팔찌') && ['🎁', '👩', '🎨'].every(e => file.name.includes(e)), '한글·이모지 이름 보존: ' + file.name)
    file = await download('HTML')
    let html = await parseHtml(file.bytes.toString('utf8'))
    assert.equal(html.title, titleA)
    assert.equal(html.h1, titleA)
    assert.equal(html.p, bodyA.replaceAll('\n', ''))
    assert.equal(html.brs, bodyA.split('\n').length - 1, '줄바꿈마다 <br>')
    assert.equal(html.scripts + html.imgs, 0, '사용자 입력의 태그가 HTML 요소로 들어가지 않음')
    assert.match(html.footer, /확정 v1 · 상품 소개글/)
    file = await download('SVG')
    // W1-4-5-A 변경(의도된 표현 변경): 45자 제목이 3줄이 되어 4:3 한 장에 본문 11줄이 다 들지 않으면 두 장(_SVG.zip)이 된다.
    assert.ok(file.name.endsWith('_v1.svg') || file.name.endsWith('_v1_SVG.zip'), file.name)
    const sheetsA = file.name.endsWith('.zip') ? [...unzip(file.bytes).values()].map(b => b.toString('utf8')) : [file.bytes.toString('utf8')]
    const svgA = await parseSvgs(sheetsA)
    let svg = { ...svgA[0], body: svgA.map(s => s.body).join(''), title: svgA.map(s => s.title).join('') }
    assert.deepEqual([svgA.every(s => !s.error && s.scripts === 0 && s.last === 'v1'), svg.title, svg.body], [true, titleA, bodyA.replaceAll('\n', '')], 'SVG: 이스케이프된 제목·본문, 유효한 XML')
    assert.ok(svg.titleLines > 1, 'W1-4-5-A: 22자를 넘는 제목은 여러 줄')
    assert.ok((await svgFit(sheetsA)).every(f => f.inside && !f.overlap && f.canvasInside), 'SVG 제목·본문이 이미지 안, 겹침 없음')
    file = await download('PNG')
    // PNG 쪽 수는 SVG와 같다(같은 배치).
    const pngA = sheetsA.length === 1 ? [file.bytes] : [...unzip(file.bytes).values()]
    assert.ok(sheetsA.length === 1 ? file.name.endsWith('_v1.png') : file.name.endsWith('_v1_PNG.zip'), file.name)
    assert.equal(pngA.length, sheetsA.length)
    assert.ok(pngA.every(b => b.subarray(0, 8).toString('hex') === '89504e470d0a1a0a'))
    file = await download('ZIP', '9:16') // UI-7E: 비율은 마법사 2단계에서 고른다
    let zip = unzip(file.bytes)
    // ZIP 안 이름은 앱(safeName)이 정한 그대로다(바깥 다운로드 이름만 브라우저가 ZWJ를 바꾼다).
    const baseName = [...zip.keys()].find(k => k.endsWith('_v1.txt')).replace(/\.txt$/, '')
    assert.ok(baseName.includes('🎁👩‍🎨') && !forbidden.test(baseName), 'ZIP 안 이름: ' + baseName)
    assert.deepEqual([...zip.keys()].sort(), [baseName + '.txt', 'README.txt', 'evidence.txt', 'export-spec.json', 'index.html', 'version.json'].sort())
    assert.equal(zip.get(baseName + '.txt').toString('utf8'), bodyA)
    const version = JSON.parse(zip.get('version.json'))
    assert.deepEqual(version, { id: cA.contentRevisionId, documentId: entryA.document.contentDocumentId, workProjectId: workA.workProjectId, title: titleA, text: bodyA, version: 1, type: '상품 소개글', at: cA.confirmedAt })
    assert.match(zip.get('evidence.txt').toString('utf8'), new RegExp('확정 시각: ' + cA.confirmedAt + '\n이미지 비율: 9:16|확정 시각: ' + cA.confirmedAt))
    assert.equal(JSON.parse(zip.get('export-spec.json')).ratio, '9:16')
    assert.equal((await parseHtml(zip.get('index.html').toString('utf8'))).p, bodyA.replaceAll('\n', ''))
    console.log('PASS 1·2·5·6·7·14·16·17 TXT 원문 그대로, HTML·SVG 이스케이프(태그 비실행·유효 XML)·한글·특수문자·이모지·줄바꿈, PNG 서명, ZIP 구성·version.json 매핑·evidence, 파일 이름 금지 문자 처리')

    // ── 3·4. PDF 인쇄 창(새 창의 문서 확인) · 팝업 차단 ──
    await page.evaluate(() => {
      const original = window.open.bind(window)
      window.__open = original
      window.open = (...args) => {
        const child = original(...args)
        child.print = () => { window.printed = { h1: child.document.querySelector('h1').textContent, p: child.document.querySelector('p').textContent, brs: child.document.querySelectorAll('p br').length, scripts: child.document.querySelectorAll('script').length } }
        return child
      }
    })
    await format('PDF')
    await runExport().click()
    await until(async () => /PDF 저장용 인쇄 창을 열었어요/.test(await dialogText()), 'print window message')
    assert.deepEqual(await page.evaluate(() => window.printed), { h1: titleA, p: bodyA.replaceAll('\n', ''), brs: bodyA.split('\n').length - 1, scripts: 0 })
    await page.evaluate(() => { window.open = () => null })
    await runExport().click()
    await until(async () => /새 창이 차단되어 인쇄 창을 열지 못했어요/.test(await dialogText()), 'popup blocked')
    assert.equal(await exportDialog().getByRole('alert').filter({ hasText: '새 창이 차단' }).count(), 1)
    await page.evaluate(() => { window.open = window.__open })
    console.log('PASS 3·4 PDF는 인쇄 창 문서가 확정본(제목·본문·줄바꿈, 스크립트 없음)이며 print 호출까지 확인(실제 PDF 저장은 사용자 선택이라 미검증), 팝업 차단은 오류 안내')

    // ── 8·9·10. 클립보드 복사 성공·권한 거부(TXT 대안)·API 미지원 ──
    // 실제 Clipboard API로 쓰되, 앱이 넘긴 글을 기록한다(Windows 클립보드는 다시 읽을 때 줄바꿈을 CRLF로 바꾼다: OS 동작).
    await page.evaluate(() => {
      const write = navigator.clipboard.writeText.bind(navigator.clipboard)
      navigator.clipboard.writeText = (text) => { window.copied = text; return write(text) }
    })
    await format('복사')
    await runExport().click()
    await until(async () => /확정 글을 클립보드에 복사했어요/.test(await dialogText()), 'copied')
    assert.equal(await page.evaluate(() => window.copied), bodyA, '앱이 복사한 글 = 확정 본문 그대로')
    assert.equal((await page.evaluate(() => navigator.clipboard.readText())).replace(/\r\n/g, '\n'), bodyA, 'OS 클립보드에 실제로 들어간 글')
    await page.evaluate(() => { navigator.clipboard.writeText = () => Promise.reject(new DOMException('Write permission denied.', 'NotAllowedError')) })
    await runExport().click()
    await until(async () => /클립보드 복사를 허용하지 않아 복사하지 못했어요/.test(await dialogText()), 'copy denied')
    assert.doesNotMatch(await dialogText(), /클립보드에 복사했어요/)
    const fallback = page.waitForEvent('download')
    await inDialog('TXT 파일로 받기').click()
    assert.equal((await fs.readFile(await (await fallback).path())).toString('utf8'), bodyA, '복사 실패 뒤 TXT 대안')
    assert.match(await formatPressed(), /TXT 문서/, '복사 실패 뒤 TXT 대안을 고른 상태')
    await page.evaluate(() => Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true }))
    await format('복사')
    await runExport().click()
    await until(async () => /이 브라우저에서는 복사를 사용할 수 없어요/.test(await dialogText()), 'clipboard unsupported')
    assert.equal(docWrites().length, writesBeforeA, '13. 내보내기 중 문서 쓰기 0건')
    await closeExport()
    console.log('PASS 8·9·10·13 복사는 확정 본문만, 권한 거부·미지원은 성공으로 보이지 않고 오류와 TXT 대안, 내보내기 중 EP-WR-05·08·09·10 0건')

    // ── 27. 7단계 버전 기록 ──
    await page.getByRole('button', { name: '버전 기록 보기' }).click()
    await until(async () => /v1/.test(await page.locator('section[aria-label="버전 기록"]').innerText()) && !/불러오고 있어요/.test(await page.locator('section[aria-label="버전 기록"]').innerText()), 'history')
    assert.match(await page.locator('section[aria-label="버전 기록"]').innerText(), /최신 확정본/)
    console.log('PASS 27 7단계 버전 기록 조회(EP-WR-06)')

    // ── 28·29·36. 7 → 4 본문 수정(제목 초점) → 저장: 새 MANUAL_EDIT, 확정본·confirmedAt 그대로, 새로고침 4단계 ──
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    assert.equal(await page.evaluate(() => document.activeElement?.tagName + ':' + document.activeElement?.innerText), 'H1:' + step4)
    assert.ok(await bodyField().isEditable())
    const bodyA2 = bodyA + '\n확정 뒤 고친 줄'
    await bodyField().fill(bodyA2)
    await page.getByRole('button', { name: '지금 저장하기' }).first().click()
    await until(async () => /저장했어요/.test(await status()), 'saved')
    assert.equal(stateOf(entryA.document), 'DRAFT_WITH_CONFIRMED_VERSION')
    assert.equal(entryA.revisions.at(-1).sourceType, 'MANUAL_EDIT')
    assert.equal(JSON.stringify(confirmedOf(entryA)), confirmedA1, '확정본·confirmedAt 그대로')
    await page.reload()
    await heading(step4)
    console.log('PASS 28·29·36 7→4 편집(제목 초점), 저장은 새 MANUAL_EDIT·확정 포인터·confirmedAt 불변, DRAFT_WITH_CONFIRMED_VERSION 새로고침은 4단계')

    // ── 30·31. 재확정 → 6 → 파일로 받기 → 7 + 창은 새 확정본 v2 ──
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    assert.equal(JSON.parse(confirmedA1).confirmedAt, entryA.revisions[0].confirmedAt, '이전 확정 시각 보존')
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    await next().click()
    await exportDialog().waitFor()
    await ready()
    assert.match(await dialogText(), /내보낼 확정본\s*v2/)
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), bodyA2, '재확정 뒤 새 확정본')
    assert.ok(file.name.endsWith('_v2.txt'))
    await closeExport()
    await page.getByRole('button', { name: '버전 기록 보기' }).click()
    await page.getByRole('button', { name: '확정 이력' }).click()
    await until(async () => { const t = await page.locator('section[aria-label="버전 기록"]').innerText(); return /과거 확정본/.test(t) && /최신 확정본/.test(t) }, 'confirmed history v1·v2')
    console.log('PASS 30·31 재확정은 포인터만 이동(이전 confirmedAt 보존), 내보내기는 새 확정본 v2, 확정 이력에 과거·최신 확정본')

    // ── 35·32·33. 7단계 새로고침 → 7, 작업 목록으로, 화면 이동 중 저장 없음 ──
    await page.reload()
    await heading(step7)
    assert.match(await mainText(), /확정 버전\s*v2/)
    mark = writes.length
    await next().click()
    await page.waitForURL(u => new URL(u).pathname === '/work')
    assert.equal(writes.length, mark, '작업 목록 이동은 쓰기 없음')
    console.log('PASS 35·32·33 7단계 새로고침은 7단계·같은 확정본, ‘작업 목록으로’ → /work(새 작업·저장 없음)')

    // ── 34. 6단계 새로고침 → 7단계(B) · 12. 미저장 입력이 내보내기에 섞이지 않음 ──
    await openWork(workB, step7)
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    await page.reload()
    await heading(step7)
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    await bodyField().fill('B 저장하지 않은 입력')
    await page.reload()
    await heading(step7)
    await openExport()
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), 'B 확정 본문\n둘째 줄', '미저장 입력이 아닌 확정본')
    await closeExport()
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    assert.equal(await bodyField().inputValue(), 'B 저장하지 않은 입력', '미저장 입력은 임시 보관 그대로')
    await back().click()
    await page.goto(BASE + '/work/projects/' + workB.workProjectId)
    await heading(step7)
    console.log('PASS 34·12 6단계 새로고침은 7단계, 7단계에 있는 동안 이 탭의 미저장 입력은 내보내기에 쓰지 않고 그대로 보관')

    // ── 43. 작업 A·B 확정본 분리 ──
    const readsB = detailReads.length
    await openExport()
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), 'B 확정 본문\n둘째 줄')
    assert.ok(detailReads.slice(readsB).every(id => id === entryB.document.contentDocumentId), 'B 문서만 조회')
    await closeExport()
    faults.detailMode = 'foreign'
    await openMore()
    await button('파일 내보내기').click()
    await until(async () => /이 작업의 상품 소개글이 아니라 내보내지 않았어요/.test(await dialogText()), 'foreign document blocked')
    assert.ok(await runExport().isDisabled())
    faults.detailMode = null
    await closeExport()
    console.log('PASS 43 작업 B는 B 문서 확정본만, 다른 작업 소속 응답은 내보내기 차단')

    // ── 38·41. 다른 탭에서 확정본이 바뀐 뒤 창 열기: 바뀐 버전을 알리고 그 버전을 내보냄, 화면은 몰래 바꾸지 않음 ──
    serverSave(entryB, 'B 다른 탭 v2 제목', 'B 다른 탭 v2 본문')
    serverConfirm(entryB)
    const b1 = JSON.stringify(entryB.revisions[0])
    await openExport()
    assert.match(await dialogText(), /앞서 보던 확정본은 v1이었지만 서버의 최신 확정본은 v2이에요/)
    assert.match(await dialogText(), /상품 소개글.*확정 v2/s) // UI-7E: 마법사 1단계 대상 줄
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), 'B 다른 탭 v2 본문')
    await closeExport()
    assert.match(await mainText(), /확정 버전\s*v1/, '화면은 사용자가 불러오기 전까지 그대로')
    assert.match(await mainText(), /다른 곳\(다른 탭이나 AI 초안 작업\)에서 이 상품 소개글이 바뀌었어요/)
    await button('최신 상태 불러오기').click()
    await until(async () => /확정 버전\s*v2/.test(await mainText()), 'reloaded v2')
    assert.doesNotMatch(await mainText(), /이 상품 소개글이 바뀌었어요/)
    assert.equal(JSON.stringify(entryB.revisions[0]), b1, '이전 확정본·confirmedAt 그대로')
    console.log('PASS 38·41 다른 탭 재확정 뒤 창은 바뀐 사실과 v2를 표시해 내보냄, 화면은 ‘최신 상태 불러오기’로만 갱신, 이전 확정본 보존')

    // ── 39. 창을 연 동안 다른 탭이 새로 확정: 대상은 조용히 바뀌지 않고, 다시 확인할 때만 바뀜 ──
    await openExport()
    serverSave(entryB, 'B v3 제목', 'B v3 본문')
    serverConfirm(entryB)
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), 'B 다른 탭 v2 본문', '고정한 대상(v2) 그대로')
    assert.match(await dialogText(), /확정 (버전\s*)?v2/) // UI-7E: 마법사 3단계 요약은 ‘확정 버전 v2’
    await inDialog('최신 확정본 다시 확인하기').click()
    await until(async () => /앞서 보던 확정본은 v2이었지만 서버의 최신 확정본은 v3이에요/.test(await dialogText()), 'recheck changed')
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), 'B v3 본문')
    await inDialog('최신 확정본 다시 확인하기').click()
    await until(async () => /서버의 최신 확정본 그대로예요/.test(await dialogText()), 'recheck same')
    await closeExport()
    await button('최신 상태 불러오기').click()
    await until(async () => /확정 버전\s*v3/.test(await mainText()), 'reloaded v3')
    console.log('PASS 39 창을 연 동안 다른 탭 확정은 대상(v2)을 바꾸지 않음, ‘최신 확정본 다시 확인하기’에서만 v3으로 바뀌고 알림')

    // ── 40·11·44. 조회 실패·재시도, 확정본 없음 응답, 늦게 온 응답 ──
    for (const fault of ['network', '500']) {
      faults.detailMode = fault
      await openMore()
      await button('파일 내보내기').click()
      await until(async () => /확정본을 확인하지 못해 파일을 만들지 않았어요\. 확정본이 없다는 뜻은 아니며/.test(await dialogText()), fault + ' failure')
      assert.ok(await runExport().isDisabled())
      assert.equal(await exportDialog().getByRole('group', { name: '파일 형식' }).count(), 0, '실패 중 옵션·대상 없음')
      assert.equal(await exportDialog().getByRole('alert').count(), 1)
      faults.detailMode = null
      await inDialog('다시 불러오기').click()
      await ready()
      file = await download('TXT')
      assert.equal(file.bytes.toString('utf8'), 'B v3 본문')
      await closeExport()
    }
    faults.detailMode = 'unconfirmed'
    await openMore()
    await button('파일 내보내기').click()
    await until(async () => /확정본이 없어 내보낼 수 없어요/.test(await dialogText()), 'no confirmed')
    assert.ok(await runExport().isDisabled())
    faults.detailMode = null
    await closeExport()
    let release
    const stale = detail(entryB)
    faults.detailMode = ({ hold: new Promise(r => { release = r }), snapshot: { ...stale, document: { ...stale.document, version: String(BigInt(stale.document.version) + 5n) } } })
    await openMore()
    await button('파일 내보내기').click()
    await until(async () => /서버에서 이 작업의 확정본을 확인하고 있어요/.test(await dialogText()), 'loading')
    assert.equal(await exportDialog().getByRole('status').filter({ hasText: '확인하고 있어요' }).count(), 1)
    assert.ok(await runExport().isDisabled())
    await closeExport()
    faults.detailMode = null
    release()
    await page.waitForTimeout(400)
    assert.doesNotMatch(await mainText(), /이 상품 소개글이 바뀌었어요/, '닫은 창의 늦은 응답은 반영하지 않음')
    console.log('PASS 40·11·44 통신·500 실패는 파일 생성 중단·다시 불러오기, 확정본 없는 응답은 차단, 닫은 뒤 늦게 온 응답은 무시')

    // ── 37. 확정본 없는 DRAFT는 완료 화면으로 열리지 않음 ──
    await openWork(workD, step4)
    assert.equal(await page.getByRole('heading', { name: step7 }).count(), 0)
    assert.equal(await button('파일 내보내기').count(), 0)
    console.log('PASS 37 DRAFT 작업은 4단계, 완료 화면·내보내기 없음')

    // ── 15. 긴 제목(300자)·긴 본문 ──
    await openWork(workC, step7)
    await openExport()
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), longBody, '긴 본문 TXT 원문 그대로')
    assert.ok(Array.from(file.name).length <= 80 + '_v1.txt'.length && file.name.endsWith('_v1.txt'), '긴 제목 파일 이름 80자: ' + Array.from(file.name).length)
    file = await download('ZIP')
    zip = unzip(file.bytes)
    assert.equal(zip.get(file.name.replace(/\.zip$/, '') + '.txt').toString('utf8'), longBody)
    assert.equal(JSON.parse(zip.get('version.json')).title, longTitle, '제목은 version.json에 자르지 않고')
    file = await download('SVG', '4:3')
    assert.ok(file.name.endsWith('_SVG.zip'))
    const svgPages = [...unzip(file.bytes).values()].map(b => b.toString('utf8'))
    // W1-4-5-A 변경(의도된 표현 변경): 긴 제목을 한 줄로 그려 잘리던 것을 22자 줄 나눔으로 바꿨다. 쪽 수는 첫 쪽의 제목 줄 수에 따라 달라지므로
    // 고정 공식 대신 제목 전체·본문 전체·줄 배치(이미지 안·겹침 없음)·PNG와 같은 쪽 수를 확인한다.
    const expectedLines = longLines.flatMap(l => { if (!l) return ['']; const c = Array.from(l); const out = []; for (let i = 0; i < c.length; i += 30) out.push(c.slice(i, i + 30).join('')); return out })
    svg = await parseSvgs(svgPages)
    assert.ok(svg.every(s => !s.error && s.scripts === 0))
    assert.equal(svg[0].title, longTitle, '300자 제목 전체를 첫 장에(4:3: 14줄)')
    assert.equal(svg[0].titleLines, Math.ceil(300 / 22))
    assert.ok(svg.slice(1).every(s => s.titleLines === 0), '둘째 장부터 제목을 다시 싣지 않음')
    assert.equal(svg.map(s => s.body).join(''), longBody.replaceAll('\n', ''), 'SVG 여러 장에 본문 전체')
    // 쪽마다 실은 본문 줄 수의 합이 30자 줄 나눔 결과와 같다(빠지거나 겹친 줄 없음).
    assert.equal(svgPages.reduce((n, s) => n + (s.match(/font-size="28"/g) ?? []).length, 0), expectedLines.length)
    let fits = await svgFit(svgPages)
    assert.ok(fits.every(f => f.inside && !f.overlap && f.canvasInside), 'SVG·PNG 줄이 이미지 안, 겹침 없음: ' + JSON.stringify(fits.filter(f => !f.inside || f.overlap || !f.canvasInside).slice(0, 2)))
    file = await download('PNG')
    const pngPages = [...unzip(file.bytes).values()]
    assert.equal(pngPages.length, svgPages.length)
    assert.ok(pngPages.every(b => b.subarray(0, 8).toString('hex') === '89504e470d0a1a0a'))
    // 가장 낮은 16:9(1080×608): 14줄 제목이 한 쪽을 넘어 둘째 쪽으로 이어진다(잘리지 않음).
    file = await download('SVG', '16:9')
    const wide = [...unzip(file.bytes).values()].map(b => b.toString('utf8'))
    svg = await parseSvgs(wide)
    assert.equal(svg.map(s => s.title).join(''), longTitle, '16:9: 제목이 쪽을 넘어 이어짐')
    assert.ok(svg[0].titleLines > 0 && svg[1].titleLines > 0 && svg.slice(2).every(s => s.titleLines === 0))
    assert.equal(svg.map(s => s.body).join(''), longBody.replaceAll('\n', ''))
    fits = await svgFit(wide)
    assert.ok(fits.every(f => f.inside && !f.overlap && f.canvasInside), '16:9 배치')
    console.log('PASS 15 300자 제목·긴 본문: TXT·ZIP 원문 그대로, 파일 이름 80자, SVG·PNG ' + svgPages.length + '장(4:3)·' + wide.length + '장(16:9) 분할, 제목 22자 줄 나눔으로 전체 표시·이미지 안·겹침 없음')

    // ── W1-4-5-A. 공백·긴 문자열·이모지·제어 문자: HTML 실제 렌더링(pre-wrap), SVG·PNG 배치, 실제 PDF 파일(Chromium 인쇄 엔진 page.pdf) ──
    await closeExport()
    await openWork(workE, step7)
    await openExport()
    const cE = confirmedOf(entryE)
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), bodyE, 'TXT: 공백·탭·빈 줄·제어 문자까지 원문 그대로')
    file = await download('HTML')
    const htmlE = file.bytes.toString('utf8')
    const view = await context.newPage()
    await view.setViewportSize({ width: 390, height: 800 })
    await view.setContent(htmlE)
    const rendered = await view.evaluate(() => {
      const p = document.querySelector('p')
      const h1 = document.querySelector('h1')
      return { ws: getComputedStyle(p).whiteSpace, h1ws: getComputedStyle(h1).whiteSpace, p: p.innerText, h1: h1.innerText, scroll: document.documentElement.scrollWidth <= document.documentElement.clientWidth }
    })
    assert.equal(rendered.ws, 'pre-wrap')
    assert.equal(rendered.h1ws, 'pre-wrap')
    assert.equal(rendered.p, bodyE, 'HTML 렌더링(innerText)이 들여쓰기·탭·여러 칸 공백·빈 줄·끝 공백을 그대로 보임')
    assert.equal(rendered.h1, titleE, '제목의 두 칸 공백 유지')
    assert.equal(rendered.scroll, true, '390px에서 긴 문자열·긴 제목 가로 넘침 없음')
    assert.equal((await parseHtml(htmlE)).scripts, 0)
    // 실제 PDF 파일: 앱의 인쇄 창과 같은 documentHtml(A5)을 Chromium 인쇄 엔진으로 저장해 pdftotext로 글자를 읽는다(사용자의 인쇄 대화상자 ‘PDF로 저장’ 조작은 아님).
    const pdfText = async (html, name) => {
      await view.setViewportSize({ width: 800, height: 1000 })
      await view.setContent(html)
      await view.emulateMedia({ media: 'print' })
      const target = path.join(OUT, name)
      await fs.writeFile(target, await view.pdf({ preferCSSPageSize: true, printBackground: true }))
      const text = require('node:child_process').execFileSync('pdftotext', ['-enc', 'UTF-8', target, '-'], { encoding: 'utf8' })
      return { text, pages: text.split('\f').filter(p => p.trim()).length, bytes: (await fs.stat(target)).size }
    }
    // 비교는 공백·줄바꿈을 빼고 한다(PDF의 줄 나눔). 이 pdftotext(Xpdf 4.00)는 이모지를 서로게이트 반쪽으로 써서 UTF-8로 읽으면 U+FFFD가 되므로
    // 이모지는 글자 비교에서 뺀다(이모지 보존은 TXT·ZIP·HTML·SVG에서 확인).
    const squeeze = s => s.replace(/[\s\u000B]/g, '').replace(/[\u{1F000}-\u{1FFFF}\u2600-\u27BF\u200D\uFE0F\uFFFD]/gu, '') // eslint-disable-line no-control-regex
    let pdf = await pdfText(htmlE, 'w1-export-E.pdf')
    assert.ok(squeeze(pdf.text).includes(squeeze(titleE)), 'PDF 제목 전체(한글·긴 영문)')
    assert.ok(squeeze(pdf.text).includes(squeeze(bodyE)), 'PDF 본문 전체(긴 문자열 포함, 잘림 없음)')
    assert.match(pdf.text, /여러\s+칸\s+공백/)
    assert.match(pdf.text, /확정 v1 · 상품 소개글/)
    const pdfE = pdf
    file = await download('SVG')
    const sheetsE = file.name.endsWith('.zip') ? [...unzip(file.bytes).values()].map(b => b.toString('utf8')) : [file.bytes.toString('utf8')]
    const svgE = await parseSvgs(sheetsE)
    assert.ok(svgE.every(s => !s.error), 'VT 제어 문자가 있어도 유효한 XML')
    assert.equal(svgE.map(s => s.title).join(''), titleE)
    assert.equal(svgE.map(s => s.body).join(''), bodyE.replaceAll('\n', '').replace('\u000B', ''), 'SVG 본문(XML에 쓸 수 없는 제어 문자만 빠짐)')
    assert.ok(sheetsE.every(s => /xml:space="preserve"/.test(s)))
    assert.ok((await svgFit(sheetsE)).every(f => f.inside && !f.overlap && f.canvasInside), '공백 없는 영문·이모지 제목·400자 문자열이 이미지 안')
    file = await download('PNG')
    const pngE = sheetsE.length === 1 ? [file.bytes] : [...unzip(file.bytes).values()]
    assert.equal(pngE.length, sheetsE.length)
    assert.ok(pngE.every(b => b.subarray(0, 8).toString('hex') === '89504e470d0a1a0a'))
    file = await download('ZIP')
    zip = unzip(file.bytes)
    assert.equal(JSON.parse(zip.get('version.json')).text, bodyE)
    assert.equal(JSON.parse(zip.get('version.json')).title, titleE)
    assert.equal(JSON.parse(zip.get('version.json')).at, cE.confirmedAt)
    // 긴 문서(작업 C: 300자 제목·400줄)의 실제 PDF: 여러 쪽, 본문 누락 없음
    await closeExport()
    await openWork(workC, step7)
    await openExport()
    file = await download('HTML')
    pdf = await pdfText(file.bytes.toString('utf8'), 'w1-export-C.pdf')
    assert.ok(pdf.pages > 5, 'PDF 여러 쪽: ' + pdf.pages)
    assert.ok(squeeze(pdf.text).includes(squeeze(longTitle)), 'PDF 긴 제목 전체')
    assert.ok(squeeze(pdf.text).includes(squeeze(longBody)), 'PDF 400줄 본문 누락 없음')
    assert.match(pdf.text, /400번째 줄/)
    await view.close()
    console.log('PASS W1-4-5-A 공백·탭·빈 줄·끝 공백 HTML 렌더링 보존(pre-wrap)·390px 넘침 없음, SVG 제어 문자 제외·xml:space·이미지 안 배치, 실제 PDF 파일 E ' + pdfE.pages + '쪽·C ' + pdf.pages + '쪽(제목·본문 전체·한글, Chromium page.pdf + pdftotext; 사용자 인쇄 대화상자 저장은 별도)')

    // ── 50·51·52. 키보드: 펼침 → 파일 내보내기 → 형식 변경(화살표) → Esc → 버튼으로 초점 복원 ──
    await closeExport()
    await page.reload()
    await heading(step7)
    await page.locator('main details summary').filter({ hasText: '다시 수정하거나 활용하기' }).focus()
    await page.keyboard.press('Enter')
    await page.keyboard.press('Tab')
    assert.equal(await activeText(), '본문 수정하기')
    await page.keyboard.press('Tab')
    assert.equal(await activeText(), '파일 내보내기')
    await page.keyboard.press('Enter')
    await exportDialog().waitFor()
    await ready()
    const formats = exportDialog().getByRole('group', { name: '파일 형식' })
    await formats.getByRole('button').first().focus()
    const beforeKey = await formats.locator('button[aria-pressed=true]').innerText()
    await page.keyboard.press('Tab')
    await page.keyboard.press('Enter')
    assert.notEqual(await formats.locator('button[aria-pressed=true]').innerText(), beforeKey, '키보드로 형식 변경(마법사 1단계 버튼: Tab·Enter)')
    await page.keyboard.press('Escape')
    await exportDialog().waitFor({ state: 'detached' })
    await until(async () => (await activeText()) === '파일 내보내기', 'focus back to opener')
    console.log('PASS 50·51·52 키보드로 펼침·창 열기·형식 변경, Esc 닫기 뒤 ‘파일 내보내기’로 초점 복원')

    // ── 46~49·54. 1440/768/390/320px: 6단계·7단계·창, 긴 제목·이름 가로 넘침 없음 + 원본 비교 스크린샷 ──
    for (const width of [1440, 768, 390, 320]) {
      await page.setViewportSize({ width, height: 900 })
      await page.goto(BASE + '/work/projects/' + workC.workProjectId)
      await heading(step7)
      await noHorizontalScroll('7단계 ' + width)
      await page.screenshot({ path: path.join(OUT, width + '-step7-react.png'), fullPage: false })
      await openExport()
      await noHorizontalScroll('창 ' + width)
      const box = await exportDialog().boundingBox()
      assert.ok(box.x >= 0 && box.x + box.width <= width + 1, '창 폭 ' + width)
      await page.screenshot({ path: path.join(OUT, width + '-dialog-react.png') })
      await closeExport()
      await openMore()
      await button('본문 수정하기').click()
      await heading(step4)
      await next().click()
      await heading(step5)
      await next().click()
      await heading(step6)
      await noHorizontalScroll('6단계 ' + width)
      await page.screenshot({ path: path.join(OUT, width + '-step6-react.png') })
    }
    await page.setViewportSize({ width: 1440, height: 900 })
    const original = await context.newPage()
    for (const width of [1440, 390]) {
      await original.setViewportSize({ width, height: 900 })
      await original.goto(ORIGINAL + '#/work')
      await original.waitForTimeout(400)
      for (const focusStep of [6, 7]) {
        await original.evaluate((focusStep) => {
          /* global state, persist, render */
          state.projects = [{ id: 'p-verify', type: '상세페이지', title: '작업 A 칠보 팔찌 소개', product: state.products[0]?.id, status: '확정', step: 4, focusStep, version: 1, context: '', concept: '' }]
          state.sample = false
          persist(); render()
        }, focusStep)
        await original.goto(ORIGINAL + '#/work/projects/p-verify')
        await original.waitForTimeout(500)
        await original.screenshot({ path: path.join(OUT, width + '-step' + focusStep + '-orig.png') })
      }
    }
    await original.close()
    console.log('PASS 46~49·54 1440/768/390/320px 6·7단계·내보내기 창 가로 넘침 없음(300자 제목·긴 작업 이름), 원본·React 스크린샷: ' + OUT)

    // ── 42·45·D. 계약 경계 ──
    assert.ok(writes.filter(w => w.method === 'PATCH').every(w => w.body.step === undefined || w.body.step <= 3), 'D-WK-04 step ≤ 3')
    assert.ok([...works.values()].every(w => w.step <= 3))
    assert.ok(!writes.some(w => w.path.startsWith('/api/results') || w.path === '/api/onboarding' || /generations|current-revision|ai-jobs/.test(w.path)), 'D-RS-01·resultHeads·AI·초안 선택 쓰기 없음')
    assert.deepEqual(unexpected, [])
    assert.deepEqual(errors, [])
    console.log('PASS 42·45 work.step ≤ 3, D-RS-01·온보딩(resultHeads)·AI·EP-WR-09 쓰기 0건, 정의되지 않은 요청·페이지 오류 없음')
    console.log('PASS verify-export (모의 HTTP, 실제 AI 호출 0건)')
  } finally { await browser.close() }
}
main().catch(err => { console.error(err); process.exitCode = 1 })
