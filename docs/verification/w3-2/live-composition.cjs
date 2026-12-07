// W3-2 제작 3단계 AI 구성 제안 실서버 브라우저 검증: 브라우저 → Vite 프록시 → Spring Boot(mock AI, ai.mock-delay=PT3S) → V13 격리 MySQL.
// 실행 절차는 ../auth-frontend/lib.cjs 머리말과 같다. 실제 외부 BAZE 호출은 없다(서버 AI_PROVIDER=mock).
//   PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<저장소 밖 폴더> node live-composition.cjs
const path = require('node:path')
const fs = require('node:fs')
const { assert, sleep, until, launch, open, harness, dbRows, uniq, signUpThroughUi, logInThroughUi, BASE } = require('../auth-frontend/lib.cjs')
const { completeOnboarding, key, waitJob } = require('../auth-frontend/onboarding-fixture.cjs')

const OUT = process.env.OUT || path.join(require('node:os').tmpdir(), 'w3-2-out')
fs.mkdirSync(OUT, { recursive: true })
const pass = (line) => console.log('PASS ' + line)

;(async () => {
  const browser = await launch()
  const { context, page, log } = await open(browser, 'w3-2')
  // 구성 제안 관련 요청·응답 기록(본문·키·상태)
  const sent = []
  page.on('request', (r) => {
    const u = new URL(r.url())
    if (r.headers()['x-verify-harness'] || !/\/api\/(work-projects|ai-jobs|documents)/.test(u.pathname)) return
    sent.push({ t: Date.now(), method: r.method(), path: u.pathname, key: r.headers()['idempotency-key'] ?? null, body: r.postData() ? JSON.parse(r.postData()) : null })
  })
  const got = []
  page.on('response', async (r) => {
    const u = new URL(r.url())
    if (r.request().headers()['x-verify-harness'] || !/\/api\/(work-projects|ai-jobs|documents)/.test(u.pathname)) return
    let body = null
    try { body = await r.json() } catch { /* 본문 없음 */ }
    got.push({ t: Date.now(), method: r.request().method(), path: u.pathname, status: r.status(), data: body?.data ?? null, error: body?.error ?? null })
  })
  const count = (method, pattern) => sent.filter((s) => s.method === method && pattern.test(s.path)).length
  const lastGot = (method, pattern) => got.filter((g) => g.method === method && pattern.test(g.path)).at(-1)

  // ── 준비: 실제 가입 → 문답 완료(하네스, 로그인 세션·CSRF 그대로) → 상품 소개 페이지 작업(2단계)
  const loginId = uniq('w32')
  await signUpThroughUi(page, loginId)
  await logInThroughUi(page, loginId)
  const H = harness(page)
  const done = await completeOnboarding(H, { creatorName: '시험 작가', workshopName: 'W3-2 공방', productName: 'W3-2 방짜 그릇' })
  let work = await H.ok('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId: done.primaryProductId, title: 'W3-2 구성 시험' }, { 'Idempotency-Key': key() })
  const workId = work.workProjectId
  work = await H.ok('PATCH', '/api/work-projects/' + workId, { expectedVersion: work.version, step: 2 })
  const wc = '/api/work-projects/' + workId
  const reWC01 = new RegExp('^' + wc + '/composition-generations$')
  const reWC02 = new RegExp('^' + wc + '/composition-suggestions$')
  const reWC03 = new RegExp('^' + wc + '/composition-selection$')
  const reJob = /^\/api\/ai-jobs\/\d+$/
  const h1 = () => page.locator('#main-content h1').innerText()
  const dialog = page.locator('dialog[open]')
  const group = page.getByRole('group', { name: '구성 제안' })
  const cards = group.getByRole('button')

  // 1·2. 로그인한 화면에서 작업 진입 → 2단계 입력 저장 → 3단계 진입 시 EP-WC-02(빈 묶음 → 기존 빈 상태)
  await page.goto(BASE + '/work/projects/' + workId)
  await until(async () => (await h1()) === '누구에게, 어떤 점을 전하고 싶나요?', 'step 2')
  await page.fill('#work-context', '선물을 고르는 분께 방짜 그릇의 단단함을 전하고 싶어요.')
  await page.getByRole('button', { name: '구성 정하기' }).click()
  await until(async () => (await h1()) === '이야기를 어떤 순서로 풀어볼까요?', 'step 3')
  await until(() => lastGot('GET', reWC02)?.status === 200, 'EP-WC-02 on entry')
  assert.equal(lastGot('GET', reWC02).data.aiJobId, null)
  assert.equal(await group.count(), 0)
  assert.ok(await page.getByRole('heading', { name: '구성 예시' }).isVisible())
  pass('3단계 진입 시 EP-WC-02 호출, 빈 묶음은 기존 빈 상태(구성 예시)로 표시')

  // 3·4. 미저장 구성 입력이 있는 상태에서 ‘구성 제안 받기’를 연속 두 번 → D-WK-04 저장 1회 → 그 응답 version으로 EP-WC-01 1회(새 키)
  await page.fill('#work-concept', '직접 적은 구성: 소재 → 과정')
  const patchesBefore = count('PATCH', new RegExp('^' + wc + '$'))
  await page.evaluate(() => { const b = [...document.querySelectorAll('button')].find((x) => x.textContent.trim() === '구성 제안 받기'); b.click(); b.click() })
  await until(() => count('POST', reWC01) === 1 && lastGot('POST', reWC01), 'EP-WC-01 accepted')
  const patchResp = got.filter((g) => g.method === 'PATCH' && g.path === wc).at(-1)
  assert.equal(count('PATCH', new RegExp('^' + wc + '$')), patchesBefore + 1, 'one save before request')
  const firstPost = sent.find((s) => s.method === 'POST' && reWC01.test(s.path))
  assert.ok(sent.indexOf(firstPost) > sent.indexOf(sent.filter((s) => s.method === 'PATCH' && s.path === wc).at(-1)), 'save before request')
  assert.equal(patchResp.data.concept, '직접 적은 구성: 소재 → 과정')
  assert.deepEqual(firstPost.body, { expectedVersion: patchResp.data.version })
  assert.match(firstPost.key, /^[A-Za-z0-9_-]{16,64}$/)
  const jobA = lastGot('POST', reWC01)
  assert.equal(jobA.status, 202)
  assert.equal(jobA.data.purpose, 'WORK_COMPOSITION')
  pass('미저장 입력을 D-WK-04로 먼저 저장하고 그 응답 version(' + patchResp.data.version + ')으로 EP-WC-01 202, 연속 클릭에도 접수 1회')
  await until(async () => (await dialog.count()) === 1, 'loading dialog')
  assert.equal(await dialog.locator('polygon').count(), 3)
  assert.equal(await dialog.locator('[data-animated="true"]').count(), 1)
  const loadingText = await dialog.innerText()
  assert.ok(/구성 제안(을 요청하고 있어요| 요청을 접수했어요|을 만들고 있어요)/.test(loadingText), loadingText)
  assert.ok(await page.getByRole('button', { name: '구성 제안 받기' }).isDisabled())
  await page.screenshot({ path: path.join(OUT, 'loading-1280.png') })
  pass('3중 팔각형 AI 로딩(애니메이션) 표시, 진행 중 생성 버튼 비활성')

  // 5. 성공 → EP-WC-02 재조회 → 서버 후보 3개(candidateNo 순, 모의 생성 표시), 직접 적은 구성은 그대로
  await until(async () => (await dialog.innerText()).includes('구성 제안을 받았어요.'), 'succeeded', 30000)
  const jobPolls = count('GET', reJob)
  await dialog.getByRole('button', { name: '제안 보기' }).click()
  await until(async () => (await cards.count()) === 3, 'three cards')
  const bundle = lastGot('GET', reWC02).data
  assert.equal(bundle.aiJobId, jobA.data.aiJobId)
  assert.equal(bundle.simulated, true)
  const texts = await cards.evaluateAll((els) => els.map((e) => e.querySelector('strong').textContent))
  assert.deepEqual(texts, bundle.candidates.map((c) => c.title))
  assert.equal(await h1(), '어떤 방향으로 구성할까요?')
  assert.ok((await page.locator('#work-composition-note').innerText()).startsWith('모의 생성'))
  assert.equal(await page.inputValue('#work-concept'), '직접 적은 구성: 소재 → 과정')
  assert.deepEqual(await cards.evaluateAll((els) => els.map((e) => e.getAttribute('aria-pressed'))), ['false', 'false', 'false'])
  await sleep(4500)
  assert.equal(count('GET', reJob), jobPolls, 'polling stopped after terminal state')
  await page.screenshot({ path: path.join(OUT, 'candidates-1280.png'), fullPage: true })
  pass('SUCCEEDED 뒤 EP-WC-02로 서버 후보 3개 표시(모의 생성 안내), 생성만으로 구성 방향을 바꾸지 않음, 종료 뒤 폴링 멈춤')

  // 6. 후보 고르기 → EP-WC-03(최신 작업 version) → concept 저장·선택 표시·저장 상태
  const workBefore = await H.ok('GET', wc)
  await cards.nth(1).click()
  await until(() => lastGot('PUT', reWC03)?.status === 200, 'EP-WC-03')
  const put = sent.filter((s) => s.method === 'PUT' && reWC03.test(s.path))
  assert.equal(put.length, 1)
  assert.deepEqual(put[0].body, { expectedVersion: workBefore.version, candidateId: bundle.candidates[1].candidateId })
  await until(async () => (await cards.nth(1).getAttribute('aria-pressed')) === 'true', 'pressed')
  assert.equal(await page.inputValue('#work-concept'), bundle.candidates[1].text)
  const afterSelect = await H.ok('GET', wc)
  assert.equal(afterSelect.concept, bundle.candidates[1].text)
  assert.equal(BigInt(afterSelect.version), BigInt(workBefore.version) + 1n)
  assert.equal(afterSelect.step, 3)
  assert.ok((await page.getByText(/구성을 골랐어요/).count()) > 0)
  pass('후보 선택 EP-WC-03 1회(expectedVersion=최신 작업 version) → concept 서버 저장, version +1, step 유지, 선택 표시·저장 상태 갱신')

  // 7. 새로고침 → 같은 묶음과 선택 상태 복원
  await page.reload()
  await until(async () => (await cards.count()) === 3, 'cards after reload')
  assert.equal(await h1(), '어떤 방향으로 구성할까요?')
  assert.deepEqual(await cards.evaluateAll((els) => els.map((e) => e.getAttribute('aria-pressed'))), ['false', 'true', 'false'])
  assert.equal(await page.inputValue('#work-concept'), bundle.candidates[1].text)
  assert.equal(lastGot('GET', reWC02).data.candidates[1].selected, true)
  pass('새로고침 뒤 후보 3개와 선택 상태(서버 selected와 일치)·구성 방향 복원')

  // 9-a. 추적 작업과 최신 묶음 불일치: 이 화면의 작업 조회를 붙잡아 두고, 그 사이 다른 요청(하네스)의 제안이 끝나면 놓아 준다.
  let release
  const held = new Promise((resolve) => { release = resolve })
  await page.route(/\/api\/ai-jobs\/\d+$/, async (route) => { if (!route.request().headers()['x-verify-harness']) await held; await route.continue() })
  await page.getByRole('button', { name: '다른 방향 제안 받기' }).click()
  await until(() => count('POST', reWC01) === 2 && lastGot('POST', reWC01)?.status === 202 && lastGot('POST', reWC01).data.aiJobId !== jobA.data.aiJobId, 'job C accepted')
  const jobC = lastGot('POST', reWC01).data.aiJobId
  const other = await H.ok('POST', wc + '/composition-generations', { expectedVersion: (await H.ok('GET', wc)).version }, { 'Idempotency-Key': key() })
  await waitJob(H, other.aiJobId)
  await waitJob(H, jobC)
  release()
  await until(async () => (await dialog.count()) === 1 && (await dialog.innerText()).includes('다른 요청'), 'mismatch notice', 30000)
  assert.equal(lastGot('GET', reWC02).data.aiJobId, other.aiJobId)
  assert.ok(BigInt(other.aiJobId) > BigInt(jobC))
  await page.unroute(/\/api\/ai-jobs\/\d+$/)
  await dialog.getByRole('button', { name: '제안 보기' }).click()
  pass('추적 작업(' + jobC + ')과 최신 묶음(' + other.aiJobId + ')이 다르면 최신 묶음을 보이고 이 요청의 결과라고 하지 않음')

  // 9-b. 응답 유실 → 같은 키·같은 본문 재전송(202 replayed) → 결과 적용 중단(D-AI-02)
  let dropped = false
  await page.route(reWC01Glob(workId), async (route) => {
    if (dropped || route.request().headers()['x-verify-harness']) return route.continue()
    dropped = true
    const first = await route.fetch()
    console.log('INFO dropped first EP-WC-01 response: ' + first.status() + ' ' + (await first.text()).slice(0, 300))
    await route.abort('failed')
  })
  await page.getByRole('button', { name: '다른 방향 제안 받기' }).click()
  await until(async () => (await dialog.count()) === 1 && (await dialog.innerText()).includes('접수됐는지 확인하지 못했어요'), 'unknown acceptance')
  await dialog.getByRole('button', { name: '같은 요청 다시 보내기' }).click()
  await until(() => count('POST', reWC01) === 4 && got.filter((g) => g.method === 'POST' && reWC01.test(g.path)).length === 3, 'resend accepted')
  assert.equal(lastGot('POST', reWC01).status, 202)
  const posts = sent.filter((s) => s.method === 'POST' && reWC01.test(s.path))
  assert.equal(posts.at(-1).key, posts.at(-2).key, 'same key on resend')
  assert.deepEqual(posts.at(-1).body, posts.at(-2).body, 'same body on resend')
  assert.equal(lastGot('POST', reWC01).data.replayed, true)
  const jobD = lastGot('POST', reWC01).data.aiJobId
  await page.unroute(reWC01Glob(workId))
  await dialog.getByRole('button', { name: '결과 적용 중단' }).click()
  await until(async () => (await dialog.innerText()).includes('결과 적용을 중단했어요.'), 'cancelled', 30000)
  assert.equal(count('POST', new RegExp('^/api/ai-jobs/' + jobD + '/cancellation$')), 1)
  assert.equal((await H.ok('GET', '/api/ai-jobs/' + jobD)).status, 'CANCELLED')
  assert.equal((await H.ok('GET', wc + '/composition-suggestions')).aiJobId, other.aiJobId, 'cancelled job saved no candidates')
  await dialog.getByRole('button', { name: '닫기' }).click()
  pass('응답 유실 뒤 같은 키·같은 본문 재전송은 202 replayed(작업 ' + jobD + ' 하나), 결과 적용 중단 → CANCELLED, 후보 묶음 불변')

  // 9-c. 409 VERSION_CONFLICT(다른 곳에서 작업 저장) → 저장 멈춤 안내 → 최신 저장본 불러오기 → sourceChanged 안내 → 다시 고르기
  const now = await H.ok('GET', wc)
  await H.ok('PATCH', wc, { expectedVersion: now.version, context: '다른 탭에서 바꾼 이야기예요.' })
  await cards.nth(0).click()
  await until(() => lastGot('PUT', reWC03)?.status === 409, '409')
  assert.equal(lastGot('PUT', reWC03).error.code, 'VERSION_CONFLICT')
  await until(async () => (await page.getByText('다른 탭에서 이 작업이 저장됐어요.', { exact: false }).count()) > 0, 'conflict alert')
  assert.equal((await H.ok('GET', wc)).concept, bundle.candidates[1].text, 'concept kept after failed selection')
  await page.getByRole('button', { name: '최신 저장본 불러오기' }).click()
  await until(async () => (await page.locator('#work-composition-note').innerText()).includes('바뀌었어요'), 'sourceChanged note')
  assert.equal(lastGot('GET', reWC02).data.sourceChanged, true)
  await cards.nth(0).click()
  await until(() => lastGot('PUT', reWC03)?.status === 200, 'select after reload')
  const latestBundle = lastGot('GET', reWC02).data
  assert.equal((await H.ok('GET', wc)).concept, latestBundle.candidates[0].text)
  pass('선택 409 VERSION_CONFLICT → 저장 멈춤·기존 concept 보존 → 최신 저장본 재조회·sourceChanged 안내 → 다시 고르기 200')

  // 9-d. 진행 중 화면 이탈: 대화상자 닫기 → 나가기(취소 요청 없음) → 서버 작업 끝남 → 다시 열면 이어서 결과 안내
  await page.getByRole('button', { name: '다른 방향 제안 받기' }).click()
  await until(() => count('POST', reWC01) === 5 && got.filter((g) => g.method === 'POST' && reWC01.test(g.path)).length === 4, 'job E accepted')
  const jobE = lastGot('POST', reWC01).data.aiJobId
  await until(async () => (await dialog.count()) === 1, 'dialog E')
  await dialog.getByRole('button', { name: '닫기' }).click()
  const cancelsBefore = count('POST', /cancellation$/)
  await page.getByText('나중에 이어하기').click()
  await until(() => new URL(page.url()).pathname === '/work', 'left to /work')
  await waitJob(H, jobE)
  await sleep(2500)
  assert.equal(count('POST', /cancellation$/), cancelsBefore, 'leaving did not cancel')
  const pollsAfterLeave = count('GET', new RegExp('^/api/ai-jobs/' + jobE + '$'))
  await sleep(4500)
  assert.equal(count('GET', new RegExp('^/api/ai-jobs/' + jobE + '$')), pollsAfterLeave, 'no polling after terminal')
  await page.goto(BASE + '/work/projects/' + workId)
  await until(async () => (await dialog.count()) === 1 && (await dialog.innerText()).includes('구성 제안을 받았어요.'), 'resumed result', 30000)
  assert.equal(lastGot('GET', reWC02).data.aiJobId, jobE)
  await dialog.getByRole('button', { name: '제안 보기' }).click()
  pass('진행 중 이탈은 취소가 아님(취소 요청 0), 종료 뒤 폴링 멈춤, 다시 열면 이 탭의 기록으로 이어서 결과 표시')

  // 8. 직접 편집 → ‘본문 작성하기’(D-WK-04 + EP-WR-12) → 4단계 → 상품 소개글 초안(W1 회귀)의 입력에 저장한 concept 사용
  // 마지막 묶음(이야기를 바꾼 뒤 받은 제안)은 본문이 달라 앞서 고른 구성과 같은 후보가 없다: 표시는 서버 selected와 같아야 한다.
  await page.waitForTimeout(500)
  const resumedBundle = lastGot('GET', reWC02).data
  assert.deepEqual(await cards.evaluateAll((els) => els.map((e) => e.getAttribute('aria-pressed'))), resumedBundle.candidates.map((c) => String(c.selected)))
  await cards.nth(2).click()
  await until(async () => (await cards.nth(2).getAttribute('aria-pressed')) === 'true', 'pick third')
  const edited = (await page.inputValue('#work-concept')) + '\n마지막에 선물 포장 이야기를 더해요.'
  assert.ok(edited.startsWith(resumedBundle.candidates[2].text))
  await page.fill('#work-concept', edited)
  assert.equal(await cards.nth(2).getAttribute('aria-pressed'), 'true', 'saved selection shown until the edit is saved')
  await page.getByRole('button', { name: '본문 작성하기' }).click()
  await until(async () => (await h1()) === '본문을 작성해 볼까요?', 'step 4', 30000)
  const saved = await H.ok('GET', wc)
  assert.equal(saved.concept, edited)
  assert.equal(saved.step, 3)
  pass('후보 선택 뒤 구성 방향 직접 편집 → D-WK-04 저장 → 기존 규칙대로 4단계 이동')
  await page.getByRole('button', { name: /초안 받기/ }).first().click()
  await until(async () => (await dialog.count()) === 1 && (await dialog.innerText()).includes('초안을 만들었어요.'), 'W1 draft', 40000)
  const w1 = got.find((g) => g.method === 'POST' && /\/api\/documents\/\d+\/generations$/.test(g.path) && g.status === 202)
  assert.ok(w1, 'W1 accepted')
  const [row] = dbRows('SELECT purpose, JSON_UNQUOTE(JSON_EXTRACT(input_snapshot, "$.sources.workProject.values.concept")) AS concept FROM ai_job WHERE ai_job_id = ' + Number(w1.data.aiJobId))
  assert.equal(row.purpose, 'PRODUCT_DESCRIPTION')
  assert.equal(row.concept, edited)
  await dialog.getByRole('button', { name: '확인' }).click()
  pass('W1 상품 소개글 초안 생성 회귀 1회 SUCCEEDED, 그 입력 스냅샷의 concept = 최종 저장한 구성 방향')

  // 화면: 3단계 후보 화면 데스크톱·모바일(가로 넘침 없음)
  await page.getByRole('button', { name: '이전으로' }).click()
  await until(async () => (await cards.count()) === 3, 'back to step 3')
  for (const [w, h] of [[1280, 900], [390, 844]]) {
    await page.setViewportSize({ width: w, height: h })
    await sleep(300)
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
    assert.ok(overflow <= 0, 'horizontal overflow at ' + w + ': ' + overflow)
    await page.screenshot({ path: path.join(OUT, 'step3-' + w + '.png'), fullPage: true })
  }
  pass('3단계 후보 화면 1280×900·390×844 가로 넘침 없음(스크린샷 ' + OUT + ')')

  const unexpected = log.pageErrors.concat(log.console.filter((m) => !/Failed to load resource/.test(m)))
  assert.deepEqual(unexpected, [])
  const providers = dbRows('SELECT provider, COUNT(*) AS n FROM ai_job WHERE creator_profile_id = (SELECT creator_profile_id FROM work_project WHERE work_project_id = ' + Number(workId) + ') GROUP BY provider')
  console.log('INFO ai_job providers for this account: ' + JSON.stringify(providers))
  assert.ok(providers.every((p) => p.provider === 'mock'), 'only mock provider')
  pass('페이지 오류 0, 콘솔 오류는 의도한 HTTP 실패 응답 표시뿐, 이 계정의 AI 작업은 모두 mock 제공자')
  console.log('SUMMARY requests: WC-01 ' + count('POST', reWC01) + ', WC-02 ' + count('GET', reWC02) + ', WC-03 ' + count('PUT', reWC03) + ', cancel ' + count('POST', /cancellation$/))
  await context.close()
  await browser.close()
})().catch((error) => { console.error('FAIL', error); process.exit(1) })

function reWC01Glob(workId) { return '**/api/work-projects/' + workId + '/composition-generations' }
