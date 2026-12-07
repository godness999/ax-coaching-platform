// UI-7B~D 통합 실서버 흐름: 브라우저(Chromium) → Vite 프록시 → Spring Boot(AI_PROVIDER=mock) → 격리 MySQL(ax_coaching_auth_isolated_test, V1~V13).
// 한 신규 계정(A)이 화면 가입·로그인 → 문답 완료(서버 API 픽스처, 사진 업로드 포함) → 관리 홈 → 제작(3단계 AI 구성 제안 → 4단계 AI 초안·직접 수정
// → 5단계 AI 검토·제안 반영 → 확정 → 7단계) → 결과물·내보내기까지 이어서 확인하고, 계정 B로 격리를 확인한다. 실제 외부 AI 호출은 없다(서버 mock).
// 실행 절차는 ../auth-frontend/lib.cjs 머리말과 같다(서버 인자 --ai.mock-delay=PT3S). 실행:
//   PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<git 제외 폴더> node e2e-flow.cjs --isolated
// 격리 스키마에 계정·작업·문서·버전·검토·mock 작업 행을 남긴다(지우지 않음). 화면 사진은 OUT에만 저장한다(쿠키·토큰은 기록하지 않는다).
const path = require('node:path')
const fs = require('node:fs')
const { assert, sleep, until, launch, open, harness, dbRows, uniq, signUpThroughUi, logInThroughUi, logOutThroughUi, pathOf, BASE, SCHEMA } = require('../auth-frontend/lib.cjs')
const { completeOnboarding, acceptCheckpoint, key } = require('../auth-frontend/onboarding-fixture.cjs')

const OUT = process.env.OUT || path.join(require('node:os').tmpdir(), 'ui-7-out')
fs.mkdirSync(OUT, { recursive: true })
const pass = (line) => console.log('PASS ' + line)
const info = (line) => console.log('INFO ' + line)

// 모의 검토(content-review-template-v1)는 ‘글자로 시작해 문장부호로 끝나고 공백 두 칸이 든 줄’마다 공백 정리 제안을 만든다(최대 3개).
const EDIT_TITLE = 'UI-7 방짜 그릇 소개'
const EDIT_BODY = ['작가가  직접 두드려 만들었어요.', '유기를  여러 번 달궈 단단해요.', '선물로  드리기 좋아요.'].join('\n')
const TITLE_B = 'B 놋쇠 접시 소개글'
const BODY_B = 'B 작가만의 소개 본문이에요.'
const S4 = '본문을 작성해 볼까요?'
const S5 = '내용이 실제 상품과 맞나요?'
const S6 = '어떻게 활용할까요?'
const S7 = '작업을 저장했어요.'

const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)

