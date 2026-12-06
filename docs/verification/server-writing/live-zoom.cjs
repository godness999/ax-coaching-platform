// W1-4-5-A 실서버 확대·재배치·키보드 확인: 브라우저 → Vite 프록시 → Spring Boot(AI_PROVIDER=mock, BAZE_API_KEY 비움) → 격리 MySQL.
// 브라우저 확대는 CSS 뷰포트를 줄이고 기기 배율을 올린 것과 같다: 1440px 창의 200%(720×450, 배율 2), 768px 창의 200%(384×512, 배율 2),
// 1280px 창의 400%(320×256, 배율 4, WCAG 재배치 기준). 각 크기에서 4단계(버전 기록·AI 진행 대화상자·충돌 안내)·5·6·7단계·내보내기 창의
// 가로 넘침, 화면 밖으로 잘린 버튼, 대화상자 폭, 단계 제목 초점, Esc 닫기, aria-describedby 대상, role=alert/status를 본다.
// 실제 화면 낭독기 검증은 아니다(자동화 접근성 확인). 스크린샷은 OUT_ZOOM(기본 OS 임시 폴더 ax-verify-zoom)에 남긴다.
// 실행 절차는 live.cjs 머리말과 같다(서버 인자: --ai.provider=mock --ai.mock-delay=PT2S --ai.rate-limit=200).
//   (server-writing) PW_CORE=... BASE=http://127.0.0.1:5187 node live-zoom.cjs --isolated
// 격리 스키마에 작업·문서·버전·mock 작업 행을 남긴다(지우지 않음).
const fs = require('node:fs/promises')
const os = require('node:os')
const path = require('node:path')
const { BASE, launch, assert, until, harness, dbRows } = require('../server-products/common.cjs')

const OUT = process.env.OUT_ZOOM || path.join(os.tmpdir(), 'ax-verify-zoom')

