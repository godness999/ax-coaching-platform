// UI-3B-R1: run with the same Vite, PW_CORE and SHOTS settings as verify.cjs.
const H = require('./harness.cjs')
const { assert, BASE } = H

const photoIds = [
  [33035383, 37401952, 40727399],
  [31650444, 36280936, 11274968],
  [7167033, 40895257, 40551291],
  [9987793, 7585194, 16223732],
  [13013816, 18609427, 37401931],
  [40629359, 35585496, 35771810],
  [30267851, 33740221, 28888998],
]
const cards = (page) => page.getByRole('group', { name: '세 가지 방향 중 선택' }).getByRole('button')
const reviewPanel = (page) => page.locator('main [class*="brandSelected"]')
const reviewPhoto = (page) => reviewPanel(page).locator('img')
const brandPath = (index, phase) => `/questions/brand?item=${index}&view=${phase}`
const screenshotItem = (index) => index === 1 || index === 6

async function loaded(image) {
  await image.waitFor()
  return image.evaluate(async (img) => {
    await img.decode()
    return { src: img.currentSrc, alt: img.alt, complete: img.complete, width: img.naturalWidth }
  })
}

async function verifyChoose(page, index, mobile = false) {
  const options = cards(page)
  await options.nth(2).waitFor()
  assert.equal(await options.count(), 3)
  const photos = await Promise.all(photoIds[index].map((id, n) => loaded(options.nth(n).locator('img')).then(photo => {
    assert.match(new URL(photo.src).pathname, new RegExp(`/${id}(?:-[^/]+)?\\.webp$`))
    assert.ok(photo.width > 0 && photo.complete && photo.alt.length > 0)
    assert.equal(new URL(photo.src).origin, new URL(BASE).origin)
    return photo
  })))
  assert.equal(await page.getByText('방향을 이해하기 위한 참고 사진이에요.').count(), 1)
  const boxes = await options.evaluateAll((buttons) => buttons.map((button) => {
    const img = button.querySelector('img')
    const card = button.getBoundingClientRect()
    const photo = img.getBoundingClientRect()
    return {
      x: card.x, y: card.y, w: card.width, h: card.height, right: card.right, bottom: card.bottom,
      fill: getComputedStyle(img).objectFit === 'cover' &&
        Math.abs(card.width - photo.width) <= 2 && Math.abs(card.height - photo.height) <= 2,
      textFits: button.scrollHeight <= button.clientHeight + 1 && button.scrollWidth <= button.clientWidth + 1,
    }
  }))
  assert.ok(boxes.every(({ fill, textFits }) => fill && textFits), JSON.stringify(boxes))
  for (let n = 1; n < boxes.length; n += 1) {
    const [previous, current] = [boxes[n - 1], boxes[n]]
    if (mobile) assert.ok(current.y >= previous.bottom && current.x === previous.x && current.w > current.h)
    else assert.ok(current.x >= previous.right && current.y === previous.y && current.h > current.w)
  }
  assert.ok(await H.noHorizontalScroll(page))
  return photos
}

async function verifyReview(page, expected) {
  const photo = await loaded(reviewPhoto(page))
  assert.deepEqual(photo, expected)
  assert.ok(await H.noHorizontalScroll(page))
  assert.deepEqual(await H.overflowing(page), [])
}

