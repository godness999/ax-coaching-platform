// W2-6 2단계: 실제 BAZE 상품 소개글 검토 1회(제작 5단계 ‘문맥 검토 받기’ 한 번 → EP-RV-01 1건 → CONTENT_REVIEW 작업 1건 → BAZE 1회).
// 브라우저(Chromium) → Vite 프록시 → Spring Boot(AI_PROVIDER=baze) → 격리 MySQL(ax_coaching_auth_isolated_test).
// 실제 외부 AI 호출을 1회로 묶는 장치:
//  - 시작 전 미완료 AI 작업 0건·baze 작업 0건을 확인한다(워커가 다른 작업을 함께 실행하지 않음).
//  - 브라우저의 두 번째 EP-RV-01과 모든 생성 접수(소개글·문답 후보·구성 제안)는 서버에 닿기 전에 끊고 실패로 기록한다.
//  - 하네스는 접수 API를 직접 부르지 않는다(읽기 GET과 DB SELECT만). 서버의 BazeChatClient는 작업당 1회·재시도 0회다.
//  - 실패·시간 초과가 나도 다시 누르지 않고 상태를 기록한 뒤 멈춘다(재호출은 별도 승인).
// 실행(서버만 baze, 나머지는 ../auth-frontend/lib.cjs 머리말과 같음):
//  1. backend: DB_URL=jdbc:mysql://127.0.0.1:3306/ax_coaching_auth_isolated_test DB_USERNAME/DB_PASSWORD=격리 *_test 계정
//     PRODUCT_IMAGE_STORAGE_ROOT=<빈 임시 폴더> java -Djdk.httpclient.HttpClient.log=requests -jar build/libs/backend-*.jar --ai.provider=baze > <로그>
//     (BAZE_API_KEY·BAZE_MODEL·BAZE_BASE_URL은 루트 .env 값. 키는 출력하지 않는다. 로그의 HttpClient 요청 줄로 외부 요청 수를 센다.)
//  2. prepare.cjs를 mock 서버에서 먼저 실행해 OUT/state.json을 만든다.
//  3. PW_CORE=... BASE=http://127.0.0.1:5187 OUT=<prepare와 같은 폴더> node live-baze-review.cjs --isolated --approved-one-call
// 같은 서버에 다시 실행하면 새 유료 호출이 생기므로 승인 없이 반복하지 않는다(review.json이 있거나 baze 작업 수가 --expect-prior-baze와 다르면 멈춘다).
// --dry-mock: 실제 호출 전에 같은 흐름을 mock 서버로 점검한다(provider=mock·‘모의 검토’ 기대, 본문 두 줄에 공백 두 칸을 넣어 모의 제안을 만든다).
const path = require('node:path')
const fs = require('node:fs')
const { assert, sleep, until, launch, open, harness, dbRows, logInThroughUi, BASE } = require('../auth-frontend/lib.cjs')

const OUT = process.env.OUT || path.join(__dirname, 'out')
const state = JSON.parse(fs.readFileSync(path.join(OUT, 'state.json'), 'utf8'))
const pass = (line) => console.log('PASS ' + line)
const record = (label, value) => console.log(label + ' ' + JSON.stringify(value))

// 검토 대상(v2): 상품 자료(놋쇠·방짜·38,000원)로 확인되는 내용 + 겹친 표현 2곳 + 출처로 뒷받침되지 않는 주장 1곳.
const REVIEW_BODY = [
  '놋쇠를 불에 달구고 망치로 수없이 두드려서 만든 방짜 그릇이에요.',
  '한 점 한 점 작가가 직접 손으로 직접 두드려 만들기 때문에 모양이 조금씩 달라요.',
  '그릇 표면에는 망치 자국이 은은하게 남아 있어 매우 정말 멋스러워요.',
  '유기 그릇은 음식을 오래 신선하게 지켜 준다고 알려져 있어요.',
  '가격은 38,000원이에요.',
  '처음 받으시면 부드러운 천으로 닦아 주시고, 쓰신 뒤에는 물기를 바로 닦아 보관해 주세요.',
].join('\n')
const DRY = process.argv.includes('--dry-mock')
const BODY = DRY ? REVIEW_BODY.replace('그릇 표면에는', '그릇  표면에는').replace('가격은', '가격은  ') : REVIEW_BODY
const LABEL = DRY ? '모의 검토' : 'AI 검토'
const OTHER = DRY ? 'AI 검토' : '모의 검토'

