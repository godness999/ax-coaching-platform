// W1-4-5-A 실서버 전체 흐름: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock, BAZE_API_KEY 비움) → 격리 MySQL(ax_coaching_isolated_test).
// 한 브라우저에서 화면만으로 이어서 확인한다(하네스 직접 호출은 읽기와 DB 확인뿐).
//  A. 새 작업(상품 소개 페이지) 0~3단계 → 4단계 문서 준비 → AI 초안(mock) 접수·추적·반영 → 제목·본문 고쳐 저장 → 버전 기록 → 5단계 확인 → 확정
//     → 6단계 → 7단계와 확정본 TXT 내보내기 → 작업 목록 → 다시 열기 → 확정본·확정 이력 재확인
//  B. AI 없이 직접 작성: 빈 문서에 제목·본문 → 저장 → 새로고침 → 확인 → 확정 → 내보내기 → 다시 열기(ai_job 행 수 불변)
//  C. A를 확정 뒤 다시 수정: 새 MANUAL_EDIT·확정 포인터·confirmed_at 불변(DRAFT_WITH_CONFIRMED_VERSION) → 재확인 → 재확정 → 새 확정본 내보내기
//     → 확정 이력 두 버전, 이전 확정본의 제목·본문·confirmed_at은 DB에서 그대로
// 실행 절차는 live.cjs 머리말과 같다(서버 인자: --ai.provider=mock --ai.mock-delay=PT2S --ai.rate-limit=200).
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-flow.cjs --isolated
// 격리 스키마에 작업·문서·버전·mock 작업 행을 남긴다(지우지 않음). 같은 서버에 반복 실행할 수 있다.
const fs = require('node:fs/promises')
const { BASE, launch, open, assert, until, harness, recordApp, dbRows } = require('../server-products/common.cjs')
// W2-7(WU-03 변경): 확정한 상품 소개글도 D-RS-01 목록에 들어가므로 ‘불변’ 비교는 문답 결과(resultSource 있음)만 대상으로 한다.
const onboardingResults = (page) => page.items.filter(r => r.resultSource !== null)

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  const browser = await launch()
  try {
    const { page } = await open(browser)
    page.setDefaultTimeout(20000)
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    page.on('dialog', d => d.accept().catch(() => {}))
    const app = []
    recordApp(page, app)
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
    const jobTitle = async () => (await jobDialog().count()) ? page.locator('#job-title').innerText() : ''
    const waitTitle = (pattern, timeout = 40000) => until(async () => pattern.test(await jobTitle()), 'job title ' + pattern, timeout)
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
    const downloadTxt = async () => {
      await exportDialog().getByLabel('파일 형식').selectOption('TXT')
      const event = page.waitForEvent('download', { timeout: 60000 })
      await runExport().click()
      const d = await event
      return { name: d.suggestedFilename(), text: (await fs.readFile(await d.path())).toString('utf8') }
    }
    const writesOf = mark => app.slice(mark).filter(e => e.method !== 'GET')
    const docOf = async workId => ok(await H.json('GET', '/api/work-projects/' + workId + '/document'), 200)
    const docRow = id => dbRows('SELECT product_id AS productId, work_project_id AS workId, current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, content_document_id AS doc, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')
    const jobCount = () => dbRows('SELECT COUNT(*) AS n FROM ai_job')[0].n
    const workStep = id => dbRows('SELECT step FROM work_project WHERE work_project_id = ' + Number(id))[0].step

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    const headsBefore = JSON.stringify(onboarding.resultHeads)
    const resultsBefore = JSON.stringify(onboardingResults(ok(await H.json('GET', '/api/results'), 200)))
    const nonMockBefore = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock' OR input_tokens IS NOT NULL OR output_tokens IS NOT NULL")[0].n
    const stamp = Date.now().toString(36)

    // 화면으로 새 상품 소개 페이지 작업을 만들고 0~3단계를 저장한 뒤 4단계에 들어간다.
    async function newWork(name, story, concept) {
      await page.goto(BASE + '/work/new')
      await page.getByRole('button', { name: /상품 소개 페이지/ }).click()
      await button('이 작업 시작하기').click()
      await page.waitForURL(/\/work\/projects\/\d+$/)
      const id = page.url().split('/').pop()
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
      const work = ok(await H.json('GET', '/api/work-projects/' + id), 200)
      assert.deepEqual({ title: work.title, context: work.context, concept: work.concept, step: work.step, productId: work.productId }, { title: name, context: story, concept, step: 3, productId })
      const detail = (await docOf(id)).document
      assert.equal(detail.document.state, 'EMPTY')
      return { id, docId: detail.document.contentDocumentId }
    }

    // ── A. AI 초안 → 고쳐 저장 → 확인 → 확정 → 내보내기 → 목록 → 다시 열기 ──
    const nameA = '전체 흐름 A ' + stamp
    const A = await newWork(nameA, '직접 구운 칠보의 색을 선물로 소개하고 싶어요.', '소재 → 과정 → 선물')
    const rowA0 = docRow(A.docId)
    assert.deepEqual([String(rowA0.productId), String(rowA0.workId), rowA0.cur, rowA0.conf, String(rowA0.version)], [productId, A.id, null, null, '0'], '문서는 이 작업·상품 소속, 빈 문서')
    const jobsA = jobCount()
    let mark = app.length
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    const genPost = writesOf(mark).find(e => e.method === 'POST' && e.path === '/api/documents/' + A.docId + '/generations')
    assert.ok(genPost && genPost.key, 'EP-WR-05 + Idempotency-Key')
    await waitTitle(/초안을 만들었어요/)
    await until(async () => /편집 칸에 새 초안을 채웠어요/.test(await jobDialog().innerText()), 'draft applied')
    await button('확인', jobDialog()).click()
    assert.equal(jobCount(), jobsA + 1, 'AI 작업 1건')
    const jobRow = dbRows('SELECT ai_job_id AS id, purpose, status, provider, input_tokens AS it, output_tokens AS ot FROM ai_job ORDER BY ai_job_id DESC LIMIT 1')[0]
    assert.deepEqual({ purpose: jobRow.purpose, status: jobRow.status, provider: jobRow.provider, it: jobRow.it, ot: jobRow.ot }, { purpose: 'PRODUCT_DESCRIPTION', status: 'SUCCEEDED', provider: 'mock', it: null, ot: null })
    const jobDto = ok(await H.json('GET', '/api/ai-jobs/' + jobRow.id + '?purpose=PRODUCT_DESCRIPTION'), 200)
    assert.equal(jobDto.result.type, 'CONTENT_REVISION')
    const ai = revRows(A.docId)
    assert.equal(ai.length, 1)
    assert.deepEqual({ source: ai[0].source, job: String(ai[0].job) }, { source: 'AI_GENERATED', job: String(jobRow.id) })
    assert.equal(String(jobDto.result.resourceIds.contentRevisionId), String(ai[0].id))
    assert.equal(await titleField().inputValue(), ai[0].title)
    assert.equal(await bodyField().inputValue(), ai[0].body)
    assert.equal(writesOf(mark).filter(e => e.path === '/api/documents/' + A.docId + '/revisions').length, 0, '반영은 EP-WR-08 없음')
    // 생성된 제목·본문을 고쳐 저장
    const titleA = ai[0].title + ' (다듬음)'
    const bodyA = ai[0].body + '\n\n작가가 직접 덧붙인 문단이에요.'
    await titleField().fill(titleA)
    await bodyField().fill(bodyA)
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'A saved')
    let rows = revRows(A.docId)
    assert.deepEqual(rows.map(r => [r.no, r.source]), [[1, 'AI_GENERATED'], [2, 'MANUAL_EDIT']])
    assert.deepEqual([rows[1].title, rows[1].body], [titleA, bodyA])
    assert.equal(String(docRow(A.docId).cur), String(rows[1].id))
    await openHistory()
    assert.equal(await historyRows().count(), 2)
    assert.match(await historyText(), /현재 글/)
    // 5단계 확인 → 확정(새 행 없음)
    await next().click()
    await heading(step5)
    assert.ok((await mainText()).includes(bodyA.split('\n')[0]))
    const versionA = String(docRow(A.docId).version)
    mark = app.length
    await next().click()
    await heading(step6)
    const put = writesOf(mark).filter(e => e.path === '/api/documents/' + A.docId + '/confirmation')
    assert.equal(put.length, 1)
    assert.deepEqual(JSON.parse(put[0].body), { expectedVersion: versionA, contentRevisionId: String(rows[1].id) })
    rows = revRows(A.docId)
    assert.equal(rows.length, 2, '확정은 새 버전 없음')
    assert.equal(String(docRow(A.docId).conf), String(rows[1].id))
    assert.ok(rows[1].confirmedAt)
    const confirmedA1 = rows[1]
    // 6 → 7 + 내보내기(TXT = 확정본), 쓰기 0건
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    mark = app.length
    await next().click()
    await exportDialog().waitFor()
    await ready()
    assert.match(await dialogText(), /내보낼 확정본\s*v2/)
    let file = await downloadTxt()
    assert.equal(file.text, bodyA)
    assert.ok(file.name.endsWith('_v2.txt'), file.name)
    assert.equal(writesOf(mark).length, 0, '6→7·내보내기 쓰기 0건')
    await closeExport()
    assert.match(await mainText(), /확정 버전\s*v2/)
    // 7 → 작업 목록 → 다시 열기
    await next().click()
    await page.waitForURL(/\/work$/)
    const rowA = page.getByRole('link').filter({ hasText: nameA })
    await rowA.first().waitFor()
    assert.equal(await rowA.count(), 1, '목록에 작업 A 한 줄')
    await rowA.click()
    await page.waitForURL(new RegExp('/work/projects/' + A.id + '$'))
    await heading(step7)
    assert.ok((await mainText()).includes(titleA))
    await openMore()
    await openHistory(true)
    assert.equal(await historyRows().count(), 1, '확정 이력 1개')
    assert.match(await historyText(), /최신 확정본/)
    assert.equal(workStep(A.id), 3)
    console.log('PASS A 화면으로 0~3 → 4(EP-WR-12 201) → AI 초안 mock 접수·SUCCEEDED·자동 반영(EP-WR-08 없음) → 고쳐 저장(MANUAL_EDIT v2) → 버전 기록 → 확인 → 확정(새 행 없음) → 6 → 7·TXT=확정본(쓰기 0) → 목록 → 다시 열기 7단계·확정 이력')

    // ── B. AI 없이 직접 작성 ──
    const jobsB = jobCount()
    const nameB = '전체 흐름 B 직접 ' + stamp
    const B = await newWork(nameB, '손으로 직접 쓴 소개글이에요.', '인사 → 소재 → 마무리')
    const titleB = '직접 쓴 소개글 제목 ' + stamp
    const bodyB = '  들여쓴 첫 줄\n두 번째 줄  여러 칸\n\n마지막 줄'
    await titleField().fill(titleB)
    await bodyField().fill(bodyB)
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'B saved')
    await page.reload()
    await heading(step4)
    assert.equal(await titleField().inputValue(), titleB)
    assert.equal(await bodyField().inputValue(), bodyB, '새로고침 뒤 서버 글(공백 그대로)')
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    rows = revRows(B.docId)
    assert.deepEqual(rows.map(r => [r.no, r.source, r.title, r.body]), [[1, 'MANUAL_EDIT', titleB, bodyB]])
    assert.equal(String(docRow(B.docId).conf), String(rows[0].id))
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    await next().click()
    await exportDialog().waitFor()
    await ready()
    file = await downloadTxt()
    assert.equal(file.text, bodyB)
    await closeExport()
    await page.goto(BASE + '/work/projects/' + B.id)
    await heading(step7)
    assert.ok((await mainText()).includes(titleB))
    assert.equal(jobCount(), jobsB, '직접 작성 흐름은 AI 작업을 만들지 않음')
    assert.equal(app.filter(e => /\/generations$|\/ai-jobs\//.test(e.path) && e.path.includes(B.docId)).length, 0)
    console.log('PASS B 직접 작성만: 저장(MANUAL_EDIT, 공백 그대로) → 새로고침 → 확인 → 확정 → TXT=확정본 → 다시 열기 7단계, ai_job 행 수 불변')

    // ── C. A를 확정 뒤 다시 수정 → 재확정 ──
    await page.goto(BASE + '/work/projects/' + A.id)
    await heading(step7)
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    const titleC = titleA + ' 개정'
    const bodyC = bodyA + '\n개정한 줄이에요.'
    await titleField().fill(titleC)
    await bodyField().fill(bodyC)
    await saveNow()
    await until(async () => /저장했어요/.test(await status()), 'C saved')
    rows = revRows(A.docId)
    assert.deepEqual(rows.map(r => [r.no, r.source]), [[1, 'AI_GENERATED'], [2, 'MANUAL_EDIT'], [3, 'MANUAL_EDIT']])
    let row = docRow(A.docId)
    assert.equal(String(row.cur), String(rows[2].id))
    assert.equal(String(row.conf), String(confirmedA1.id), '수정 저장은 확정 포인터를 바꾸지 않음')
    assert.equal(String(rows[1].confirmedAt), String(confirmedA1.confirmedAt), 'confirmed_at 그대로')
    assert.equal((await docOf(A.id)).document.document.state, 'DRAFT_WITH_CONFIRMED_VERSION')
    await page.reload()
    await heading(step4)
    await next().click()
    await heading(step5)
    assert.ok((await mainText()).includes('개정한 줄이에요.'))
    await next().click()
    await heading(step6)
    row = docRow(A.docId)
    rows = revRows(A.docId)
    assert.equal(String(row.conf), String(rows[2].id), '새 현재 글 확정')
    assert.equal(rows.length, 3)
    assert.deepEqual([rows[1].title, rows[1].body, String(rows[1].confirmedAt)], [confirmedA1.title, confirmedA1.body, String(confirmedA1.confirmedAt)], '이전 확정본 제목·본문·confirmed_at 불변')
    assert.ok(rows[2].confirmedAt)
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    await next().click()
    await exportDialog().waitFor()
    await ready()
    assert.match(await dialogText(), /내보낼 확정본\s*v3/)
    file = await downloadTxt()
    assert.equal(file.text, bodyC)
    assert.ok(file.name.endsWith('_v3.txt'))
    await closeExport()
    await openMore()
    await openHistory(true)
    assert.equal(await historyRows().count(), 2, '확정 이력 두 버전')
    const appHistory = await page.evaluate(async id => { const M = await import('/src/services/api/productDescriptions.js'); return (await M.listDocumentRevisions(id, { confirmedOnly: true })).items.map(r => [r.revisionNo, r.isLatestConfirmed, r.confirmedAt !== null]) }, A.docId)
    assert.deepEqual(appHistory, [[3, true, true], [2, false, true]])
    console.log('PASS C 확정 뒤 수정: 새 MANUAL_EDIT·확정 포인터·confirmed_at 불변(DRAFT_WITH_CONFIRMED_VERSION) → 새로고침 4단계 → 재확인 → 재확정 v3 → TXT=새 확정본 → 확정 이력 v3·v2, 이전 확정본 DB 불변')

    // ── 경계 ──
    assert.ok([A.id, B.id].every(id => workStep(id) <= 3))
    assert.ok(app.filter(e => e.method === 'PATCH').every(e => { const b = JSON.parse(e.body ?? '{}'); return b.step === undefined || b.step <= 3 }), 'D-WK-04 step ≤ 3')
    assert.equal(JSON.stringify((await H.state()).resultHeads), headsBefore, 'resultHeads 불변')
    assert.equal(JSON.stringify(onboardingResults(ok(await H.json('GET', '/api/results'), 200))), resultsBefore, 'D-RS-01 불변')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock' OR input_tokens IS NOT NULL OR output_tokens IS NOT NULL")[0].n, nonMockBefore, '실제 제공자·토큰 기록 0건')
    assert.deepEqual(errors, [])
    console.log('PASS live-flow (격리 MySQL, AI_PROVIDER=mock, 외부 AI 호출 0건, work.step ≤ 3, D-RS-01·resultHeads 불변)')
  } finally { await browser.close() }
}
main().catch(err => { console.error(err); process.exitCode = 1 })
