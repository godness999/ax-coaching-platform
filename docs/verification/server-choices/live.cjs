// ③ 실제 연동 검증: 브라우저 → Vite 프록시 → Spring Boot(서버 mock AI 제공자) → 격리 MySQL(ax_coaching_isolated_test).
// 실행 전: reset-isolated.js로 격리 스키마의 행을 비우고 서버를 격리 DB·전용 사진 저장소로 띄운다. 실제 외부 AI는 호출하지 않는다(ai.provider=mock).
//   1단계 서버: --ai.provider=mock --ai.mock-delay=PT5S --ai.rate-limit=50            → node live.cjs --isolated --phase=1
//   2단계 서버: --ai.provider=mock --ai.worker-enabled=false --ai.rate-limit=2 --ai.rate-window=PT20S (1단계 뒤 20초 이상 지나 실행) → node live.cjs --isolated --phase=2
// 1단계는 초기 상태(빈 프로필·위치 없음)가 아니면 아무것도 쓰지 않고 멈춘다(개발 DB 보호).
// PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live.cjs --isolated --phase=1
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
    return { status: response.status, retryAfter: response.headers.get('retry-after'), body: await response.json() }
  }, [method, path, body, headers])
}
const STALE = '준비하는 동안 입력이 바뀌었어요. 현재 내용을 덮어쓰지 않았습니다. 새 입력으로 다시 요청해 주세요.'
const STOPPED = '준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.'

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const phase = process.argv.includes('--phase=2') ? 2 : 1
  const browser = await launch()
  let debug = async () => {}
  try {
    const { page, context } = await open(browser)
    debug = async () => console.log('DEBUG url=' + page.url() + ' dialog=' + JSON.stringify(await page.locator('dialog[open]').allInnerTexts()) +
      ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts()) + ' last=' + JSON.stringify(app.slice(-8).map((e) => e.method + ' ' + e.path)))
    page.setDefaultTimeout(15000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    // 앱이 보낸 요청만 기록한다(검증 하네스의 직접 호출은 제외).
    const app = []
    page.on('request', (r) => {
      if (!r.url().includes('/api/') || r.headers()['x-verify-harness']) return
      app.push({ method: r.method(), path: new URL(r.url()).pathname, key: r.headers()['idempotency-key'], body: r.postData(), at: Date.now() })
    })
    const appCalls = (method, pattern) => app.filter((e) => e.method === method && pattern.test(e.path))
    await page.goto(BASE + '/depth-symbol.svg')
    const state = async () => (await api(page, 'GET', '/api/onboarding')).body.data
    const D = async () => (await state()).choiceItems[0]
    const job = async (id) => (await api(page, 'GET', '/api/ai-jobs/' + id)).body.data
    const dialog = page.locator('dialog[aria-labelledby="job-title"]')

    if (phase === 1) {
      const s0 = await state()
      assert.ok(s0.profile.version === '0' && s0.profile.creatorName === null && s0.progress.lastQuestionPath === null && s0.choiceItems.every((i) => i.version === '0'),
        'refusing to run: server is not a freshly initialized isolated schema')
      // 하네스 준비(UI 범위 밖): 작가 소개, ABOUT 정리 확인(④ API), 다섯 이야기 답과 정리.
      let r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '0', creatorName: '실서버 작가', workField: '칠보 공예', workshopName: '실서버 공방' })
      assert.equal(r.status, 200)
      r = await api(page, 'POST', '/api/onboarding/checkpoints/ABOUT/build')
      r = await api(page, 'POST', '/api/onboarding/checkpoints/ABOUT/acceptance', { expectedVersion: r.body.data.checkpoint.version, inputHash: r.body.data.checkpoint.inputHash })
      assert.equal(r.status, 200, 'ABOUT accepted (harness)')
      const answers = ['처음 배운 날의 기억이 남아 있어요', '좋은 재료만 쓰고 끝까지 다듬어요', '선물을 고르는 분들이 많이 찾아요', '차분하고 정돈된', '12']
      for (const [i, key] of ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL'].entries()) {
        r = await api(page, 'PATCH', '/api/onboarding/story-answers/' + key, { expectedVersion: '0', answerText: answers[i] })
        r = await api(page, 'POST', '/api/onboarding/story-answers/' + key + '/summary', { expectedVersion: r.body.data.storyAnswer.version })
        assert.equal(r.status, 200)
      }

      // ---------- D-CH-02 → mock 작업(PENDING→RUNNING→SUCCEEDED) → D-AI-01 폴링 → D-ON-01 ----------
      await page.goto(BASE + '/questions/start?q=4&pane=summary')
      await page.getByRole('heading', { name: '들려주신 이야기를 정리했어요.' }).waitFor()
      const onbBefore = appCalls('GET', /^\/api\/onboarding$/).length
      await page.getByRole('button', { name: '브랜드 방향 보기' }).dblclick()
      await dialog.waitFor()
      await until(async () => (await D()).pendingAiJobId !== null, 'job accepted')
      const job1 = (await D()).pendingAiJobId
      const gen1 = appCalls('POST', /DIRECTION\/generations$/)
      assert.equal(gen1.length, 1, 'one POST for a double click')
      assert.match(gen1[0].key, /^[0-9a-f-]{36}$/)
      assert.deepEqual(JSON.parse(gen1[0].body), { expectedVersion: '0' })
      await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
      assert.equal((await job(job1)).status, 'RUNNING')
      await page.getByText('브랜드 초안 3안 · 모의 생성').waitFor()
      await page.waitForURL(BASE + '/questions/start?view=choose', { timeout: 20000 })
      const j1 = await job(job1)
      assert.deepEqual([j1.status, j1.simulated, j1.modelName, j1.result.type, j1.result.resourceIds.generationNo, j1.result.url], ['SUCCEEDED', true, 'depth-template-v1', 'CHOICE_CANDIDATES', 1, '/api/onboarding'])
      let d = await D()
      assert.deepEqual([d.generationNo, d.pendingAiJobId, d.candidates.length, d.selectedCandidateId], [1, null, 3, null])
      await page.getByRole('button', { name: new RegExp('^방향 1, ' + d.candidates[0].title) }).waitFor()
      const polls = appCalls('GET', new RegExp('/api/ai-jobs/' + job1 + '$'))
      const gaps = polls.slice(1).map((p, i) => p.at - polls[i].at)
      assert.ok(gaps.every((g) => g >= 1700), 'polled at ~2s intervals: ' + gaps)
      assert.equal(appCalls('GET', /^\/api\/onboarding$/).length, onbBefore + 2, 'D-ON-01 only after 202 and after the terminal status')
      await sleep(4500)
      assert.equal(appCalls('GET', new RegExp('/api/ai-jobs/' + job1 + '$')).length, polls.length, 'polling stopped')
      console.log('PASS live D-CH-02 202 (UUID key, item version) → mock job PENDING/RUNNING/SUCCEEDED → 2s D-AI-01 polling → D-ON-01 → 3 server candidates')

      // 같은 키 재전송·키 재사용(직접 계약 확인)
      r = await api(page, 'POST', '/api/onboarding/choice-items/DIRECTION/generations', JSON.parse(gen1[0].body), { 'Idempotency-Key': gen1[0].key })
      assert.deepEqual([r.status, r.body.data.aiJobId, r.body.data.status, r.body.data.replayed, r.body.meta.replayed], [202, job1, 'SUCCEEDED', true, true])
      r = await api(page, 'POST', '/api/onboarding/choice-items/DIRECTION/generations', { expectedVersion: d.version }, { 'Idempotency-Key': gen1[0].key })
      assert.deepEqual([r.status, r.body.error.code], [409, 'IDEMPOTENCY_KEY_REUSED'])
      console.log('PASS live same key + same body → replayed 202 of the finished job; same key + other body → 409 IDEMPOTENCY_KEY_REUSED')

      // ---------- D-CH-03 선택, D-CH-04 편집(후보별·빈 편집) ----------
      await page.getByRole('button', { name: /^방향 2,/ }).click()
      await page.waitForURL(BASE + '/questions/start?view=review')
      const sel = appCalls('PUT', /DIRECTION\/selection$/).at(-1)
      assert.deepEqual(JSON.parse(sel.body), { expectedVersion: d.version, candidateId: d.candidates[1].choiceCandidateId })
      d = await D()
      assert.equal(d.selectedCandidateId, d.candidates[1].choiceCandidateId)
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      await page.getByLabel('문장 수정').fill('실서버에서 고친 둘째 방향')
      await until(async () => (await D()).candidates[1].editedText === '실서버에서 고친 둘째 방향', 'edit committed')
      await page.getByRole('button', { name: '다른 방향 보기' }).click()
      await page.getByRole('button', { name: /^방향 3,/ }).click()
      await page.waitForURL(BASE + '/questions/start?view=review')
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      await page.getByLabel('문장 수정').fill('')
      await until(async () => (await D()).candidates[2].editedText === '', 'empty edit committed as ""')
      await page.reload()
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      assert.equal(await page.getByLabel('문장 수정').inputValue(), '', 'empty edit stays empty after reload')
      await page.getByRole('button', { name: '다른 방향 보기' }).click()
      await page.getByRole('button', { name: /^방향 2,/ }).click()
      await page.waitForURL(BASE + '/questions/start?view=review')
      await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
      await page.getByText('선택한 방향 · ' + d.candidates[1].title).waitFor()
      d = await D()
      assert.deepEqual(d.candidates.map((c) => c.editedText), [null, '실서버에서 고친 둘째 방향', ''])
      assert.equal(d.text, '실서버에서 고친 둘째 방향')
      console.log('PASS live D-CH-03 server candidateId, D-CH-04 per-candidate edits kept across reselection, "" stored and restored (no revert)')

      // ---------- 두 탭 409(다른 탭 = 직접 API 선택 변경) ----------
      r = await api(page, 'PUT', '/api/onboarding/choice-items/DIRECTION/selection', { expectedVersion: d.version, candidateId: d.candidates[0].choiceCandidateId })
      assert.equal(r.status, 200)
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      await page.getByLabel('문장 수정').fill('늦게 보낸 내 입력')
      await page.getByText('방향 2에 저장하지 않은 문장이 있어요.', { exact: false }).waitFor()
      d = await D()
      assert.equal(d.selectedCandidateId, d.candidates[0].choiceCandidateId, 'other selection kept')
      assert.equal(d.candidates[1].editedText, '실서버에서 고친 둘째 방향', 'stale-version edit not written')
      await page.getByRole('button', { name: '다른 방향 보기' }).click()
      await page.getByRole('button', { name: /^방향 2,/ }).click()
      await page.getByText('지금 입력: 늦게 보낸 내 입력').waitFor()
      await page.getByRole('button', { name: '지금 입력으로 저장하기' }).click()
      await until(async () => (await D()).candidates[1].editedText === '늦게 보낸 내 입력', 'explicit save after compare')
      console.log('PASS live 409 VERSION_CONFLICT: other selection kept, input preserved and flagged, explicit save on the latest version')

      // CANDIDATE_NOT_CURRENT·다른 항목 후보(직접 계약 확인, 2묶음 뒤)
      const oldIds = (await D()).candidates.map((c) => c.choiceCandidateId)

      // ---------- RUNNING 취소: cancelRequestedAt → 끝날 때 CANCELLED, 결과 미적용 ----------
      await page.getByRole('button', { name: '다른 방향 보기' }).click()
      await page.waitForURL(BASE + '/questions/start?view=choose')
      const kept = JSON.stringify((await D()).candidates.map((c) => [c.choiceCandidateId, c.editedText]))
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await page.getByRole('button', { name: '그래도 다시 준비하기' }).click()
      await until(async () => (await D()).pendingAiJobId !== null, 'job 2 accepted')
      const job2 = (await D()).pendingAiJobId
      assert.notEqual(appCalls('POST', /DIRECTION\/generations$/).at(-1).key, gen1[0].key, 'new key for a new action')
      await until(async () => (await job(job2)).status === 'RUNNING', 'job 2 running')
      await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
      await page.getByRole('button', { name: '잠깐 멈추기' }).click()
      await page.getByRole('heading', { name: '중단을 요청했어요.' }).waitFor()
      let j2 = await job(job2)
      assert.ok(j2.status === 'RUNNING' && j2.cancelRequestedAt, 'RUNNING cancel recorded as a request')
      assert.equal((await D()).pendingAiJobId, null, 'pending cleared at once')
      await page.getByText(STOPPED).waitFor({ timeout: 20000 })
      j2 = await job(job2)
      assert.deepEqual([j2.status, j2.errorCode, j2.result], ['CANCELLED', null, null])
      d = await D()
      assert.deepEqual([d.generationNo, JSON.stringify(d.candidates.map((c) => [c.choiceCandidateId, c.editedText]))], [1, kept], 'late result discarded, candidates/edits kept')
      console.log('PASS live RUNNING cancel → cancelRequestedAt (UI "중단을 요청했어요"), job ends CANCELLED, finished result not applied')

      // ---------- 입력 근거 변경 → SOURCE_CHANGED ----------
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await page.getByRole('button', { name: '그래도 다시 준비하기' }).click()
      await until(async () => (await D()).pendingAiJobId !== null, 'job 3 accepted')
      const job3 = (await D()).pendingAiJobId
      const origin = (await state()).storyAnswers[0]
      r = await api(page, 'PATCH', '/api/onboarding/story-answers/ORIGIN', { expectedVersion: origin.version, answerText: '다른 탭에서 바꾼 시작 계기입니다' })
      assert.equal(r.status, 200)
      await page.getByText(STALE).waitFor({ timeout: 20000 })
      const j3 = await job(job3)
      assert.deepEqual([j3.status, j3.errorCode, j3.sourceChanged], ['FAILED', 'SOURCE_CHANGED', true])
      d = await D()
      assert.deepEqual([d.generationNo, d.pendingAiJobId, JSON.stringify(d.candidates.map((c) => [c.choiceCandidateId, c.editedText])), d.candidatesStale], [1, null, kept, true])
      await page.getByRole('button', { name: '돌아가기' }).click()
      await page.getByText('앞의 답변이 바뀌었어요.', { exact: false }).waitFor()
      console.log('PASS live story change during generation → FAILED/SOURCE_CHANGED, not applied, candidatesStale notice')

      // ---------- 응답 유실 → 같은 키·같은 본문 재전송 ----------
      let firstAccepted = null
      // 첫 요청만 서버에 보내 커밋시키고, 브라우저에는 응답 대신 연결 실패를 준다.
      await page.route('**/api/onboarding/choice-items/DIRECTION/generations', async (route) => {
        if (firstAccepted) return route.continue()
        const response = await route.fetch()
        firstAccepted = await response.json()
        await route.abort('failed')
      })
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await page.getByRole('button', { name: '그래도 다시 준비하기' }).click()
      await page.getByRole('heading', { name: '요청을 접수하지 못했거나 확인하지 못했어요.' }).waitFor()
      const resent = page.waitForResponse((res) => res.url().endsWith('/DIRECTION/generations') && res.request().method() === 'POST')
      await page.getByRole('button', { name: '같은 요청 다시 보내기' }).click()
      const replay = await (await resent).json()
      const [lost, again] = appCalls('POST', /DIRECTION\/generations$/).slice(-2)
      assert.deepEqual([again.key, again.body], [lost.key, lost.body], 'same key and body')
      assert.deepEqual([replay.data.aiJobId, replay.data.replayed], [firstAccepted.data.aiJobId, true], 'server replayed the committed job')
      const job4 = replay.data.aiJobId
      // ---------- 진행 중 새로고침 복원 ----------
      await page.reload()
      await dialog.waitFor()
      const gensAfterReload = appCalls('POST', /DIRECTION\/generations$/).length
      await page.waitForURL(BASE + '/questions/start?view=choose', { timeout: 20000 })
      await until(async () => (await D()).generationNo === 2, 'job 4 applied')
      assert.equal((await job(job4)).status, 'SUCCEEDED')
      assert.equal(appCalls('POST', /DIRECTION\/generations$/).length, gensAfterReload, 'no POST after reload')
      assert.ok(appCalls('GET', new RegExp('/api/ai-jobs/' + job4 + '$')).length >= 1)
      d = await D()
      await page.getByRole('button', { name: new RegExp('^방향 1, ' + d.candidates[0].title) }).waitFor()
      assert.ok(d.candidates.every((c) => c.editedText === null) && d.selectedCandidateId === null, 'new bundle: no selection, previous edits not carried over')
      // 앱의 조회(2초 간격)가 종료를 확인해 대화상자를 닫을 때까지 기다린다(하네스 확인보다 최대 2초 늦을 수 있음).
      await dialog.waitFor({ state: 'hidden' })
      console.log('PASS live lost 202 → same key/body resend → replayed one job; reload restores polling from pendingAiJobId; new bundle starts clean')

      r = await api(page, 'PUT', '/api/onboarding/choice-items/DIRECTION/selection', { expectedVersion: d.version, candidateId: oldIds[0] })
      assert.deepEqual([r.status, r.body.error.code], [409, 'CANDIDATE_NOT_CURRENT'])
      r = await api(page, 'PUT', '/api/onboarding/choice-items/BRAND_MISSION/selection', { expectedVersion: '0', candidateId: d.candidates[0].choiceCandidateId })
      assert.equal(r.status, 404)
      r = await api(page, 'PUT', '/api/onboarding/choice-items/DIRECTION/candidates/' + d.candidates[0].choiceCandidateId + '/edit', { expectedVersion: d.version, editedText: 'x' })
      assert.deepEqual([r.status, r.body.error.code], [422, 'CANDIDATE_NOT_SELECTED'])
      console.log('PASS live old-bundle candidate → 409 CANDIDATE_NOT_CURRENT, other item → 404, unselected edit → 422')

      // ---------- 폴링 통신 오류와 복구 ----------
      // 새 작업의 조회 두 번만 끊는다(앞 작업 조회는 그대로).
      let drops = 0
      const jobUrl = (url) => /\/api\/ai-jobs\/\d+$/.test(url.pathname)
      await page.route(jobUrl, async (route) => {
        const id = Number(new URL(route.request().url()).pathname.split('/').pop())
        if (route.request().method() === 'GET' && id > Number(job4) && drops < 2) { drops++; return route.abort('failed') }
        return route.continue()
      })
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await page.getByText(/진행 상태를 확인하지 못했어요/).waitFor()
      assert.equal(await page.locator('#job-title').innerText(), '조금만 기다려주세요.', 'poll error is not shown as a job failure')
      await page.waitForURL(BASE + '/questions/start?view=choose')
      await until(async () => (await D()).generationNo === 3, 'job applied after poll errors', 30000)
      // 서버 작업은 이미 끝났어도 앱은 늘린 조회 간격(4초) 뒤에 종료를 확인한다.
      await dialog.waitFor({ state: 'hidden', timeout: 20000 })
      await page.getByRole('button', { name: new RegExp('^방향 1, ') }).waitFor()
      assert.equal(drops, 2)
      await page.unroute(jobUrl)
      console.log('PASS live poll transport errors shown as checking, job not failed, result applied after recovery')

      const writes = app.filter((e) => e.method !== 'GET').map((e) => e.method + ' ' + e.path)
      assert.ok(!writes.some((w) => /approval|checkpoints|products|work-projects/.test(w)), 'app sent no D-CH-05/D-CP/product/work writes')
      assert.deepEqual(errors, [])
      console.log('PASS live app issued only D-CH-02~04/D-AI/D-ON writes (no ④ calls), no page errors')
    } else {
      // ---------- 2단계: worker 끔(작업이 PENDING에 머묾), 신규 접수 20초에 2개 ----------
      let d = await D()
      assert.ok(d.generationNo >= 1 && d.pendingAiJobId === null, 'run phase 1 first')
      await page.goto(BASE + '/questions/start?view=choose')
      await page.getByRole('button', { name: /^방향 1,/ }).waitFor()
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await until(async () => (await D()).pendingAiJobId !== null, 'pending job')
      const p1 = (await D()).pendingAiJobId
      await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
      await sleep(2500)
      assert.equal((await job(p1)).status, 'PENDING')
      // 진행 중 작업이 있는 항목에 새 접수 → 409 AI_JOB_IN_PROGRESS(details.aiJobId)
      d = await D()
      let r = await api(page, 'POST', '/api/onboarding/choice-items/DIRECTION/generations', { expectedVersion: d.version }, { 'Idempotency-Key': 'live-harness-in-progress-0001' })
      assert.deepEqual([r.status, r.body.error.code, r.body.error.details.aiJobId], [409, 'AI_JOB_IN_PROGRESS', p1])
      // 새로고침 복원(PENDING)
      await page.reload()
      await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
      // PENDING 취소: 바로 CANCELLED
      await page.keyboard.press('Escape')
      await page.getByText(STOPPED).waitFor()
      const c1 = await job(p1)
      assert.ok(c1.status === 'CANCELLED' && c1.finishedAt && c1.startedAt === null, 'PENDING cancel → CANCELLED without running')
      assert.equal((await D()).pendingAiJobId, null)
      console.log('PASS live PENDING shown + restored after reload, AI_JOB_IN_PROGRESS names the pending job, PENDING cancel → CANCELLED at once')

      // 429 AI_RATE_LIMITED + Retry-After → 같은 키로 다시 요청
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await until(async () => (await D()).pendingAiJobId !== null, 'second pending job')
      const p2 = (await D()).pendingAiJobId
      await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
      await page.keyboard.press('Escape')
      await page.getByText(STOPPED).waitFor()
      assert.equal((await job(p2)).status, 'CANCELLED')
      const limited = page.waitForResponse((res) => res.url().endsWith('/DIRECTION/generations') && res.status() === 429)
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      const res429 = await limited
      const wait = Number(res429.headers()['retry-after'])
      assert.ok(wait >= 1 && wait <= 20, 'Retry-After seconds: ' + wait)
      await page.getByText(new RegExp('새 후보 요청이 잠시 많아 접수하지 않았어요. ' + wait + '초 뒤에')).waitFor()
      const resend = page.getByRole('button', { name: '같은 요청 다시 보내기' })
      assert.ok(await resend.isDisabled())
      await until(async () => !await resend.isDisabled(), 'enabled after Retry-After', (wait + 3) * 1000)
      const key429 = app.filter((e) => /DIRECTION\/generations$/.test(e.path)).at(-1).key
      await resend.click()
      await until(async () => (await D()).pendingAiJobId !== null, 'accepted after wait')
      assert.equal(app.filter((e) => /DIRECTION\/generations$/.test(e.path)).at(-1).key, key429, 'same key after 429')
      const p3 = (await D()).pendingAiJobId
      await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
      await page.keyboard.press('Escape')
      await page.getByText(STOPPED).waitFor()
      assert.equal((await job(p3)).status, 'CANCELLED')
      assert.deepEqual(errors, [])
      console.log('PASS live 429 AI_RATE_LIMITED with Retry-After: resend disabled until wait, same key accepted, then cancelled')
    }
  } catch (error) {
    await debug().catch(() => {})
    throw error
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exitCode = 1 })
