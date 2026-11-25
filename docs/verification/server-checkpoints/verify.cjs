// ④ 정리·확정 — 모의 HTTP 검증(실제 서버 아님). fake.cjs가 D-CH-05·D-CP-01·D-CP-02를 API 계약대로 처리하고, 이 스크립트가 시점(응답 유실·충돌·재조회 실패)을 만든다.
// 시나리오마다 새 fake와 새 브라우저 컨텍스트를 쓴다. 실행(Vite 실행 중): PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 node verify.cjs [시나리오 이름…]
const assert = require('node:assert/strict')
const { BASE, launch } = require('../management-layout/lib.cjs')
const { createCheckpointFake } = require('./fake.cjs')

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))
async function until(check, message, timeout = 9000) {
  const end = Date.now() + timeout
  while (Date.now() < end) {
    if (await check()) return
    await sleep(40)
  }
  assert.fail('timeout: ' + message)
}
const CP = (stage, kind) => 'POST /api/onboarding/checkpoints/' + stage + '/' + kind
const APPROVE = (key) => 'POST /api/onboarding/choice-items/' + key + '/approval'
const EDIT = (key, id) => 'PUT /api/onboarding/choice-items/' + key + '/candidates/' + id + '/edit'
const ONB = 'GET /api/onboarding'
const BRAND_KEYS = ['BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL']
const lost = (apply) => async ({ route, entry }) => { if (apply) { const result = apply(); entry.status = result.status } await route.abort('failed'); return true }

// ---- 서버 상태 준비(화면 밖: 이전 단계가 끝난 서버) ----
function aboutReady() {
  const fake = createCheckpointFake()
  Object.assign(fake.state.profile, { creatorName: '검증 작가', workField: '검증 공예', workshopName: '검증 공방', version: '1' })
  return fake
}
function acceptStage(fake, key) {
  const built = fake.build(key).json.data.checkpoint
  const r = fake.accept(key, { expectedVersion: built.version, inputHash: built.inputHash })
  assert.equal(r.status, 200, 'harness accept ' + key)
}
function startReady({ direction = 'selected' } = {}) {
  const fake = aboutReady()
  acceptStage(fake, 'ABOUT')
  fake.state.storyAnswers.forEach((a, i) => Object.assign(a, { answerText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, summaryText: i === 4 ? '10' : '검증용 이야기 답변 ' + i, version: '1' }))
  fake.fx.applyBundle('DIRECTION')
  const d = fake.item('DIRECTION')
  if (direction) d.selectedCandidateId = d.candidates[0].choiceCandidateId
  fake.fx.touch('DIRECTION')
  fake.derive()
  return fake
}
function approvedStart() {
  const fake = startReady()
  fake.fx.approve('DIRECTION')
  return fake
}
function brandReady({ approved = 6 } = {}) {
  const fake = startReady()
  fake.fx.approve('DIRECTION')
  acceptStage(fake, 'START')
  fake.state.progress.brandIntroSeen = true
  BRAND_KEYS.forEach((key, i) => {
    if (i < approved) fake.fx.approve(key)
    else { fake.fx.applyBundle(key); const it = fake.item(key); if (i === approved) { it.selectedCandidateId = it.candidates[0].choiceCandidateId; fake.fx.touch(key) } }
  })
  fake.derive()
  return fake
}

async function session(browser, fake, width = 1280) {
  const context = await browser.newContext({ viewport: { width, height: 860 } })
  await context.route(BASE + '/api/**', fake.route)
  const page = await context.newPage()
  page.setDefaultTimeout(9000)
  const errors = []
  const dialogs = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.on('dialog', (d) => { dialogs.push(d.message()); d.dismiss() })
  return { context, page, errors, dialogs }
}
const here = (page) => { const u = new URL(page.url()); return u.pathname + u.search }
const text = async (page) => (await page.locator('main').innerText()).replace(/\s+/g, ' ')
// React Router v7은 URL을 먼저 바꾸고(pushState) 새 화면은 transition으로 나중에 그린다. URL 변경만 기다리고 본문을 읽으면
// 떠나기 전 화면을 읽을 수 있다(진단: HEAD 9/30, ⑤ 작업본 8/30회. 안내는 60회 모두 URL 변경 13~20ms 뒤 표시).
// 그래서 이동 전 화면의 제목(h1)을 기억했다가 그 제목이 사라진 뒤(새 위치가 그려진 뒤)에 읽는다. 단언 내용은 바꾸지 않는다.
const titleOf = (page) => page.locator('main h1').first().innerText()
const left = (page, title) => page.getByRole('heading', { level: 1, name: title, exact: true }).waitFor({ state: 'detached' })
const NEXT = { about: '처음 이야기로', start: '브랜드 정리로' }

