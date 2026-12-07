// W1-4-4 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock, BAZE_API_KEY 비움) → 격리 MySQL(ax_coaching_isolated_test).
// 6단계 활용·7단계 완료·서버 확정본 내보내기를 실제 응답과 DB 행(content_document·content_revision)으로 확인한다. AI 생성 API는 부르지 않는다.
// 실행 절차는 live.cjs 머리말과 같다(서버 인자는 live-confirm.cjs와 같아도 된다):
//   AI_PROVIDER=mock BAZE_API_KEY= ./gradlew bootRun --args='--ai.provider=mock --ai.mock-delay=PT2S --ai.rate-limit=200'
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-export.cjs --isolated
// 내보낸 파일은 Playwright 임시 다운로드 경로에서 읽는다. 격리 스키마에 작업·문서·버전 행을 남긴다(지우지 않음). 같은 서버에 반복 실행할 수 있다.
const fs = require('node:fs/promises')
const { BASE, launch, open, assert, until, harness, recordApp, dbRows } = require('../server-products/common.cjs')
// W2-7(WU-03 변경): 확정한 상품 소개글도 D-RS-01 목록에 들어가므로 ‘불변’ 비교는 문답 결과(resultSource 있음)만 대상으로 한다.
const onboardingResults = (page) => page.items.filter(r => r.resultSource !== null)

