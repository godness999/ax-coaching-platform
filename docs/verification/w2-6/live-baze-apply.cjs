// W2-6 3단계: 실제 BAZE 검토 결과(live-baze-review.cjs가 만든 검토)로 보류·보류 해제·선택 반영·확정을 화면에서 검증한다.
// 같은 baze 서버를 그대로 쓰지만 AI 호출은 없다: 브라우저의 검토·생성 접수는 서버에 닿기 전에 끊고, 실행 전후 ai_job 행 수가 같아야 한다.
//   PW_CORE=... BASE=http://127.0.0.1:5187 OUT=<같은 폴더> node live-baze-apply.cjs --isolated --defer=<순번> --apply=<순번,순번>
// --apply는 실제 AI 제안을 읽고 적용할 만한 제안만 고른다(전부가 아니어도 된다: 고르지 않은 제안은 PENDING으로 남아야 한다).
const path = require('node:path')
const fs = require('node:fs')
const { assert, until, launch, open, harness, dbRows, logInThroughUi, BASE } = require('../auth-frontend/lib.cjs')

const OUT = process.env.OUT || path.join(__dirname, 'out')
const state = JSON.parse(fs.readFileSync(path.join(OUT, 'state.json'), 'utf8'))
const run = JSON.parse(fs.readFileSync(path.join(OUT, 'review.json'), 'utf8'))
const arg = (name) => process.argv.find((a) => a.startsWith('--' + name + '='))?.split('=')[1] ?? null
const pass = (line) => console.log('PASS ' + line)
const record = (label, value) => console.log(label + ' ' + JSON.stringify(value))

