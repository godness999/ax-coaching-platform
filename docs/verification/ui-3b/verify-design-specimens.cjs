// Run with Vite and the UI-3B harness settings. DEPTH_V28_ROOT enables reference captures.
const path = require('node:path')
const { pathToFileURL } = require('node:url')
const H = require('./harness.cjs')
const { assert, BASE, DESIGN_KEYS } = H

const reference = process.env.DEPTH_V28_ROOT
const imageRoute = new RegExp(`/api/products/${H.productId}/images/\\d+/file$`)
const choose = (index) => `/questions/design?item=${index}&view=choose`
const review = (index) => `/questions/design?item=${index}&view=review`
const cards = (page) => page.getByRole('group', { name: '세 가지 방향 중 선택' }).getByRole('button')
const classPart = (part) => `[class*="_${part}_"]`

function fixture(at = 0) {
  const fake = H.completeReady({ design: 'selected', at })
  const rows = [
    [
      ['서버 팔레트', '주색 #536779 / 글자 #18232D / 면 #F0F4F5 / 보조 #AABBC6', { swatches: ['#536779', '#18232D', '#F0F4F5', '#AABBC6'] }],
      ['낮은 대비 팔레트', '메인 #494949 / 서브 #888888 / 텍스트 #555555 / 배경 #555556', { swatches: ['#494949', '#888888', '#555555', '#555556'] }],
      ['색상 누락 팔레트', '텍스트 #오류', { swatches: ['bad', '#663300'] }],
    ],
    [
      ['단정한 기본형', '본문 16px · 행간 1.6', { typeFamily: 'sans', typeDetail: 'SUITE · 제목 600 / 본문 400' }],
      ['선명한 강조형', '본문 16px · 행간 1.5', { typeFamily: 'bold', typeDetail: 'SUITE · 제목 800 / 본문 400' }],
      ['차분한 세리프형', '본문 16px · 행간 1.7', { typeFamily: 'serif', typeDetail: '명조 제목 500 / SUITE 본문 400' }],
    ],
    [
      ['동심원 심벌', '기본 도형 심벌', { symbol: 'orbit', symbolDetail: '원 세 개와 중심 점' }],
      ['겹친 프레임 심벌', '기본 도형 심벌', { symbol: 'frame', symbolDetail: '둥근 사각형 세 겹' }],
      ['포개진 원 심벌', '기본 도형 심벌', { symbol: 'stack', symbolDetail: '원 세 개의 반복' }],
    ],
    [
      ['인쇄와 행사 먼저', '소개 카드와 명함', { layout: 2, ratioPreview: '소개 카드 · 명함' }],
      ['SNS 먼저', '피드와 스토리', { layout: 0, ratioPreview: '피드 1:1 · 스토리 9:16' }],
      ['상품 소개 먼저', '상품 상세 설명', { layout: 1, ratioPreview: '사진 · 정보 · 설명' }],
    ],
    [
      ['단정하고 촘촘하게', '촘촘한 지면', { style: { radius: 8, gap: 12, padding: 24 } }],
      ['균형 있게', '균형 잡힌 지면', { style: { radius: 12, gap: 16, padding: 32 } }],
      ['넉넉하고 부드럽게', '넉넉한 지면', { style: { radius: 22, gap: 21, padding: 42 } }],
    ],
  ]
  rows.forEach((variants, index) => {
    fake.item(DESIGN_KEYS[index]).candidates.forEach((candidate, no) => {
      const [title, originalText, attributes] = variants[no]
      Object.assign(candidate, { title, originalText, attributes })
    })
  })
  fake.derive()
  return fake
}

async function select(page, index) {
  await cards(page).nth(index).click()
  await page.waitForURL('**view=review')
}

async function chooseAgain(page) {
  await page.getByRole('button', { name: '다른 방향 보기', exact: true }).click()
  await page.waitForURL('**view=choose')
}

async function approve(page) {
  await page.getByRole('button', { name: '확정하고 다음 항목', exact: true }).click()
  await page.waitForURL('**view=choose')
  await cards(page).nth(2).waitFor()
}

