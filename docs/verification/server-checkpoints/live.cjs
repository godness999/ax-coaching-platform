// ④ 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(서버 mock AI 제공자) → 격리 MySQL(ax_coaching_isolated_test). 실제 외부 AI는 호출하지 않는다.
// 실행 전: reset-isolated.js로 격리 스키마를 비우고 서버를 격리 DB·전용 사진 저장소로 띄운다.
//   서버: --ai.provider=mock --ai.mock-delay=PT2S --ai.rate-limit=200  (DB_URL·DB_USERNAME·DB_PASSWORD는 TEST_DB_* 값, PRODUCT_IMAGE_STORAGE_ROOT는 전용 폴더)
// 초기 상태(빈 프로필·위치 없음)가 아니면 아무것도 쓰지 않고 멈춘다.
// PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live.cjs --isolated
// 1부: 화면 조작만으로 작가 소개 → 처음 이야기 → 브랜드 → 상품 단계 진입까지. 2부: 같은 서버에서 계약(해시·version·결과 버전·오류 코드)과 화면 동작을 확인한다.
const assert = require('node:assert/strict')
const { BASE, launch, open } = require('../management-layout/lib.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 20000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(100)
  }
  assert.fail('timeout: ' + message)
}
const pathOf = (page) => { const u = new URL(page.url()); return decodeURIComponent(u.pathname + u.search) }

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const browser = await launch()
  let page
  try {
    const opened = await open(browser)
    page = opened.page
    const { context } = opened
    page.setDefaultTimeout(30000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    // 앱이 보낸 요청만 기록한다(검증 하네스의 직접 호출은 제외).
    const app = []
    const recordApp = (p) => p.on('request', (r) => {
      // 경로가 /api/로 시작하는 요청만 API 호출이다(Vite가 내려주는 /src/services/api/*.js 모듈 요청은 제외).
      if (!new URL(r.url()).pathname.startsWith('/api/') || r.headers()['x-verify-harness']) return
      app.push({ method: r.method(), path: new URL(r.url()).pathname, body: r.postData(), page: (() => { try { return new URL(r.frame().url()).pathname } catch { return '' } })() })
    })
    recordApp(page)
    const appCalls = (method, pattern) => app.filter((e) => e.method === method && pattern.test(e.path))
    const api = (p, method, path, body) => p.evaluate(async ([method, path, body]) => {
      const response = await fetch(path, { method, headers: { Accept: 'application/json', 'X-Verify-Harness': '1', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }) },
        body: body === undefined ? undefined : JSON.stringify(body) })
      return { status: response.status, body: await response.json() }
    }, [method, path, body])
    const H = (method, path, body) => api(page, method, path, body)
    const state = async () => (await H('GET', '/api/onboarding')).body.data
    const heads = async () => Object.fromEntries((await state()).resultHeads.map((h) => [h.resultSource, h.latestVersion]))

    await page.goto(BASE + '/depth-symbol.svg')
    const s0 = await state()
    assert.ok(s0.profile.version === '0' && s0.profile.creatorName === null && s0.progress.lastQuestionPath === null && s0.choiceItems.every((i) => i.version === '0') &&
      s0.checkpoints.every((c) => c.status === 'NOT_BUILT'), 'refusing to run: server is not a freshly initialized isolated schema')

    // ============ 1부: 화면 조작만으로 상품 단계 진입까지 ============
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/questions/welcome')
    await page.getByRole('link', { name: '작가님 이야기 시작하기' }).click()
    await page.waitForURL(/\/questions\/about/)
    await page.locator('input[name="artistName"]').fill('실서버 작가')
    await page.locator('input[name="workField"]').fill('칠보 공예')
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await page.waitForURL(/step=1/)
    for (let step = 1; step <= 6; step++) await page.getByRole('button', { name: '이건 나중에 적을게요' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/about')
    await page.getByRole('heading', { name: '작가님은 이런 작업을 하시네요.' }).waitFor()
    assert.equal(appCalls('POST', /checkpoints\/ABOUT\/build$/).length, 1, 'ABOUT: one build on entry')
    assert.equal(appCalls('POST', /checkpoints\/ABOUT\/acceptance$/).length, 0, 'ABOUT: no automatic accept')
    let s = await state()
    const about1 = s.checkpoints[0]
    assert.equal(about1.status, 'READY')
    assert.ok(/^[0-9a-f]{64}$/.test(about1.inputHash) && about1.inputHash === about1.currentInputHash)
    // 서버가 만든 문단이 그대로 보인다.
    for (const section of about1.sections) { await page.getByText(section.heading, { exact: true }).first().waitFor() }
    await page.getByRole('button', { name: '처음 이야기로' }).click()
    await page.waitForURL(/\/questions\/start/)
    const aboutAccept = appCalls('POST', /checkpoints\/ABOUT\/acceptance$/)
    assert.equal(aboutAccept.length, 1)
    assert.deepEqual(JSON.parse(aboutAccept[0].body), { expectedVersion: about1.version, inputHash: about1.inputHash }, 'accept sends the version and hash of the shown checkpoint')
    s = await state()
    assert.equal(s.checkpoints[0].status, 'ACCEPTED')
    assert.equal(s.resultHeads.find((h) => h.resultSource === 'CHECKPOINT_ABOUT').latestVersion, 1)
    console.log('PASS 1) about input → server checkpoint ABOUT build → accept → start')

    const answers = ['처음 배운 날의 기억이 남아 있어요', '좋은 재료만 쓰고 끝까지 다듬어요', '선물을 고르는 분들이 많이 찾아요']
    for (let q = 0; q < 3; q++) {
      await page.waitForURL(new RegExp('/questions/start\\?q=' + q + '$'))
      await page.locator('main textarea').first().fill(answers[q])
      await page.getByRole('button', { name: '다음으로' }).click()
      await page.waitForURL(new RegExp('q=' + q + '&pane=detail'))
      await page.getByRole('button', { name: '내용 정리하기' }).click()
      await page.waitForURL(new RegExp('q=' + q + '&pane=summary'))
      await page.getByRole('button', { name: '다음 이야기로' }).click()
    }
    await page.waitForURL(/\/questions\/start\?q=3$/)
    await page.getByRole('button', { name: '차분하고 정돈된' }).click()
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/q=3&pane=detail/)
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await page.waitForURL(/q=3&pane=summary/)
    await page.getByRole('button', { name: '다음 이야기로' }).click()
    await page.waitForURL(/\/questions\/start\?q=4$/)
    await page.locator('#story-goal').fill('12')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(/q=4&pane=detail/)
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await page.waitForURL(/q=4&pane=summary/)
    await page.getByRole('button', { name: '브랜드 방향 보기' }).click()
    await page.waitForURL(BASE + '/questions/start?view=choose', { timeout: 60000 })
    await page.getByRole('button', { name: /^방향 1,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    // 고친 문장을 저장한 뒤 확정한다.
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    const directionText = '실서버에서 직접 고친 첫 방향 문장입니다.'
    await page.getByLabel('문장 수정').fill(directionText)
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/start')
    const directionApprove = appCalls('POST', /choice-items\/DIRECTION\/approval$/)
    assert.equal(directionApprove.length, 1)
    const edits = appCalls('PUT', /choice-items\/DIRECTION\/candidates\/\d+\/edit$/)
    assert.ok(edits.length >= 1, 'edit saved before the confirm')
    assert.ok(app.findIndex((e) => e === edits.at(-1)) < app.findIndex((e) => e === directionApprove[0]), 'edit before approval')
    s = await state()
    assert.equal(s.choiceItems[0].approved, true)
    assert.equal(s.choiceItems[0].text, directionText)
    assert.equal(s.resultHeads.find((h) => h.resultSource === 'BRAND_FIRST_DOCUMENT').latestVersion, 1)
    await page.getByText(/첫 브랜드 문서’ 버전 1이 기록됐어요/).waitFor()
    await page.getByRole('heading', { name: '작가님의 이야기를 이렇게 이해했어요.' }).waitFor()
    assert.equal(appCalls('POST', /checkpoints\/START\/build$/).length, 1)
    await page.getByText(directionText).first().waitFor()
    await page.getByRole('button', { name: '브랜드 정리로' }).click()
    await page.waitForURL(/\/questions\/brand\?intro=0/)
    assert.equal(appCalls('POST', /checkpoints\/START\/acceptance$/).length, 1)
    console.log('PASS 1) story answers, direction candidates, confirm (edit saved first, result v1), START checkpoint accepted')

    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '브랜드 정리 시작하기' }).click()
    for (let i = 0; i < 7; i++) {
      await page.waitForURL(new RegExp('/questions/brand\\?item=' + i + '(&view=choose)?$'), { timeout: 60000 })
      if (!page.url().includes('view=choose')) await page.waitForURL(new RegExp('item=' + i + '&view=choose'), { timeout: 60000 })
      await page.getByRole('button', { name: /^방향 1,/ }).click()
      await page.waitForURL(new RegExp('item=' + i + '&view=review'))
      await page.getByRole('button', { name: i === 6 ? '브랜드 저장하고 상품으로' : '확정하고 다음 이야기' }).click()
      if (i < 6) await page.waitForURL(new RegExp('/questions/brand\\?item=' + (i + 1)))
    }
    await page.waitForURL(BASE + '/questions/checkpoint/brand')
    s = await state()
    assert.ok(s.choiceItems.slice(1, 8).every((i) => i.approved), 'seven brand items confirmed on the server')
    assert.equal(appCalls('POST', /choice-items\/BRAND_[A-Z]+\/approval$/).length, 7)
    assert.equal(s.resultHeads.find((h) => h.resultSource === 'BRAND_DOCUMENT').latestVersion, 1, 'brand document recorded only once the group was complete')
    await page.getByText(/브랜드 문서’ 버전 1이 기록됐어요/).waitFor()
    await page.getByRole('heading', { name: '작가님의 브랜드를 정리하면 다음과 같아요.' }).waitFor()
    assert.equal(appCalls('POST', /checkpoints\/BRAND\/build$/).length, 1)
    const brand1 = s.checkpoints[2]
    await page.getByRole('button', { name: '상품 이야기로' }).click()
    await page.waitForURL(BASE + '/questions/products')
    s = await state()
    assert.deepEqual(s.status.stages.map((x) => x.checkpointStatus), ['ACCEPTED', 'ACCEPTED', 'ACCEPTED', 'NOT_BUILT', 'NOT_BUILT'])
    assert.equal(s.checkpoints[2].acceptedResultId !== null, true)
    assert.equal(brand1.stageKey, 'BRAND')
    console.log('PASS 1) brand 7 items confirm → BRAND checkpoint accepted → products stage (no product/photo API from the app)')
    // 새로고침·뒤로 가기: 서버 상태 그대로 문답 위치가 복원된다.
    await page.reload()
    await page.waitForURL(BASE + '/questions/products')
    await page.goto(BASE + '/questions/checkpoint/brand')
    await page.getByText('확인 완료').waitFor()
    assert.equal(appCalls('POST', /checkpoints\/BRAND\/build$/).length, 1, 'accepted checkpoint is not rebuilt on re-entry')
    assert.equal(appCalls('POST', /checkpoints\/BRAND\/acceptance$/).length, 1)
    await page.goBack()
    console.log('PASS 1) reload and back keep the server state; no rebuild/re-accept of an accepted checkpoint')

    // ============ 2부: 계약 확인 ============
    // 같은 입력의 반복 만들기·반복 확인: 새 version·새 결과 버전이 없다.
    let r = await H('POST', '/api/onboarding/checkpoints/BRAND/build')
    assert.deepEqual([r.status, r.body.data.checkpoint.version, r.body.data.checkpoint.status], [200, s.checkpoints[2].version, 'ACCEPTED'], 'build with unchanged input is a no-op')
    r = await H('POST', '/api/onboarding/checkpoints/BRAND/acceptance', { expectedVersion: '1', inputHash: s.checkpoints[2].inputHash })
    assert.equal(r.status, 200, 'repeated accept of an accepted checkpoint: 200 even with an old expectedVersion')
    assert.equal(r.body.data.result.resultId, s.checkpoints[2].acceptedResultId)
    assert.equal((await heads()).CHECKPOINT_BRAND, 1)
    // 정리 상태가 없는 단계의 오류 코드(실서버 판정).
    r = await H('POST', '/api/onboarding/checkpoints/DESIGN/acceptance', { expectedVersion: '0', inputHash: 'a'.repeat(64) })
    assert.deepEqual([r.status, r.body.error.code], [409, 'CHECKPOINT_NOT_BUILT'])
    r = await H('POST', '/api/onboarding/checkpoints/DESIGN/build')
    assert.deepEqual([r.status, r.body.error.code], [422, 'STAGE_NOT_READY'])
    r = await H('POST', '/api/onboarding/checkpoints/PRODUCTS/build')
    assert.deepEqual([r.status, r.body.error.code], [422, 'STAGE_NOT_READY'])
    r = await H('POST', '/api/onboarding/checkpoints/ABOUT/acceptance', { expectedVersion: s.checkpoints[0].version, inputHash: 'b'.repeat(64) })
    assert.equal(r.status, 409)
    assert.equal(r.body.error.code, 'CHECKPOINT_INPUT_CHANGED', 'a hash other than the stored/current one is rejected')
    console.log('PASS 2) API: no-op build/repeat accept, NOT_BUILT / STAGE_NOT_READY / INPUT_CHANGED on the real server')

    // 정리를 보는 사이 입력이 바뀜(실서버 CHECKPOINT_INPUT_CHANGED): 화면은 최신 정리를 새로 만들어 보이고 자동으로 확인하지 않는다.
    const profile = (await state()).profile
    r = await H('PATCH', '/api/creator-profile', { expectedVersion: profile.version, workField: '바뀐 칠보 공예' })
    assert.equal(r.status, 200)
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('heading', { name: '작가님은 이런 작업을 하시네요.' }).waitFor()
    assert.equal(appCalls('POST', /checkpoints\/ABOUT\/build$/).length, 2, 'NEEDS_RECHECK entry rebuilds once')
    s = await state()
    assert.equal(s.checkpoints[0].status, 'READY')
    assert.equal(s.checkpoints[0].acceptedAt, null, 'rebuilt checkpoint needs a new confirmation')
    const shownHash = s.checkpoints[0].inputHash
    r = await H('PATCH', '/api/creator-profile', { expectedVersion: (await state()).profile.version, workField: '또 바뀐 칠보 공예' })
    assert.equal(r.status, 200)
    await page.getByRole('button', { name: '처음 이야기로' }).click()
    await page.getByText(/오래된 정리가 되어 확인하지 않았어요/).waitFor()
    await until(async () => appCalls('POST', /checkpoints\/ABOUT\/build$/).length === 3, 'rebuild after INPUT_CHANGED')
    const accepts = appCalls('POST', /checkpoints\/ABOUT\/acceptance$/)
    assert.equal(accepts.length, 2)
    assert.equal(JSON.parse(accepts[1].body).inputHash, shownHash, 'the hash the user saw, not the newer server hash')
    s = await state()
    assert.equal(s.checkpoints[0].status, 'READY')
    assert.notEqual(s.checkpoints[0].inputHash, shownHash)
    assert.equal(pathOf(page), '/questions/checkpoint/about')
    await page.getByText('또 바뀐 칠보 공예').first().waitFor()
    await page.getByRole('button', { name: '처음 이야기로' }).click()
    await page.waitForURL(/\/questions\/start/)
    assert.equal((await heads()).CHECKPOINT_ABOUT, 2, 'second accepted body is a new version')
    // 처음 상태로 되돌린 본문(A→B→A)은 직전 확정본(B)과 다르므로 새 버전이다.
    r = await H('PATCH', '/api/creator-profile', { expectedVersion: (await state()).profile.version, workField: '칠보 공예' })
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: '처음 이야기로' }).click()
    await page.waitForURL(/\/questions\/start/)
    assert.equal((await heads()).CHECKPOINT_ABOUT, 3, 'A → B → A is v3')
    console.log('PASS 2) UI: INPUT_CHANGED rebuilds and asks again (no auto accept, old hash was sent), accepted versions v2 then A→B→A v3')

    // 확정: 그룹이 모두 확정된 뒤 앞 항목을 고쳐 다시 확정하면 서버가 브랜드 문서 새 버전을 기록한다(화면은 서버 응답의 결과만 안내).
    const brandBefore = (await heads()).BRAND_DOCUMENT
    assert.equal(brandBefore, 1)
    const editAndConfirm = async (item, value) => {
      await page.goto(BASE + '/questions/brand?item=' + item + '&view=review')
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      await page.getByLabel('문장 수정').fill(value)
      await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
      await page.waitForURL(BASE + '/questions/checkpoint/brand')
    }
    const original = (await state()).choiceItems[3].text
    await editAndConfirm(2, '실서버에서 앞 항목을 고쳐 다시 확정한 문장')
    assert.equal((await heads()).BRAND_DOCUMENT, 2, 're-confirming a front item after the group was complete records v2')
    await page.getByText(/브랜드 문서’ 버전 2가 기록됐어요|버전 2이 기록됐어요/).waitFor()
    await editAndConfirm(2, original)
    assert.equal((await heads()).BRAND_DOCUMENT, 3, 'A → B → A is v3')
    // 같은 본문을 다시 확정(편집 없이): 새 버전이 없다.
    await page.goto(BASE + '/questions/brand?item=2&view=review')
    await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/brand')
    assert.equal((await heads()).BRAND_DOCUMENT, 3, 'same body, no new version')
    s = await state()
    // 확정 문장이 바뀌어 NEEDS_RECHECK가 된 정리는 진입하면 다시 만들어지고, 새 정리는 다시 확인받아야 한다(이전 확인을 이어받지 않음).
    assert.deepEqual([s.checkpoints[2].status, s.checkpoints[2].acceptedAt], ['READY', null], 'the rebuilt brand checkpoint must be confirmed again')
    assert.ok(appCalls('POST', /checkpoints\/BRAND\/build$/).length >= 3, 'rebuilt on entry after the confirmed text changed')
    console.log('PASS 2) UI: front-item re-confirm after complete group → result v2, back to original → v3, same body repeat → no new version')

    // 두 탭: 다른 탭이 항목을 먼저 바꾸면 확정은 409로 멈추고, 최신 version으로 자동 재전송하지 않는다.
    const tabB = await context.newPage()
    recordApp(tabB)
    tabB.setDefaultTimeout(30000)
    await page.goto(BASE + '/questions/brand?item=3&view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).waitFor()
    await tabB.goto(BASE + '/questions/brand?item=3&view=review')
    await tabB.getByRole('button', { name: '문장 수정하기' }).click()
    await tabB.getByLabel('문장 수정').fill('다른 탭에서 고친 문장')
    await until(async () => (await state()).choiceItems[4].text === '다른 탭에서 고친 문장', 'tab B saved')
    const approvals = appCalls('POST', /choice-items\/BRAND_TARGET\/approval$/).length
    await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await page.getByText(/다른 곳에서 이 항목이 먼저 바뀌어 확정하지 않았어요/).waitFor()
    await sleep(500)
    assert.equal(appCalls('POST', /choice-items\/BRAND_TARGET\/approval$/).length, approvals + 1, 'no automatic resend after 409')
    assert.equal((await state()).choiceItems[4].approved, false, 'the stale confirm did not confirm the other tab text')
    await tabB.close()
    // 사용자가 최신 내용을 보고 다시 확정한다.
    await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await page.waitForURL(BASE + '/questions/checkpoint/brand')
    assert.equal((await state()).choiceItems[4].approved, true)
    console.log('PASS 2) two tabs: 409 on confirm, no resend, user confirms the latest text')

    assert.deepEqual(errors, [], 'no page errors')
    const writes = app.filter((e) => e.method !== 'GET').map((e) => e.method + ' ' + e.path.replace(/\d+/g, ':id'))
    assert.ok(!writes.some((w) => /products|work-projects|results|brand-documents/.test(w)), 'no out-of-scope writes: ' + [...new Set(writes)].join(','))
    const outside = app.filter((e) => /\/api\/(results|products|work-projects)/.test(e.path)).map((e) => e.method + ' ' + e.path + (e.page ? ' @' + e.page : ''))
    assert.ok(!outside.length, 'no out-of-scope API calls: ' + [...new Set(outside)].join(','))
    console.log('PASS no page errors, no product/photo/work/result API calls from the app')
  } catch (error) {
    console.log('FAILURE ' + String(error.message).split('\n').slice(0, 8).join('\n'))
    if (page) console.log('DEBUG url=' + pathOf(page) + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
