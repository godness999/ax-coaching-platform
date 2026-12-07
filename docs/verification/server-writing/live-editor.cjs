// W1-4-2-1 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock) → 격리 MySQL(ax_coaching_isolated_test).
// 본문 직접 저장(EP-WR-08)·재조회(EP-WR-03)·충돌·응답 유실·확정본 보존·상품 변경을 실제 응답과 DB 행으로 확인한다.
// AI 생성 API는 부르지 않는다(ai_job 행 수 불변으로 확인). 실행 절차는 live.cjs 머리말과 같다(서버·Vite를 띄운 뒤):
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-editor.cjs --isolated
// 격리 스키마에 작업·문서·버전 행을 남긴다(지우지 않음). 같은 서버에 반복 실행할 수 있다.
const { BASE, launch, open, assert, until, harness, recordApp, dbRows } = require('../server-products/common.cjs')
// W2-7(WU-03 변경): 확정한 상품 소개글도 D-RS-01 목록에 들어가므로 ‘불변’ 비교는 문답 결과(resultSource 있음)만 대상으로 한다.
const onboardingResults = (page) => page.items.filter(r => r.resultSource !== null)

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  const browser = await launch()
  let page
  try {
    const opened = await open(browser)
    page = opened.page
    const { context } = opened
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
    const key = () => 'w1-edit-' + Date.now() + '-' + Math.random().toString(36).slice(2)
    const button = (name, p = page) => p.getByRole('button', { name, exact: true })
    const heading = (name, p = page) => p.getByRole('heading', { level: 1, name }).waitFor()
    const titleField = (p = page) => p.getByLabel('소개글 제목', { exact: true })
    const bodyField = (p = page) => p.getByLabel('본문', { exact: true })
    const status = (p = page) => p.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const saveNow = (p = page) => p.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기', exact: true })
    const savedStatus = (p = page) => until(async () => /저장했어요/.test(await status(p)), 'saved status')
    const revPath = id => '/api/documents/' + id + '/revisions'
    const appPosts = id => app.filter(e => e.method === 'POST' && e.path === revPath(id))
    const docRow = id => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    const resultHeadsBefore = JSON.stringify(onboarding.resultHeads)
    const resultsBefore = JSON.stringify(onboardingResults(ok(await H.json('GET', '/api/results'), 200)))
    const aiJobsBefore = dbRows('SELECT COUNT(*) AS n FROM ai_job')[0].n
    const create = async (title) => {
      const work = ok(await H.json('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId, title }, { 'Idempotency-Key': key() }), 201)
      return ok(await H.json('PATCH', '/api/work-projects/' + work.workProjectId, { expectedVersion: work.version, context: '실서버 본문 검증 이야기', concept: '소재 → 과정', step: 3 }), 200)
    }
    const enter = async (work, p = page) => {
      await p.goto(BASE + '/work/projects/' + work.workProjectId)
      const step3 = p.getByRole('heading', { level: 1, name: '이야기를 어떤 순서로 풀어볼까요?' })
      await step3.or(p.getByRole('heading', { level: 1, name: '본문을 작성해 볼까요?' })).waitFor()
      if (await step3.count()) await button('본문 작성하기', p).click()
      await heading('본문을 작성해 볼까요?', p)
      return ok(await H.json('GET', '/api/work-projects/' + work.workProjectId + '/document'), 200).document.document.contentDocumentId
    }

    // ── 1·4·5. 빈 문서 첫 저장: 실제 201, DB MANUAL_EDIT v1, 앞뒤 공백·줄바꿈 그대로, 재조회 일치 ──
    const work1 = await create('실서버 본문 작업 1')
    const doc1 = await enter(work1)
    assert.equal(await titleField().inputValue(), '실서버 본문 작업 1')
    const title1 = '  실서버 소개글 제목 '
    const body1 = '\n  첫 줄 본문  \n\n둘째 단락\t끝\n'
    await titleField().fill(title1)
    await bodyField().fill(body1)
    await saveNow().click()
    await savedStatus()
    assert.deepEqual(appPosts(doc1).map(e => JSON.parse(e.body)), [{ expectedVersion: '0', title: title1, body: body1 }])
    assert.ok(statuses.includes('POST ' + revPath(doc1) + ' 201'))
    const rows1 = revRows(doc1)
    assert.deepEqual(rows1.map(r => [r.no, r.source, r.title, r.body, r.confirmedAt]), [[1, 'MANUAL_EDIT', title1, body1, null]])
    assert.deepEqual(docRow(doc1), { cur: rows1[0].id, conf: null, version: 1 })
    assert.equal(dbRows('SELECT title FROM work_project WHERE work_project_id = ' + Number(work1.workProjectId))[0].title, '실서버 본문 작업 1', '작업 이름 불변')
    assert.equal(app.filter(e => e.method === 'PATCH' && e.path === '/api/work-projects/' + work1.workProjectId).length, 0)
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await titleField().inputValue(), title1)
    assert.equal(await bodyField().inputValue(), body1)
    const detail1 = ok(await H.json('GET', '/api/documents/' + doc1), 200)
    assert.equal(detail1.document.state, 'DRAFT')
    assert.equal(detail1.currentRevision.body, body1)
    console.log('PASS real EP-WR-08 first save 201 → DB MANUAL_EDIT v1 (exact whitespace), document version 1, work title unchanged, no PATCH; reload and EP-WR-03 match')

    // ── 2. 같은 글 재저장: 서버 no-op 200(버전·행 불변), 프론트 검증기가 실제 200을 받아들임. 화면은 요청하지 않음 ──
    const noop = await H.json('POST', revPath(doc1), { expectedVersion: '1', title: title1, body: body1 })
    assert.equal(noop.status, 200)
    assert.equal(noop.body.data.revision.contentRevisionId, String(rows1[0].id))
    assert.equal(noop.body.data.document.version, '1')
    const viaModule = await page.evaluate(async ([id, title, body]) => {
      const M = await import('/src/services/api/productDescriptions.js')
      const r = await M.saveDocumentRevision(id, '1', { title, body })
      return { created: r.created, version: r.document.version }
    }, [doc1, title1, body1])
    assert.deepEqual(viaModule, { created: false, version: '1' })
    assert.equal(revRows(doc1).length, 1)
    await bodyField().fill(body1 + 'x')
    await bodyField().fill(body1)
    assert.equal(await saveNow().count(), 0)
    // 계약 확인: 빈 제목 422, 계약에 없는 필드 400
    const blank = await H.json('POST', revPath(doc1), { expectedVersion: '1', title: '   ', body: '본문' })
    assert.equal(blank.status, 422)
    assert.deepEqual(blank.body.error.fieldErrors.map(f => f.field), ['title'])
    const extra = await H.json('POST', revPath(doc1), { expectedVersion: '1', title: 't', body: 'b', expectedCurrentRevisionId: String(rows1[0].id) })
    assert.equal(extra.status, 400)
    // 3. 본문 변경 → 201 v2
    await bodyField().fill('실서버 둘째 본문')
    await saveNow().click()
    await savedStatus()
    assert.equal(JSON.parse(appPosts(doc1).at(-1).body).expectedVersion, '1')
    assert.deepEqual(revRows(doc1).map(r => r.no), [1, 2])
    assert.equal(docRow(doc1).version, 2)
    console.log('PASS same text: server 200 no-op (no row, version 1) and frontend validator accepts it; UI sends nothing; blank title 422, extra field 400; changed body 201 v2')

    // ── 9·10. 두 탭 같은 version → 늦은 탭 실제 409, 입력 보존, 재전송 없음 ──
    const page2 = await context.newPage()
    page2.on('dialog', d => d.accept().catch(() => {}))
    await enter(work1, page2)
    await bodyField().fill('탭1 실서버 본문')
    await bodyField(page2).fill('탭2 실서버 본문')
    await saveNow().click()
    await savedStatus()
    await saveNow(page2).click()
    await page2.getByRole('alert').filter({ hasText: '먼저 저장됐어요' }).waitFor()
    assert.equal(await bodyField(page2).inputValue(), '탭2 실서버 본문')
    assert.equal(revRows(doc1).at(-1).body, '탭1 실서버 본문')
    assert.equal(revRows(doc1).length, 3)
    await button('최신 본문 불러오기', page2).click()
    await until(async () => await bodyField(page2).inputValue() === '탭1 실서버 본문', 'latest loaded')
    await button('이전 본문으로 바꾸기', page2).click()
    await saveNow(page2).click()
    await savedStatus(page2)
    assert.equal(revRows(doc1).at(-1).body, '탭2 실서버 본문')
    await page2.close()
    console.log('PASS two tabs: real 409 VERSION_CONFLICT for the late tab, input kept, latest loaded, previous input re-applied and saved with the new version')

    // ── 11. 응답 유실(서버는 커밋) → 다시 보내지 않고 EP-WR-03으로 저장 확인 ──
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    let intercepted = 0
    await page.route('**' + revPath(doc1), async route => {
      if (route.request().method() !== 'POST' || intercepted++) return route.continue()
      const response = await route.fetch()
      assert.equal(response.status(), 201)
      return route.abort('failed')
    })
    const before = revRows(doc1).length
    await bodyField().fill('응답 유실 실서버 본문')
    await saveNow().click()
    await savedStatus()
    await page.unroute('**' + revPath(doc1))
    assert.equal(intercepted, 1, '요청 하나만')
    assert.equal(revRows(doc1).length, before + 1)
    assert.ok(statuses.includes('GET /api/documents/' + doc1 + ' 200'), '유실 뒤 EP-WR-03')
    console.log('PASS lost EP-WR-08 response (server committed 201) → single EP-WR-03 read confirms save, one row added, no resend')

    // ── 17. 확정본 수정: 확정 포인터·confirmed_at 보존, 새 MANUAL_EDIT, DRAFT_WITH_CONFIRMED_VERSION ──
    const latest = ok(await H.json('GET', '/api/documents/' + doc1), 200)
    ok(await H.json('PUT', '/api/documents/' + doc1 + '/confirmation', { expectedVersion: latest.document.version, contentRevisionId: latest.currentRevision.contentRevisionId }), 200)
    const confirmedRow = revRows(doc1).at(-1)
    const confirmedDoc = docRow(doc1)
    assert.equal(confirmedDoc.conf, confirmedRow.id)
    await page.reload()
    await heading('작업을 저장했어요.')
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading('본문을 작성해 볼까요?')
    await bodyField().fill('확정 뒤 실서버 수정 본문')
    await saveNow().click()
    await savedStatus()
    const afterEdit = docRow(doc1)
    assert.equal(afterEdit.conf, confirmedRow.id, '확정 포인터 그대로')
    assert.notEqual(afterEdit.cur, confirmedRow.id)
    assert.deepEqual(revRows(doc1).find(r => r.id === confirmedRow.id), confirmedRow, '확정본 제목·본문·confirmed_at 그대로')
    assert.equal(revRows(doc1).at(-1).source, 'MANUAL_EDIT')
    assert.equal(revRows(doc1).at(-1).confirmedAt, null)
    assert.equal(ok(await H.json('GET', '/api/documents/' + doc1), 200).document.state, 'DRAFT_WITH_CONFIRMED_VERSION')
    await page.getByText('확정본 뒤에 고친 글 있음').waitFor()
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await bodyField().inputValue(), '확정 뒤 실서버 수정 본문')
    await page.getByText('확정본 v' + confirmedRow.no + ' 보기').waitFor()
    console.log('PASS confirmed document edit: new MANUAL_EDIT current, confirmed pointer and confirmed_at unchanged, state DRAFT_WITH_CONFIRMED_VERSION, reload opens step 4 with confirmed copy shown separately')

    // ── 18. 열린 화면 뒤에 작업 상품이 바뀜 → 실제 409 WORK_PRODUCT_CHANGED, 편집·저장 차단, 문서 불변 ──
    const work2 = await create('실서버 본문 작업 2')
    const doc2 = await enter(work2)
    await bodyField().fill('상품 변경 전 입력')
    const w2 = ok(await H.json('GET', '/api/work-projects/' + work2.workProjectId), 200)
    ok(await H.json('PATCH', '/api/work-projects/' + work2.workProjectId, { expectedVersion: w2.version, productId: null }), 200)
    const snapshot = JSON.stringify([docRow(doc2), revRows(doc2)])
    await saveNow().click()
    await page.getByRole('alert').filter({ hasText: '이전에 고른 상품' }).waitFor()
    assert.ok(statuses.includes('POST ' + revPath(doc2) + ' 409'))
    assert.equal(await bodyField().getAttribute('readonly'), '')
    assert.equal(await bodyField().inputValue(), '상품 변경 전 입력')
    assert.equal(JSON.stringify([docRow(doc2), revRows(doc2)]), snapshot)
    const w2b = ok(await H.json('GET', '/api/work-projects/' + work2.workProjectId), 200)
    ok(await H.json('PATCH', '/api/work-projects/' + work2.workProjectId, { expectedVersion: w2b.version, productId }), 200)
    console.log('PASS product cleared behind the open screen: real 409 WORK_PRODUCT_CHANGED, fields read-only, input kept, document and revisions unchanged')

    // ── 최종: 서버 work.step ≤ 3, AI 호출 0, 결과물·resultHeads 불변 ──
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM work_project WHERE step > 3'), [{ n: 0 }])
    const patchSteps = app.filter(e => e.method === 'PATCH').map(e => JSON.parse(e.body).step).filter(s => s !== undefined)
    assert.ok(patchSteps.every(s => s <= 3))
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM ai_job')[0].n, aiJobsBefore, 'AI 작업 0건')
    assert.ok(!app.some(e => /generations|ai-jobs|current-revision|confirmation/.test(e.path)), 'app made no AI/select/confirm calls')
    assert.ok(app.filter(e => e.method === 'POST' && /\/revisions$/.test(e.path)).every(e => JSON.stringify(Object.keys(JSON.parse(e.body)).sort()) === '["body","expectedVersion","title"]'))
    assert.equal(JSON.stringify((await H.state()).resultHeads), resultHeadsBefore)
    assert.equal(JSON.stringify(onboardingResults(ok(await H.json('GET', '/api/results'), 200))), resultsBefore)
    assert.deepEqual(errors, [])
    console.log('PASS no work.step > 3, app PATCH steps ' + JSON.stringify(patchSteps) + ', ai_job rows unchanged (0 AI calls), only RevisionCreate fields sent, results/resultHeads unchanged, no page errors')
  } catch (error) {
    console.log('FAILURE ' + String(error.stack || error.message).split('\n').slice(0, 30).join('\n'))
    if (page) console.log('DEBUG url=' + page.url() + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
