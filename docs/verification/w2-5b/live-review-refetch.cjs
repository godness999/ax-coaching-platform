// W2-5B-R1 반영 성공 뒤 재조회 실패·복구 실서버 브라우저 검증(live-review.cjs와 같은 환경·실행 절차, 실제 외부 BAZE 호출 없음):
//   PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<git 제외 폴더> node live-review-refetch.cjs
// R1: EP-RV-05 201 직후 EP-WR-03 재조회가 한 번 끊김 → ‘반영은 저장됐어요’ 안내·확정 불가, 서버의 REVIEW_APPLIED·확정본 보존, EP-RV-05 재전송 없음
//     → ‘본문 단계로 돌아가기’ → 4단계 새 본문 → 4→5에서 새 버전을 확인 대상으로 다시 고정.
// R2: 다음 반영 직후 상품 재조회(D-ON-01)가 한 번 끊김 → 같은 안내 → 새로고침으로 복구 → 4→5 → 확정(EP-WR-10)은 최신 반영 버전만 보낸다.
// 격리 스키마에 계정·작업·문서·버전·검토·AI 작업 행을 남긴다(지우지 않음).
const path = require('node:path')
const fs = require('node:fs')
const { assert, sleep, until, launch, open, harness, dbRows, uniq, signUpThroughUi, logInThroughUi, BASE } = require('../auth-frontend/lib.cjs')
const { completeOnboarding, key } = require('../auth-frontend/onboarding-fixture.cjs')

const OUT = process.env.OUT || path.join(require('node:os').tmpdir(), 'w2-5b-out')
fs.mkdirSync(OUT, { recursive: true })
const pass = (line) => console.log('PASS ' + line)

const TITLE = 'W2-5B-R1 방짜 그릇 소개'
const V1_BODY = '방짜 그릇을 소개해요.'
const EDIT_BODY = ['작가가  직접 두드려 만들었어요.', '유기를  여러 번 달궈 단단해요.', '선물로  드리기 좋아요.'].join('\n')

