// W1-4-5-B 실제 BAZE 상품 소개글 생성 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=baze) → 격리 MySQL(ax_coaching_isolated_test).
// 실제 외부 AI 요청은 화면의 '초안 받기' 한 번(EP-WR-05 1건 → 작업 1건 → BAZE Chat Completions 1회)뿐이다.
//  - 하네스는 생성 API(EP-WR-05)를 직접 부르지 않는다. 직접 호출은 읽기(GET)와 DB SELECT뿐이다.
//  - 실패·시간 초과·예외가 나도 버튼을 다시 누르거나 새 요청을 보내지 않고, 그 상태를 기록한 뒤 멈춘다(재검증은 별도 승인).
//  - 생성 성공 뒤의 흐름(새로고침·고쳐 저장·버전 기록·과거 버전 보기·확인·확정·6·7단계·TXT·목록·다시 열기)은 AI 호출이 없다.
// 실행 절차(live.cjs 머리말과 같고 서버만 baze):
//  1. backend에서 bootJar를 만든 뒤 루트 .env의 개발 DB_URL을 환경 변수로 덮어 격리 DB로 실행한다. HTTP 클라이언트 요청 줄 기록(헤더·본문 없음)을 켠다:
//     DB_URL="$TEST_DB_URL" DB_USERNAME="$TEST_DB_USERNAME" DB_PASSWORD="$TEST_DB_PASSWORD" PRODUCT_IMAGE_STORAGE_ROOT=<빈 전용 폴더>
//     java -Djdk.httpclient.HttpClient.log=requests -jar build/libs/<jar> --ai.provider=baze > <로그 파일>
//     (BAZE_API_KEY·BAZE_MODEL·BAZE_BASE_URL은 루트 .env 값을 그대로 쓴다. 키는 출력하지 않는다.)
//  2. frontend에서: node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5187 --strictPort
//  3. (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-baze.cjs --isolated --approved-one-call
// 격리 스키마에 작업·문서·버전·baze 작업 행을 검증 근거로 남긴다(지우지 않음). 같은 서버에 반복 실행하면 새 유료 호출이 생기므로 승인 없이 다시 실행하지 않는다.
const fs = require('node:fs/promises')
const { BASE, launch, open, assert, until, sleep, harness, recordApp, dbRows } = require('../server-products/common.cjs')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  if (!process.argv.includes('--approved-one-call')) throw new Error('실제 BAZE 호출 1회 승인을 받은 뒤 --approved-one-call로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  const unfinished = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE status IN ('PENDING','RUNNING')")[0].n
  assert.equal(unfinished, 0, '미완료 AI 작업이 있으면 워커가 함께 실행하므로 멈춘다')
  const before = {
    jobs: dbRows('SELECT COUNT(*) AS n, MAX(ai_job_id) AS maxId FROM ai_job')[0],
    nonMock: dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n,
    revs: dbRows('SELECT COUNT(*) AS n FROM content_revision')[0].n,
  }
  console.log('BEFORE', JSON.stringify(before))
  const browser = await launch()
  let clicked = false
  try {
    const { page } = await open(browser)
    page.setDefaultTimeout(20000)
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    const app = []
    recordApp(page, app)
    // 앱의 생성 접수 응답과 작업 조회(D-AI-01) 응답 상태를 시각과 함께 기록한다.
    const t0 = Date.now()
    const accepted = []
    const polls = []
    page.on('response', async r => {
      const u = new URL(r.url())
      if (r.request().headers()['x-verify-harness']) return
      try {
        if (r.request().method() === 'POST' && /\/api\/documents\/\d+\/generations$/.test(u.pathname)) accepted.push({ at: Date.now() - t0, status: r.status(), body: await r.json() })
        if (r.request().method() === 'GET' && /^\/api\/ai-jobs\/\d+$/.test(u.pathname)) polls.push({ at: Date.now() - t0, http: r.status(), status: (await r.json()).data?.status ?? null })
      } catch { /* 본문 없는 응답 */ }
    })
    const H = harness(page)
    const ok = (res, status) => { assert.equal(res.status, status, JSON.stringify(res.body)); return res.body.data }
    const button = (name, scope = page) => scope.getByRole('button', { name, exact: true })
    const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const titleField = () => page.getByLabel('소개글 제목', { exact: true })
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const status = () => page.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const mainText = () => page.locator('main').innerText()
    const saveNow = () => page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    const draft = () => page.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ })
    const jobDialog = () => page.locator('dialog[aria-labelledby="job-title"]')
    const jobTitle = async () => (await jobDialog().count()) ? page.locator('#job-title').innerText().catch(() => '') : ''
    const historyToggle = () => page.getByRole('button', { name: /^버전 기록 (보기|닫기)$/ })
    const historyText = () => page.locator('section[aria-label="버전 기록"]').innerText()
    const historyRows = () => page.locator('section[aria-label="버전 기록"] ol > li')
    const openHistory = async (confirmedOnly = false) => {
      if ((await historyToggle().innerText()) === '버전 기록 닫기') await historyToggle().click()
      await historyToggle().click()
      if (confirmedOnly) await button('확정 이력').click()
      await until(async () => !/버전 기록을 불러오고 있어요/.test(await historyText()), 'history loaded')
    }
    const exportDialog = () => page.getByRole('dialog', { name: '상품 소개글 내보내기' })
    const dialogText = () => exportDialog().innerText()
    const runExport = () => button('내보내기', exportDialog())
    const ready = () => until(async () => /내보낼 확정본/.test(await dialogText()) && !(await runExport().isDisabled()), 'export target ready')
    const closeExport = async () => { await page.keyboard.press('Escape'); await exportDialog().waitFor({ state: 'detached' }) }
    const openMore = async () => { const more = page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }); if ((await more.getAttribute('open')) === null) await more.locator('summary').click() }
    const writesOf = mark => app.slice(mark).filter(e => e.method !== 'GET')
    const generationPosts = () => app.filter(e => e.method === 'POST' && /\/generations$/.test(e.path))
    const docOf = async workId => ok(await H.json('GET', '/api/work-projects/' + workId + '/document'), 200)
    const docRow = id => dbRows('SELECT product_id AS productId, work_project_id AS workId, current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')
    const jobRowOf = id => dbRows('SELECT ai_job_id AS id, purpose, status, provider, model_name AS model, prompt_version AS prompt, error_code AS err, input_tokens AS it, output_tokens AS ot, created_at AS createdAt, started_at AS startedAt, finished_at AS finishedAt FROM ai_job WHERE ai_job_id = ' + Number(id))[0]

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다.')
    const productId = onboarding.primaryProductId
    const headsBefore = JSON.stringify(onboarding.resultHeads)
    const product = dbRows('SELECT name, material, size_description AS sizeDescription, CAST(price AS CHAR) AS price, production_method AS productionMethod, description FROM product WHERE product_id = ' + Number(productId))[0]
    console.log('PRODUCT', JSON.stringify({ productId, ...product }))
    console.log('PROFILE', JSON.stringify(dbRows('SELECT workshop_name AS workshopName, creator_name AS creatorName, work_field AS workField, representative_works AS representativeWorks, production_method AS productionMethod, region, activity_years AS activityYears FROM creator_profile')[0]))
    const stamp = Date.now().toString(36)

    // 화면으로 새 상품 소개 페이지 작업을 만들고 0~3단계를 저장한 뒤 4단계에 들어간다.
    const name = '실제 BAZE 검증 ' + stamp
    const story = '작은 구리판에 유약을 여러 번 올려 구운 칠보 브로치를, 매일 옷깃에 달 수 있는 선물로 소개하고 싶어요.'
    const concept = '소재와 색 → 굽는 과정 → 선물로 건네는 마음'
    await page.goto(BASE + '/work/new')
    await page.getByRole('button', { name: /상품 소개 페이지/ }).click()
    await button('이 작업 시작하기').click()
    await page.waitForURL(/\/work\/projects\/\d+$/)
    const workId = page.url().split('/').pop()
    await heading('어떤 상품을 소개할까요?')
    await button('다음으로').click()
    await heading('이 작업을 뭐라고 부를까요?')
    await page.getByLabel('작업 이름').fill(name)
    await button('다음으로').click()
    await page.getByLabel('전하고 싶은 이야기', { exact: true }).fill(story)
    await button('구성 정하기').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    await page.getByLabel('구성 방향').fill(concept)
    await button('본문 작성하기').click()
    await heading(step4)
    const work = ok(await H.json('GET', '/api/work-projects/' + workId), 200)
    assert.deepEqual({ title: work.title, context: work.context, concept: work.concept, step: work.step, productId: work.productId }, { title: name, context: story, concept, step: 3, productId })
    const detail = (await docOf(workId)).document
    assert.equal(detail.document.state, 'EMPTY')
    const docId = detail.document.contentDocumentId
    const row0 = docRow(docId)
    assert.deepEqual([String(row0.productId), String(row0.workId), row0.cur, row0.conf, String(row0.version)], [productId, workId, null, null, '0'], '격리 DB의 이 작업·상품 소속 빈 문서')
    console.log('WORK', JSON.stringify({ workId, docId, name, story, concept, docVersion: String(row0.version) }))
    assert.equal(generationPosts().length, 0)

    // ── 실제 생성: '초안 받기' 한 번 ──
    const mark = app.length
    const titles = []
    let sampling = true
    const sampler = (async () => { while (sampling) { const t = await jobTitle(); if (t && titles[titles.length - 1]?.t !== t) titles.push({ at: Date.now() - t0, t }); await sleep(50) } })()
    const clickAt = Date.now() - t0
    clicked = true
    await draft().click()
    await until(async () => accepted.length > 0, 'EP-WR-05 response', 70000)
    const post = writesOf(mark).filter(e => e.method === 'POST' && e.path === '/api/documents/' + docId + '/generations')
    assert.equal(post.length, 1, 'EP-WR-05 한 번')
    assert.ok(post[0].key, 'Idempotency-Key')
    const postBody = JSON.parse(post[0].body)
    console.log('ACCEPT', JSON.stringify({ http: accepted[0].status, request: postBody, idempotencyKeyLength: post[0].key.length }))
    assert.equal(accepted[0].status, 202)
    assert.equal(postBody.expectedVersion, String(row0.version), 'expectedVersion = 문서 version')
    const jobId = accepted[0].body.data.aiJobId
    // 종료까지 기다린다(BAZE_REQUEST_TIMEOUT 90s < 실행 제한 180s). 다시 요청하지 않는다.
    await until(async () => ['SUCCEEDED', 'FAILED', 'CANCELLED'].includes(jobRowOf(jobId).status), 'job terminal', 200000)
    const job = jobRowOf(jobId)
    console.log('JOB', JSON.stringify({ ...job, clickAtMs: clickAt }))
    console.log('SNAPSHOT', JSON.stringify(dbRows('SELECT CAST(input_snapshot AS CHAR) AS s FROM ai_job WHERE ai_job_id = ' + Number(jobId))[0].s))
    await until(async () => /초안을 만들었어요|초안을 만들지 못했어요|결과 적용을 중단했어요|최신 소개글을 불러오지 못했어요/.test(await jobTitle()), 'dialog terminal', 30000)
    await sleep(400)
    sampling = false
    await sampler
    console.log('DIALOG_TITLES', JSON.stringify(titles))
    console.log('POLLS', JSON.stringify(polls))
    const dialogBody = await jobDialog().innerText()
    console.log('DIALOG_TEXT', JSON.stringify(dialogBody))
    if (job.status !== 'SUCCEEDED') {
      console.log('STOP 실제 생성이 성공하지 않았다. 다시 요청하지 않고 멈춘다.')
      console.log('REVISIONS', JSON.stringify(revRows(docId).map(r => ({ no: r.no, source: r.source }))))
      console.log('GENERATION_POSTS', generationPosts().length)
      process.exitCode = 2
      return
    }
    assert.deepEqual({ purpose: job.purpose, provider: job.provider, prompt: job.prompt }, { purpose: 'PRODUCT_DESCRIPTION', provider: 'baze', prompt: 'product-description-baze-v1' })
    const jobDto = ok(await H.json('GET', '/api/ai-jobs/' + jobId + '?purpose=PRODUCT_DESCRIPTION'), 200)
    assert.equal(jobDto.simulated, false)
    assert.equal(jobDto.result.type, 'CONTENT_REVISION')
    await until(async () => /편집 칸에 새 초안을 채웠어요/.test(await jobDialog().innerText()), 'draft applied')
    assert.match(dialogBody + await jobDialog().innerText(), /AI 생성/)
    assert.doesNotMatch(await jobDialog().innerText(), /모의 생성/)
    assert.match(await jobDialog().innerText(), /사실을 확인한 글이 아니니/)
    const ai = revRows(docId)
    assert.equal(ai.length, 1)
    assert.deepEqual({ source: ai[0].source, job: String(ai[0].job) }, { source: 'AI_GENERATED', job: String(jobId) })
    assert.equal(String(jobDto.result.resourceIds.contentRevisionId), String(ai[0].id))
    assert.equal(String(docRow(docId).cur), String(ai[0].id))
    assert.ok(ai[0].title.length >= 1 && ai[0].title.length <= 100 && ai[0].body.length >= 1 && ai[0].body.length <= 3000, '길이 제한')
    console.log('AI_TITLE', JSON.stringify(ai[0].title))
    console.log('AI_BODY', JSON.stringify(ai[0].body))
    await button('확인', jobDialog()).click()
    assert.equal(await titleField().inputValue(), ai[0].title)
    assert.equal(await bodyField().inputValue(), ai[0].body)
    assert.equal(writesOf(mark).filter(e => e.path === '/api/documents/' + docId + '/revisions').length, 0, '반영은 EP-WR-08 없음')
    const pollsAtEnd = app.filter(e => e.method === 'GET' && e.path === '/api/ai-jobs/' + jobId).length
    await sleep(8000)
    assert.equal(app.filter(e => e.method === 'GET' && e.path === '/api/ai-jobs/' + jobId).length, pollsAtEnd, '종료 뒤 폴링 없음')
    console.log('PASS 생성: EP-WR-05 202·expectedVersion·Idempotency-Key → ai_job baze SUCCEEDED simulated=false → AI_GENERATED v1(aiJobId 일치) → 편집 칸 반영(EP-WR-08 없음) → 종료 뒤 폴링 멈춤')

    // ── 새로고침: 서버의 같은 글 ──
    await page.reload()
    await heading(step4)
    await until(async () => (await titleField().inputValue()) === ai[0].title, 'reload title')
    assert.equal(await bodyField().inputValue(), ai[0].body)
    assert.equal((await docOf(workId)).document.document.state, 'DRAFT')
    assert.equal(generationPosts().length, 1, '새로고침은 생성 요청을 보내지 않음')
    console.log('PASS 새로고침: 같은 제목·본문(서버 저장본)')

    // ── 고쳐 저장(MANUAL_EDIT v2, AI v1 보존) ──
    const title2 = ai[0].title + ' (작가 확인)'
    const body2 = ai[0].body + '\n\n작가가 직접 확인하고 덧붙인 문단이에요.'
    await titleField().fill(title2)
    await bodyField().fill(body2)
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'saved')
    let rows = revRows(docId)
    assert.deepEqual(rows.map(r => [r.no, r.source]), [[1, 'AI_GENERATED'], [2, 'MANUAL_EDIT']])
    assert.deepEqual([rows[0].title, rows[0].body, String(rows[0].job)], [ai[0].title, ai[0].body, String(jobId)], 'AI v1 그대로')
    assert.deepEqual([rows[1].title, rows[1].body, rows[1].job], [title2, body2, null])
    assert.equal(String(docRow(docId).cur), String(rows[1].id))
    console.log('PASS 고쳐 저장: MANUAL_EDIT v2, AI_GENERATED v1 보존')

    // ── 버전 기록(EP-WR-06)·과거 AI 버전 보기(EP-WR-07) ──
    await openHistory()
    assert.equal(await historyRows().count(), 2)
    const hist = await historyText()
    assert.match(hist, /AI 초안\(사실 확인 전\)/)
    assert.match(hist, /직접 작성·수정/)
    assert.match(hist, /현재 글/)
    const list = ok(await H.json('GET', '/api/documents/' + docId + '/revisions?page=0&size=20'), 200)
    const items = list.content ?? list.items ?? list
    const v1 = items.find(i => i.revisionNo === 1)
    assert.deepEqual({ source: v1.sourceType, job: v1.aiJobId, current: v1.isCurrent }, { source: 'AI_GENERATED', job: String(jobId), current: false })
    const viewMark = app.length
    await page.getByRole('button', { name: 'v1 내용 보기', exact: true }).click()
    await until(async () => app.slice(viewMark).some(e => e.method === 'GET' && e.path === '/api/documents/' + docId + '/revisions/' + rows[0].id), 'EP-WR-07')
    const viewDialog = page.getByRole('dialog').filter({ hasText: ai[0].title })
    await viewDialog.waitFor()
    await page.keyboard.press('Escape')
    await viewDialog.waitFor({ state: 'detached' })
    const v1dto = ok(await H.json('GET', '/api/documents/' + docId + '/revisions/' + rows[0].id), 200)
    assert.deepEqual({ job: v1dto.aiJobId, source: v1dto.sourceType, title: v1dto.title, current: v1dto.isCurrent }, { job: String(jobId), source: 'AI_GENERATED', title: ai[0].title, current: false })
    assert.equal(await titleField().inputValue(), title2, '보기는 편집 칸을 바꾸지 않음')
    console.log('PASS 버전 기록: AI 초안·직접 수정·현재 글 표시, v1 보기(EP-WR-07, aiJobId 일치)')

    // ── 5단계 확인 → 확정(EP-WR-10) ──
    await next().click()
    await heading(step5)
    const review = await mainText()
    assert.ok(review.includes(body2.split('\n')[0]))
    assert.ok(review.includes(product.name), '상품 정보 표시')
    const confirmVersion = String(docRow(docId).version)
    let m = app.length
    await next().click()
    await heading(step6)
    const put = writesOf(m).filter(e => e.path === '/api/documents/' + docId + '/confirmation')
    assert.equal(put.length, 1)
    assert.deepEqual(JSON.parse(put[0].body), { expectedVersion: confirmVersion, contentRevisionId: String(rows[1].id) })
    rows = revRows(docId)
    assert.equal(rows.length, 2, '확정은 새 버전 없음')
    assert.equal(String(docRow(docId).conf), String(rows[1].id))
    assert.ok(rows[1].confirmedAt)
    assert.equal((await docOf(workId)).document.document.state, 'CONFIRMED')
    console.log('PASS 확인·확정: EP-WR-10 { expectedVersion ' + confirmVersion + ', v2 ID } → CONFIRMED, confirmed_at, 새 버전 없음')

    // ── 6 → 7 + TXT(확정본), 쓰기 0건 ──
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    m = app.length
    await next().click()
    await exportDialog().waitFor()
    await ready()
    assert.match(await dialogText(), /내보낼 확정본\s*v2/)
    await exportDialog().getByLabel('파일 형식').selectOption('TXT')
    const event = page.waitForEvent('download', { timeout: 60000 })
    await runExport().click()
    const d = await event
    const text = (await fs.readFile(await d.path())).toString('utf8')
    assert.equal(text, body2, 'TXT = 확정본 본문')
    assert.ok(d.suggestedFilename().endsWith('_v2.txt'), d.suggestedFilename())
    assert.equal(writesOf(m).length, 0, '6→7·내보내기 쓰기 0건')
    await closeExport()
    assert.match(await mainText(), /확정 버전\s*v2/)
    console.log('PASS 6→7·TXT=확정본 v2(' + d.suggestedFilename() + '), 쓰기 0건')

    // ── 목록 → 다시 열기 ──
    await next().click()
    await page.waitForURL(/\/work$/)
    const link = page.getByRole('link').filter({ hasText: name })
    await link.first().waitFor()
    assert.equal(await link.count(), 1)
    await link.click()
    await page.waitForURL(new RegExp('/work/projects/' + workId + '$'))
    await heading(step7)
    assert.ok((await mainText()).includes(title2))
    await openMore()
    await openHistory(true)
    assert.equal(await historyRows().count(), 1, '확정 이력 1개')
    assert.match(await historyText(), /최신 확정본/)
    console.log('PASS 목록 → 다시 열기: 7단계·확정본·확정 이력')

    // ── 마무리 확인 ──
    assert.equal(generationPosts().length, 1, '앱의 생성 접수 1건')
    const after = dbRows('SELECT COUNT(*) AS n, MAX(ai_job_id) AS maxId FROM ai_job')[0]
    assert.equal(after.n, before.jobs.n + 1, '새 ai_job 1건')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, before.nonMock + 1)
    assert.equal(JSON.stringify((await H.state()).resultHeads), headsBefore, '온보딩 결과물 불변')
    assert.deepEqual(errors, [])
    console.log('AFTER', JSON.stringify({ jobs: after, revs: dbRows('SELECT COUNT(*) AS n FROM content_revision')[0].n }))
    console.log('PASS W1-4-5-B 실제 BAZE 흐름')
  } finally {
    if (clicked) console.log('NOTE 생성 버튼은 이 실행에서 한 번만 눌렀다. 다시 실행하지 말 것(새 유료 호출).')
    await browser.close()
  }
}

main().catch(e => { console.error(e); process.exit(1) })