;(async () => {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  if (!run.suggestions?.length) throw new Error('실제 검토에 제안이 없어 반영을 검증할 수 없다(PARTIAL로 보고).')
  const applySeq = (arg('apply') ?? '').split(',').filter(Boolean).map(Number)
  const deferSeq = Number(arg('defer'))
  assert.ok(applySeq.length >= 1 && applySeq.every((n) => n >= 1 && n <= run.suggestions.length), '--apply')
  assert.ok(deferSeq >= 1 && deferSeq <= run.suggestions.length, '--defer')
  const jobsBefore = dbRows('SELECT COUNT(*) AS n, MAX(ai_job_id) AS maxId FROM ai_job')[0]

  const browser = await launch()
  const { page, log } = await open(browser, 'w2-6-apply')
  const sent = []
  const got = []
  const blocked = []
  const watched = /\/api\/(documents|reviews|ai-jobs)/
  page.on('request', (r) => {
    const u = new URL(r.url())
    if (r.headers()['x-verify-harness'] || !watched.test(u.pathname)) return
    let body = null
    try { body = r.postData() ? JSON.parse(r.postData()) : null } catch { /* 본문 없음 */ }
    sent.push({ t: Date.now(), method: r.method(), path: u.pathname, body })
  })
  page.on('response', async (r) => {
    const u = new URL(r.url())
    if (r.request().headers()['x-verify-harness'] || !watched.test(u.pathname)) return
    let body = null
    try { body = await r.json() } catch { /* 본문 없음 */ }
    got.push({ method: r.request().method(), path: u.pathname, status: r.status(), data: body?.data ?? null, error: body?.error ?? null })
  })
  // 이 단계는 AI 접수가 없어야 한다: 검토·생성 접수는 서버에 보내지 않고 기록한다.
  await page.route(/\/api\//, async (route) => {
    const req = route.request()
    const p = new URL(req.url()).pathname
    if (req.method() === 'POST' && /\/(generations|composition-generations|reviews)$/.test(p)) { blocked.push(p); return route.abort('blockedbyclient') }
    return route.continue()
  })
  const count = (method, pattern) => sent.filter((s) => s.method === method && pattern.test(s.path)).length
  const lastGot = (method, pattern) => got.filter((g) => g.method === method && pattern.test(g.path)).at(-1)

  await logInThroughUi(page, state.loginId)
  const H = harness(page)
  const docId = state.docId
  const D = '/api/documents/' + docId
  const reWR08 = new RegExp('^' + D + '/revisions$')
  const reRV04 = /^\/api\/reviews\/\d+\/suggestions\/\d+$/
  const reRV05 = /^\/api\/reviews\/\d+\/apply$/
  const reWR10 = new RegExp('^' + D + '/confirmation$')
  const docRow = () => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(docId))[0]
  const revRows = () => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(docId) + ' ORDER BY revision_no')
  const sugRows = () => dbRows('SELECT content_review_suggestion_id AS id, sequence_no AS no, decision, applied_revision_id AS applied, version FROM content_review_suggestion WHERE content_review_id = ' + Number(run.reviewId) + ' ORDER BY sequence_no')
  const h1 = () => page.locator('#main-content h1').innerText()
  const step = (title) => until(async () => (await h1()) === title, 'step ' + title)
  const S4 = '본문을 작성해 볼까요?'
  const S5 = '내용이 실제 상품과 맞나요?'
  const S6 = '어떻게 활용할까요?'
  const S7 = '작업을 저장했어요.'
  const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').first()
  const panel = page.locator('details').filter({ has: page.locator('summary', { hasText: '추가 검토와 수정 의견' }) })
  const suggestion = (n) => panel.locator('li[data-decision]').filter({ has: page.getByText('제안 ' + n, { exact: true }) })
  const applyButton = () => panel.getByRole('button', { name: /^선택한 제안 반영하기/ })
  const article = () => page.getByRole('article', { name: '확인할 상품 소개글' })
  const revsBefore = revRows()
  const v1Before = revsBefore[0]
  assert.equal(revsBefore.length, 2)

  // ── 1. 다시 열기 → 4단계(v2) → ‘내용 확인하기’(변경 없음: EP-WR-08 없음) → 5단계에서 실제 검토 결과 복원(EP-RV-02 → EP-RV-03)
  await page.goto(BASE + '/work/projects/' + state.workId)
  await until(async () => [S4, S5].includes(await h1()), 'step 4 or 5')
  if ((await h1()) === S4) { await next().click(); await step(S5) }
  assert.equal(count('POST', reWR08), 0)
  const n = run.suggestions.length
  await until(async () => (await panel.locator('li[data-decision]').count()) === n, 'real review restored')
  const label = run.review.simulated ? '모의 검토' : 'AI 검토'
  assert.ok((await panel.innerText()).includes(label))
  pass('새 로그인 세션으로 다시 열기 → 5단계 확인 대상 v2(저장 요청 없음) → 검토 결과(제안 ' + n + '개, ' + label + ') 복원')

  // ── 2. 보류 → 보류 해제(EP-RV-04 2회, 제안 version 0 → 1 → 2), 본문 불변
  const doc0 = docRow()
  await suggestion(deferSeq).getByRole('button', { name: '제안 ' + deferSeq + ' 보류', exact: true }).click()
  await until(async () => (await suggestion(deferSeq).innerText()).includes('보류함'), 'deferred')
  assert.equal(sugRows()[deferSeq - 1].decision, 'DEFERRED')
  await suggestion(deferSeq).getByRole('button', { name: '제안 ' + deferSeq + ' 보류 해제', exact: true }).click()
  await until(async () => (await suggestion(deferSeq).innerText()).includes('미결정'), 'undeferred')
  const patches = sent.filter((s) => s.method === 'PATCH' && reRV04.test(s.path))
  assert.deepEqual(patches.map((p) => p.body), [{ expectedVersion: '0', decision: 'DEFERRED' }, { expectedVersion: '1', decision: 'PENDING' }])
  assert.deepEqual(got.filter((g) => g.method === 'PATCH').map((g) => g.status), [200, 200])
  const afterUndefer = sugRows()[deferSeq - 1]
  assert.equal(afterUndefer.decision, 'PENDING')
  assert.equal(String(afterUndefer.version), '2')
  assert.deepEqual(docRow(), doc0, 'decisions do not touch the document')
  pass('제안 ' + deferSeq + ' 보류(EP-RV-04 200, DEFERRED) → 보류 해제(200, PENDING, 제안 version 2), 화면 ‘보류함’→‘미결정’, 문서 불변')

  // ── 3. 선택 반영: 체크 → 확인 창 → ‘반영하기’ → EP-RV-05 201 → REVIEW_APPLIED v3, 확인 대상 재고정, 변경 구간 강조
  for (const s of applySeq) await suggestion(s).getByLabel('제안 ' + s + ' 반영하기', { exact: true }).check()
  await until(async () => (await applyButton().innerText()).includes('(' + applySeq.length + '개)'), 'apply count')
  await applyButton().click()
  const confirm = page.getByRole('dialog', { name: '선택한 제안을 반영할까요?' })
  await confirm.waitFor()
  for (const s of applySeq) assert.ok((await confirm.innerText()).includes(run.suggestions[s - 1].replacementText), 'confirm lists ' + s)
  await confirm.screenshot({ path: path.join(OUT, '3a-apply-confirm.png') })
  await confirm.getByRole('button', { name: /^반영하기/ }).click()
  await until(() => lastGot('POST', reRV05), 'EP-RV-05')
  const rv05 = sent.filter((s) => s.method === 'POST' && reRV05.test(s.path))
  assert.equal(rv05.length, 1)
  const chosen = applySeq.map((s) => run.suggestions[s - 1])
  assert.deepEqual(rv05[0].body, { expectedDocumentVersion: String(doc0.version), suggestions: chosen.map((s) => ({ contentReviewSuggestionId: s.contentReviewSuggestionId, expectedVersion: s.sequenceNo === deferSeq ? '2' : '0' })) })
  const applied = lastGot('POST', reRV05)
  record('APPLY', { http: applied.status, error: applied.error })
  assert.equal(applied.status, 201)
  assert.equal(applied.data.revision.sourceType, 'REVIEW_APPLIED')
  const v3Id = applied.data.revision.contentRevisionId
  let expected = run.reviewBody
  for (const s of [...chosen].sort((a, b) => b.startOffset - a.startOffset)) expected = expected.slice(0, s.startOffset) + s.replacementText + expected.slice(s.endOffset)
  assert.equal(applied.data.revision.body, expected, 'only the selected suggestions were applied')
  assert.equal(applied.data.revision.title, state.title, 'title unchanged')
  record('APPLIED_BODY', expected)
  await until(async () => (await page.getByRole('status').filter({ hasText: '제안 ' + applySeq.length + '개를 반영해 새 버전 v3을 만들었어요.' }).count()) === 1, 'applied status')
  assert.ok((await article().innerText()).includes(chosen[0].replacementText))
  assert.deepEqual(await article().locator('mark').allInnerTexts(), [...chosen].sort((a, b) => a.startOffset - b.startOffset).map((s) => s.replacementText), 'changed ranges highlighted')
  assert.ok(await next().isEnabled(), 'confirm enabled for re-fixed target v3')
  const rows = revRows()
  assert.deepEqual(rows.map((r) => [r.no, r.source]), [[1, 'MANUAL_EDIT'], [2, 'MANUAL_EDIT'], [3, 'REVIEW_APPLIED']])
  assert.equal(rows[0].body, state.v1Body)
  assert.equal(rows[0].confirmedAt, v1Before.confirmedAt, 'v1 confirmation time unchanged')
  assert.equal(rows[1].body, run.reviewBody, 'reviewed v2 body preserved')
  assert.equal(rows[1].confirmedAt, null)
  assert.equal(rows[2].job, null)
  assert.equal(rows[2].confirmedAt, null)
  assert.deepEqual(docRow(), { cur: Number(v3Id), conf: Number(state.v1Id), version: Number(doc0.version) + 1 }, 'confirmed pointer kept at v1')
  const sugAfter = sugRows()
  assert.deepEqual(sugAfter.map((s) => [s.no, s.decision, s.applied ? String(s.applied) : null]), run.suggestions.map((s) => applySeq.includes(s.sequenceNo) ? [s.sequenceNo, 'APPLIED', v3Id] : [s.sequenceNo, 'PENDING', null]))
  await page.screenshot({ path: path.join(OUT, '3-applied.png'), fullPage: true })
  await panel.screenshot({ path: path.join(OUT, '3-applied-panel.png') })
  pass('제안 ' + applySeq.join('·') + ' 선택 → 확인 창 → EP-RV-05 201 1회(문서·제안 version) → REVIEW_APPLIED v3(고른 제안만 치환, 제목 그대로, ai_job_id NULL, 미확정), current v3·확정본 v1 유지·문서 version +1, v1·v2 본문·v1 확정 시각 보존, 고른 제안만 APPLIED → v3 확인 대상 재고정·변경 구간 강조 ' + applySeq.length + '곳')

  // ── 4. 사용자 직접 확정(EP-WR-10 1회) → 6단계 → 7단계 완료, 새로고침·재조회
  const writesBefore = sent.filter((s) => s.method !== 'GET').length
  await next().click()
  await step(S6)
  const puts = sent.filter((s) => s.method === 'PUT' && reWR10.test(s.path))
  assert.equal(puts.length, 1)
  assert.deepEqual(puts[0].body, { expectedVersion: String(doc0.version + 1), contentRevisionId: v3Id })
  assert.equal(sent.filter((s) => s.method !== 'GET').length - writesBefore, 1, 'only the confirmation write')
  const confirmed = docRow()
  assert.deepEqual(confirmed, { cur: Number(v3Id), conf: Number(v3Id), version: Number(doc0.version) + 2 })
  const rowsC = revRows()
  assert.equal(rowsC.length, 3, 'confirmation adds no revision')
  assert.ok(rowsC[2].confirmedAt, 'v3 confirmed_at set')
  assert.equal(rowsC[0].confirmedAt, v1Before.confirmedAt, 'v1 confirmed_at kept')
  await next().click()
  await step(S7)
  const main7 = await page.locator('main').innerText()
  assert.match(main7, /확정 버전\s*v3\b/)
  assert.match(main7, /확정 글 출처\s*검토 제안 반영/)
  await page.screenshot({ path: path.join(OUT, '4-confirmed.png'), fullPage: true })
  await page.reload()
  await step(S7)
  const main7b = await page.locator('main').innerText()
  assert.match(main7b, /확정 버전\s*v3\b/)
  assert.match(main7b, /확정 글 출처\s*검토 제안 반영/)
  const docNow = await H.ok('GET', D)
  assert.equal(docNow.document.currentRevisionId, v3Id)
  assert.equal(docNow.document.confirmedRevisionId, v3Id)
  assert.equal(docNow.confirmedRevision.body, expected)
  assert.equal(docNow.confirmedRevision.sourceType, 'REVIEW_APPLIED')
  const history = await H.ok('GET', D + '/revisions?page=0&size=20')
  assert.deepEqual(history.items.map((r) => [r.revisionNo, r.sourceType]), [[3, 'REVIEW_APPLIED'], [2, 'MANUAL_EDIT'], [1, 'MANUAL_EDIT']])
  const reviewNow = await H.ok('GET', '/api/reviews/' + run.reviewId)
  assert.deepEqual(reviewNow.suggestions.map((s) => s.decision), sugAfter.map((s) => s.decision))
  assert.equal(reviewNow.review.isCurrentRevision, false)
  pass('5단계 ‘확정’ → EP-WR-10 PUT 1회(expectedVersion·v3 ID, 다른 쓰기 없음) → 확정 v3(새 행 없음, v3 확정 시각 설정, v1 확정 시각 보존) → 6·7단계(확정 버전 v3·출처 검토 제안 반영) → 새로고침 뒤 유지, EP-WR-03 확정본 = 반영 본문, EP-WR-06 v3·v2·v1, EP-RV-03 판정 유지')

  const jobsAfter = dbRows('SELECT COUNT(*) AS n, MAX(ai_job_id) AS maxId FROM ai_job')[0]
  assert.deepEqual(jobsAfter, jobsBefore, 'no new AI jobs in the apply stage')
  assert.deepEqual(blocked, [])
  assert.deepEqual(log.pageErrors, [])
  pass('반영·확정 단계의 새 AI 작업 0건, 검토·생성 접수 시도 0건, 페이지 오류 0건')
  await browser.close()
})().catch((error) => {
  console.error(error)
  process.exit(1)
})
