// ② 프로필·이야기·진행 저장 — 모의 HTTP 검증(실제 서버 아님). 브라우저의 /api 요청을 fake.cjs가 API 계약대로 처리한다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs
const assert = require('node:assert/strict')
const { BASE, launch, open, seed, storageSnapshot, pathOf } = require('../management-layout/lib.cjs')
const { createFake, FOLLOWUP } = require('./fake.cjs')

const DRAFT = 'ax-coaching-platform:server-draft:v1:'
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 6000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(40)
  }
  assert.fail('timeout: ' + message)
}
const gate = () => { let release; const wait = new Promise((resolve) => { release = resolve }); return { wait, release } }

async function main() {
  const browser = await launch()
  const touches = []
  const fake = createFake()
  const context = (await open(browser)).context
  await context.exposeFunction('recordStorageAccess', (name) => touches.push(name))
  const prepare = await context.newPage()
  await seed(prepare, { photo: true, drafts: [{ title: '시연 초안' }] })
  const before = await storageSnapshot(prepare)
  await prepare.close()
  // 기존 시연 저장소(문답 v2·사진·제작 IndexedDB)에 대한 읽기·쓰기를 기록한다. 서버 임시 보관(server-draft)은 제외.
  await context.addInitScript(() => {
    for (const [proto, names] of [[Storage.prototype, ['getItem', 'setItem', 'clear', 'removeItem']], [IDBFactory.prototype, ['open', 'deleteDatabase']]]) {
      for (const name of names) {
        const original = proto[name]
        proto[name] = function (...args) {
          if (name === 'open' || name === 'deleteDatabase' || name === 'clear' || String(args[0]).startsWith('ax-coaching-platform:depth')) window.recordStorageAccess(name + ':' + args[0])
          return original.apply(this, args)
        }
      }
    }
  })
  await context.route(BASE + '/api/**', fake.route)
  const errors = []
  async function tab() {
    const page = await context.newPage()
    page.setDefaultTimeout(8000)
    page.on('pageerror', (e) => errors.push(e.message))
    page.on('dialog', (dialog) => dialog.accept())
    return page
  }
  const count = (name) => fake.calls(name).length
  const heading = (page, name) => page.getByRole('heading', { name, exact: true }).first().waitFor()
  const PROFILE = 'PATCH /api/creator-profile'
  const PROGRESS = 'PUT /api/onboarding/progress'
  const ONBOARDING = 'GET /api/onboarding'

  try {
    // ---------- 프로필: 신규 입력·디바운스·이동 전 저장·서버 판정 재조회 ----------
    const page = await tab()
    await page.goto(BASE + '/questions/about')
    await heading(page, '어떤 이름으로, 어떤 작업을 하고 계신가요?')
    assert.equal(pathOf(page), '/questions/about?step=0')
    assert.equal(count(PROGRESS), 0, 'redirected entry position is not written')
    await page.locator('input[name="artistName"]').pressSequentially('검증 작가', { delay: 40 })
    await page.locator('input[name="workField"]').pressSequentially('금속 공예', { delay: 40 })
    await until(() => count(PROFILE) === 1, 'debounced PATCH')
    await sleep(1200)
    assert.equal(count(PROFILE), 1, 'continuous typing is one PATCH')
    assert.deepEqual(fake.calls(PROFILE)[0].body, { expectedVersion: '0', creatorName: '검증 작가', workField: '금속 공예' })
    assert.equal(count(ONBOARDING), 1, 'no D-ON-01 per key input')
    await page.getByText('서버에 저장했어요.').waitFor()
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await heading(page, '주로 어떤 작품을 만드시나요?')
    assert.equal(pathOf(page), '/questions/about?step=1')
    assert.equal(count(ONBOARDING), 2, 'status re-read before entering step 1')
    await until(() => count(PROGRESS) === 1, 'progress PUT')
    assert.deepEqual(fake.calls(PROGRESS)[0].body, { lastQuestionPath: '/questions/about?step=1', positions: { ABOUT: '?step=1' } })
    console.log('PASS profile new input, debounce, single PATCH, flush+D-ON-01 before move, progress PUT')

    // ---------- 저장 중 새 입력: 늦은 응답이 최신 입력을 덮지 않음, 다음 요청은 응답 version ----------
    const hold = gate()
    fake.hooks[PROFILE] = async ({ apply, route, entry }) => {
      delete fake.hooks[PROFILE]
      await hold.wait
      const result = apply()
      entry.status = result.status
      await route.fulfill({ status: result.status, json: result.json })
      return true
    }
    const works = page.getByLabel('만드는 작품')
    await works.pressSequentially('팔찌', { delay: 30 })
    await until(() => count(PROFILE) === 2, 'second PATCH in flight')
    await works.pressSequentially('와 반지', { delay: 30 })
    await sleep(1200)
    assert.equal(count(PROFILE), 2, 'same resource writes are serialized')
    hold.release()
    await until(() => count(PROFILE) === 3, 'queued PATCH after response')
    assert.deepEqual(fake.calls(PROFILE)[1].body, { expectedVersion: '1', representativeWorks: '팔찌' })
    assert.deepEqual(fake.calls(PROFILE)[2].body, { expectedVersion: '2', representativeWorks: '팔찌와 반지' })
    await page.getByText('서버에 저장했어요.').waitFor()
    assert.equal(await works.inputValue(), '팔찌와 반지')
    assert.equal(fake.state.profile.representativeWorks, '팔찌와 반지')
    console.log('PASS input during save kept, serialized queue, expectedVersion from previous response')

    // ---------- 선택 필드 비우기(null), 생략 필드 유지 ----------
    await works.fill('')
    await until(() => count(PROFILE) === 4, 'clear PATCH')
    assert.deepEqual(fake.calls(PROFILE)[3].body, { expectedVersion: '3', representativeWorks: null })
    await page.getByText('서버에 저장했어요.').waitFor()
    assert.equal(fake.state.profile.representativeWorks, null)
    assert.equal(fake.state.profile.creatorName, '검증 작가', 'omitted fields unchanged')
    // 공백만 입력 → null(되돌리기와 같으면 보내지 않음)
    await works.fill('   ')
    await sleep(1200)
    assert.equal(count(PROFILE), 4, 'blank equals stored null: no PATCH')
    console.log('PASS clear to null, omission keeps fields, blank==null not sent')

    // ---------- 범위 초과(프론트 상한) · 서버 422 ----------
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '공방이나 브랜드 이름이 있나요?')
    const shop = page.getByLabel('공방·브랜드 이름')
    await shop.fill('가'.repeat(151))
    await page.getByText('150자 이하로 입력해 주세요. (지금 151자)').first().waitFor()
    await sleep(1000)
    assert.equal(count(PROFILE), 4, 'over-limit value is not sent')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByText('입력을 저장하지 못해 이동하지 않았어요.', { exact: false }).waitFor()
    assert.equal(pathOf(page), '/questions/about?step=3', 'invalid input blocks moving')
    fake.hooks[PROFILE] = async ({ route }) => {
      delete fake.hooks[PROFILE]
      await route.fulfill({ status: 422, json: { error: { code: 'VALIDATION_FAILED', message: '입력값을 확인해 주세요.', fieldErrors: [{ field: 'workshopName', code: 'VALIDATION_FAILED', message: '서버 검증: 쓸 수 없는 이름이에요.' }], details: {} }, meta: { requestId: 'r422', replayed: false } } })
      return true
    }
    await shop.fill('검증 공방')
    await page.getByText('서버 검증: 쓸 수 없는 이름이에요.').waitFor()
    assert.equal(fake.state.profile.workshopName, null)
    assert.equal(await shop.inputValue(), '검증 공방', 'input kept after 422')
    await shop.fill('검증 공방!')
    await until(() => fake.state.profile.workshopName === '검증 공방!', 'save after correction')
    console.log('PASS client limit blocks send/move, server 422 field error, input kept, resave after edit')

    // ---------- no-op: 바꿨다가 되돌리면 보내지 않음 ----------
    const n = count(PROFILE)
    await shop.fill('다른 이름')
    await shop.fill('검증 공방!')
    await sleep(1200)
    assert.equal(count(PROFILE), n, 'reverted edit is a no-op')
    console.log('PASS reverted input is not sent (no-op)')

    // ---------- 네트워크 실패(미반영) → 재조회로 확인 → 재시도 ----------
    fake.hooks[PROFILE] = async ({ route }) => { delete fake.hooks[PROFILE]; await route.abort('failed'); return true }
    const gets = count('GET /api/creator-profile')
    await shop.fill('네트워크 공방')
    await page.getByText('저장하지 못했어요. 입력은 그대로 두었어요.', { exact: false }).waitFor()
    assert.equal(count('GET /api/creator-profile'), gets + 1, 'D-PF-01 re-read after unknown outcome')
    assert.equal(fake.state.profile.workshopName, '검증 공방!')
    await page.getByRole('button', { name: '다시 저장하기' }).click()
    await until(() => fake.state.profile.workshopName === '네트워크 공방', 'retry saves')
    console.log('PASS network failure: no auto resend, D-PF-01 check, manual retry')

    // ---------- 응답 유실(반영됨) → 재조회로 성공 확인, 중복 전송 없음 ----------
    fake.hooks[PROFILE] = async ({ route, apply }) => { delete fake.hooks[PROFILE]; apply(); await route.abort('failed'); return true }
    const sent = count(PROFILE)
    await shop.fill('유실 공방')
    await until(() => count('GET /api/creator-profile') === gets + 2, 'verification GET')
    await page.getByText('서버에 저장했어요.').waitFor()
    await sleep(1000)
    assert.equal(count(PROFILE), sent + 1, 'lost response is not resent')
    assert.equal(fake.state.profile.workshopName, '유실 공방')
    console.log('PASS lost response: confirmed by D-PF-01, treated as saved, no duplicate PATCH')

    // ---------- 저장 실패 시 이동 막기 · 새로고침 복구 · 탭 임시 보관 정리 ----------
    fake.hooks[PROFILE] = async ({ route }) => { await route.abort('failed'); return true }
    fake.hooks['GET /api/creator-profile'] = async ({ route }) => { await route.abort('failed'); return true }
    await shop.fill('복구 공방')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByText('저장 결과를 확인하지 못했어요.', { exact: false }).waitFor()
    await page.getByText('입력을 저장하지 못해 이동하지 않았어요.', { exact: false }).waitFor()
    assert.equal(pathOf(page), '/questions/about?step=3')
    const record = JSON.parse(await page.evaluate((key) => sessionStorage.getItem(key), DRAFT + 'creator-profile'))
    assert.deepEqual([record.baseVersion, record.fields], [fake.state.profile.version, { workshopName: '복구 공방' }])
    delete fake.hooks[PROFILE]
    delete fake.hooks['GET /api/creator-profile']
    await page.reload()
    await heading(page, '공방이나 브랜드 이름이 있나요?')
    assert.equal(await shop.inputValue(), '복구 공방')
    await page.getByText('아직 저장하지 않았어요. 이 탭에 보관한 입력을 다시 채웠어요.').waitFor()
    assert.equal(fake.state.profile.workshopName, '유실 공방', 'restored input is not auto-saved')
    await page.getByRole('button', { name: '지금 저장하기' }).click()
    await until(() => fake.state.profile.workshopName === '복구 공방', 'restored input saved')
    await until(async () => (await page.evaluate((key) => sessionStorage.getItem(key), DRAFT + 'creator-profile')) === null, 'draft record removed')
    console.log('PASS failure blocks move, reload restores same-base input, explicit save, record cleared')

    // ---------- 기준 version이 바뀐 보관 입력은 '이전 입력'으로만 ----------
    await page.evaluate(([key, version]) => sessionStorage.setItem(key, JSON.stringify({ v: 1, resource: 'creator-profile', baseVersion: String(BigInt(version) - 1n), fields: { workshopName: '옛 입력' }, previous: null })), [DRAFT + 'creator-profile', fake.state.profile.version])
    await page.reload()
    await heading(page, '공방이나 브랜드 이름이 있나요?')
    assert.equal(await shop.inputValue(), '복구 공방')
    await page.getByText('이전 입력: 옛 입력').waitFor()
    await page.getByRole('button', { name: '이전 입력 버리기' }).click()
    await until(async () => (await page.evaluate((key) => sessionStorage.getItem(key), DRAFT + 'creator-profile')) === null, 'previous discarded')
    // 읽을 수 없는 보관 기록은 지우기 전에는 덮어쓰지 않는다.
    await page.evaluate((key) => sessionStorage.setItem(key, '{broken'), DRAFT + 'creator-profile')
    await page.reload()
    await page.getByText('임시 보관한 이전 입력을 읽을 수 없어요.', { exact: false }).waitFor()
    await shop.fill('보관 불가 공방')
    await until(() => fake.state.profile.workshopName === '보관 불가 공방', 'server save still works')
    assert.equal(await page.evaluate((key) => sessionStorage.getItem(key), DRAFT + 'creator-profile'), '{broken')
    await page.getByRole('button', { name: '읽을 수 없는 보관 입력 지우기' }).click()
    assert.equal(await page.evaluate((key) => sessionStorage.getItem(key), DRAFT + 'creator-profile'), null)
    console.log('PASS stale-base record shown as previous input, unreadable record preserved until discarded')

    // ---------- 두 탭 동시 수정: 409 → 최신 저장본 재조회, 이전 입력 보존, 명시적 선택 ----------
    const other = await tab()
    await other.goto(BASE + '/questions/about?step=3')
    await heading(other, '공방이나 브랜드 이름이 있나요?')
    await other.getByLabel('공방·브랜드 이름').fill('B탭 공방')
    await until(() => fake.state.profile.workshopName === 'B탭 공방', 'tab B saved')
    const conflictCount = fake.log.filter((e) => e.status === 409).length
    await shop.fill('A탭 공방')
    await page.getByText('최신 저장본: B탭 공방').waitFor()
    await page.getByText('지금 입력: A탭 공방').waitFor()
    assert.equal(fake.log.filter((e) => e.status === 409).length, conflictCount + 1)
    assert.equal(fake.state.profile.workshopName, 'B탭 공방', '409 does not overwrite')
    await sleep(1000)
    assert.equal(fake.log.filter((e) => e.status === 409).length, conflictCount + 1, 'no automatic resend after 409')
    await page.getByRole('button', { name: '최신 저장본 불러오기' }).click()
    assert.equal(await shop.inputValue(), 'B탭 공방')
    await page.getByText('이전 입력: A탭 공방').waitFor()
    await page.getByRole('button', { name: '이전 입력으로 바꾸기' }).click()
    await until(() => fake.state.profile.workshopName === 'A탭 공방', 'previous input saved on latest version')
    await other.getByLabel('공방·브랜드 이름').fill('B탭 두번째')
    await other.getByText('최신 저장본: A탭 공방').waitFor()
    await other.getByRole('button', { name: '지금 입력으로 저장하기' }).click()
    await until(() => fake.state.profile.workshopName === 'B탭 두번째', 'keep mine saved')
    await other.close()
    console.log('PASS two tabs: 409, latest re-read, no overwrite, previous input, explicit keep/take')

    // ---------- 활동 기간·지역 코드 ----------
    // B탭이 마지막으로 저장했으므로 A탭은 새로 읽어 최신 version에서 이어간다(그대로 저장하면 409가 맞다).
    await page.reload()
    await heading(page, '공방이나 브랜드 이름이 있나요?')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '작업을 시작한 지 얼마나 되셨나요?')
    const range = page.locator('#about-career')
    await range.focus()
    for (let i = 0; i < 3; i++) await range.press('ArrowRight')
    await until(() => fake.state.profile.activityYears === 3, 'activityYears integer')
    await range.press('Home')
    await until(() => fake.state.profile.activityYears === null, 'activityYears 0 → null')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '주로 어디에서 작업하시나요?')
    await page.getByRole('button', { name: '경기도 선택' }).click()
    await page.getByRole('button', { name: '안성시', exact: true }).click()
    await until(() => fake.state.profile.regionCode === 'C' && fake.state.profile.region === '경기도 안성시', 'region + code')
    const last = fake.calls(PROFILE).at(-1).body
    assert.ok(!('activityYears' in last) && !('creatorName' in last), 'only changed fields sent')
    console.log('PASS activityYears 1~99/null, region + regionCode, changed fields only')

    // ---------- 진행 위치: 순서 역전 방지, 새로고침 복원, 초기 진입 쓰기 없음 ----------
    const slow = gate()
    fake.hooks[PROGRESS] = async ({ apply, route, entry }) => {
      delete fake.hooks[PROGRESS]
      await slow.wait
      const result = apply()
      entry.status = result.status
      await route.fulfill({ status: result.status, json: result.json })
      return true
    }
    const puts = count(PROGRESS)
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '작품을 더 볼 수 있는 곳이 있나요?')
    await page.getByRole('button', { name: '이전으로' }).click()
    await heading(page, '주로 어디에서 작업하시나요?')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '작품을 더 볼 수 있는 곳이 있나요?')
    await sleep(500)
    assert.equal(count(PROGRESS), puts + 1, 'later positions wait for the in-flight PUT')
    slow.release()
    await until(() => count(PROGRESS) === puts + 2, 'coalesced follow-up PUT')
    await sleep(500)
    assert.equal(fake.state.progress.lastQuestionPath, '/questions/about?step=6')
    assert.equal(fake.state.progress.positions.ABOUT, '?step=6')
    const putsBeforeReload = count(PROGRESS)
    await page.goto(BASE + '/')
    await heading(page, '작품을 더 볼 수 있는 곳이 있나요?')
    assert.equal(pathOf(page), '/questions/about?step=6')
    await sleep(500)
    assert.equal(count(PROGRESS), putsBeforeReload, 'resume does not write')
    assert.ok(fake.calls(PROGRESS).every((e) => e.body.lastQuestionPath === undefined || e.body.lastQuestionPath.startsWith('/questions/')), 'no management path')
    assert.ok(fake.calls(PROGRESS).every((e) => !('mode' in e.body) && !('managementPath' in e.body)))
    console.log('PASS progress ordering (no late overwrite), reload restore, no write on resume')

    // ---------- 브랜드 안내 확인(brandIntroSeen) ----------
    Object.assign(fake.state.checkpoints[0], { status: 'ACCEPTED' })
    const direction = fake.state.choiceItems[0]
    direction.candidates = [0, 1, 2].map((no) => ({ choiceCandidateId: String(500 + no), candidateNo: no, title: '방향 ' + no, summary: null, originalText: '검증 방향 문장 ' + no,
      editedText: null, reason: null, evidenceText: null, attributes: null, editedAt: null, createdAt: '2026-11-25T00:00:00.000000Z' }))
    Object.assign(direction, { selectedCandidateId: '500', text: '검증 방향 문장 0', approved: true, approvedAt: '2026-11-25T00:00:00.000000Z', generationNo: 1, version: '4' })
    fake.state.checkpoints[1].status = 'ACCEPTED'
    await page.goto(BASE + '/questions/brand')
    await heading(page, '브랜딩은 왜 필요할까요?')
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '브랜드 정리 시작하기' }).click()
    await page.waitForURL(BASE + '/questions/brand?item=0')
    // ③ 연결 뒤: 후보 없는 첫 항목은 자동 준비(D-CH-02)를 한 번 요청한다. 이 ② fake에는 후보 API가 없어 404 안내로 끝난다.
    await page.getByText('새 후보를 요청하지 못했어요.', { exact: false }).waitFor()
    assert.deepEqual(fake.log.filter((e) => /generations/.test(e.pathname)).map((e) => [e.pathname.split('/')[4], e.status]), [['BRAND_MISSION', 404]])
    assert.equal(fake.state.progress.brandIntroSeen, true)
    assert.ok(fake.calls(PROGRESS).some((e) => e.body.brandIntroSeen === true))
    console.log('PASS brand intro seen saved via D-ON-02 before moving')

    // ---------- 이야기: 질문 key 대응, 답·도움 질문·추가 설명·정리, 확정 해제 ----------
    await page.goto(BASE + '/questions/start?q=0')
    await heading(page, '금속 공예 작업은 어떻게 시작하게 되셨나요?')
    await page.getByLabel('시작한 이야기').pressSequentially('처음 배운 날의 기억', { delay: 20 })
    await until(() => count('PATCH /api/onboarding/story-answers/ORIGIN') === 1, 'ORIGIN PATCH')
    const released = fake.log.find((e) => e.pathname.endsWith('/ORIGIN') && e.method === 'PATCH')
    assert.equal(fake.state.choiceItems[0].approved, false, 'server released DIRECTION')
    assert.equal(released.status, 200)
    await page.getByText('서버에 저장했어요.').waitFor()
    await page.getByRole('button', { name: '무엇부터 적을지 모르겠어요' }).click()
    await page.getByText(FOLLOWUP.ORIGIN).waitFor()
    const originPosts = fake.log.filter((e) => e.pathname.startsWith('/api/onboarding/story-answers/ORIGIN'))
    assert.deepEqual(originPosts.map((e) => e.method + (e.pathname.endsWith('followup') ? ' followup' : '')), ['PATCH', 'POST followup'])
    assert.equal(originPosts[1].body.expectedVersion, '1')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '처음 만들었던 작품 이야기도 들려주실래요?')
    await page.getByLabel('편하게 들려주세요').fill('첫 작품은 작은 브로치')
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await heading(page, '들려주신 이야기를 정리했어요.')
    const seq = fake.log.filter((e) => e.pathname.startsWith('/api/onboarding/story-answers/ORIGIN')).slice(2)
    assert.deepEqual(seq.map((e) => e.method + ' ' + e.pathname.split('/').pop()), ['PATCH ORIGIN', 'POST summary'], 'detail saved before summary')
    assert.equal(seq[1].body.expectedVersion, '3')
    await page.getByText('처음 배운 날의 기억\n첫 작품은 작은 브로치').waitFor()
    await page.getByText('다음 브랜드 방향에 이 이야기를 활용할게요.').waitFor()
    console.log('PASS ORIGIN answer, DIRECTION release, followup after save, detail then summary with fresh version')

    // 확정 해제가 화면 자료에 반영되고, 다른 단계로 옮기면 서버 판정을 다시 읽는다.
    const ons = count(ONBOARDING)
    await page.evaluate(() => { history.pushState(null, '', '/questions/checkpoint/start'); dispatchEvent(new PopStateEvent('popstate')) })
    await page.getByText('처음 나눈 이야기의 방향을 먼저 골라주세요.').waitFor()
    assert.ok(count(ONBOARDING) > ons, 'stage change after a write re-reads D-ON-01')
    assert.match(pathOf(page), /^\/questions\/start/)

    await page.goto(BASE + '/questions/start?q=1')
    await heading(page, "작품을 만들 때 '이것만은 지키고 싶다'는 마음이 있나요?")
    await page.getByLabel('작가님이 지키고 싶은 생각').fill('좋은 재료만 씁니다')
    await until(() => fake.state.storyAnswers[1].answerText === '좋은 재료만 씁니다', 'PRINCIPLE saved')
    await page.getByRole('button', { name: '이 질문은 나중에 답할게요' }).click()
    await heading(page, '작품을 찾아주시는 분들은 어떤 분들인가요?')
    assert.deepEqual([fake.state.storyAnswers[1].skipped, fake.state.storyAnswers[1].answerText], [true, '좋은 재료만 씁니다'], 'skip keeps draft answer')
    await page.goto(BASE + '/questions/start?q=1')
    await page.getByText('이 질문은 나중에 답하기로 남겨뒀어요.', { exact: false }).waitFor()
    assert.equal(await page.getByLabel('작가님이 지키고 싶은 생각').inputValue(), '좋은 재료만 씁니다')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '그 마음이 작품에 담겼던 순간이 있나요?')
    assert.equal(fake.state.storyAnswers[1].skipped, false, 'answering again un-skips')
    await page.goto(BASE + '/questions/start?q=2')
    await page.getByLabel('떠오르는 고객').fill('선물을 고르는 분들')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '기억에 남는 고객이 있다면 들려주세요.')
    await page.goto(BASE + '/questions/start?q=3')
    await page.getByRole('button', { name: '차분하고 정돈된' }).click()
    await until(() => fake.state.storyAnswers[3].answerText === '차분하고 정돈된', 'IMPRESSION saved')
    // 후보가 없는 상태에서 마지막 질문의 '브랜드 방향 보기'는 ③ 연결 뒤 D-CH-02를 요청한다(이 ② fake에는 후보 API가 없어 404 안내).
    // 후보 생성·작업 조회의 상세 동작은 server-choices/verify.cjs에서 확인한다.
    Object.assign(fake.state.choiceItems[0], { candidates: [], selectedCandidateId: null, text: '', generationNo: null })
    await page.goto(BASE + '/questions/start?q=4')
    await page.getByRole('button', { name: '다음으로' }).click()
    await page.getByText('슬라이더에서 이번 달 목표 수량을 골라주세요.').waitFor()
    const goal = page.locator('#story-goal')
    await goal.focus()
    for (let i = 0; i < 12; i++) await goal.press('ArrowRight')
    await until(() => fake.state.storyAnswers[4].answerText === '12', 'MONTHLY_GOAL saved')
    await page.getByRole('button', { name: '다음으로' }).click()
    await heading(page, '그 목표를 생각하신 이유가 있나요?')
    await page.getByRole('button', { name: '내용 정리하기' }).click()
    await page.getByText('12점').waitFor()
    // 저장 기능(②)과 후보 API(③)를 나눠 본다: 이 버튼은 먼저 이야기 입력을 저장하고, 그 뒤 후보 생성만 404로 거절된다.
    const storyBefore = JSON.stringify(fake.state.storyAnswers.map((a) => [a.answerText, a.detailText, a.skipped, a.version]))
    const mark = fake.log.length
    await page.getByRole('button', { name: '브랜드 방향 보기' }).click()
    await page.getByText('새 후보를 요청하지 못했어요.', { exact: false }).waitFor()
    await sleep(1000)
    const window = fake.log.slice(mark)
    assert.deepEqual(window.filter((e) => /generations/.test(e.pathname)).map((e) => [e.pathname.split('/')[4], e.status]), [['DIRECTION', 404]], 'one D-CH-02, rejected by the ② fake')
    assert.deepEqual(window.filter((e) => !/generations/.test(e.pathname) && !(e.status >= 200 && e.status < 300)).map((e) => [e.method, e.pathname, e.status]), [], 'no other failed or unanswered request')
    assert.ok(!window.some((e) => e.method === 'PATCH'), 'no re-sent story save')
    assert.equal(JSON.stringify(fake.state.storyAnswers.map((a) => [a.answerText, a.detailText, a.skipped, a.version])), storyBefore, 'saved answers unchanged')
    assert.equal(pathOf(page), '/questions/start?q=4&pane=summary', 'stays on the summary (no broken navigation)')
    assert.equal(await page.locator('dialog[open]').count(), 0, 'rejected request opens no job dialog')
    assert.ok(!await page.getByText(/저장하지 못했어요|저장 결과를 확인하지 못했어요/).count(), 'no save failure shown')
    const keys = [...new Set(fake.log.filter((e) => e.method === 'PATCH' && e.pathname.includes('story-answers')).map((e) => e.pathname.split('/').pop()))]
    assert.deepEqual(keys, ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL'])
    assert.ok(fake.log.filter((e) => e.pathname.endsWith('MONTHLY_GOAL') && e.method === 'PATCH').every((e) => e.body.answerText === undefined || /^[1-9][0-9]{0,5}$/.test(e.body.answerText)))
    // 브랜드 첫 항목 진입의 자동 준비 1회와 이 버튼의 1회뿐이다(중복 요청 없음).
    assert.deepEqual(fake.log.filter((e) => /generations/.test(e.pathname)).map((e) => e.pathname.split('/')[4]), ['BRAND_MISSION', 'DIRECTION'])
    assert.ok(!fake.log.some((e) => /selection|approval|checkpoints|products|work-projects|ai-jobs/.test(e.pathname)), 'no other candidate/later APIs')
    console.log('PASS all five question keys, skip/unskip with preserved answer, mood, goal limits, direction button requests D-CH-02 once')

    // 이야기 409: 다른 탭이 같은 답을 먼저 저장
    const tabB = await tab()
    await tabB.goto(BASE + '/questions/start?q=2')
    await tabB.getByLabel('떠오르는 고객').fill('B탭 고객 이야기')
    await until(() => fake.state.storyAnswers[2].answerText === 'B탭 고객 이야기', 'tab B story saved')
    await page.goto(BASE + '/questions/start?q=2')
    await heading(page, '작품을 찾아주시는 분들은 어떤 분들인가요?')
    assert.equal(await page.getByLabel('떠오르는 고객').inputValue(), 'B탭 고객 이야기')
    await tabB.close()
    fake.state.storyAnswers[2].answerText = 'C탭 고객 이야기'
    fake.state.storyAnswers[2].version = String(BigInt(fake.state.storyAnswers[2].version) + 1n)
    await page.getByLabel('떠오르는 고객').fill('A탭 고객 이야기')
    await page.getByText('최신 저장본: C탭 고객 이야기').waitFor()
    assert.equal(fake.state.storyAnswers[2].answerText, 'C탭 고객 이야기')
    await page.getByRole('button', { name: '최신 저장본 불러오기' }).click()
    assert.equal(await page.getByLabel('떠오르는 고객').inputValue(), 'C탭 고객 이야기')
    console.log('PASS story 409 re-reads D-ON-01, keeps previous input')

    // 직접 확인: 쓰기 응답의 directionItem을 store가 반영(로컬 계산으로 확정을 만들지 않음)
    Object.assign(fake.state.choiceItems[0], { approved: true, approvedAt: '2026-11-25T00:00:00.000000Z', version: String(BigInt(fake.state.choiceItems[0].version) + 1n) })
    const reflected = await page.evaluate(async () => {
      const { createOnboardingStore } = await import('/src/app/onboardingState.js')
      const store = createOnboardingStore()
      await store.load()
      const before = store.getSnapshot().data.stages.start.direction.approved
      const draft = store.storyDraft('IMPRESSION')
      draft.edit({ answerText: '따뜻하고 친근한' })
      const ok = await draft.flush()
      return [before, ok, store.getSnapshot().data.stages.start.direction.approved, store.getSnapshot().stale, draft.getSnapshot().phase]
    })
    assert.deepEqual(reflected, [true, true, false, true, 'idle'])
    console.log('PASS store applies write responses and marks server status stale')

    // ---------- 기존 브라우저 자료 무변경 ----------
    assert.deepEqual(errors, [])
    assert.deepEqual(touches, [], 'no access to browser demo stores')
    const check = await context.newPage()
    await check.goto(BASE + '/depth-symbol.svg')
    assert.deepEqual(await storageSnapshot(check), before)
    console.log('PASS browser demo data unchanged and never accessed')
  } finally {
    await browser.close()
  }
}
main().catch((error) => { console.error(error); process.exitCode = 1 })