async function verifyPalette(page, fake) {
  const first = cards(page).first()
  await cards(page).nth(2).waitFor()
  assert.equal(await cards(page).count(), 3)
  assert.deepEqual(await first.locator('code').allTextContents(), ['#536779', '#AABBC6', '#18232D', '#F0F4F5'])
  assert.match(await first.innerText(), /메인[\s\S]*서브[\s\S]*텍스트[\s\S]*배경/)
  assert.equal(await first.getAttribute('aria-pressed'), 'true')
  await select(page, 2)
  await page.getByText(/텍스트와 배경의 대비를 계산할 수 없어요/).waitFor()
  assert.equal(await page.getByText('색상 없음', { exact: true }).count(), 3)
  await chooseAgain(page)
  await select(page, 1)
  await page.getByText(/1\.00:1 · 본문 기준 미달/).waitFor()
  await chooseAgain(page)
  await select(page, 0)
  await page.getByText(/14\.39:1 · 본문 기준 충족/).waitFor()
  await page.getByText('WCAG 일반 크기 텍스트 기준 4.5:1', { exact: true }).waitFor()

  const item = fake.item('DESIGN_PALETTE')
  await page.getByRole('button', { name: '문장 수정하기', exact: true }).click()
  const edited = '기존 방식으로 팔레트 후보 문장을 저장합니다.'
  await page.getByRole('textbox', { name: '문장 수정' }).fill(edited)
  await H.until(() => item.candidates[0].editedText === edited, 'server candidate edit')
  await page.reload()
  await page.getByText(edited, { exact: true }).waitFor()
  assert.equal(item.selectedCandidateId, item.candidates[0].choiceCandidateId)
  await approve(page)
  assert.ok(item.approvedAt)
  console.log('PASS palette roles and contrast, invalid swatches, saved edit, reload and approval')
}

async function verifyType(page, tag, choice) {
  await cards(page).nth(2).waitFor()
  assert.deepEqual(await cards(page).locator(classPart('typeSample')).evaluateAll((els) =>
    els.map((el) => getComputedStyle(el).fontWeight)), ['600', '800', '500'])
  await H.shot(page, tag + '-type-choose')
  await select(page, choice)
  const specimen = page.getByRole('region', { name: '서체 굵기 견본' })
  await specimen.getByRole('heading', { name: 'TYPE SPECIMEN' }).waitFor()
  await page.evaluate(() => document.fonts.ready)
  const rows = specimen.locator(classPart('typeRow'))
  const weights = await rows.evaluateAll((els) => els.map((row) => {
    const [label, korean, latin] = row.children
    return [label.textContent, korean.textContent, getComputedStyle(korean).fontWeight,
      latin.textContent, getComputedStyle(latin).fontWeight, getComputedStyle(latin).display]
  }))
  assert.deepEqual(weights, ['300', '400', '500', '600', '700', '800'].map((weight) =>
    [weight, '작가의 손끝에서 시작한 이야기', weight, 'Aa Bb 123', weight, 'block']))
  await specimen.getByText('v28 사용 규격 예시').waitFor()
  assert.match(await specimen.innerText(), /800 · 32px \/ 1\.3[\s\S]*400 · 16px \/ 1\.6[\s\S]*500 · 13px \/ 1\.5/)
  const family = await rows.first().evaluate((el) => getComputedStyle(el).fontFamily)
  assert.match(family, choice === 2 ? /Batang/ : /SUITE/)
  assert.ok(await H.noHorizontalScroll(page))
  await H.shot(page, tag + '-type-review')
}

async function verifyFormat(page, context, tag, open) {
  let requests = 0
  page.on('request', (request) => { if (imageRoute.test(request.url())) requests += 1 })
  if (reference) await context.route(imageRoute, (route) => route.fulfill({
    path: path.join(reference, 'source/onboarding/assets/images/1a3bcc80a65de0dc.png'), contentType: 'image/png',
  }))
  await open()
  await cards(page).nth(2).waitFor()
  const groups = cards(page).locator('[data-layout]')
  assert.deepEqual(await groups.evaluateAll((els) => els.map((el) => el.dataset.layout)), ['2', '0', '1'])
  await groups.locator('img').first().waitFor()
  const images = await groups.locator('img').evaluateAll(async (els) => Promise.all(els.map(async (image) => {
    await image.decode()
    return image.currentSrc
  })))
  assert.equal(images.length, 4)
  assert.equal(new Set(images).size, 1)
  assert.match(images[0], /^blob:/)
  const contents = await groups.allTextContents()
  for (const content of contents) assert.match(content, /검증 공방[\s\S]*모의 상품/)
  assert.match(contents[0], /명함 · 90×50mm/)
  assert.match(contents[1], /피드 1:1[\s\S]*스토리 9:16/)
  assert.match(contents[2], /소재의 표정과 만드는 이야기를 전합니다/)
  assert.equal(requests, 1, 'one authenticated file request for all layout specimens')
  assert.ok(await H.noHorizontalScroll(page))
  await H.shot(page, tag + '-format-choose')
  await select(page, 2)
  const selected = page.locator('[data-layout="1"]')
  await selected.getByText('모의 상품', { exact: true }).waitFor()
  assert.equal(await selected.locator('img').evaluate((image) => image.currentSrc), images[0])
  assert.equal(requests, 1, 'choice and review share the same object URL')
  await H.shot(page, tag + '-format-review')
}