async function main() {
  if (!process.argv.includes('--isolated')) throw new Error('격리 DB를 확인한 뒤 --isolated로 실행하세요.')
  assert.deepEqual(dbRows('SELECT DATABASE() AS db'), [{ db: 'ax_coaching_isolated_test' }])
  await fs.mkdir(OUT, { recursive: true })
  const browser = await launch()
  const sizes = [['1440-200', 720, 450, 2], ['768-200', 384, 512, 2], ['1280-400', 320, 256, 4]]
  const report = []
  try {
    for (const [label, width, height, scale] of sizes) {
      const context = await browser.newContext({ viewport: { width, height }, deviceScaleFactor: scale })
      const page = await context.newPage()
      page.setDefaultTimeout(20000)
      const errors = []
      page.on('pageerror', e => errors.push(e.message))
      page.on('dialog', d => d.accept().catch(() => {}))
      const H = harness(page)
      const ok = (res, status) => { assert.equal(res.status, status, JSON.stringify(res.body)); return res.body.data }
      const button = (name, scope = page) => scope.getByRole('button', { name, exact: true })
      const heading = name => page.getByRole('heading', { level: 1, name }).waitFor()
      const next = () => page.locator('[aria-label="저장 상태와 다음 동작"] [data-grid-part=button], nav[aria-label="작업 단계 이동"] [data-direction=next]')
      const jobDialog = () => page.locator('dialog[aria-labelledby="job-title"]')
      const jobTitle = async () => (await jobDialog().count()) ? page.locator('#job-title').innerText() : ''
      const exportDialog = () => page.getByRole('dialog', { name: '상품 소개글 내보내기' })
      // 가로 넘침·잘린 버튼·대화상자 폭·aria-describedby 대상을 한 번에 본다.
      const check = async (name) => {
        const r = await page.evaluate(() => {
          const w = window.innerWidth
          const visible = el => { const s = getComputedStyle(el); const b = el.getBoundingClientRect(); return s.visibility !== 'hidden' && s.display !== 'none' && b.width > 0 && b.height > 0 }
          const openDialog = [...document.querySelectorAll('dialog')].find(d => d.open)
          const scope = openDialog ?? document
          const clipped = [...scope.querySelectorAll('button, a[href], select, input, textarea, summary')].filter(visible)
            .filter(el => { const b = el.getBoundingClientRect(); return b.left < -1 || b.right > w + 1 }).map(el => (el.innerText || el.getAttribute('aria-label') || el.tagName).slice(0, 30))
          const missing = [...document.querySelectorAll('[aria-describedby]')].flatMap(el => el.getAttribute('aria-describedby').split(/\s+/).filter(id => !document.getElementById(id)))
          const dialog = openDialog ? (() => { const b = openDialog.getBoundingClientRect(); return { left: Math.round(b.left), right: Math.round(b.right), scrolls: openDialog.scrollHeight > openDialog.clientHeight || [...openDialog.querySelectorAll('*')].some(e => e.scrollHeight > e.clientHeight + 1 && /(auto|scroll)/.test(getComputedStyle(e).overflowY)) } })() : null
          return { scroll: document.documentElement.scrollWidth <= document.documentElement.clientWidth, clipped, missing, dialog, w }
        })
        await page.screenshot({ path: path.join(OUT, label + '-' + name + '.png') })
        assert.ok(r.scroll, label + ' ' + name + ': 가로 스크롤')
        assert.deepEqual(r.clipped, [], label + ' ' + name + ': 화면 밖 버튼')
        assert.deepEqual(r.missing, [], label + ' ' + name + ': aria-describedby 대상 없음')
        if (r.dialog) assert.ok(r.dialog.left >= 0 && r.dialog.right <= r.w + 1, label + ' ' + name + ': 대화상자 폭 ' + JSON.stringify(r.dialog))
        report.push(label + ' ' + name + (r.dialog ? ' (대화상자' + (r.dialog.scrolls ? ', 안에서 세로 스크롤' : '') + ')' : ''))
      }
      const focusedHeading = async (name) => until(async () => (await page.evaluate(() => document.activeElement?.tagName + ':' + document.activeElement?.innerText)) === 'H1:' + name, label + ' 제목 초점 ' + name)

      await page.goto(BASE + '/work')
      const onboarding = await H.state()
      assert.equal(onboarding.status.complete, true)
      const productId = onboarding.primaryProductId
      const key = () => 'w1-zoom-' + Date.now() + '-' + Math.random().toString(36).slice(2)
      const created = ok(await H.json('POST', '/api/work-projects', { workType: 'DETAIL_PAGE', productId, title: '확대 확인 ' + label + ' 아주 긴 작업 이름이 줄을 바꾸는지 보는 문장' }, { 'Idempotency-Key': key() }), 201)
      const work = ok(await H.json('PATCH', '/api/work-projects/' + created.workProjectId, { expectedVersion: created.version, context: '확대해도 읽을 수 있는지 확인해요.', concept: '소재 → 과정 → 선물', step: 3 }), 200)
      const doc = ok(await H.json('POST', '/api/work-projects/' + work.workProjectId + '/document'), 201)
      const docId = doc.document.contentDocumentId
      ok(await H.json('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: doc.document.version, title: '확대 확인 제목 '.repeat(8).trim(), body: '확대 확인 본문 '.repeat(60) + '\n' + 'x'.repeat(200) }), 201)

      // 4단계 + 버전 기록
      await page.goto(BASE + '/work/projects/' + work.workProjectId)
      await heading('본문을 작성해 볼까요?')
      await check('step4')
      await page.getByRole('button', { name: '버전 기록 보기' }).click()
      await until(async () => !/버전 기록을 불러오고 있어요/.test(await page.locator('section[aria-label="버전 기록"]').innerText()), 'history')
      await check('step4-history')
      // AI 진행 대화상자(mock): 키보드로 열고 Esc로 닫기(중단 아님), 끝나면 결과 대화상자
      await page.locator('main button').filter({ hasText: /^(선택한 구성으로 초안 받기|초안 다시 제안 받기)$/ }).focus()
      await page.keyboard.press('Enter')
      await until(async () => /초안 요청을 접수했어요|초안을 만들고 있어요|초안을 만들었어요/.test(await jobTitle()), 'job dialog')
      assert.ok(await page.evaluate(() => !!document.activeElement?.closest('dialog')), '대화상자 안 초점')
      await check('job-dialog')
      await page.keyboard.press('Escape')
      await until(async () => (await jobDialog().count()) === 0 || !/초안 요청을 접수했어요|초안을 만들고 있어요/.test(await jobTitle()), 'esc')
      await until(async () => /초안을 만들었어요/.test(await jobTitle()), 'job done', 40000)
      await check('job-done')
      await button('확인', jobDialog()).click()
      // 충돌 안내(role=alert): 다른 탭 저장 뒤 이 탭에서 저장
      const latest = ok(await H.json('GET', '/api/documents/' + docId), 200)
      ok(await H.json('POST', '/api/documents/' + docId + '/revisions', { expectedVersion: latest.document.version, title: '다른 탭 제목', body: '다른 탭 본문' }), 201)
      await page.getByLabel('본문', { exact: true }).fill('이 탭에서 고친 본문 ' + label)
      await page.locator('[aria-label="저장 상태와 다음 동작"]').getByRole('button', { name: '지금 저장하기' }).click()
      await page.getByRole('alert').filter({ hasText: '먼저 저장됐어요' }).waitFor()
      await check('conflict')
      await button('최신 본문 불러오기').click()
      await until(async () => (await page.getByLabel('본문', { exact: true }).inputValue()) === '다른 탭 본문', 'reload latest')
      // 5단계(제목 초점) → 확정 → 6단계 → 7단계 + 내보내기 창
      await next().click()
      await heading('내용이 실제 상품과 맞나요?')
      await focusedHeading('내용이 실제 상품과 맞나요?')
      await check('step5')
      await next().click()
      await heading('어떻게 활용할까요?')
      await focusedHeading('어떻게 활용할까요?')
      const publish = page.getByRole('button', { name: /^판매 채널에 활용하기/ })
      assert.ok(await publish.isDisabled())
      assert.match(await page.locator('#' + await publish.getAttribute('aria-describedby')).innerText(), /준비 중/)
      await check('step6')
      await page.getByRole('button', { name: /^파일로 받기/ }).click()
      await next().click()
      await exportDialog().waitFor()
      await until(async () => /내보낼 확정본/.test(await exportDialog().innerText()), 'export ready')
      await check('export-dialog')
      await page.keyboard.press('Escape')
      await exportDialog().waitFor({ state: 'detached' })
      await focusedHeading('작업을 저장했어요.')
      await check('step7')
      assert.deepEqual(errors, [], label + ' 페이지 오류')
      await context.close()
    }
    assert.equal(dbRows("SELECT COUNT(*) AS n FROM ai_job WHERE provider <> 'mock'")[0].n, 0)
    console.log('PASS 확대·재배치: ' + report.join(' / '))
    console.log('PASS live-zoom (200%·400% 확대 해당 뷰포트, 가로 넘침·잘린 버튼 없음, 대화상자 폭, 단계 제목 초점, Esc, aria-describedby 대상, role=alert; 스크린샷 ' + OUT + ')')
  } finally { await browser.close() }
}
main().catch(err => { console.error(err); process.exitCode = 1 })
