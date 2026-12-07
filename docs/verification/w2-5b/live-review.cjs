// W2-5B 제작 5단계 AI 검토·개선 제안·반영 실서버 브라우저 검증:
// 브라우저(Chromium) → Vite 프록시 → Spring Boot(AI_PROVIDER=mock, ai.mock-delay=PT3S) → V13 격리 MySQL(ax_coaching_auth_isolated_test).
// 실행 절차는 ../auth-frontend/lib.cjs 머리말과 같다(서버 DB_URL은 위 격리 스키마). 실제 외부 BAZE 호출은 없다.
//   PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<git 제외 폴더> node live-review.cjs
// 격리 스키마에 계정·작업·문서·버전·검토·AI 작업 행을 남긴다(지우지 않음).
const path = require('node:path')
const fs = require('node:fs')
const { assert, sleep, until, launch, open, harness, dbRows, uniq, signUpThroughUi, logInThroughUi, logOutThroughUi, BASE } = require('../auth-frontend/lib.cjs')
const { completeOnboarding, key } = require('../auth-frontend/onboarding-fixture.cjs')

const OUT = process.env.OUT || path.join(require('node:os').tmpdir(), 'w2-5b-out')
fs.mkdirSync(OUT, { recursive: true })
const pass = (line) => console.log('PASS ' + line)

// 모의 검토(content-review-template-v1)는 ‘글자로 시작해 문장부호로 끝나고 공백 두 칸이 든 줄’마다 공백 정리 제안을 만든다(최대 3개).
const TITLE = 'W2-5B 방짜 그릇 소개'
const V1_BODY = '방짜 그릇을 소개해요.'
const EDIT_BODY = ['작가가  직접 두드려 만들었어요.', '유기를  여러 번 달궈 단단해요.', '선물로  드리기 좋아요.'].join('\n')

