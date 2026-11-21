// 관리 화면 개편 검증 공용 도구. 사용자의 실제 브라우저 저장소를 쓰지 않도록 매번 새 Playwright 컨텍스트(임시 프로필)를 연다.
// 필요: playwright-core(PW_CORE 환경 변수로 경로 지정 가능), Playwright Chromium, 실행 중인 Vite 개발 서버(BASE, 기본 http://127.0.0.1:5173).
const path = require('path')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')

const BASE = process.env.BASE || 'http://127.0.0.1:5173'
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
const ORIGINAL = 'file:///' + path.resolve(__dirname, '../../reference/depth-2026-11-19/management.html').replace(/\\/g, '/')
const KEY = 'ax-coaching-platform:depth:onboarding'
const OUT = process.env.OUT || path.join(__dirname, 'out')

async function launch() {
  return chromium.launch({ executablePath: EXE })
}

async function open(browser, width = 1440, height = 900, extra = {}) {
  const context = await browser.newContext({ viewport: { width, height }, ...extra })
  const page = await context.newPage()
  const issues = []
  page.on('pageerror', (e) => issues.push('pageerror: ' + e.message))
  // 저장소를 채우려고 연 SVG 문서(/depth-symbol.svg)에 Chromium이 요청하는 /favicon.ico 404는 앱 오류가 아니라 제외한다.
  page.on('console', (m) => { if (m.type() === 'error' && !/\/favicon\.ico$/.test(m.location().url || '')) issues.push('console: ' + m.text().slice(0, 200)) })
  return { context, page, issues }
}

// 검증용 문답 자료를 프로젝트의 실제 모델 함수로 만든다(Vite 개발 서버의 모듈을 브라우저에서 import).
// opts: { complete, mode, managementPath, names, photo, unconfirm, drafts, brandV2 }
async function seed(page, opts = {}) {
  await page.goto(BASE + '/depth-symbol.svg')
  return page.evaluate(async (opts) => {
    const M = await import('/src/app/onboardingModel.js')
    const S = await import('/src/services/mock/onboardingMockService.js')
    const C = await import('/src/app/questionContent.js')
    const P = await import('/src/app/photoAssetStorage.js')
    const W = await import('/src/app/workDraftStorage.js')
    const names = opts.names || { artistName: '검증 작가', workField: '검증용 금속 공예', brandName: '검증 공방', region: '경기 안성시' }
    let d = M.createEmptyData()
    d.stages.about.answers = { ...names }
    d.stages.start.answers = { 0: '검증용 시작 계기 답변', 1: '검증용 지키는 생각 답변', 2: '검증용 단골 고객 답변', 3: '검증용 바라는 인상 답변', 4: '10' }
    d.stages.start.direction = { candidates: [{ title: '검증 방향', text: '검증용 첫 방향 문장입니다.' }], basis: null, selected: 0, edits: {}, approved: true }
    d.stages.brand.introSeen = true
    d.stages.brand.items = C.brandLayerNames.map((n, i) => ({ candidates: [{ title: '검증 ' + i, text: i === 5 ? '차분하고 다정한 말투\n슬로건: 검증 슬로건 문장' : '검증용 브랜드 문장 ' + n }], basis: null, selected: 0, edits: {}, approved: true }))
    const photos = []
    if (opts.photo) {
      const c = new OffscreenCanvas(640, 480), x = c.getContext('2d')
      const g = x.createLinearGradient(0, 0, 640, 480); g.addColorStop(0, '#d8c9bd'); g.addColorStop(1, '#635043')
      x.fillStyle = g; x.fillRect(0, 0, 640, 480); x.fillStyle = '#fff'; x.font = '48px sans-serif'; x.fillText('VERIFY PHOTO', 150, 250)
      await P.savePhotoAsset('asset-verify-1', await c.convertToBlob({ type: 'image/png' }))
      photos.push({ id: 'photo-verify-1', filename: 'verify.png', assetId: 'asset-verify-1', prompt: '', checks: {}, candidates: [], selected: null, approved: true })
    }
    d.stages.products.items = [{ id: 'product-verify-1', name: names.productName || '검증 상품', material: '검증 소재', price: '120000', size: '', method: '', description: '', photos }]
    d.stages.design.items = C.designLayerNames.map((_, i) => ({ candidates: S.designCandidates(i, d), basis: null, selected: 0, edits: {}, approved: true }))
    d = M.recordResult(d, { source: 'brand-document', title: '브랜드 문서', type: '브랜드 문서', text: 'brand v1' })
    d = M.recordResult(d, { source: 'design-system', title: '디자인 자산', type: '디자인 자산', text: 'design v1' })
    if (opts.brandV2) d = M.recordResult(d, { source: 'brand-document', title: '브랜드 문서', type: '브랜드 문서', text: 'brand v2' })
    d.checkpoints = Object.fromEntries(M.checkpointKeys.map((key) => [key, { signature: M.checkpointSignature(key, d), sections: S.buildCheckpointSections(key, d), text: '', accepted: true }]))
    if (opts.unconfirm) delete d.checkpoints[opts.unconfirm]
    d.mode = opts.mode || 'management'
    d.managementPath = opts.managementPath === undefined ? '/work' : opts.managementPath
    d.lastPath = opts.lastPath || '/questions/complete'
    d = M.normalizeData(d)
    localStorage.setItem('ax-coaching-platform:depth:onboarding', JSON.stringify(d))
    if (opts.drafts) {
      const works = opts.drafts.map((w, i) => ({ id: 'work-verify-' + i, type: '상세페이지', title: w.title, productId: 'product-verify-1', context: w.context || '', concept: '', status: 'draft', step: w.step || 0, revision: 1, createdAt: new Date(Date.UTC(2026, 10, 1 + i)).toISOString(), updatedAt: new Date(Date.UTC(2026, 10, 1 + i)).toISOString() }))
      await W.transactWorkDrafts((state, put) => { put({ version: 1, works }); return true })
    }
    return { complete: M.flowComplete(d) }
  }, opts)
}

