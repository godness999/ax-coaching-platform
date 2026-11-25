// ③ 실서버 집중 검증: 첫 방향 생성 성공 → 선택 화면 이동만 한 번 실행한다(브라우저 → Vite → Spring Boot mock 제공자 → 격리 MySQL).
// 실행마다 격리 스키마를 비우고(reset-isolated.js) 서버를 다시 띄운 뒤 실행해 서로 독립적으로 만든다.
// 서버: --ai.provider=mock --ai.mock-delay=PT5S --ai.rate-limit=50
// PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live-transition.cjs --isolated
// 실패하면 작업·항목 version, D-ON-01·D-AI-01 요청/응답 순서, 응답 없는 요청, 주소 이동, 대화상자만 출력한다(본문·비밀값 없음).
const assert = require('node:assert/strict')
const { BASE, launch, open } = require('../management-layout/lib.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 15000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(100)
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
  const t0 = Date.now()
  const timeline = []
  const open_ = new Map()
  let page
  try {
    ({ page } = await open(browser))
    page.setDefaultTimeout(15000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    page.on('framenavigated', (f) => { if (f === page.mainFrame()) timeline.push([Date.now() - t0, 'url', f.url().replace(BASE, '')]) })
    const tag = (r) => r.method() + ' ' + new URL(r.url()).pathname.replace('/api/', '')
    const appRequest = (r) => r.url().includes('/api/') && !r.headers()['x-verify-harness']
    page.on('request', (r) => { if (appRequest(r)) { open_.set(r, Date.now() - t0); timeline.push([Date.now() - t0, 'req', tag(r)]) } })
    page.on('requestfailed', (r) => { if (appRequest(r)) { open_.delete(r); timeline.push([Date.now() - t0, 'failed', tag(r), r.failure()?.errorText]) } })
    page.on('response', async (res) => {
      const r = res.request()
      if (!appRequest(r)) return
      open_.delete(r)
      let note = ''
      try {
        const data = (await res.json()).data
        if (/\/api\/onboarding$/.test(r.url())) { const d = data.choiceItems[0]; note = `DIRECTION v${d.version} gen=${d.generationNo} pending=${d.pendingAiJobId}` }
        if (/ai-jobs\/\d+$/.test(r.url())) note = `job ${data.aiJobId} ${data.status} v${data.version}`
        if (/generations$/.test(r.url())) note = `accepted ${data.aiJobId} ${data.status}`
      } catch { /* 본문 없음 */ }
      timeline.push([Date.now() - t0, 'res', tag(r), res.status(), note])
    })

    await page.goto(BASE + '/depth-symbol.svg')
    const state = async () => (await api(page, 'GET', '/api/onboarding')).body.data
    const s0 = await state()
    assert.ok(s0.profile.version === '0' && s0.choiceItems.every((i) => i.version === '0'), 'refusing to run: not a freshly initialized isolated schema')
    let r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '0', creatorName: '실서버 작가', workField: '칠보 공예', workshopName: '실서버 공방' })
    r = await api(page, 'POST', '/api/onboarding/checkpoints/ABOUT/build')
    r = await api(page, 'POST', '/api/onboarding/checkpoints/ABOUT/acceptance', { expectedVersion: r.body.data.checkpoint.version, inputHash: r.body.data.checkpoint.inputHash })
    assert.equal(r.status, 200)
    const answers = ['처음 배운 날의 기억이 남아 있어요', '좋은 재료만 쓰고 끝까지 다듬어요', '선물을 고르는 분들이 많이 찾아요', '차분하고 정돈된', '12']
    for (const [i, key] of ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL'].entries()) {
      r = await api(page, 'PATCH', '/api/onboarding/story-answers/' + key, { expectedVersion: '0', answerText: answers[i] })
      r = await api(page, 'POST', '/api/onboarding/story-answers/' + key + '/summary', { expectedVersion: r.body.data.storyAnswer.version })
    }

    await page.goto(BASE + '/questions/start?q=4&pane=summary')
    await page.getByRole('heading', { name: '들려주신 이야기를 정리했어요.' }).waitFor()
    timeline.push([Date.now() - t0, 'click'])
    await page.getByRole('button', { name: '브랜드 방향 보기' }).dblclick()
    await page.locator('dialog[open]').waitFor()
    // mock 지연 5초 + 조회 간격 2초 + 재조회. 응답 없는 조회를 끊는 15초까지 넉넉히 30초 안에 도착해야 한다.
    await page.waitForURL(BASE + '/questions/start?view=choose', { timeout: 30000 })
    timeline.push([Date.now() - t0, 'arrived'])
    const d = (await state()).choiceItems[0]
    await page.getByRole('button', { name: new RegExp('^방향 1, ' + d.candidates[0].title) }).waitFor()
    await page.locator('dialog[open]').waitFor({ state: 'detached' })
    assert.deepEqual([d.generationNo, d.pendingAiJobId, d.candidates.length], [1, null, 3])
    const posts = timeline.filter((e) => e[1] === 'req' && /generations$/.test(e[2]))
    assert.equal(posts.length, 1, 'one POST')
    const polls = () => timeline.filter((e) => e[1] === 'req' && /ai-jobs\//.test(e[2])).length
    const n = polls()
    await sleep(3000)
    assert.equal(polls(), n, 'polling stopped')
    assert.deepEqual(errors, [])
    const arrived = timeline.find((e) => e[1] === 'arrived')[0] - timeline.find((e) => e[1] === 'click')[0]
    console.log(`PASS live transition: SUCCEEDED → D-ON-01 → choose in ${arrived}ms (polls ${n})`)
  } catch (error) {
    console.log('FAIL ' + error.message.split('\n')[0])
    if (page) {
      const responsive = await Promise.race([page.evaluate(() => document.readyState).then(() => 'yes'), sleep(3000).then(() => 'no')]).catch(() => 'error')
      console.log('DIAG url=' + page.url().replace(BASE, '') + ' renderer-responsive=' + responsive +
        ' dialog=' + JSON.stringify(await Promise.race([page.locator('dialog[open]').allInnerTexts(), sleep(3000).then(() => ['?'])]).catch(() => [])).replace(/\\n/g, ' ').slice(0, 300))
      console.log('DIAG unanswered=' + JSON.stringify([...open_].map(([r, at]) => [r.method() + ' ' + new URL(r.url()).pathname, at])))
    }
    console.log('DIAG timeline=' + JSON.stringify(timeline.slice(-30)))
    process.exitCode = 1
  } finally {
    await Promise.race([browser.close(), sleep(15000).then(() => console.log('DIAG browser.close did not finish in 15s'))])
  }
}

main().then(() => process.exit(process.exitCode ?? 0), (error) => { console.error(error); process.exit(1) })
