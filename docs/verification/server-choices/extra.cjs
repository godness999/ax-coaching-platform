// ③ 추가 모의 HTTP 검증(실제 서버 아님): 768·390·320px에서 후보 선택·편집·작업 대화상자의 가로 넘침과 조작,
// 실서버에서 만들기 어려운 작업 실패 코드(WORKER_INTERRUPTED·QUEUE_EXPIRED 등)의 표시와 '다시 준비' 복구.
// With Vite running: PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node extra.cjs
const assert = require('node:assert/strict')
const { BASE, launch } = require('../management-layout/lib.cjs')
const { createChoiceFake } = require('./fake.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 10000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(40)
  }
  assert.fail('timeout: ' + message)
}
const failures = {
  WORKER_INTERRUPTED: '서버 작업이 중간에 멈춰 결과를 적용하지 않았어요.',
  QUEUE_EXPIRED: '대기 시간이 지나 준비를 시작하지 못했어요.',
  RESULT_SAVE_FAILED: '준비한 결과를 저장하지 못했어요.',
  INVALID_AI_OUTPUT: '준비한 결과의 형식이 맞지 않아 적용하지 않았어요.',
  PROVIDER_UNAVAILABLE: '생성 서비스를 쓸 수 없어 준비하지 못했어요.',
  PROVIDER_RATE_LIMITED: '생성 서비스의 요청 한도에 걸려 준비하지 못했어요.',
  SOMETHING_NEW: '결과를 가져오지 못했어요. 지금 후보와 고친 문장·선택은 그대로 있어요.',
}

function prepared() {
  const fake = createChoiceFake()
  const S = fake.state
  Object.assign(S.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '아주 긴 이름을 가진 검증용 공방 이름 예시', version: '1' })
  S.checkpoints[0].status = 'ACCEPTED'
  S.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))
  fake.fx.applyBundle('DIRECTION')
  return fake
}

// 가로 넘침 없음 + 주어진 요소가 화면 폭 안에 있고 눌릴 수 있음
async function fits(page, width, locators, where) {
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
  assert.ok(overflow <= 0, `${where} @${width}px: horizontal overflow ${overflow}px`)
  for (const locator of locators) {
    const box = await locator.boundingBox()
    assert.ok(box && box.x >= 0 && box.x + box.width <= width + 0.5, `${where} @${width}px: ${await locator.innerText().catch(() => '?')} outside viewport ${JSON.stringify(box)}`)
    if (await locator.isEnabled()) await locator.click({ trial: true }) // 비활성 버튼(④ 확정)은 위치만 본다
  }
}

async function main() {
  const browser = await launch()
  const errors = []
  try {
    for (const width of [768, 390, 320]) {
      const fake = prepared()
      const context = await browser.newContext({ viewport: { width, height: 800 } })
      await context.route(BASE + '/api/**', fake.route)
      const page = await context.newPage()
      page.setDefaultTimeout(10000)
      page.on('pageerror', (e) => errors.push(e.message))
      const D = () => fake.item('DIRECTION')
      await page.goto(BASE + '/questions/start?view=choose')
      const first = page.getByRole('button', { name: /^방향 1,/ })
      await first.waitFor()
      await fits(page, width, [first, page.getByRole('button', { name: /^방향 3,/ }), page.getByRole('button', { name: '세 방향 다시 준비' }), page.getByRole('button', { name: '이전으로' })], 'choose')
      await first.click()
      await page.waitForURL(BASE + '/questions/start?view=review')
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      await page.getByLabel('문장 수정').fill('좁은 화면에서 고친 아주 긴 문장입니다. '.repeat(6))
      await until(() => D().candidates[0].editedText?.startsWith('좁은 화면에서'), 'edit saved')
      await fits(page, width, [page.getByLabel('문장 수정'), page.getByRole('button', { name: '다른 방향 보기' }), page.getByRole('button', { name: '이 방향으로 이어갈게요' })], 'review')
      await page.getByRole('button', { name: '다른 방향 보기' }).click()

      // 작업 대화상자(진행 중) — 키보드로 열고 버튼이 화면 안에 있는지
      await page.getByRole('button', { name: '세 방향 다시 준비' }).click()
      await page.getByRole('button', { name: '그래도 다시 준비하기' }).click()
      const dialog = page.locator('dialog[open]')
      await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
      await fits(page, width, [dialog, page.getByRole('button', { name: '잠깐 멈추기' })], 'running dialog')
      const kept = JSON.stringify(D().candidates.map((c) => [c.choiceCandidateId, c.editedText]))

      // 실패 코드마다: 안내 → '다시 준비해볼게요'(새 키) → 다음 실패. 마지막은 '돌아가기'.
      const codes = width === 768 ? Object.keys(failures) : ['WORKER_INTERRUPTED', 'QUEUE_EXPIRED']
      for (const [n, code] of codes.entries()) {
        const id = String(Math.max(...[...fake.fx.jobs.keys()].map(Number)))
        fake.fx.fail(id, code)
        await page.getByText(failures[code]).waitFor()
        assert.equal(await page.locator('#job-title').innerText(), '잠시 멈췄어요. 다시 준비해 볼까요?')
        assert.equal(JSON.stringify(D().candidates.map((c) => [c.choiceCandidateId, c.editedText])), kept, code + ' kept candidates/edits')
        if (n === 0) await fits(page, width, [dialog, page.getByRole('button', { name: '다시 준비해볼게요' }), page.getByRole('button', { name: '돌아가기' })], 'failed dialog')
        if (n < codes.length - 1) {
          const keys = fake.calls('POST /api/onboarding/choice-items/DIRECTION/generations').map((e) => e.key)
          await page.getByRole('button', { name: '다시 준비해볼게요' }).click()
          await until(() => fake.calls('POST /api/onboarding/choice-items/DIRECTION/generations').length === keys.length + 1, 'retry POST')
          assert.ok(!keys.includes(fake.calls('POST /api/onboarding/choice-items/DIRECTION/generations').at(-1).key), 'retry after a finished failure uses a new key')
          await page.getByText('요청을 접수했어요. 차례가 되면 준비를 시작해요.').waitFor()
        }
      }
      await page.getByRole('button', { name: '돌아가기' }).click()
      await dialog.waitFor({ state: 'detached' })
      assert.equal(D().pendingAiJobId, null)
      await fits(page, width, [page.getByRole('button', { name: /^방향 1,/ })], 'after failure')
      const writes = fake.log.filter((e) => e.method !== 'GET').map((e) => e.pathname)
      assert.ok(!writes.some((w) => /approval|checkpoints|products|work-projects|results/.test(w)), 'no later-unit APIs')
      console.log(`PASS ${width}px: choose/review/edit and running/failed dialogs fit with no horizontal overflow; ${codes.join(', ')} shown, candidates kept, retry = new key`)
      await context.close()
    }
    assert.deepEqual(errors, [])
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exitCode = 1 })