;(async () => {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  if (!DRY && !process.argv.includes('--approved-one-call')) throw new Error('실제 BAZE 검토 1회 승인을 받은 뒤 --approved-one-call로 실행하세요.')
  if (fs.existsSync(path.join(OUT, 'review.json'))) throw new Error('이미 실제 검토를 실행했다(review.json). 새 유료 호출은 별도 승인이 필요하다.')
  assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE status IN ('PENDING','RUNNING')")[0].n, 0, 'no unfinished AI jobs')
  // 승인된 재시도만 이전 baze 작업 수를 --expect-prior-baze=<수>로 밝혀 실행한다(이전 작업은 모두 끝난 실패여야 한다).
  const prior = Number(process.argv.find((a) => a.startsWith('--expect-prior-baze='))?.split('=')[1] ?? 0)
  assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, prior, 'earlier baze jobs (a rerun is a new paid call)')
  assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock' AND status <> 'FAILED'")[0].n, 0, 'earlier baze jobs all failed')
  const jobsBefore = dbRows('SELECT COUNT(*) AS n, MAX(ai_job_id) AS maxId FROM ai_job')[0]
  record('BEFORE', jobsBefore)

  const browser = await launch()
  const { page, log } = await open(browser, 'w2-6-review')
  const sent = []
  const got = []
  const blocked = []
  const watched = /\/api\/(documents|reviews|ai-jobs)/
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
  // 호출 상한 장치: 두 번째 검토 접수와 모든 생성 접수는 서버에 보내지 않는다.
  let reviewPosts = 0
  await page.route(/\/api\//, async (route) => {
    const req = route.request()
    const p = new URL(req.url()).pathname
    if (req.method() === 'POST' && /\/(generations|composition-generations)$/.test(p)) { blocked.push(p); return route.abort('blockedbyclient') }
    if (req.method() === 'POST' && /^\/api\/documents\/\d+\/reviews$/.test(p) && ++reviewPosts > 1) { blocked.push(p); return route.abort('blockedbyclient') }
    return route.continue()
  })
  const count = (method, pattern) => sent.filter((s) => s.method === method && pattern.test(s.path)).length
  const lastGot = (method, pattern) => got.filter((g) => g.method === method && pattern.test(g.path)).at(-1)

  await logInThroughUi(page, state.loginId)
  const H = harness(page)
  const docId = state.docId
  const D = '/api/documents/' + docId
  const reRV01 = new RegExp('^' + D + '/reviews$')
  const reWR08 = new RegExp('^' + D + '/revisions$')
  const reJob = /^\/api\/ai-jobs\/\d+$/
  const docRow = () => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(docId))[0]
  const h1 = () => page.locator('#main-content h1').innerText()
  const step = (title) => until(async () => (await h1()) === title, 'step ' + title)
  const S4 = '본문을 작성해 볼까요?'
  const S5 = '내용이 실제 상품과 맞나요?'
  const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').first()
  const dialog = page.locator('dialog[open]')
  const panel = page.locator('details').filter({ has: page.locator('summary', { hasText: '추가 검토와 수정 의견' }) })
  const openPanel = async () => { if ((await panel.getAttribute('open')) === null) await panel.locator('summary').first().click() }
  const reviewButton = () => panel.getByRole('button', { name: /^(문맥 검토 받기|다시 검토 받기)$/ })
  const article = () => page.getByRole('article', { name: '확인할 상품 소개글' })

  // ── 1. 확정본(v1) 작업 → 7단계 → 본문 수정하기 → 검토할 글 직접 입력 → ‘내용 확인하기’ → EP-WR-08 저장(v2) → 5단계 확인 대상 v2
  await page.goto(BASE + '/work/projects/' + state.workId)
  await step('작업을 저장했어요.')
  await page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }).locator('summary').click()
  await page.getByRole('button', { name: '본문 수정하기', exact: true }).click()
  await step(S4)
  await page.getByLabel('본문', { exact: true }).fill(BODY)
  await next().click()
  await step(S5)
  const save = lastGot('POST', reWR08)
  assert.equal(save.status, 201)
  assert.equal(save.data.revision.body, BODY)
  assert.equal(save.data.revision.sourceType, 'MANUAL_EDIT')
  const v2Id = save.data.revision.contentRevisionId
  const v2Version = save.data.document.version
  assert.ok((await article().innerText()).includes('매우 정말 멋스러워요'))
  assert.deepEqual(docRow(), { cur: Number(v2Id), conf: Number(state.v1Id), version: Number(v2Version) })
  pass('화면 편집 칸에 직접 쓴 글을 4→5에서 EP-WR-08로 저장(201, v2 MANUAL_EDIT) → 5단계 확인 대상 v2, 확정본 v1 유지')

  // ── 2. ‘문맥 검토 받기’ 한 번 → EP-RV-01 202(확인 대상 version·버전 ID, 새 Idempotency-Key) → 팔각형 로딩 → D-AI-01 폴링
  await openPanel()
  const clickAt = Date.now()
  await reviewButton().click()
  await until(() => lastGot('POST', reRV01), 'EP-RV-01 response', 30000)
  const rv01 = sent.filter((s) => s.method === 'POST' && reRV01.test(s.path))
  assert.equal(rv01.length, 1)
  assert.deepEqual(rv01[0].body, { expectedVersion: v2Version, contentRevisionId: v2Id })
  assert.match(rv01[0].key, /^[A-Za-z0-9_-]{16,64}$/)
  const accepted = lastGot('POST', reRV01)
  record('ACCEPT', { http: accepted.status, purpose: accepted.data?.purpose, status: accepted.data?.status, error: accepted.error, keyLength: rv01[0].key.length })
  if (accepted.status !== 202) {
    console.log('STOP 검토 접수가 202가 아니다. 다시 요청하지 않고 멈춘다.')
    fs.writeFileSync(path.join(OUT, 'review.json'), JSON.stringify({ stopped: 'acceptance', accepted }, null, 2))
    await page.screenshot({ path: path.join(OUT, 'stop-acceptance.png'), fullPage: true })
    process.exitCode = 2
    return browser.close()
  }
  assert.equal(accepted.data.purpose, 'CONTENT_REVIEW')
  const jobId = accepted.data.aiJobId
  const jobRow0 = dbRows('SELECT provider, model_name AS model, prompt_version AS prompt, status FROM ai_job WHERE ai_job_id = ' + Number(jobId))[0]
  record('JOB_ACCEPTED', jobRow0)
  assert.equal(jobRow0.provider, DRY ? 'mock' : 'baze', 'the real provider was pinned at acceptance (no mock fallback)')
  await until(async () => (await dialog.count()) === 1, 'loading dialog')
  assert.equal(await dialog.locator('polygon').count(), 3, 'triple octagon loading')
  const titles = []
  const watchTitle = setInterval(async () => {
    try { const t = await dialog.locator('#job-title').innerText({ timeout: 500 }); if (titles.at(-1) !== t) titles.push(t) } catch { /* 닫힘 */ }
  }, 200)
  await sleep(1500)
  await page.screenshot({ path: path.join(OUT, '1-review-loading.png') })
  await until(async () => /검토를 마쳤어요|검토하지 못했어요|검토 작업을 찾을 수 없어요|결과를 불러오지 못했어요/.test(await dialog.innerText()), 'review terminal', 240000)
  clearInterval(watchTitle)
  const terminalAt = Date.now()
  const job = await H.ok('GET', '/api/ai-jobs/' + jobId)
  const jobRow = dbRows('SELECT provider, model_name AS model, prompt_version AS prompt, status, error_code AS errorCode, input_tokens AS inputTokens, output_tokens AS outputTokens, started_at AS startedAt, finished_at AS finishedAt FROM ai_job WHERE ai_job_id = ' + Number(jobId))[0]
  record('DIALOG_TITLES', titles)
  record('JOB', { api: { status: job.status, errorCode: job.errorCode ?? null, result: job.result ?? null }, db: jobRow, clickToTerminalMs: terminalAt - clickAt })
  record('POLLS', got.filter((g) => g.method === 'GET' && reJob.test(g.path)).map((g) => g.data?.status ?? g.status))
  if (job.status !== 'SUCCEEDED') {
    console.log('STOP 실제 검토가 성공하지 않았다. 다시 요청하지 않고 멈춘다.')
    record('DIALOG_TEXT', await dialog.innerText())
    await page.screenshot({ path: path.join(OUT, 'stop-review-failed.png'), fullPage: true })
    fs.writeFileSync(path.join(OUT, 'review.json'), JSON.stringify({ stopped: 'job', job, jobRow }, null, 2))
    process.exitCode = 2
    return browser.close()
  }
  assert.ok((await dialog.innerText()).includes(LABEL), 'dialog tag ' + LABEL)
  if (!DRY) assert.ok(!(await dialog.innerText()).includes(OTHER))
  await dialog.getByRole('button', { name: '결과 보기' }).click()
  pass('EP-RV-01 202 1회(body={expectedVersion, contentRevisionId}=v2, 키 ' + rv01[0].key.length + '자) → 3중 팔각형 로딩 → D-AI-01 폴링 → SUCCEEDED(provider=' + jobRow.provider + ', ' + jobRow.model + ', ' + jobRow.prompt + ')')

  // ── 3. 결과 검증: EP-RV-03 상세 = DB, 제안 위치·원문 일치, 화면 표시
  const reviewId = job.result.resourceIds.contentReviewId
  const detail = await H.ok('GET', '/api/reviews/' + reviewId)
  const review = detail.review
  record('REVIEW', review)
  record('SUGGESTIONS', detail.suggestions)
  // 실제 응답을 먼저 남긴다(아래 검증이 실패해도 다시 호출하지 않고 이 기록으로 판단한다).
  fs.writeFileSync(path.join(OUT, 'review.json'), JSON.stringify({ v2Id, v2Version, reviewBody: BODY, jobId, reviewId, job: jobRow, review, suggestions: detail.suggestions }, null, 2))
  assert.equal(review.contentRevisionId, v2Id)
  assert.equal(review.contentDocumentId, docId)
  assert.equal(review.aiJobId, jobId)
  assert.equal(review.simulated, DRY)
  assert.equal(review.isCurrentRevision, true)
  assert.equal(review.sourceChanged, false)
  assert.equal(review.sourceRevisionNo, 2)
  assert.ok(review.summary.trim().length > 0)
  assert.equal(review.suggestionCount, detail.suggestions.length)
  assert.ok(detail.suggestions.length <= 3)
  let lastEnd = -1
  detail.suggestions.forEach((s, i) => {
    assert.equal(s.sequenceNo, i + 1)
    assert.equal(BODY.substring(s.startOffset, s.endOffset), s.originalText, 'offset matches original text ' + s.sequenceNo)
    assert.ok(s.startOffset >= lastEnd, 'ordered, non-overlapping')
    lastEnd = s.endOffset
    assert.notEqual(s.replacementText, s.originalText)
    assert.equal(s.decision, 'PENDING')
    assert.equal(s.version, '0')
    for (const term of ['명장', '무형문화재', '수상', '특허', '인증', '효능', '%']) assert.ok(!s.replacementText.includes(term) || s.originalText.includes(term), 'guarded term ' + term)
  })
  const dbReview = dbRows('SELECT cr.content_review_id AS id, cr.content_revision_id AS rev, j.creator_profile_id AS profile, d.work_project_id AS work, w.product_id AS product FROM content_review cr JOIN ai_job j ON j.ai_job_id = cr.ai_job_id JOIN content_revision r ON r.content_revision_id = cr.content_revision_id JOIN content_document d ON d.content_document_id = r.content_document_id JOIN work_project w ON w.work_project_id = d.work_project_id WHERE cr.content_review_id = ' + Number(reviewId))[0]
  const owner = dbRows("SELECT creator_profile_id AS profile FROM user_account WHERE login_id = '" + state.loginId + "'")[0]
  record('DB_REVIEW', { ...dbReview, accountProfile: owner.profile })
  assert.equal(String(dbReview.rev), v2Id)
  assert.equal(String(dbReview.work), state.workId)
  assert.equal(String(dbReview.product), state.productId)
  assert.equal(dbReview.profile, owner.profile)
  const list = await H.ok('GET', D + '/reviews?page=0&size=20')
  assert.equal(list.items.length, 1)
  assert.equal(list.items[0].contentReviewId, reviewId)
  const n = detail.suggestions.length
  if (n > 0) await until(async () => (await panel.locator('li[data-decision]').count()) === n, 'suggestions shown')
  else await until(async () => (await panel.innerText()).includes('바꿀 문장 제안은 없어요.'), 'no suggestion text')
  const panelText = await panel.innerText()
  assert.ok(panelText.includes(review.summary.trim().split('\n')[0]), 'summary shown')
  assert.ok(panelText.includes(LABEL) && (DRY || !panelText.includes(OTHER)))
  if (review.missingInformation) assert.ok(panelText.includes(review.missingInformation.trim().split('\n')[0]))
  if (review.factsToVerify) assert.ok(panelText.includes(review.factsToVerify.trim().split('\n')[0]))
  for (const s of detail.suggestions) {
    const text = await panel.locator('li[data-decision]').nth(s.sequenceNo - 1).innerText()
    assert.ok(text.includes(s.originalText) && text.includes(s.replacementText) && text.includes(s.reason), 'suggestion ' + s.sequenceNo + ' shown')
  }
  await sleep(4500)
  const pollsAtEnd = count('GET', reJob)
  await sleep(4500)
  assert.equal(count('GET', reJob), pollsAtEnd, 'polling stopped')
  assert.deepEqual(docRow(), { cur: Number(v2Id), conf: Number(state.v1Id), version: Number(v2Version) }, 'review did not change the document')
  await page.screenshot({ path: path.join(OUT, '2-review-result.png'), fullPage: true })
  await panel.screenshot({ path: path.join(OUT, '2-review-panel.png') })
  pass('EP-RV-03 상세 = 작업 결과(v2 검토, simulated=' + review.simulated + ', 제안 ' + n + '개, 순번·UTF-16 위치 = 원문 일치·겹침 없음·금지 표현 없음), EP-RV-02 목록 1건, DB 검토 → v2·작업·상품·계정 프로필 연결, 화면에 요약·보완 정보·사실 확인·제안 표시(' + LABEL + '), 종료 뒤 폴링 멈춤, 문서 불변')

  // ── 4. 호출 수: 브라우저 접수 1건, 차단 0건, 이 실행의 새 AI 작업 1건(baze)
  const jobsAfter = dbRows('SELECT ai_job_id AS id, provider, purpose, status FROM ai_job WHERE ai_job_id > ' + Number(jobsBefore.maxId))
  record('NEW_JOBS', jobsAfter)
  assert.equal(jobsAfter.length, 1)
  assert.deepEqual(blocked, [])
  assert.equal(count('POST', reRV01), 1)
  assert.deepEqual(log.pageErrors, [])
  pass('이 실행의 새 AI 작업 1건(' + jobsAfter[0].provider + ' ' + jobsAfter[0].purpose + '), EP-RV-01 1건, 생성 접수 차단 0건, 페이지 오류 0건')
  await browser.close()
})().catch((error) => {
  console.error(error)
  process.exit(1)
})
