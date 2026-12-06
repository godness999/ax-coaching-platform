// W2-4-7 실서버 검증: 실제 EP-RV-05로 만든 REVIEW_APPLIED 버전을 기존 W1 화면(검토 화면은 아직 없음, W2-5B)이 그대로 읽는지 확인한다.
// 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock) → 격리 MySQL(ax_coaching_isolated_test). 실제 외부 AI는 호출하지 않는다.
// 검토 접수(EP-RV-01)·결과 조회(D-AI-01·EP-RV-03)·반영(EP-RV-05)은 이 스크립트가 HTTP로 직접 호출한다(프론트에 임시 검토 버튼을 만들지 않음).
// 이 스크립트는 W2-5B 검토 화면을 검증하지 않는다. 기존 4·5·7단계·버전 기록·버전 보기·내보내기가 반영 버전을 올바르게 보여 주고
// 반영이 확정을 대신하지 않으며 EP-WR-09로 고를 수 없다는 점만 본다.
// 실행 절차는 live-confirm.cjs 머리말과 같다(같은 서버 인자, mock 지연 PT2S 이상, 같은 서버에 반복 실행 가능):
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-review-applied.cjs --isolated
// 격리 스키마에 작업·문서·버전·검토·AI 작업 행을 남긴다(지우지 않음).
const fs = require('node:fs/promises')
const { BASE, launch, open, assert, until, harness, recordApp, dbRows } = require('../server-products/common.cjs')

