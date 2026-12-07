// UI-3B 공용 도구: 모의 HTTP(실제 서버·DB·AI 아님). 기존 server-checkpoints fake(D-ON-01/02, D-PF, D-ST, D-CH, D-AI, D-CP)에
// 인증 응답과 상품·사진(D-PD 읽기, 사진 파일 GET)을 더해 인증된 브라우저 세션처럼 /api/** 를 처리한다.
// 실행(Vite 실행 중): PW_CORE=<playwright-core 경로> BASE=http://127.0.0.1:5193 SHOTS=<저장 폴더> node docs/verification/ui-3b/verify.cjs
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')
const { createCheckpointFake } = require('../server-checkpoints/fake.cjs')

const BASE = process.env.BASE || 'http://127.0.0.1:5193'
const SHOTS = process.env.SHOTS || path.join(process.env.TEMP || '.', 'ui3b-shots')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
fs.mkdirSync(SHOTS, { recursive: true })

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
async function until(check, message, timeout = 9000) {
  const end = Date.now() + timeout
  while (Date.now() < end) { if (await check()) return; await sleep(50) }
  assert.fail('timeout: ' + message)
}
const time = '2026-12-06T00:00:00.000000Z'
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==', 'base64')
const productId = '9007199254740993'
const account = { accountId: '1', loginId: 'tester', creatorProfileId: '1', sessionContext: '11111111-1111-1111-1111-111111111111' }
const BRAND_KEYS = ['BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL']
const DESIGN_KEYS = ['DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE']
const LONG = '긴 문구 확인용으로 길게 이어서 적는 문장입니다. 모바일에서도 줄이 바뀌어 모두 읽혀야 해요. '.repeat(4).trim()

const photo = (id, n) => ({ productId, productImageId: id, originalFilename: 'mock' + n + '.png', contentType: 'image/png', byteSize: String(PNG.length), sortOrder: n, cutCode: ['FRONT', 'TOP'][n],
  imageUrl: '/api/products/' + productId + '/images/' + id + '/file', requestPrompt: null, cutoutRequestedAt: null, cutoutNote: null, compositionRequests: null, selectedRequestNo: null,
  reviewChecks: { shape: false, pattern: false, color: false, detail: false, lighting: false }, reviewApprovedAt: null, fileReplacedAt: null, altText: null, version: '0', createdAt: time, updatedAt: time })
const productRow = (extra = {}) => ({ productId, name: '모의 상품', material: '유기 놋쇠', description: null, sizeDescription: null, productionMethod: null, price: '45000', basicReady: true,
  primaryImageId: '501', images: [photo('501', 0), photo('502', 1)], version: '4', features: null, careInstructions: null, verificationStatus: 'UNCONFIRMED', verifiedAt: null, archivedAt: null, createdAt: time, updatedAt: time, ...extra })

