// ③ 생성 성공 → 선택 화면 이동 — 모의 HTTP에서 시점을 강제로 만든 결정적 검증(실제 서버 아님).
// 시나리오마다 새 fake와 새 브라우저 컨텍스트를 쓴다(이전 후보·작업 상태가 다음 판정을 오염시키지 않음).
// With Vite running: PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node transition.cjs [시나리오 이름…]
const assert = require('node:assert/strict')
const { BASE, launch } = require('../management-layout/lib.cjs')
const { createChoiceFake } = require('./fake.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 12000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(40)
  }
  assert.fail('timeout: ' + message)
}
const gate = () => { let release; const wait = new Promise((resolve) => { release = resolve }); return { wait, release } }
const SUMMARY = BASE + '/questions/start?q=4&pane=summary'
const CHOOSE = BASE + '/questions/start?view=choose'

// 처음 이야기 다섯 답이 정리된 상태(ABOUT 확인), 첫 방향 후보 없음.
function prepared() {
  const fake = createChoiceFake()
  const S = fake.state
  Object.assign(S.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '검증 공방', version: '1' })
  S.checkpoints[0].status = 'ACCEPTED'
  S.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))
  return fake
}

async function session(browser, fake) {
  const context = await browser.newContext({ viewport: { width: 1280, height: 860 } })
  await context.route(BASE + '/api/**', fake.route)
  const page = await context.newPage()
  page.setDefaultTimeout(12000)
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  const urls = []
  page.on('framenavigated', (f) => { if (f === page.mainFrame()) urls.push(f.url().replace(BASE, '')) })
  return { context, page, errors, urls }
}

// 실패하면 필요한 상태만 남긴다(작업·항목 version, D-ON-01 순서, 주소, 대화상자).
async function diagnose(fake, page, urls) {
  const d = fake.item('DIRECTION')
  const jobs = [...fake.fx.jobs.values()].map((j) => [j.aiJobId, j.status, j.version])
  const log = fake.log.filter((e) => /onboarding$|ai-jobs|generations/.test(e.pathname)).map((e) => [e.method, e.pathname.replace('/api/', ''), e.status ?? 'pending'])
  return JSON.stringify({ item: [d.choiceItemId, d.version, d.generationNo, d.pendingAiJobId], jobs, log: log.slice(-12), url: page.url().replace(BASE, ''), urls,
    dialog: (await page.locator('dialog[open]').allInnerTexts()).map((t) => t.replace(/\s+/g, ' ').slice(0, 120)) })
}

async function startOnSummary(page, fake) {
  await page.goto(SUMMARY)
  await page.getByRole('heading', { name: '들려주신 이야기를 정리했어요.' }).waitFor()
  await page.getByRole('button', { name: '브랜드 방향 보기' }).dblclick()
  await until(() => fake.fx.jobs.size === 1 && fake.calls('GET /api/onboarding').length >= 2, 'accepted and re-read')
  await page.locator('dialog[open]').waitFor()
  return [...fake.fx.jobs.keys()][0]
}

// timeout: 응답 없는 조회를 끊는 시간(client.js readTimeoutMs 15초)을 넘겨 기다려야 하는 시나리오만 늘린다.
async function arrived(page, fake, timeout = 12000) {
  await page.waitForURL(CHOOSE, { timeout })
  await page.getByRole('button', { name: /^방향 1, DIRECTION 1묶음/ }).waitFor()
  await page.locator('dialog[open]').waitFor({ state: 'detached' })
  assert.equal(fake.item('DIRECTION').generationNo, 1)
  assert.equal(fake.fx.jobs.size, 1, 'one job only')
}