;(async () => {
  const browser = await launch()
  const { page } = await open(browser, 'w2-5b-r1')
  const sent = []
  const got = []
  const watched = /\/api\/(documents|reviews|ai-jobs|onboarding)/
  page.on('request', (r) => {
    const u = new URL(r.url())
    if (r.headers()['x-verify-harness'] || !watched.test(u.pathname)) return
    let body = null
    try { body = r.postData() ? JSON.parse(r.postData()) : null } catch { /* 본문 없음 */ }
    sent.push({ method: r.method(), path: u.pathname, body })
  })
  page.on('response', async (r) => {
    const u = new URL(r.url())
    if (r.request().headers()['x-verify-harness'] || !watched.test(u.pathname)) return
    let body = null
    try { body = await r.json() } catch { /* 본문 없음 */ }
    got.push({ method: r.request().method(), path: u.pathname, status: r.status(), data: body?.data ?? null })
  })
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  const count = (method, pattern) => sent.filter((s) => s.method === method && pattern.test(s.path)).length
  const lastGot = (method, pattern) => got.filter((g) => g.method === method && pattern.test(g.path)).at(-1)

  // ── 준비(live-review.cjs A1과 같음): 가입·로그인 → 문답 완료 → 작업·문서 → v1 저장·확정 → 7단계 → 본문 수정 → 4→5(v2 저장)
  const loginId = uniq('w25br1')
  await signUpThroughUi(page, loginId)
  await logInThroughUi(page, loginId)
  const H = harness(page)
  const done = await completeOnboarding(H, { creatorName: '시험 작가', workshopName: 'W2-5B-R1 공방', productName: 'W2-5B-R1 방짜 그릇' })
  let work = await H.ok('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId: done.primaryProductId, title: 'W2-5B-R1 재조회 시험' }, { 'Idempotency-Key': key() })
  const workId = work.workProjectId
  work = await H.ok('PATCH', '/api/work-projects/' + workId, { expectedVersion: work.version, context: '선물을 고르는 분께 전하고 싶어요.', concept: '소재 → 과정 → 선물', step: 3 })
  const prepared = await H.ok('POST', '/api/work-projects/' + workId + '/document')
  const docId = prepared.document.contentDocumentId
  const v1 = await H.ok('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: prepared.document.version, title: TITLE, body: V1_BODY })
  const v1Id = v1.revision.contentRevisionId
  await H.ok('PUT', '/api/documents/' + docId + '/confirmation', { expectedVersion: v1.document.version, contentRevisionId: v1Id })
  const D = '/api/documents/' + docId
  const reRV01 = new RegExp('^' + D + '/reviews$')
  const reWR03 = new RegExp('^' + D + '$')
  const reWR08 = new RegExp('^' + D + '/revisions$')
  const reWR10 = new RegExp('^' + D + '/confirmation$')
  const reRV05 = /^\/api\/reviews\/\d+\/apply$/
  const reOnboarding = /^\/api\/onboarding$/
  const docRow = () => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(docId))[0]
  const revRows = () => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(docId) + ' ORDER BY revision_no')
  const suggestionRows = (reviewId) => dbRows('SELECT decision, applied_revision_id AS applied FROM content_review_suggestion WHERE content_review_id = ' + Number(reviewId) + ' ORDER BY sequence_no')
  const h1 = () => page.locator('#main-content h1').innerText()
  const step = (title) => until(async () => (await h1()) === title, 'step ' + title)
  const S4 = '본문을 작성해 볼까요?'
  const S5 = '내용이 실제 상품과 맞나요?'
  const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').first()
  const dialog = page.locator('dialog[open]')
  const panel = page.locator('details').filter({ has: page.locator('summary', { hasText: '추가 검토와 수정 의견' }) })
  const openPanel = async () => { if ((await panel.getAttribute('open')) === null) await panel.locator('summary').first().click() }
  const reviewButton = () => panel.getByRole('button', { name: /^(문맥 검토 받기|다시 검토 받기)$/ })
  const suggestion = (n) => panel.locator('li[data-decision]').filter({ has: page.getByText('제안 ' + n, { exact: true }) })
  const applyButton = () => panel.getByRole('button', { name: /^선택한 제안 반영하기/ })
  const article = () => page.getByRole('article', { name: '확인할 상품 소개글' })
  const bodyField = () => page.getByLabel('본문', { exact: true })
  const failedAlert = () => page.getByRole('alert').filter({ hasText: '새 본문을 불러오지 못해 확정할 수 없어요.' })
  const toStep5 = async () => { await next().click(); await step(S5) }
  const nonMock = () => dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
  const nonMockBefore = nonMock()

  await page.goto(BASE + '/work/projects/' + workId)
  await step('작업을 저장했어요.')
  await page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }).locator('summary').click()
  await page.getByRole('button', { name: '본문 수정하기', exact: true }).click()
  await step(S4)
  await bodyField().fill(EDIT_BODY)
  await toStep5()
  const v2 = lastGot('POST', reWR08)
  assert.equal(v2.status, 201)

  // 검토 요청 → 결과(모의 제공자) → 제안 n개 표시
  const review = async (expected) => {
    const before = count('POST', reRV01)
    await openPanel()
    await reviewButton().click()
    await until(() => count('POST', reRV01) === before + 1 && lastGot('POST', reRV01)?.status === 202, 'EP-RV-01')
    await until(async () => (await dialog.count()) === 1 && (await dialog.innerText()).includes('검토를 마쳤어요.'), 'review succeeded', 30000)
    await dialog.getByRole('button', { name: '결과 보기' }).click()
    const job = await H.ok('GET', '/api/ai-jobs/' + lastGot('POST', reRV01).data.aiJobId)
    assert.equal(job.status, 'SUCCEEDED')
    await until(async () => (await panel.locator('li[data-decision]').count()) === expected, expected + ' suggestions shown')
    return job.result.resourceIds.contentReviewId
  }
  // 제안 1 하나만 골라 반영(확인 대화상자 → 반영하기)
  const applyFirst = async () => {
    await suggestion(1).getByLabel('제안 1 반영하기', { exact: true }).check()
    await until(async () => (await applyButton().innerText()).includes('(1개)'), 'apply count')
    await applyButton().click()
    const confirm = page.getByRole('dialog', { name: '선택한 제안을 반영할까요?' })
    await confirm.waitFor()
    await confirm.getByRole('button', { name: /^반영하기/ }).click()
  }

  // ── R1. EP-RV-05 201 직후 EP-WR-03 재조회 실패
  const reviewA = await review(3)
  const docBeforeA = docRow()
  await page.route((url) => url.pathname === D, (route) => route.abort('connectionfailed'), { times: 1 })
  const rv05Before = count('POST', reRV05)
  const wr03Before = count('GET', reWR03)
  await applyFirst()
  await until(async () => (await failedAlert().count()) === 1, 'failed notice after refetch failure')
  const appliedA = lastGot('POST', reRV05)
  assert.equal(appliedA.status, 201)
  assert.equal(appliedA.data.revision.sourceType, 'REVIEW_APPLIED')
  const v3Id = appliedA.data.revision.contentRevisionId
  const v3Body = appliedA.data.revision.body
  assert.equal(v3Body, EDIT_BODY.replace('작가가  직접', '작가가 직접'))
  assert.ok(count('GET', reWR03) > wr03Before, 'EP-WR-03 was attempted')
  assert.match(await failedAlert().innerText(), /반영은 저장됐어요\(v3\)\. 새 본문을 불러오지 못해 확정할 수 없어요\./)
  assert.equal(await page.getByRole('status').filter({ hasText: '새 버전 v3을 만들었어요' }).count(), 0, 'no success-only message')
  assert.ok(await next().isDisabled(), 'confirm disabled while the re-fix failed')
  assert.equal(await article().count(), 0, 'old target not shown as confirmable')
  await sleep(2500)
  assert.equal(count('POST', reRV05), rv05Before + 1, 'no EP-RV-05 resend')
  assert.equal(count('PUT', reWR10), 0, 'no confirmation')
  assert.deepEqual(docRow(), { cur: Number(v3Id), conf: Number(v1Id), version: docBeforeA.version + 1 }, 'REVIEW_APPLIED kept, confirmed pointer unchanged')
  let rows = revRows()
  assert.deepEqual(rows.map((r) => [r.no, r.source]), [[1, 'MANUAL_EDIT'], [2, 'MANUAL_EDIT'], [3, 'REVIEW_APPLIED']])
  assert.equal(rows[0].body, V1_BODY)
  assert.ok(rows[0].confirmedAt)
  assert.equal(rows[2].confirmedAt, null)
  assert.deepEqual(suggestionRows(reviewA).map((s) => s.decision), ['APPLIED', 'PENDING', 'PENDING'])
  await page.screenshot({ path: path.join(OUT, 'refetch-failed-1280.png') })
  // 복구: 본문 단계 → 편집 칸은 새 반영 본문 → 4→5(저장 없음) → 새 버전(v3)을 확인 대상으로 다시 고정
  await failedAlert().getByRole('button', { name: '본문 단계로 돌아가기' }).click()
  await step(S4)
  assert.equal(await bodyField().inputValue(), v3Body, 'editor shows the applied body')
  assert.match(await page.locator('main').innerText(), /v3 · 검토 제안 반영/)
  const savesA = count('POST', reWR08)
  await toStep5()
  assert.equal(count('POST', reWR08), savesA, 'no save for an unchanged body')
  assert.equal(await failedAlert().count(), 0)
  assert.ok((await article().innerText()).includes('작가가 직접 두드려 만들었어요.'), 'target is v3')
  assert.ok(await next().isEnabled(), 'confirm enabled for the re-fixed target')
  assert.equal(count('POST', reRV05), rv05Before + 1, 'still one apply')
  pass('R1 반영 201 뒤 EP-WR-03 재조회 실패 → ‘반영은 저장됐어요(v3)…확정할 수 없어요’, 확정 비활성·성공 문구 없음, EP-RV-05 재전송·확정 0회, 서버 REVIEW_APPLIED v3·확정본 v1 보존 → 본문 단계로 돌아가기 → 편집 칸 v3 → 4→5(저장 없음)로 v3 재고정·확정 가능')

  // ── R2. 다음 반영 직후 상품 재조회(D-ON-01) 실패 → 새로고침으로 복구 → 확정은 최신 반영 버전만
  const reviewB = await review(2)
  await page.route((url) => url.pathname === '/api/onboarding', (route) => route.abort('connectionfailed'), { times: 1 })
  const onboardingBefore = count('GET', reOnboarding)
  await applyFirst()
  await until(async () => (await failedAlert().count()) === 1, 'failed notice after product refetch failure')
  const appliedB = lastGot('POST', reRV05)
  assert.equal(appliedB.status, 201)
  const v4Id = appliedB.data.revision.contentRevisionId
  const v4Body = appliedB.data.revision.body
  assert.ok(count('GET', reOnboarding) > onboardingBefore, 'D-ON-01 was attempted')
  assert.match(await failedAlert().innerText(), /반영은 저장됐어요\(v4\)/)
  assert.ok(await next().isDisabled())
  assert.equal(count('POST', reRV05), rv05Before + 2)
  assert.deepEqual([docRow().cur, docRow().conf], [Number(v4Id), Number(v1Id)])
  assert.deepEqual(suggestionRows(reviewB).map((s) => s.decision), ['APPLIED', 'PENDING'])
  await page.reload()
  await step(S4)
  assert.equal(await bodyField().inputValue(), v4Body, 'reload shows the latest applied body')
  await toStep5()
  assert.ok((await article().innerText()).includes(v4Body.split('\n')[1]), 'target is v4')
  assert.ok(await next().isEnabled())
  const confirmsBefore = count('PUT', reWR10)
  await next().click()
  await until(() => count('PUT', reWR10) === confirmsBefore + 1 && lastGot('PUT', reWR10)?.status === 200, 'EP-WR-10')
  const confirmBody = sent.filter((s) => s.method === 'PUT' && reWR10.test(s.path)).at(-1).body
  assert.equal(confirmBody.contentRevisionId, v4Id, 'confirmation names the latest applied revision')
  assert.equal(count('POST', reRV05), rv05Before + 2, 'no apply resend after reload')
  rows = revRows()
  assert.deepEqual(rows.map((r) => [r.no, r.source]), [[1, 'MANUAL_EDIT'], [2, 'MANUAL_EDIT'], [3, 'REVIEW_APPLIED'], [4, 'REVIEW_APPLIED']])
  assert.equal(rows[0].body, V1_BODY)
  assert.equal(rows[2].body, v3Body)
  assert.ok(rows[0].confirmedAt && rows[3].confirmedAt)
  assert.deepEqual([docRow().cur, docRow().conf], [Number(v4Id), Number(v4Id)])
  pass('R2 반영 201 뒤 상품 재조회(D-ON-01) 실패 → 같은 안내·확정 비활성, 서버 REVIEW_APPLIED v4 보존 → 새로고침 → 편집 칸 v4 → 4→5 → 확정(EP-WR-10 contentRevisionId=v4, 사용자 동작), 이전 버전·v1 확정 시각 보존, EP-RV-05 총 2회')

  assert.equal(nonMock(), nonMockBefore)
  assert.deepEqual(errors, [])
  pass('실제 외부 AI 호출 0회(mock 외 작업 증가 0), 페이지 오류 0건')
  console.log('requests: RV-01 ' + count('POST', reRV01) + ', RV-05 ' + count('POST', reRV05) + ', WR-08 ' + count('POST', reWR08) + ', WR-10 ' + count('PUT', reWR10))
  await browser.close()
})().catch((e) => { console.error(e); process.exit(1) })