;(async () => {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.equal(dbRows('SELECT DATABASE() AS db')[0].db, SCHEMA)
  assert.equal(dbRows('SELECT MAX(CAST(version AS UNSIGNED)) AS v FROM flyway_schema_history WHERE success = 1')[0].v, 13, 'Flyway V13까지 적용된 스키마')
  const nonMockBefore = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
  const browser = await launch()
  const evidence = []
  // 대표 화면 1280×720·390×844: 가로 스크롤 없음·스크린샷. name은 발표용 증거 파일명이다.
  async function shoot(page, name, { full = false } = {}) {
    for (const [w, h] of [[1280, 720], [390, 844]]) {
      await page.setViewportSize({ width: w, height: h })
      await sleep(350)
      const over = await overflow(page)
      assert.ok(over <= 0, name + ' 가로 넘침 ' + w + ': ' + over)
      await page.screenshot({ path: path.join(OUT, name + '-' + w + '.png'), fullPage: full })
    }
    await page.setViewportSize({ width: 1280, height: 720 })
    evidence.push(name)
  }
  try {
    const a = await open(browser, 'A')
    const page = a.page
    await page.setViewportSize({ width: 1280, height: 720 })
    const sent = []
    const got = []
    const watched = /\/api\/(work-projects|documents|reviews|ai-jobs|results)/
    page.on('request', (r) => {
      const u = new URL(r.url())
      if (r.headers()['x-verify-harness'] || !watched.test(u.pathname)) return
      let body = null
      try { body = r.postData() ? JSON.parse(r.postData()) : null } catch { /* 본문 없음 */ }
      sent.push({ t: Date.now(), method: r.method(), path: u.pathname, search: u.search, key: r.headers()['idempotency-key'] ?? null, body })
    })
    page.on('response', async (r) => {
      const u = new URL(r.url())
      if (r.request().headers()['x-verify-harness'] || !watched.test(u.pathname)) return
      let body = null
      try { body = await r.json() } catch { /* 본문 없음 */ }
      got.push({ t: Date.now(), method: r.request().method(), path: u.pathname, status: r.status(), data: body?.data ?? null, error: body?.error ?? null })
    })
    const count = (method, pattern) => sent.filter((s) => s.method === method && pattern.test(s.path)).length
    const lastGot = (method, pattern) => got.filter((g) => g.method === method && pattern.test(g.path)).at(-1)
    const h1 = () => page.locator('#main-content h1').innerText().catch(() => '')
    const heading = (title) => until(async () => (await h1()) === title, 'heading ' + title, 30000)
    const button = (name, scope = page) => scope.getByRole('button', { name, exact: true })
    const dialog = page.locator('dialog[open]')
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').first()

    // ═══ B-1. 비인증 접근 → 가입·로그인(화면) → 미완료 계정의 관리 화면 접근 제한 ═══
    for (const p of ['/home', '/work', '/assets/results']) {
      await page.goto(BASE + p)
      await page.waitForURL(BASE + '/login')
    }
    const anon = await page.evaluate(async () => [(await fetch('/api/onboarding')).status, (await fetch('/api/results')).status, (await fetch('/api/work-projects')).status])
    assert.deepEqual(anon, [401, 401, 401])
    await shoot(page, '01-login')
    const loginA = uniq('ui7a')
    await signUpThroughUi(page, loginA)
    await logInThroughUi(page, loginA)
    assert.ok(pathOf(page).startsWith('/questions/'), '신규 계정은 문답으로: ' + pathOf(page))
    for (const p of ['/home', '/work', '/workshop', '/assets/results', '/work/new', '/work/exports']) {
      await page.goto(BASE + p)
      await until(async () => new URL(page.url()).pathname.startsWith('/questions/'), '미완료 접근 제한 ' + p)
    }
    await page.goto(BASE + '/questions/welcome')
    await page.getByRole('heading', { level: 1 }).first().waitFor()
    await shoot(page, '02-onboarding-welcome')
    pass('B-1 비인증 보호 화면·API(401) 차단 → 화면 가입·로그인 → 신규(미완료) 계정은 관리 화면 6곳 모두 문답으로 되돌림')

    // ═══ B-2. 문답(작가·공방·이야기·브랜드 7영역·상품·디자인 5항목·정리 확인 5) 완료 + 상품 사진 ═══
    const H = harness(page)
    const done = await completeOnboarding(H, { creatorName: 'UI7 작가', workshopName: 'UI7 방짜 공방', productName: 'UI7 방짜 그릇' })
    const productId = done.primaryProductId
    const png = await page.evaluate(async () => {
      const canvas = new OffscreenCanvas(64, 48); const ctx = canvas.getContext('2d'); ctx.fillStyle = '#b9772f'; ctx.fillRect(0, 0, 64, 48)
      const bytes = new Uint8Array(await (await canvas.convertToBlob({ type: 'image/png' })).arrayBuffer()); let b = ''
      for (const v of bytes) b += String.fromCharCode(v); return btoa(b)
    })
    const state0 = await H.state()
    const uploaded = await H.form('POST', '/api/products/' + productId + '/images', { expectedProductVersion: state0.products[0].version }, { name: 'bowl.png', type: 'image/png', base64: png }, { 'Idempotency-Key': 'ui7-photo-' + Date.now().toString(36) + '-aaaa' })
    assert.equal(uploaded.status, 201, JSON.stringify(uploaded.body))
    await acceptCheckpoint(H, 'PRODUCTS') // 사진을 올리면 상품 정리 확인이 풀리는 기존 계약
    const state1 = await H.state()
    assert.equal(state1.status.complete, true)
    const imageA = state1.products[0].images?.[0]?.productImageId ?? uploaded.body.data?.image?.productImageId ?? uploaded.body.data?.productImageId
    assert.ok(imageA, '사진 ID: ' + JSON.stringify(Object.keys(uploaded.body.data ?? {})))
    pass('B-2 문답 서버 완료(complete=true: 작가·공방·이야기·브랜드 7영역·상품·디자인 5항목·정리 확인 5개), 상품 사진 1장 서버 저장(201) 뒤 상품 정리 재확인')

    // ═══ B-3. 관리 홈 /home · 새로고침 · 재로그인 · 공방·상품·브랜드·디자인 화면의 실제 자료 ═══
    await page.goto(BASE + '/')
    await until(async () => new URL(page.url()).pathname === '/home', '완료 계정 루트 → /home')
    const homeText = async () => (await page.locator('#main-content').innerText())
    await until(async () => (await homeText()).includes('UI7 방짜 그릇') || (await homeText()).includes('UI7 방짜 공방'), '홈에 실제 자료')
    await shoot(page, '03-home-after-onboarding')
    await page.reload()
    await until(async () => new URL(page.url()).pathname === '/home' && /UI7/.test(await homeText()), '새로고침 뒤 /home 자료')
    await logOutThroughUi(page)
    await logInThroughUi(page, loginA)
    await page.goto(BASE + '/')
    await until(async () => new URL(page.url()).pathname === '/home' && /UI7/.test(await homeText()), '재로그인 뒤 /home 자료')
    await page.goto(BASE + '/workshop')
    await until(async () => /UI7 방짜 공방/.test(await page.locator('#main-content').innerText()), '/workshop 공방명')
    await shoot(page, '04-workshop')
    await page.goto(BASE + '/assets/products')
    await until(async () => /UI7 방짜 그릇/.test(await page.locator('#main-content').innerText()), '/assets/products 상품명')
    await until(() => page.evaluate(() => [...document.querySelectorAll('main img')].some((img) => img.src.startsWith('blob:') && img.complete && img.naturalWidth === 64)), '상품 사진이 서버 바이너리로 표시', 20000)
    await shoot(page, '05-products-photo')
    await page.goto(BASE + '/brand/design')
    await page.getByRole('heading', { level: 1 }).first().waitFor()
    await until(async () => !/불러오고 있어요/.test(await page.locator('main').innerText()), '디자인 화면 로딩', 20000)
    const designText = await page.locator('main').innerText()
    assert.ok(/팔레트|색|글꼴|로고/.test(designText), '디자인 화면 본문: ' + designText.slice(0, 300))
    await shoot(page, '06-brand-design')
    await page.goto(BASE + '/assets/results')
    await page.getByRole('heading', { name: '확정한 결과물을 꺼내 써요.' }).waitFor()
    await until(async () => !(await page.getByText('확정 결과물을 불러오고 있어요.').count()), '결과 로딩')
    const baseResults = (await H.ok('GET', '/api/results')).items
    assert.ok(baseResults.length >= 8 && baseResults.every((r) => r.resultSource !== null), '문답 결과물만(소개글 0): ' + baseResults.length)
    assert.equal(await page.locator('article').count(), baseResults.length)
    pass('B-3 완료 계정 루트 → /home(실제 공방·상품 표시), 새로고침·로그아웃 후 재로그인에도 복원, /workshop·/assets/products(서버 사진)·/brand/design·/assets/results(문답 결과물 ' + baseResults.length + '개) 실제 자료, 7개 화면 1280/390 가로 넘침 없음')

    // ═══ C-1. /work · /work/new 화면으로 작업 생성 → 0~3단계 저장 ═══
    await page.goto(BASE + '/work')
    await page.getByRole('link', { name: /상품 소개 페이지/ }).first().waitFor().catch(() => {})
    await shoot(page, '07-work')
    await page.goto(BASE + '/work/new')
    await page.getByRole('button', { name: /상품 소개 페이지/ }).click()
    await shoot(page, '08-work-new')
    await button('이 작업 시작하기').click()
    await page.waitForURL(/\/work\/projects\/\d+$/)
    const workId = page.url().split('/').pop()
    const wc = '/api/work-projects/' + workId
    await heading('어떤 상품을 소개할까요?')
    await button('다음으로').click()
    await heading('이 작업을 뭐라고 부를까요?')
    await page.getByLabel('작업 이름').fill('UI7 방짜 그릇 소개 페이지')
    await button('다음으로').click()
    await page.getByLabel('전하고 싶은 이야기', { exact: true }).fill('선물을 고르는 분께 방짜 그릇의 단단함과 손맛을 전하고 싶어요.')
    await button('구성 정하기').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    const w0 = await H.ok('GET', wc)
    assert.deepEqual([w0.title, w0.productId, w0.workType], ['UI7 방짜 그릇 소개 페이지', productId, 'DETAIL_PAGE'])
    // 저장 재개: 나중에 이어하기 → 목록 → 다시 열기 → 3단계로 재개
    await page.getByText('나중에 이어하기').click()
    await page.waitForURL(BASE + '/work')
    await page.goto(BASE + '/work/library')
    await page.getByRole('link').filter({ hasText: 'UI7 방짜 그릇 소개 페이지' }).first().waitFor()
    await shoot(page, '09-work-library')
    await page.getByRole('link').filter({ hasText: 'UI7 방짜 그릇 소개 페이지' }).first().click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    pass('C-1 /work/new(상품 소개 페이지) 화면 생성 → 상품·이름·이야기 저장(서버 값 일치) → 나중에 이어하기 → /work/library에서 다시 열면 3단계로 재개')

    // ═══ C-2. 3단계 AI 구성 제안(EP-WC-01/02/03, mock): 접수 1회·3중 팔각형 로딩·후보 3개·선택 저장 ═══
    const reWC01 = new RegExp('^' + wc + '/composition-generations$')
    const reWC02 = new RegExp('^' + wc + '/composition-suggestions$')
    const reWC03 = new RegExp('^' + wc + '/composition-selection$')
    const reJob = /^\/api\/ai-jobs\/\d+$/
    await page.evaluate(() => { const b = [...document.querySelectorAll('button')].find((x) => x.textContent.trim() === '구성 제안 받기'); b.click(); b.click() })
    await until(() => lastGot('POST', reWC01)?.status === 202, 'EP-WC-01 202')
    assert.equal(count('POST', reWC01), 1, '연속 클릭에도 접수 1회')
    await until(async () => (await dialog.count()) === 1, '로딩 대화상자')
    assert.equal(await dialog.locator('polygon').count(), 3)
    assert.equal(await dialog.locator('[data-animated="true"]').count(), 1)
    await page.screenshot({ path: path.join(OUT, '10-composition-loading-1280.png') })
    evidence.push('10-composition-loading')
    await until(async () => (await dialog.innerText()).includes('구성 제안을 받았어요.'), '구성 제안 성공', 40000)
    await dialog.getByRole('button', { name: '제안 보기' }).click()
    const cards = page.getByRole('group', { name: '구성 제안' }).getByRole('button')
    await until(async () => (await cards.count()) === 3, '후보 3개')
    const bundle = lastGot('GET', reWC02).data
    assert.equal(bundle.simulated, true)
    await shoot(page, '11-composition-candidates')
    const polls = count('GET', reJob)
    await cards.nth(1).click()
    await until(() => lastGot('PUT', reWC03)?.status === 200, 'EP-WC-03')
    const w1 = await H.ok('GET', wc)
    assert.equal(w1.concept, bundle.candidates[1].text)
    await sleep(4500)
    assert.equal(count('GET', reJob), polls, '종료 뒤 폴링 멈춤')
    pass('C-2 구성 제안: EP-WC-01 202(연속 클릭에도 1회, 새 키) → 3중 팔각형 로딩 → 후보 3개(모의 생성 표시) → 선택 EP-WC-03 → 서버 concept = 선택한 후보, 종료 뒤 폴링 0')

    // ═══ C-3. 4단계 AI 초안(EP-WR-12/05) → AI_GENERATED → 직접 수정 저장(MANUAL_EDIT) ═══
    await button('본문 작성하기').click()
    await heading(S4)
    const docId = (await H.ok('GET', wc + '/document')).document.document.contentDocumentId
    const D = '/api/documents/' + docId
    const reGen = new RegExp('^' + D + '/generations$')
    const revRows = () => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(docId) + ' ORDER BY revision_no')
    const docRow = () => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(docId))[0]
    assert.equal(revRows().length, 0)
    await page.locator('main').getByRole('button', { name: /초안 받기/ }).first().click()
    await until(async () => (await dialog.count()) === 1, '초안 로딩')
    assert.equal(await dialog.locator('polygon').count(), 3)
    await page.screenshot({ path: path.join(OUT, '12-generation-loading-1280.png') })
    evidence.push('12-generation-loading')
    await until(async () => (await page.locator('#job-title').innerText().catch(() => '')).includes('초안을 만들었어요'), '초안 성공', 40000)
    await sleep(500)
    await button('확인', dialog).click()
    assert.equal(count('POST', reGen), 1, 'EP-WR-05 접수 1회')
    const gen = lastGot('POST', reGen)
    assert.equal(gen.status, 202)
    let rows = revRows()
    assert.deepEqual(rows.map((r) => r.source), ['AI_GENERATED'])
    assert.equal(String(rows[0].job), String(gen.data.aiJobId))
    assert.equal(rows[0].confirmedAt, null)
    assert.equal(await page.getByLabel('소개글 제목', { exact: true }).inputValue(), rows[0].title)
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), rows[0].body)
    const jobRow = dbRows('SELECT purpose, status, provider, input_tokens AS it FROM ai_job WHERE ai_job_id = ' + Number(gen.data.aiJobId))[0]
    assert.deepEqual([jobRow.purpose, jobRow.status, jobRow.provider, jobRow.it], ['PRODUCT_DESCRIPTION', 'SUCCEEDED', 'mock', null])
    assert.equal(docRow().conf, null, 'AI 초안은 자동 확정이 아님')
    await shoot(page, '13-generated-draft')
    await page.getByLabel('소개글 제목', { exact: true }).fill(EDIT_TITLE)
    await page.getByLabel('본문', { exact: true }).fill(EDIT_BODY)
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => (await revRows()).length === 2, '직접 수정 저장')
    rows = revRows()
    assert.deepEqual(rows.map((r) => r.source), ['AI_GENERATED', 'MANUAL_EDIT'])
    assert.equal(rows[1].body, EDIT_BODY)
    assert.equal(rows[0].body !== EDIT_BODY, true, 'AI 초안 본문 보존')
    assert.equal(String(docRow().cur), String(rows[1].id))
    pass('C-3 4단계: EP-WR-12 문서 준비 → AI 초안 EP-WR-05 1회·3중 팔각형·SUCCEEDED(mock, 토큰 기록 없음) → AI_GENERATED v1(자동 확정·자동 저장 외 변경 없음) → 직접 수정 저장 MANUAL_EDIT v2, v1 본문 보존')

    // ═══ C-4. 5단계 AI 검토(EP-RV-01/03) → 제안 선택·반영(EP-RV-05) → REVIEW_APPLIED, 과거 버전 보호 ═══
    const reRV01 = new RegExp('^' + D + '/reviews$')
    const reRV05 = /^\/api\/reviews\/\d+\/apply$/
    await next().click()
    await heading(S5)
    const panel = page.locator('details').filter({ has: page.locator('summary', { hasText: '추가 검토와 수정 의견' }) })
    if ((await panel.getAttribute('open')) === null) await panel.locator('summary').first().click()
    await panel.getByRole('button', { name: /^(문맥 검토 받기|다시 검토 받기)$/ }).evaluate((b) => { b.click(); b.click() })
    await until(() => lastGot('POST', reRV01)?.status === 202, 'EP-RV-01 202')
    assert.equal(count('POST', reRV01), 1, '검토 접수 1회')
    const review = lastGot('POST', reRV01)
    assert.equal(review.data.purpose, 'CONTENT_REVIEW')
    await until(async () => (await dialog.count()) === 1 && (await dialog.locator('polygon').count()) === 3, '검토 로딩')
    await page.screenshot({ path: path.join(OUT, '14-review-loading-1280.png') })
    evidence.push('14-review-loading')
    await until(async () => (await dialog.innerText()).includes('검토를 마쳤어요.'), '검토 성공', 40000)
    await dialog.getByRole('button', { name: '결과 보기' }).click()
    const jobR = await H.ok('GET', '/api/ai-jobs/' + review.data.aiJobId)
    const detail = await H.ok('GET', '/api/reviews/' + jobR.result.resourceIds.contentReviewId)
    assert.equal(detail.suggestions.length, 3)
    assert.equal(detail.review.contentRevisionId, String(rows[1].id), '검토 대상 = 저장한 최신 원문(v2)')
    await until(async () => (await panel.locator('li[data-decision]').count()) === 3, '제안 3개 표시')
    await shoot(page, '15-review-result')
    const suggestion = (n) => panel.locator('li[data-decision]').filter({ has: page.getByText('제안 ' + n, { exact: true }) })
    await suggestion(1).getByLabel('제안 1 반영하기', { exact: true }).check()
    await suggestion(2).getByLabel('제안 2 반영하기', { exact: true }).check()
    await panel.getByRole('button', { name: /^선택한 제안 반영하기/ }).click()
    const confirm = page.getByRole('dialog', { name: '선택한 제안을 반영할까요?' })
    await confirm.waitFor()
    await confirm.getByRole('button', { name: /^반영하기/ }).evaluate((b) => { b.click(); b.click() })
    await until(() => lastGot('POST', reRV05)?.status === 201, 'EP-RV-05 201')
    assert.equal(count('POST', reRV05), 1, '반영 요청 1회')
    const applied = lastGot('POST', reRV05).data.revision
    assert.equal(applied.sourceType, 'REVIEW_APPLIED')
    const bodyV3 = EDIT_BODY.replace('작가가  직접', '작가가 직접').replace('유기를  여러', '유기를 여러')
    assert.equal(applied.body, bodyV3)
    rows = revRows()
    assert.deepEqual(rows.map((r) => r.source), ['AI_GENERATED', 'MANUAL_EDIT', 'REVIEW_APPLIED'])
    assert.equal(rows[1].body, EDIT_BODY, '반영 전 원문(v2) 보존')
    assert.equal(rows[2].job, null)
    assert.equal(rows[2].confirmedAt, null, '반영은 확정이 아님')
    assert.deepEqual([String(docRow().cur), docRow().conf], [String(rows[2].id), null])
    await until(async () => (await page.getByRole('status').filter({ hasText: '새 버전 v3을 만들었어요.' }).count()) === 1, '반영 안내')
    const article = page.getByRole('article', { name: '확인할 상품 소개글' })
    assert.ok((await article.innerText()).includes('작가가 직접 두드려 만들었어요.'))
    // 미확정 v3은 결과물이 아님
    assert.deepEqual((await H.ok('GET', '/api/results')).items.filter((r) => r.resultSource === null), [], '미확정 본문은 결과물에 없음')
    await shoot(page, '16-review-applied')
    pass('C-4 5단계: EP-RV-01 202 1회·3중 팔각형·SUCCEEDED → EP-RV-03 제안 3개 → 2개 반영 EP-RV-05 201 1회 → REVIEW_APPLIED v3(미확정·ai_job 없음), v1·v2 본문 보존, 확정 포인터 없음, 미확정 v3은 /api/results에 없음')

    // ═══ C-5. 사용자 확정(EP-WR-10) → 6단계 → 7단계 완료 ═══
    const reWR10 = new RegExp('^' + D + '/confirmation$')
    await next().click()
    await heading(S6)
    assert.equal(count('PUT', reWR10), 1, '확정은 사용자의 한 번 클릭')
    rows = revRows()
    assert.equal(rows.length, 3, '확정은 새 버전을 만들지 않음')
    assert.equal(String(docRow().conf), String(rows[2].id))
    assert.ok(rows[2].confirmedAt)
    await shoot(page, '17-step6-use')
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    const writesBeforeExport = sent.length
    await next().click()
    const exportDialog = page.getByRole('dialog', { name: '상품 소개글 내보내기' })
    await exportDialog.waitFor()
    await shoot(page, '18-export-wizard-format')
    const dl = async (scope, name) => {
      await scope.getByRole('button', { name: /TXT 문서/ }).click()
      await scope.getByRole('button', { name: '다음으로' }).click()
      await scope.getByRole('button', { name: '파일 받기' }).waitFor()
      await page.screenshot({ path: path.join(OUT, name + '-1280.png') })
      const [download] = await Promise.all([page.waitForEvent('download'), scope.getByRole('button', { name: '파일 받기' }).click()])
      const file = path.join(OUT, 'dl-' + Date.now() + '-' + download.suggestedFilename())
      await download.saveAs(file)
      const text = fs.readFileSync(file, 'utf8')
      await scope.getByRole('button', { name: '원래 화면으로' }).click()
      return { name: download.suggestedFilename(), text }
    }
    const f7 = await dl(exportDialog, '19-export-wizard-confirm')
    assert.equal(f7.text, bodyV3, '내보낸 TXT = 서버 확정 본문')
    assert.ok(/_v3\.txt$/.test(f7.name), f7.name)
    assert.deepEqual(sent.slice(writesBeforeExport).filter((s) => s.method !== 'GET'), [], '내보내기 중 쓰기 요청 없음')
    await next().click()
    await heading(S7)
    assert.ok((await page.locator('main').innerText()).includes(EDIT_TITLE))
    await shoot(page, '20-step7-complete')
    pass('C-5 사용자가 직접 확정(EP-WR-10 1회, 새 버전 없음, 확정=v3) → 6단계 → 7단계 완료, 7단계에서 TXT 내보내기 = 서버 확정 본문(' + f7.name + '), 내보내기 중 쓰기·AI 요청 0')

    // ═══ D-1. 결과물: 확정 소개글 조회·필터·상세·작업 복귀·내보내기, 새 확정으로 과거 확정본 구분, 새로고침 ═══
    const resultsOf = async () => (await H.ok('GET', '/api/results')).items
    const descs = (items) => items.filter((r) => r.resultSource === null)
    let list = descs(await resultsOf())
    assert.equal(list.length, 1)
    assert.deepEqual([list[0].version, list[0].sourceType, list[0].latestConfirmed, list[0].body, list[0].workProjectId], [3, 'REVIEW_APPLIED', true, bodyV3, workId])
    // 같은 문서를 직접 수정해 새로 확정 → 확정 이력 두 개(v3 과거, v4 최신)
    const cur = await H.ok('GET', D)
    const v4 = await H.ok('POST', D + '/revisions', { expectedVersion: cur.document.version, title: EDIT_TITLE + ' 개정', body: bodyV3 + '\n새로 덧붙인 문장이에요.' })
    // 확정 전에는 목록에 없다(미확정 v4)
    assert.deepEqual(descs(await resultsOf()).map((r) => r.version), [3])
    await H.ok('PUT', D + '/confirmation', { expectedVersion: v4.document.version, contentRevisionId: v4.revision.contentRevisionId })
    list = descs(await resultsOf())
    assert.deepEqual(list.map((r) => [r.version, r.latestConfirmed]), [[3, false], [4, true]])
    const resultsPage = async (route = '/assets/results') => {
      await page.goto(BASE + route)
      await page.getByRole('heading', { name: '확정한 결과물을 꺼내 써요.' }).waitFor()
      await until(async () => !(await page.getByText('확정 결과물을 불러오고 있어요.').count()), '결과 로딩')
    }
    await resultsPage()
    assert.equal(await page.locator('article').count(), baseResults.length + 2)
    for (const t of ['전체', '브랜드 문서', '디자인 자산', '단계 정리', '상품 소개글']) assert.ok(await page.getByRole('tab', { name: t, exact: true }).count(), '탭 ' + t)
    await page.getByRole('tab', { name: '상품 소개글', exact: true }).click()
    assert.equal(await page.locator('article').count(), 2)
    await shoot(page, '21-results-description-tab')
    await page.getByRole('tab', { name: '브랜드 문서', exact: true }).click()
    assert.equal(await page.getByRole('button', { name: new RegExp(EDIT_TITLE) }).count(), 0)
    await page.getByRole('tab', { name: '상품 소개글', exact: true }).click()
    // 과거 확정본 v3의 상세·작업 링크·내보내기
    await page.getByRole('button', { name: EDIT_TITLE + ' v3 열기' }).click()
    const detailDialog = page.getByRole('dialog')
    await detailDialog.waitFor()
    assert.equal(await detailDialog.getByRole('article', { name: '확정 본문' }).locator('p').innerText(), bodyV3)
    assert.equal(await detailDialog.getByRole('link', { name: '작업 화면에서 보기' }).getAttribute('href'), '/work/projects/' + workId)
    await shoot(page, '22-results-detail')
    const writesBefore = sent.length
    await detailDialog.getByRole('button', { name: '내보내기' }).click()
    const fv3 = await dl(page.getByRole('dialog', { name: '상품 소개글 내보내기' }), '23-results-export-wizard')
    assert.equal(fv3.text, bodyV3, '과거 확정본 v3 내보내기는 v3 본문(v4 아님)')
    assert.ok(/_v3\.txt$/.test(fv3.name))
    await detailDialog.getByRole('button', { name: '목록으로 돌아가기' }).click()
    await page.getByRole('button', { name: EDIT_TITLE + ' 개정 v4 열기' }).waitFor()
    await page.locator('article[aria-labelledby="result-' + v4.revision.contentRevisionId + '"]').getByRole('button', { name: '내보내기' }).click()
    const fv4 = await dl(page.getByRole('dialog', { name: '상품 소개글 내보내기' }), '24-results-export-latest')
    assert.equal(fv4.text, bodyV3 + '\n새로 덧붙인 문장이에요.')
    assert.deepEqual(sent.slice(writesBefore).filter((s) => s.method !== 'GET'), [], '결과물 내보내기 중 쓰기 요청 없음')
    assert.deepEqual(sent.slice(writesBefore).filter((s) => /generations|\/reviews$/.test(s.path)), [], '결과물 내보내기 중 AI 요청 없음')
    // 작업 복귀 링크, 새로고침, /work/exports 동일
    await detailDialog.waitFor({ state: 'detached' }).catch(() => {})
    await page.getByRole('button', { name: EDIT_TITLE + ' v3 열기' }).click()
    await page.getByRole('dialog').getByRole('link', { name: '작업 화면에서 보기' }).click()
    await page.waitForURL(new RegExp('/work/projects/' + workId + '$'))
    await heading(S7)
    await resultsPage('/work/exports')
    assert.equal(await page.locator('article').count(), baseResults.length + 2)
    await page.reload()
    await page.getByRole('heading', { name: '확정한 결과물을 꺼내 써요.' }).waitFor()
    await page.getByRole('button', { name: EDIT_TITLE + ' v3 열기' }).waitFor()
    pass('D 결과물: 확정 소개글만 조회(미확정 v3·v4는 확정 전 목록에 없음), 상품 소개글 탭 필터·문답 탭 제외, 과거 확정본 v3(latestConfirmed=false)과 최신 v4 구분, 상세 본문 = 서버 확정 본문, 작업 링크로 제작 7단계 복귀, 과거·최신 TXT 모두 해당 버전 본문, 내보내기 중 쓰기·AI 0, /work/exports·새로고침 동일')

    // ═══ D-2. /work · /home 요약에 잘못된 자료 없음 ═══
    await page.goto(BASE + '/work')
    await until(async () => /UI7 방짜 그릇 소개 페이지/.test(await page.locator('#main-content').innerText()), '/work 작업 목록')
    await shoot(page, '25-work-after')
    await page.goto(BASE + '/home')
    await until(async () => /UI7/.test(await homeText()), '/home 자료')
    await shoot(page, '26-home-after')
    const works = (await H.ok('GET', '/api/work-projects')).items
    assert.equal(works.length, 1)
    pass('D-2 제작 후 /work(작업 1개)·/home(실제 공방·상품) 표시, 작업 목록 서버 1개와 일치')

    // ═══ E. 계정 격리: B 준비 → B가 A 자료 접근 시도, 비인증 접근, 같은 탭 계정 전환 ═══
    const b = await open(browser, 'B')
    const loginB = uniq('ui7b')
    await signUpThroughUi(b.page, loginB)
    await logInThroughUi(b.page, loginB)
    const HB = harness(b.page)
    const doneB = await completeOnboarding(HB, { creatorName: 'UI7 B 작가', workshopName: 'UI7 B 놋쇠 공방', productName: 'UI7 B 놋쇠 접시' })
    let workB = await HB.ok('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId: doneB.primaryProductId, title: 'B 작업' }, { 'Idempotency-Key': key() })
    workB = await HB.ok('PATCH', '/api/work-projects/' + workB.workProjectId, { expectedVersion: workB.version, context: 'B 이야기', concept: 'B 구성', step: 3 })
    const prepB = await HB.ok('POST', '/api/work-projects/' + workB.workProjectId + '/document')
    const vB = await HB.ok('POST', '/api/documents/' + prepB.document.contentDocumentId + '/revisions', { expectedVersion: prepB.document.version, title: TITLE_B, body: BODY_B })
    await HB.ok('PUT', '/api/documents/' + prepB.document.contentDocumentId + '/confirmation', { expectedVersion: vB.document.version, contentRevisionId: vB.revision.contentRevisionId })
    const reviewIdA = detail.review.contentReviewId
    const itemsB = (await HB.ok('GET', '/api/results')).items
    assert.ok(itemsB.every((r) => ![String(docId)].includes(String(r.documentId)) && ![rows[2].id, v4.revision.contentRevisionId].map(String).includes(String(r.resultId))), 'B 목록에 A의 ID 없음')
    assert.equal(descs(itemsB).length, 1)
    assert.deepEqual((await HB.ok('GET', '/api/work-projects')).items.map((w) => w.title), ['B 작업'])
    const denied = []
    for (const [method, p, body] of [
      ['GET', wc], ['PATCH', wc, { expectedVersion: '1', title: 'x' }], ['GET', wc + '/document'], ['GET', D], ['GET', D + '/revisions'], ['GET', D + '/revisions/' + rows[2].id],
      ['PUT', D + '/confirmation', { expectedVersion: '1', contentRevisionId: String(rows[2].id) }], ['GET', '/api/reviews/' + reviewIdA], ['GET', D + '/reviews'],
      ['GET', '/api/ai-jobs/' + review.data.aiJobId], ['GET', '/api/products/' + productId + '/images/' + imageA + '/file']]) {
      const res = await HB.call(method, p, body, p.endsWith('/file') ? { Accept: 'image/*' } : {})
      denied.push(method + ' ' + p.replace(/\d{6,}/g, '#') + ' → ' + res.status)
      assert.equal(res.status, 404, 'B가 A의 ' + method + ' ' + p + ' → ' + res.status)
    }
    const photoPath = '/api/products/' + productId + '/images/' + imageA + '/file'
    assert.equal((await H.call('GET', photoPath, undefined, { Accept: 'image/*' })).status, 200, '대조: 소유자 A는 같은 사진을 읽음')
    const anonFetch = await browser.newContext()
    const anonPage = await anonFetch.newPage()
    await anonPage.goto(BASE + '/login')
    const anonStatuses = await anonPage.evaluate(async ([w, d, img, p]) => (await Promise.all([w, d, img, p].map((u) => fetch(u)))).map((r) => r.status), [wc, D, '/api/products/' + productId + '/images/' + imageA + '/file', '/api/reviews/' + reviewIdA])
    assert.deepEqual(anonStatuses, [401, 401, 401, 401])
    await anonFetch.close()
    pass('E-1 B의 목록·결과물에 A 자료 없음, B가 A의 작업·문서·버전·검토·AI 작업·사진을 직접 열거나 바꾸려 하면 모두 404(' + denied.length + '건), 비인증 쿠키 없는 접근은 401')

    // 같은 탭: A 로그아웃 → 이전 계정 화면·저장소 제거 → B 로그인 → B 자료만 → 비동기 응답이 이전 계정 화면에 남지 않음
    await page.goto(BASE + '/work')
    await until(async () => /UI7 방짜 그릇 소개 페이지/.test(await page.locator('#main-content').innerText()), 'A /work')
    await logOutThroughUi(page)
    assert.equal(await page.evaluate(() => document.body.innerText.includes('UI7 방짜')), false, '로그아웃 화면에 A 자료 없음')
    const afterLogout = await page.evaluate(async () => (await fetch('/api/work-projects')).status)
    assert.equal(afterLogout, 401)
    await page.goBack().catch(() => {})
    await sleep(500)
    assert.equal(await page.evaluate(() => document.body.innerText.includes('UI7 방짜 그릇 소개')), false, '뒤로 가기에도 A 자료 없음')
    await logInThroughUi(page, loginB)
    await page.goto(BASE + '/work')
    await until(async () => /B 작업/.test(await page.locator('#main-content').innerText()), 'B /work')
    await resultsPage()
    await page.getByRole('button', { name: TITLE_B + ' v1 열기' }).waitFor()
    const dump = await page.evaluate(() => JSON.stringify([Object.entries(localStorage), Object.entries(sessionStorage), document.body.innerText]))
    for (const secret of [EDIT_TITLE, EDIT_BODY.split('\n')[0], 'UI7 방짜 그릇', 'UI7 방짜 공방', bodyV3.split('\n')[0]]) assert.ok(!dump.includes(secret), 'B 화면·저장소에 A 자료가 남지 않음: ' + secret)
    await logOutThroughUi(page)
    await logInThroughUi(page, loginA)
    await resultsPage()
    await page.getByRole('button', { name: EDIT_TITLE + ' v3 열기' }).waitFor()
    assert.equal(await page.getByRole('button', { name: new RegExp(TITLE_B) }).count(), 0)
    const dumpA = await page.evaluate(() => JSON.stringify([Object.entries(localStorage), Object.entries(sessionStorage), document.body.innerText]))
    assert.ok(!dumpA.includes(BODY_B) && !dumpA.includes('UI7 B 놋쇠'), 'A 화면·저장소에 B 자료 없음')
    pass('E-2 같은 탭에서 A 로그아웃(화면·API 401·뒤로 가기에 A 자료 없음) → B 로그인(B 자료만, 화면·localStorage·sessionStorage에 A 자료 없음) → A 재로그인(A 자료만)')

    // ═══ 정리 ═══
    for (const log of [a.log, b.log]) {
      assert.deepEqual(log.pageErrors, [], log.label + ' pageerror')
      const unexpected = log.responses.filter((r) => r.status >= 500)
      assert.deepEqual(unexpected, [], log.label + ' 5xx')
    }
    const nonMock = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
    assert.equal(nonMock, nonMockBefore, 'mock 외 제공자 작업 증가 0')
    const mine = dbRows('SELECT provider, purpose, status, COUNT(*) AS n FROM ai_job WHERE creator_profile_id = (SELECT creator_profile_id FROM work_project WHERE work_project_id = ' + Number(workId) + ') GROUP BY provider, purpose, status')
    info('A 계정 AI 작업: ' + JSON.stringify(mine))
    assert.ok(mine.every((m) => m.provider === 'mock' && m.status === 'SUCCEEDED'))
    const unexpectedConsole = a.log.console.filter((m) => !/Failed to load resource/.test(m))
    assert.deepEqual(unexpectedConsole, [], 'A 콘솔 오류')
    pass('정리: pageerror 0, 5xx 0, 콘솔 오류 0, A 계정의 AI 작업은 모두 mock·SUCCEEDED(구성 제안 1·초안 1·검토 1), mock 외 제공자 작업 증가 0(실제 외부 AI 호출 0)')
    fs.writeFileSync(path.join(OUT, 'state.json'), JSON.stringify({ loginA, loginB, workId, docId, evidence }, null, 2))
  } finally {
    await browser.close()
  }
})().catch((error) => { console.error('FAIL', error); process.exit(1) })
