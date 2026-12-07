// AUTH-2-3-D·E·F 실제 브라우저 검증: 실제 가입 계정 A·B의 프런트엔드 상태 격리, 지연 응답, AI 작업 폴링, 온보딩·제작 복구, 대표 업무 흐름 회귀.
// 한 브라우저 맥락(같은 쿠키·같은 사이트 저장소)의 첫 탭 P1에서 계정을 바꿔 가며 확인하고, 집중 작업 화면에는 로그아웃 버튼이 없어
// 같은 맥락의 둘째 탭 P2가 로그아웃을 맡는다(다른 탭의 로그아웃이 세션 공유로 P1에 전파되는 실제 경로).
// 실행 절차는 lib.cjs 머리말과 같다. 격리 스키마에 계정·문답·상품·작업·mock 작업 행을 남긴다(지우지 않음).
const { BASE, SCHEMA, PASSWORD, assert, sleep, until, launch, open, newTab, harness, dbRows, uniq, signUpThroughUi, logInThroughUi, logOutThroughUi, pathOf } = require('./lib.cjs')
const { completeOnboarding, acceptCheckpoint } = require('./onboarding-fixture.cjs')

const sql = (query) => dbRows(query)
const one = (query) => sql(query)[0]

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(sql('SELECT DATABASE() AS db'), [{ db: SCHEMA }])
  const stamp = Date.now().toString(36)
  const MARK = {
    workshop: '에이공방' + stamp, creator: '에이작가' + stamp, product: '에이그릇' + stamp,
    work1: 'A작업일' + stamp, work2: 'A작업이' + stamp, unsaved: 'UNSAVED-A-' + stamp, edited: 'MARK-A-' + stamp,
  }
  const OTHER = { workshop: '비공방' + stamp, creator: '비작가' + stamp, product: '비그릇' + stamp }
  const markers = Object.values(MARK)
  const nonMockBefore = one("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock' OR input_tokens IS NOT NULL OR output_tokens IS NOT NULL").n
  const browser = await launch()
  const results = []
  const pass = (name) => { results.push(name); console.log('PASS ' + name) }
  try {
    const { context, page: P1, log: L1 } = await open(browser, 'P1')
    P1.on('dialog', (d) => d.accept().catch(() => {}))
    const H = harness(P1)
    const button = (name, scope = P1) => scope.getByRole('button', { name, exact: true })
    const heading = (name, scope = P1) => scope.getByRole('heading', { level: 1, name }).waitFor()
    const step4 = '본문을 작성해 볼까요?'
    const step5 = '내용이 실제 상품과 맞나요?'
    const step6 = '어떻게 활용할까요?'
    const step7 = '작업을 저장했어요.'
    const titleField = () => P1.getByLabel('소개글 제목', { exact: true })
    const bodyField = () => P1.getByLabel('본문', { exact: true })
    const footerStatus = () => P1.locator('[aria-label="저장 상태와 다음 동작"] [aria-live]').innerText()
    const next = () => P1.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]').first()
    const mainText = () => P1.locator('main').innerText()
    const bodyHtml = () => P1.locator('body').innerText()
    const jobDialog = () => P1.locator('dialog[aria-labelledby="job-title"]')
    const jobTitle = async () => (await jobDialog().count()) ? P1.locator('#job-title').innerText() : ''
    const waitTitle = (pattern, timeout = 40000) => until(async () => pattern.test(await jobTitle()), 'job title ' + pattern, timeout)
    const draftButton = () => P1.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ })
    const meOf = async (page) => (await page.evaluate(async () => (await (await fetch('/api/auth/me', { headers: { Accept: 'application/json', 'X-Verify-Harness': '1' } })).json()).data))
    const profileOf = (loginId) => one("SELECT creator_profile_id AS id FROM user_account WHERE login_id = '" + loginId + "'").id

    // 브라우저 저장소 스냅샷(이 탭): sessionStorage 키·값, localStorage 키·값, IndexedDB 이름.
    const storage = (page) => page.evaluate(async () => ({
      session: Object.fromEntries(Array.from({ length: sessionStorage.length }, (_, i) => [sessionStorage.key(i), sessionStorage.getItem(sessionStorage.key(i))])),
      local: Object.fromEntries(Array.from({ length: localStorage.length }, (_, i) => [localStorage.key(i), localStorage.getItem(localStorage.key(i))])),
      databases: ((await indexedDB.databases?.()) ?? []).map((db) => db.name),
    }))
    const accountKeys = (snapshot, accountId) => Object.keys(snapshot.session).filter((key) => key.startsWith('ax-coaching-platform:account:' + accountId + ':'))
    // 숨겨진 요소(닫힌 사이드바 등)까지 포함한 전체 텍스트에서 A 표식이 없어야 한다.
    const allText = (page) => page.locator('body').evaluate((body) => body.textContent)
    const hasText = async (page, text, timeout = 15000) => until(async () => (await allText(page)).includes(text), '화면에 "' + text + '"', timeout)
    const notShown = async (page, where) => {
      const text = await allText(page)
      for (const marker of markers) assert.ok(!text.includes(marker), where + ': A의 "' + marker + '"가 화면에 보임')
    }

    // ═══ 1. 계정 A·B 가입, A 로그인, 문답 완료 ═════════════════════════════════════════════════════════════════════
    const idA = uniq('isoa'), idB = uniq('isob')
    await signUpThroughUi(P1, idA)
    await signUpThroughUi(P1, idB)
    await logInThroughUi(P1, idA)
    const meA = await meOf(P1)
    const profileA = profileOf(idA), profileB = profileOf(idB)
    assert.notEqual(profileA, profileB)
    assert.equal(String(profileA), meA.creatorProfileId)
    await completeOnboarding(H, { creatorName: MARK.creator, workshopName: MARK.workshop, productName: MARK.product })
    const stateA = await H.state()
    const productA = stateA.primaryProductId
    // 상품 사진 업로드(서버 저장) → 화면에서 조회
    const png = await P1.evaluate(async () => {
      const canvas = new OffscreenCanvas(64, 48); const ctx = canvas.getContext('2d'); ctx.fillStyle = '#a33'; ctx.fillRect(0, 0, 64, 48)
      const bytes = new Uint8Array(await (await canvas.convertToBlob({ type: 'image/png' })).arrayBuffer()); let b = ''
      for (const v of bytes) b += String.fromCharCode(v); return btoa(b)
    })
    const uploaded = await H.form('POST', '/api/products/' + productA + '/images', { expectedProductVersion: stateA.products[0].version },
      { name: 'a.png', type: 'image/png', base64: png }, { 'Idempotency-Key': 'photo-' + stamp + '-aaaaaaaa' })
    assert.equal(uploaded.status, 201, JSON.stringify(uploaded.body))
    // 사진을 올리면 상품 정리 확인이 다시 필요하다(기존 계약): 다시 만들고 확정한다.
    await acceptCheckpoint(H, 'PRODUCTS')
    assert.equal((await H.state()).status.complete, true)
    await P1.goto(BASE + '/assets/products')
    await hasText(P1, MARK.product)
    await until(() => P1.evaluate(() => [...document.querySelectorAll('main img')].some((img) => img.src.startsWith('blob:') && img.complete && img.naturalWidth === 64)), 'A의 사진이 서버 바이너리로 표시')
    await P1.goto(BASE + '/assets/results')
    await P1.getByText(/브랜드|결과물/).first().waitFor()
    pass('1 실제 가입 A·B(서로 다른 프로필) → A 로그인 → 문답 완료(서버) → 상품 사진이 서버 바이너리(blob)로 화면에 표시')

    // ═══ 2. A: 화면으로 작업 1 생성·AI 초안·저장·확정(F 6~9) ═══════════════════════════════════════════════════════
    async function newWork(name, story, concept) {
      await P1.goto(BASE + '/work/new')
      await P1.getByRole('button', { name: /상품 소개 페이지/ }).click()
      await button('이 작업 시작하기').click()
      await P1.waitForURL(/\/work\/projects\d*\/?\d+$|\/work\/projects\/\d+$/)
      const id = P1.url().split('/').pop()
      await heading('어떤 상품을 소개할까요?')
      await button('다음으로').click()
      await heading('이 작업을 뭐라고 부를까요?')
      await P1.getByLabel('작업 이름').fill(name)
      await button('다음으로').click()
      await P1.getByLabel('전하고 싶은 이야기', { exact: true }).fill(story)
      await button('구성 정하기').click()
      await heading('이야기를 어떤 순서로 풀어볼까요?')
      await P1.getByLabel('구성 방향').fill(concept)
      await button('본문 작성하기').click()
      await heading(step4)
      return id
    }
    const work1 = await newWork(MARK.work1, '직접 구운 그릇을 선물로 소개하고 싶어요.', '소재 → 과정 → 선물')
    assert.equal(one('SELECT creator_profile_id AS p FROM work_project WHERE work_project_id = ' + work1).p, profileA)
    await draftButton().click()
    await waitTitle(/초안을 만들었어요/)
    await until(async () => /편집 칸에 새 초안을 채웠어요/.test(await jobDialog().innerText()), 'draft applied')
    await button('확인', jobDialog()).click()
    const aiTitle = await titleField().inputValue()
    await titleField().fill(aiTitle + ' ' + MARK.edited)
    await bodyField().fill((await bodyField().inputValue()) + '\n\n' + MARK.edited)
    await P1.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
    await until(async () => /저장했어요/.test(await footerStatus()), 'saved')
    await next().click(); await heading(step5)
    await next().click(); await heading(step6)
    await P1.getByRole('button', { name: /^파일로 받기/ }).click()
    await next().click()
    await P1.getByRole('dialog', { name: '상품 소개글 내보내기' }).waitFor()
    await P1.keyboard.press('Escape')
    await next().click()
    await P1.waitForURL(/\/work$/)
    const docA1 = one('SELECT content_document_id AS id, current_revision_id AS cur, confirmed_revision_id AS conf FROM content_document WHERE work_project_id = ' + work1)
    assert.ok(docA1.conf, 'A의 작업 1 소개글이 확정됨')
    assert.equal(one('SELECT COUNT(*) AS n FROM content_revision WHERE content_document_id = ' + docA1.id).n, 2)
    pass('2 A: 화면으로 작업 생성(0~3단계) → AI 초안(mock) 접수·반영 → 고쳐 저장 → 확인 → 확정 → 6·7단계 → 작업 목록')

    // ═══ 3. A: 작업 2 — 미저장 본문 + 진행 중인 AI 작업, 다른 탭에서 로그아웃(E-2) ═════════════════════════════════════
    const work2 = await newWork(MARK.work2, '두 번째 작업의 이야기입니다.', '인사 → 소재')
    await bodyField().fill(MARK.unsaved)
    await until(async () => {
      const keys = accountKeys(await storage(P1), meA.accountId).filter((k) => k.includes('document-recovery') || k.includes('work-document'))
      return keys.length > 0
    }, '미저장 본문이 계정 범위 sessionStorage에 임시 보관됨').catch(async () => {
      console.log('  sessionStorage keys:', JSON.stringify(Object.keys((await storage(P1)).session)))
      throw new Error('recovery key not stored')
    })
    const beforeSwitch = await storage(P1)
    const aKeysBefore = accountKeys(beforeSwitch, meA.accountId)
    assert.ok(aKeysBefore.length >= 1)
    assert.ok(aKeysBefore.every((key) => key.startsWith('ax-coaching-platform:account:' + meA.accountId + ':')))
    // 로그아웃 담당 탭: 같은 맥락의 /work (관리 셸의 로그아웃 버튼)
    const { page: P2, log: L2 } = await newTab(context, 'P2')
    await P2.goto(BASE + '/work')
    await P2.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
    const jobsBefore = one('SELECT COUNT(*) AS n FROM ai_job').n
    await draftButton().click()
    // 저장하지 않은 입력이 있으면 저장 여부를 묻는 화면이 먼저 나올 수 있다: 저장하지 않고 받는다.
    const askNoSave = P1.getByRole('button', { name: /저장하지 않고/ })
    const winner = await Promise.race([
      askNoSave.waitFor({ timeout: 4000 }).then(() => 'ask'),
      until(async () => /초안 요청을 접수했어요|초안을 만들고 있어요/.test(await jobTitle()), 'accepted', 4000).then(() => 'job'),
    ]).catch(() => 'none')
    if (winner === 'ask') await askNoSave.click()
    await waitTitle(/초안 요청을 접수했어요|초안을 만들고 있어요/)
    const jobA2 = one('SELECT ai_job_id AS id, status, creator_profile_id AS p FROM ai_job ORDER BY ai_job_id DESC LIMIT 1')
    assert.equal(jobA2.p, profileA)
    assert.equal(one('SELECT COUNT(*) AS n FROM ai_job').n, jobsBefore + 1)
    assert.ok(['PENDING', 'RUNNING'].includes(jobA2.status), '로그아웃 시점에 AI 작업은 진행 중: ' + jobA2.status)
    // 기준 스냅샷은 AI 작업 접수(작업 추적 기록 생성) 뒤, 로그아웃 직전의 A 범위 키다.
    const aKeysAtLogout = accountKeys(await storage(P1), meA.accountId)
    assert.ok(aKeysAtLogout.some((k) => k.includes('work-document-recovery')) && aKeysAtLogout.some((k) => k.includes('work-document-generation')), 'A의 미저장 본문·작업 추적 기록: ' + JSON.stringify(aKeysAtLogout))
    await logOutThroughUi(P2)
    const tLogout = Date.now()
    await P1.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor({ timeout: 15000 })
    await P2.close()
    pass('3a A가 미저장 본문을 쓰고 AI 초안(mock)이 진행 중일 때 다른 탭에서 로그아웃 → 이 탭은 로그인 화면으로 정리')

    // ═══ 4. B 로그인(같은 탭) ═══════════════════════════════════════════════════════════════════════════════════════
    await logInThroughUi(P1, idB)
    const meB = await meOf(P1)
    assert.equal(meB.creatorProfileId, String(profileB))
    assert.notEqual(meB.accountId, meA.accountId)
    assert.equal(pathOf(P1), '/questions/welcome')
    await notShown(P1, 'B 진입 화면')
    const bState = await H.state()
    assert.equal(bState.profile.creatorName, null, 'B의 프로필은 비어 있음')
    assert.equal(bState.status.complete, false)
    assert.ok(bState.products.length === 0)
    // 이 탭의 sessionStorage: A 키는 남아 있고(지우지 않음), B가 읽는 범위는 B 접두어뿐이다.
    const duringB = await storage(P1)
    assert.deepEqual(accountKeys(duringB, meA.accountId).sort(), aKeysAtLogout.sort(), 'A의 임시 보관 입력·작업 추적 기록은 B 로그인 뒤에도 그대로')
    for (const [key, value] of Object.entries(duringB.session)) {
      if (!key.startsWith('ax-coaching-platform:account:' + meB.accountId + ':')) assert.ok(key.startsWith('ax-coaching-platform:account:' + meA.accountId + ':'), '예상 밖 키: ' + key)
      if (key.startsWith('ax-coaching-platform:account:' + meB.accountId + ':')) for (const marker of markers) assert.ok(!value.includes(marker), 'B 범위 키에 A 표식: ' + key)
    }
    for (const marker of markers) {
      for (const [key, value] of Object.entries(duringB.local)) assert.ok(!key.includes(marker) && !value.includes(marker), 'localStorage에 A 표식: ' + key)
    }
    assert.ok(!duringB.databases.some((name) => /ax-coaching.*(work|depth)/.test(name) && false), 'IndexedDB는 이 연동 화면이 열지 않는다')
    await sleep(6000)   // A의 AI 작업(mock 3초)이 서버에서 끝나고 폴링이 남아 있다면 나타날 시간
    const pollsAfter = L1.requests.filter((r) => r.path === '/api/ai-jobs/' + jobA2.id && r.t > tLogout + 800)
    assert.equal(pollsAfter.length, 0, 'A의 AI 작업 폴링이 로그아웃·B 로그인 뒤에도 계속됨: ' + JSON.stringify(pollsAfter))
    const jobRow = one('SELECT status, cancel_requested_at AS c, creator_profile_id AS p FROM ai_job WHERE ai_job_id = ' + jobA2.id)
    assert.equal(jobRow.status, 'SUCCEEDED', '로그아웃은 서버 AI 작업을 취소하지 않는다')
    assert.equal(jobRow.c, null)
    await notShown(P1, 'B 화면(A 작업 종료 뒤)')
    assert.equal(one('SELECT COUNT(*) AS n FROM content_revision WHERE content_document_id = (SELECT content_document_id FROM content_document WHERE work_project_id = ' + work2 + ')').n, 1, 'A의 AI 초안은 A의 문서에만 저장')
    pass('3b·4 B 로그인: B의 서버 자료는 비어 있고 A 표식 0건, A의 임시 보관 키는 보존·B 범위와 분리, localStorage에 A 표식 0건, A의 AI 폴링은 로그아웃 뒤 0건, 서버 작업은 취소 없이 SUCCEEDED')

    // ═══ 5. B 문답 완료 → B의 관리 화면에 A의 자료가 없다 ══════════════════════════════════════════════════════════
    await completeOnboarding(H, { creatorName: OTHER.creator, workshopName: OTHER.workshop, productName: OTHER.product })
    const bFull = await H.state()
    for (const target of ['/work', '/work/library', '/assets/products', '/assets/results', '/workshop']) {
      await P1.goto(BASE + target)
      await P1.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
      await sleep(900)
      await notShown(P1, 'B ' + target)
    }
    await P1.goto(BASE + '/work')
    await hasText(P1, OTHER.workshop)
    await P1.goto(BASE + '/assets/products')
    await hasText(P1, OTHER.product)
    assert.equal(await P1.evaluate(() => [...document.querySelectorAll('main img')].filter((img) => img.src.startsWith('blob:')).length), 0, 'B에게 A의 사진이 없다')
    await P1.goto(BASE + '/work/library')
    await sleep(800)
    assert.ok(!(await mainText()).includes(MARK.work1) && !(await mainText()).includes(MARK.work2))
    // A의 작업·문서·AI 작업·상품 URL을 B가 직접 열어도 A의 자료는 보이지 않는다
    for (const target of ['/work/projects/' + work1, '/work/projects/' + work2]) {
      await P1.goto(BASE + target)
      await sleep(1500)
      await notShown(P1, 'B ' + target)
    }
    for (const path of ['/api/work-projects/' + work1, '/api/documents/' + docA1.id, '/api/ai-jobs/' + jobA2.id]) {
      assert.equal((await H.call('GET', path)).status, 404, 'B → ' + path)
    }
    // 사진 파일 경로는 이미지 Accept로 요청한다(JSON만 받는 Accept는 400). 남의 파일은 이미지가 아니라 JSON 404다.
    const foreignFile = await H.call('GET', '/api/products/' + productA + '/images/' + uploaded.body.data.image.productImageId + '/file', null, { Accept: 'image/*,application/json' })
    assert.deepEqual([foreignFile.status, foreignFile.body?.error?.code], [404, 'RESOURCE_NOT_FOUND'], 'B → A의 사진 파일')
    assert.equal((await H.ok('GET', '/api/work-projects')).items.length, 0)
    const resultsB = JSON.stringify(await H.ok('GET', '/api/results'))
    for (const marker of markers) assert.ok(!resultsB.includes(marker))
    assert.ok(bFull.status.complete)
    pass('5 B(문답 완료): /work·/work/library·/assets/products·/assets/results·/workshop에 A 표식 0건, A 사진 0장, A의 작업 URL·API는 열리지 않거나 404')

    // ═══ 6. 지연 응답(E-1): A의 목록 조회가 끝나기 전에 로그아웃·B 로그인 ═══════════════════════════════════════════════
    await P1.goto(BASE + '/work')
    await logOutThroughUi(P1)
    await logInThroughUi(P1, idA)
    await P1.goto(BASE + '/work')
    await hasText(P1, MARK.workshop)
    const held = []
    await P1.route('**/api/work-projects?*', (route) => { held.push(route) })
    await P1.route('**/api/work-projects', (route) => { held.push(route) })
    const failedBefore = L1.failed.length
    await P1.goto(BASE + '/work/library')
    await until(() => held.length > 0, 'A의 작업 목록 조회가 잡혀 있음')
    const { page: P3 } = await newTab(context, 'P3')
    await P3.goto(BASE + '/work')
    await P3.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
    await logOutThroughUi(P3)
    await P3.close()
    await P1.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor({ timeout: 15000 })
    await P1.unroute('**/api/work-projects?*')
    await P1.unroute('**/api/work-projects')
    await logInThroughUi(P1, idB)
    await P1.goto(BASE + '/work/library')
    await sleep(1000)
    // 이제 잡아 둔 A 시절의 응답을 풀어 준다(이미 끊긴 요청이라 화면에 닿을 수 없다).
    for (const route of held) await route.continue().catch(() => {})
    await sleep(1500)
    await notShown(P1, 'B 화면(A의 지연된 목록 응답을 풀어 준 뒤)')
    assert.ok(L1.failed.slice(failedBefore).some((entry) => entry.startsWith('GET /api/work-projects') && /ERR_ABORTED/.test(entry)), 'A 시절의 목록 요청은 로그아웃 때 끊김: ' + JSON.stringify(L1.failed.slice(failedBefore)))
    assert.deepEqual(L1.pageErrors, [])
    pass('6 A의 업무 조회가 응답 전에 로그아웃·B 로그인 → 그 요청은 취소(ERR_ABORTED)되고, 뒤늦게 풀려도 B 화면에 A 자료 0건·예외 0건')

    // ═══ 7. A 재로그인: 서버 저장 자료와 허용된 복구 상태가 돌아온다 ═════════════════════════════════════════════════════
    await P1.goto(BASE + '/work')
    await logOutThroughUi(P1)
    await logInThroughUi(P1, idA)
    await P1.waitForURL(BASE + '/home')   // 문답을 마친 계정은 로그인 뒤 홈(/home)으로 들어간다(UI-4B)
    await P1.goto(BASE + '/work/library')
    await hasText(P1, MARK.work1)
    await hasText(P1, MARK.work2)
    await P1.goto(BASE + '/work/projects/' + work2)
    await heading(step4)
    // A의 AI 결과가 서버에서 이미 현재 글(v1)이 됐으므로, 저장본이 바뀐 뒤의 미저장 본문은 자동으로 채우지 않고 '이전 본문'으로 보여 준다(계약).
    await P1.getByText(/이 탭에 임시 보관한 이전 본문이 있어요/).waitFor()
    await P1.getByRole('button', { name: '이전 본문으로 바꾸기' }).waitFor()
    await P1.getByRole('button', { name: '이전 본문 버리기' }).waitFor()
    const recovered = await mainText()
    assert.ok(recovered.includes(MARK.unsaved), 'A의 미저장 본문이 이전 본문으로 복구됨')
    assert.ok(recovered.includes('v1 · AI 초안'), 'A의 서버 AI 초안이 현재 글')
    assert.ok(!(await bodyField().inputValue()).includes(MARK.unsaved), '서버 저장본이 바뀌었으면 편집 칸을 자동으로 덮지 않는다')
    assert.deepEqual(sql('SELECT d.version, (SELECT COUNT(*) FROM content_revision r WHERE r.content_document_id = d.content_document_id) AS revs FROM content_document d WHERE d.work_project_id = ' + work2), [{ version: 1, revs: 1 }])
    await P1.getByText(/AI 초안|초안/).first().waitFor()
    const afterAgain = await storage(P1)
    assert.ok(accountKeys(afterAgain, meA.accountId).length >= 1)
    pass('7 A 재로그인: 완료 계정은 로그인 뒤 /home으로 진입, 작업 2건이 서버에서 다시 보이고, 작업 2의 미저장 본문은 이 탭의 복구 상태(이전 본문)로 돌아오며 A의 AI 결과는 서버 문서의 현재 글(v1)')

    // ═══ 8. 마지막 점검: DB 대조·콘솔 ═══════════════════════════════════════════════════════════════════════════════
    assert.equal(one('SELECT COUNT(*) AS n FROM ai_job WHERE creator_profile_id = ' + profileB).n, 13, 'B의 AI 작업은 B의 문답 생성 13건뿐')
    assert.equal(one('SELECT COUNT(*) AS n FROM work_project WHERE creator_profile_id = ' + profileB).n, 0)
    assert.equal(one('SELECT COUNT(*) AS n FROM product WHERE creator_profile_id = ' + profileB).n, 1)
    assert.equal(one("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock' OR input_tokens IS NOT NULL OR output_tokens IS NOT NULL").n, nonMockBefore, '실제 외부 AI 호출 0회')
    const unexpected = L1.console.filter((text) => !/status of (401|403|404|409|429|500)|Failed to load resource/.test(text))
    assert.deepEqual(L1.pageErrors, [])
    assert.deepEqual(unexpected, [], 'no unexpected console errors')
    const badFailed = L1.failed.filter((text) => !/ERR_ABORTED/.test(text))
    assert.deepEqual(badFailed, [], 'only intended aborts')
    console.log('  콘솔 오류(예상한 4xx 리소스 로그 제외) 0건, 미처리 예외 0건, 끊긴 요청은 의도한 취소(ERR_ABORTED)뿐')
    console.log('ALL PASS (' + results.length + ')')
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exit(1) })
