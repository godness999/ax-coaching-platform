// W2-7 확정 상품 소개글 결과물 목록 실서버 브라우저 검증:
// 브라우저(Chromium) → Vite 프록시 → Spring Boot(AI_PROVIDER=mock) → V12 격리 MySQL(ax_coaching_auth_isolated_test).
// 실행 절차는 ../auth-frontend/lib.cjs 머리말과 같다(서버 인자 --ai.mock-delay=PT1S 이상). 실제 외부 AI 호출은 없다.
//   PW_CORE=<playwright-core> BASE=http://127.0.0.1:5187 OUT=<git 제외 폴더> node live-results.cjs --isolated
// 계정 A·B는 실제 화면 가입·로그인으로 만들고 문답·작업·문서·버전은 로그인 세션을 붙인 실제 API로 준비한다(우회 없음).
// 검토(EP-RV-01)·반영(EP-RV-05)도 실제 API이며 제공자는 서버 mock이다. 격리 스키마에 행을 남긴다(지우지 않음).
const path = require('node:path')
const fs = require('node:fs')
const { assert, sleep, until, launch, open, newTab, harness, dbRows, uniq, signUpThroughUi, logInThroughUi, logOutThroughUi, BASE, SCHEMA } = require('../auth-frontend/lib.cjs')
const { completeOnboarding, key } = require('../auth-frontend/onboarding-fixture.cjs')

const OUT = process.env.OUT || path.join(require('node:os').tmpdir(), 'w2-7-out')
fs.mkdirSync(OUT, { recursive: true })
const pass = (line) => console.log('PASS ' + line)

// 모의 검토는 ‘공백 두 칸이 든 문장부호 끝 줄’마다 공백 정리 제안을 만든다.
const TITLE_A = 'A 방짜 그릇 소개글'
const V1_BODY = ['작가가  직접 두드려 만들었어요.', '유기를  여러 번 달궈 단단해요.', '선물로  드리기 좋아요.'].join('\n')
const TITLE_B = 'B 놋쇠 접시 소개글'
const BODY_B = 'B 작가만의 소개 본문이에요.'

const resultsOf = (H) => H.ok('GET', '/api/results').then((d) => d.items)

async function overflow(page) {
  return page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
}

async function gotoResults(page, route = '/assets/results') {
  await page.goto(BASE + route)
  await page.getByRole('heading', { name: '확정한 결과물을 꺼내 써요.' }).waitFor()
  await until(async () => !(await page.getByText('확정 결과물을 불러오고 있어요.').count()), '목록 불러오기 완료')
}

const card = (page, title, version) => page.getByRole('button', { name: title + ' v' + version + ' 열기' })

// 내보내기 마법사(형식 → 옵션 확인 → 파일 받기)로 TXT 한 개를 받는다. 대화상자 이름은 소개글 단일 대상이면 ‘상품 소개글 내보내기’.
async function exportTxt(page, dialogName) {
  const dialog = page.getByRole('dialog', { name: dialogName })
  await dialog.waitFor()
  await dialog.getByRole('button', { name: /TXT 문서/ }).click()
  await dialog.getByRole('button', { name: '다음으로' }).click()
  const [download] = await Promise.all([page.waitForEvent('download'), dialog.getByRole('button', { name: '파일 받기' }).click()])
  const file = path.join(OUT, 'dl-' + Date.now() + '-' + download.suggestedFilename())
  await download.saveAs(file)
  const name = download.suggestedFilename()
  const text = fs.readFileSync(file, 'utf8')
  await dialog.getByRole('button', { name: '원래 화면으로' }).click()
  return { name, text }
}

