// UI-3B 기준선 스크린샷(변경 전후 비교용). 각 화면을 PC·모바일로 캡처만 한다.
const H = require('./harness.cjs')
const TAG = process.env.TAG || 'before'

const screens = (fakes) => [
  ['about0', fakes.about, '/questions/about?step=0'],
  ['about1', fakes.about, '/questions/about?step=1'],
  ['about4region', fakes.about, '/questions/about?step=4'],
  ['story0', fakes.story, '/questions/start?q=0'],
  ['direction-choose', fakes.story, '/questions/start?view=choose'],
  ['direction-review', fakes.story, '/questions/start?view=review'],
  ['brand-intro', fakes.brandIntro, '/questions/brand?intro=0'],
  ['brand-choose', fakes.brand, '/questions/brand?item=1&view=choose'],
  ['brand-review', fakes.brand, '/questions/brand?item=1&view=review'],
  ['products-start', fakes.complete, '/questions/products'],
  ['product-basic', fakes.complete, '/questions/products/' + H.productId],
  ['product-photos', fakes.complete, '/questions/products/' + H.productId + '/photos'],
  ['design-palette', fakes.design, '/questions/design?item=0&view=choose'],
  ['design-review', fakes.design, '/questions/design?item=0&view=review'],
  ['checkpoint-about', fakes.complete, '/questions/checkpoint/about'],
  ['checkpoint-brand', fakes.complete, '/questions/checkpoint/brand'],
  ['complete', fakes.complete, '/questions/complete'],
]

async function main() {
  const browser = await H.launch()
  const sizes = [['pc', [1280, 720]], ['mobile', [390, 844]]]
  try {
    for (const [sizeName, size] of sizes) {
      const build = () => {
        const about = H.newFake()
        Object.assign(about.state.profile, { workshopName: '검증 공방' })
        const story = H.startReady(); story.fx.control.dummy = 1
        const brandIntro = H.startReady(); brandIntro.fx.approve('DIRECTION'); H.acceptStage(brandIntro, 'START')
        const brand = H.brandReady({ approved: 1, selectNext: true })
        const design = H.completeReady({ design: 'selected' })
        const complete = H.completeReady()
        return { about, story, brandIntro, brand, design, complete }
      }
      for (const [name, getFake, url] of screens(build()).map(([n, f, u]) => [n, f, u])) {
        const { context, page } = await H.session(browser, getFake, size)
        try {
          await page.goto(H.BASE + url)
          await page.locator('main h1, main h2').first().waitFor()
          await page.evaluate(() => document.fonts.ready)
          await H.sleep(500)
          await H.shot(page, `${TAG}-${name}-${sizeName}`)
          console.log('shot', name, sizeName, H.here(page), 'hscroll-ok=' + await H.noHorizontalScroll(page))
        } catch (e) { console.log('FAIL', name, sizeName, e.message.split('\n')[0]) }
        await context.close()
      }
    }
  } finally { await browser.close() }
}
main().catch((e) => { console.error(e); process.exit(1) })
