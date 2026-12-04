// AUTH-2-3: 로그인한 페이지의 하네스(lib.cjs harness)로 문답을 서버 API 순서대로 끝낸다(프로필 → 이야기 → 후보 생성·선택·승인 13개 →
// 상품 → 정리 확인 5개). 로그인 세션·CSRF·세션 문맥을 그대로 쓰므로 인증·소유권 경계를 우회하지 않는다. AI는 서버 mock이다.
const { assert, sleep } = require('./lib.cjs')

const key = () => 'fx-' + Math.random().toString(36).slice(2, 12) + Date.now().toString(36)
const item = (state, itemKey) => state.choiceItems.find((row) => row.itemKey === itemKey)

async function waitJob(H, jobId) {
  const end = Date.now() + 60000
  while (Date.now() < end) {
    const job = await H.ok('GET', '/api/ai-jobs/' + jobId)
    if (job.status === 'SUCCEEDED') return job
    assert.ok(!['FAILED', 'CANCELLED'].includes(job.status), 'AI job ' + jobId + ' ended ' + job.status + ' ' + (job.errorCode ?? ''))
    await sleep(300)
  }
  assert.fail('AI job ' + jobId + ' did not finish')
}

async function approveItem(H, itemKey) {
  let state = await H.state()
  const accepted = await H.ok('POST', '/api/onboarding/choice-items/' + itemKey + '/generations', { expectedVersion: item(state, itemKey).version }, { 'Idempotency-Key': key() })
  await waitJob(H, accepted.aiJobId)
  state = await H.state()
  const row = item(state, itemKey)
  assert.equal(row.candidates.length, 3, itemKey + ' has three candidates')
  const picked = await H.ok('PUT', '/api/onboarding/choice-items/' + itemKey + '/selection', { expectedVersion: row.version, candidateId: row.candidates[0].choiceCandidateId })
  const version = picked.choiceItem?.version ?? item(await H.state(), itemKey).version
  await H.ok('POST', '/api/onboarding/choice-items/' + itemKey + '/approval', { expectedVersion: version })
}

async function acceptCheckpoint(H, stageKey) {
  await H.ok('POST', '/api/onboarding/checkpoints/' + stageKey + '/build', null)
  const row = (await H.state()).checkpoints.find((c) => c.stageKey === stageKey)
  await H.ok('POST', '/api/onboarding/checkpoints/' + stageKey + '/acceptance', { expectedVersion: row.version, inputHash: row.inputHash })
}

// names: { creatorName, workshopName, productName }
async function completeOnboarding(H, names) {
  let state = await H.state()
  await H.ok('PATCH', '/api/creator-profile', { expectedVersion: state.profile.version, creatorName: names.creatorName, workField: '유기', workshopName: names.workshopName, activityYears: 12 })
  state = await H.state()
  for (const row of state.storyAnswers) {
    await H.ok('PATCH', '/api/onboarding/story-answers/' + row.questionKey, { expectedVersion: row.version, answerText: row.questionKey === 'MONTHLY_GOAL' ? '30' : names.workshopName + ' ' + row.questionKey + ' 이야기입니다.' })
  }
  await approveItem(H, 'DIRECTION')
  for (const k of ['BRAND_MISSION', 'BRAND_ESSENCE', 'BRAND_STORY', 'BRAND_TARGET', 'BRAND_POSITIONING', 'BRAND_VOICE', 'BRAND_VISUAL']) await approveItem(H, k)
  await H.ok('POST', '/api/products', { name: names.productName, material: '놋쇠', price: '38000', productionMethod: '방짜' }, { 'Idempotency-Key': key() })
  for (const k of ['DESIGN_PALETTE', 'DESIGN_TYPOGRAPHY', 'DESIGN_LOGO', 'DESIGN_FORMAT', 'DESIGN_STYLE']) await approveItem(H, k)
  for (const stage of ['ABOUT', 'START', 'BRAND', 'PRODUCTS', 'DESIGN']) await acceptCheckpoint(H, stage)
  const done = await H.state()
  assert.equal(done.status.complete, true, 'onboarding complete: ' + JSON.stringify(done.status))
  return done
}

module.exports = { completeOnboarding, acceptCheckpoint, key, waitJob }