async function prepareDescription(H, productName, title, body, workTitle) {
  const done = await completeOnboarding(H, { creatorName: '시험 작가', workshopName: productName + ' 공방', productName })
  let work = await H.ok('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId: done.primaryProductId, title: workTitle }, { 'Idempotency-Key': key() })
  const workId = work.workProjectId
  work = await H.ok('PATCH', '/api/work-projects/' + workId, { expectedVersion: work.version, context: '선물할 그릇을 찾는 분께 소개하고 싶어요.', concept: '소재 → 만드는 과정 → 쓰는 법', step: 3 })
  const prepared = await H.ok('POST', '/api/work-projects/' + workId + '/document')
  const docId = prepared.document.contentDocumentId
  const v1 = await H.ok('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: prepared.document.version, title, body })
  const confirmed = await H.ok('PUT', '/api/documents/' + docId + '/confirmation', { expectedVersion: v1.document.version, contentRevisionId: v1.revision.contentRevisionId })
  return { done, workId, docId, v1Id: v1.revision.contentRevisionId, docVersion: confirmed.document.version, productId: done.primaryProductId }
}

;(async () => {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.equal(dbRows('SELECT DATABASE() AS db')[0].db, SCHEMA)
  const nonMockBefore = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
  const browser = await launch()
  try {
    // ── 준비: 계정 A(실제 가입·로그인) → 문답 완료 → 작업·문서 → v1 저장·확정
    const a = await open(browser, 'A')
    const pageA = a.page
    const loginA = uniq('w27a')
    await signUpThroughUi(pageA, loginA)
    await logInThroughUi(pageA, loginA)
    const HA = harness(pageA)
    const A = await prepareDescription(HA, 'A 방짜 그릇', TITLE_A, V1_BODY, 'W2-7 A 작업')
    pass('준비(A): 화면 가입·로그인 → 문답 완료 → 상품 소개글 v1 저장·확정 (doc ' + A.docId + ', v1 ' + A.v1Id + ')')

    // ── A. 기존 결과물 + B. 확정된 상품 소개글 (1280×900)
    await pageA.setViewportSize({ width: 1280, height: 900 })
    await gotoResults(pageA)
    const baseline = await resultsOf(HA)
    const onboardingRows = baseline.filter((r) => r.resultSource !== null)
    const descRows1 = baseline.filter((r) => r.resultSource === null)
    assert.ok(onboardingRows.length >= 8, '문답 결과물 8종 이상: ' + onboardingRows.length)
    assert.equal(descRows1.length, 1)
    for (const t of ['전체', '브랜드 문서', '디자인 자산', '단계 정리', '상품 소개글']) assert.ok(await pageA.getByRole('tab', { name: t, exact: true }).count(), '탭 ' + t)
    await card(pageA, TITLE_A, 1).waitFor()
    assert.equal(await pageA.locator('article').count(), baseline.length, '카드 수 = 서버 결과 수')
    await pageA.getByRole('tab', { name: '단계 정리', exact: true }).click()
    assert.ok(await pageA.locator('article').count() >= 5)
    await pageA.getByRole('tab', { name: '전체', exact: true }).click()
    assert.equal(await overflow(pageA), 0, '1280 가로 스크롤 없음')
    await pageA.screenshot({ path: path.join(OUT, 'a-list-1280.png') })
    pass('A·B 기존 문답 결과물 ' + onboardingRows.length + '개와 확정한 상품 소개글 v1이 한 목록에 보임, 탭 5종, 카드 ' + baseline.length + '개')

    // ── C. AI 검토·반영 → 미확정 v2는 목록에 없음 → 확정하면 포함
    const docV = (await HA.ok('GET', '/api/documents/' + A.docId)).document.version
    const accepted = await HA.call('POST', '/api/documents/' + A.docId + '/reviews', { expectedVersion: docV, contentRevisionId: A.v1Id }, { 'Idempotency-Key': key() })
    assert.equal(accepted.status, 202, JSON.stringify(accepted.body))
    let job
    await until(async () => { job = await HA.ok('GET', accepted.body.data.statusUrl); assert.notEqual(job.status, 'FAILED', JSON.stringify(job)); return job.status === 'SUCCEEDED' }, '검토 작업 성공', 60000)
    assert.equal(job.simulated, true)
    const detail = await HA.ok('GET', job.result.url)
    assert.equal(detail.suggestions.length, 3)
    const [s1, , s3] = detail.suggestions
    const applied = await HA.call('POST', '/api/reviews/' + detail.review.contentReviewId + '/apply', {
      expectedDocumentVersion: docV, suggestions: [{ contentReviewSuggestionId: s1.contentReviewSuggestionId, expectedVersion: s1.version }, { contentReviewSuggestionId: s3.contentReviewSuggestionId, expectedVersion: s3.version }] })
    assert.equal(applied.status, 201, JSON.stringify(applied.body))
    const v2 = applied.body.data.revision
    assert.equal(v2.sourceType, 'REVIEW_APPLIED')
    assert.equal(v2.confirmedAt, null)
    const V2_BODY = v2.body
    assert.notEqual(V2_BODY, V1_BODY)
    const dbV2 = dbRows('SELECT revision_no AS no, source_type AS src, confirmed_at AS at FROM content_revision WHERE content_document_id = ' + Number(A.docId) + ' ORDER BY revision_no')
    assert.deepEqual(dbV2.map((r) => [r.no, r.src, r.at === null]), [[1, 'MANUAL_EDIT', false], [2, 'REVIEW_APPLIED', true]])
    assert.equal((await resultsOf(HA)).filter((r) => r.resultSource === null).length, 1, '미확정 v2는 결과물이 아님(API)')
    await gotoResults(pageA)
    assert.equal(await card(pageA, TITLE_A, 1).count(), 1)
    assert.equal(await pageA.locator('article').count(), baseline.length, '반영만 하면 목록 불변(미확정 v2 제외)')
    assert.equal(await pageA.evaluate((t) => document.body.textContent.includes(t), V2_BODY.split('\n')[0]), false, '미확정 본문이 화면 어디에도 없음(공백까지 정확히 비교)')
    pass('C-1 EP-RV-01·05(mock)로 REVIEW_APPLIED v2 생성(미확정) → API·화면 모두 기존 확정본 v1만 표시')
    const confirmV2 = await HA.call('PUT', '/api/documents/' + A.docId + '/confirmation', { expectedVersion: applied.body.data.document.version, contentRevisionId: v2.contentRevisionId })
    assert.equal(confirmV2.status, 200, JSON.stringify(confirmV2.body))
    await gotoResults(pageA)
    assert.equal(await pageA.locator('article').count(), baseline.length + 1)
    const v2Title = v2.title
    await card(pageA, v2Title, 2).waitFor()
    const listed = (await resultsOf(HA)).filter((r) => r.resultSource === null)
    assert.deepEqual(listed.map((r) => [r.version, r.sourceType, r.latestConfirmed]), [[1, 'MANUAL_EDIT', false], [2, 'REVIEW_APPLIED', true]])
    assert.equal(listed[0].documentId, listed[1].documentId)
    pass('C-2 v2를 사용자가 확정 → 새 확정 이력 포함(v1 MANUAL_EDIT·v2 REVIEW_APPLIED, 최신 확정본은 v2)')

    // ── D. 과거 버전 보호 + 상세 + 확정 이력
    await card(pageA, TITLE_A, 1).click()
    const detailDialog = pageA.getByRole('dialog')
    await detailDialog.waitFor()
    assert.ok(await detailDialog.getByRole('article', { name: '확정 본문' }).innerText().then((t) => t.includes(V1_BODY.split('\n')[0])))
    assert.equal(await detailDialog.getByRole('article', { name: '확정 본문' }).innerText().then((t) => t.includes('v2')), false)
    const bodyText = await detailDialog.getByRole('article', { name: '확정 본문' }).locator('p').innerText()
    assert.equal(bodyText, V1_BODY, 'v1 상세 본문이 v1 확정 원문과 정확히 같음')
    const text1 = await detailDialog.innerText()
    assert.ok(text1.includes('직접 작성·수정') && text1.includes('연결 상품') && text1.includes('A 방짜 그릇'), '출처와 연결 상품 표시')
    assert.ok(await detailDialog.getByRole('link', { name: '작업 화면에서 보기' }).getAttribute('href').then((h) => h === '/work/projects/' + A.workId))
    const history = detailDialog.getByRole('region', { name: '이 소개글의 확정 이력' })
    assert.equal(await history.getByRole('button').count(), 2)
    assert.equal(await history.locator('[aria-current="true"]').count(), 1)
    await history.getByRole('button', { name: /^v2 / }).click()
    const body2 = await detailDialog.getByRole('article', { name: '확정 본문' }).locator('p').innerText()
    assert.equal(body2, V2_BODY)
    assert.ok((await detailDialog.innerText()).includes('검토 제안 반영'))
    await history.getByRole('button', { name: /^v1 / }).click()
    assert.equal(await detailDialog.getByRole('article', { name: '확정 본문' }).locator('p').innerText(), V1_BODY)
    pass('D 상세: v1은 확정 당시 제목·본문 그대로, 같은 문서 확정 이력으로 v2(검토 제안 반영)와 오가도 섞이지 않음, 연결 상품·작업 링크(/work/projects/' + A.workId + ')')

    // ── F(내보내기, 상세에서): v1 TXT, 요청 집계
    const before = a.log.requests.length
    await detailDialog.getByRole('button', { name: '내보내기' }).click()
    const f1 = await exportTxt(pageA, '상품 소개글 내보내기')
    assert.equal(f1.text, V1_BODY)
    assert.ok(/_v1\.txt$/.test(f1.name) && f1.name.includes('A_방짜_그릇_소개글') || /_v1\.txt$/.test(f1.name), '파일명 ' + f1.name)
    await detailDialog.getByRole('button', { name: '목록으로 돌아가기' }).click()
    const card2 = pageA.locator('article[aria-labelledby="result-' + v2.contentRevisionId + '"]')
    await card2.getByRole('button', { name: '내보내기' }).click()
    const f2 = await exportTxt(pageA, '상품 소개글 내보내기')
    assert.equal(f2.text, V2_BODY)
    assert.ok(/_v2\.txt$/.test(f2.name), '파일명 ' + f2.name)
    const exportRequests = a.log.requests.slice(before)
    assert.deepEqual(exportRequests.filter((r) => r.method !== 'GET'), [], '내보내기 중 쓰기 요청 없음')
    assert.deepEqual(exportRequests.filter((r) => /ai-jobs|\/reviews|generations/.test(r.path)), [], '내보내기 중 AI 요청 없음')
    pass('F 내보내기: 과거 확정본 v1과 최신 확정본 v2를 각각 TXT로 받음(' + f1.name + ', ' + f2.name + '), 본문 일치, 쓰기·AI 요청 0 (요청 ' + exportRequests.length + '건 모두 GET)')

    // ── A(기존 결과물 내보내기 회귀): 문답 결과물은 기존 대화상자(결과물·확정 버전 선택)로 같은 본문을 받는다
    const brandRow = baseline.find((r) => r.resultSource === 'BRAND_DOCUMENT')
    assert.ok(brandRow)
    const beforeBrand = a.log.requests.length
    await pageA.locator('article[aria-labelledby="result-' + brandRow.resultId + '"]').getByRole('button', { name: '내보내기' }).click()
    const fb = await exportTxt(pageA, '내보내기 옵션')
    assert.equal(fb.text, brandRow.body)
    assert.ok(fb.name.endsWith('_v' + brandRow.version + '.txt'), '파일명 ' + fb.name)
    assert.deepEqual(a.log.requests.slice(beforeBrand).filter((r) => r.method !== 'GET'), [])
    pass('A 기존 문답 결과물(브랜드 문서 v' + brandRow.version + ') 내보내기: 기존 대화상자·TXT 본문 일치(' + fb.name + '), 쓰기 요청 0')

    // ── E. 필터 / 키보드
    await pageA.getByRole('tab', { name: '상품 소개글', exact: true }).click()
    assert.equal(await pageA.locator('article').count(), 2)
    await pageA.getByRole('tab', { name: '브랜드 문서', exact: true }).click()
    assert.equal(await pageA.getByRole('button', { name: new RegExp(TITLE_A) }).count(), 0)
    await pageA.getByRole('tab', { name: '상품 소개글', exact: true }).focus()
    await pageA.keyboard.press('ArrowLeft')
    assert.equal(await pageA.getByRole('tab', { selected: true }).innerText(), '단계 정리')
    await pageA.keyboard.press('ArrowRight')
    assert.equal(await pageA.getByRole('tab', { selected: true }).innerText(), '상품 소개글')
    await pageA.getByRole('tab', { name: '전체', exact: true }).click()
    assert.equal(await pageA.locator('article').count(), baseline.length + 1)
    pass('E 필터: 상품 소개글 탭 2개, 문답 탭에는 소개글 없음, 전체 ' + (baseline.length + 1) + '개, 화살표 키 이동')

    // ── H. 새로고침·조회 실패와 재시도, /work/exports, 390px
    await gotoResults(pageA, '/work/exports')
    assert.equal(await pageA.locator('article').count(), baseline.length + 1)
    let failures = 0
    await pageA.route(/\/api\/results(\?|$)/, (route) => {
      failures += 1
      return route.fulfill({ status: 500, contentType: 'application/json', body: JSON.stringify({ error: { code: 'INTERNAL_ERROR', message: '서버에서 결과물을 읽지 못했어요.', fieldErrors: [], details: {} }, meta: { requestId: 'w27-injected-failure', replayed: false } }) })
    })
    await pageA.reload()
    await pageA.getByRole('alert').filter({ hasText: '서버에서 결과물을 읽지 못했어요' }).waitFor().catch(async (error) => {
      console.log('실패 시 화면 문구: ' + (await pageA.locator('body').innerText()).slice(0, 500) + ' / 주입 횟수 ' + failures + ' / pageErrors ' + JSON.stringify(a.log.pageErrors) + ' / console ' + JSON.stringify(a.log.console.slice(-3)) + ' / url ' + pageA.url())
      await pageA.screenshot({ path: path.join(OUT, 'h-failure-debug.png') })
      throw error
    })
    assert.equal(await pageA.getByText('아직 확정한 결과물이 없어요.').count(), 0, '조회 실패를 결과물 0개로 보이지 않음')
    assert.equal(await pageA.locator('article').count(), 0)
    await pageA.unrouteAll({ behavior: 'ignoreErrors' })
    await pageA.getByRole('button', { name: '다시 불러오기' }).click()
    await card(pageA, TITLE_A, 1).waitFor()
    assert.equal(await pageA.locator('article').count(), baseline.length + 1)
    assert.ok(failures >= 1)
    pass('H 새로고침 뒤 같은 목록, 조회 실패(500)는 오류·다시 불러오기로 표시(0개 아님) → 재시도로 복구')
    await pageA.setViewportSize({ width: 390, height: 844 })
    await gotoResults(pageA)
    assert.equal(await overflow(pageA), 0, '390 가로 스크롤 없음')
    await pageA.getByRole('tab', { name: '상품 소개글', exact: true }).click()
    await card(pageA, TITLE_A, 1).click()
    const mobileDialog = pageA.getByRole('dialog')
    await mobileDialog.waitFor()
    assert.ok(await mobileDialog.getByRole('button', { name: '내보내기' }).isVisible())
    assert.equal(await overflow(pageA), 0)
    await pageA.screenshot({ path: path.join(OUT, 'a-detail-390.png') })
    await mobileDialog.getByRole('button', { name: '목록으로 돌아가기' }).click()
    await pageA.screenshot({ path: path.join(OUT, 'a-list-390.png') })
    await pageA.setViewportSize({ width: 1280, height: 900 })
    await gotoResults(pageA)
    await card(pageA, TITLE_A, 1).click()
    await pageA.screenshot({ path: path.join(OUT, 'a-detail-1280.png') })
    await pageA.getByRole('button', { name: '목록으로 돌아가기' }).click()
    pass('H 390px: 가로 스크롤 없음, 소개글 상세·내보내기 사용 가능(스크린샷 ' + OUT + ')')

    // ── G. 계정 격리: 계정 B(별도 브라우저 맥락) + 같은 탭의 로그아웃·다른 계정 로그인
    const b = await open(browser, 'B')
    const loginB = uniq('w27b')
    await signUpThroughUi(b.page, loginB)
    await logInThroughUi(b.page, loginB)
    const HB = harness(b.page)
    const B = await prepareDescription(HB, 'B 놋쇠 접시', TITLE_B, BODY_B, 'W2-7 B 작업')
    await gotoResults(b.page)
    await card(b.page, TITLE_B, 1).waitFor()
    const itemsB = await resultsOf(HB)
    assert.ok(itemsB.every((r) => ![A.docId, A.v1Id, v2.contentRevisionId].includes(r.documentId) && ![A.v1Id, v2.contentRevisionId].includes(r.resultId)), 'B 목록에 A의 ID 없음')
    assert.equal(itemsB.filter((r) => r.resultSource === null).length, 1)
    assert.equal(await b.page.getByText(V1_BODY.split('\n')[0]).count(), 0)
    assert.equal(await b.page.getByRole('button', { name: new RegExp(TITLE_A) }).count(), 0)
    for (const [method, p] of [['GET', '/api/documents/' + A.docId], ['GET', '/api/documents/' + A.docId + '/revisions'], ['GET', '/api/documents/' + A.docId + '/revisions/' + A.v1Id], ['GET', '/api/reviews/' + detail.review.contentReviewId], ['PUT', '/api/documents/' + A.docId + '/confirmation']]) {
      const res = await HB.call(method, p, method === 'PUT' ? { expectedVersion: '1', contentRevisionId: A.v1Id } : undefined)
      assert.equal(res.status, 404, 'B가 A의 ' + method + ' ' + p + ' → ' + res.status)
    }
    const listedByA = (await resultsOf(HA)).filter((r) => r.resultSource === null)
    assert.ok(listedByA.every((r) => r.documentId === A.docId), 'A 목록에 B의 소개글 없음')
    pass('G-1 계정 B 목록에는 B의 소개글 1개와 B의 문답 결과만(A의 ID·본문 없음), A의 문서·버전·검토를 B가 직접 열면 404, A 목록에도 B 자료 없음')

    // 같은 브라우저 탭: A 로그아웃 → B 로그인 → B 자료만 → 로그아웃 → A 다시 로그인
    await logOutThroughUi(pageA)
    await logInThroughUi(pageA, loginB)
    await gotoResults(pageA)
    await card(pageA, TITLE_B, 1).waitFor()
    assert.equal(await pageA.getByRole('button', { name: new RegExp(TITLE_A) }).count(), 0)
    const dump = await pageA.evaluate(() => JSON.stringify([Object.entries(localStorage), Object.entries(sessionStorage), document.body.innerText]))
    for (const secret of [V1_BODY.split('\n')[0], V2_BODY.split('\n')[0], TITLE_A]) assert.ok(!dump.includes(secret), '이전 계정 자료가 화면·저장소에 남지 않음: ' + secret)
    await logOutThroughUi(pageA)
    await logInThroughUi(pageA, loginA)
    await gotoResults(pageA)
    await card(pageA, TITLE_A, 1).waitFor()
    assert.equal(await pageA.getByRole('button', { name: new RegExp(TITLE_B) }).count(), 0)
    const dumpA = await pageA.evaluate(() => JSON.stringify([Object.entries(localStorage), Object.entries(sessionStorage), document.body.innerText]))
    assert.ok(!dumpA.includes(BODY_B) && !dumpA.includes(TITLE_B), 'B 자료가 A 화면·저장소에 없음')
    pass('G-2 같은 탭에서 A 로그아웃 → B 로그인(B 자료만, A 제목·본문이 화면·localStorage·sessionStorage에 없음) → 다시 A 로그인(A 자료만)')

    // ── 정리: 오류·AI 호출 집계
    for (const log of [a.log, b.log]) {
      assert.deepEqual(log.pageErrors, [], log.label + ' pageerror')
      assert.deepEqual(log.responses.filter((r) => r.status >= 500 && !(failures && r.path === '/api/results')), [], log.label + ' 5xx')
    }
    const generationRequests = [a.log, b.log].flatMap((l) => l.requests).filter((r) => /generations|\/reviews$|ai-jobs/.test(r.path) && r.method !== 'GET')
    assert.deepEqual(generationRequests, [], '화면이 보낸 AI 생성·검토 요청 0건')
    const nonMock = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n
    assert.equal(nonMock, nonMockBefore, 'mock 외 제공자 작업 증가 0 (실제 외부 AI 호출 0)')
    const tokens = dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider = 'mock' AND (input_tokens IS NOT NULL OR output_tokens IS NOT NULL)")[0].n
    pass('정리: pageerror 0, 의도하지 않은 5xx 0, 화면 AI 요청 0, mock 외 제공자 작업 증가 0(실제 외부 AI 호출 0), mock 토큰 기록 ' + tokens + '건')
    fs.writeFileSync(path.join(OUT, 'state.json'), JSON.stringify({ loginA, loginB, A, B, v2: v2.contentRevisionId }, null, 2))
  } finally {
    await browser.close()
  }
})().catch((error) => {
  console.error(error)
  process.exit(1)
})