const scenarios = {
  // 만들기는 진입에서 한 번만, 확인은 본 정리의 해시·version으로, 성공 뒤에만 다음 단계로
  async 'about-build-accept'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('heading', { name: '작가님은 이런 작업을 하시네요.' }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 1, 'one build')
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 0, 'no automatic accept')
    assert.match(await text(page), /검증 작가 · 검증 공예/)
    const built = { ...fake.stageRow('ABOUT') }
    const from = await titleOf(page)
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.waitForURL(/\/questions\/start/)
    await left(page, from)
    const [accept] = fake.calls(CP('ABOUT', 'acceptance'))
    assert.deepEqual(accept.body, { expectedVersion: built.version, inputHash: built.inputHash }, 'the version and hash of the checkpoint the user saw')
    assert.equal(fake.stageRow('ABOUT').status, 'ACCEPTED')
    // 확인 응답 뒤 D-ON-01을 다시 읽었다.
    const log = fake.log.map((e) => e.method + ' ' + e.pathname)
    assert.ok(log.slice(log.indexOf(CP('ABOUT', 'acceptance'))).includes(ONB), 're-read after accept')
    assert.match(await text(page), /작가님 소개 정리 문서’ 버전 1이 기록됐어요/)
    // 이미 확인한 정리: 다시 만들지도, 다시 확인하지도 않는다.
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByText('확인 완료').waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 1)
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.waitForURL(/\/questions\/start/)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1, 'no repeated accept for an accepted checkpoint')
  },

  // 정리를 본 사이 입력이 바뀜: 오래된 정리는 확인되지 않고, 최신 정리를 만들어 다시 확인받는다(자동 확인 없음)
  async 'input-changed'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    const oldHash = fake.stageRow('ABOUT').inputHash
    fake.state.profile.workField = '바뀐 작업 분야'
    fake.state.profile.version = String(BigInt(fake.state.profile.version) + 1n)
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.getByText(/오래된 정리가 되어 확인하지 않았어요/).waitFor()
    await until(() => fake.calls(CP('ABOUT', 'build')).length === 2, 'rebuilt once')
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance'))[0].body.inputHash, oldHash, 'the hash the user saw')
    assert.equal(fake.stageRow('ABOUT').acceptedAt, null, 'new content is not auto-accepted')
    assert.match(await text(page), /검증 작가 · 바뀐 작업 분야/)
    assert.equal(here(page), '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.waitForURL(/\/questions\/start/)
    const accepts = fake.calls(CP('ABOUT', 'acceptance'))
    assert.equal(accepts.length, 2)
    assert.equal(accepts[1].body.inputHash, fake.stageRow('ABOUT').inputHash)
    assert.notEqual(accepts[1].body.inputHash, oldHash)
  },

  // 확인했던 정리가 입력 변경으로 NEEDS_RECHECK: 진입하면 다시 만들고, 이전 내용을 최신 확정으로 보이지 않는다
  async 'needs-recheck-entry'({ page, fake }) {
    acceptStage(fake, 'ABOUT')
    fake.state.profile.workField = '나중에 바뀐 분야'
    fake.state.profile.version = '2'
    fake.derive()
    assert.equal(fake.stageRow('ABOUT').status, 'NEEDS_RECHECK')
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 1)
    const body = await text(page)
    assert.match(body, /나중에 바뀐 분야/)
    assert.doesNotMatch(body, /검증 공예/)
    assert.doesNotMatch(body, /확인 완료/)
    assert.equal(fake.stageRow('ABOUT').acceptedAt, null)
  },

  // 확인 응답을 못 받았지만 서버에는 반영됨: 다시 보내지 않고 재조회로 확인해 이동
  async 'accept-lost-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    fake.hooks[CP('ABOUT', 'acceptance')] = lost(() => fake.handleMine('POST', '/api/onboarding/checkpoints/ABOUT/acceptance', fake.log.at(-1).body))
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.waitForURL(/\/questions\/start/)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1, 'no blind resend')
    assert.equal(fake.stageRow('ABOUT').status, 'ACCEPTED')
  },

  // 확인 응답을 못 받았고 서버에도 반영되지 않음: 이동하지 않고, 사용자가 다시 누르면 보낸다
  async 'accept-lost-not-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    fake.hooks[CP('ABOUT', 'acceptance')] = lost(null)
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.getByText(/확인하지 못했어요. 정리는 그대로예요/).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1)
    assert.equal(here(page), '/questions/checkpoint/about')
    assert.equal(fake.stageRow('ABOUT').acceptedAt, null)
    delete fake.hooks[CP('ABOUT', 'acceptance')]
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.waitForURL(/\/questions\/start/)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 2)
  },

  // 다른 탭에서 정리가 먼저 바뀜(version 충돌): 최신 정리를 불러오되 자동으로 다시 보내지 않는다
  async 'version-conflict'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    fake.stageRow('ABOUT').version = String(BigInt(fake.stageRow('ABOUT').version) + 5n)
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.getByText(/다른 곳에서 이 정리가 먼저 바뀌어 확인하지 않았어요/).waitFor()
    await sleep(400)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1, 'no automatic resend with the latest version')
    assert.equal(fake.stageRow('ABOUT').acceptedAt, null)
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.waitForURL(/\/questions\/start/)
    const accepts = fake.calls(CP('ABOUT', 'acceptance'))
    assert.equal(accepts.length, 2)
    assert.equal(accepts[1].body.expectedVersion, String(BigInt(fake.stageRow('ABOUT').version) - 1n), 'resent only by the user, with the version of the refreshed checkpoint')
    assert.notEqual(accepts[1].body.expectedVersion, accepts[0].body.expectedVersion)
  },

  // 단계가 준비되지 않은 확인(422): 서버 가드를 풀지 않고 그 단계로 돌려보낸다
  async 'stage-not-ready'({ page, fake }) {
    const direction = fake.item('DIRECTION')
    await page.goto(BASE + '/questions/checkpoint/start')
    await page.getByRole('button', { name: NEXT.start }).waitFor()
    // 같은 문장의 다른 후보를 다시 골라 확정만 풀린 경우: 해시(서명)는 그대로, 준비 조건만 깨진다.
    direction.approvedAt = null
    fake.fx.touch('DIRECTION')
    await page.getByRole('button', { name: NEXT.start }).click()
    await page.waitForURL(/\/questions\/start\?(view|q)=/)
    assert.equal(fake.calls(CP('START', 'acceptance')).length, 1)
    assert.equal(fake.stageRow('START').acceptedAt, null)
    assert.equal(fake.documents.get('CHECKPOINT_START'), undefined, 'no result version')
  },

  // 정리가 없다(409 CHECKPOINT_NOT_BUILT): 만들지 않은 채 확인한 것으로 처리하지 않고 정리 만들기를 안내한다
  async 'not-built'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    Object.assign(fake.stageRow('ABOUT'), { sections: null, inputHash: null, builtAt: null })
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.getByText(/정리가 아직 만들어지지 않아 확인하지 않았어요/).waitFor()
    await page.getByRole('button', { name: '정리 다시 만들기' }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 1, 'no automatic rebuild')
    await page.getByRole('button', { name: '정리 다시 만들기' }).click()
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 2)
  },

  // 만들기 응답 유실: 정리를 보여주지 않고(가짜 생성 없음) 다시 만들기를 안내하며, 누르면 한 번 더 요청한다
  async 'build-failure-retry'({ page, fake }) {
    fake.hooks[CP('ABOUT', 'build')] = lost(null)
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: '정리 다시 만들기' }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 1)
    assert.doesNotMatch(await text(page), /검증 작가 · 검증 공예/)
    assert.equal(await page.getByRole('button', { name: NEXT.about }).count(), 0)
    delete fake.hooks[CP('ABOUT', 'build')]
    await page.getByRole('button', { name: '정리 다시 만들기' }).click()
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    assert.equal(fake.calls(CP('ABOUT', 'build')).length, 2)
  },

  // 확인은 저장됐지만 D-ON-01 재조회가 실패: 이동하지 않고 확인을 반복하지 않으며, 상태만 다시 읽는다
  async 'refresh-fails-after-accept'({ page, fake }) {
    await page.goto(BASE + '/questions/checkpoint/about')
    await page.getByRole('button', { name: NEXT.about }).waitFor()
    let failing = false
    fake.hooks[CP('ABOUT', 'acceptance')] = async ({ apply, entry, route }) => { const r = apply(); entry.status = r.status; failing = true; await route.fulfill({ status: r.status, json: r.json }); return true }
    fake.hooks[ONB] = async ({ route }) => { if (!failing) return false; await route.abort('failed'); return true }
    await page.getByRole('button', { name: NEXT.about }).click()
    await page.getByText(/서버에는 저장됐지만 진행 상태를 다시 읽지 못했어요/).waitFor()
    assert.equal(here(page), '/questions/checkpoint/about')
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1)
    failing = false
    await page.getByRole('button', { name: '진행 상태 다시 확인하기' }).click()
    await page.waitForURL(/\/questions\/start/)
    assert.equal(fake.calls(CP('ABOUT', 'acceptance')).length, 1, 'accept is never resent')
  },

  // 첫 방향 확정: 고친 문장을 먼저 저장하고, 확정 응답의 결과 버전을 안내한 뒤 처음 이야기 정리로
  async 'direction-confirm'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('직접 고친 첫 방향 문장')
    const from = await titleOf(page)
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    await left(page, from)
    const log = fake.log.map((e) => e.method + ' ' + e.pathname)
    const approval = log.indexOf(APPROVE('DIRECTION'))
    assert.ok(log.findIndex((n) => n.startsWith('PUT') && n.endsWith('/edit')) < approval, 'edit saved before confirm')
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 1)
    const direction = fake.item('DIRECTION')
    assert.equal(direction.approved, true)
    assert.equal(direction.text, '직접 고친 첫 방향 문장')
    // 확정 요청이 본 version은 편집 저장 뒤의 것이다.
    assert.equal(fake.calls(APPROVE('DIRECTION'))[0].body.expectedVersion, String(BigInt(direction.version) - 1n))
    assert.match(await text(page), /검증 공방 첫 브랜드 문서’ 버전 1이 기록됐어요/)
    await page.getByRole('button', { name: NEXT.start }).waitFor()
  },

  // 고친 문장을 저장하지 못하면 확정도 이동도 하지 않는다
  async 'confirm-save-failure'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    const id = fake.item('DIRECTION').selectedCandidateId
    fake.hooks[EDIT('DIRECTION', id)] = lost(null)
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').fill('저장되지 않을 문장')
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.getByText(/먼저 저장하지 못해 확정하지 않았어요/).waitFor()
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 0)
    assert.equal(here(page), '/questions/start?view=review')
    assert.equal(await page.getByLabel('문장 수정').inputValue(), '저장되지 않을 문장')
    assert.equal(fake.item('DIRECTION').approved, false)
  },

  // 다른 탭이 항목을 먼저 바꿈(409): 다시 보내지 않고 최신 상태를 읽으며, 사용자가 다시 누르면 새 version으로 보낸다
  async 'confirm-conflict'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    fake.fx.touch('DIRECTION')
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.getByText(/다른 곳에서 이 항목이 먼저 바뀌어 확정하지 않았어요/).waitFor()
    await sleep(400)
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 1, 'no automatic resend')
    assert.equal(fake.item('DIRECTION').approved, false)
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    const calls = fake.calls(APPROVE('DIRECTION'))
    assert.equal(calls.length, 2)
    assert.equal(calls[1].body.expectedVersion, String(BigInt(fake.item('DIRECTION').version) - 1n))
  },

  // 확정 응답 유실 + 서버에는 반영: 재조회로 확정을 확인해 이동하고, 확정을 다시 보내지 않는다
  async 'confirm-lost-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    fake.hooks[APPROVE('DIRECTION')] = lost(() => fake.approve('DIRECTION', fake.log.at(-1).body))
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 1)
    assert.equal(fake.item('DIRECTION').approved, true)
  },

  // 확정 응답 유실 + 반영되지 않음: 이동하지 않고 문장은 그대로
  async 'confirm-lost-not-applied'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    fake.hooks[APPROVE('DIRECTION')] = lost(null)
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.getByText(/확정하지 못했어요. 문장은 그대로예요/).waitFor()
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 1)
    assert.equal(here(page), '/questions/start?view=review')
    assert.equal(fake.item('DIRECTION').approved, false)
  },

  // 확정은 저장됐지만 재조회가 실패: 확정을 다시 보내지 않고 상태만 다시 읽어 이어간다
  async 'confirm-refresh-fails'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    let failing = false
    fake.hooks[APPROVE('DIRECTION')] = async ({ apply, entry, route }) => { const r = apply(); entry.status = r.status; failing = true; await route.fulfill({ status: r.status, json: r.json }); return true }
    fake.hooks[ONB] = async ({ route }) => { if (!failing) return false; await route.abort('failed'); return true }
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.getByText(/확정은 서버에 저장됐지만 진행 상태를 다시 읽지 못했어요/).waitFor()
    assert.equal(here(page), '/questions/start?view=review')
    failing = false
    await page.getByRole('button', { name: '진행 상태 다시 확인하기' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    assert.equal(fake.calls(APPROVE('DIRECTION')).length, 1)
  },

  // 선행 조건 부족(422): 서버 판정을 보여주고 확정하지 않는다
  async 'confirm-prerequisite'({ page, fake }) {
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('heading', { name: '이 이야기가 작가님답게 느껴지나요?' }).waitFor()
    fake.fx.control.prerequisiteFail = 'DIRECTION'
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.getByText(/앞 단계를 먼저 마쳐야 확정할 수 있어요/).waitFor()
    assert.equal(here(page), '/questions/start?view=review')
    assert.equal(fake.item('DIRECTION').approved, false)
  },

  // 브랜드: 마지막이 아닌 항목은 다음 항목으로, 마지막 확정은 서버가 기록한 브랜드 문서 버전을 안내하고 정리로
  async 'brand-confirm-flow'({ page, fake }) {
    await page.goto(BASE + '/questions/brand?item=6&view=review')
    await page.getByRole('heading', { name: /이렇게 정할까요/ }).waitFor()
    const from = await titleOf(page)
    await page.getByRole('button', { name: '브랜드 저장하고 상품으로' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/brand/)
    await left(page, from)
    assert.match(await text(page), /브랜드 문서’ 버전 1이 기록됐어요/)
    assert.equal(fake.documents.get('BRAND_DOCUMENT').length, 1)
    // 첫 항목부터 다시 확인할 때 다음 항목으로 간다(결과 안내 없음)
    const next = brandReady({ approved: 0 })
    const two = await session(page.context().browser(), next)
    await two.page.goto(BASE + '/questions/brand?item=0&view=review')
    await two.page.getByRole('heading', { name: /이렇게 정할까요/ }).waitFor()
    const fromTwo = await titleOf(two.page)
    await two.page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await two.page.waitForURL(/\/questions\/brand\?item=1/)
    await left(two.page, fromTwo)
    assert.doesNotMatch(await text(two.page), /기록됐어요/)
    await two.context.close()
  },

  // 그룹이 모두 확정된 뒤 앞 항목을 고쳐 다시 확정: 서버가 새 브랜드 문서 버전을 기록하고, A→B→A는 새 버전, 같은 본문 반복은 새 버전 없음
  async 'brand-reconfirm-versions'({ page, fake }) {
    const brand = (n) => fake.documents.get('BRAND_DOCUMENT')
    await page.goto(BASE + '/questions/brand?item=6&view=review')
    await page.getByRole('button', { name: '브랜드 저장하고 상품으로' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/brand/)
    assert.equal(brand().length, 1)
    const edit = async (value) => {
      await page.goto(BASE + '/questions/brand?item=2&view=review')
      await page.getByRole('heading', { name: /이렇게 정할까요/ }).waitFor()
      await page.getByRole('button', { name: '문장 수정하기' }).click()
      await page.getByLabel('문장 수정').fill(value)
    }
    await edit('바꾼 문장 B입니다')
    let from = await titleOf(page)
    await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/brand/)
    await left(page, from)
    assert.equal(brand().length, 2, 'B is a new version')
    assert.match(await text(page), /브랜드 문서’ 버전 2가 기록됐어요|버전 2이 기록됐어요/)
    await edit(fake.item('BRAND_STORY').candidates[0].originalText)
    await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/brand/)
    assert.equal(brand().length, 3, 'A after B is a new version')
    // 같은 본문 반복 확정: 항목은 확정 상태 그대로 눌러도 새 버전이 없고 이동은 된다
    await page.goto(BASE + '/questions/brand?item=2&view=review')
    await page.getByRole('heading', { name: /이렇게 정할까요/ }).waitFor()
    from = await titleOf(page)
    await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
    await page.waitForURL(/\/questions\/checkpoint\/brand/)
    await left(page, from)
    assert.equal(brand().length, 3, 'same body, no new version')
    assert.doesNotMatch(await text(page), /기록됐어요/)
    assert.deepEqual(brand().map((r) => r.version), [1, 2, 3], 'past versions are kept')
  },
}