;(async () => {
  const browser = await launch()
  const { context, page, log } = await open(browser, 'w2-5b')
  const sent = []
  const got = []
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
  const count = (method, pattern) => sent.filter((s) => s.method === method && pattern.test(s.path)).length
  const lastGot = (method, pattern) => got.filter((g) => g.method === method && pattern.test(g.path)).at(-1)

  // ── 준비: 실제 가입·로그인 → 문답 완료(하네스, 같은 로그인 세션·CSRF) → 작업·문서 → v1 저장·확정(기존 확정본)
  const loginId = uniq('w25b')
  await signUpThroughUi(page, loginId)
  await logInThroughUi(page, loginId)
  const H = harness(page)
  const done = await completeOnboarding(H, { creatorName: '시험 작가', workshopName: 'W2-5B 공방', productName: 'W2-5B 방짜 그릇' })
  let work = await H.ok('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId: done.primaryProductId, title: 'W2-5B 검토 시험' }, { 'Idempotency-Key': key() })
  const workId = work.workProjectId
  work = await H.ok('PATCH', '/api/work-projects/' + workId, { expectedVersion: work.version, context: '선물을 고르는 분께 전하고 싶어요.', concept: '소재 → 과정 → 선물', step: 3 })
  const prepared = await H.ok('POST', '/api/work-projects/' + workId + '/document')
  const docId = prepared.document.contentDocumentId
  const v1 = await H.ok('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: prepared.document.version, title: TITLE, body: V1_BODY })
  const v1Id = v1.revision.contentRevisionId
  await H.ok('PUT', '/api/documents/' + docId + '/confirmation', { expectedVersion: v1.document.version, contentRevisionId: v1Id })
  const D = '/api/documents/' + docId
  const reRV01 = new RegExp('^' + D + '/reviews$')
  const reWR08 = new RegExp('^' + D + '/revisions$')
  const reWR03 = new RegExp('^' + D + '$')
  const reRV03 = /^\/api\/reviews\/\d+$/
  const reRV04 = /^\/api\/reviews\/\d+\/suggestions\/\d+$/
  const reRV05 = /^\/api\/reviews\/\d+\/apply$/
  const reWR10 = new RegExp('^' + D + '/confirmation$')
  const reJob = /^\/api\/ai-jobs\/\d+$/
  const docRow = () => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(docId))[0]
  const revRows = () => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(docId) + ' ORDER BY revision_no')
  const suggestionRows = (reviewId) => dbRows('SELECT content_review_suggestion_id AS id, sequence_no AS no, decision, applied_revision_id AS applied, version FROM content_review_suggestion WHERE content_review_id = ' + Number(reviewId) + ' ORDER BY sequence_no')
  const h1 = () => page.locator('#main-content h1').innerText()
  const step = (title) => until(async () => (await h1()) === title, 'step ' + title)
  const S4 = '본문을 작성해 볼까요?'
  const S5 = '내용이 실제 상품과 맞나요?'
  const S6 = '어떻게 활용할까요?'
  const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').first()
  const dialog = page.locator('dialog[open]')
  const panel = page.locator('details').filter({ has: page.locator('summary', { hasText: '추가 검토와 수정 의견' }) })
  const openPanel = async () => { if ((await panel.getAttribute('open')) === null) await panel.locator('summary').first().click() }
  const reviewButton = () => panel.getByRole('button', { name: /^(문맥 검토 받기|다시 검토 받기)$/ })
  const suggestion = (n) => panel.locator('li[data-decision]').filter({ has: page.getByText('제안 ' + n, { exact: true }) })
  const applyButton = () => panel.getByRole('button', { name: /^선택한 제안 반영하기/ })
  const article = () => page.getByRole('article', { name: '확인할 상품 소개글' })
  const toStep5 = async () => { await next().click(); await step(S5) }
  const nonMock = () => dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
  const nonMockBefore = nonMock()

  // ── A1. 확정본(v1)이 있는 작업 → 7단계 → 본문 수정하기 → 미저장 본문 입력 → ‘내용 확인하기’가 EP-WR-08로 먼저 저장 → 5단계 확인 대상 = 저장한 v2
  await page.goto(BASE + '/work/projects/' + workId)
  await step('작업을 저장했어요.')
  await page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }).locator('summary').click()
  await page.getByRole('button', { name: '본문 수정하기', exact: true }).click()
  await step(S4)
  await page.getByLabel('본문', { exact: true }).fill(EDIT_BODY)
  await toStep5()
  const save = got.filter((g) => g.method === 'POST' && reWR08.test(g.path)).at(-1)
  assert.equal(save.status, 201)
  assert.equal(save.data.revision.body, EDIT_BODY)
  const v2Id = save.data.revision.contentRevisionId
  const v2Version = save.data.document.version
  assert.equal(count('POST', reRV01), 0, 'no review request before save')
  assert.ok((await article().innerText()).includes('작가가  직접 두드려 만들었어요.'))
  assert.equal(await panel.getAttribute('open'), null, 'panel collapsed by default when no review')
  pass('미저장 본문을 4→5 ‘내용 확인하기’에서 EP-WR-08로 먼저 저장(201, v2) → 5단계 확인 대상 고정, 검토 영역은 기본으로 접힘')

  // ── A2. ‘문맥 검토 받기’ 연속 두 번 → EP-RV-01 1회(확인 대상 version·버전 ID, 새 키) → 3중 팔각형 로딩 → 성공 → EP-RV-03 결과 표시
  await openPanel()
  await reviewButton().evaluate((b) => { b.click(); b.click() })
  await until(() => lastGot('POST', reRV01), 'EP-RV-01')
  const rv01 = sent.filter((s) => s.method === 'POST' && reRV01.test(s.path))
  assert.equal(rv01.length, 1, 'one review request for double click')
  assert.deepEqual(rv01[0].body, { expectedVersion: v2Version, contentRevisionId: v2Id })
  assert.match(rv01[0].key, /^[A-Za-z0-9_-]{16,64}$/)
  const acceptedA = lastGot('POST', reRV01)
  assert.equal(acceptedA.status, 202)
  assert.equal(acceptedA.data.purpose, 'CONTENT_REVIEW')
  await until(async () => (await dialog.count()) === 1, 'loading dialog')
  assert.equal(await dialog.locator('polygon').count(), 3)
  assert.equal(await dialog.locator('[data-animated="true"]').count(), 1)
  assert.ok(/검토를 요청하고 있어요|검토 요청을 접수했어요|글을 검토하고 있어요/.test(await dialog.innerText()))
  await page.screenshot({ path: path.join(OUT, 'review-loading-1280.png') })
  await until(async () => (await dialog.innerText()).includes('검토를 마쳤어요.'), 'review succeeded', 30000)
  const polls = count('GET', reJob)
  await dialog.getByRole('button', { name: '결과 보기' }).click()
  const jobA = await H.ok('GET', '/api/ai-jobs/' + acceptedA.data.aiJobId)
  assert.equal(jobA.status, 'SUCCEEDED')
  const reviewA = jobA.result.resourceIds.contentReviewId
  const detailA = await H.ok('GET', '/api/reviews/' + reviewA)
  assert.equal(detailA.review.contentRevisionId, v2Id)
  assert.equal(detailA.suggestions.length, 3)
  await until(async () => (await panel.locator('li[data-decision]').count()) === 3, 'three suggestions shown')
  const panelText = await panel.innerText()
  assert.ok(panelText.includes(detailA.review.summary), 'summary shown')
  assert.ok(panelText.includes('모의 검토'))
  assert.ok(panelText.includes('AI 검토는 사실을 확인하지 않아요.'))
  if (detailA.review.missingInformation) assert.ok(panelText.includes(detailA.review.missingInformation))
  for (const s of detailA.suggestions) {
    const item = suggestion(s.sequenceNo)
    const text = await item.innerText()
    assert.ok(text.includes(s.originalText) && text.includes(s.replacementText) && text.includes(s.reason), 'suggestion ' + s.sequenceNo)
    assert.ok(text.includes('미결정'))
  }
  assert.ok(!/점수|\d+점/.test(panelText), 'no invented score')
  await sleep(4500)
  assert.equal(count('GET', reJob), polls, 'polling stopped after terminal')
  assert.deepEqual(docRow(), { cur: Number(v2Id), conf: Number(v1Id), version: Number(v2Version) }, 'review did not change the document')
  await page.screenshot({ path: path.join(OUT, 'review-result-1280.png'), fullPage: true })
  await panel.screenshot({ path: path.join(OUT, 'panel-result-1280.png') })
  pass('EP-RV-01 202(연속 클릭에도 1회, body={expectedVersion, contentRevisionId}=확인 대상) → 팔각형 로딩 → SUCCEEDED → EP-RV-03 요약·정보·제안 3개(서버 값 그대로, 점수 없음), 종료 뒤 폴링 멈춤, 문서 불변')

  // ── A3. 제안 2 보류 → EP-RV-04 {expectedVersion: '0', decision: DEFERRED} → ‘보류함’, DB DEFERRED
  await suggestion(2).getByRole('button', { name: '제안 2 보류', exact: true }).click()
  await until(async () => (await suggestion(2).innerText()).includes('보류함'), 'deferred')
  const patch = sent.filter((s) => s.method === 'PATCH' && reRV04.test(s.path))
  assert.equal(patch.length, 1)
  assert.deepEqual(patch[0].body, { expectedVersion: '0', decision: 'DEFERRED' })
  assert.equal(suggestionRows(reviewA)[1].decision, 'DEFERRED')
  pass('제안 보류 EP-RV-04 1회(제안 version 0) → 화면 ‘보류함’, 서버 DEFERRED(본문 불변)')

  // ── A4. 보류 해제 요청이 서버에 닿지 못함(네트워크 중단) → 오류 안내 + EP-RV-03 재조회, 서버·화면 모두 DEFERRED 유지
  await page.route(/\/api\/reviews\/\d+\/suggestions\/\d+$/, (route) => route.abort('connectionfailed'), { times: 1 })
  const rv03Before = count('GET', reRV03)
  await suggestion(2).getByRole('button', { name: '제안 2 보류 해제', exact: true }).click()
  await until(async () => (await panel.innerText()).includes('보류 표시가 저장됐는지 확인하지 못했어요'), 'decision unknown message')
  await until(() => count('GET', reRV03) > rv03Before, 'reread after unknown decision')
  await until(async () => (await suggestion(2).innerText()).includes('보류함'), 'still deferred')
  assert.equal(suggestionRows(reviewA)[1].decision, 'DEFERRED')
  pass('보류 해제 응답 유실(요청 미도달) → 다시 보내지 않고 EP-RV-03 재조회, 서버·화면 DEFERRED 유지')

  // ── A5. 새로고침 → 4단계 → ‘내용 확인하기’(저장할 변경 없음, EP-WR-08 없음) → 5단계에서 그 버전의 최신 검토(EP-RV-02 size=1 → EP-RV-03) 복원
  const savesBefore = count('POST', reWR08)
  await page.reload()
  await step(S4)
  await toStep5()
  assert.equal(count('POST', reWR08), savesBefore, 'no save when clean')
  await until(async () => (await panel.locator('li[data-decision]').count()) === 3, 'review restored after reload')
  const list = sent.filter((s) => s.method === 'GET' && reRV01.test(s.path)).at(-1)
  assert.equal(list.search, '?page=0&size=1&contentRevisionId=' + v2Id)
  assert.ok((await suggestion(2).innerText()).includes('보류함'))
  assert.equal(await panel.getAttribute('open'), '', 'panel open when a review exists')
  pass('새로고침 뒤 5단계 진입 시 EP-RV-02(contentRevisionId=v2, size=1) → EP-RV-03으로 검토 결과·보류 상태 복원')

  // ── A6. 제안 1·2(보류한 제안 포함, RU-04) 선택 → 확인 대화상자 → ‘반영하기’ 연속 두 번 → EP-RV-05 1회 → 201 → 재조회·확인 대상 재고정(v3)
  await suggestion(1).getByLabel('제안 1 반영하기', { exact: true }).check()
  await suggestion(2).getByLabel('제안 2 반영하기', { exact: true }).check()
  await until(async () => (await applyButton().innerText()).includes('(2개)'), 'apply count')
  await applyButton().click()
  const confirm = page.getByRole('dialog', { name: '선택한 제안을 반영할까요?' })
  await confirm.waitFor()
  assert.ok((await confirm.innerText()).includes(detailA.suggestions[0].replacementText))
  const wr03Before = count('GET', reWR03)
  await confirm.getByRole('button', { name: /^반영하기/ }).evaluate((b) => { b.click(); b.click() })
  await until(() => lastGot('POST', reRV05), 'EP-RV-05')
  const rv05 = sent.filter((s) => s.method === 'POST' && reRV05.test(s.path))
  assert.equal(rv05.length, 1, 'one apply request')
  assert.deepEqual(rv05[0].body, { expectedDocumentVersion: v2Version, suggestions: [
    { contentReviewSuggestionId: detailA.suggestions[0].contentReviewSuggestionId, expectedVersion: '0' },
    { contentReviewSuggestionId: detailA.suggestions[1].contentReviewSuggestionId, expectedVersion: '1' }] })
  const applied = lastGot('POST', reRV05)
  assert.equal(applied.status, 201)
  assert.equal(applied.data.revision.sourceType, 'REVIEW_APPLIED')
  const v3Id = applied.data.revision.contentRevisionId
  await until(async () => (await page.getByRole('status').filter({ hasText: '제안 2개를 반영해 새 버전 v3을 만들었어요.' }).count()) === 1, 'applied status')
  assert.ok(count('GET', reWR03) > wr03Before, 'EP-WR-03 reread after apply')
  const bodyV3 = applied.data.revision.body
  assert.equal(bodyV3, EDIT_BODY.replace('작가가  직접', '작가가 직접').replace('유기를  여러', '유기를 여러'))
  assert.ok((await article().innerText()).includes('작가가 직접 두드려 만들었어요.'))
  assert.equal(await article().locator('mark').count(), 2, 'changed ranges highlighted')
  assert.deepEqual(await article().locator('mark').allInnerTexts(), [detailA.suggestions[0].replacementText, detailA.suggestions[1].replacementText])
  assert.ok(await next().isEnabled(), 'confirm enabled for the re-fixed target')
  const rows = revRows()
  assert.deepEqual(rows.map((r) => [r.no, r.source]), [[1, 'MANUAL_EDIT'], [2, 'MANUAL_EDIT'], [3, 'REVIEW_APPLIED']])
  assert.equal(rows[0].body, V1_BODY)
  assert.equal(rows[1].body, EDIT_BODY)
  assert.equal(rows[2].job, null)
  assert.equal(rows[2].confirmedAt, null)
  assert.ok(rows[0].confirmedAt)
  assert.deepEqual(docRow(), { cur: Number(v3Id), conf: Number(v1Id), version: Number(v2Version) + 1 })
  assert.deepEqual(suggestionRows(reviewA).map((s) => [s.decision, s.applied ? String(s.applied) : null]), [['APPLIED', v3Id], ['APPLIED', v3Id], ['PENDING', null]])
  await page.screenshot({ path: path.join(OUT, 'applied-1280.png'), fullPage: true })
  await panel.screenshot({ path: path.join(OUT, 'panel-applied-1280.png') })
  pass('보류한 제안 포함 2개 선택 → EP-RV-05 1회(연속 클릭에도, 문서·제안 version) 201 → REVIEW_APPLIED v3(ai_job_id NULL, 미확정), current v3·확정본 v1 유지·문서 version +1, v1·v2 본문 보존 → EP-WR-03 재조회로 v3을 확인 대상으로 재고정·바뀐 범위 강조·확정 버튼 활성(자동 확정 없음)')

  // ── A7. 같은 검토의 남은 제안은 ‘이전 버전 기준’으로 선택·반영이 꺼진다(반영함 표시)
  await until(async () => (await panel.innerText()).includes('이전 버전(v2)을 검토한 결과라 반영할 수 없어요.'), 'stale review reason')
  assert.ok(await suggestion(3).getByLabel('제안 3 반영하기', { exact: true }).isDisabled())
  assert.ok((await suggestion(1).innerText()).includes('반영함'))
  assert.equal(await suggestion(1).getByLabel('제안 1 반영하기', { exact: true }).count(), 0)
  pass('반영 뒤 같은 검토의 남은 제안은 선택 불가(이전 버전 기준 이유 표시), 반영한 제안은 ‘반영함’')

  // ── A8. 새로고침 → 4단계 편집 칸 = v3(검토 제안 반영) → 5단계(v3, 검토 기록 없음·이력에 v2 검토)
  await page.reload()
  await step(S4)
  assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), bodyV3)
  assert.ok((await page.locator('main').innerText()).includes('검토 제안 반영'))
  await toStep5()
  await until(async () => (await panel.textContent()).includes('이 글을 검토한 기록이 아직 없어요.'), 'no review for v3')
  assert.equal(await panel.getAttribute('open'), null)
  await openPanel()
  await panel.locator('summary', { hasText: '검토 기록' }).click()
  await until(async () => (await panel.innerText()).includes('v2 검토'), 'history lists v2 review')
  assert.ok((await panel.innerText()).includes('이전 버전을 검토함'))
  pass('새로고침 뒤 반영 결과 복원: 4단계 편집 칸 v3·‘검토 제안 반영’, 5단계 확인 대상 v3, 검토 기록에 v2 검토(이전 버전)')

  // ── B1. v3 검토 접수 직후 새로고침 → 작업 추적 기록으로 이어 조회 → 4단계에 ‘v3 검토가 끝났어요’ → 5단계에서 결과 표시
  await reviewButton().click()
  await until(() => lastGot('POST', reRV01)?.data?.aiJobId && lastGot('POST', reRV01).data.aiJobId !== acceptedA.data.aiJobId, 'job B accepted')
  const jobB = lastGot('POST', reRV01).data.aiJobId
  const stored = await page.evaluate(() => Object.keys(sessionStorage).filter((k) => k.includes('work-document-review:')))
  assert.equal(stored.length, 1)
  assert.match(stored[0], new RegExp('^ax-coaching-platform:account:\\d+:ax-coaching-platform:depth:work-document-review:' + docId + '$'))
  const postsB = count('POST', reRV01)
  await page.reload()
  await step(S4)
  await until(async () => (await page.getByRole('status').filter({ hasText: 'v3 검토가 끝났어요. 내용 확인 단계에서 볼 수 있어요.' }).count()) === 1, 'finished notice after reload', 30000)
  assert.equal(count('POST', reRV01), postsB, 'no resend after reload')
  assert.ok(sent.some((s) => s.method === 'GET' && s.path === '/api/ai-jobs/' + jobB), 'resumed polling of the same job')
  await toStep5()
  await until(async () => (await panel.locator('li[data-decision]').count()) >= 1 || (await panel.innerText()).includes('바꿀 문장 제안은 없어요.'), 'v3 review shown')
  assert.ok((await panel.innerText()).includes('v3 검토'))
  await page.setViewportSize({ width: 390, height: 844 })
  await page.screenshot({ path: path.join(OUT, 'review-390.png'), fullPage: true })
  await panel.screenshot({ path: path.join(OUT, 'panel-390.png') })
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth)
  assert.equal(overflow, false, 'no horizontal scroll at 390px')
  await page.setViewportSize({ width: 1280, height: 900 })
  pass('검토 중 새로고침 → 같은 작업 이어 조회(재전송 없음, 계정 범위 sessionStorage 기록) → 4단계 완료 안내 → 5단계 결과 표시, 390px 가로 넘침 없음')

  // ── B2. 검토 뒤 다른 곳에서 글이 바뀜(EP-WR-08, v4) → 반영 시도 → 409 VERSION_CONFLICT → 반영 안 됨, 무효 안내, 새 REVIEW_APPLIED 없음
  const docNow = await H.ok('GET', D)
  await H.ok('POST', D + '/revisions', { expectedVersion: docNow.document.version, title: TITLE, body: bodyV3 + '\n다른 탭에서 고친  문장이에요.' })
  const before = revRows().length
  // 남은 제안이 없으면(모의 규칙상 v3에는 공백 두 칸 줄이 1개 남음) 제안 1을 고른다.
  await suggestion(1).getByLabel('제안 1 반영하기', { exact: true }).check()
  await applyButton().click()
  await page.getByRole('dialog', { name: '선택한 제안을 반영할까요?' }).getByRole('button', { name: /^반영하기/ }).click()
  await until(() => lastGot('POST', reRV05)?.status === 409, 'apply conflict')
  assert.equal(lastGot('POST', reRV05).error.code, 'VERSION_CONFLICT')
  await until(async () => (await panel.innerText()).includes('검토한 뒤 이 상품 소개글이 바뀌어 반영하지 않았어요.'), 'conflict message')
  await until(async () => (await page.getByRole('alert').filter({ hasText: '확인하는 동안 서버의 상품 소개글이 바뀌었어요' }).count()) === 1, 'target invalid')
  assert.ok(await next().isDisabled(), 'confirm disabled after conflict')
  assert.equal(revRows().length, before, 'the rejected apply added no revision (before already includes the other-tab v4)')
  assert.equal(revRows().at(-1).source, 'MANUAL_EDIT')
  assert.equal(revRows().filter((r) => r.source === 'REVIEW_APPLIED').length, 1)
  pass('검토 뒤 서버 글 변경 → EP-RV-05 409 VERSION_CONFLICT → 반영 없음(새 REVIEW_APPLIED 0), 확인 대상 무효·확정 버튼 비활성·이유 안내')

  // ── B3. 최신 글(v4)로 다시 확인 → 검토 접수 → ‘검토 결과 받지 않기’ → CANCELLED, 검토 행 없음, 글 불변
  await page.getByRole('button', { name: '본문 단계로 돌아가기' }).first().click()
  await step(S4)
  await toStep5()
  const docBeforeCancel = docRow()
  await openPanel()
  await reviewButton().click()
  await until(async () => (await dialog.getByRole('button', { name: '검토 결과 받지 않기' }).count()) === 1, 'cancel button')
  const jobC = lastGot('POST', reRV01).data.aiJobId
  await dialog.getByRole('button', { name: '검토 결과 받지 않기' }).click()
  await until(async () => (await dialog.innerText()).includes('검토 결과를 받지 않기로 했어요.'), 'cancelled', 30000)
  assert.equal(dbRows('SELECT status FROM ai_job WHERE ai_job_id = ' + Number(jobC))[0].status, 'CANCELLED')
  assert.equal(dbRows('SELECT COUNT(*) AS n FROM content_review WHERE ai_job_id = ' + Number(jobC))[0].n, 0)
  assert.deepEqual(docRow(), docBeforeCancel)
  await dialog.getByRole('button', { name: '닫기' }).click()
  pass('검토 결과 받지 않기(D-AI-02) → CANCELLED, 검토 행 없음, 문서·버전 불변')

  // ── B3b. v4 검토 → 제안 1 반영 요청이 서버에서 커밋된 뒤 응답만 유실 → 다시 보내지 않고 EP-RV-03으로 반영을 확인 → 재조회·재고정(v5)
  await reviewButton().click()
  await until(async () => (await dialog.innerText()).includes('검토를 마쳤어요.'), 'v4 review succeeded', 30000)
  await dialog.getByRole('button', { name: '결과 보기' }).click()
  await until(async () => (await panel.innerText()).includes('v4 검토') && (await panel.locator('li[data-decision]').count()) >= 1, 'v4 review shown')
  const applyPosts = count('POST', reRV05)
  await page.route(/\/api\/reviews\/\d+\/apply$/, async (route) => { await route.fetch(); await route.abort('connectionfailed') }, { times: 1 })
  await suggestion(1).getByLabel('제안 1 반영하기', { exact: true }).check()
  await applyButton().click()
  await page.getByRole('dialog', { name: '선택한 제안을 반영할까요?' }).getByRole('button', { name: /^반영하기/ }).click()
  await until(async () => (await page.getByRole('status').filter({ hasText: /제안 1개를 반영해 새 버전 v5을 만들었어요/ }).count()) === 1, 'verified apply after lost response', 30000)
  assert.equal(count('POST', reRV05), applyPosts + 1, 'no automatic resend after lost response')
  assert.equal(revRows().filter((r) => r.source === 'REVIEW_APPLIED').length, 2, 'exactly one new REVIEW_APPLIED')
  assert.equal(String(docRow().cur), revRows().at(-1).id.toString())
  assert.ok(await next().isEnabled())
  pass('반영 응답 유실(서버 커밋 뒤) → 자동 재전송 없이 EP-RV-03으로 APPLIED 확인 → EP-WR-03 재조회로 v5 재고정, 새 버전 1개뿐')

  // ── B4. 검토 접수 직후 로그아웃 → 브라우저 폴링 중단, 서버 작업은 끝까지 진행(취소 아님)
  const postsD = got.filter((g) => g.method === 'POST' && reRV01.test(g.path)).length
  await reviewButton().click()
  await until(() => got.filter((g) => g.method === 'POST' && reRV01.test(g.path)).length === postsD + 1 && lastGot('POST', reRV01).status === 202, 'job D accepted')
  const jobD = lastGot('POST', reRV01).data.aiJobId
  await dialog.getByRole('button', { name: '닫기' }).click()
  // 집중 작업 화면에는 로그아웃이 없으므로 ‘나중에 이어하기’로 앱 안에서 제작 화면으로 나간다(새로고침 없음: 추적기가 살아 있는 상태). 그 사이에도 폴링은 이어진다.
  await page.getByRole('link', { name: '나중에 이어하기' }).click()
  await page.waitForURL(BASE + '/work')
  const leftAt = Date.now()
  await sleep(2500)
  assert.ok(sent.some((s) => s.t > leftAt && s.path === '/api/ai-jobs/' + jobD), 'polling continues after leaving the screen')
  await logOutThroughUi(page)
  const at = Date.now()
  await sleep(6000)
  assert.equal(sent.filter((s) => s.t > at && reJob.test(s.path)).length, 0, 'no polling after logout')
  await until(() => dbRows('SELECT status FROM ai_job WHERE ai_job_id = ' + Number(jobD))[0].status === 'SUCCEEDED', 'server job finished', 30000)
  pass('화면 이탈 뒤에도 폴링 계속, 로그아웃 뒤 AI 작업 폴링 0건, 서버 검토 작업은 SUCCEEDED까지 진행(화면 이탈·로그아웃은 취소 아님)')

  assert.equal(nonMock(), nonMockBefore, 'no non-mock AI jobs')
  assert.deepEqual(log.pageErrors, [])
  console.log('requests: RV-01 ' + count('POST', reRV01) + ', RV-04 ' + count('PATCH', reRV04) + ', RV-05 ' + count('POST', reRV05) + ', WR-08 ' + count('POST', reWR08) + ', WR-10 ' + count('PUT', reWR10))
  pass('실제 외부 AI 호출 0회(mock 외 작업 0건), 페이지 오류 0건')
  await browser.close()
})().catch(async (error) => {
  console.error(error)
  process.exitCode = 1
  process.exit(1)
})