// 업무 데이터 비교용 스냅샷: 문답 v2 원문, 사진 DB(키·크기), 제작 초안 DB 원문
async function storageSnapshot(page) {
  return page.evaluate(async () => {
    const readAll = (name, store) => new Promise((resolve) => {
      const req = indexedDB.open(name)
      req.onupgradeneeded = () => { req.transaction.abort(); resolve(null) }
      req.onerror = () => resolve(null)
      req.onsuccess = () => {
        const db = req.result
        if (!db.objectStoreNames.contains(store)) { db.close(); resolve(null); return }
        const tx = db.transaction(store, 'readonly'), out = {}
        const cur = tx.objectStore(store).openCursor()
        cur.onsuccess = () => { const c = cur.result; if (!c) return; const v = c.value; out[c.key] = v instanceof Blob ? 'blob:' + v.size + ':' + v.type : JSON.stringify(v); c.continue() }
        tx.oncomplete = () => { db.close(); resolve(out) }
      }
    })
    const raw = localStorage.getItem('ax-coaching-platform:depth:onboarding')
    const parsed = raw ? JSON.parse(raw) : null
    const business = parsed ? JSON.stringify({ stages: parsed.stages, checkpoints: parsed.checkpoints, results: parsed.results }) : null
    return { onboardingRaw: raw, business, mode: parsed?.mode, managementPath: parsed?.managementPath, photos: await readAll('ax-coaching-platform-depth', 'photo-assets'), works: await readAll('ax-coaching-platform-depth-work', 'records') }
  })
}

// 실제 브라우저 확대: 임시 프로필의 Chromium 기본 페이지 확대 설정(Ctrl + 로 바꾸는 것과 같은 HostZoom 값)을 zoom 배율로 두고 연다.
// 뷰포트 에뮬레이션이 아니라 창 크기(width×height)는 그대로이고 CSS 폭·devicePixelRatio가 확대 배율만큼 바뀐다.
async function openZoomed(zoom, width, height) {
  const fs = require('fs')
  const dir = fs.mkdtempSync(path.join(require('os').tmpdir(), 'depth-zoom-'))
  fs.mkdirSync(path.join(dir, 'Default'))
  fs.writeFileSync(path.join(dir, 'Default', 'Preferences'), JSON.stringify({ partition: { default_zoom_level: { x: Math.log(zoom) / Math.log(1.2) } } }))
  const context = await chromium.launchPersistentContext(dir, { executablePath: EXE, headless: true, viewport: null, args: ['--window-size=' + width + ',' + height] })
  const page = context.pages()[0] || await context.newPage()
  const issues = []
  page.on('pageerror', (e) => issues.push('pageerror: ' + e.message))
  // 저장소를 채우려고 연 SVG 문서(/depth-symbol.svg)에 Chromium이 요청하는 /favicon.ico 404는 앱 오류가 아니라 제외한다(앱은 SVG 아이콘을 선언).
  page.on('console', (m) => { if (m.type() === 'error' && !/\/favicon\.ico$/.test(m.location().url || '')) issues.push('console: ' + m.text().slice(0, 200)) })
  const close = async () => { await context.close(); fs.rmSync(dir, { recursive: true, force: true }) }
  return { context, page, issues, close }
}

async function settle(page, ms = 350) {
  await page.waitForLoadState('domcontentloaded')
  await page.waitForTimeout(ms)
}

const pathOf = (page) => { const u = new URL(page.url()); return decodeURIComponent(u.pathname + u.search) }

module.exports = { BASE, ORIGINAL, KEY, OUT, launch, open, openZoomed, seed, storageSnapshot, settle, pathOf }