// 768·390·320px: 정리(만들기 실패·오래된 정리 안내 포함)와 확정 화면(편집 열림, 충돌 안내 포함)이 가로로 넘치지 않고, 버튼이 화면 안에서 키보드로 조작된다.
const fits = async (page, label) => {
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
  assert.ok(overflow <= 0, label + ': horizontal overflow ' + overflow + 'px')
  const width = page.viewportSize().width
  for (const button of await page.locator('main button:visible').all()) {
    const box = await button.boundingBox()
    assert.ok(box && box.x >= -1 && box.x + box.width <= width + 1, label + ': button inside viewport: ' + (await button.innerText()))
  }
}
for (const width of [768, 390, 320]) {
  scenarios['responsive-' + width] = async ({ page, fake }) => {
    await page.goto(BASE + '/questions/checkpoint/start')
    await page.getByRole('button', { name: NEXT.start }).waitFor()
    await fits(page, width + ' checkpoint')
    fake.state.storyAnswers[0].answerText = '입력이 바뀐 이야기 답변입니다'
    fake.state.storyAnswers[0].version = '9'
    await page.getByRole('button', { name: NEXT.start }).click()
    await page.getByText(/오래된 정리가 되어 확인하지 않았어요/).waitFor()
    await fits(page, width + ' stale-checkpoint message')
    await page.getByRole('button', { name: NEXT.start }).focus()
    await page.keyboard.press('Enter')
    await page.waitForURL(/\/questions\/brand/)
    // 확정 화면: 편집 열림 + 충돌 안내
    fake.item('DIRECTION').approvedAt = null
    fake.fx.touch('DIRECTION')
    await page.goto(BASE + '/questions/start?view=review')
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await page.getByLabel('문장 수정').waitFor()
    await fits(page, width + ' review')
    fake.fx.touch('DIRECTION')
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).click()
    await page.getByText(/다른 곳에서 이 항목이 먼저 바뀌어 확정하지 않았어요/).waitFor()
    await fits(page, width + ' review conflict message')
    await page.getByRole('button', { name: '이 방향으로 이어갈게요' }).focus()
    await page.keyboard.press('Enter')
    await page.waitForURL(/\/questions\/checkpoint\/start/)
    await fits(page, width + ' checkpoint after confirm')
  }
}

