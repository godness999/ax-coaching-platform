// AUTH-2-3-B·C 실제 브라우저 검증: 회원가입·로그인 오류 처리, 보호 라우트, 새로고침, 로그아웃 뒤 뒤로 가기, 세션 무효화, CSRF 실패.
// 실행 절차는 lib.cjs 머리말과 같다. 격리 스키마(ax_coaching_auth_isolated_test)에 계정·프로필 행을 남긴다(지우지 않음).
const { BASE, assert, sleep, until, launch, open, harness, dbRows, spend, uniq, PASSWORD, signUpThroughUi, logInThroughUi, logOutThroughUi, pathOf, SCHEMA } = require('./lib.cjs')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: SCHEMA }])
  const browser = await launch()
  const results = []
  const pass = (name) => { results.push(name); console.log('PASS ' + name) }
  try {
    const { context, page, log } = await open(browser, 'basics')
    const field = (label) => page.getByLabel(label, { exact: true })
    const submit = (name) => page.getByRole('button', { name, exact: true })
    const alertText = async () => (await page.getByRole('alert').allInnerTexts()).join(' | ')
    const apiCalls = (method, pattern) => log.requests.filter((r) => r.method === method && pattern.test(r.path))
    const id = uniq('basic')

    // ---- C-1 비인증 업무 URL: 모두 로그인으로, 업무 API는 한 번도 부르지 않는다 ----------------------------------------
    for (const target of ['/work', '/work/projects/123', '/assets/products', '/questions/welcome', '/work/library', '/workshop?panel=settings']) {
      await page.goto(BASE + target)
      await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
      assert.equal(new URL(page.url()).pathname, '/login', target)
    }
    assert.equal(log.requests.filter((r) => !r.path.startsWith('/api/auth/')).length, 0, 'anonymous visits never reach business APIs')
    assert.ok(apiCalls('GET', /^\/api\/auth\/me$/).length >= 6)
    await page.goto(BASE + '/signup')
    await page.getByRole('heading', { level: 1, name: '회원가입', exact: true }).waitFor()
    pass('C-1 비인증: 업무·작업 상세 URL 6종은 모두 /login, 업무 API 요청 0건, /signup은 열림')

    // ---- B-1 가입 입력 검증: 서버 요청 없이 화면에서 막는다 ---------------------------------------------------------------
    const signupsBefore = apiCalls('POST', /\/api\/auth\/signup$/).length
    await field('아이디').fill('ab')
    await page.locator('#auth-password').fill('short')
    await page.locator('#auth-password-confirmation').fill('different')
    await submit('회원가입').click()
    for (const text of ['4자 이상', '15자 이상', '일치하지 않아요']) await page.getByText(text).first().waitFor()
    await field('아이디').fill('bad*id!')
    await submit('회원가입').click()
    await page.getByText('영문, 숫자, 밑줄(_), 하이픈(-)만 사용 가능합니다.').waitFor()
    assert.equal(apiCalls('POST', /\/api\/auth\/signup$/).length, signupsBefore, 'invalid input is stopped on the client')
    pass('B-1 잘못된 아이디·짧은 비밀번호·불일치는 화면 오류만, 가입 요청 0건')

    // ---- B-4 요청 처리 중 중복 제출 방지 ---------------------------------------------------------------------------------
    await spend('signup')
    await field('아이디').fill(id)
    await page.locator('#auth-password').fill(PASSWORD)
    await page.locator('#auth-password-confirmation').fill(PASSWORD)
    await page.route('**/api/auth/signup', async (route) => { await sleep(1200); await route.continue() })
    await submit('회원가입').click()
    await page.getByRole('button', { name: '회원가입 중…' }).waitFor()
    assert.equal(await page.getByRole('button', { name: '회원가입 중…' }).isDisabled(), true)
    await page.getByRole('button', { name: '회원가입 중…' }).click({ force: true, timeout: 500 }).catch(() => {})
    await page.getByRole('status').filter({ hasText: '가입했어요' }).waitFor()
    await page.unroute('**/api/auth/signup')
    assert.equal(apiCalls('POST', /\/api\/auth\/signup$/).length, signupsBefore + 1, 'one signup request for a double click')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM user_account WHERE login_id = '" + id + "'")[0].n, 1)
    pass('B-4 가입 처리 중 버튼 비활성·중복 클릭에도 서버 요청과 계정 행은 1개')

    // ---- B-3 중복 아이디: 다른 맥락(비로그인)에서 같은 아이디로 가입 ---------------------------------------------------------
    await spend('signup')
    await page.goto(BASE + '/signup')
    await field('아이디').fill(id.toUpperCase())   // 대소문자는 소문자로 저장되므로 같은 아이디다
    await page.locator('#auth-password').fill(PASSWORD)
    await page.locator('#auth-password-confirmation').fill(PASSWORD)
    await submit('회원가입').click()
    await page.getByText('이미 사용 중인 아이디입니다.').waitFor()
    assert.equal(new URL(page.url()).pathname, '/signup')
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM user_account WHERE login_id = '" + id + "'")[0].n, 1)
    pass('B-3 대소문자만 다른 중복 아이디는 화면 오류, 계정 행 1개 유지')

    // ---- B-5 네트워크 오류·서버 오류: 화면에 머물고 입력을 보존한다 ---------------------------------------------------------
    await page.goto(BASE + '/login')
    await field('아이디').fill(id)
    await page.locator('#auth-password').fill(PASSWORD)
    await page.route('**/api/auth/login', (route) => route.abort('failed'))
    await submit('로그인').click()
    await page.getByText('서버에 연결할 수 없어요').waitFor()
    await page.unroute('**/api/auth/login')
    assert.equal(await field('아이디').inputValue(), id)
    await page.route('**/api/auth/login', (route) => route.fulfill({ status: 500, contentType: 'application/json',
      body: JSON.stringify({ error: { code: 'INTERNAL_ERROR', message: '서버에서 요청을 처리하지 못했어요.', fieldErrors: [], details: {} }, meta: { requestId: 'req_x', replayed: false } }) }))
    await submit('로그인').click()
    await page.getByText('서버에서 요청을 처리하지 못했어요.').waitFor()
    await page.unroute('**/api/auth/login')
    assert.equal(new URL(page.url()).pathname, '/login')
    pass('B-5 네트워크 중단·서버 500은 안내만 보이고 /login에 머물며 입력 유지')

    // ---- B-6 틀린 비밀번호 → 오류, 올바른 로그인 → 신규 사용자는 문답 소개로 ---------------------------------------------------
    await spend('login', 2)
    await page.locator('#auth-password').fill(PASSWORD + '-wrong')
    await submit('로그인').click()
    await page.getByText('아이디 또는 비밀번호를 확인해 주세요.').waitFor()
    assert.equal((await context.cookies()).filter((c) => c.name === 'JSESSIONID').length <= 1, true)
    const preLoginSession = (await context.cookies()).find((c) => c.name === 'JSESSIONID')?.value ?? null
    await page.locator('#auth-password').fill(PASSWORD)
    await submit('로그인').click()
    await page.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
    await page.waitForURL(BASE + '/questions/welcome')
    const sessionAfter = (await context.cookies()).find((c) => c.name === 'JSESSIONID')?.value
    assert.ok(sessionAfter && sessionAfter !== preLoginSession, 'login rotates the session id')
    const onboardingReads = apiCalls('GET', /^\/api\/onboarding$/).length
    assert.ok(onboardingReads >= 1, 'the new account loads its own server data')
    const loaded = await harness(page).state()
    assert.equal(loaded.profile.creatorName, null)
    assert.equal(loaded.status.complete, false)
    pass('B-6 틀린 비밀번호 오류 → 올바른 로그인은 세션 ID 교체, 신규 사용자는 /questions/welcome, 서버 문답 자료 로드')

    // ---- C-2·C-3 로그인 상태: 인증 페이지 재접근, 새로고침 ----------------------------------------------------------------
    for (const target of ['/login', '/signup']) {
      await page.goto(BASE + target)
      await page.waitForURL(BASE + '/questions/welcome')
    }
    await page.reload()
    await page.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
    assert.equal(pathOf(page), '/questions/welcome')
    pass('C-2·C-3 로그인 뒤 /login·/signup은 진입 화면으로, 새로고침해도 세션 유지')

    // ---- C-5 세션 무효화: 서버가 모르는 세션으로 업무 쓰기 → 로그인 화면으로 정리 ----------------------------------------------
    await page.getByRole('link', { name: /작가님 이야기 시작하기/ }).or(page.getByRole('button', { name: /작가님 이야기 시작하기/ })).first().click()
    await page.waitForURL(/\/questions\/about/)
    await field('어떻게 불러드릴까요? (필수)').fill('사라질 이름')
    await field('주로 어떤 작업을 하시나요? (필수)').fill('유기')
    await context.clearCookies()   // 서버에서 세션이 만료·무효화된 것과 같은 상태(쿠키 없음)
    const profileWritesBefore = log.responses.filter((r) => r.method === 'PATCH' && r.path === '/api/creator-profile').length
    await page.getByRole('button', { name: '작품 이야기로', exact: true }).click()
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    assert.equal(new URL(page.url()).pathname, '/login')
    const lost = log.responses.filter((r) => r.method === 'PATCH' && r.path === '/api/creator-profile')
    assert.ok(lost.length > profileWritesBefore && lost.at(-1).status === 401, 'the write was refused with 401: ' + JSON.stringify(lost))
    assert.equal(lost.length - profileWritesBefore, 1, 'a refused write is not resent automatically')
    assert.equal(dbRows("SELECT creator_name FROM creator_profile p JOIN user_account a ON a.creator_profile_id = p.creator_profile_id WHERE a.login_id = '" + id + "'")[0].creator_name, null, 'nothing was saved')
    await page.goto(BASE + '/work')
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    pass('C-5 세션 무효화 뒤 업무 쓰기는 401 1회(자동 재전송 없음)·저장 0건 → /login, 업무 URL 재접근도 /login')

    // ---- C-6 CSRF 실패: 쓰기는 한 번만 거절되고 자동 재전송 없음, 다음 사용자 동작은 새 토큰으로 성공 ------------------------------------
    await spend('login')
    await logInThroughUi(page, id)
    await page.goto(BASE + '/questions/about?step=0')
    await field('어떻게 불러드릴까요? (필수)').fill('토큰 시험')
    await field('주로 어떤 작업을 하시나요? (필수)').fill('유기')
    let tampered = 0
    await page.route('**/api/creator-profile', async (route) => {
      if (route.request().method() === 'PATCH' && tampered === 0) {
        tampered++
        await route.continue({ headers: { ...route.request().headers(), 'x-csrf-token': 'tampered-token-value' } })
      } else await route.continue()
    })
    const csrfFetchesBefore = apiCalls('GET', /^\/api\/auth\/csrf$/).length
    const patchesBefore = apiCalls('PATCH', /^\/api\/creator-profile$/).length
    await page.getByRole('button', { name: '작품 이야기로', exact: true }).click()
    await until(() => log.responses.some((r) => r.method === 'PATCH' && r.path === '/api/creator-profile' && r.status === 403), 'CSRF 403 observed')
    await sleep(2500)
    assert.equal(apiCalls('PATCH', /^\/api\/creator-profile$/).length - patchesBefore, 1, 'the refused write is not resent on its own')
    assert.equal(dbRows("SELECT creator_name FROM creator_profile p JOIN user_account a ON a.creator_profile_id = p.creator_profile_id WHERE a.login_id = '" + id + "'")[0].creator_name, null)
    assert.equal(new URL(page.url()).pathname, '/questions/about', 'stays on the form, input kept')
    assert.equal(await field('어떻게 불러드릴까요? (필수)').inputValue(), '토큰 시험')
    console.log('  CSRF 거절 뒤 화면 알림: ' + JSON.stringify(await alertText()))
    await page.getByRole('button', { name: '작품 이야기로', exact: true }).click()
    await page.waitForURL(/\/questions\/about\?step=1/)
    assert.ok(apiCalls('GET', /^\/api\/auth\/csrf$/).length > csrfFetchesBefore, 'a fresh CSRF token was fetched for the next write')
    assert.equal(dbRows("SELECT creator_name FROM creator_profile p JOIN user_account a ON a.creator_profile_id = p.creator_profile_id WHERE a.login_id = '" + id + "'")[0].creator_name, '토큰 시험')
    await page.unroute('**/api/creator-profile')
    pass('C-6 CSRF 403은 쓰기 1회만 거절·자동 재전송 없음·입력 유지, 사용자의 다음 동작은 새 토큰으로 저장')

    // ---- C-4 로그아웃 뒤 뒤로 가기·업무 URL·다시 로그인 후 위치 복구 ---------------------------------------------------------------
    await page.goto(BASE + '/questions/about?step=1')
    await page.getByRole('button', { name: '로그아웃', exact: true }).waitFor()
    const logoutBefore = apiCalls('POST', /\/api\/auth\/logout$/).length
    await logOutThroughUi(page)
    assert.equal(apiCalls('POST', /\/api\/auth\/logout$/).length, logoutBefore + 1)
    const afterLogoutIndex = log.requests.length
    await page.goBack()
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    assert.equal(new URL(page.url()).pathname, '/login', 'back after logout never shows the business screen')
    await page.goto(BASE + '/questions/about?step=1')
    await page.getByRole('heading', { level: 1, name: '로그인', exact: true }).waitFor()
    const businessAfterLogout = log.requests.slice(afterLogoutIndex).filter((r) => !r.path.startsWith('/api/auth/')).length
    assert.equal(businessAfterLogout, 0, 'no business API request between logout and the next login')
    await spend('login')
    await logInThroughUi(page, id)
    await page.waitForURL(/\/questions\//)
    const resumed = pathOf(page)
    assert.ok(resumed.startsWith('/questions/'), 'resumes inside the questions: ' + resumed)
    console.log('  재로그인 진입 위치: ' + resumed + ' (로그아웃~재로그인 사이 업무 API 요청 ' + businessAfterLogout + '건)')
    pass('C-4 로그아웃 뒤 뒤로 가기·업무 URL은 /login, 재로그인하면 서버에 저장한 위치로 복구')

    // ---- B-7 로그인 요청 제한 429: 같은 계정 5회 실패 뒤 맞는 비밀번호도 거절, 안내 문구 ---------------------------------------------
    await logOutThroughUi(page)
    const lockId = uniq('lock')
    await spend('signup'); await spend('login', 6)
    await page.goto(BASE + '/signup')
    await field('아이디').fill(lockId)
    await page.locator('#auth-password').fill(PASSWORD)
    await page.locator('#auth-password-confirmation').fill(PASSWORD)
    await submit('회원가입').click()
    await page.getByRole('status').filter({ hasText: '가입했어요' }).waitFor()
    await field('아이디').fill(lockId)
    for (let i = 1; i <= 5; i++) {
      await page.locator('#auth-password').fill(PASSWORD + '-wrong-' + i)
      await submit('로그인').click()
      await page.getByText('아이디 또는 비밀번호를 확인해 주세요.').waitFor()
    }
    await page.locator('#auth-password').fill(PASSWORD)
    await submit('로그인').click()
    await page.getByText(/요청이 많아요\. \d+초 뒤 다시 시도해 주세요\./).waitFor()
    assert.equal(new URL(page.url()).pathname, '/login')
    assert.equal(await page.getByRole('button', { name: '로그아웃', exact: true }).count(), 0)
    pass('B-7 로그인 5회 실패 뒤 6번째는 429 "요청이 많아요. N초 뒤 다시 시도해 주세요." 안내, 로그인되지 않음')

    // ---- 콘솔·요청 실패 점검 -------------------------------------------------------------------------------------------------
    const unexpectedConsole = log.console.filter((text) => !/status of (401|403|409|429|500)|Failed to load resource/.test(text))
    assert.deepEqual(log.pageErrors, [], 'no uncaught page errors')
    assert.deepEqual(unexpectedConsole, [], 'no unexpected console errors')
    // 의도한 중단: 로그인 요청 route.abort(ERR_FAILED), 계정 확인·세션 교체 때 취소된 조회(ERR_ABORTED)
    const unexpectedFailed = log.failed.filter((text) => !/ERR_ABORTED/.test(text) && text !== 'POST /api/auth/login net::ERR_FAILED')
    assert.deepEqual(unexpectedFailed, [])
    console.log('  콘솔 오류(예상한 4xx/5xx 리소스 로그 제외) 0건, 미처리 예외 0건, 요청 실패는 의도한 중단뿐: ' + JSON.stringify(log.failed))
    console.log('ALL PASS (' + results.length + ')')
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exit(1) })