async function desktop(browser) {
  const fake = fixture()
  const { context, page, errors } = await H.session(browser, fake)
  try {
    await page.goto(BASE + choose(0))
    await verifyPalette(page, fake)
    await verifyType(page, 'pc', 1)
    console.log('PASS desktop type comparison and six actual weights')
    await approve(page)
    assert.deepEqual(await cards(page).locator('[data-symbol]').evaluateAll((els) => els.map((el) => el.dataset.symbol)), ['orbit', 'frame', 'stack'])
    await select(page, 2)
    await page.reload()
    await page.getByRole('img', { name: '포개진 원 심벌', exact: true }).waitFor()
    await verifyFormat(page, context, 'pc', () => approve(page))
    console.log('PASS three symbols, reload, and three layouts reusing one registered photo')
    await approve(page)
    const samples = cards(page).locator(classPart('styleSpecimen'))
    assert.equal(await samples.count(), 3)
    const values = await samples.evaluateAll((els) => els.map((sample) => {
      const css = getComputedStyle(sample)
      const line = getComputedStyle(sample.children[2])
      return [css.borderRadius, css.gap, css.padding, css.color, css.backgroundColor,
        getComputedStyle(sample.querySelector('strong')).fontWeight, line.height]
    }))
    assert.deepEqual(values, [['8px', '12px', '24px'], ['12px', '16px', '32px'], ['22px', '21px', '42px']]
      .map((row) => [...row, 'rgb(24, 35, 45)', 'rgb(240, 244, 245)', '800', '1px']))
    await select(page, 2)
    await page.getByText(/선택한 방향 · /).waitFor() // 검토 화면이 그려진 뒤(비교 화면의 견본 3개가 사라진 뒤)에 견본을 찾는다
    await page.getByText('작품의 이야기를 전합니다.', { exact: true }).waitFor()
    await page.getByText('작가의 손끝에서 시작한 작은 장면', { exact: true }).waitFor()
    await page.getByText('모서리 22px · 간격 21px · 여백 42px', { exact: true }).waitFor()
    await page.getByRole('button', { name: '브랜드 준비 마치기', exact: true }).click()
    await H.until(() => Boolean(fake.item('DESIGN_STYLE').approvedAt), 'style approval')
    await page.goto(BASE + review(4))
    await page.getByText('이 내용으로 확정했어요. 고치면 다시 확정해야 해요.').waitFor()
    await page.getByText('모서리 22px · 간격 21px · 여백 42px', { exact: true }).waitFor()
    assert.deepEqual(errors, [])
    console.log('PASS five approvals and restored style with server dimensions, confirmed colors and type')
  } finally {
    await context.close()
  }
}

async function mobile(browser) {
  const fake = fixture(3)
  const type = fake.item('DESIGN_TYPOGRAPHY')
  type.selectedCandidateId = type.candidates[2].choiceCandidateId
  fake.derive()
  const { context, page, errors } = await H.session(browser, fake, [390, 844])
  try {
    await page.goto(BASE + choose(1))
    await verifyType(page, 'mobile', 2)
    await verifyFormat(page, context, 'mobile', () => page.goto(BASE + choose(3)))
    assert.deepEqual(errors, [])
    console.log('PASS mobile scrolling, type weights and registered photo layouts')
  } finally {
    await context.close()
  }
}