async function main() {
  const only = process.argv.slice(2)
  const names = only.length ? only : Object.keys(scenarios)
  const browser = await launch()
  const failures = []
  let passed = 0
  for (const name of names) {
    const make = { 'about-build-accept': aboutReady, 'input-changed': aboutReady, 'needs-recheck-entry': aboutReady, 'accept-lost-applied': aboutReady, 'accept-lost-not-applied': aboutReady,
      'version-conflict': aboutReady, 'not-built': aboutReady, 'build-failure-retry': aboutReady, 'refresh-fails-after-accept': aboutReady,
      'stage-not-ready': approvedStart,
      'direction-confirm': startReady, 'confirm-save-failure': startReady, 'confirm-conflict': startReady, 'confirm-lost-applied': startReady,
      'confirm-lost-not-applied': startReady, 'confirm-refresh-fails': startReady, 'confirm-prerequisite': startReady,
      'brand-confirm-flow': brandReady, 'brand-reconfirm-versions': brandReady, 'responsive-768': approvedStart, 'responsive-390': approvedStart, 'responsive-320': approvedStart }[name]
    const fake = make()
    const s = await session(browser, fake, Number(/^responsive-(\d+)$/.exec(name)?.[1] ?? 1280))
    try {
      await scenarios[name]({ ...s, fake, browser })
      assert.deepEqual(s.errors, [], 'page errors')
      assert.deepEqual(s.dialogs, [], 'no unexpected dialogs')
      passed++
      console.log('ok   ' + name)
    } catch (error) {
      failures.push(name)
      console.log('FAIL ' + name + '\n     ' + String(error.message).split('\n').slice(0, 6).join('\n     ') +
        '\n     url=' + here(s.page) + ' log=' + JSON.stringify(fake.log.filter((e) => /checkpoints|approval|edit/.test(e.pathname)).map((e) => e.method + ' ' + e.pathname.replace('/api/onboarding/', '') + ' ' + (e.status ?? 'x'))))
    } finally {
      await s.context.close()
    }
  }
  await browser.close()
  console.log(`\n${passed} / ${names.length} scenarios passed (mock HTTP, not the real server)`)
  if (failures.length) { console.log('failed: ' + failures.join(', ')); process.exit(1) }
}
main().catch((error) => { console.error(error); process.exit(1) })