function unzip(bytes) {
  const files = new Map()
  let offset = 0
  while (bytes.readUInt32LE(offset) === 0x04034b50) {
    const size = bytes.readUInt32LE(offset + 18)
    const start = offset + 30
    const end = start + bytes.readUInt16LE(offset + 26)
    const data = end + bytes.readUInt16LE(offset + 28)
    files.set(bytes.toString('utf8', start, end), bytes.subarray(data, data + size))
    offset = data + size
  }
  return files
}

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  const browser = await launch()
  try {
    const { page, context } = await open(browser)
    page.setDefaultTimeout(20000)
    await context.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: BASE })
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
    const key = () => 'w1-ex-' + Date.now() + '-' + Math.random().toString(36).slice(2)
    const button = (name, scope = page) => scope.getByRole('button', { name, exact: true })
    const heading = (name) => page.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const bodyField = () => page.getByLabel('본문', { exact: true })
    const titleField = () => page.getByLabel('소개글 제목', { exact: true })
    const status = () => page.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
    const mainText = () => page.locator('main').innerText()
    const exportDialog = () => page.getByRole('dialog', { name: '상품 소개글 내보내기' })
    const dialogText = () => exportDialog().innerText()
    const runExport = () => button('내보내기', exportDialog())
    const ready = () => until(async () => /내보낼 확정본/.test(await dialogText()) && !(await runExport().isDisabled()), 'export ready')
    const openMore = async () => { const more = page.locator('main details').filter({ hasText: '다시 수정하거나 활용하기' }); if ((await more.getAttribute('open')) === null) await more.locator('summary').click() }
    const openExport = async () => { await openMore(); await button('파일 내보내기').click(); await exportDialog().waitFor(); await ready() }
    const closeExport = async () => { await page.keyboard.press('Escape'); await exportDialog().waitFor({ state: 'detached' }) }
    async function download(format) {
      await exportDialog().getByLabel('파일 형식').selectOption(format)
      const event = page.waitForEvent('download', { timeout: 90000 })
      await runExport().click()
      const d = await event
      return { name: d.suggestedFilename(), bytes: await fs.readFile(await d.path()) }
    }
    const docRow = id => dbRows('SELECT current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE content_document_id = ' + Number(id))[0]
    const revRows = id => dbRows('SELECT content_revision_id AS id, revision_no AS no, source_type AS source, title, body, confirmed_at AS confirmedAt FROM content_revision WHERE content_document_id = ' + Number(id) + ' ORDER BY revision_no')
    const confirmedRow = id => { const conf = String(docRow(id).conf); return revRows(id).find(r => String(r.id) === conf) }
    const detailOf = async id => ok(await H.json('GET', '/api/documents/' + id), 200)
    const appWrites = () => app.filter(e => e.method !== 'GET')
    const create = async (title) => {
      const work = ok(await H.json('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId, title }, { 'Idempotency-Key': key() }), 201)
      return ok(await H.json('PATCH', '/api/work-projects/' + work.workProjectId, { expectedVersion: work.version, context: '실서버 내보내기 이야기', concept: '소재 → 과정 → 선물', step: 3 }), 200)
    }
    const prepare = async (work) => ok(await H.json('POST', '/api/work-projects/' + work.workProjectId + '/document'), 201).document.contentDocumentId
    const saveAndConfirm = async (docId, title, body) => {
      const d = await detailOf(docId)
      const saved = await H.json('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: d.document.version, title, body })
      assert.ok([200, 201].includes(saved.status), JSON.stringify(saved.body))
      ok(await H.json('PUT', '/api/documents/' + docId + '/confirmation', { expectedVersion: saved.body.data.document.version, contentRevisionId: saved.body.data.revision.contentRevisionId }), 200)
    }

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    const resultsBefore = ok(await H.json('GET', '/api/results?page=0&size=100'), 200)
    const headsBefore = JSON.stringify(onboarding.resultHeads)
    const aiJobsBefore = dbRows('SELECT COUNT(*) AS n FROM ai_job')[0].n
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0)

    // ── 19·22·24·25. 저장 → 확인 → 확정 → 6단계(판매 채널 비활성) → 파일로 받기 → 7단계 + 창 ──
    const titleA = '실서버 칠보 <i>"겨울"</i> & \'선물\' 50%/할인? 🎁'
    const bodyA = '첫 줄 Hello 123 ~!@#$%^&*()\n\n<script>window.__xss=1</script>\n이모지 🎨🧵 끝\n   앞 공백\n마지막 줄'
    const workA = await create('실서버 내보내기 A')
    const docA = await prepare(workA)
    await page.goto(BASE + '/work/projects/' + workA.workProjectId)
    await heading(step4)
    await titleField().fill(titleA)
    await bodyField().fill(bodyA)
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    assert.ok(await page.getByRole('button', { name: /^판매 채널에 활용하기/ }).isDisabled())
    assert.ok(!(await page.getByRole('button', { name: /^파일로 받기/ }).isDisabled()))
    const rowA1 = confirmedRow(docA)
    assert.equal(rowA1.title, titleA)
    assert.equal(rowA1.body, bodyA)
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    let mark = appWrites().length
    await next().click()
    await exportDialog().waitFor()
    await ready()
    assert.equal(await page.locator('h1').innerText(), step7)
    const detailA = await detailOf(docA)
    assert.match(await dialogText(), /내보낼 확정본\s*v1/)
    // ── 1·2·5·8·13·14·16·17. 파일 = DB 확정본 ──
    let file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), rowA1.body, 'TXT = DB 확정본 본문')
    assert.ok(file.name.endsWith('_v1.txt') && !/[\\/:*?"<>|]/.test(file.name), file.name)
    file = await download('HTML')
    const html = await page.evaluate(h => { const d = new DOMParser().parseFromString(h, 'text/html'); return { h1: d.querySelector('h1').textContent, p: d.querySelector('p').textContent, scripts: d.querySelectorAll('script, i').length } }, file.bytes.toString('utf8'))
    assert.deepEqual(html, { h1: rowA1.title, p: rowA1.body.replaceAll('\n', ''), scripts: 0 })
    file = await download('ZIP')
    const zip = unzip(file.bytes)
    const version = JSON.parse(zip.get('version.json'))
    assert.deepEqual(version, { id: String(rowA1.id), documentId: docA, workProjectId: workA.workProjectId, title: rowA1.title, text: rowA1.body, version: 1, type: '상품 소개글', at: detailA.confirmedRevision.confirmedAt })
    assert.equal(zip.get([...zip.keys()].find(k => k.endsWith('_v1.txt'))).toString('utf8'), rowA1.body)
    file = await download('SVG')
    // W1-4-5-A 변경(의도된 표현 변경): 22자를 넘는 제목은 여러 줄(<text font-size="36"> 여러 개)이므로 글자 크기로 제목(36)·본문(28)을 나눠 읽는다.
    const svg = await page.evaluate(s => { const d = new DOMParser().parseFromString(s, 'image/svg+xml'); const of = size => Array.from(d.querySelectorAll('text[font-size="' + size + '"]')).map(x => x.textContent).join(''); return { error: !!d.querySelector('parsererror'), title: of(36), body: of(28) } }, file.bytes.toString('utf8'))
    assert.deepEqual(svg, { error: false, title: rowA1.title, body: rowA1.body.replaceAll('\n', '') })
    file = await download('PNG')
    assert.equal(file.bytes.subarray(0, 8).toString('hex'), '89504e470d0a1a0a')
    await page.evaluate(() => {
      const write = navigator.clipboard.writeText.bind(navigator.clipboard)
      navigator.clipboard.writeText = (text) => { window.copied = text; return write(text) }
    })
    await exportDialog().getByLabel('파일 형식').selectOption('복사')
    await runExport().click()
    await until(async () => /확정 글을 클립보드에 복사했어요/.test(await dialogText()), 'copied')
    assert.equal(await page.evaluate(() => window.copied), rowA1.body)
    assert.equal(appWrites().length, mark, '6→7·내보내기 중 쓰기 요청 0건')
    assert.equal(JSON.stringify(confirmedRow(docA)), JSON.stringify(rowA1), '복사·내보내기는 확정본·confirmed_at을 바꾸지 않음')
    await closeExport()
    const m7 = await mainText()
    assert.ok(m7.includes('실서버 내보내기 A') && m7.includes(titleA) && /확정 버전\s*v1/.test(m7) && /결과물\s*상세페이지 · 상품 소개글/.test(m7))
    console.log('PASS 실서버 19·22·24·25·1·2·5·6·7·8·13·14·16·17 확정 → 6(판매 채널 비활성) → 7+창, TXT·HTML·ZIP·SVG·PNG·복사가 DB 확정본과 일치(이스케이프·이름 처리), 쓰기 0건·확정본 불변')

    // ── 28·29·36·30·31·41. 7→4 수정 저장(새 MANUAL_EDIT·확정 포인터·confirmed_at 불변) → 새로고침 4 → 재확정 → 새 확정본 내보내기 ──
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    const bodyA2 = bodyA + '\n확정 뒤 실서버 수정'
    await bodyField().fill(bodyA2)
    await page.getByRole('button', { name: '지금 저장하기' }).first().click()
    await until(async () => /저장했어요/.test(await status()), 'saved')
    const rowsAfterEdit = revRows(docA)
    assert.equal(rowsAfterEdit.at(-1).source, 'MANUAL_EDIT')
    assert.equal(rowsAfterEdit.at(-1).confirmedAt, null)
    assert.equal(String(docRow(docA).conf), String(rowA1.id), '확정 포인터 그대로')
    assert.equal(JSON.stringify(rowsAfterEdit[0]), JSON.stringify(rowA1), '이전 확정본 제목·본문·confirmed_at 그대로')
    assert.equal((await detailOf(docA)).document.state, 'DRAFT_WITH_CONFIRMED_VERSION')
    await page.reload()
    await heading(step4)
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    await page.getByRole('button', { name: /^파일로 받기/ }).click()
    await next().click()
    await exportDialog().waitFor()
    await ready()
    assert.match(await dialogText(), /내보낼 확정본\s*v2/)
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), bodyA2)
    assert.equal(file.bytes.toString('utf8'), confirmedRow(docA).body)
    assert.equal(JSON.stringify(revRows(docA)[0]), JSON.stringify(rowA1), '재확정 뒤에도 이전 확정본 confirmed_at 보존')
    await closeExport()
    console.log('PASS 실서버 28·29·36·30·31·41 확정 뒤 수정은 새 MANUAL_EDIT·포인터 불변·새로고침 4단계, 재확정 뒤 내보내기는 새 확정본, 이전 confirmed_at 보존')

    // ── 38·39. 다른 탭(하네스)의 재확정: 창을 열기 전이면 바뀐 버전을 알리고, 연 동안이면 대상 고정 → 다시 확인할 때만 바뀜 ──
    await saveAndConfirm(docA, titleA, bodyA2 + '\n다른 탭 v3')
    await openExport()
    assert.match(await dialogText(), /앞서 보던 확정본은 v2이었지만 서버의 최신 확정본은 v3이에요/)
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), confirmedRow(docA).body)
    await saveAndConfirm(docA, titleA, bodyA2 + '\n다른 탭 v4')
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), bodyA2 + '\n다른 탭 v3', '연 동안 다른 탭 확정은 대상 불변')
    await button('최신 확정본 다시 확인하기', exportDialog()).click()
    await until(async () => /서버의 최신 확정본은 v4이에요/.test(await dialogText()), 'recheck v4')
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), bodyA2 + '\n다른 탭 v4')
    await closeExport()
    assert.match(await mainText(), /이 상품 소개글이 바뀌었어요/)
    await button('최신 상태 불러오기').click()
    await until(async () => /확정 버전\s*v4/.test(await mainText()), 'reloaded v4')
    console.log('PASS 실서버 38·39 다른 탭 재확정: 열기 전 변경은 알림과 함께 최신 확정본, 연 동안 변경은 대상 고정·다시 확인에서만 v4, 화면은 ‘최신 상태 불러오기’로 갱신')

    // ── 34·35·43. 작업 B(같은 상품) 분리, 6단계 새로고침 → 7, 7단계 새로고침 → 7 ──
    const workB = await create('실서버 내보내기 B')
    const docB = await prepare(workB)
    await saveAndConfirm(docB, 'B 실서버 확정 제목', 'B 실서버 확정 본문')
    await page.goto(BASE + '/work/projects/' + workB.workProjectId)
    await heading(step7)
    const before = app.length
    await openExport()
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), 'B 실서버 확정 본문')
    assert.ok(app.slice(before).every(e => !e.path.startsWith('/api/documents/') || e.path === '/api/documents/' + docB), 'B 문서만 조회')
    await closeExport()
    await openMore()
    await button('본문 수정하기').click()
    await heading(step4)
    await next().click()
    await heading(step5)
    await next().click()
    await heading(step6)
    await page.reload()
    await heading(step7)
    await page.reload()
    await heading(step7)
    console.log('PASS 실서버 34·35·43 작업 B는 B 확정본만, 6단계·7단계 새로고침은 7단계')

    // ── 15. 긴 제목(300자)·긴 본문: 파일 원문 그대로 ──
    const longTitle = '실서버긴제목'.repeat(50)
    const longBody = Array.from({ length: 300 }, (_, i) => i % 7 === 6 ? '' : (i + 1) + '줄 칠보 설명 🔥 ' + 'ABC가나다'.repeat(i % 5)).join('\n')
    const workC = await create('실서버 내보내기 C')
    const docC = await prepare(workC)
    await saveAndConfirm(docC, longTitle, longBody)
    await page.setViewportSize({ width: 320, height: 800 })
    await page.goto(BASE + '/work/projects/' + workC.workProjectId)
    await heading(step7)
    const [sw, cw] = await page.evaluate(() => [document.documentElement.scrollWidth, document.documentElement.clientWidth])
    assert.ok(sw <= cw, '320px 가로 넘침 없음')
    await openExport()
    file = await download('TXT')
    assert.equal(file.bytes.toString('utf8'), confirmedRow(docC).body)
    assert.equal(confirmedRow(docC).title, longTitle)
    file = await download('ZIP')
    assert.equal(JSON.parse(unzip(file.bytes).get('version.json')).title, longTitle)
    await closeExport()
    await page.setViewportSize({ width: 1440, height: 900 })
    console.log('PASS 실서버 15 300자 제목·긴 본문 TXT·ZIP이 DB 확정본 그대로, 320px 가로 넘침 없음')

    // ── 42·45. work_project.step ≤ 3, D-RS-01·resultHeads 불변, AI 작업 0건 ──
    const steps = dbRows('SELECT step FROM work_project WHERE work_project_id IN (' + [workA, workB, workC].map(w => Number(w.workProjectId)).join(',') + ')')
    assert.ok(steps.every(r => r.step <= 3), JSON.stringify(steps))
    const resultsAfter = ok(await H.json('GET', '/api/results?page=0&size=100'), 200)
    assert.equal(onboardingResults(resultsAfter).length, onboardingResults(resultsBefore).length, 'D-RS-01 문답 결과 불변')
    assert.equal(JSON.stringify((await H.state()).resultHeads), headsBefore, 'resultHeads 불변')
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM ai_job')[0].n, aiJobsBefore, '이 검증에서 AI 작업 0건')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0, '실제 AI 제공자 작업 0건')
    assert.ok(!app.some(e => /generations|current-revision|ai-jobs/.test(e.path)), 'EP-WR-05·09·D-AI 요청 없음')
    assert.ok(!app.some(e => e.method !== 'GET' && (e.path.startsWith('/api/results') || e.path === '/api/onboarding')))
    const server5xx = statuses.filter(s => / 5\d\d$/.test(s) && !/\/images\/\d+\/file /.test(s))
    assert.deepEqual(server5xx, [], '사진 파일 밖의 5xx 없음')
    assert.deepEqual(errors, [])
    console.log('PASS 실서버 42·45 work_project.step ≤ 3, D-RS-01·resultHeads 불변, AI 작업 0건(실제 AI 0건)')
    console.log('PASS live-export (격리 MySQL, AI_PROVIDER=mock, 외부 AI 호출 0건)')
  } finally {
    await browser.close()
  }
}

main().catch(error => { console.error(error); process.exit(1) })