const scenarios = {
  // 정상 완료
  async normal({ page, fake }) {
    const id = await startOnSummary(page, fake)
    fake.fx.run(id)
    await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
    fake.fx.finish(id)
    await arrived(page, fake)
  },
  // 폴링 요청이 서버에 도착한 직후 작업이 끝나는 경우(조회 응답이 종료 직후 상태를 담음)
  async 'poll-meets-finish'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    const hold = gate()
    fake.hooks['GET /api/ai-jobs/:id'] = async ({ route, apply }) => {
      await hold.wait
      fake.fx.finish(id)
      const r = apply()
      await route.fulfill({ status: r.status, json: r.json })
      return true
    }
    await until(() => fake.calls('GET /api/ai-jobs/' + id).length === 1, 'first poll in flight')
    hold.release()
    await arrived(page, fake)
    delete fake.hooks['GET /api/ai-jobs/:id']
  },
  // 접수 뒤의 D-ON-01(이전 상태)이 아직 진행 중일 때 작업이 끝나고, 그 응답이 종료 뒤 재조회보다 늦게 도착(순서 역전)
  async 'stale-refresh-arrives-late'({ page, fake }) {
    const hold = gate()
    let held = null
    fake.hooks['GET /api/onboarding'] = async ({ route, apply, entry }) => {
      if (held || !fake.fx.jobs.size) return false
      held = entry
      const stale = apply() // 종료 전 상태를 지금 만들어 두고 늦게 보낸다
      await hold.wait
      entry.status = stale.status
      await route.fulfill({ status: stale.status, json: stale.json })
      return true
    }
    await page.goto(SUMMARY)
    await page.getByRole('button', { name: '브랜드 방향 보기' }).click()
    await until(() => held, 'acceptance re-read held')
    const id = [...fake.fx.jobs.keys()][0]
    fake.fx.finish(id)
    await arrived(page, fake)
    hold.release()
    await sleep(500)
    assert.equal(page.url(), CHOOSE, 'late stale response did not move the page back')
    await page.getByRole('button', { name: /^방향 1, DIRECTION 1묶음/ }).waitFor()
    delete fake.hooks['GET /api/onboarding']
  },
  // 종료 뒤 재조회 응답이 늦게 도착(지연)
  async 'slow-final-refresh'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    const hold = gate()
    fake.hooks['GET /api/onboarding'] = async ({ route, apply }) => {
      if (fake.fx.jobs.get(id).status !== 'SUCCEEDED') return false
      await hold.wait
      const r = apply()
      await route.fulfill({ status: r.status, json: r.json })
      return true
    }
    fake.fx.finish(id)
    await page.getByText('끝난 결과를 확인하고 있어요.').waitFor()
    await sleep(2500)
    assert.equal(page.url(), SUMMARY, 'waits for the re-read before moving')
    hold.release()
    await arrived(page, fake)
    delete fake.hooks['GET /api/onboarding']
  },
  // 생성 중 다른 이야기 화면으로 갔다가 끝나기 전에 돌아옴(재마운트) → 끝나면 이동
  async 'leave-and-return-before-finish'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    await page.evaluate(() => { window.history.pushState({}, '', '/questions/start?q=0'); window.dispatchEvent(new PopStateEvent('popstate')) })
    await page.getByRole('button', { name: '다음으로' }).waitFor()
    assert.equal(await page.locator('dialog[open]').count(), 0)
    await page.goBack()
    await page.waitForURL(SUMMARY)
    await page.locator('dialog[open]').waitFor()
    fake.fx.finish(id)
    await arrived(page, fake)
  },
  // 생성 중 떠나 있는 동안 끝남 → 돌아와도 자동 이동·대화상자 없음, 버튼은 새 요청 없이 후보로 이동
  async 'finish-while-away'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    await page.evaluate(() => { window.history.pushState({}, '', '/questions/start?q=0'); window.dispatchEvent(new PopStateEvent('popstate')) })
    await page.getByRole('button', { name: '다음으로' }).waitFor()
    const reads = fake.calls('GET /api/onboarding').length
    fake.fx.finish(id)
    await until(() => fake.calls('GET /api/onboarding').length > reads, 're-read after finish while away')
    await page.goBack()
    await page.waitForURL(SUMMARY)
    await sleep(800)
    assert.equal(page.url(), SUMMARY, 'no navigation the user did not ask for')
    assert.equal(await page.locator('dialog[open]').count(), 0)
    await page.getByRole('button', { name: '브랜드 방향 보기' }).click()
    await arrived(page, fake)
    assert.equal(fake.calls('POST /api/onboarding/choice-items/DIRECTION/generations').length, 1, 'no new POST')
  },
  // 새로고침(StrictMode 재마운트 포함) 뒤 이어서 조회 → 끝나면 이동
  async 'reload-then-finish'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    await page.reload()
    await page.locator('dialog[open]').waitFor()
    fake.fx.finish(id)
    await arrived(page, fake)
  },
  // 조회 요청 하나가 응답 없이 멈춤 → 시간 제한 뒤 다시 조회해 이동
  async 'hung-poll'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    let hung = 0
    fake.hooks['GET /api/ai-jobs/:id'] = async () => { if (hung) return false; hung++; return true } // 응답하지 않음
    await until(() => hung === 1, 'one poll hangs')
    fake.fx.finish(id)
    await sleep(5000)
    assert.equal(page.url(), SUMMARY, 'still waiting on the hung poll (no premature move)')
    await page.getByText(/서버 응답이 오지 않아 조회를 멈췄어요|진행 상태를 확인하지 못했어요/).waitFor({ timeout: 20000 })
    await arrived(page, fake, 15000)
    delete fake.hooks['GET /api/ai-jobs/:id']
  },
  // 종료 뒤 재조회가 응답 없이 멈춤 → 시간 제한 뒤 '다시 불러오기'로 복구
  async 'hung-final-refresh'({ page, fake }) {
    const id = await startOnSummary(page, fake)
    let hung = 0
    fake.hooks['GET /api/onboarding'] = async () => {
      if (hung || fake.fx.jobs.get(id).status !== 'SUCCEEDED') return false
      hung++
      return true // 응답하지 않음
    }
    fake.fx.finish(id)
    await page.getByRole('heading', { name: '최신 후보를 불러오지 못했어요.' }).waitFor({ timeout: 30000 })
    await page.getByRole('button', { name: '다시 불러오기' }).click()
    await arrived(page, fake)
    delete fake.hooks['GET /api/onboarding']
  },
}

async function main() {
  const only = process.argv.slice(2)
  const browser = await launch()
  let failed = 0
  try {
    for (const [name, run] of Object.entries(scenarios)) {
      if (only.length && !only.includes(name)) continue
      const fake = prepared()
      const { context, page, errors, urls } = await session(browser, fake)
      try {
        await run({ page, fake })
        assert.deepEqual(errors, [], 'no page errors')
        console.log('PASS ' + name)
      } catch (error) {
        failed++
        console.log('FAIL ' + name + ': ' + error.message.split('\n')[0])
        console.log('DIAG ' + await diagnose(fake, page, urls).catch((e) => e.message))
      } finally {
        await context.close()
      }
    }
  } finally {
    await browser.close()
  }
  if (failed) process.exitCode = 1
}

main().catch((error) => { console.error(error); process.exitCode = 1 })
