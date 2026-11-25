// 최종 검증 — 쓰기 요청 무한 대기(모의 HTTP, 실제 서버 아님). fake 훅이 요청을 받고 응답을 영원히 보내지 않는다.
// 'applied'는 서버가 처리(커밋)했지만 응답만 오지 않는 경우, 'not-applied'는 처리 전 멈춘 경우, 'late'는 브라우저가 기다리기를 멈춘 뒤 서버가 늦게 반영한 경우다.
// 실제 시간을 기다리지 않도록 Playwright 가상 시계(clock.install → fastForward)로 쓰기 시간 제한을 넘긴다. 그 밖의 타이머는 실제 시간대로 흐른다.
// 실행(Vite 실행 중): PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs [시나리오 이름…]
const assert = require('node:assert/strict')
const { BASE, launch } = require('../management-layout/lib.cjs')
const { createCheckpointFake } = require('../server-checkpoints/fake.cjs')
const { createChoiceFake } = require('../server-choices/fake.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 9000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(40)
  }
  assert.fail('timeout: ' + message)
}
const PROFILE = 'PATCH /api/creator-profile'
const STORY = (key) => 'PATCH /api/onboarding/story-answers/' + key
const CP = (stage, kind) => 'POST /api/onboarding/checkpoints/' + stage + '/' + kind
const APPROVE = (key) => 'POST /api/onboarding/choice-items/' + key + '/approval'
const GEN = (key) => 'POST /api/onboarding/choice-items/' + key + '/generations'
// 쓰기 시간 제한(client.js writeTimeoutMs 60초, multipart 120초)보다 넉넉히 넘긴다.
const PAST_WRITE_LIMIT = 61000
const PAST_UPLOAD_LIMIT = 121000
const never = () => new Promise(() => {})
// 응답을 보내지 않는다. apply가 있으면 서버 상태에는 먼저 반영한다(응답만 사라진 경우).
const hung = (apply) => async ({ entry }) => { if (apply) { const result = apply(); entry.status = result.status } entry.hung = true; await never(); return true }

function aboutReady() {
  const fake = createCheckpointFake()
  Object.assign(fake.state.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '검증 공방', version: '1' })
  return fake
}
function startReady() {
  const fake = aboutReady()
  const built = fake.build('ABOUT').json.data.checkpoint
  assert.equal(fake.accept('ABOUT', { expectedVersion: built.version, inputHash: built.inputHash }).status, 200)
  fake.state.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))
  fake.fx.applyBundle('DIRECTION')
  const d = fake.item('DIRECTION')
  d.selectedCandidateId = d.candidates[0].choiceCandidateId
  fake.fx.touch('DIRECTION')
  fake.derive()
  return fake
}
function storiesReady() {
  const fake = createChoiceFake()
  const S = fake.state
  Object.assign(S.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '검증 공방', version: '1' })
  S.checkpoints[0].status = 'ACCEPTED'
  S.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))
  return fake
}

async function session(browser, fake) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 860 } })
  await context.clock.install()
  await context.route(BASE + '/api/**', (route) => new URL(route.request().url()).pathname.startsWith('/api/hang') ? never() : fake.route(route))
  const page = await context.newPage()
  page.setDefaultTimeout(9000)
  const errors = []
  const dialogs = []
  page.on('pageerror', (e) => errors.push(e.message))
  // 저장하지 않은 입력이 있을 때의 새로고침 확인(beforeunload)은 수락한다(사용자가 새로고침을 고른 경우).
  page.on('dialog', (d) => { dialogs.push(d.type()); return d.type() === 'beforeunload' ? d.accept() : d.dismiss() })
  return { context, page, errors, dialogs }
}
const here = (page) => { const u = new URL(page.url()); return u.pathname + u.search }
const status = (page) => page.locator('p[role="status"][aria-live="polite"]').first()
const draftKey = 'ax-coaching-platform:server-draft:v1:creator-profile'
// 시간 제한 전에는 정말로 멈춰 있는지 확인한다(실제 시간 1초 + 가상 시계로 제한 1초 전까지).
async function stillHung(page, before, limit = PAST_WRITE_LIMIT) {
  await sleep(1000)
  await page.clock.fastForward(limit - 3000)
  await sleep(300)
  assert.equal(here(page), before, 'no navigation while the write is unanswered')
}

