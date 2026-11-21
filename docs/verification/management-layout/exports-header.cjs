// /work/exports 머리말 '제작으로' 링크 제거 확인: 원본과 같은 뷰포트에서 머리말·탭·첫 카드 위치, 가로 넘침, 제작 메뉴 이동(스크린샷 없음).
// 사용: PW_CORE=<playwright-core 경로> node exports-header.cjs → 표준 출력(results/exports-header.log)
const L = require('./lib.cjs')
const measure = (kind) => {
  const box = (el) => { if (!el) return null; const r = el.getBoundingClientRect(); return { x: Math.round(r.x), y: Math.round(r.y + scrollY), w: Math.round(r.width), h: Math.round(r.height) } }
  const heading = document.querySelector(kind === 'orig' ? '.st-page-heading' : 'main header')
  const card = document.querySelector(kind === 'orig' ? '.st-result-card' : 'main article')
  return { heading: box(heading), card: box(card), tabs: box(heading.nextElementSibling), headingLinks: [...heading.querySelectorAll('a')].map((a) => a.textContent.trim()), height: document.documentElement.scrollHeight, overflow: document.documentElement.scrollWidth - innerWidth }
}
;(async () => {
  const b = await L.launch(); let fail = 0
  const check = (n, ok, d = '') => { if (!ok) fail++; console.log((ok ? 'PASS' : 'FAIL') + ' · ' + n + (d ? ' · ' + d : '')) }
  for (const width of [1440, 1024, 768, 600, 390, 320]) {
    const o = await L.open(b, width, 900), r = await L.open(b, width, 900)
    await L.seed(r.page, {})
    await o.page.goto(L.ORIGINAL + '#/work'); await L.settle(o.page, 400)
    await o.page.evaluate(() => { state.shop.name = '검증 공방'; state.shop.creator = '검증 작가'; state.projects = []; persist(); render() })
    await o.page.goto(L.ORIGINAL + '#/work/exports'); await L.settle(o.page, 500)
    await r.page.goto(L.BASE + '/work/exports'); await L.settle(r.page, 500)
    const a = await o.page.evaluate(measure, 'orig'), c = await r.page.evaluate(measure, 'react')
    check(`${width}px /work/exports 머리말 링크 없음`, c.headingLinks.length === 0, JSON.stringify(c.headingLinks))
    check(`${width}px 머리말·탭·첫 카드 위치 원본과 같음`, c.heading.h === a.heading.h && c.tabs.y === a.tabs.y && c.card.y === a.card.y && c.card.x === a.card.x, `heading ${a.heading.h}/${c.heading.h} tabsY ${a.tabs.y}/${c.tabs.y} cardY ${a.card.y}/${c.card.y} cardX ${a.card.x}/${c.card.x}`)
    check(`${width}px 가로 넘침 없음`, c.overflow <= 0, String(c.overflow))
    await r.page.goto(L.BASE + '/assets/results'); await L.settle(r.page, 500)
    const ar = await r.page.evaluate(measure, 'react')
    console.log(`  참고 ${width}px /assets/results 머리말 링크 ${JSON.stringify(ar.headingLinks)} cardY ${ar.card.y} (원본 /work/exports cardY ${a.card.y})`)
    // 제작 메뉴 이동
    await r.page.goto(L.BASE + '/work/exports'); await L.settle(r.page, 400)
    if (width >= 1024) {
      await r.page.mouse.move(5, 400); await L.settle(r.page)
      const side = r.page.locator('#management-menu')
      check(`${width}px 사이드바 제작 활성`, (await side.locator('[aria-current="page"]').first().innerText()).includes('제작'))
      await side.getByRole('link', { name: '제작', exact: true }).click(); await L.settle(r.page)
    } else {
      const nav = r.page.getByRole('navigation', { name: '모바일 주 메뉴' })
      check(`${width}px 하단 메뉴 제작 활성`, (await nav.locator('[aria-current="page"]').innerText()) === '제작')
      await nav.getByRole('link', { name: '제작', exact: true }).click(); await L.settle(r.page)
    }
    check(`${width}px 메뉴 제작 → /work`, L.pathOf(r.page) === '/work', L.pathOf(r.page))
    check(`${width}px 콘솔 오류 없음`, !r.issues.length, r.issues.join(' | '))
    await o.context.close(); await r.context.close()
  }
  await b.close(); console.log(fail ? fail + ' failed' : 'all passed'); process.exit(fail ? 1 : 0)
})().catch((e) => { console.error(e); process.exit(2) })
