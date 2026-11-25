// ② 실제 연동 검증: 브라우저 → Vite 프록시 → Spring Boot → 격리 MySQL(ax_coaching_isolated_test).
// 실행 전: 격리 스키마의 행을 IsolatedRows.deleteAll 순서로 비우고, 서버를 격리 DB·전용 사진 저장소로 띄운다.
// 개발 DB에서 실행하지 않도록 초기 상태(빈 프로필·위치 없음)가 아니면 아무것도 쓰지 않고 멈춘다.
// PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live.cjs --isolated
const assert = require('node:assert/strict')
const { BASE, launch, open, pathOf } = require('../management-layout/lib.cjs')
const { FOLLOWUP } = require('./fake.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 8000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(60)
  }
  assert.fail('timeout: ' + message)
}
function api(page, method, path, body, headers = {}) {
  return page.evaluate(async ([method, path, body, headers]) => {
    const response = await fetch(path, { method, headers: { Accept: 'application/json', 'X-Verify-Harness': '1', ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers },
      body: body === undefined ? undefined : JSON.stringify(body) })
    return { status: response.status, body: await response.json() }
  }, [method, path, body, headers])
}

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const browser = await launch()
  try {
    const { page, context } = await open(browser)
    page.setDefaultTimeout(10000)
    page.on('dialog', (dialog) => dialog.accept())
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    await page.goto(BASE + '/depth-symbol.svg')
    const start = await api(page, 'GET', '/api/onboarding')
    assert.equal(start.status, 200)
    const s0 = start.body.data
    assert.ok(s0.profile.version === '0' && s0.profile.creatorName === null && s0.progress.lastQuestionPath === null && s0.storyAnswers.every((a) => a.version === '0'),
      'refusing to run: server is not a freshly initialized isolated schema')
    const profile = async () => (await api(page, 'GET', '/api/creator-profile')).body.data
    const state = async () => (await api(page, 'GET', '/api/onboarding')).body.data
    const writes = []
    // 앱이 보낸 쓰기만 센다(검증 하네스의 직접 호출은 제외).
    page.on('request', (r) => { if (r.url().includes('/api/') && r.method() !== 'GET' && !r.headers()['x-verify-harness']) writes.push(r.method() + ' ' + new URL(r.url()).pathname) })

    // 프로필: 신규 입력 → 저장 → 재조회
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/questions/welcome')
    await page.getByRole('link', { name: '작가님 이야기 시작하기' }).click()
    await page.locator('input[name="artistName"]').pressSequentially('실서버 작가', { delay: 30 })
    await page.locator('input[name="workField"]').pressSequentially('칠보 공예', { delay: 30 })
    await page.getByText('서버에 저장했어요.').waitFor()
    let p = await profile()
    assert.deepEqual([p.creatorName, p.workField, p.version], ['실서버 작가', '칠보 공예', '1'])
    assert.equal(writes.filter((w) => w === 'PATCH /api/creator-profile').length, 1, 'debounced to one PATCH')
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await page.waitForURL(BASE + '/questions/about?step=1')
    const works = page.getByLabel('만드는 작품')
    await works.fill('칠보 팔찌와 반지')
    await page.getByText('서버에 저장했어요.').waitFor()
    await page.reload()
    await page.getByRole('heading', { name: '주로 어떤 작품을 만드시나요?' }).waitFor()
    assert.equal(await works.inputValue(), '칠보 팔찌와 반지')
    p = await profile()
    assert.deepEqual([p.representativeWorks, p.version], ['칠보 팔찌와 반지', '2'])
    console.log('PASS live profile input → PATCH → MySQL commit → D-PF-01/D-ON-01 re-read after reload')

    // 선택 필드 비우기 → null, 생략 필드 유지
    await works.fill('')
    await until(async () => (await profile()).representativeWorks === null, 'cleared to null')
    p = await profile()
    assert.deepEqual([p.creatorName, p.workField, p.version], ['실서버 작가', '칠보 공예', '3'])
    console.log('PASS live clear → null, omitted fields kept')

    // 직접 계약 확인: no-op version 유지, null/생략, 범위 오류, 409, 빈 변경
    let r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '3', creatorName: '실서버 작가' })
    assert.deepEqual([r.status, r.body.data.version], [200, '3'], 'no-op keeps version')
    r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '3', creatorName: '   ' })
    assert.deepEqual([r.status, r.body.data.creatorName, r.body.data.workField, r.body.data.version], [200, null, '칠보 공예', '4'], 'blank → null, omission keeps')
    r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '4', creatorName: '실서버 작가' })
    assert.equal(r.body.data.version, '5')
    for (const [body, field] of [[{ activityYears: 100 }, 'activityYears'], [{ activityYears: 0 }, 'activityYears'], [{ workshopName: '가'.repeat(151) }, 'workshopName'],
      [{ regionCode: 'Z' }, 'regionCode'], [{ referenceLink: 'a'.repeat(501) }, 'referenceLink']]) {
      r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '5', ...body })
      assert.deepEqual([r.status, r.body.error.code, r.body.error.fieldErrors[0].field], [422, 'VALIDATION_FAILED', field])
    }
    r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '2', workField: 'x' })
    assert.deepEqual([r.status, r.body.error.code, r.body.error.details.currentVersion], [409, 'VERSION_CONFLICT', '5'])
    r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '5' })
    assert.deepEqual([r.status, r.body.error.code], [422, 'EMPTY_PATCH'])
    assert.equal((await profile()).version, '5', 'rejected requests changed nothing')
    console.log('PASS live no-op version, blank→null, 422 limits (activityYears/151/regionCode/501), 409 currentVersion, EMPTY_PATCH')

    // 두 탭 동시 수정: 늦게 저장한 탭은 409 → 최신 저장본(D-PF-01) 비교 → 명시적 선택
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByRole('heading', { name: '공방이나 브랜드 이름이 있나요?' }).waitFor()
    const shop = page.getByLabel('공방·브랜드 이름')
    await page.reload()
    await shop.waitFor()
    const other = await context.newPage()
    other.on('dialog', (dialog) => dialog.accept())
    await other.goto(BASE + '/questions/about?step=3')
    await other.getByLabel('공방·브랜드 이름').fill('B탭 공방')
    await other.getByText('서버에 저장했어요.').waitFor()
    await shop.fill('A탭 공방')
    await page.getByText('최신 저장본: B탭 공방').waitFor()
    assert.equal((await profile()).workshopName, 'B탭 공방', 'conflict does not overwrite')
    await page.getByRole('button', { name: '지금 입력으로 저장하기' }).click()
    await until(async () => (await profile()).workshopName === 'A탭 공방', 'explicit keep mine')
    await other.close()
    console.log('PASS live two tabs: 409 VERSION_CONFLICT, latest shown, explicit resave on latest version')

    // 응답 유실: 서버에는 반영되고 응답만 잃음 → D-PF-01로 확인, 다시 보내지 않음
    let lost = 0
    await page.route(BASE + '/api/creator-profile', async (route) => {
      if (route.request().method() !== 'PATCH' || lost++) return route.continue()
      await route.fetch()
      await route.abort('failed')
    })
    const before = (await profile()).version
    await shop.fill('유실 응답 공방')
    await page.getByText('서버에 저장했어요.').waitFor()
    await sleep(1200)
    p = await profile()
    assert.deepEqual([p.workshopName, p.version, lost], ['유실 응답 공방', String(BigInt(before) + 1n), 1], 'committed once, not resent')
    await page.unroute(BASE + '/api/creator-profile')
    // 네트워크 실패(서버 미도달) → 저장 실패 표시 → 이동하지 않음 → 재시도
    await page.route(BASE + '/api/creator-profile', (route) => route.abort('failed'))
    await shop.fill('재시도 공방')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByText('입력을 저장하지 못해 이동하지 않았어요.', { exact: false }).waitFor()
    assert.equal(pathOf(page), '/questions/about?step=3')
    await page.unroute(BASE + '/api/creator-profile')
    await page.getByRole('button', { name: '다시 저장하기' }).click()
    await until(async () => (await profile()).workshopName === '재시도 공방', 'retry committed')
    console.log('PASS live lost response confirmed by D-PF-01, network failure blocks move, retry commits')

    // 진행 위치: 이동 저장 → 새로고침 재접속 복원
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.waitForURL(BASE + '/questions/about?step=4')
    await until(async () => (await state()).progress.lastQuestionPath === '/questions/about?step=4', 'progress saved')
    assert.equal((await state()).progress.positions.ABOUT, '?step=4')
    const fresh = await browser.newContext()
    const second = await fresh.newPage()
    await second.goto(BASE + '/')
    await second.waitForURL(BASE + '/questions/about?step=4')
    await fresh.close()
    console.log('PASS live D-ON-02 position saved and restored in a new browser context')

    // 하네스 준비(UI 범위 밖, ③ API): ABOUT 정리 확인과 DIRECTION 후보 생성·선택·확정으로 처음 이야기 진입·확정 해제를 확인한다.
    r = await api(page, 'POST', '/api/onboarding/checkpoints/ABOUT/build')
    assert.equal(r.status, 200)
    let cp = r.body.data.checkpoint
    r = await api(page, 'POST', '/api/onboarding/checkpoints/ABOUT/acceptance', { expectedVersion: cp.version, inputHash: cp.inputHash })
    assert.equal(r.status, 200)
    let direction = (await state()).choiceItems[0]
    r = await api(page, 'POST', '/api/onboarding/choice-items/DIRECTION/generations', { expectedVersion: direction.version }, { 'Idempotency-Key': 'live-verify-' + Date.now() })
    assert.equal(r.status, 202)
    const job = r.body.data.aiJobId
    await until(async () => (await api(page, 'GET', '/api/ai-jobs/' + job)).body.data.status === 'SUCCEEDED', 'mock generation', 20000)
    direction = (await state()).choiceItems[0]
    r = await api(page, 'PUT', '/api/onboarding/choice-items/DIRECTION/selection', { expectedVersion: direction.version, candidateId: direction.candidates[0].choiceCandidateId })
    assert.equal(r.status, 200)
    r = await api(page, 'POST', '/api/onboarding/choice-items/DIRECTION/approval', { expectedVersion: r.body.data.choiceItem.version })
    assert.deepEqual([r.status, r.body.data.choiceItem.approved], [200, true])

    // 이야기: 답 저장(확정 해제 응답), 도움 질문, 추가 설명, 정리
    let released = null
    page.on('response', async (response) => {
      if (response.request().method() === 'PATCH' && response.url().endsWith('/story-answers/ORIGIN') && !released) released = (await response.json()).data
    })
    await page.goto(BASE + '/questions/start?q=0')
    await page.getByRole('heading', { name: '칠보 공예 작업은 어떻게 시작하게 되셨나요?' }).waitFor()
    await page.getByLabel('시작한 이야기').fill('할머니 댁에서 본 칠보함')
    await page.getByText('서버에 저장했어요.').waitFor()
    await until(() => released, 'ORIGIN PATCH response')
    assert.deepEqual([released.directionItem?.itemKey, released.directionItem?.approved], ['DIRECTION', false], 'D-ST-01 released DIRECTION in the same response')
    assert.equal((await state()).choiceItems[0].approved, false)
    await page.getByRole('button', { name: '무엇부터 적을지 모르겠어요' }).click()
    await page.getByText(FOLLOWUP.ORIGIN).waitFor()
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByLabel('편하게 들려주세요').fill('첫 작품은 작은 브로치')
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await page.getByRole('heading', { name: '들려주신 이야기를 정리했어요.' }).waitFor()
    let origin = (await state()).storyAnswers[0]
    assert.deepEqual([origin.answerText, origin.detailText, origin.followupText, origin.summaryText, origin.summaryCurrent, origin.valid],
      ['할머니 댁에서 본 칠보함', '첫 작품은 작은 브로치', FOLLOWUP.ORIGIN, '할머니 댁에서 본 칠보함\n첫 작품은 작은 브로치', true, true])
    console.log('PASS live D-ST-01 answer + directionItem release, D-ST-03 followup, detail then D-ST-02 summary')

    // 건너뛰기: 답 보존·근거 제외, 다시 답하면 해제
    await page.goto(BASE + '/questions/start?q=1')
    await page.getByLabel('작가님이 지키고 싶은 생각').fill('순동만 씁니다')
    await page.getByText('서버에 저장했어요.').waitFor()
    await page.getByRole('button', { name: '이 질문은 나중에 답할게요' }).click()
    await page.waitForURL(BASE + '/questions/start?q=2')
    let principle = (await state()).storyAnswers[1]
    assert.deepEqual([principle.skipped, principle.answerText], [true, '순동만 씁니다'])
    await page.goto(BASE + '/questions/start?q=1')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByRole('heading', { name: '그 마음이 작품에 담겼던 순간이 있나요?' }).waitFor()
    principle = (await state()).storyAnswers[1]
    assert.equal(principle.skipped, false)

    // 월 목표 형식(서버 계약)과 나머지 질문 key
    for (const value of ['0', 'abc', '1000000']) {
      const goal = (await state()).storyAnswers[4]
      r = await api(page, 'PATCH', '/api/onboarding/story-answers/MONTHLY_GOAL', { expectedVersion: goal.version, answerText: value })
      assert.deepEqual([r.status, r.body.error.code], [422, 'VALIDATION_FAILED'], 'goal ' + value)
    }
    r = await api(page, 'PATCH', '/api/onboarding/story-answers/ORIGIN', { expectedVersion: '0', answerText: 'x' })
    assert.deepEqual([r.status, r.body.error.code], [409, 'VERSION_CONFLICT'])
    r = await api(page, 'POST', '/api/onboarding/story-answers/IMPRESSION/followup', { expectedVersion: (await state()).storyAnswers[3].version })
    assert.equal(r.status, 422, 'followup only for ORIGIN/PRINCIPLE/CUSTOMER')
    await page.goto(BASE + '/questions/start?q=2')
    await page.getByLabel('떠오르는 고객').fill('선물을 고르는 분들')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByRole('heading', { name: '기억에 남는 고객이 있다면 들려주세요.' }).waitFor()
    await page.goto(BASE + '/questions/start?q=3')
    await page.getByRole('button', { name: '정교하고 신뢰감 있는' }).click()
    await page.getByText('서버에 저장했어요.').waitFor()
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByRole('heading', { name: '좋아하는 브랜드나 분위기가 있나요?' }).waitFor()
    await page.goto(BASE + '/questions/start?q=4')
    const range = page.locator('#story-goal')
    await range.focus()
    for (let i = 0; i < 7; i++) await range.press('ArrowRight')
    await page.getByText('서버에 저장했어요.').waitFor()
    const answers = (await state()).storyAnswers
    assert.deepEqual(answers.map((a) => [a.questionKey, a.valid]), [['ORIGIN', true], ['PRINCIPLE', true], ['CUSTOMER', true], ['IMPRESSION', true], ['MONTHLY_GOAL', true]])
    assert.deepEqual(answers.map((a) => a.answerText).slice(2), ['선물을 고르는 분들', '정교하고 신뢰감 있는', '7'])
    console.log('PASS live skip keeps answer, unskip, MONTHLY_GOAL 422 formats, 409, followup scope, all five keys stored')

    // 재접속: 마지막 이야기 위치로 재개
    await until(async () => (await state()).progress.lastQuestionPath === '/questions/start?q=4', 'story position saved')
    await page.goto(BASE + '/')
    await page.waitForURL(BASE + '/questions/start?q=4')
    assert.ok(!writes.some((w) => /generations|selection|approval|checkpoints|products|work-projects/.test(w)), 'app sent no ③/④ writes')
    assert.deepEqual(errors, [])
    console.log('PASS live resume at last story position; app issued only profile/story/progress writes')
  } finally {
    await browser.close()
  }
}
main().catch((error) => { console.error(error); process.exitCode = 1 })
