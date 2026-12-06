// UI-R5: 관리 화면(발행·판매·기회·공방·상품·결과물·제작 목록 등) 디자인 적용 확인(모의 HTTP, 실제 서버·DB·AI 호출 없음).
// 실행(Vite 실행 중): PW_CORE=<playwright-core> BASE=http://127.0.0.1:<port> node docs/verification/ui-r5/verify.cjs
const H = require('../ui-3b/harness.cjs')
const { session, workFake, makeFake, seedResults, settle, W } = require('../ui-r0/capture-react.cjs')
const SIZES = [[1280, 720], [390, 844]]
let pass = 0, fail = 0
const ok = (cond, msg) => { if (cond) { pass++; console.log('PASS', msg) } else { fail++; console.log('FAIL', msg) } }

// R5 대상 화면(등록된 관리 주소). 각 화면은 MAIN 셸 안에서 열리고 제목 하나, 오류·가로 넘침·쓰기 요청이 없어야 한다.
const screens = [
  '/work', '/work/library', '/work/publishing', '/work/calendar', '/work/messages', '/work/approvals', '/work/exports',
  '/assets/products', '/growth/sales', '/growth/sales?tab=customer', '/growth/report', '/settings/channels',
  '/growth/opportunities', '/growth/documents', '/workshop', '/brand/design', '/brand/changes', '/account/settings/profile',
  '/settings/billing', '/help/inquiries', '/workshop?panel=settings', '/workshop?panel=help',
]

async function open(browser, size, url, opts = {}) {
  const fake = makeFake()
  const s = await session(browser, size, { fake, work: workFake({ empty: !!opts.empty }), results: opts.results ? seedResults(fake) : [] })
  await s.page.goto(H.BASE + url)
  await settle(s.page, 900)
  return s
}

async function main() {
  const browser = await H.launch()
  try {
    for (const size of SIZES) {
      const tag = size.join('x')
      // 1) 모든 R5 화면 접근·표시
      for (const url of screens) {
        const s = await open(browser, size, url, { results: url === '/work/exports' })
        const m = await s.page.evaluate(() => ({
          path: location.pathname, main: !!document.querySelector('[data-depth-theme="main"]'), h1: document.querySelectorAll('main h1').length,
          overflow: document.documentElement.scrollWidth - window.innerWidth, h: document.documentElement.scrollHeight,
        }))
        const writes = s.calls.filter((c) => !c.startsWith('GET '))
        ok(m.path === url.split('?')[0] && m.main && m.h1 === 1 && m.overflow <= 1 && !s.errors.length && !writes.length,
          `${tag} ${url} (path ${m.path}, MAIN ${m.main}, h1 ${m.h1}, 가로 넘침 ${m.overflow}px, 높이 ${m.h}, 오류 ${s.errors.length}, 쓰기 ${writes.length})`)
        await s.context.close()
      }
      // 2) /work, /work/library: 목록 표시와 작업 이동
      let s = await open(browser, size, '/work')
      const rows = await s.page.locator('main ul a[href^="/work/projects/"]').count()
      ok(rows === 3, `${tag} /work 만들던 작업 3행 표시 (${rows})`)
      ok(await s.page.getByRole('link', { name: /작업 이어하기/ }).count() === 1, `${tag} /work 작업 이어하기 링크`)
      ok((await s.page.locator('a[href="/work/new"]').count()) >= 1, `${tag} /work 새 작업 만들기 링크`)
      ok((await s.page.locator('a[href^="/work/new?type="]').count()) === 4, `${tag} /work 결과물 유형 4링크`)
      await s.page.locator('main ul a[href^="/work/projects/"]').first().click(); await settle(s.page, 600)
      ok(/^\/work\/projects\//.test(new URL(s.page.url()).pathname), `${tag} /work 행 → 제작 프로젝트 이동 (${new URL(s.page.url()).pathname})`)
      ok(!s.calls.some((c) => c.startsWith('POST ') || c.startsWith('PATCH ')), `${tag} /work 이동에 쓰기 요청 없음`)
      await s.context.close()
      s = await open(browser, size, '/work/library')
      const libRows = await s.page.locator('main ul a[href^="/work/projects/"]').count()
      ok(libRows === 6, `${tag} /work/library 저장한 작업 6행 (${libRows})`)
      ok(!(await s.page.evaluate(() => [...document.querySelectorAll('main ul a')].some((a) => a.getBoundingClientRect().height < 40))), `${tag} /work/library 행 높이 40px 이상`)
      await s.page.locator('main ul a[href^="/work/projects/"]').nth(2).click(); await settle(s.page, 600)
      ok(/^\/work\/projects\//.test(new URL(s.page.url()).pathname), `${tag} /work/library 행 → 제작 프로젝트 이동`)
      await s.context.close()
      // 3) 빈 목록
      s = await open(browser, size, '/work', { empty: true })
      ok(await s.page.getByText('첫 작업을 시작해 보세요.').count() === 1, `${tag} /work 빈 상태`)
      await s.context.close()
      // 4) 메뉴 이동과 관리 셸
      s = await open(browser, size, '/work')
      const targets = [['발행', '/work/publishing'], ['판매', '/growth/sales'], ['기회', '/growth/opportunities'], ['공방', '/workshop'], ['제작', '/work']]
      for (const [label, path] of targets) {
        if (size[0] > 700) {
          await s.page.mouse.move(12, size[1] / 2); await s.page.mouse.move(14, size[1] / 2 + 2); await s.page.waitForTimeout(350)
          await s.page.locator('nav[aria-label] a', { hasText: new RegExp('^\s*' + label + '\s*$') }).first().click()
        } else {
          await s.page.locator('nav[aria-label] a', { hasText: new RegExp('^\s*' + label + '\s*$') }).last().click()
        }
        await settle(s.page, 500)
        const info = await s.page.evaluate(() => ({ path: location.pathname, shell: !!document.querySelector('[data-depth-theme="main"] header'), loc: document.querySelector('header strong')?.textContent }))
        ok(info.path === path && info.shell, `${tag} 메뉴 '${label}' → ${info.path}, 관리 셸 유지`)
      }
      await s.context.close()
      // 5) 결과물: 내보내기 대화상자(기존 ExportDialog)
      s = await open(browser, size, '/work/exports', { results: true })
      await s.page.getByRole('button', { name: /내보내기/ }).first().click(); await settle(s.page, 500)
      ok(await s.page.locator('dialog[open], [role="dialog"]').count() >= 1, `${tag} /work/exports 내보내기 대화상자 열림`)
      await s.context.close()
    }
  } finally { await browser.close() }
  console.log(`\n${pass} PASS, ${fail} FAIL`)
  process.exit(fail ? 1 : 0)
}
main().catch((e) => { console.error(e); process.exit(1) })
