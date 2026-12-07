// W1-4-1 실서버 검증: 브라우저 → Vite 프록시 → Spring Boot(서버 mock AI 제공자) → 격리 MySQL(ax_coaching_isolated_test).
// 실제 외부 AI는 호출하지 않는다(이 스크립트는 AI 생성 API를 부르지 않는다). 문서 확정 상태는 기존 W1-2 API(EP-WR-08·10)로 준비한다.
// 다시 실행하는 절차(2026-11-26 실행 기준, 새 의존성 설치 없음):
//  0. 이 저장소에는 playwright-core가 없다. 설치된 playwright-core 경로를 PW_CORE로 지정하고(1.64.1로 실행),
//     Chromium은 %LOCALAPPDATA%/ms-playwright/chromium-1248(management-layout/lib.cjs 기본값, CHROME으로 바꿀 수 있음)을 쓴다.
//     DB 확인(dbRows)은 mysqlsh와 TEST_DB_URL·TEST_DB_USERNAME·TEST_DB_PASSWORD(격리 스키마·*_test 계정)를 쓴다.
//  1. backend에서(루트 .env의 DB_URL은 개발 DB이므로 환경 변수로 덮는다. AI_PROVIDER도 .env 값과 관계없이 mock으로 고정):
//     DB_URL="$TEST_DB_URL" DB_USERNAME="$TEST_DB_USERNAME" DB_PASSWORD="$TEST_DB_PASSWORD" PRODUCT_IMAGE_STORAGE_ROOT=<빈 전용 폴더>
//     AI_PROVIDER=mock BAZE_API_KEY= ./gradlew bootRun --args='--ai.provider=mock --ai.mock-delay=PT2S --ai.rate-limit=200'
//  2. frontend에서: node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5187 --strictPort
//  3. 문답 미완료 격리 서버면 먼저: (server-products) STORAGE=<1과 같은 폴더> PW_CORE=... BASE=http://127.0.0.1:5187 node live.cjs --isolated --with-work
//  4. (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live.cjs --isolated
// 격리 스키마에 작업·문서 행을 남긴다(지우지 않음). 같은 서버에 반복 실행할 수 있다.
const { BASE, launch, open, assert, until, harness, recordApp, dbRows } = require('../server-products/common.cjs')
// W2-7(WU-03 변경): 확정한 상품 소개글도 D-RS-01 목록에 들어가므로 ‘불변’ 비교는 문답 결과(resultSource 있음)만 대상으로 한다.
const onboardingResults = (page) => page.items.filter(r => r.resultSource !== null)

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  const browser = await launch()
  let page
  try {
    const opened = await open(browser)
    page = opened.page
    page.setDefaultTimeout(20000)
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    const app = []
    recordApp(page, app)
    const statuses = []
    page.on('response', r => {
      const u = new URL(r.url())
      if (u.pathname.startsWith('/api/') && !r.request().headers()['x-verify-harness']) statuses.push(r.request().method() + ' ' + u.pathname + ' ' + r.status())
    })
    const H = harness(page)
    const button = name => page.getByRole('button', { name, exact: true })
    const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
    const step = () => page.locator('[data-grid-part=track-label]').innerText().then(t => t.match(/(\d+) \/ \d+$/)[1]) // UI-R4 원본 진행 선
    const docPath = id => '/api/work-projects/' + id + '/document'
    const appCalls = (method, path) => app.filter(e => e.method === method && e.path === path)
    const docRows = id => dbRows('SELECT content_document_id AS id, product_id AS productId, current_revision_id AS cur, confirmed_revision_id AS conf, version FROM content_document WHERE work_project_id = ' + Number(id))
    const ok = (res, status) => { assert.equal(res.status, status, JSON.stringify(res.body)); return res.body.data }
    const key = () => 'w1-live-' + Date.now() + '-' + Math.random().toString(36).slice(2)

    await page.goto(BASE + '/work')
    const onboarding = await H.state()
    assert.equal(onboarding.status.complete, true, '문답을 완료한 격리 서버가 필요합니다(server-products/live.cjs --isolated).')
    const productId = onboarding.primaryProductId
    const product = onboarding.products.find(p => p.productId === productId)
    assert.ok(product && product.material && product.price, '소재·가격이 있는 대표 상품')
    const resultHeadsBefore = JSON.stringify(onboarding.resultHeads)
    const resultsBefore = JSON.stringify(onboardingResults(ok(await H.json('GET', '/api/results'), 200)))
    const w1Before = dbRows('SELECT COUNT(*) AS n FROM content_document WHERE work_project_id IS NOT NULL')[0].n

    // ── A·B. 화면으로 상품 소개 페이지 작업 A를 만들어 0~3단계 → 4단계 진입 ──
    await page.goto(BASE + '/work/new')
    await page.getByRole('button', { name: /상품 소개 페이지/ }).click()
    await button('이 작업 시작하기').click()
    await page.waitForURL(/\/work\/projects\/\d+$/)
    const a = page.url().split('/').pop()
    await heading('어떤 상품을 소개할까요?')
    await button('다음으로').click()
    await heading('이 작업을 뭐라고 부를까요?')
    await page.getByLabel('작업 이름').fill('실서버 W1 작업 A')
    await button('다음으로').click()
    await page.getByLabel('전하고 싶은 이야기', { exact: true }).fill('직접 구운 칠보의 색을 소개하고 싶어요.')
    await button('구성 정하기').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    // EP-WR-13 생성 전: document null(정상)
    assert.deepEqual(ok(await H.json('GET', docPath(a)), 200), { workProjectId: a, document: null })
    await page.getByLabel('구성 방향').fill('소재 → 과정 → 선물')
    const mark = app.length
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    // 쓰기 순서만 본다(저장 성공 뒤 기존 store가 다른 탭 충돌 감지를 위해 작업을 다시 읽는 GET이 사이에 올 수 있다).
    const writes = app.slice(mark).filter(e => e.method !== 'GET')
    assert.deepEqual(writes.map(e => e.method + ' ' + e.path), ['PATCH /api/work-projects/' + a, 'POST ' + docPath(a)], '구성 방향 저장 → 문서 준비 순서')
    assert.deepEqual(JSON.parse(writes[0].body), { expectedVersion: JSON.parse(writes[0].body).expectedVersion, concept: '소재 → 과정 → 선물' })
    assert.equal(writes[1].body, null)
    assert.equal(writes[1].key, null)
    assert.ok(statuses.includes('POST ' + docPath(a) + ' 201'))
    assert.equal(await step(), '5')
    await page.getByText('본문 없음', { exact: true }).waitFor()
    const docA = ok(await H.json('GET', docPath(a)), 200).document
    assert.equal(docA.document.state, 'EMPTY')
    assert.equal(docA.document.workProjectId, a)
    assert.equal(docA.document.productId, productId)
    const aId = docA.document.contentDocumentId
    assert.deepEqual(ok(await H.json('GET', '/api/documents/' + aId), 200), docA)
    const again = await H.json('POST', docPath(a))
    assert.equal(again.status, 200)
    assert.equal(again.body.meta.replayed, false)
    assert.deepEqual(again.body.data, docA)
    // 프론트 DTO 검증기가 실제 응답을 받아들이는지(앱 모듈을 그대로 import)
    const validated = await page.evaluate(async ([a, aId]) => {
      const M = await import('/src/services/api/productDescriptions.js')
      const work = await M.getWorkDocument(a)
      const detail = await M.getDocumentDetail(aId)
      const prepared = await M.prepareWorkDocument(a)
      return { work: work.document.contentDocumentId, detail: detail.document.contentDocumentId, prepared: prepared.detail.document.contentDocumentId, created: prepared.created }
    }, [a, aId])
    assert.deepEqual(validated, { work: aId, detail: aId, prepared: aId, created: false })
    console.log('PASS real EP-WR-13 null → UI 0~3 → PATCH concept then EP-WR-12 201 → step 4; EP-WR-13/03 equal; repeat 200 same ID replayed=false; frontend validators accept real DTOs')

    // 4→3 화면 이동(요청 없음), 연속 클릭(앱 요청 1개), 동시 준비 6개 → 문서 1행
    let before = app.length
    await button('이전으로').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(app.length, before)
    before = appCalls('POST', docPath(a)).length
    const patchesBefore = appCalls('PATCH', '/api/work-projects/' + a).length
    await button('본문 작성하기').evaluate(b => { b.click(); b.click() })
    await heading('본문을 작성해 볼까요?')
    assert.equal(appCalls('POST', docPath(a)).length, before + 1)
    assert.equal(appCalls('PATCH', '/api/work-projects/' + a).length, patchesBefore, '저장할 변경이 없으면 PATCH 생략')
    const burst = await page.evaluate(async path => Promise.all(Array.from({ length: 6 }, async () => {
      const r = await fetch(path, { method: 'POST', headers: { Accept: 'application/json', 'X-Verify-Harness': '1' } })
      return [r.status, (await r.json()).data.document.contentDocumentId]
    })), docPath(a))
    assert.ok(burst.every(([s, id]) => s === 200 && id === aId), JSON.stringify(burst))
    assert.equal(docRows(a).length, 1)
    // 새로고침 → 4단계
    await page.reload()
    await heading('본문을 작성해 볼까요?')
    assert.equal(appCalls('POST', docPath(a)).length, before + 1, '새로고침은 준비 요청을 보내지 않음')
    assert.equal(dbRows('SELECT step FROM work_project WHERE work_project_id = ' + Number(a))[0].step, 3)
    console.log('PASS screen-only 4→3, double click one POST and no PATCH, 6 concurrent prepares → 1 row, reload → step 4, DB work.step = 3')

    // ── 다른 결과물 유형: 진입 차단, 서버도 422 VALIDATION_FAILED(workType) ──
    const create = async (workType, title) => ok(await H.json('POST', '/api/work-projects', { workType, productId, title }, { 'Idempotency-Key': key() }), 201)
    const toStep3 = async (work, concept) => ok(await H.json('PATCH', '/api/work-projects/' + work.workProjectId,
      { expectedVersion: work.version, context: '실서버 검증 이야기', concept, step: 3 }), 200)
    const sns = await toStep3(await create('SNS_IMAGE', '실서버 SNS 작업'), 'SNS 구성')
    await page.goto(BASE + '/work/projects/' + sns.workProjectId)
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    assert.equal(await button('본문 작성하기').isDisabled(), true)
    assert.match(await page.locator('#' + await button('본문 작성하기').getAttribute('aria-describedby')).innerText(), /상품 소개 페이지/)
    const snsPrepare = await H.json('POST', docPath(sns.workProjectId))
    assert.equal(snsPrepare.status, 422)
    assert.equal(snsPrepare.body.error.code, 'VALIDATION_FAILED')
    assert.deepEqual(snsPrepare.body.error.fieldErrors.map(f => f.field), ['workType'])
    assert.equal(app.filter(e => e.path === docPath(sns.workProjectId)).length, 0)
    console.log('PASS SNS_IMAGE work: button disabled with reason, no app document request, server 422 VALIDATION_FAILED workType')

    // ── 같은 상품의 작업 B: 화면 진입 → 별도 문서. A에 직접 수정본, B는 확정 ──
    const b = (await toStep3(await create('DETAIL_PAGE', '실서버 W1 작업 B'), 'B 구성')).workProjectId
    await page.goto(BASE + '/work/projects/' + b)
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    const docB = ok(await H.json('GET', docPath(b)), 200).document
    const bId = docB.document.contentDocumentId
    assert.notEqual(bId, aId)
    assert.equal(docB.document.productId, docA.document.productId)
    const revA = ok(await H.json('POST', '/api/documents/' + aId + '/revisions', { expectedVersion: '0', title: 'A 작업 소개글', body: 'A 작업 본문\n둘째 줄' }), 201)
    const revB = ok(await H.json('POST', '/api/documents/' + bId + '/revisions', { expectedVersion: '0', title: 'B 확정 소개글', body: 'B 확정 본문' }), 201)
    ok(await H.json('PUT', '/api/documents/' + bId + '/confirmation', { expectedVersion: revB.document.version, contentRevisionId: revB.revision.contentRevisionId }), 200)
    await page.goto(BASE + '/work/projects/' + a)
    await heading('본문을 작성해 볼까요?')
    await page.getByText('작성 중인 글 있음(확정 전)').waitFor()
    // W1-4-2-1부터 4단계는 편집 칸이다. 현재 글은 칸의 값으로 보인다.
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), 'A 작업 본문\n둘째 줄')
    await page.goto(BASE + '/work/projects/' + b)
    await heading('작업을 저장했어요.')
    assert.equal(await step(), '8')
    await page.getByText('v1', { exact: true }).waitFor()
    await page.getByText('B 확정 본문').waitFor()
    assert.equal(await page.getByText(/A 작업 본문/).count(), 0)
    await page.getByText('다시 수정하거나 활용하기').click()
    before = app.length
    await button('본문 수정하기').click()
    await heading('본문을 작성해 볼까요?')
    await page.getByText('확정됨', { exact: true }).waitFor()
    assert.equal(app.length, before)
    console.log('PASS works A/B same product → separate documents; A DRAFT → step 4 with its text; B CONFIRMED (EP-WR-08/10) → step 7 v1, edit → step 4 without requests')

    // ── 상품 변경: 같은 단계 저장으로 작업 A의 상품을 비움 → 읽기 안내, 준비 409, 문서 보존 → 상품 복귀 뒤 같은 문서 ──
    const workA = ok(await H.json('GET', '/api/work-projects/' + a), 200)
    ok(await H.json('PATCH', '/api/work-projects/' + a, { expectedVersion: workA.version, productId: null }), 200)
    const snapshot = JSON.stringify([docRows(a), dbRows('SELECT content_revision_id AS id, revision_no AS no, title, body FROM content_revision WHERE content_document_id = ' + Number(aId))])
    const conflict = await H.json('POST', docPath(a))
    assert.equal(conflict.status, 409)
    assert.equal(conflict.body.error.code, 'WORK_PRODUCT_CHANGED')
    assert.deepEqual(conflict.body.error.details, { documentProductId: productId, workProductId: null })
    const readable = ok(await H.json('GET', docPath(a)), 200).document
    assert.equal(readable.document.productMatchesWork, false)
    await page.goto(BASE + '/work/projects/' + a)
    await heading('본문을 작성해 볼까요?')
    await page.getByRole('alert').filter({ hasText: '0단계에서 상품을 되돌리거나 새 작업을 만들어 주세요' }).waitFor()
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), 'A 작업 본문\n둘째 줄')
    assert.equal(await page.getByLabel('본문', { exact: true }).getAttribute('readonly'), '')
    await button('이전으로').click()
    await button('본문 작성하기').click()
    await page.getByRole('alert').filter({ hasText: '이전에 고른 상품' }).waitFor()
    assert.ok(statuses.includes('POST ' + docPath(a) + ' 409'))
    assert.equal(await step(), '4')
    assert.equal(JSON.stringify([docRows(a), dbRows('SELECT content_revision_id AS id, revision_no AS no, title, body FROM content_revision WHERE content_document_id = ' + Number(aId))]), snapshot)
    await page.getByRole('alert').getByRole('button', { name: '상품 단계로 돌아가기' }).click()
    await heading('어떤 상품을 소개할까요?')
    await page.getByRole('group', { name: '소개할 상품 선택' }).getByRole('button').first().click()
    await button('다음으로').click()
    await button('다음으로').click()
    await button('구성 정하기').click()
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    await button('본문 작성하기').click()
    await heading('본문을 작성해 볼까요?')
    assert.equal(await page.getByLabel('본문', { exact: true }).inputValue(), 'A 작업 본문\n둘째 줄')
    assert.equal(await page.getByLabel('본문', { exact: true }).getAttribute('readonly'), null)
    assert.equal(await page.getByRole('alert').filter({ hasText: '이전에 고른 상품' }).count(), 0)
    assert.equal(docRows(a)[0].id, Number(aId))
    console.log('PASS product cleared: EP-WR-12 409 details, read allowed (productMatchesWork=false), UI notice, document and revisions unchanged, product restored → same document')

    // ── 조회 실패(네트워크·500)는 문서 없음이 아님. 준비 응답 유실 → 다시 시도 → 같은 문서 ──
    for (const fault of ['network', '500']) {
      await page.route('**' + docPath(a), route => route.request().method() !== 'GET' ? route.continue()
        : fault === 'network' ? route.abort('failed') : route.fulfill({ status: 500, json: { error: { code: 'INTERNAL_ERROR', message: '서버 오류', fieldErrors: [], details: {} }, meta: { requestId: 'fault', replayed: false } } }))
      const posts = appCalls('POST', docPath(a)).length
      await page.goto(BASE + '/work/projects/' + a)
      await heading('상품 소개글 문서를 확인하지 못했어요.')
      assert.equal(appCalls('POST', docPath(a)).length, posts)
      await page.unroute('**' + docPath(a))
      await button('다시 불러오기').click()
      await heading('본문을 작성해 볼까요?')
    }
    const c = (await toStep3(await create('DETAIL_PAGE', '실서버 W1 작업 C'), 'C 구성')).workProjectId
    let lost = 0
    await page.route('**' + docPath(c), async route => {
      if (route.request().method() !== 'POST' || lost++) return route.continue()
      const response = await route.fetch()
      assert.equal(response.status(), 201)
      return route.abort('failed')
    })
    await page.goto(BASE + '/work/projects/' + c)
    await heading('이야기를 어떤 순서로 풀어볼까요?')
    await button('본문 작성하기').click()
    await page.getByRole('alert').filter({ hasText: '문서를 여러 개 만들지 않아요' }).waitFor()
    assert.equal(docRows(c).length, 1)
    await page.getByRole('alert').getByRole('button', { name: '다시 시도' }).click()
    await heading('본문을 작성해 볼까요?')
    assert.ok(statuses.includes('POST ' + docPath(c) + ' 200'))
    assert.equal(docRows(c).length, 1)
    await page.unroute('**' + docPath(c))
    console.log('PASS EP-WR-13 network/500 → retry screen, no POST, reload recovers; lost EP-WR-12 response (server 201) → retry 200, still 1 row')

    // ── 최종 일치·보존 ──
    const works = [a, b, c, sns.workProjectId]
    for (const id of works) {
      const work = ok(await H.json('GET', '/api/work-projects/' + id), 200)
      const doc = ok(await H.json('GET', docPath(id)), 200)
      assert.equal(doc.workProjectId, id)
      if (doc.document) {
        assert.equal(doc.document.document.workProjectId, id)
        assert.equal(doc.document.document.productMatchesWork, doc.document.document.productId === work.productId)
        assert.deepEqual(ok(await H.json('GET', '/api/documents/' + doc.document.document.contentDocumentId), 200), doc.document)
      }
    }
    const finalA = ok(await H.json('GET', '/api/work-projects/' + a), 200)
    assert.deepEqual([finalA.title, finalA.context, finalA.concept, finalA.step, finalA.productId], ['실서버 W1 작업 A', '직접 구운 칠보의 색을 소개하고 싶어요.', '소재 → 과정 → 선물', 3, productId])
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM content_document WHERE work_project_id IN (' + works.map(Number).join(',') + ')'), [{ n: 3 }])
    assert.equal(dbRows('SELECT COUNT(*) AS n FROM content_document WHERE work_project_id IS NOT NULL')[0].n, w1Before + 3)
    assert.deepEqual(dbRows('SELECT COUNT(*) AS n FROM work_project WHERE step > 3'), [{ n: 0 }])
    const patchSteps = app.filter(e => e.method === 'PATCH' && /^\/api\/work-projects\/\d+$/.test(e.path)).map(e => JSON.parse(e.body).step).filter(s => s !== undefined)
    assert.ok(patchSteps.every(s => Number.isInteger(s) && s <= 3), 'app PATCH step ≤ 3: ' + patchSteps)
    assert.equal(JSON.stringify((await H.state()).resultHeads), resultHeadsBefore)
    assert.equal(JSON.stringify(onboardingResults(ok(await H.json('GET', '/api/results'), 200))), resultsBefore)
    assert.ok(!app.some(e => /generations|ai-jobs|current-revision|confirmation|\/revisions/.test(e.path)), 'app made no W1-4-2+ calls')
    assert.deepEqual(errors, [])
    console.log('PASS work/document reads consistent (EP-WR-13 = EP-WR-03, productMatchesWork), work A inputs preserved, 3 W1 rows, no work.step > 3, app PATCH steps ' + JSON.stringify(patchSteps) + ', results/resultHeads unchanged, no AI/revision calls from app, no page errors')
  } catch (error) {
    console.log('FAILURE ' + String(error.stack || error.message).split('\n').slice(0, 30).join('\n'))
    if (page) console.log('DEBUG url=' + page.url() + ' alerts=' + JSON.stringify(await page.locator('[role=alert],[role=status]').allInnerTexts().catch(() => [])))
    process.exitCode = 1
  } finally {
    await browser.close()
  }
}
main()