async function photoFallback(browser, mode) {
  const fake = fixture(3)
  if (mode === 'empty') Object.assign(fake.state.products[0], { images: [], primaryImageId: null })
  const { context, page, state, errors } = await H.session(browser, fake, [390, 844])
  let requests = 0
  try {
    if (mode !== 'empty') await context.route(imageRoute, async (route) => {
      requests += 1
      if (mode === 'decode') await route.fulfill({ contentType: 'image/png', body: 'invalid image' })
      else await route.abort()
    })
    await page.goto(BASE + choose(3))
    const text = mode === 'empty' ? '등록된 상품 사진이 없어요.' : '사진을 불러오지 못했어요.'
    const fallbacks = page.getByText(text, { exact: true })
    await fallbacks.nth(3).waitFor()
    assert.equal(await fallbacks.count(), 4)
    assert.equal(requests, mode === 'empty' ? 0 : 1)
    assert.equal(state.calls.filter((call) => imageRoute.test(call)).length, 0)
    assert.deepEqual(errors, [])
  } finally {
    await context.close()
  }
}

async function brandRegression(browser) {
  const { context, page } = await H.session(browser, H.brandReady())
  try {
    await page.goto(BASE + '/questions/brand?item=0&view=choose')
    const expected = [33035383, 37401952, 40727399]
    await cards(page).nth(2).waitFor()
    const images = cards(page).locator('img')
    const urls = await images.evaluateAll(async (els) => Promise.all(els.map(async (img) => {
      await img.decode()
      if (!img.naturalWidth || !img.alt) throw new Error('Missing brand reference photo')
      return img.currentSrc
    })))
    urls.forEach((url, index) => assert.match(url, new RegExp(`/${expected[index]}(?:-[^/]+)?\\.webp$`)))
    assert.equal(urls.length, 3)
    await select(page, 1)
    const selected = page.locator('main [class*="brandSelected"] img')
    assert.equal(await selected.evaluate((img) => img.currentSrc || img.src), urls[1])
    console.log('PASS representative R1 brand comparison and selected reference photo')
  } finally {
    await context.close()
  }
}

async function captureOriginal(browser) {
  for (const [tag, width, height] of [['pc', 1280, 720], ['mobile', 390, 844]]) {
    const context = await browser.newContext({ viewport: { width, height }, reducedMotion: 'reduce' })
    await context.route(/^https?:/, (route) => route.abort())
    const page = await context.newPage()
    try {
      await page.goto(pathToFileURL(path.join(reference, 'DEPTH_onboarding_v26.html')).href + '#/questions/design')
      await page.waitForFunction(() => typeof window.DEPTH_ONE_SCREEN?.sanitizeState === 'function')
      for (const [index, label, selection] of [[1, 'type', tag === 'pc' ? 1 : 2], [3, 'format', 1]]) {
        await page.evaluate((itemIndex) => {
          state.welcomeSeen = true
          state.onboarding.profileDone = true
          state.onboarding.approved = true
          state.questionStageNavigationUnlocked = true
          state.brand.complete = true
          state.brand.layers.forEach((layer) => { layer.approved = true })
          state.shop.name = '검증 공방'
          state.products = [{ ...state.products[0], name: '모의 상품', material: '유기 금속', price: 45000, photos: [] }]
          state.design.active = itemIndex
          const item = state.design.items[itemIndex]
          Object.assign(item, { candidates: designQuestionChoices(itemIndex), viewPhase: 'choose', selected: null })
          state.questionCheckpoints = Object.fromEntries(['about', 'start', 'brand', 'products'].map((key) =>
            [key, { signature: checkpointSource(key), accepted: true, sections: [['확인', '예시']] }]))
          history.replaceState(null, '', '#/questions/design')
          render()
        }, index)
        const choices = page.locator('.question-choice')
        await choices.nth(2).waitFor()
        await page.evaluate(() => document.fonts.ready)
        if (index === 3) await choices.first().locator('img').evaluate((img) => img.decode())
        await H.shot(page, 'original-' + tag + '-' + label + '-choose')
        await choices.nth(selection).click()
        await page.locator(index === 1 ? '.type-specimen' : '.question-selected .wf-application-stage').waitFor()
        await H.shot(page, 'original-' + tag + '-' + label + '-review')
      }
    } finally {
      await context.close()
    }
  }
}

async function main() {
  const browser = await H.launch()
  try {
    if (reference) await captureOriginal(browser)
    await desktop(browser)
    await mobile(browser)
    for (const mode of ['empty', 'network', 'decode']) await photoFallback(browser, mode)
    console.log('PASS empty, network failure and broken photo fallback')
    await brandRegression(browser)
  } finally {
    await browser.close()
  }
}

main().catch((error) => { console.error(error); process.exitCode = 1 })