// ---- 서버 상태 준비(화면 밖: 이전 단계가 끝난 서버) ----
function acceptStage(fake, key) {
  const built = fake.build(key).json.data.checkpoint
  assert.equal(fake.accept(key, { expectedVersion: built.version, inputHash: built.inputHash }).status, 200, 'accept ' + key)
}
function newFake() {
  const fake = createCheckpointFake()
  Object.assign(fake.state.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '검증 공방', version: '1' })
  return fake
}
function startReady({ selected = true } = {}) {
  const fake = newFake()
  acceptStage(fake, 'ABOUT')
  fake.state.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))
  fake.fx.applyBundle('DIRECTION')
  const d = fake.item('DIRECTION')
  if (selected) d.selectedCandidateId = d.candidates[0].choiceCandidateId
  fake.fx.touch('DIRECTION')
  fake.derive()
  return fake
}
// 브랜드 7영역: approved 개만큼 확정, 다음 하나는 후보+선택, 나머지는 후보만.
function brandReady({ approved = 0, selectNext = false } = {}) {
  const fake = startReady()
  fake.fx.approve('DIRECTION')
  acceptStage(fake, 'START')
  fake.state.progress.brandIntroSeen = true
  BRAND_KEYS.forEach((key, i) => {
    if (i < approved) fake.fx.approve(key)
    else { fake.fx.applyBundle(key); const it = fake.item(key); if (i === approved && selectNext) { it.selectedCandidateId = it.candidates[0].choiceCandidateId; fake.fx.touch(key) } }
  })
  fake.derive()
  return fake
}
// 상품 1개(사진 2장)와 디자인 5항목을 준비한 서버. design: 'approved'(모두 확정) | 'selected'(at번째 항목만 후보 선택, 앞 항목은 확정). acceptDesign=false면 디자인 정리 확인은 하지 않는다.
function completeReady({ design = 'approved', acceptDesign = true, at = 0 } = {}) {
  const fake = brandReady({ approved: 7 })
  acceptStage(fake, 'BRAND')
  fake.state.products = [productRow()]
  fake.state.primaryProductId = productId
  fake.fx.control.productsReady = true
  fake.fx.control.productsInput = [[productId, '모의 상품']]
  DESIGN_KEYS.forEach((key, i) => {
    if (design === 'approved' || i < at) fake.fx.approve(key)
    else { fake.fx.applyBundle(key); const it = fake.item(key); if (i === at) { it.selectedCandidateId = it.candidates[0].choiceCandidateId; fake.fx.touch(key) } }
  })
  fake.derive()
  acceptStage(fake, 'PRODUCTS')
  if (design === 'approved' && acceptDesign) acceptStage(fake, 'DESIGN')
  fake.derive()
  return fake
}

async function launch() { return chromium.launch({ executablePath: EXE, headless: true }) }

// 인증된 새 컨텍스트: 인증 API는 직접 응답하고 나머지는 fake가 처리한다. 사진 파일은 1×1 PNG.
async function session(browser, fake, size = [1280, 720], options = {}) {
  const context = await browser.newContext({ viewport: { width: size[0], height: size[1] }, ...options })
  const page = await context.newPage()
  page.setDefaultTimeout(9000)
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  const state = { calls: [] }
  await context.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const request = route.request()
    const { pathname } = new URL(request.url())
    const key = request.method() + ' ' + pathname
    state.calls.push(key)
    const wrap = (status, data) => route.fulfill({ status, json: { data, meta: { requestId: 'req-1', replayed: false } } })
    if (key === 'GET /api/auth/csrf') return wrap(200, { headerName: 'X-CSRF-TOKEN', token: 'tok123' })
    if (key === 'GET /api/auth/me') return wrap(200, account)
    if (/^GET \/api\/products\/\d+\/images\/\d+\/file$/.test(key)) return route.fulfill({ status: 200, contentType: 'image/png', body: PNG })
    return fake.route(route)
  })
  return { context, page, errors, state }
}

const noHorizontalScroll = (page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)
const here = (page) => { const u = new URL(page.url()); return u.pathname + u.search }
const style = (page, selector, props) => page.locator(selector).first().evaluate((el, list) => { const s = getComputedStyle(el); return Object.fromEntries(list.map((p) => [p, s[p]])) }, props)
async function shot(page, name) { await page.evaluate(() => window.scrollTo(0, 0)); await page.screenshot({ path: path.join(SHOTS, name + '.png'), fullPage: true }) }
// 화면 안에서 가로로 잘리는 요소(자신의 가로 스크롤 또는 화면 밖으로 나간 요소)를 찾는다.
const overflowing = (page) => page.evaluate(() => {
  const w = document.documentElement.clientWidth
  return [...document.querySelectorAll('main *, [role=dialog] *')].filter((el) => {
    const r = el.getBoundingClientRect(), s = getComputedStyle(el)
    if (!r.width || s.position === 'fixed' || s.visibility === 'hidden' || el.closest('.skip-link, [class*=srOnly], [class*=visually]')) return false
    return r.right > w + 1 || r.left < -1
  }).slice(0, 5).map((el) => el.tagName + '.' + String(el.className).slice(0, 40))
})

module.exports = { assert, sleep, until, BASE, SHOTS, launch, session, shot, style, here, noHorizontalScroll, overflowing, newFake, startReady, brandReady, completeReady, acceptStage, productRow, productId, BRAND_KEYS, DESIGN_KEYS, LONG, account, time }
