// 원본(management.html 최종 화면, 예시 업무 자료를 비운 같은 검증 자료)과 React를 같은 뷰포트에서 열어
// 셸·머리말·첫 본문 블록·첫 카드의 위치·크기와 전체 높이를 비교하고 나란히 볼 스크린샷을 남긴다.
// 사용: node compare.cjs → out/compare.json, out/compare/<폭>-<경로>-{orig,react}.png
const fs = require('fs')
const path = require('path')
const { BASE, ORIGINAL, OUT, launch, open, seed, settle } = require('./lib.cjs')

const routes = ['/work', '/work/publishing', '/growth/sales', '/growth/sales?tab=고객 반응', '/settings/channels', '/growth/opportunities', '/growth/documents', '/workshop', '/work/approvals', '/work/exports', '/assets/products']
const widths = [1440, 1280, 1024, 768, 390, 320]
const dir = path.join(OUT, 'compare')
fs.mkdirSync(dir, { recursive: true })

// 원본 상태를 React 검증 자료와 맞춘다(원본 파일은 바꾸지 않고 임시 프로필의 상태만 바꿈).
async function prepareOriginal(page, route) {
  await page.goto(ORIGINAL + '#/work'); await settle(page, 400)
  await page.evaluate((route) => {
    /* global state, persist, render */
    state.shop.name = '검증 공방'; state.shop.creator = '검증 작가'; state.shop.field = '검증용 금속 공예'; state.shop.region = '경기 안성시'
    state.projects = []; state.messages = []; state.events = []; state.opportunities = []; state.documents = []; state.orders = []; state.reviews = []; state.inquiries = []
    for (const c of Object.values(state.channels)) { c.connected = false; c.collected = false }
    for (const p of state.products) { p.photos = []; p.name = '검증 상품' }
    state.sample = false
    state.filters.sales = route.includes('고객') ? '고객 반응' : '통합'
    persist(); render()
  }, route)
  await page.goto(ORIGINAL + '#' + route.split('?')[0]); await settle(page, 500)
}

function measure(kind) {
  return (kind) => {
    const box = (el) => { if (!el) return null; const r = el.getBoundingClientRect(); return { x: Math.round(r.x), y: Math.round(r.y + scrollY), w: Math.round(r.width), h: Math.round(r.height) } }
    const heading = kind === 'orig' ? document.querySelector('.st-page-heading, .ws-heading, .page-header') : document.querySelector('main header')
    let next = heading?.nextElementSibling
    // 원본 page()의 숨긴 하위 메뉴 줄(.page-lnb)처럼 크기가 없는 형제는 건너뛴다.
    while (next && !next.getBoundingClientRect().height) next = next.nextElementSibling
    // 첫 카드: 머리말 뒤 첫 패널·카드·빈 상태(탭 줄 등은 제외)
    const cardSel = kind === 'orig' ? '.st-panel, .record-card, section.card, .page-sections > .empty, .ws-board > *, .mg-panel' : '[class*="_panel_"], [class*="_recordCard_"], [class*="_card_"], [class*="_baseSections_"] > [class*="_empty_"], [class*="_board_"] > *'
    const card = [...document.querySelectorAll('main ' + cardSel.split(', ').join(', main '))].find((e) => e.getBoundingClientRect().height > 0 && !heading?.contains(e))
    const h1 = heading?.querySelector('h1')
    const nav = document.querySelector(kind === 'orig' ? '.bottom-nav' : 'nav[aria-label="모바일 주 메뉴"]')
    const navShown = nav && getComputedStyle(nav).display !== 'none'
    return {
      heading: box(heading), h1: box(h1), h1Size: h1 && getComputedStyle(h1).fontSize, first: box(next), card: box(card),
      height: document.documentElement.scrollHeight, overflow: document.documentElement.scrollWidth - innerWidth,
      bottomNav: navShown ? box(nav).h : 0, bg: getComputedStyle(document.querySelector(kind === 'orig' ? '.app-main' : 'main')).backgroundColor,
    }
  }
}

;(async () => {
  const browser = await launch()
  const rows = []
  for (const width of widths) {
    const o = await open(browser, width, 900)
    const r = await open(browser, width, 900)
    await seed(r.page, {})
    for (const route of routes) {
      await prepareOriginal(o.page, route)
      await r.page.goto(BASE + route); await settle(r.page, 500)
      const orig = await o.page.evaluate(measure(), 'orig')
      const react = await r.page.evaluate(measure(), 'react')
      const name = width + route.replace(/[/?=& ]/g, '_')
      await o.page.screenshot({ path: path.join(dir, name + '-orig.png'), fullPage: true })
      await r.page.screenshot({ path: path.join(dir, name + '-react.png'), fullPage: true })
      const d = (a, b, k) => (a && b ? b[k] - a[k] : null)
      rows.push({ width, route, orig, react, delta: { headingX: d(orig.heading, react.heading, 'x'), headingW: d(orig.heading, react.heading, 'w'), h1Y: d(orig.h1, react.h1, 'y'), firstX: d(orig.first, react.first, 'x'), firstY: d(orig.first, react.first, 'y'), firstW: d(orig.first, react.first, 'w'), cardY: d(orig.card, react.card, 'y'), cardH: d(orig.card, react.card, 'h'), height: react.height - orig.height } })
      console.log(width, route, JSON.stringify(rows.at(-1).delta), 'h1', orig.h1Size, react.h1Size, 'nav', orig.bottomNav, react.bottomNav)
    }
    // 셸: 1024px 이상 사이드바(hover로 열린 상태) 폭·위치
    if (width >= 1024) {
      await o.page.goto(ORIGINAL + '#/work'); await settle(o.page)
      await r.page.goto(BASE + '/work'); await settle(r.page)
      const side = async (page, sel) => { await page.mouse.move(5, 400); await page.waitForTimeout(400); return page.evaluate((sel) => { const a = document.querySelector(sel); const r = a.getBoundingClientRect(); const links = [...a.querySelectorAll('a,button')].map((e) => { const b = e.getBoundingClientRect(); return [e.textContent.trim().slice(0, 8), Math.round(b.y), Math.round(b.h)] }); return { w: Math.round(r.width), visible: getComputedStyle(a).visibility, links } }, sel) }
      const so = await side(o.page, '.app-sidebar'), sr = await side(r.page, '#management-menu')
      await o.page.screenshot({ path: path.join(dir, width + '-sidebar-orig.png') }); await r.page.screenshot({ path: path.join(dir, width + '-sidebar-react.png') })
      rows.push({ width, route: 'sidebar', orig: so, react: sr })
      console.log(width, 'sidebar', JSON.stringify(so), JSON.stringify(sr))
    }
    await o.context.close(); await r.context.close()
  }
  await browser.close()
  fs.writeFileSync(path.join(OUT, 'compare.json'), JSON.stringify({ at: new Date().toISOString(), rows }, null, 2))
})().catch((e) => { console.error(e); process.exit(2) })