async function typeProfile(page) {
  await page.goto(BASE + '/questions/about')
  await page.getByRole('heading', { name: '어떤 이름으로, 어떤 작업을 하고 계신가요?' }).waitFor()
  await page.locator('input[name="artistName"]').fill('대기 작가')
  await page.locator('input[name="workField"]').fill('대기 공예')
}

const scenarios = {
  // 요청 계층: 모든 쓰기 메서드와 multipart에 시간 제한이 있고, 끊긴 쓰기는 '반영 여부 불명(network, timedOut)'이다. 조회 제한은 그대로다.
  async transport({ page }) {
    await page.goto(BASE + '/depth-symbol.svg')
    await page.evaluate(async () => {
      const C = await import('/src/services/api/client.js')
      window.hang = {}
      const track = (name, promise) => {
        window.hang[name] = { state: 'pending' }
        promise.then(() => { window.hang[name] = { state: 'resolved' } },
          (e) => { window.hang[name] = { state: 'rejected', kind: e.kind, timedOut: e.timedOut === true, unknown: C.outcomeUnknown(e), message: e.message } })
      }
      const form = new FormData()
      form.append('file', new Blob(['x'], { type: 'image/png' }), 'x.png')
      track('get', C.getJson('/api/hang-get'))
      track('patch', C.sendJson('PATCH', '/api/hang-patch', { expectedVersion: '0' }))
      track('put', C.sendJson('PUT', '/api/hang-put', { expectedVersion: '0' }))
      track('post', C.sendJson('POST', '/api/hang-post', { expectedVersion: '0' }, { headers: { 'Idempotency-Key': 'hang-key-0000000001' } }))
      track('postEmpty', C.sendJson('POST', '/api/hang-build'))
      track('multipart', C.sendJson('POST', '/api/hang-upload', form, { accepted: [200, 201] }))
    })
    const states = () => page.evaluate(() => JSON.parse(JSON.stringify(window.hang)))
    await sleep(500)
    assert.ok(Object.values(await states()).every((s) => s.state === 'pending'))
    await page.clock.fastForward(16000)
    await until(async () => (await states()).get.state === 'rejected', 'GET read timeout')
    let s = await states()
    assert.equal(s.get.kind, 'network')
    assert.equal(s.get.timedOut, true)
    for (const name of ['patch', 'put', 'post', 'postEmpty', 'multipart']) assert.equal(s[name].state, 'pending', name + ' still waits before the write limit')
    await page.clock.fastForward(PAST_WRITE_LIMIT - 16000)
    await until(async () => { const now = await states(); return ['patch', 'put', 'post', 'postEmpty'].every((n) => now[n].state === 'rejected') }, 'JSON writes time out')
    s = await states()
    for (const name of ['patch', 'put', 'post', 'postEmpty']) {
      assert.equal(s[name].state, 'rejected', name)
      assert.equal(s[name].kind, 'network', name + ' is outcome-unknown, not a server answer')
      assert.equal(s[name].timedOut, true, name)
      assert.equal(s[name].unknown, true, name)
      assert.match(s[name].message, /저장됐는지|반영/, name + ' message does not claim failure')
    }
    assert.equal(s.multipart.state, 'pending', 'upload has a longer limit')
    await page.clock.fastForward(PAST_UPLOAD_LIMIT - PAST_WRITE_LIMIT)
    await until(async () => (await states()).multipart.state === 'rejected', 'upload times out')
    s = await states()
    assert.equal(s.multipart.kind, 'network')
    assert.equal(s.multipart.timedOut, true)
  },

  // 프로필 PATCH가 처리 전 멈춤: 저장 큐가 영원히 막히지 않고, 입력은 보존되며, 사용자가 다시 저장할 수 있다.
  async 'profile-not-applied'({ page, fake }) {
    fake.hooks[PROFILE] = hung(null)
    await typeProfile(page)
    await until(() => fake.calls(PROFILE).length === 1, 'debounced PATCH sent')
    await status(page).getByText('저장 중…').waitFor()
    await stillHung(page, '/questions/about?step=0')
    await status(page).getByText('저장 중…').waitFor()
    await page.clock.fastForward(4000)
    const alert = page.getByRole('alert').filter({ hasText: '다시 저장하기' })
    await alert.waitFor()
    assert.match(await alert.innerText(), /저장됐는지 아직 확인하지 못했어요/)
    assert.doesNotMatch(await alert.innerText(), /저장하지 못했어요/, 'timeout is not reported as a confirmed failure')
    assert.equal(await page.locator('input[name="artistName"]').inputValue(), '대기 작가')
    assert.equal(await page.locator('input[name="workField"]').inputValue(), '대기 공예')
    const kept = JSON.parse(await page.evaluate((k) => sessionStorage.getItem(k), draftKey))
    assert.deepEqual(kept.fields, { creatorName: '대기 작가', workField: '대기 공예' }, 'unsaved input kept in this tab')
    assert.equal(fake.state.profile.version, '0')
    assert.equal(fake.calls(PROFILE).length, 1, 'no automatic resend after the timeout')
    delete fake.hooks[PROFILE]
    await alert.getByRole('button', { name: '다시 저장하기' }).click()
    await status(page).getByText('서버에 저장했어요.').waitFor()
    assert.equal(fake.calls(PROFILE).length, 2)
    assert.equal(fake.calls(PROFILE)[1].body.expectedVersion, '0')
    assert.equal(fake.state.profile.version, '1')
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await page.waitForURL(/step=1/)
  },

  // 서버는 저장했지만 응답이 오지 않음: 다음 단계로 가려던 행동이 시간 제한 뒤 재조회로 확인되어 이어지고, 다시 보내지 않는다.
  async 'profile-applied'({ page, fake }) {
    await typeProfile(page)
    // 훅 안에서 실제 처리(apply)를 먼저 한다.
    fake.hooks[PROFILE] = async (ctx) => hung(ctx.apply)(ctx)
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await until(() => fake.calls(PROFILE).length === 1, 'PATCH sent on move')
    await stillHung(page, '/questions/about?step=0')
    await page.clock.fastForward(4000)
    await page.waitForURL(/step=1/)
    assert.equal(fake.calls(PROFILE).length, 1, 'confirmed by re-read, not resent')
    assert.equal(fake.state.profile.version, '1')
    assert.equal(await page.evaluate((k) => sessionStorage.getItem(k), draftKey), null, 'saved input is no longer kept as unsaved')
  },

  // 브라우저가 기다리기를 멈춘 뒤 서버가 늦게 반영: 다시 저장은 같은 version으로 보내져 409가 되고, 값이 같으면 덮어쓰지 않고 정리된다.
  async 'profile-late-commit'({ page, fake }) {
    let late
    fake.hooks[PROFILE] = async (ctx) => { late = ctx.apply; return hung(null)(ctx) }
    await typeProfile(page)
    await until(() => fake.calls(PROFILE).length === 1, 'PATCH sent')
    await sleep(500)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    const alert = page.getByRole('alert').filter({ hasText: '다시 저장하기' })
    await alert.waitFor()
    assert.equal(fake.state.profile.version, '0')
    late()
    assert.equal(fake.state.profile.version, '1')
    delete fake.hooks[PROFILE]
    await alert.getByRole('button', { name: '다시 저장하기' }).click()
    await until(() => fake.calls(PROFILE).length === 2, 'retry sent')
    await until(async () => await page.getByRole('alert').count() === 0, 'reconciled without a conflict screen')
    assert.equal(fake.calls(PROFILE).at(-1).body.expectedVersion, '0', 'retry keeps the version the user edited from')
    assert.equal(fake.state.profile.version, '1', 'no second change')
    await sleep(1200)
    assert.equal(fake.calls(PROFILE).length, 2)
    await page.getByRole('button', { name: '작품 이야기로' }).click()
    await page.waitForURL(/step=1/)
  },

  // 새로고침: 대기 중인 요청은 브라우저가 끊고, 저장하지 않은 입력은 이 탭에서 다시 채워진다.
  async 'profile-reload-during-hang'({ page, fake }) {
    fake.hooks[PROFILE] = hung(null)
    await typeProfile(page)
    await until(() => fake.calls(PROFILE).length === 1, 'PATCH sent')
    delete fake.hooks[PROFILE]
    await page.reload()
    await page.getByText('아직 저장하지 않았어요. 이 탭에 보관한 입력을 다시 채웠어요.').waitFor()
    assert.equal(await page.locator('input[name="artistName"]').inputValue(), '대기 작가')
    assert.equal(fake.state.profile.version, '0')
    await page.getByRole('button', { name: '지금 저장하기' }).click()
    await status(page).getByText('서버에 저장했어요.').waitFor()
    assert.equal(fake.state.profile.version, '1')
  },

  // 이야기 답 PATCH(서버 반영, 응답 없음): 이동이 시간 제한 뒤 재조회로 이어진다.
  async 'story-applied'({ page, fake }) {
    fake.state.storyAnswers.forEach((a) => Object.assign(a, { answerText: null, summaryText: null }))
    await page.goto(BASE + '/questions/start?q=0')
    const box = page.getByRole('textbox').first()
    await box.waitFor()
    fake.hooks[STORY('ORIGIN')] = async (ctx) => hung(ctx.apply)(ctx)
    await box.fill('응답이 오지 않는 이야기 답변')
    await until(() => fake.calls(STORY('ORIGIN')).length === 1, 'story PATCH sent')
    await status(page).getByText('저장 중…').waitFor()
    await sleep(800)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    await status(page).getByText('서버에 저장했어요.').waitFor()
    assert.equal(fake.calls(STORY('ORIGIN')).length, 1)
    assert.equal(fake.state.storyAnswers[0].answerText, '응답이 오지 않는 이야기 답변')
  },

  // 첫 방향 확정(서버 반영, 응답 없음): 확정을 다시 보내지 않고 재조회로 확인해 이동한다.
  async 'approval-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    fake.hooks[APPROVE('DIRECTION')] = async (ctx) => hung(() => fake.approve('DIRECTION', ctx.body))(ctx)
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await until(() => fake.calls(APPROVE('DIRECTION')).length === 1, 'approval sent')
    await stillHung(page, '/questions/start?view=review')
    await page.clock.fastForward(4000)
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 1, 'approval not resent')
    assert.equal(fake.item('DIRECTION').approved, true)
  },

  // 첫 방향 확정(처리 전 멈춤): 이동하지 않고 문장은 그대로, 다시 누르면 보낸다.
  async 'approval-not-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    fake.hooks[APPROVE('DIRECTION')] = hung(null)
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await until(() => fake.calls(APPROVE('DIRECTION')).length === 1, 'approval sent')
    await sleep(500)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    await page.getByText(/확정하지 못했어요. 문장은 그대로예요/).waitFor()
    assert.equal(here(page), '/questions/start?view=review')
    assert.equal(fake.item('DIRECTION').approved, false)
    delete fake.hooks[APPROVE('DIRECTION')]
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 2)
  },

  // 단계 정리 확인(서버 반영, 응답 없음): 재조회로 확인해 이동, 다시 보내지 않음.
  async 'checkpoint-accept-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: '처음 이야기로' }).waitFor()
    fake.hooks[CP('ABOUT', 'acceptance')] = async (ctx) => hung(() => fake.handleMine('POST', '/api/onboarding/checkpoints/ABOUT/acceptance', ctx.body))(ctx)
    await page.getByRole('button', { name: '처음 이야기로' }).click()
    await until(() => fake.calls(CP('ABOUT', 'acceptance')).length === 1, 'accept sent')
    await stillHung(page, '/questions/checkpoint/about')
    await page.clock.fastForward(4000)
    await page.waitForURL(/\/questions\/start/)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1)
    assert.equal(fake.stageRow('ABOUT').status, 'ACCEPTED')
  },

  // 단계 정리 만들기(처리 전 멈춤): '만들고 있어요'가 영원히 남지 않고, 다시 만들 수 있다.
  async 'checkpoint-build-not-applied'({ page, fake }) {
    fake.hooks[CP('ABOUT', 'build')] = hung(null)
    await page.goto(BASE + '/questions/checkpoint/about')
    await until(() => fake.calls(CP('ABOUT', 'build')).length === 1, 'build sent')
    await page.getByText('답변을 확인하고 정리를 만들고 있어요.').waitFor()
    await sleep(500)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    await page.getByText(/정리를 만들었는지 확인하지 못했어요/).waitFor()
    delete fake.hooks[CP('ABOUT', 'build')]
    await page.getByRole('button', { name: '정리 다시 만들기' }).click()
    await page.getByRole('button', { name: '처음 이야기로' }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 2)
  },

  // 후보 생성 접수(서버 반영, 응답 없음): '보내는 중'이 영원히 남지 않고, 같은 키·같은 본문 재전송으로 작업이 하나만 남는다.
  async 'generation-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/start?q=4&pane=summary')
    await page.getByRole('heading', { name: '들려주신 이야기를 정리했어요.' }).waitFor()
    fake.hooks[GEN('DIRECTION')] = async (ctx) => hung(ctx.apply)(ctx)
    await page.getByRole('button', { name: '브랜드 방향 보기' }).click()
    await until(() => fake.calls(GEN('DIRECTION')).length === 1, 'generation sent')
    assert.equal(fake.fx.jobs.size, 1, 'server accepted one job')
    await sleep(800)
    await page.clock.fastForward(PAST_WRITE_LIMIT)
    await page.getByRole('heading', { name: '요청을 접수하지 못했거나 확인하지 못했어요.' }).waitFor()
    delete fake.hooks[GEN('DIRECTION')]
    await page.getByRole('button', { name: '같은 요청 다시 보내기' }).click()
    await until(() => fake.calls(GEN('DIRECTION')).at(-1).status === 202, 'replayed 202')
    const [first, resend] = fake.calls(GEN('DIRECTION'))
    assert.equal(resend.key, first.key, 'same Idempotency-Key')
    assert.deepEqual(resend.body, first.body, 'same body')
    assert.equal(fake.fx.jobs.size, 1, 'one job only')
    await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
  },
}

