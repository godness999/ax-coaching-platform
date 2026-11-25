// ③ 실서버 브랜드·디자인 후보 검증: 브라우저 → Vite → Spring Boot(mock 제공자) → 격리 MySQL(ax_coaching_isolated_test).
// 선행 상태는 문서의 실제 서버 API로만 만든다(하네스, UI 범위 밖): 작가 소개, ABOUT·START·BRAND·PRODUCTS 정리 확인(D-CP, ④ API),
// 앞 항목 생성·선택·확정(D-CH-02/03/05), 상품 초안(D-PD-02). 가드를 끄거나 가짜 완료 응답을 쓰지 않는다.
// 앱 화면으로 검증: BRAND_MISSION(브랜드 대표: 자동 준비·선택·편집·새로고침), DESIGN_PALETTE(디자인 대표: 같은 흐름 + 색 미리보기),
// 그리고 구조가 다른 디자인 속성 4종(TYPOGRAPHY typeFamily, LOGO symbol+공방 이름, FORMAT ratioPreview, STYLE style)의 후보 미리보기.
// 서버: --ai.provider=mock --ai.mock-delay=PT3S --ai.rate-limit=50 (초기화 직후)
// PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node live-brand-design.cjs --isolated
const assert = require('node:assert/strict')
const crypto = require('node:crypto')
const { BASE, launch, open } = require('../management-layout/lib.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 20000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(150)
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
const BRAND = ['BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL']
const DESIGN = ['DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE']

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  const browser = await launch()
  try {
    const { page } = await open(browser)
    page.setDefaultTimeout(20000)
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    const app = []
    page.on('request', (r) => { if (r.url().includes('/api/') && !r.headers()['x-verify-harness']) app.push({ method: r.method(), path: new URL(r.url()).pathname, key: r.headers()['idempotency-key'], body: r.postData() }) })
    page.on('response', (res) => { const e = app.find((x) => !x.status && x.path === new URL(res.url()).pathname && x.method === res.request().method()); if (e) e.status = res.status() })
    await page.goto(BASE + '/depth-symbol.svg')
    const state = async () => (await api(page, 'GET', '/api/onboarding')).body.data
    const item = async (key) => (await state()).choiceItems.find((i) => i.itemKey === key)
    const job = async (id) => (await api(page, 'GET', '/api/ai-jobs/' + id)).body.data
    const dialog = page.locator('dialog[open]')

    // ---------- 하네스 선행 상태 ----------
    const s0 = await state()
    assert.ok(s0.profile.version === '0' && s0.choiceItems.every((i) => i.version === '0'), 'refusing to run: not a freshly initialized isolated schema')
    let r = await api(page, 'PATCH', '/api/creator-profile', { expectedVersion: '0', creatorName: '실서버 작가', workField: '칠보 공예', workshopName: '실서버 공방',
      representativeWorks: '칠보 브로치와 반지', productionMethod: '구리판에 유약을 올려 굽습니다' })
    assert.equal(r.status, 200)
    async function acceptStage(stage) {
      r = await api(page, 'POST', '/api/onboarding/checkpoints/' + stage + '/build')
      assert.equal(r.status, 200, stage + ' build ' + JSON.stringify(r.body.error ?? ''))
      r = await api(page, 'POST', '/api/onboarding/checkpoints/' + stage + '/acceptance', { expectedVersion: r.body.data.checkpoint.version, inputHash: r.body.data.checkpoint.inputHash })
      assert.equal(r.status, 200, stage + ' accept')
    }
    await acceptStage('ABOUT')
    const answers = ['처음 배운 날의 기억이 남아 있어요', '좋은 재료만 쓰고 끝까지 다듬어요', '선물을 고르는 분들이 많이 찾아요', '차분하고 정돈된', '12']
    for (const [i, key] of ['ORIGIN', 'PRINCIPLE', 'CUSTOMER', 'IMPRESSION', 'MONTHLY_GOAL'].entries()) {
      r = await api(page, 'PATCH', '/api/onboarding/story-answers/' + key, { expectedVersion: '0', answerText: answers[i] })
      await api(page, 'POST', '/api/onboarding/story-answers/' + key + '/summary', { expectedVersion: r.body.data.storyAnswer.version })
    }
    // 항목 하나를 실제 서버 작업으로 생성 → 첫 후보 선택 → 확정(하네스)
    async function generate(key) {
      const it = await item(key)
      r = await api(page, 'POST', '/api/onboarding/choice-items/' + key + '/generations', { expectedVersion: it.version }, { 'Idempotency-Key': crypto.randomUUID() })
      assert.equal(r.status, 202, key + ' generation ' + JSON.stringify(r.body.error ?? ''))
      const id = r.body.data.aiJobId
      await until(async () => (await job(id)).status === 'SUCCEEDED', key + ' job succeeded')
      return item(key)
    }
    async function approve(key, pick = 0) {
      let it = await item(key)
      if (it.selectedCandidateId === null) {
        r = await api(page, 'PUT', '/api/onboarding/choice-items/' + key + '/selection', { expectedVersion: it.version, candidateId: it.candidates[pick].choiceCandidateId })
        assert.equal(r.status, 200)
        it = r.body.data.choiceItem
      }
      r = await api(page, 'POST', '/api/onboarding/choice-items/' + key + '/approval', { expectedVersion: it.version })
      assert.equal(r.status, 200, key + ' approval ' + JSON.stringify(r.body.error ?? ''))
    }
    await generate('DIRECTION')
    await approve('DIRECTION')
    await acceptStage('START')
    r = await api(page, 'PUT', '/api/onboarding/progress', { brandIntroSeen: true })
    assert.equal(r.status, 200)

    // ---------- 브랜드 대표 항목(BRAND_MISSION): 앱에서 자동 준비 → 202 → 종료 → 후보 3안 → 선택 → 편집 → 새로고침 ----------
    await page.goto(BASE + '/questions/brand?item=0')
    await dialog.waitFor()
    await page.waitForURL(BASE + '/questions/brand?item=0&view=choose', { timeout: 30000 })
    const gen = app.filter((e) => e.method === 'POST' && /BRAND_MISSION\/generations$/.test(e.path))
    assert.equal(gen.length, 1, 'auto prepare once')
    assert.equal(gen[0].status, 202)
    let mission = await item('BRAND_MISSION')
    assert.deepEqual([mission.generationNo, mission.candidates.length, mission.pendingAiJobId], [1, 3, null])
    assert.ok(mission.candidates.every((c) => c.attributes === null), 'brand candidates have no design attributes')
    for (const c of mission.candidates) await page.getByRole('button', { name: new RegExp('^방향 ' + (c.candidateNo + 1) + ', ' + c.title) }).waitFor()
    await page.getByRole('button', { name: /^방향 2,/ }).click()
    await page.waitForURL(BASE + '/questions/brand?item=0&view=review')
    assert.equal((await item('BRAND_MISSION')).selectedCandidateId, mission.candidates[1].choiceCandidateId)
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('실서버에서 고친 브랜드의 약속 문장')
    await until(async () => (await item('BRAND_MISSION')).candidates[1].editedText === '실서버에서 고친 브랜드의 약속 문장', 'brand edit saved')
    await page.reload()
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    assert.equal(await page.getByLabel('문장 수정').inputValue(), '실서버에서 고친 브랜드의 약속 문장')
    mission = await item('BRAND_MISSION')
    assert.equal(mission.text, '실서버에서 고친 브랜드의 약속 문장')
    console.log('PASS live brand BRAND_MISSION: auto prepare 202 → SUCCEEDED → 3 candidates (no attributes) → select → edit saved → kept after reload')

    // 나머지 브랜드 항목은 하네스로 생성·확정(앞 항목 확정이 다음 항목의 선행 조건)
    await approve('BRAND_MISSION')
    for (const key of BRAND.slice(1)) { await generate(key); await approve(key) }
    await page.goto(BASE + '/questions/brand?item=6&view=choose')
    const visual = await item('BRAND_VISUAL')
    await page.getByRole('button', { name: new RegExp('^방향 1, ' + visual.candidates[0].title) }).waitFor()
    await acceptStage('BRAND')
    r = await api(page, 'POST', '/api/products', { name: '칠보 브로치', material: '구리·유약', price: '30000' }, { 'Idempotency-Key': crypto.randomUUID() })
    assert.equal(r.status, 201, 'product ' + JSON.stringify(r.body.error ?? ''))
    await acceptStage('PRODUCTS')
    console.log('PASS live brand items 2~7 generated/approved via server API; last item (BRAND_VISUAL) candidates shown; BRAND/PRODUCTS accepted')

    // ---------- 디자인 대표 항목(DESIGN_PALETTE): 자동 준비 → 색 미리보기 → 선택 → 편집 → 새로고침 ----------
    await page.goto(BASE + '/questions/design?item=0')
    await dialog.waitFor()
    await page.waitForURL(BASE + '/questions/design?item=0&view=choose', { timeout: 30000 })
    const dgen = app.filter((e) => e.method === 'POST' && /DESIGN_PALETTE\/generations$/.test(e.path))
    assert.deepEqual(dgen.map((e) => e.status), [202])
    let palette = await item('DESIGN_PALETTE')
    assert.deepEqual([palette.generationNo, palette.candidates.length], [1, 3])
    for (const c of palette.candidates) {
      assert.ok(Array.isArray(c.attributes?.swatches) && c.attributes.swatches.length === 4)
      await page.locator(`[aria-label="색 조합 ${c.attributes.swatches.join(', ')}"]`).waitFor()
    }
    await page.getByRole('button', { name: /^방향 3,/ }).click()
    await page.waitForURL(BASE + '/questions/design?item=0&view=review')
    await page.locator(`[aria-label="색 조합 ${palette.candidates[2].attributes.swatches.join(', ')}"]`).waitFor()
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('주색은 차분한 갈색으로 씁니다')
    await until(async () => (await item('DESIGN_PALETTE')).candidates[2].editedText === '주색은 차분한 갈색으로 씁니다', 'design edit saved')
    await page.reload()
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    assert.equal(await page.getByLabel('문장 수정').inputValue(), '주색은 차분한 갈색으로 씁니다')
    await page.locator(`[aria-label="색 조합 ${palette.candidates[2].attributes.swatches.join(', ')}"]`).waitFor()
    palette = await item('DESIGN_PALETTE')
    assert.equal(palette.selectedCandidateId, palette.candidates[2].choiceCandidateId)
    console.log('PASS live design DESIGN_PALETTE: auto prepare 202 → SUCCEEDED → 3 candidates with swatches → previews → select → edit saved → kept after reload')

    // ---------- 구조가 다른 디자인 속성: 서버 후보 → 앱 미리보기 ----------
    await approve('DESIGN_PALETTE', 2)
    const checks = {
      DESIGN_TYPOGRAPHY: async (c) => { assert.ok(['sans', 'bold', 'serif'].includes(c.attributes.typeFamily)); await page.locator(`[data-family="${c.attributes.typeFamily}"]`).waitFor(); await page.getByText(c.attributes.typeDetail, { exact: true }).first().waitFor() },
      DESIGN_LOGO: async (c) => { assert.ok(c.attributes.symbol); await page.locator(`[aria-label="${c.title} 기본 도형 심벌 예시"]`).waitFor() },
      DESIGN_FORMAT: async (c) => { assert.ok(Number.isInteger(c.attributes.layout)); await page.locator(`[aria-label="${c.attributes.ratioPreview} 배치 예시"]`).waitFor() },
      DESIGN_STYLE: async (c) => { await page.getByText(`간격 ${c.attributes.style.gap}px · 여백 ${c.attributes.style.padding}px`).waitFor() },
    }
    for (const [i, key] of DESIGN.entries()) {
      if (i === 0) continue
      const it = await generate(key)
      await page.goto(BASE + '/questions/design?item=' + i + '&view=choose')
      for (const c of it.candidates) await checks[key](c)
      if (key === 'DESIGN_LOGO') assert.ok(it.candidates.some((c) => c.originalText.includes('실서버 공방')), 'logo text uses the saved workshop name')
      if (i < DESIGN.length - 1) await approve(key)
    }
    console.log('PASS live design attributes typeFamily/symbol/ratioPreview/style rendered for TYPOGRAPHY, LOGO, FORMAT, STYLE')

    const writes = app.filter((e) => e.method !== 'GET').map((e) => e.method + ' ' + e.path)
    assert.ok(!writes.some((w) => /approval|checkpoints|\/api\/products|work-projects/.test(w)), 'app sent no D-CH-05/D-CP/product/work writes: ' + writes.join(','))
    assert.deepEqual(errors, [])
    console.log('PASS live app sent only D-CH-02~04/D-AI/D-ON writes (approvals/checkpoints/product were harness-only), no page errors')
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exitCode = 1 })
