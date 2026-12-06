// W1-4-2-2 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock, BAZE_API_KEY 비움) → 격리 MySQL(ax_coaching_isolated_test).
// 초안 받기(EP-WR-05)·작업 조회(D-AI-01)·결과 적용 중단(D-AI-02)·종료 뒤 재조회(EP-WR-03)를 실제 응답과 DB 행으로 확인한다. 실제 외부 AI 호출은 없다.
// 실행 절차는 live.cjs 머리말과 같고, 서버는 PENDING 중단을 재현하려고 동시 실행 1개·모의 지연 3초로 띄운다:
//   AI_PROVIDER=mock BAZE_API_KEY= ./gradlew bootRun --args='--ai.provider=mock --ai.mock-delay=PT3S --ai.rate-limit=200 --ai.max-running=1'
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-generation.cjs --isolated
// 격리 스키마에 작업·문서·버전·AI 작업 행을 남긴다(지우지 않음). 같은 서버에 반복 실행할 수 있다.
// W1-4-2-3 변경(의도된 화면 변경만 고침): 현재 글이 된 초안을 편집 칸에 채우므로 ‘편집 칸 그대로·저장 멈춤·최신 본문 불러오기’ 단언을
// ‘편집 칸에 초안·EP-WR-08 없음’으로, 이력 초안 문구를 DESIGN.md 문구로 바꿨다. 새 동작 전체는 live-results.cjs가 확인한다.
const { BASE, launch, open, assert, until, harness, recordApp, dbRows } = require('../server-products/common.cjs')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  const browser = await launch()
  let page
  try {
    const opened = await open(browser)
    page = opened.page
    page.setDefaultTimeout(20000)
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    const app = []
    recordApp(page, app)
    const statuses = []
    page.on('response', r => {
      const u = new URL(r.url())
      if (u.pathname.startsWith('/api/') && !r.request().headers()['x-verify-harness']) statuses.push(r.request().method() + ' ' + u.pathname + ' ' + r.status())
    })
    const H = harness(page)
    const ok = (res, status) => { assert.equal(res.status, status, JSON.stringify(res.body)); return res.body.data }
    const key = () => 'w1-gen-' + Date.now() + '-' + Math.random().toString(36).slice(2)
    const button = (name, p = page) => p.getByRole('button', { name, exact: true })
    const heading = (name, p = page) => p.getByRole('heading', { level: 1, name }).waitFor()
    const bodyField = (p = page) => p.getByLabel('본문', { exact: true })
    const status = (p = page) => p.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const draft = (p = page) => p.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ })
    const jobDialog = (p = page) => p.locator('dialog[aria-labelledby="job-title"]')
    const jobTitle = async (p = page) => (await jobDialog(p).count()) ? p.locator('#job-title').innerText() : ''
    const waitTitle = (pattern, timeout = 30000) => until(async () => pattern.test(await jobTitle()), 'job title ' + pattern, timeout)
    const jobText = () => jobDialog().innerText()
    const inJob = name => jobDialog().getByRole('button', { name, exact: true })
    const genPath = id => '/api/documents/' + id + '/generations'
    const appGens = id => app.filter(e => e.method === 'POST' && e.path === genPath(id))
    const docRow = id => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')
    const jobRow = id => dbRows('SELECT ai_job_id AS id, purpose, status, provider, model_name AS model, product_id AS productId, started_at AS startedAt, cancel_requested_at AS cancelAt, error_code AS code, input_tokens AS inTok FROM ai_job WHERE ai_job_id = ' + Number(id))[0]
    const jobsOfDoc = () => dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE purpose = 'PRODUCT_DESCRIPTION'")[0].n

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    const nonMockBefore = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
    assert.equal(nonMockBefore, 0)
    const create = async (title) => {
      const work = ok(await H.json('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId, title }, { 'Idempotency-Key': key() }), 201)
      return ok(await H.json('PATCH', '/api/work-projects/' + work.workProjectId, { expectedVersion: work.version, context: '실서버 초안 검증 이야기', concept: '소재 → 과정 → 선물', step: 3 }), 200)
    }
    const enter = async (work) => {
      await page.goto(BASE + '/work/projects/' + work.workProjectId)
      const step3 = page.getByRole('heading', { level: 1, name: '이야기를 어떤 순서로 풀어볼까요?' })
      await step3.or(page.getByRole('heading', { level: 1, name: '본문을 작성해 볼까요?' })).waitFor()
      if (await step3.count()) await button('본문 작성하기').click()
      await heading('본문을 작성해 볼까요?')
      return ok(await H.json('GET', '/api/work-projects/' + work.workProjectId + '/document'), 200).document.document.contentDocumentId
    }

    // ── 1·2·10·17·32. 빈 문서 초안 받기: 202 → PENDING/RUNNING → SUCCEEDED, 문서 version 사용, EP-WR-03 재조회, 결과가 current ──
    const workA = await create('실서버 초안 A')
    const docA = await enter(workA)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    const [genA] = appGens(docA)
    assert.deepEqual(JSON.parse(genA.body), { expectedVersion: '0' }, '빈 문서 version 0(작업 version ' + workA.version + ' 아님)')
    assert.match(genA.key, /^[A-Za-z0-9_-]{16,64}$/)
    await until(async () => statuses.includes('POST ' + genPath(docA) + ' 202'), '202')
    await until(async () => /모의 생성/.test(await jobText()), 'simulated tag')
    await waitTitle(/초안을 만들었어요/)
    assert.match(await jobText(), /현재 글로 서버에 저장됐어요/)
    const revsA = revRows(docA)
    assert.equal(revsA.length, 1)
    assert.equal(revsA[0].source, 'AI_GENERATED')
    const jobA = jobRow(revsA[0].job)
    assert.deepEqual({ purpose: jobA.purpose, status: jobA.status, provider: jobA.provider, model: jobA.model, productId: String(jobA.productId), inTok: jobA.inTok },
      { purpose: 'PRODUCT_DESCRIPTION', status: 'SUCCEEDED', provider: 'mock', model: 'depth-template-v1', productId, inTok: null })
    assert.equal(String(docRow(docA).cur), String(revsA[0].id))
    assert.ok(app.some(e => e.method === 'GET' && e.path === '/api/ai-jobs/' + jobA.id), 'D-AI-01 조회')
    assert.ok(app.some(e => e.method === 'GET' && e.path === '/api/documents/' + docA), 'EP-WR-03 재조회')
    await inJob('확인').click()
    await until(async () => (await bodyField().inputValue()).length > 0, 'AI draft applied')
    assert.doesNotMatch(await status(), /멈췄어요/)
    assert.equal(app.filter(e => e.method === 'POST' && e.path === '/api/documents/' + docA + '/revisions').length, 0, '자동 반영은 EP-WR-08 없음')
    assert.equal(revRows(docA).length, 1, 'AI_GENERATED 하나뿐(MANUAL_EDIT 복제 없음)')
    console.log('PASS 실서버 접수 202·문서 version·D-AI-01·SUCCEEDED·EP-WR-03, AI_GENERATED가 current(mock, 토큰 없음), 편집 칸 자동 반영')

    // ── 4·6. 같은 키·같은 본문 재전송은 같은 작업 202 replayed, 다른 본문은 409 IDEMPOTENCY_KEY_REUSED ──
    const jobsBefore = jobsOfDoc()
    const replay = ok(await H.json('POST', genPath(docA), JSON.parse(genA.body), { 'Idempotency-Key': genA.key }), 202)
    assert.equal(replay.aiJobId, String(jobA.id))
    assert.equal(replay.replayed, true)
    assert.equal(replay.status, 'SUCCEEDED')
    const reused = await H.json('POST', genPath(docA), { expectedVersion: docRow(docA).version.toString() }, { 'Idempotency-Key': genA.key })
    assert.equal(reused.status, 409)
    assert.equal(reused.body.error.code, 'IDEMPOTENCY_KEY_REUSED')
    assert.equal(jobsOfDoc(), jobsBefore, '재전송·키 재사용이 작업을 만들지 않음')
    console.log('PASS 실서버 같은 키 재전송 replayed=true(같은 작업), 다른 본문 같은 키 409, 작업 수 불변')

    // ── 새로고침 재개 + 생성 중 직접 저장 → 초안은 이력에만(현재 글은 저장한 글) ──
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    const genA2 = appGens(docA).at(-1)
    assert.notEqual(genA2.key, genA.key, '다시 받기는 새 키')
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요|초안을 만들었어요/)
    assert.equal(appGens(docA).length, 2, '새로고침은 새로 접수하지 않음')
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    await until(async () => String(docRow(docA).cur) === String(revRows(docA).at(-1).id), 'second draft current')
    await until(async () => (await bodyField().inputValue()) === ok(await H.json('GET', '/api/documents/' + docA), 200).currentRevision.body, 'second draft applied after reload')
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    await inJob('닫고 계속 작성하기').click()
    await bodyField().fill('실서버 생성 중 직접 저장한 본문')
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /저장했어요/.test(await status()), 'saved during generation')
    await waitTitle(/초안을 만들었어요/)
    assert.match(await jobText(), /기록에만 남겼어요/)
    await inJob('확인').click()
    const revsA3 = revRows(docA)
    const lastAi = revsA3.filter(r => r.source === 'AI_GENERATED').at(-1)
    const manual = revsA3.filter(r => r.source === 'MANUAL_EDIT').at(-1)
    assert.ok(lastAi.no > manual.no, '늦은 초안이 더 뒤 번호')
    assert.equal(String(docRow(docA).cur), String(manual.id), '현재 글은 직접 저장한 글')
    assert.equal(await bodyField().inputValue(), '실서버 생성 중 직접 저장한 본문')
    assert.equal(await page.getByRole('button', { name: '최신 본문 불러오기' }).count(), 0, '이력 초안은 저장을 멈추지 않음')
    console.log('PASS 실서버 새로고침 재개(새 접수 없음), 생성 중 직접 저장 → 초안은 이력에만, 현재 글 유지')

    // ── 20. PENDING 중단: 실행 슬롯 1개를 다른 문서 작업이 쓰는 동안 접수 → 즉시 CANCELLED, 외부·모의 실행 없음 ──
    const workB = await create('실서버 초안 B(슬롯 점유)')
    await enter(workB)
    const docB = ok(await H.json('GET', '/api/work-projects/' + workB.workProjectId + '/document'), 200).document.document
    await page.goto(BASE + '/work/projects/' + workA.workProjectId)
    await heading('본문을 작성해 볼까요?')
    const blocker = ok(await H.json('POST', genPath(docB.contentDocumentId), { expectedVersion: docB.version }, { 'Idempotency-Key': key() }), 202)
    await until(async () => jobRow(blocker.aiJobId).status === 'RUNNING', 'blocker running', 10000)
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요/)
    await inJob('결과 적용 중단').click()
    await waitTitle(/결과 적용을 중단했어요/)
    const pendingJob = jobRow(dbRows("SELECT MAX(ai_job_id) AS id FROM ai_job WHERE purpose = 'PRODUCT_DESCRIPTION' AND ai_job_id <> " + Number(blocker.aiJobId))[0].id)
    assert.deepEqual({ status: pendingJob.status, startedAt: pendingJob.startedAt }, { status: 'CANCELLED', startedAt: null }, 'PENDING에서 실행 전 중단')
    assert.doesNotMatch(await jobText(), /비용/)
    await inJob('닫기').click()
    await until(async () => jobRow(blocker.aiJobId).status === 'SUCCEEDED', 'blocker done', 15000)
    console.log('PASS 실서버 PENDING 결과 적용 중단 → 실행 없이 CANCELLED')

    // ── 21·22. RUNNING 중단: cancelRequestedAt만 기록 → 종료까지 조회 → CANCELLED, 버전 없음 ──
    const revCountBefore = revRows(docA).length
    await draft().click()
    await waitTitle(/초안을 만들고 있어요/)
    await inJob('결과 적용 중단').click()
    await waitTitle(/결과 적용 중단을 요청했어요/)
    const runningId = dbRows("SELECT MAX(ai_job_id) AS id FROM ai_job WHERE purpose = 'PRODUCT_DESCRIPTION'")[0].id
    const requested = jobRow(runningId)
    assert.ok(requested.cancelAt, 'cancel_requested_at 기록')
    assert.ok(requested.startedAt)
    await waitTitle(/결과 적용을 중단했어요/)
    assert.equal(jobRow(runningId).status, 'CANCELLED')
    assert.equal(revRows(docA).length, revCountBefore, '중단된 작업은 버전 없음')
    await inJob('닫기').click()
    console.log('PASS 실서버 RUNNING 중단 요청(cancelRequestedAt)과 CANCELLED 구분, 버전 없음')

    // ── 25. VERSION_CONFLICT: 다른 탭이 먼저 저장 → 접수 거절, 본문 충돌 안내, 작업 없음 ──
    const current = ok(await H.json('GET', '/api/documents/' + docA), 200).document
    ok(await H.json('POST', '/api/documents/' + docA + '/revisions', { expectedVersion: current.version, title: '다른 탭 제목', body: '다른 탭 본문' }), 201)
    const beforeConflict = jobsOfDoc()
    await draft().click()
    await waitTitle(/초안을 요청하지 않았어요/)
    assert.match(await jobText(), /먼저 바뀌어/)
    assert.ok(statuses.includes('POST ' + genPath(docA) + ' 409'))
    await inJob('돌아가기').click()
    assert.ok((await page.locator('[role=alert]').allInnerTexts()).some(t => /먼저 저장됐어요/.test(t)))
    assert.equal(jobsOfDoc(), beforeConflict)
    await button('최신 본문 불러오기').click()
    await until(async () => (await bodyField().inputValue()) === '다른 탭 본문', 'conflict reload')
    // ── 26. WORK_PRODUCT_CHANGED: 작업 상품 해제 → 접수 거절·편집 잠금, 상품 복귀 뒤 다시 받을 수 있음 ──
    const w = ok(await H.json('GET', '/api/work-projects/' + workA.workProjectId), 200)
    ok(await H.json('PATCH', '/api/work-projects/' + workA.workProjectId, { expectedVersion: w.version, productId: null }), 200)
    await draft().click()
    await waitTitle(/초안을 요청하지 않았어요/)
    assert.match(await jobText(), /상품과 달라/)
    await inJob('돌아가기').click()
    assert.equal(await bodyField().getAttribute('readonly'), '')
    assert.equal(jobsOfDoc(), beforeConflict)
    const w2 = ok(await H.json('GET', '/api/work-projects/' + workA.workProjectId), 200)
    ok(await H.json('PATCH', '/api/work-projects/' + workA.workProjectId, { expectedVersion: w2.version, productId }), 200)
    console.log('PASS 실서버 VERSION_CONFLICT·WORK_PRODUCT_CHANGED 접수 거절, 작업 없음, 입력·문서 보존')

    // ── 19. 문답 작업 조회 검증 유지: 기존 문답 작업은 기본 조회로 받고, 상품 소개글 작업은 기본 조회로 받지 않음 ──
    const onboardingJob = dbRows("SELECT MAX(ai_job_id) AS id FROM ai_job WHERE purpose IN ('ONBOARDING_DIRECTION','BRAND_LAYER','DESIGN_ITEM')")[0].id
    const reads = await page.evaluate(async ([onboardingJob, descriptionJob]) => {
      const { getAiJob, descriptionPurposes } = await import('/src/services/api/aiJobs.js')
      const attempt = async (fn) => { try { await fn(); return 'ok' } catch (e) { return e.kind } }
      return [onboardingJob ? await attempt(() => getAiJob(onboardingJob)) : 'none', await attempt(() => getAiJob(descriptionJob)), await attempt(() => getAiJob(descriptionJob, descriptionPurposes))]
    }, [onboardingJob ? String(onboardingJob) : null, String(jobA.id)])
    assert.deepEqual(reads.slice(1), ['invalid', 'ok'])
    assert.ok(reads[0] === 'ok' || reads[0] === 'none', '문답 작업 조회: ' + reads[0])
    console.log('PASS 실서버 문답 작업 기본 조회 ' + reads[0] + ', 상품 소개글 작업은 목적을 지정해야만 받음')

    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0, '실제 AI 제공자 작업 0건')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE input_tokens IS NOT NULL OR output_tokens IS NOT NULL")[0].n, 0, '토큰 사용 기록 0건')
    // 사진 파일(D-IM-03)은 서버를 빈 사진 저장 폴더로 띄우면 503일 수 있어 제외한다(이 검증과 무관한 화면 사진).
    const server5xx = statuses.filter(s => / 5\d\d$/.test(s) && !/\/images\/\d+\/file /.test(s))
    assert.deepEqual(server5xx, [], '사진 파일 밖의 5xx 없음')
    assert.deepEqual(errors, [])
    console.log('PASS live-generation (격리 MySQL, AI_PROVIDER=mock, 외부 AI 호출 0건)')
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exit(1) })