async function main() {
  const only = process.argv.slice(2)
  const names = only.length ? only : Object.keys(scenarios)
  const browser = await launch()
  const failures = []
  let passed = 0
  for (const name of names) {
    const make = { transport: aboutReady, 'profile-not-applied': createCheckpointFake, 'profile-applied': createCheckpointFake, 'profile-late-commit': createCheckpointFake,
      'profile-reload-during-hang': createCheckpointFake, 'story-applied': storiesReady, 'approval-applied': startReady, 'approval-not-applied': startReady,
      'checkpoint-accept-applied': aboutReady, 'checkpoint-build-not-applied': aboutReady, 'generation-applied': storiesReady }[name]
    const fake = make()
    const s = await session(browser, fake)
    try {
      await scenarios[name]({ ...s, fake })
      assert.deepEqual(s.errors, [], 'page errors')
      passed++
      console.log('PASS ' + name)
    } catch (error) {
      failures.push(name)
      console.log('FAIL ' + name + '\n     ' + String(error.message).split('\n').slice(0, 6).join('\n     ') + '\n     url=' + here(s.page) +
        ' log=' + JSON.stringify(fake.log.filter((e) => e.method !== 'GET').map((e) => e.method + ' ' + e.pathname.replace('/api/', '') + ' ' + (e.hung ? 'hung' : e.status ?? 'x'))))
    } finally {
      await s.context.close()
    }
  }
  await browser.close()
  console.log(`\n${passed} / ${names.length} scenarios passed (mock HTTP, not the real server)`)
  if (failures.length) { console.log('failed: ' + failures.join(', ')); process.exit(1) }
}
main().catch((error) => { console.error(error); process.exit(1) })