async function comparison(browser, size, tag, indices) {
  const mobile = size[0] < 768
  for (const index of indices) {
    const fake = H.brandReady({ approved: index })
    const item = fake.item(H.BRAND_KEYS[index])
    const { context, page, errors } = await H.session(browser, fake, size)
    try {
      await page.goto(BASE + brandPath(index, 'choose'))
      const photos = await verifyChoose(page, index, mobile)
      assert.match(await cards(page).first().innerText(), /검증 후보 설명.*검증 이유/s)
      assert.equal(await cards(page).first().getAttribute('aria-pressed'), 'false')
      if (!mobile && index === 2) await regenerate(page, fake, item, index, photos)
      if (screenshotItem(index)) await H.shot(page, `react-${tag}-${index}-choose`)
      await cards(page).first().locator('img').click()
      await page.waitForURL('**view=review')
      assert.equal(item.selectedCandidateId, item.candidates[0].choiceCandidateId)
      await verifyReview(page, photos[0])
      if (screenshotItem(index)) await H.shot(page, `react-${tag}-${index}-review`)
      if (!mobile && index === 1) await editAndRestore(page, fake, item, photos)
      assert.deepEqual(errors, [])
      console.log(`PASS ${tag} ${item.itemKey}: three decoded local photos, card layout and matching review photo`)
    } finally {
      await context.close()
    }
  }
}

async function editAndRestore(page, fake, item, photos) {
  await page.getByRole('button', { name: '다른 방향 보기', exact: true }).click()
  const second = cards(page).nth(1)
  for (let n = 0; n < 20; n += 1) {
    await page.keyboard.press('Tab')
    if (await second.evaluate((el) => el === document.activeElement)) break
  }
  const ring = await second.evaluate((el) => {
    const css = getComputedStyle(el)
    return el === document.activeElement && css.outlineStyle !== 'none' && parseFloat(css.outlineWidth) > 0
  })
  assert.ok(ring)
  fake.fx.touch(item.itemKey)
  await page.keyboard.press('Enter')
  await page.getByRole('alert').filter({ hasText: /최신 상태를 불러왔으니/ }).waitFor()
  assert.equal(item.selectedCandidateId, item.candidates[0].choiceCandidateId)
  await second.click()
  await page.waitForURL('**view=review')
  await verifyReview(page, photos[1])
  await page.reload()
  await verifyReview(page, photos[1])
  assert.equal(item.selectedCandidateId, item.candidates[1].choiceCandidateId)

  const edited = '검증을 위해 두 번째 방향에서 직접 고친 문장입니다.'
  await page.getByRole('button', { name: '문장 수정하기', exact: true }).click()
  const editor = page.getByRole('textbox', { name: '문장 수정' })
  fake.fx.touch(item.itemKey)
  await editor.fill(edited)
  await page.getByRole('button', { name: '다른 방향 보기', exact: true }).click()
  const keep = page.getByRole('button', { name: '지금 입력으로 저장하기' })
  await keep.waitFor()
  assert.equal(await editor.inputValue(), edited)
  assert.equal(item.candidates[1].editedText, null)
  await verifyReview(page, photos[1])
  await keep.click()
  await H.until(() => item.candidates[1].editedText === edited, 'edited text saved after conflict')
  await page.getByRole('button', { name: '다른 방향 보기', exact: true }).click()
  await page.waitForURL('**view=choose')
  assert.equal(await second.getAttribute('aria-pressed'), 'true')
  assert.match(await second.innerText(), /직접 고친 문장/)
  assert.equal(item.candidates[1].editedText, edited)
  await second.click()
  await page.getByText(edited, { exact: true }).waitFor()
  await page.getByRole('button', { name: '확정하고 다음 이야기' }).click()
  await page.waitForURL('**item=2*')
  assert.ok(item.approved)
  console.log('PASS selection: keyboard focus, change and reload, selection/edit conflicts, draft retained and saved, approval')
}

async function regenerate(page, fake, item, index, photos) {
  const firstId = item.candidates[0].choiceCandidateId
  await page.getByRole('button', { name: '다른 방향 다시 보기', exact: true }).click()
  await H.until(() => item.pendingAiJobId, 'mock candidate generation accepted')
  fake.fx.finish(item.pendingAiJobId)
  await cards(page).first().getByText(`${item.itemKey} 2묶음 방향 1`, { exact: true }).waitFor()
  assert.notEqual(item.candidates[0].choiceCandidateId, firstId)
  assert.deepEqual(await verifyChoose(page, index), photos)
  console.log('PASS mock regeneration: new candidate IDs retain the reference photo order')
}

