// W1-4-3 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock, BAZE_API_KEY 비움) → 격리 MySQL(ax_coaching_isolated_test).
// 전체 버전 기록(EP-WR-06)·버전 보기(EP-WR-07)·4→5 내용 확인·확정(EP-WR-10)·6단계를 실제 응답과 DB 행으로 확인한다. 실제 외부 AI 호출은 없다.
// 실행 절차는 live-generation.cjs 머리말과 같다(같은 서버 인자):
//   AI_PROVIDER=mock BAZE_API_KEY= ./gradlew bootRun --args='--ai.provider=mock --ai.mock-delay=PT3S --ai.rate-limit=200 --ai.max-running=1'
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-confirm.cjs --isolated
// 격리 스키마에 작업·문서·버전·AI 작업 행을 남긴다(지우지 않음). 같은 서버에 반복 실행할 수 있다.
const { BASE, launch, open, assert, until, sleep, harness, recordApp, dbRows } = require('../server-products/common.cjs')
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
    const key = () => 'w1-cf-' + Date.now() + '-' + Math.random().toString(36).slice(2)
    const button = (name) => page.getByRole('button', { name, exact: true })
    const heading = (name) => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const titleField = () => page.getByLabel('소개글 제목', { exact: true })
    const status = () => page.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const back = () => page.locator('nav[aria-label="작업 단계 이동"] [data-direction=previous]')
    const mainText = () => page.locator('main').innerText()
    const draft = () => page.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ })
    const jobDialog = () => page.locator('dialog[aria-labelledby="job-title"]')
    const jobTitle = async () => (await jobDialog().count()) ? page.locator('#job-title').innerText() : ''
    const waitTitle = (pattern, timeout = 40000) => until(async () => pattern.test(await jobTitle()), 'job title ' + pattern, timeout)
    const inJob = name => jobDialog().getByRole('button', { name, exact: true })
    const historyToggle = () => page.getByRole('button', { name: /^버전 기록 (보기|닫기)$/ })
    const historyRows = () => page.locator('section[aria-label="버전 기록"] ol > li')
    const historyText = () => page.locator('section[aria-label="버전 기록"]').innerText()
    const openHistory = async () => {
      if ((await historyToggle().innerText()) === '버전 기록 닫기') await historyToggle().click()
      await historyToggle().click()
      await until(async () => !/버전 기록을 불러오고 있어요/.test(await historyText()), 'history loaded')
    }
    const versionDialog = () => page.getByRole('dialog', { name: '저장된 버전 보기' })
    const appCalls = (method, path) => app.filter(e => e.method === method && e.path === path)
    const docRow = id => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, ai_job_id AS job, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')
    const detailOf = async id => ok(await H.json('GET', '/api/documents/' + id), 200)
    // 앱의 EP-WR-06 모듈(검증기 포함)을 실제 서버 응답에 그대로 쓴다.
    const appList = (id, options) => page.evaluate(async ([id, options]) => {
      const M = await import('/src/services/api/productDescriptions.js')
      try { return { ok: true, value: await M.listDocumentRevisions(id, options) } } catch (e) { return { ok: false, kind: e.kind, message: e.message } }
    }, [id, options])

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    const product = onboarding.products.find(p => p.productId === productId)
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0)
    const resultsBefore = ok(await H.json('GET', '/api/results?page=0&size=100'), 200)
    const headsBefore = JSON.stringify(onboarding.resultHeads)
    const create = async (title) => {
      const work = ok(await H.json('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId, title }, { 'Idempotency-Key': key() }), 201)
      return ok(await H.json('PATCH', '/api/work-projects/' + work.workProjectId, { expectedVersion: work.version, context: '실서버 확정 이야기', concept: '소재 → 과정 → 선물', step: 3 }), 200)
    }
    const enter = async (work) => {
      await page.goto(BASE + '/work/projects/' + work.workProjectId)
      const step3 = page.getByRole('heading', { level: 1, name: '이야기를 어떤 순서로 풀어볼까요?' })
      await step3.or(page.getByRole('heading', { level: 1, name: step4 })).waitFor()
      if (await step3.count()) await button('본문 작성하기').click()
      await heading(step4)
      return ok(await H.json('GET', '/api/work-projects/' + work.workProjectId + '/document'), 200).document.document.contentDocumentId
    }

    // ── A1. 빈 문서의 빈 목록(서버 200 items: []) ──
    const workA = await create('실서버 확정 A')
    const docA = await enter(workA)
    await openHistory()
    assert.match(await historyText(), /아직 저장한 버전이 없어요/)
    assert.equal(revRows(docA).length, 0)
    // ── B16. 빈 본문은 원본 문구로 막고 요청 없음 ──
    await next().click()
    await until(async () => /직접 본문을 작성하거나 초안을 받아주세요/.test(await mainText()), 'empty body')
    assert.equal(appCalls('POST', '/api/documents/' + docA + '/revisions').length + appCalls('PUT', '/api/documents/' + docA + '/confirmation').length, 0)
    console.log('PASS 실서버 A1·B16 빈 문서 빈 목록, 빈 본문 진입 차단(요청 없음)')

    // ── B18·B23·C27·C29~31·C34·C35·F57. 저장 → 확인(서버 상품 정보) → 최초 확정 → 6 → 7, 새로고침 7단계 ──
    await titleField().fill('실서버 확정 제목')
    await bodyField().fill('실서버 확정 본문\n두 번째 줄')
    await next().click()
    await heading(step5)
    assert.equal(appCalls('POST', '/api/documents/' + docA + '/revisions').length, 1)
    const main5 = await mainText()
    assert.ok(main5.includes('상품 이름\n' + product.name), '상품 이름 = 서버 값')
    assert.ok(main5.includes('소재\n' + (product.material ?? '입력하지 않았어요')))
    assert.ok(main5.includes('크기\n' + (product.sizeDescription ?? '입력하지 않았어요')))
    assert.ok(main5.includes('가격\n' + product.price.replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '원'))
    const beforeConfirm = revRows(docA)
    const versionBefore = docRow(docA).version
    await next().click()
    await heading(step6)
    const putA = appCalls('PUT', '/api/documents/' + docA + '/confirmation')
    assert.equal(putA.length, 1)
    assert.deepEqual(JSON.parse(putA[0].body), { expectedVersion: String(versionBefore), contentRevisionId: String(beforeConfirm[0].id) })
    const rowA = docRow(docA)
    assert.equal(String(rowA.conf), String(rowA.cur))
    assert.equal(Number(rowA.version), Number(versionBefore) + 1)
    const afterConfirm = revRows(docA)
    assert.equal(afterConfirm.length, beforeConfirm.length, '확정은 새 버전 행 없음')
    assert.ok(afterConfirm[0].confirmedAt, 'confirmed_at 설정')
    assert.equal((await detailOf(docA)).document.state, 'CONFIRMED')
    await next().click()
    await heading(step7)
    await page.reload()
    await heading(step7)
    assert.match(await mainText(), /확정 버전\s*v1/) // W1-4-4: 7단계 요약 ‘저장 버전’ → ‘확정 버전’(의도된 화면 변경)
    console.log('PASS 실서버 B18·B23·C27·C29~31·C34·C35·F57 저장 뒤 확인(서버 상품 정보), 최초 확정(새 행 없음·confirmed_at), 6→7, 새로고침 7단계')

    // ── C32·B19. 반복 확정(저장 요청 없음, version·confirmed_at 그대로) ──
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading(step4)
    const v32 = docRow(docA).version
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    assert.equal(appCalls('POST', '/api/documents/' + docA + '/revisions').length, 1, '같은 글은 재저장 없음')
    assert.equal(docRow(docA).version, v32, '반복 확정 version 그대로')
    assert.deepEqual(revRows(docA), afterConfirm, 'confirmed_at 그대로')
    console.log('PASS 실서버 C32·B19 반복 확정 200(재저장·version·confirmed_at 변화 없음)')

    // ── E50~53·F58. 확정 뒤 수정(DRAFT_WITH_CONFIRMED_VERSION 4단계 복원) → 재확정(포인터만), 이전 confirmed_at 보존, 확정 이력 ──
    await back().click()
    await heading(step4)
    await bodyField().fill('실서버 확정 뒤 고친 본문')
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /저장했어요/.test(await status()), 'saved')
    assert.equal((await detailOf(docA)).document.state, 'DRAFT_WITH_CONFIRMED_VERSION')
    await page.reload()
    await heading(step4)
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    const revA = revRows(docA)
    assert.equal(String(docRow(docA).conf), String(revA[1].id))
    assert.deepEqual(revA[0], afterConfirm[0], '이전 확정본 내용·confirmed_at 보존')
    assert.ok(revA[1].confirmedAt)
    const confirmedOnly = await appList(docA, { confirmedOnly: true })
    assert.ok(confirmedOnly.ok, JSON.stringify(confirmedOnly))
    assert.deepEqual(confirmedOnly.value.items.map(r => [r.revisionNo, r.isLatestConfirmed]), [[2, true], [1, false]])
    await back().click()
    await heading(step4)
    await openHistory()
    await button('확정 이력').click()
    await until(async () => (await historyRows().count()) === 2, 'confirmed history')
    assert.match((await historyRows().allInnerTexts())[1], /v1[\s\S]*과거 확정본/)
    console.log('PASS 실서버 E50~53·F58 확정 뒤 수정·4단계 복원·재확정(포인터만), 이전 confirmed_at 보존, 확정 이력(confirmedOnly) 두 버전')

    // ── B22·C28·A2·A3·A8·A9. AI 초안(mock) 현재 글 → 재저장 없이 확인·확정, 목록 정렬·보기 후 불변 ──
    const workB = await create('실서버 확정 B')
    const docB = await enter(workB)
    ok(await H.json('POST', '/api/documents/' + docB + '/revisions', { expectedVersion: '0', title: '실서버 B 직접', body: '실서버 B 직접 본문' }), 201)
    await page.reload()
    await heading(step4)
    await draft().click()
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    const detailB = await detailOf(docB)
    assert.equal(detailB.currentRevision.sourceType, 'AI_GENERATED')
    await until(async () => (await bodyField().inputValue()) === detailB.currentRevision.body, 'B applied')
    await openHistory()
    const rowsB = await historyRows().allInnerTexts()
    assert.deepEqual(rowsB.map(t => t.match(/^v(\d+)/)[1]), ['2', '1'])
    assert.match(rowsB[0], /AI 초안\(사실 확인 전\)[\s\S]*현재 글/)
    const beforeView = JSON.stringify([docRow(docB), revRows(docB)])
    await historyRows().nth(1).getByRole('button').click()
    await until(async () => /실서버 B 직접 본문/.test(await versionDialog().innerText()), 'manual preview')
    await versionDialog().getByRole('button', { name: '닫기', exact: true }).click()
    assert.equal(JSON.stringify([docRow(docB), revRows(docB)]), beforeView, '미리보기 뒤 DB 불변')
    const postsB = appCalls('POST', '/api/documents/' + docB + '/revisions').length
    await next().click()
    await heading(step5)
    assert.match(await mainText(), /사실을 확인한 글이 아니에요/)
    await next().click()
    await heading(step6)
    assert.equal(appCalls('POST', '/api/documents/' + docB + '/revisions').length, postsB, 'AI 초안 복제 저장 없음')
    assert.deepEqual(revRows(docB).map(r => r.source), ['MANUAL_EDIT', 'AI_GENERATED'])
    assert.equal(String(docRow(docB).conf), String(revRows(docB)[1].id))
    console.log('PASS 실서버 B22·C28·A2·A3·A8·A9 AI 초안 재저장 없이 확인·확정, 목록 번호 내림차순·현재 글 표시, 미리보기 DB 불변')

    // ── A4·A5·A7. 앱 검증기로 실서버 페이지·확정 이력·현재 글 ≠ 가장 큰 번호 ──
    await back().click()
    await heading(step4)
    ok(await H.json('POST', '/api/documents/' + docB + '/revisions', { expectedVersion: (await detailOf(docB)).document.version, title: '실서버 B 셋째', body: '실서버 B 셋째 본문' }), 201)
    const aiRev = revRows(docB)[1]
    const sel = ok(await H.json('PUT', '/api/documents/' + docB + '/current-revision', { expectedVersion: (await detailOf(docB)).document.version, contentRevisionId: String(aiRev.id) }), 200)
    assert.equal(sel.document.currentRevisionId, String(aiRev.id))
    const p0 = await appList(docB, { page: 0, size: 2 })
    const p1 = await appList(docB, { page: 1, size: 2 })
    assert.ok(p0.ok && p1.ok, JSON.stringify([p0, p1]))
    assert.deepEqual([p0.value.items.map(r => r.revisionNo), p0.value.hasNext, p1.value.items.map(r => r.revisionNo), p1.value.hasNext], [[3, 2], true, [1], false])
    assert.equal(p0.value.items[0].isCurrent, false, '가장 큰 번호가 현재 글이 아님')
    assert.equal(p0.value.items[1].isCurrent, true)
    const far = await appList(docB, { page: 5, size: 2 })
    assert.ok(far.ok && far.value.items.length === 0 && far.value.totalElements === '3')
    console.log('PASS 실서버 A4·A5·A7 앱 EP-WR-06 검증기로 실서버 페이지(size 2)·범위 밖 페이지·현재 글 ≠ 최대 번호 확인')

    // ── D37·D44·D46. 확인 화면에서 다른 탭 저장 → 409 → 4단계 최신 글(자동 재시도 없음) ──
    // 하네스가 확정본(v2)을 다시 현재 글로 골라 문서는 CONFIRMED이므로 새로고침하면 7단계다.
    await page.reload()
    await heading(step7)
    await page.getByText('다시 수정하거나 활용하기').click()
    await button('본문 수정하기').click()
    await heading(step4)
    await next().click()
    await heading(step5)
    const putsB = appCalls('PUT', '/api/documents/' + docB + '/confirmation').length
    const d37 = await detailOf(docB)
    ok(await H.json('POST', '/api/documents/' + docB + '/revisions', { expectedVersion: d37.document.version, title: '다른 탭 제목', body: '다른 탭 본문' }), 201)
    await next().click()
    await heading(step4)
    const putsB2 = appCalls('PUT', '/api/documents/' + docB + '/confirmation')
    assert.equal(putsB2.length, putsB + 1, '자동 재시도 없음')
    assert.deepEqual(JSON.parse(putsB2.at(-1).body), { expectedVersion: d37.document.version, contentRevisionId: d37.document.currentRevisionId })
    assert.ok(statuses.includes('PUT /api/documents/' + docB + '/confirmation 409'))
    assert.match(await mainText(), /확정하지 않았어요/)
    assert.equal(await bodyField().inputValue(), '다른 탭 본문')
    console.log('PASS 실서버 D37·D44·D46 확인 뒤 다른 탭 저장 → 409 VERSION_CONFLICT, 확인한 값 그대로, 4단계 최신 글')

    // ── D42. 확정 응답 유실(서버는 커밋) → EP-WR-03으로 확정 확인 → 6단계 ──
    await next().click()
    await heading(step5)
    await page.route('**/api/documents/' + docB + '/confirmation', async route => { await route.fetch(); await route.abort('failed') }, { times: 1 })
    await next().click()
    await heading(step6)
    const d42 = await detailOf(docB)
    assert.equal(d42.document.state, 'CONFIRMED')
    console.log('PASS 실서버 D42 확정 응답 유실 → 재조회로 확정 확인 → 6단계')

    // ── E47·E48. AI 생성 중 확정 → 늦은 초안은 이력에만, 확정본 유지 ──
    await back().click()
    await heading(step4)
    await bodyField().fill('생성 중 확정할 본문')
    await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /저장했어요/.test(await status()), 'saved B4')
    await draft().click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    await inJob('닫고 계속 작성하기').click()
    await next().click()
    await heading(step5)
    assert.match(await mainText(), /이 소개글의 초안을 만드는 중이에요/)
    await next().click()
    await heading(step6)
    const confirmedE = docRow(docB)
    await waitTitle(/초안을 만들었어요/)
    await inJob('확인').click()
    const afterE = docRow(docB)
    assert.equal(String(afterE.conf), String(confirmedE.conf), '확정본 유지')
    assert.equal(String(afterE.cur), String(confirmedE.cur), '늦은 초안은 current가 아님')
    assert.equal(revRows(docB).at(-1).source, 'AI_GENERATED')
    await back().click()
    await heading(step4)
    await openHistory()
    assert.match((await historyRows().allInnerTexts())[0], /버전 기록에만 있는 AI 초안/)
    console.log('PASS 실서버 E47·E48 생성 중 확정, 늦은 초안은 이력에만·확정본 유지·목록에서 확인')

    // ── D40. 확인 화면에서 작업 상품 해제 → 409 WORK_PRODUCT_CHANGED → 5단계 멈춤·DB 불변 → 상품 복귀 ──
    const workC = await create('실서버 확정 C')
    const docC = await enter(workC)
    ok(await H.json('POST', '/api/documents/' + docC + '/revisions', { expectedVersion: '0', title: '상품 변경 제목', body: '상품 변경 본문' }), 201)
    await page.reload()
    await heading(step4)
    await next().click()
    await heading(step5)
    const workNow = ok(await H.json('GET', '/api/work-projects/' + workC.workProjectId), 200)
    const unlinked = ok(await H.json('PATCH', '/api/work-projects/' + workC.workProjectId, { expectedVersion: workNow.version, productId: null }), 200)
    const snapC = JSON.stringify([docRow(docC), revRows(docC)])
    await next().click()
    await until(async () => /작업에 고른 상품이 이 소개글의 상품과 달라 확정하지 않았어요/.test(await mainText()), 'product changed')
    assert.ok(statuses.includes('PUT /api/documents/' + docC + '/confirmation 409'))
    assert.equal(JSON.stringify([docRow(docC), revRows(docC)]), snapC, '문서·버전 불변')
    assert.ok(await next().isDisabled())
    ok(await H.json('PATCH', '/api/work-projects/' + workC.workProjectId, { expectedVersion: unlinked.version, productId }), 200)
    console.log('PASS 실서버 D40 상품 해제 409 → 5단계 멈춤·DB 불변')

    // ── F60·F62. work_project.step ≤ 3, D-RS-01·resultHeads 불변, 실제 AI 0건 ──
    const steps = dbRows('SELECT step FROM work_project WHERE work_project_id IN (' + [workA, workB, workC].map(w => Number(w.workProjectId)).join(',') + ')')
    assert.ok(steps.every(r => r.step <= 3), JSON.stringify(steps))
    const resultsAfter = ok(await H.json('GET', '/api/results?page=0&size=100'), 200)
    assert.equal(onboardingResults(resultsAfter).length, onboardingResults(resultsBefore).length, 'D-RS-01 문답 결과 불변')
    assert.equal(JSON.stringify((await H.state()).resultHeads), headsBefore, 'resultHeads 불변')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0, '실제 AI 제공자 작업 0건')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE input_tokens IS NOT NULL OR output_tokens IS NOT NULL")[0].n, 0, '토큰 사용 기록 0건')
    const server5xx = statuses.filter(s => / 5\d\d$/.test(s) && !/\/images\/\d+\/file /.test(s))
    assert.deepEqual(server5xx, [], '사진 파일 밖의 5xx 없음')
    assert.deepEqual(errors, [])
    await sleep(0)
    console.log('PASS 실서버 F60·F62 work_project.step ≤ 3, D-RS-01·resultHeads 불변, 실제 AI 0건')
    console.log('PASS live-confirm (격리 MySQL, AI_PROVIDER=mock, 외부 AI 호출 0건)')
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exit(1) })