const LINES = ['작가가  직접 만들었어요.', '유기를  두드려 빚었어요.', '그릇을  정성껏 닦았어요.']
const SOURCE_BODY = LINES.join('\n')
const TITLE = '실서버 검토 반영 제목'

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
    const key = () => 'w24-ra-' + Date.now() + '-' + Math.random().toString(36).slice(2)
    const button = (name, scope = page) => scope.getByRole('button', { name, exact: true })
    const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const titleField = () => page.getByLabel('소개글 제목', { exact: true })
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const mainText = () => page.locator('main').innerText()
    const sourceNotes = (scope = page) => scope.locator('[data-source-note="REVIEW_APPLIED"]')
    const reviewLabel = '검토 제안 반영'
    const reviewNote = 'AI 검토 제안을 반영한 글이에요. 바뀐 문장의 사실을 직접 확인해 주세요.'
    const historyToggle = () => page.getByRole('button', { name: /^버전 기록 (보기|닫기)$/ })
    const historyText = () => page.locator('section[aria-label="버전 기록"]').innerText()
    const versionDialog = () => page.getByRole('dialog', { name: '저장된 버전 보기' })
    const exportDialog = () => page.getByRole('dialog', { name: '상품 소개글 내보내기' })
    const runExport = () => button('내보내기', exportDialog())
    const appCalls = (method, path) => app.filter(e => e.method === method && e.path === path)
    const docRow = id => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')
    const suggestionRows = review => dbRows('SELECT content_review_suggestion_id AS id, sequence_no AS no, decision, applied_revision_id AS applied, version FROM content_review_suggestion WHERE content_review_id = ' + Number(review) + ' ORDER BY sequence_no')
    const providerCounts = () => dbRows('SELECT provider, COUNT(*) AS n FROM ai_job GROUP BY provider ORDER BY provider')
    const openMore = async () => { const more = page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }); if ((await more.getAttribute('open')) === null) await more.locator('summary').click() }

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0, '시작 전 mock 외 제공자 작업 없음')
    const nonMockBefore = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n

    // ── 1. 작업·문서 준비(HTTP), 원문 저장(EP-WR-08) → 확정(EP-WR-10)으로 ‘기존 확정본’ v1을 만든다 ──
    const work = ok(await H.json('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId, title: '실서버 검토 반영 작업' }, { 'Idempotency-Key': key() }), 201)
    ok(await H.json('PATCH', '/api/work-projects/' + work.workProjectId, { expectedVersion: work.version, context: '실서버 검토 반영 이야기', concept: '소재 → 과정 → 선물', step: 3 }), 200)
    const prepared = ok(await H.json('POST', '/api/work-projects/' + work.workProjectId + '/document'), 201)
    const doc = prepared.document.contentDocumentId
    const saved = ok(await H.json('POST', '/api/documents/' + doc + '/revisions', { expectedVersion: '0', title: TITLE, body: SOURCE_BODY }), 201)
    const v1 = saved.revision.contentRevisionId
    ok(await H.json('PUT', '/api/documents/' + doc + '/confirmation', { expectedVersion: saved.document.version, contentRevisionId: v1 }), 200)
    assert.equal(docRow(doc).conf.toString(), v1)
    const confirmedAtV1 = revRows(doc)[0].confirmedAt
    assert.ok(confirmedAtV1, '원문 v1 확정 시각')
    console.log('PASS 1 작업·문서 준비, 원문 v1 저장·확정(기존 확정본)')

    // ── 2. 검토 접수(EP-RV-01, mock) → 작업 성공 대기(D-AI-01) → 검토 상세(EP-RV-03) ──
    const version = ok(await H.json('GET', '/api/documents/' + doc), 200).document.version
    const accepted = await H.json('POST', '/api/documents/' + doc + '/reviews', { expectedVersion: version, contentRevisionId: v1 }, { 'Idempotency-Key': key() })
    assert.equal(accepted.status, 202, JSON.stringify(accepted.body))
    const jobPath = accepted.body.data.statusUrl
    let job
    await until(async () => { job = ok(await H.json('GET', jobPath), 200); assert.notEqual(job.status, 'FAILED', JSON.stringify(job)); return job.status === 'SUCCEEDED' }, 'review job succeeded', 60000)
    assert.equal(job.simulated, true)
    assert.equal(job.result.type, 'CONTENT_REVIEW')
    const detail = ok(await H.json('GET', job.result.url), 200)
    assert.equal(detail.suggestions.length, 3, 'mock 제공자는 줄마다 제안 한 개')
    assert.ok(detail.suggestions.every(s => s.decision === 'PENDING' && s.version === '0'))
    const reviewId = detail.review.contentReviewId
    console.log('PASS 2 EP-RV-01 접수 202 → mock 검토 SUCCEEDED → EP-RV-03 제안 3개(PENDING)')

    // ── 3. 실제 EP-RV-05 반영(제안 1·3) ──
    const s1 = detail.suggestions[0]
    const s3 = detail.suggestions[2]
    const applyBody = { expectedDocumentVersion: version, suggestions: [{ contentReviewSuggestionId: s1.contentReviewSuggestionId, expectedVersion: s1.version }, { contentReviewSuggestionId: s3.contentReviewSuggestionId, expectedVersion: s3.version }] }
    const applied = await H.json('POST', '/api/reviews/' + reviewId + '/apply', applyBody)
    assert.equal(applied.status, 201, JSON.stringify(applied.body))
    const v2 = applied.body.data.revision.contentRevisionId
    assert.equal(applied.body.meta.replayed, false)
    assert.equal(applied.body.data.revision.sourceType, 'REVIEW_APPLIED')
    const expectedBody = [LINES[0].replace('  ', ' '), LINES[1], LINES[2].replace('  ', ' ')].join('\n')
    assert.equal(applied.body.data.revision.body, expectedBody)
    const rowsAfterApply = revRows(doc)
    assert.equal(rowsAfterApply.length, 2)
    assert.equal(rowsAfterApply[1].source, 'REVIEW_APPLIED')
    assert.equal(rowsAfterApply[1].job, null)
    assert.equal(rowsAfterApply[1].confirmedAt, null)
    assert.equal(rowsAfterApply[0].confirmedAt, confirmedAtV1, '기존 확정본의 확정 시각 불변')
    const afterApply = docRow(doc)
    assert.equal(String(afterApply.cur), v2)
    assert.equal(String(afterApply.conf), v1, '확정 포인터는 기존 확정본 그대로')
    assert.deepEqual(suggestionRows(reviewId).map(r => [r.no, r.decision]), [[1, 'APPLIED'], [2, 'PENDING'], [3, 'APPLIED']])
    const detailApi = ok(await H.json('GET', '/api/documents/' + doc), 200)
    assert.equal(detailApi.document.state, 'DRAFT_WITH_CONFIRMED_VERSION')
    assert.equal(detailApi.currentRevision.sourceType, 'REVIEW_APPLIED')
    assert.equal(detailApi.confirmedRevision.contentRevisionId, v1)
    console.log('PASS 3 실제 EP-RV-05 201: REVIEW_APPLIED v2(현재 글), 확정 포인터·확정 시각 불변, 고른 제안만 APPLIED')

    // ── 4. 기존 W1 화면에서 작업 다시 열기: 4단계 현재 글 v2 · 검토 제안 반영, 확정본은 v1 ──
    await page.goto(BASE + '/work/projects/' + work.workProjectId)
    await heading(step4)
    assert.equal(await titleField().inputValue(), TITLE)
    assert.equal(await bodyField().inputValue(), expectedBody)
    const main4 = await mainText()
    assert.match(main4, /현재 글\s*v2 · 검토 제안 반영/)
    assert.match(main4, /확정본\s*v1/)
    assert.equal(await sourceNotes().count(), 1)
    assert.equal(await sourceNotes().innerText(), reviewNote)
    console.log('PASS 4 4단계: 반영된 제목·본문 채움, ‘현재 글 v2 · 검토 제안 반영’, 확정본 v1, 사실 확인 안내')

    // ── 5. 버전 기록·REVIEW_APPLIED 상세, AI 초안 선택 불가 ──
    await historyToggle().click()
    await until(async () => !/버전 기록을 불러오고 있어요/.test(await historyText()), 'history loaded')
    const history = await historyText()
    assert.match(history, /v2[\s\S]*검토 제안 반영/)
    assert.match(history, /v1/)
    await button('v2 내용 보기').click()
    await versionDialog().waitFor()
    assert.match(await versionDialog().innerText(), /v2 · 검토 제안 반영/)
    assert.equal(await sourceNotes(versionDialog()).innerText(), reviewNote)
    assert.equal(await versionDialog().getByRole('button', { name: /이 초안 쓰기/ }).count(), 0, 'REVIEW_APPLIED는 AI 초안으로 고를 수 없음')
    assert.equal(appCalls('PUT', '/api/documents/' + doc + '/current-revision').length, 0)
    await page.keyboard.press('Escape')
    await versionDialog().waitFor({ state: 'detached' })
    // 서버도 거절한다(EP-WR-09 422, 변경 없음)
    const rowBeforeSelect = JSON.stringify(docRow(doc))
    const rejected = await H.json('PUT', '/api/documents/' + doc + '/current-revision', { expectedVersion: String(docRow(doc).version), contentRevisionId: v2 })
    assert.equal(rejected.status, 422)
    assert.equal(rejected.body.error.code, 'REVISION_NOT_AI_GENERATED')
    assert.equal(JSON.stringify(docRow(doc)), rowBeforeSelect)
    console.log('PASS 5 버전 기록·REVIEW_APPLIED 상세(출처·사실 확인 안내), 이 초안 쓰기 없음, 서버 EP-WR-09 422')

    // ── 6. 5단계 확인 → 기존 EP-WR-10으로 명시적 확정(EP-WR-08 저장 요청 없음, 자동 확정 없음) ──
    const writesBefore = app.filter(e => e.method !== 'GET').length
    assert.equal(String(docRow(doc).conf), v1, '확정 전에는 기존 확정본 그대로(자동 확정 없음)')
    await next().click()
    await heading(step5)
    assert.equal(await sourceNotes().count(), 1)
    assert.equal(await sourceNotes().innerText(), reviewNote)
    assert.match(await mainText(), /확인할 글\s*v2 · 검토 제안 반영/)
    assert.equal(appCalls('POST', '/api/documents/' + doc + '/revisions').length, 0, '변경 없는 본문은 EP-WR-08 저장 요청 없음')
    const versionBeforeConfirm = docRow(doc).version
    await next().click()
    await heading(step6)
    const puts = appCalls('PUT', '/api/documents/' + doc + '/confirmation')
    assert.equal(puts.length, 1)
    assert.deepEqual(JSON.parse(puts[0].body), { expectedVersion: String(versionBeforeConfirm), contentRevisionId: v2 })
    const confirmed = docRow(doc)
    assert.equal(String(confirmed.conf), v2)
    assert.equal(String(confirmed.cur), v2)
    assert.equal(Number(confirmed.version), Number(versionBeforeConfirm) + 1)
    const rowsAfterConfirm = revRows(doc)
    assert.equal(rowsAfterConfirm.length, 2, '확정은 새 버전 행 없음')
    assert.ok(rowsAfterConfirm[1].confirmedAt, '반영 버전 확정 시각 설정')
    assert.equal(rowsAfterConfirm[0].confirmedAt, confirmedAtV1, '이전 확정본의 확정 시각은 그대로')
    assert.equal(app.filter(e => e.method !== 'GET').length - writesBefore, 1, '쓰기 요청은 확정 하나뿐')
    console.log('PASS 6 5단계 확인(출처·안내, 저장 요청 없음) → 명시적 확정 PUT 1회(expectedVersion·버전 ID), 새 행 없음, 이전 확정 시각 보존')

    // ── 7. 7단계 완료와 내보내기: 확정본 v2 = DB ──
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    await next().click()
    await exportDialog().waitFor()
    await until(async () => /내보낼 확정본/.test(await exportDialog().innerText()) && !(await runExport().isDisabled()), 'export ready')
    assert.equal(await page.locator('h1').innerText(), step7)
    assert.match(await exportDialog().innerText(), /내보낼 확정본\s*v2/)
    await exportDialog().getByLabel('파일 형식').selectOption('TXT')
    const event = page.waitForEvent('download', { timeout: 60000 })
    await runExport().click()
    const download = await event
    const bytes = await fs.readFile(await download.path())
    assert.equal(bytes.toString('utf8'), expectedBody, 'TXT = DB 확정본(반영 버전) 본문')
    assert.ok(download.suggestedFilename().endsWith('_v2.txt'), download.suggestedFilename())
    await page.keyboard.press('Escape')
    await exportDialog().waitFor({ state: 'detached' })
    await page.reload()
    await heading(step7)
    const main7 = await mainText()
    assert.match(main7, /확정 버전\s*v2\b/)
    assert.match(main7, /확정 글 출처\s*검토 제안 반영/, '7단계 확정 글 출처는 반영 버전의 출처')
    console.log('PASS 7 7단계·내보내기: 확정본 v2(검토 제안 반영) TXT = DB 반영 본문, 새로고침 뒤 7단계(확정 버전 v2·확정 글 출처 검토 제안 반영) 유지')

    // ── 8. 반복 반영 요청은 화면 확정 뒤에도 200(저장된 확정 값) ──
    const repeat = await H.json('POST', '/api/reviews/' + reviewId + '/apply', applyBody)
    assert.equal(repeat.status, 200, JSON.stringify(repeat.body))
    assert.equal(repeat.body.data.revision.contentRevisionId, v2)
    assert.equal(repeat.body.data.revision.isLatestConfirmed, true)
    assert.equal(revRows(doc).length, 2)
    console.log('PASS 8 확정 뒤 같은 반영 요청 반복: 200, 새 버전 없음, 저장된 확정 값')

    // ── 정리 확인 ──
    assert.deepEqual(errors, [], 'pageerror 없음')
    assert.equal(statuses.filter(s => /\s5\d\d$/.test(s)).length, 0, '앱 요청에 5xx 없음: ' + statuses.filter(s => /\s5\d\d$/.test(s)))
    assert.equal(appCalls('POST', '/api/documents/' + doc + '/generations').length, 0, 'AI 생성 요청 없음')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, nonMockBefore, '이 실행에서 mock 외 제공자 작업 없음')
    console.log('PASS 정리 pageerror 0, 5xx 0, 생성 요청 0, mock 외 제공자 작업 증가 0, 제공자별 작업 수 ' + JSON.stringify(providerCounts()))
  } catch (e) {
    if (page) await page.screenshot({ path: 'out/review-applied-live-failure.png', fullPage: true }).catch(() => {})
    throw e
  } finally {
    await browser.close()
  }
}
main().catch(e => { console.error(e); process.exit(1) })