async function fallback(browser) {
  const fake = H.brandReady()
  fake.item('BRAND_MISSION').candidates[1].reason = H.LONG + 'Z'.repeat(96)
  const { context, page, errors } = await H.session(browser, fake, [390, 844])
  let requests = 0
  const failedPhoto = /\/33035383(?:-[^/]+)?\.webp$/
  await context.route(failedPhoto, (route) => { requests += 1; return route.abort() })
  try {
    await page.goto(BASE + brandPath(0, 'choose'))
    const unavailable = page.getByText('참고 사진을 불러오지 못했어요.', { exact: true })
    await unavailable.waitFor()
    assert.equal(await cards(page).first().locator('img').count(), 0)
    assert.equal(requests, 1)
    await loaded(cards(page).nth(1).locator('img'))
    assert.ok(await H.noHorizontalScroll(page))
    assert.deepEqual(await H.overflowing(page), [])
    await unavailable.click()
    await page.waitForURL('**view=review')
    const reviewFallback = reviewPanel(page).getByText('참고 사진을 불러오지 못했어요.', { exact: true })
    await reviewFallback.waitFor()
    assert.equal(await reviewPhoto(page).count(), 0)
    await page.getByRole('button', { name: '문장 수정하기' }).click()
    await reviewFallback.waitFor()
    assert.equal(requests, 2, 'one failed request per opened view, no retry on re-render')
    await page.getByRole('button', { name: '이전으로', exact: true }).click()
    await page.waitForURL('**intro=2')
    assert.deepEqual(errors, [])
    console.log('PASS failed image: one attempt per view, fallback in compare and review, previous navigation works')
  } finally {
    await context.close()
  }
}

async function design(browser) {
  const { context, page, errors } = await H.session(browser, H.completeReady({ design: 'selected' }))
  const specimen = '[class*="_paletteSpecimen_"]'
  const verifyPalette = async (palette) => {
    const swatches = palette.locator('[class*="_paletteStrip_"] > span')
    assert.equal(await swatches.count(), 4)
    for (const swatch of await swatches.all()) assert.ok(await swatch.isVisible())
    assert.deepEqual(await swatches.evaluateAll((nodes) => nodes.map((node) => getComputedStyle(node).backgroundColor)),
      ['rgb(129, 142, 136)', 'rgb(48, 48, 44)', 'rgb(0, 12, 0)', 'rgb(255, 255, 255)'])
    const accessible = await palette.ariaSnapshot()
    assert.match(accessible, /메인[\s\S]*#818E88[\s\S]*서브[\s\S]*#30302C[\s\S]*텍스트[\s\S]*#000C00[\s\S]*배경[\s\S]*#FFFFFF/)
  }
  try {
    await page.goto(BASE + '/questions/design?item=0&view=choose')
    const palettes = cards(page).locator(specimen)
    await palettes.nth(2).waitFor()
    assert.equal(await palettes.count(), 3)
    for (const card of await cards(page).all()) {
      const palette = card.locator(specimen)
      const id = await palette.getAttribute('id')
      assert.ok(id)
      assert.equal(await card.getAttribute('aria-describedby'), id)
      await verifyPalette(palette)
    }
    await cards(page).first().click()
    await page.waitForURL('**view=review')
    const palette = page.locator('main').locator(specimen)
    await palette.waitFor()
    assert.equal(await palette.count(), 1)
    await verifyPalette(palette)
    assert.equal(await page.locator('main img').count(), 0)
    assert.deepEqual(errors, [])
    console.log('PASS design palette: rendered swatches and accessible color values in candidate and review specimens')
  } finally {
    await context.close()
  }
}

async function main() {
  const browser = await H.launch()
  try {
    if (!process.argv.includes('--palette-only')) {
      await comparison(browser, [1280, 720], 'pc', [0, 1, 2, 3, 4, 5, 6])
      await comparison(browser, [390, 844], 'mobile', [1, 6])
      await fallback(browser)
    }
    await design(browser)
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exitCode = 1 })
