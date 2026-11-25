// ③ 후보·AI 작업 — 모의 HTTP 검증(실제 서버 아님). 브라우저의 /api 요청을 fake.cjs가 API 계약대로 처리하고, 작업 진행(run/finish/fail)은 이 스크립트가 움직인다.
// With Vite running: PW_CORE=<installed playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs
const assert = require('node:assert/strict')
const { BASE, launch, open, seed, storageSnapshot } = require('../management-layout/lib.cjs')
const { createChoiceFake } = require('./fake.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 9000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(40)
  }
  assert.fail('timeout: ' + message)
}
const gate = () => { let release; const wait = new Promise((resolve) => { release = resolve }); return { wait, release } }
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/

async function main() {
  const browser = await launch()
  const fake = createChoiceFake()
  const { fx } = fake
  const S = fake.state
  const touches = []
  const context = (await open(browser)).context
  await context.exposeFunction('recordStorageAccess', (name) => touches.push(name))
  const prepare = await context.newPage()
  await seed(prepare, { photo: true, drafts: [{ title: '시연 초안' }] })
  const before = await storageSnapshot(prepare)
  await prepare.close()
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
    page.setDefaultTimeout(9000)
    page.on('pageerror', (e) => errors.push(e.message))
    return page
  }
  const calls = (name) => fake.calls(name)
  const count = (name) => calls(name).length
  const GEN = (key) => 'POST /api/onboarding/choice-items/' + key + '/generations'
  const SEL = (key) => 'PUT /api/onboarding/choice-items/' + key + '/selection'
  const EDIT = (key, id) => 'PUT /api/onboarding/choice-items/' + key + '/candidates/' + id + '/edit'
  const JOB = (id) => 'GET /api/ai-jobs/' + id
  const CANCEL = (id) => 'POST /api/ai-jobs/' + id + '/cancellation'
  const ONB = 'GET /api/onboarding'
  const D = () => fake.item('DIRECTION')
  const lastJob = () => String(Math.max(...[...fx.jobs.keys()].map(Number)))
  const dialog = (page) => page.locator('dialog[aria-labelledby="job-title"]')
  const detail = (page) => page.locator('#job-detail')

  // 선행 상태(검증용): 작가 소개 준비·ABOUT 확인, 다섯 이야기 답과 정리.
  Object.assign(S.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '검증 공방', version: '1' })
  S.checkpoints[0].status = 'ACCEPTED'
  S.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))

  try {
    const page = await tab()
    // ---------- D-CH-02 접수 → D-AI-01 폴링 → 성공 → D-ON-01 재조회 ----------
    await page.goto(BASE + '/questions/start?q=4&pane=summary')
    await page.getByRole('heading', { name: '들려주신 이야기를 정리했어요.' }).waitFor()
    const onbBefore = count(ONB)
    await page.getByRole('button', { name: '브랜드 방향 보기' }).dblclick()
    await until(() => count(GEN('DIRECTION')) === 1, 'one generation POST')
    const first = calls(GEN('DIRECTION'))[0]
    assert.match(first.key, UUID, 'Idempotency-Key is a fresh UUID')
    assert.deepEqual(first.body, { expectedVersion: '0' }, 'expectedVersion is the item version')
    const job1 = lastJob()
    await dialog(page).waitFor()
    await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
    await until(() => count(ONB) === onbBefore + 1, 'D-ON-01 re-read once after 202')
    assert.equal(D().pendingAiJobId, job1)
    await until(() => count(JOB(job1)) >= 1, 'first poll')
    const firstPoll = calls(JOB(job1))[0].at - calls(GEN('DIRECTION'))[0].at
    assert.ok(firstPoll >= 1800 && firstPoll < 3500, 'first poll after pollAfterMs 2000 (' + firstPoll + 'ms)')
    await page.getByText('브랜드 초안 3안 · 모의 생성').waitFor()
    fx.run(job1)
    await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
    await sleep(2100)
    assert.equal(count(GEN('DIRECTION')), 1, 'double click and StrictMode sent one POST')
    const onbBeforeFinish = count(ONB)
    fx.finish(job1)
    await page.waitForURL(BASE + '/questions/start?view=choose')
    await page.getByRole('button', { name: /^방향 1, DIRECTION 1묶음 방향 1/ }).waitFor()
    assert.equal(count(ONB), onbBeforeFinish + 1, 'one D-ON-01 after terminal')
    const polls = count(JOB(job1))
    assert.ok(polls >= 2 && polls <= 5, 'polled every 2s, not per frame (' + polls + ')')
    await sleep(4500)
    assert.equal(count(JOB(job1)), polls, 'polling stopped at SUCCEEDED')
    assert.ok(!await dialog(page).isVisible(), 'dialog closed')
    console.log('PASS D-CH-02 202 + key/expectedVersion, one POST on dblclick, 2s polling, PENDING/RUNNING display, SUCCEEDED → one D-ON-01 → choose, polling stops')

    // ---------- D-CH-03 실제 서버 후보 ID 선택 ----------
    const c = () => D().candidates
    const v0 = D().version
    await page.getByRole('button', { name: /^방향 2,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    let sel = calls(SEL('DIRECTION')).at(-1)
    assert.deepEqual(sel.body, { expectedVersion: v0, candidateId: c()[1].choiceCandidateId }, 'selection uses the server candidate ID and item version')
    assert.equal(D().selectedCandidateId, c()[1].choiceCandidateId)
    // ④: 확정 버튼이 열렸다. 선택·확인 화면을 보기만 해서는 D-CH-05를 요청하지 않는다(확정 동작은 server-checkpoints/verify.cjs).
    const confirm = page.getByRole('button', { name: '이 방향으로 이어갈게요' })
    assert.ok(await confirm.isEnabled(), 'D-CH-05 confirm is enabled after ④')
    assert.equal(fake.log.filter((e) => /approval/.test(e.pathname)).length, 0, 'selecting does not confirm')
    console.log('PASS D-CH-03 server candidateId + expectedVersion, review shown, selection alone never confirms')

    // ---------- D-CH-04 편집: 디바운스·저장 중 추가 입력·직렬화 ----------
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    const box = page.getByLabel('문장 수정')
    const id2 = c()[1].choiceCandidateId
    const hold = gate()
    fake.hooks[EDIT('DIRECTION', id2)] = async ({ route, apply, entry }) => {
      if (calls(EDIT('DIRECTION', id2)).length > 1) return false
      await hold.wait
      const r = apply()
      entry.status = r.status
      await route.fulfill({ status: r.status, json: r.json })
      return true
    }
    await box.fill('고친 둘째 방향')
    await until(() => count(EDIT('DIRECTION', id2)) === 1, 'debounced edit PUT')
    await box.fill('고친 둘째 방향 그리고 저장 중 더 쓴 문장')
    await sleep(1200)
    assert.equal(count(EDIT('DIRECTION', id2)), 1, 'no parallel PUT while the first is in flight')
    hold.release()
    await until(() => c()[1].editedText === '고친 둘째 방향 그리고 저장 중 더 쓴 문장', 'second edit saved after the first')
    delete fake.hooks[EDIT('DIRECTION', id2)]
    const [e1, e2] = calls(EDIT('DIRECTION', id2))
    assert.equal(e1.body.editedText, '고친 둘째 방향')
    assert.equal(BigInt(e2.body.expectedVersion), BigInt(e1.body.expectedVersion) + 1n, 'second PUT uses the version returned by the first')
    await page.getByText('서버에 저장했어요.').waitFor()
    console.log('PASS D-CH-04 debounce, input typed during save kept and sent after, serialized versions')

    // ---------- 후보별 편집문 독립 ----------
    await page.getByRole('button', { name: '다른 방향 보기' }).click()
    await page.waitForURL(BASE + '/questions/start?view=choose')
    await page.getByRole('button', { name: /^방향 2,.*선택됨/ }).getByText('직접 고친 문장이 있어요').waitFor()
    await page.getByRole('button', { name: /^방향 3,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByText('DIRECTION 1묶음 원문 3').waitFor()
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('셋째만의 문장')
    await until(() => c()[2].editedText === '셋째만의 문장', 'third saved')
    await page.getByRole('button', { name: '다른 방향 보기' }).click()
    await page.getByRole('button', { name: /^방향 2,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByText('고친 둘째 방향 그리고 저장 중 더 쓴 문장').waitFor()
    assert.equal(c()[1].editedText, '고친 둘째 방향 그리고 저장 중 더 쓴 문장')
    assert.equal(c()[0].editedText, null)
    console.log('PASS per-candidate edits independent (B original, A edit kept after B→A)')

    // ---------- 빈 편집("")과 상한 ----------
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('')
    await until(() => c()[1].editedText === '', 'empty edit stored as ""')
    assert.equal(calls(EDIT('DIRECTION', id2)).at(-1).body.editedText, '', 'sent "" not null')
    await page.reload()
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    assert.equal(await page.getByLabel('문장 수정').inputValue(), '', 'empty edit not reverted to original after reload')
    const edits = count(EDIT('DIRECTION', id2))
    await page.getByLabel('문장 수정').fill('가'.repeat(5001))
    await page.getByText(/5,000자 이하로 입력해 주세요/).first().waitFor()
    await sleep(1300)
    assert.equal(count(EDIT('DIRECTION', id2)), edits, 'over-limit edit not sent')
    await page.getByLabel('문장 수정').fill('상한 안의 문장')
    await until(() => c()[1].editedText === '상한 안의 문장', 'valid edit saved')
    console.log('PASS editedText "" kept (no revert to original), 5,001 chars blocked locally')

    // ---------- 같은 항목 version 충돌(다른 탭) ----------
    const other = await tab()
    await other.goto(BASE + '/questions/start?view=choose')
    await other.getByRole('button', { name: /^방향 1,/ }).click()
    await other.waitForURL(BASE + '/questions/start?view=review')
    const conflictEdits = count(EDIT('DIRECTION', id2))
    await page.getByLabel('문장 수정').fill('다른 탭 뒤의 내 입력')
    await until(() => calls(EDIT('DIRECTION', id2)).at(-1)?.status === 409 && count(EDIT('DIRECTION', id2)) === conflictEdits + 1, '409 on stale version')
    // 다른 탭이 선택을 바꿨으므로 화면은 서버의 선택(방향 1)을 보이고, 방향 2의 입력은 지우지 않고 남겼다고 알린다.
    await page.getByText('방향 2에 저장하지 않은 문장이 있어요.', { exact: false }).waitFor()
    assert.equal(D().selectedCandidateId, c()[0].choiceCandidateId, 'other tab selection kept (no silent overwrite)')
    assert.equal(c()[1].editedText, '상한 안의 문장', 'stale edit not written')
    await other.close()
    await page.getByRole('button', { name: '다른 방향 보기' }).click()
    await page.getByRole('button', { name: /^방향 2,/ }).getByText('저장하지 않은 문장이 있어요').waitFor()
    await page.getByRole('button', { name: /^방향 2,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByText('다른 곳에서 먼저 저장했어요. 최신 저장본과 지금 입력을 비교해 주세요.').waitFor()
    await page.getByText('지금 입력: 다른 탭 뒤의 내 입력').waitFor()
    await page.getByRole('button', { name: '지금 입력으로 저장하기' }).click()
    await until(() => c()[1].editedText === '다른 탭 뒤의 내 입력', 'explicit keep-mine saved on the latest version')
    assert.equal(count(EDIT('DIRECTION', id2)), conflictEdits + 2, 'one resend after rebase (no second 409)')
    console.log('PASS two tabs: 409 VERSION_CONFLICT on edit, other tab selection kept, my input kept and flagged, compare + explicit save on latest')

    // ---------- 이전 입력 보관 후 묶음 교체: 새 묶음에 자동 적용하지 않음 ----------
    await page.goto(BASE + '/questions/start?view=choose')
    await page.getByRole('button', { name: /^방향 2,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    const id2b = c()[1].choiceCandidateId
    fake.hooks[EDIT('DIRECTION', id2b)] = async () => { fx.applyBundle('DIRECTION', 'other-tab'); return false }
    await page.getByLabel('문장 수정').fill('묶음이 바뀌기 전의 문장')
    await page.getByText('이전 후보에서 저장하지 못한 문장이 이 탭에 남아 있어요.', { exact: false }).waitFor()
    delete fake.hooks[EDIT('DIRECTION', id2b)]
    assert.equal(D().generationNo, 2)
    assert.ok(D().candidates.every((x) => x.editedText === null), 'old input not applied to the new bundle')
    await page.getByText('묶음이 바뀌기 전의 문장').first().waitFor()
    await page.getByRole('button', { name: '이 보관 문장 버리기' }).first().click()
    console.log('PASS bundle changed by another tab during edit: 409 → re-read, old unsaved text shown as previous-bundle input, not applied to new candidates')

    // ---------- CANDIDATE_NOT_CURRENT ----------
    await page.goto(BASE + '/questions/start?view=choose')
    await page.getByRole('button', { name: /^방향 1, DIRECTION 2묶음/ }).waitFor()
    fake.hooks[SEL('DIRECTION')] = async ({ route }) => {
      fx.applyBundle('DIRECTION', 'other-tab')
      await route.fulfill({ status: 409, json: { error: { code: 'CANDIDATE_NOT_CURRENT', message: '지금 보이는 후보가 아니에요.', fieldErrors: [], details: {} }, meta: { requestId: 'r', replayed: false } } })
      return true
    }
    const onbCNC = count(ONB)
    await page.getByRole('button', { name: /^방향 1,/ }).click()
    await page.getByText('후보가 새로 바뀌어 고른 방향을 저장하지 않았어요. 최신 상태를 불러왔으니 다시 골라주세요.').waitFor()
    delete fake.hooks[SEL('DIRECTION')]
    assert.ok(count(ONB) > onbCNC, 're-read after CANDIDATE_NOT_CURRENT')
    await page.getByRole('button', { name: /^방향 1, DIRECTION 3묶음/ }).waitFor()
    assert.equal(D().selectedCandidateId, null, 'old-bundle candidate not applied as selection')
    console.log('PASS CANDIDATE_NOT_CURRENT → D-ON-01 re-read, newest bundle shown, no selection from an old bundle')

    // 이후 시나리오의 기준: 후보 선택 + 편집
    await page.getByRole('button', { name: /^방향 1,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('기준 편집 문장')
    await until(() => D().candidates[0].editedText === '기준 편집 문장', 'baseline edit')
    const baseline = () => JSON.stringify([D().generationNo, D().selectedCandidateId, D().candidates.map((x) => [x.choiceCandidateId, x.editedText])])
    const kept = baseline()
    await page.getByRole('button', { name: '다른 방향 보기' }).click()
    await page.waitForURL(BASE + '/questions/start?view=choose')
    async function regenerate() {
      const n = count(GEN('DIRECTION'))
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      const again = page.getByRole('button', { name: '그래도 다시 준비하기' })
      if (await again.isVisible().catch(() => false)) await again.click()
      await until(() => count(GEN('DIRECTION')) === n + 1, 'regenerate POST')
      await dialog(page).waitFor()
      return lastJob()
    }

    // ---------- PENDING 취소: 바로 CANCELLED, 기존 후보·편집·선택 보존 ----------
    const regenerateConfirm = page.getByRole('button', { name: '세 방향 다시 준비' })
    await regenerateConfirm.click()
    await page.getByText('다시 준비하면 지금 세 후보와 후보별로 고친 문장이 새 후보로 바뀌어요.', { exact: false }).waitFor()
    await page.getByRole('button', { name: '그래도 다시 준비하기' }).click()
    await until(() => calls(GEN('DIRECTION')).length >= 2 && fx.jobs.get(lastJob()).status === 'PENDING', 'pending job')
    const pendingJob = lastJob()
    assert.notEqual(calls(GEN('DIRECTION')).at(-1).key, first.key, 'new user action → new key')
    await dialog(page).waitFor()
    const focused = await page.evaluate(() => document.activeElement?.textContent)
    assert.equal(focused, '잠깐 멈추기', 'focus on the dialog action')
    await page.keyboard.press('Escape')
    await until(() => count(CANCEL(pendingJob)) === 1, 'Escape sends cancellation')
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    assert.equal(fx.jobs.get(pendingJob).status, 'CANCELLED')
    assert.equal(baseline(), kept, 'PENDING cancel keeps candidates/edits/selection')
    assert.equal(D().pendingAiJobId, null)
    console.log('PASS PENDING cancel (Escape) → CANCELLED, notice, candidates/edits/selection preserved, new key per action')

    // ---------- RUNNING 취소: cancelRequestedAt만, 종료 때 CANCELLED, 늦은 결과 미적용 ----------
    let job = await regenerate()
    fx.run(job)
    await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
    await page.getByRole('button', { name: '잠깐 멈추기' }).click()
    await page.getByRole('heading', { name: '중단을 요청했어요.' }).waitFor()
    assert.equal(fx.jobs.get(job).status, 'RUNNING', 'RUNNING cancel is only a request')
    const pollsAfterCancel = count(JOB(job))
    await sleep(2300)
    assert.ok(count(JOB(job)) > pollsAfterCancel, 'still polling after cancel request')
    fx.finish(job)
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    assert.equal(fx.jobs.get(job).status, 'CANCELLED')
    assert.equal(baseline(), kept, 'late result after cancel not applied')
    console.log('PASS RUNNING cancel → "중단을 요청했어요" (not final), polling continues, ends CANCELLED, late result not applied')

    // ---------- 취소 요청 실패와 재시도 ----------
    job = await regenerate()
    fake.hooks[CANCEL(job)] = async ({ route }) => { await route.abort('failed'); return true }
    await page.getByRole('button', { name: '잠깐 멈추기' }).click()
    await page.getByText(/중단 요청이 전달됐는지 확인하지 못했어요/).waitFor()
    assert.equal(fx.jobs.get(job).status, 'PENDING', 'failed cancel request not shown as cancelled')
    assert.ok(await dialog(page).isVisible())
    delete fake.hooks[CANCEL(job)]
    await page.getByRole('button', { name: '잠깐 멈추기' }).click()
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    console.log('PASS cancel request failure shown separately, job kept polling, retry cancels')

    // ---------- 취소 요청 뒤 새 생성 + 이전 작업의 늦은 결과 ----------
    const oldJob = await regenerate()
    fx.run(oldJob)
    await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
    await page.getByRole('button', { name: '잠깐 멈추기' }).click()
    await page.getByRole('heading', { name: '중단을 요청했어요.' }).waitFor()
    await until(() => D().pendingAiJobId === null && fake.log.at(-1).pathname === '/api/onboarding', 'pending cleared and re-read')
    await sleep(300)
    await page.getByRole('button', { name: '닫기' }).click()
    const newJob = await regenerate()
    assert.notEqual(newJob, oldJob)
    fx.finish(oldJob)
    await sleep(2500)
    assert.equal(fx.jobs.get(oldJob).status, 'CANCELLED')
    assert.equal(baseline(), kept, 'old job result not applied')
    assert.ok(await dialog(page).isVisible(), 'new job still shown')
    fx.finish(newJob)
    await page.getByRole('button', { name: /^방향 1, DIRECTION 4묶음/ }).waitFor()
    assert.equal(D().generationNo, 4)
    console.log('PASS new generation right after cancel request; late old result ignored; new job applied once')

    // 새 묶음 기준 다시 만들기
    await page.getByRole('button', { name: /^방향 2,/ }).click()
    await page.waitForURL(BASE + '/questions/start?view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('넷째 묶음 편집')
    await until(() => D().candidates[1].editedText === '넷째 묶음 편집', 'edit 4th bundle')
    const kept4 = baseline()
    await page.getByRole('button', { name: '다른 방향 보기' }).click()

    // ---------- 작업 자체의 FAILED ----------
    job = await regenerate()
    fx.fail(job, 'PROVIDER_TIMEOUT')
    await page.getByText('생성 서비스가 제때 응답하지 않아 준비하지 못했어요. 지금 후보는 그대로 있어요.').waitFor()
    assert.equal(baseline(), kept4, 'FAILED keeps candidates/edits/selection')
    const failedKey = calls(GEN('DIRECTION')).at(-1).key
    await page.getByRole('button', { name: '다시 준비해볼게요' }).click()
    await until(() => calls(GEN('DIRECTION')).at(-1).key !== failedKey, 'retry after terminal failure uses a new key')
    job = lastJob()
    // ---------- 입력 근거 변경(SOURCE_CHANGED) ----------
    S.storyAnswers[0].answerText = '다른 탭에서 바꾼 시작 계기'
    S.storyAnswers[0].version = '9'
    fx.finish(job)
    await page.getByText('준비하는 동안 입력이 바뀌었어요. 현재 내용을 덮어쓰지 않았습니다. 새 입력으로 다시 요청해 주세요.').waitFor()
    assert.equal(fx.jobs.get(job).errorCode, 'SOURCE_CHANGED')
    assert.equal(baseline(), kept4, 'SOURCE_CHANGED result not applied')
    await page.getByRole('button', { name: '돌아가기' }).click()
    await page.getByText('앞의 답변이 바뀌었어요. 지금 후보는 이전 답변으로 준비한 것이에요.', { exact: false }).waitFor()
    console.log('PASS job FAILED message (not poll error), retry = new key, SOURCE_CHANGED not applied, candidatesStale notice')

    // ---------- 응답 유실 후 같은 키·같은 본문 재전송 ----------
    const jobsBefore = fx.jobs.size
    fake.hooks[GEN('DIRECTION')] = async ({ route, apply }) => { apply(); await route.abort('failed'); return true }
    await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
    await page.getByRole('button', { name: '그래도 다시 준비하기' }).click()
    await page.getByRole('heading', { name: '요청을 접수하지 못했거나 확인하지 못했어요.' }).waitFor()
    delete fake.hooks[GEN('DIRECTION')]
    await page.getByRole('button', { name: '같은 요청 다시 보내기' }).click()
    await until(() => calls(GEN('DIRECTION')).at(-1).status === 202, 'replayed 202')
    const [lost, resend] = calls(GEN('DIRECTION')).slice(-2)
    assert.equal(resend.key, lost.key, 'same Idempotency-Key')
    assert.deepEqual(resend.body, lost.body, 'same body (expectedVersion)')
    assert.equal(fx.jobs.size, jobsBefore + 1, 'one job only')
    job = lastJob()
    await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
    console.log('PASS lost 202 → same key + same body resend → replayed, one job')

    // ---------- 폴링 통신 오류와 복구 ----------
    let drops = 0
    fake.hooks['GET /api/ai-jobs/:id'] = async ({ route }) => { if (drops >= 2) return false; drops++; await route.abort('failed'); return true }
    await page.getByText(/진행 상태를 확인하지 못했어요/).waitFor({ timeout: 6000 })
    assert.ok(await page.getByRole('heading', { name: '조금만 기다려주세요.' }).isVisible(), 'poll error is not a job failure')
    await until(() => drops === 2, 'two dropped polls', 12000)
    fx.run(job)
    await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor({ timeout: 15000 })
    assert.ok(!await page.getByText(/진행 상태를 확인하지 못했어요/).isVisible(), 'poll error cleared after recovery')
    delete fake.hooks['GET /api/ai-jobs/:id']
    console.log('PASS poll network failure shown as checking (backoff), recovered without failing the job')

    // ---------- 진행 중 새로고침 복원 ----------
    const gens = count(GEN('DIRECTION'))
    await page.reload()
    await dialog(page).waitFor()
    await page.getByText('지금 검토할 내용을 정리하고 있어요.').waitFor()
    const pollsAfterReload = count(JOB(job))
    await sleep(2300)
    assert.ok(count(JOB(job)) > pollsAfterReload, 'polling resumed from pendingAiJobId')
    assert.equal(count(GEN('DIRECTION')), gens, 'no new POST after reload')
    // ---------- 화면 이탈은 취소가 아님(앱 안 이동: 이야기 1 → 방향 선택 → 뒤로) ----------
    await page.goto(BASE + '/questions/start?q=0')
    await page.getByRole('button', { name: '다음으로' }).waitFor()
    await page.evaluate(() => { window.history.pushState({}, '', '/questions/start?view=choose'); window.dispatchEvent(new PopStateEvent('popstate')) })
    await dialog(page).waitFor()
    await page.goBack()
    await page.waitForURL(BASE + '/questions/start?q=0')
    assert.ok(!await dialog(page).isVisible(), 'dialog gone after leaving')
    const awayPolls = count(JOB(job))
    fx.finish(job)
    await sleep(2500)
    assert.ok(count(JOB(job)) > awayPolls, 'polling continued while away')
    assert.equal(count(CANCEL(job)), 0, 'leaving is not cancellation')
    assert.equal(fx.jobs.get(job).status, 'SUCCEEDED')
    await page.goForward()
    await page.waitForURL(BASE + '/questions/start?view=choose')
    await page.getByRole('button', { name: /^방향 1, DIRECTION 5묶음/ }).waitFor()
    assert.ok(!await dialog(page).isVisible(), 'finished while away: no dialog on return')
    console.log('PASS reload restores the job from pendingAiJobId (no new POST); leaving keeps polling, result shown on return')

    // ---------- 429 Retry-After ----------
    fx.control.rateLimitNext = 2
    await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
    await page.getByText('새 후보 요청이 잠시 많아 접수하지 않았어요. 2초 뒤에 다시 요청할 수 있어요.').waitFor()
    const resendBtn = page.getByRole('button', { name: '같은 요청 다시 보내기' })
    assert.ok(await resendBtn.isDisabled(), 'retry disabled until Retry-After')
    await until(async () => !await resendBtn.isDisabled(), 'enabled after 2s', 4000)
    const limited = calls(GEN('DIRECTION')).at(-1)
    await resendBtn.click()
    await until(() => calls(GEN('DIRECTION')).at(-1).status === 202, 'accepted after wait')
    assert.equal(calls(GEN('DIRECTION')).at(-1).key, limited.key)
    job = lastJob()
    await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
    await page.keyboard.press('Escape')
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    console.log('PASS 429 AI_RATE_LIMITED with Retry-After: resend disabled until wait, then same key accepted')

    // ---------- 다른 탭이 만든 작업: version 409 → D-ON-01의 pendingAiJobId로 그 작업을 보여줌 ----------
    const foreign = fake.handle('POST', '/api/onboarding/choice-items/DIRECTION/generations', { expectedVersion: D().version }, { 'idempotency-key': 'other-tab-key-000000001' })
    const foreignId = foreign.json.data.aiJobId
    const jobsBeforeForeign = fx.jobs.size
    await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
    await until(() => calls(GEN('DIRECTION')).at(-1).status === 409, 'stale version 409')
    await until(() => count(JOB(foreignId)) >= 1, 'polls the other tab job from pendingAiJobId')
    await dialog(page).waitFor()
    assert.equal(fx.jobs.size, jobsBeforeForeign, 'no extra job created by this tab')
    await page.getByRole('button', { name: '잠깐 멈추기' }).click()
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    // ---------- AI_JOB_IN_PROGRESS(details.aiJobId) ----------
    let inProgress = null
    fake.hooks[GEN('DIRECTION')] = async ({ route }) => {
      inProgress = fake.handle('POST', '/api/onboarding/choice-items/DIRECTION/generations', { expectedVersion: D().version }, { 'idempotency-key': 'other-tab-key-000000002' }).json.data.aiJobId
      await route.fulfill({ status: 409, json: { error: { code: 'AI_JOB_IN_PROGRESS', message: '이미 준비 중인 작업이 있어요.', fieldErrors: [], details: { aiJobId: inProgress } }, meta: { requestId: 'r', replayed: false } } })
      return true
    }
    await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
    await until(() => inProgress && count(JOB(inProgress)) >= 1, 'polls the job named by details.aiJobId')
    delete fake.hooks[GEN('DIRECTION')]
    await dialog(page).waitFor()
    await page.getByRole('button', { name: '잠깐 멈추기' }).click()
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    console.log('PASS other-tab job found via 409 → D-ON-01 pendingAiJobId; AI_JOB_IN_PROGRESS → details.aiJobId tracked; no invented job')

    // ---------- 브랜드: 자동 준비 한 번(StrictMode·재방문), 디자인 미리보기 ----------
    fx.approve('DIRECTION')
    S.checkpoints[1].status = 'ACCEPTED'
    S.progress.brandIntroSeen = true
    await page.goto(BASE + '/questions/brand?item=0')
    await until(() => count(GEN('BRAND_MISSION')) === 1, 'auto generation once')
    await dialog(page).waitFor()
    await sleep(1500)
    assert.equal(count(GEN('BRAND_MISSION')), 1, 'StrictMode/effects did not duplicate the auto POST')
    await page.keyboard.press('Escape')
    await page.getByText('준비를 멈췄어요. 지금 후보와 고친 문장·선택은 그대로예요.').waitFor()
    await page.getByRole('button', { name: '안내 다시 보기' }).click()
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '다음 글 →' }).click()
    await page.getByRole('button', { name: '브랜드 정리로 돌아가기' }).click()
    await page.waitForURL(/\/questions\/brand\?item=0$/)
    await sleep(1500)
    assert.equal(count(GEN('BRAND_MISSION')), 1, 'no auto re-generation after cancel in this tab')
    await page.getByRole('button', { name: '세 방향 준비하기' }).click()
    await until(() => count(GEN('BRAND_MISSION')) === 2, 'manual prepare')
    fx.finish(lastJob())
    await page.waitForURL(BASE + '/questions/brand?item=0&view=choose')
    await page.getByRole('button', { name: /^방향 1, BRAND_MISSION 1묶음/ }).waitFor()
    // 선행 조건 미충족(422)은 페이지 안내로
    fx.control.prerequisiteFail = 'BRAND_MISSION'
    await page.getByRole('button', { name: '다른 방향 다시 보기' }).click()
    await page.getByText('새 후보를 요청하지 못했어요. 앞 단계를 먼저 마쳐 주세요.').waitFor()
    fx.control.prerequisiteFail = null
    console.log('PASS brand auto-prepare exactly once (StrictMode), no auto retry after cancel, manual prepare applied, 422 shown on page')

    for (let i = 1; i < 8; i++) fx.approve(S.choiceItems[i].itemKey)
    fx.control.productsReady = true
    S.checkpoints[2].status = 'ACCEPTED'
    S.checkpoints[3].status = 'ACCEPTED'
    await page.goto(BASE + '/questions/design?item=0')
    await until(() => count(GEN('DESIGN_PALETTE')) === 1, 'design auto generation')
    fx.finish(lastJob())
    await page.waitForURL(BASE + '/questions/design?item=0&view=choose')
    await page.locator('[aria-label="색 조합 #818E88, #30302C, #000C00, #FFFFFF"]').first().waitFor()
    // 키보드: 대화상자가 닫히며 초점을 돌려준 뒤, 후보 버튼에 초점을 두고 Enter로 선택
    await until(() => page.evaluate(() => !document.querySelector('dialog[open]')), 'dialog closed')
    await sleep(200)
    await page.getByRole('button', { name: /^방향 2,/ }).focus()
    await page.keyboard.press('Enter')
    await page.waitForURL(BASE + '/questions/design?item=0&view=review')
    assert.equal(fake.item('DESIGN_PALETTE').selectedCandidateId, fake.item('DESIGN_PALETTE').candidates[1].choiceCandidateId)
    console.log('PASS design auto-prepare, palette preview from server attributes, keyboard selection')

    // ---------- 범위 밖 API·브라우저 시연 자료 ----------
    const writes = fake.log.filter((e) => e.method !== 'GET').map((e) => e.method + ' ' + e.pathname)
    assert.ok(!writes.some((w) => /approval|checkpoints|products|work-projects|results/.test(w)), 'no D-CH-05/D-CP/product/work/result calls')
    assert.ok(!touches.some((t) => /setItem|removeItem|clear|deleteDatabase/.test(t)), 'no writes to browser demo storage: ' + touches.join(','))
    const checker = await context.newPage()
    await checker.goto(BASE + '/depth-symbol.svg')
    assert.deepEqual(await storageSnapshot(checker), before, 'browser demo data unchanged')
    await checker.close()
    assert.deepEqual(errors, [], 'no page errors')
    console.log('PASS no out-of-scope API calls, browser demo storage untouched, no page errors')
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exit(1) })
