// 진입 규칙·별칭·메뉴·키보드/터치·제작 초안·데이터 보존·버전별 내보내기·관리 CSS 범위·반응형 넘침·실제 브라우저 200% 확대 검증.
// 사용: node verify-flows.cjs  → out/flows.json, out/flows/*.png
const fs = require('fs')
const path = require('path')
const { BASE, OUT, launch, open, openZoomed, seed, storageSnapshot, settle, pathOf } = require('./lib.cjs')

const results = []
function check(name, ok, detail = '') {
  results.push({ name, ok: !!ok, detail })
  console.log((ok ? 'PASS' : 'FAIL') + ' · ' + name + (detail ? ' · ' + detail : ''))
}
const shots = path.join(OUT, 'flows')
fs.mkdirSync(shots, { recursive: true })

async function fresh(browser, opts, width = 1440, extra) {
  const ctx = await open(browser, width, 900, extra)
  if (opts) await seed(ctx.page, opts)
  return ctx
}

async function stablePath(page, ms = 900) {
  const first = pathOf(page)
  await page.waitForTimeout(ms)
  return first === pathOf(page) ? first : 'unstable:' + first + '→' + pathOf(page)
}

;(async () => {
  const browser = await launch()

  // ── 진입 규칙 ─────────────────────────────────────────────
  {
    const { page, context } = await fresh(browser, null)
    await page.goto(BASE + '/'); await settle(page)
    check('신규 / → 소개', pathOf(page) === '/questions/welcome', pathOf(page))
    const snap = await storageSnapshot(page)
    check('신규 방문만으로 문답 기록을 만들지 않음', snap.onboardingRaw === null)
    await context.close()
  }
  {
    const { page, context } = await fresh(browser, { unconfirm: 'design', mode: 'questions', lastPath: '/questions/checkpoint/design', managementPath: null })
    await page.goto(BASE + '/'); await settle(page)
    check('미완료 / → 설문 재개(디자인 정리)', pathOf(page) === '/questions/checkpoint/design', pathOf(page))
    await page.goto(BASE + '/growth/sales'); await settle(page)
    check('미완료 관리 주소 → 설문 가드', pathOf(page).startsWith('/questions/') && pathOf(page) !== '/questions/welcome', pathOf(page))
    await page.goto(BASE + '/home'); await settle(page)
    check('미완료 /home → 설문 가드', pathOf(page).startsWith('/questions/'), pathOf(page))
    await page.goto(BASE + '/work?recovery=1'); await settle(page)
    check('미완료 복구 query → 설문 재개', pathOf(page) === '/questions/checkpoint/design', pathOf(page))
    await context.close()
  }
  for (const [label, opts] of [
    ['완료 / → /work', {}],
    ['완료 + mode=questions → /work', { mode: 'questions', lastPath: '/questions/brand?item=2' }],
    ['완료 + managementPath=/home → /work', { managementPath: '/home' }],
    ['완료 + managementPath=다른 유효 주소 → /work', { managementPath: '/growth/sales?tab=쿠팡' }],
    ['완료 + 잘못된 managementPath → /work', { managementPath: '/nope/../x?panel=recovery' }],
  ]) {
    const { page, context } = await fresh(browser, opts)
    const before = await storageSnapshot(page)
    await page.goto(BASE + '/'); await settle(page)
    check(label, (await stablePath(page)) === '/work', pathOf(page))
    const after = await storageSnapshot(page)
    check(label + ' · 진입이 저장 기록을 바꾸지 않음', before.onboardingRaw === after.onboardingRaw, 'mode=' + after.mode + ' managementPath=' + after.managementPath)
    await context.close()
  }
  {
    const { page, context } = await fresh(browser, {})
    await page.goto(BASE + '/questions/complete'); await settle(page)
    check('완료 화면 유지(자동 이동 없음)', (await stablePath(page)) === '/questions/complete')
    await page.getByRole('button', { name: '견본 확인' }).click(); await settle(page)
    check('완료 화면 견본 확인 대화상자', await page.getByRole('dialog').isVisible())
    await page.keyboard.press('Escape'); await settle(page)
    await page.getByRole('button', { name: '관리 화면으로 이동' }).click(); await settle(page)
    check('완료 화면 관리 진입 → /work', pathOf(page) === '/work', pathOf(page))
    await page.goto(BASE + '/questions/welcome'); await settle(page)
    await page.getByRole('link', { name: '관리 화면으로' }).click(); await settle(page)
    check('완료 사용자 소개 화면 관리 링크 → /work', pathOf(page) === '/work', pathOf(page))

    const nav = []
    page.on('framenavigated', (f) => { if (f === page.mainFrame()) nav.push(pathOf(page)) })
    const len0 = await page.evaluate(() => history.length)
    await page.goto(BASE + '/home'); await settle(page, 800)
    const len1 = await page.evaluate(() => history.length)
    check('/home → /work replace, 반복 없음', (await stablePath(page)) === '/work' && len1 - len0 <= 1, 'history +' + (len1 - len0))
    await page.goBack(); await settle(page)
    check('/home 뒤로 가기는 /home으로 돌아가지 않음', pathOf(page) !== '/home', pathOf(page))

    for (const [from, to] of [['/brand', '/workshop'], ['/account', '/workshop'], ['/account/settings', '/workshop?panel=settings'], ['/account/help', '/workshop?panel=help'],
      ['/brand/document', '/workshop'], ['/brand/document?panel=profile', '/workshop?panel=settings'], ['/products', '/assets/products'], ['/profile', '/workshop?panel=settings']]) {
      await page.goto(BASE + from); await settle(page)
      check('호환 주소 ' + from + ' → ' + to, (await stablePath(page, 500)) === to, pathOf(page))
    }
    await page.goto(BASE + '/workshop?panel=settings'); await settle(page)
    check('/workshop?panel=settings 설정 대화상자', await page.getByRole('dialog', { name: /설정/ }).isVisible())
    await page.keyboard.press('Escape'); await settle(page)
    check('설정 닫기 → query 제거(replace)', pathOf(page) === '/workshop', pathOf(page))
    await page.goto(BASE + '/brand/document?edit=1'); await settle(page)
    check('/brand/document?edit=1 → 브랜드 기준 다듬기(준비 중)', (await page.locator('h1').innerText()) === '브랜드 기준 다듬기' && pathOf(page) === '/brand/document?edit=1')

    for (const route of ['/growth/sales?tab=쿠팡', '/growth/sales?tab=고객 반응', '/work/approvals', '/work/publishing', '/work/calendar', '/work/messages', '/workshop', '/growth/documents', '/settings/channels', '/assets/products', '/assets/results', '/work/exports', '/work/library', '/assets/products/product-verify-1', '/help/inquiries', '/funding']) {
      await page.goto(BASE + route); await settle(page)
      const h1 = await page.locator('main h1').first().innerText().catch(() => '')
      await page.reload(); await settle(page)
      const h1b = await page.locator('main h1').first().innerText().catch(() => '')
      check('직접 접근·새로고침 유지 ' + route, pathOf(page) === route && h1 && h1 === h1b, h1)
    }
    await page.goto(BASE + '/growth/sales?tab=쿠팡'); await settle(page)
    check('판매 탭 aria-current(쿠팡)', (await page.locator('nav[aria-label="판매 채널"] [aria-current="page"]').innerText()) === '쿠팡')
    await page.getByRole('link', { name: '고객 반응' }).click(); await settle(page)
    check('판매 탭 이동 → 고객의 말', pathOf(page) === '/growth/sales?tab=고객 반응' && (await page.locator('h1').innerText()) === '고객의 말')
    await page.goto(BASE + '/growth/sales?tab=없는탭'); await settle(page)
    check('알 수 없는 판매 탭 → 전체 화면', (await page.locator('nav[aria-label="판매 채널"] [aria-current="page"]').innerText()) === '전체')

    for (const [route, expect] of [['/work?recovery=1', '/work'], ['/growth/sales?panel=recovery', '/work']]) {
      await page.goto(BASE + route); await settle(page)
      check('완료 복구 query ' + route + ' → ' + expect + '(반복 없음)', (await stablePath(page)) === expect, pathOf(page))
    }
    for (const route of ['/work/unknown', '/nope', '/workshop/x']) {
      await page.goto(BASE + route); await settle(page)
      check('미등록 주소 404 ' + route, (await page.locator('h1').innerText()) === '페이지를 찾을 수 없어요' && pathOf(page) === route)
    }
    await page.goto(BASE + '/questions/brand?item=0'); await settle(page)
    check('완료 후 명시적 설문 수정 화면 열림', pathOf(page).startsWith('/questions/brand'), pathOf(page))
    await page.goto(BASE + '/'); await settle(page)
    check('설문 수정 화면을 연 뒤에도 완료면 / → /work', pathOf(page) === '/work', pathOf(page))
    await context.close()
  }

  // ── 메뉴: 데스크톱 hover·클릭·키보드, 터치, 모바일 하단 메뉴 + 업무 데이터 보존 ──────────
  {
    const { page, context, issues } = await fresh(browser, { photo: true, drafts: [{ title: '검증 작업 하나' }] })
    await page.goto(BASE + '/work'); await settle(page, 600)
    const before = await storageSnapshot(page)
    const sidebar = page.locator('#management-menu')
    check('사이드바 기본 닫힘(1440)', !(await sidebar.isVisible()))
    await page.mouse.move(5, 400); await settle(page)
    check('왼쪽 가장자리 hover → 사이드바 열림', await sidebar.isVisible())
    check('제작 메뉴 활성', (await sidebar.locator('[aria-current="page"]').first().innerText()).includes('제작'))
    await page.screenshot({ path: path.join(shots, 'sidebar-open-1440.png') })
    for (const [name, route] of [['발행', '/work/publishing'], ['판매', '/growth/sales'], ['기회', '/growth/opportunities'], ['제작', '/work']]) {
      await page.mouse.move(5, 400); await settle(page)
      await sidebar.getByRole('link', { name, exact: true }).click(); await settle(page)
      check('사이드바 ' + name + ' → ' + route, pathOf(page) === route)
      await page.mouse.move(700, 400); await settle(page)
      check('사이드바 ' + name + ' 이동 후 닫힘', !(await sidebar.isVisible()))
    }
    await page.mouse.move(5, 400); await settle(page)
    await sidebar.getByRole('link', { name: /공방 관리/ }).click(); await settle(page)
    check('사이드바 공방 진입 → /workshop', pathOf(page) === '/workshop')
    await page.mouse.move(5, 400); await settle(page)
    check('공방 진입 활성', (await sidebar.locator('[aria-current="page"]').innerText()).includes('공방 관리'))
    await page.mouse.move(700, 400); await settle(page)
    await page.goto(BASE + '/settings/billing'); await settle(page)
    await page.mouse.move(5, 400); await settle(page)
    check('요금(/settings/billing)에서 제작 활성(원본 groupFor)', (await sidebar.locator('[aria-current="page"]').innerText()).includes('제작'))
    await page.mouse.move(700, 400); await settle(page)

    // 키보드: 화면을 열면 제목에 초점 → Shift+Tab으로 트리거(초점으로 열림) → 건너뛰기 링크로 나가면 닫힘 →
    // Tab으로 다시 트리거·메뉴 이동 → Escape 닫힘·트리거 복귀 → Enter로 열고 현재 메뉴로 초점 → 메뉴 밖으로 Tab 하면 닫힘
    await page.goto(BASE + '/work/publishing'); await settle(page)
    const trigger = page.getByRole('button', { name: '주 메뉴 열기' })
    const active = () => page.evaluate(() => document.activeElement.getAttribute('aria-label') || document.activeElement.textContent.trim())
    check('화면 진입 시 제목에 초점', (await active()) === '발행')
    await page.keyboard.press('Shift+Tab'); await settle(page)
    check('Shift+Tab: 트리거 초점 → 사이드바 열림·aria-expanded=true', (await active()) === '주 메뉴 열기' && await sidebar.isVisible() && (await trigger.getAttribute('aria-expanded')) === 'true')
    await page.screenshot({ path: path.join(shots, 'sidebar-keyboard-1440.png') })
    await page.keyboard.press('Shift+Tab'); await settle(page)
    check('Shift+Tab: 본문으로 이동 링크, 사이드바 닫힘', (await active()) === '본문으로 이동' && !(await sidebar.isVisible()) && (await trigger.getAttribute('aria-expanded')) === 'false')
    await page.keyboard.press('Tab'); await page.keyboard.press('Tab'); await page.keyboard.press('Tab'); await settle(page)
    check('Tab으로 트리거 → 로고 → 제작 메뉴', (await active()) === '제작' && await sidebar.isVisible(), await active())
    const outline = await page.evaluate(() => getComputedStyle(document.activeElement).outlineStyle + ' ' + getComputedStyle(document.activeElement).outlineColor)
    check('사이드바 초점 표시', !outline.startsWith('none'), outline)
    await page.keyboard.press('Escape'); await settle(page)
    check('Escape → 닫힘·트리거로 초점 복귀', !(await sidebar.isVisible()) && (await active()) === '주 메뉴 열기' && (await trigger.getAttribute('aria-expanded')) === 'false')
    await page.keyboard.press('Enter'); await settle(page)
    check('Enter → 열림·현재 메뉴(발행)로 초점', await sidebar.isVisible() && (await active()) === '발행')
    for (let i = 0; i < 5; i++) await page.keyboard.press('Tab')
    await settle(page)
    check('메뉴 끝(공방 관리) 다음 Tab → 본문으로 나가며 닫힘', !(await sidebar.isVisible()), await active())

    const after = await storageSnapshot(page)
    check('메뉴 순회 후 문답 저장 원문 동일', before.onboardingRaw === after.onboardingRaw)
    check('메뉴 순회 후 사진 원본 동일', JSON.stringify(before.photos) === JSON.stringify(after.photos), JSON.stringify(after.photos))
    check('메뉴 순회 후 제작 초안 동일', JSON.stringify(before.works) === JSON.stringify(after.works))
    check('메뉴 순회 중 콘솔 오류 없음', !issues.length, issues.join(' | '))
    await context.close()
  }
  {
    const { page, context } = await fresh(browser, {}, 1180, { hasTouch: true, isMobile: false })
    await page.goto(BASE + '/work'); await settle(page)
    const sidebar = page.locator('#management-menu')
    const trigger = page.getByRole('button', { name: '주 메뉴 열기' })
    const box = await trigger.boundingBox()
    check('터치 기기(1180, pointer:coarse) 트리거 폭 확대', box && box.width >= 24, JSON.stringify(box))
    await trigger.tap(); await settle(page)
    check('트리거 탭 → 열림', await sidebar.isVisible())
    await page.screenshot({ path: path.join(shots, 'sidebar-touch-1180.png') })
    await page.touchscreen.tap(900, 600); await settle(page)
    check('바깥 탭 → 닫힘', !(await sidebar.isVisible()))
    await trigger.tap(); await settle(page)
    await sidebar.getByRole('link', { name: '기회', exact: true }).tap(); await settle(page)
    check('터치로 메뉴 이동', pathOf(page) === '/growth/opportunities')
    await context.close()
  }
  {
    const { page, context } = await fresh(browser, {}, 1440, { reducedMotion: 'reduce' })
    await page.goto(BASE + '/work'); await settle(page)
    const duration = await page.locator('#management-menu').evaluate((el) => getComputedStyle(el).transitionDuration)
    check('reduced motion: 사이드바 전환 없음(1ms 미만)', duration.split(',').every((d) => parseFloat(d) < 0.001), duration)
    await context.close()
  }
  for (const width of [768, 390]) {
    const { page, context } = await fresh(browser, {}, width)
    await page.goto(BASE + '/work'); await settle(page)
    const nav = page.getByRole('navigation', { name: '모바일 주 메뉴' })
    check(width + 'px 하단 메뉴 5개', (await nav.getByRole('link').count()) === 5)
    check(width + 'px 사이드바·트리거 숨김', !(await page.locator('#management-menu').isVisible()) && !(await page.getByRole('button', { name: '주 메뉴 열기' }).isVisible()))
    for (const [name, route] of [['발행', '/work/publishing'], ['판매', '/growth/sales'], ['기회', '/growth/opportunities'], ['공방', '/workshop'], ['제작', '/work']]) {
      await nav.getByRole('link', { name, exact: true }).click(); await settle(page)
      check(width + 'px 하단 ' + name, pathOf(page) === route && (await nav.locator('[aria-current="page"]').innerText()) === name)
    }
    await page.goto(BASE + '/work/approvals'); await settle(page)
    check(width + 'px 하위 화면(승인함)에서 발행 활성', (await nav.locator('[aria-current="page"]').innerText()) === '발행')
    await page.goto(BASE + '/settings/channels'); await settle(page)
    check(width + 'px 채널 연결에서 판매 활성', (await nav.locator('[aria-current="page"]').innerText()) === '판매')
    await page.goto(BASE + '/assets/products'); await settle(page)
    check(width + 'px 상품에서 제작 활성', (await nav.locator('[aria-current="page"]').innerText()) === '제작')
    await page.goto(BASE + '/help/inquiries'); await settle(page)
    check(width + 'px 문의에서 공방 활성', (await nav.locator('[aria-current="page"]').innerText()) === '공방')
    await page.goto(BASE + '/settings/billing'); await settle(page)
    check(width + 'px 요금에서 제작 활성(원본 groupFor)', (await nav.locator('[aria-current="page"]').innerText()) === '제작')
    await context.close()
  }

  // ── 제작 초안 생성·저장·재개·미저장 입력 복구·저장 실패 ─────────────────
  {
    const { page, context, issues } = await fresh(browser, { photo: true })
    await page.goto(BASE + '/work'); await settle(page)
    const photoBefore = (await storageSnapshot(page)).photos
    await page.getByRole('link', { name: '새 작업 만들기' }).click(); await settle(page)
    check('새 작업 만들기 → /work/new(관리 셸 없음)', pathOf(page) === '/work/new' && !(await page.locator('#management-menu').count()))
    await page.getByRole('button', { name: '이 작업 시작하기' }).first().click(); await settle(page, 700)
    const projectPath = pathOf(page)
    check('이 작업 시작하기 → 작업 상세 생성', /^\/work\/projects\/work-/.test(projectPath), projectPath)
    let works = JSON.parse((await storageSnapshot(page)).works?.drafts || '{"works":[]}').works
    check('IndexedDB 초안 1개 생성', works.length === 1, works.map((w) => w.title).join(','))
    await page.getByRole('button', { name: '다음으로' }).click(); await settle(page, 600)
    await page.locator('#work-title').fill('검증 저장 작업명')
    await page.getByRole('button', { name: '지금 저장하기' }).click(); await settle(page, 700)
    await page.reload(); await settle(page, 700)
    check('저장 후 새로고침 복원', (await page.locator('#work-title').inputValue()) === '검증 저장 작업명')
    await page.locator('#work-title').fill('저장 안 한 입력')
    await page.goto(BASE + '/work'); await settle(page, 600)
    check('/work 히어로에 이어갈 작업', (await page.locator('#work-hero-title').innerText()) === '검증 저장 작업명')
    check('/work 만들던 자료 목록', await page.getByRole('link', { name: /검증 저장 작업명/ }).count() >= 1)
    await page.getByRole('link', { name: '작업 이어하기' }).click(); await settle(page, 700)
    check('작업 이어하기 → 저장 단계 재개', pathOf(page) === projectPath && await page.locator('#work-title').isVisible())
    check('미저장 입력 복구', (await page.locator('#work-title').inputValue()) === '저장 안 한 입력' && (await page.getByText('아직 저장하지 않았어요').count()) > 0)
    await page.evaluate(() => {
      const put = IDBObjectStore.prototype.put
      IDBObjectStore.prototype.put = function (...args) { if (window.__failPut && this.name === 'records') throw new DOMException('검증용 실패', 'QuotaExceededError'); return put.apply(this, args) }
      window.__failPut = true
    })
    await page.getByRole('button', { name: '지금 저장하기' }).click(); await settle(page, 700)
    check('저장 실패 안내(role=alert)와 다시 저장하기', await page.getByRole('alert').count() > 0 && await page.getByRole('button', { name: '다시 저장하기' }).count() > 0)
    check('저장 실패 후 입력 유지', (await page.locator('#work-title').inputValue()) === '저장 안 한 입력')
    works = JSON.parse((await storageSnapshot(page)).works.drafts).works
    check('저장 실패 시 기존 저장본 유지', works[0].title === '검증 저장 작업명')
    await page.evaluate(() => { window.__failPut = false })
    await page.getByRole('button', { name: '다시 저장하기' }).first().click(); await settle(page, 700)
    works = JSON.parse((await storageSnapshot(page)).works.drafts).works
    check('다시 저장하기 → 커밋', works[0].title === '저장 안 한 입력' && works[0].revision >= 3, 'revision ' + works[0].revision)
    await page.goto(BASE + '/work/library'); await settle(page)
    check('/work/library 목록', await page.getByRole('link', { name: /저장 안 한 입력/ }).count() === 1)
    check('사진 원본 보존(초안 흐름)', JSON.stringify(photoBefore) === JSON.stringify((await storageSnapshot(page)).photos))
    check('초안 흐름 콘솔 오류 없음', !issues.length, issues.join(' | '))
    await context.close()
  }

  // ── 공방·결과물·내보내기 연결 ─────────────────
  {
    const { page, context } = await fresh(browser, { photo: true })
    await page.goto(BASE + '/workshop'); await settle(page, 600)
    check('공방 제목 = 공방명', (await page.locator('h1').innerText()) === '검증 공방')
    check('공방 상품 사진 표시', await page.locator('img[alt="검증 상품 사진"]').count() === 1)
    await page.getByText('공방의 문장과 이야기').click(); await settle(page)
    await page.getByRole('button', { name: '브랜드 문서 받기' }).click(); await settle(page)
    check('브랜드 문서 받기 → 내보내기 대화상자', await page.getByRole('dialog', { name: '내보내기 옵션' }).isVisible())
    await page.keyboard.press('Escape'); await settle(page)
    await page.getByRole('button', { name: '도움' }).click(); await settle(page)
    check('도움 대화상자·query', pathOf(page) === '/workshop?panel=help' && await page.getByRole('dialog').isVisible())
    await page.keyboard.press('Escape'); await settle(page)
    await page.goto(BASE + '/work/exports'); await settle(page)
    check('확정 결과물 카드 2개', await page.locator('article').count() === 2)
    await page.getByRole('tab', { name: '디자인 자산' }).click(); await settle(page)
    check('결과물 탭 전환', await page.locator('article').count() === 1)
    await page.getByRole('button', { name: '내보내기', exact: true }).first().click(); await settle(page)
    check('결과물 내보내기 대화상자(선택 버전)', await page.getByRole('dialog', { name: '내보내기 옵션' }).isVisible())
    await page.keyboard.press('Escape'); await settle(page)
    await page.goto(BASE + '/growth/opportunities'); await settle(page)
    check('기회: 예시 공고 미표시', !(await page.getByText('공예 창작자 상품화 지원').count()) && await page.getByText('저장된 공고가 없어요.').count() === 1)
    const disabled = await page.locator('main button:disabled').evaluateAll((els) => els.map((e) => [e.textContent, e.getAttribute('aria-describedby') && document.getElementById(e.getAttribute('aria-describedby'))?.textContent?.length > 0]))
    check('기회: 비활성 버튼마다 이유 연결', disabled.length >= 2 && disabled.every(([, ok]) => ok), JSON.stringify(disabled))
    for (const route of ['/work/publishing', '/growth/sales?tab=고객 반응', '/work/approvals', '/assets/products', '/settings/channels', '/work/exports', '/growth/documents']) {
      await page.goto(BASE + route); await settle(page)
      const list = await page.locator('main button:disabled, main textarea:disabled').evaluateAll((els) => els.map((e) => !!(e.getAttribute('aria-describedby') && document.getElementById(e.getAttribute('aria-describedby'))?.textContent)))
      check('비활성 이유 연결 ' + route, list.every(Boolean), list.length + '개')
    }
    await context.close()
  }

  // ── 버전별 내보내기: 완료 화면(최신 버전 기본)과 결과물 카드(그 버전 미리 선택), 실제 다운로드 내용 ─────────
  {
    const { page, context, issues } = await fresh(browser, { brandV2: true })
    const dialog = page.getByRole('dialog', { name: '내보내기 옵션' })
    const exportTxt = async () => {
      await dialog.getByLabel('파일 형식').selectOption('TXT')
      const [download] = await Promise.all([page.waitForEvent('download'), dialog.getByRole('button', { name: '내보내기', exact: true }).click()])
      return { name: download.suggestedFilename(), text: fs.readFileSync(await download.path(), 'utf8') }
    }
    const selected = async () => ({ version: await dialog.getByLabel('확정 버전').inputValue(), badge: await dialog.getByText(/^확정 v\d+$/).innerText() })
    await page.goto(BASE + '/questions/complete'); await settle(page, 600)
    const before = (await storageSnapshot(page)).onboardingRaw
    await page.getByRole('button', { name: '브랜드 문서 내보내기' }).click(); await settle(page)
    let sel = await selected()
    check('완료 화면 내보내기: 최신 확정 버전(v2) 기본 선택', sel.version === 'brand-document-v2' && sel.badge === '확정 v2', JSON.stringify(sel))
    let file = await exportTxt()
    check('완료 화면 내보내기: v2 원문 다운로드', file.text === 'brand v2' && /_v2\.txt$/.test(file.name), file.name + ' ' + file.text)
    await dialog.getByLabel('확정 버전').selectOption('brand-document-v1'); await settle(page)
    file = await exportTxt()
    check('완료 화면 내보내기: 다른 버전(v1)으로 바꿔 다운로드', file.text === 'brand v1' && /_v1\.txt$/.test(file.name), file.name + ' ' + file.text)
    await page.keyboard.press('Escape'); await settle(page)
    check('완료 화면 유지(자동 이동 없음)', pathOf(page) === '/questions/complete', pathOf(page))

    await page.goto(BASE + '/work/exports'); await settle(page, 600)
    check('확정 결과물 카드 3개(브랜드 v1·v2, 디자인 v1)', await page.locator('article').count() === 3)
    for (const [version, text] of [['v1', 'brand v1'], ['v2', 'brand v2']]) {
      const card = page.locator('article').filter({ hasText: '브랜드 문서 · ' + version })
      await card.getByRole('button', { name: '내보내기', exact: true }).click(); await settle(page)
      sel = await selected()
      check('결과물 카드 ' + version + ' 내보내기: 그 버전 미리 선택', sel.version === 'brand-document-' + version && sel.badge === '확정 ' + version, JSON.stringify(sel))
      file = await exportTxt()
      check('결과물 카드 ' + version + ' 내보내기: 그 버전 원문 다운로드', file.text === text, file.name + ' ' + file.text)
      await page.keyboard.press('Escape'); await settle(page)
    }
    const design = page.locator('article').filter({ hasText: '디자인 자산 · v1' })
    await design.getByRole('button', { name: '내보내기', exact: true }).click(); await settle(page)
    check('결과물 카드 디자인 자산 내보내기: 결과물·버전 선택', (await dialog.getByLabel('결과물').inputValue()) === 'design-system' && (await selected()).version === 'design-system-v1')
    await page.keyboard.press('Escape'); await settle(page)
    await page.goto(BASE + '/workshop'); await settle(page, 600)
    await page.getByText('공방의 문장과 이야기').click(); await settle(page)
    await page.getByRole('button', { name: '브랜드 문서 받기' }).click(); await settle(page)
    check('공방 브랜드 문서 받기: 최신 확정 버전(v2) 기본 선택', (await selected()).version === 'brand-document-v2')
    await page.keyboard.press('Escape'); await settle(page)
    check('내보내기 후 문답 저장 원문 동일', (await storageSnapshot(page)).onboardingRaw === before)
    check('내보내기 흐름 콘솔 오류 없음', !issues.length, issues.join(' | '))
    await context.close()
  }

  // ── 관리 CSS가 문답 화면에 번지지 않음 ─────────────────
  {
    const { page, context } = await fresh(browser, { unconfirm: 'design', mode: 'questions', lastPath: '/questions/about?step=0' })
    await page.goto(BASE + '/questions/about?step=0'); await settle(page, 600)
    const report = await page.evaluate(() => {
      const scoped = [...document.querySelectorAll('style[data-vite-dev-id]')].filter((s) => /components\/(studio|layout\/(AppLayout|Sidebar|MobileNavigation))|pages\/management|pages\/WorkPage/.test(s.dataset.viteDevId))
      const bare = []
      for (const s of scoped) for (const rule of s.sheet.cssRules) {
        const rules = rule.cssRules ? [...rule.cssRules] : [rule]
        for (const r of rules) if (r.selectorText) for (const sel of r.selectorText.split(',')) if (!/\.[_a-zA-Z]/.test(sel)) bare.push(s.dataset.viteDevId.split('/src/')[1] + ' ' + sel.trim())
      }
      return { files: scoped.length, bare, bodyBg: getComputedStyle(document.body).backgroundColor, shell: !!document.getElementById('management-menu') }
    })
    check('관리 CSS 규칙은 모두 모듈 클래스 범위', report.bare.length === 0, report.files + '개 파일 ' + report.bare.join(' | '))
    check('문답 화면에 관리 셸 없음', !report.shell)
    await page.screenshot({ path: path.join(shots, 'questions-about-1440.png') })
    await context.close()
  }

  // ── 반응형 넘침·하단 메뉴 가림·200% 확대와 같은 CSS 폭(720/640px 뷰포트 축소) · 긴 이름 ─────────────
  // 720·640px은 뷰포트만 줄인 근사값이다. 실제 브라우저 확대는 아래 '실제 브라우저 200% 확대'에서 따로 확인한다.
  {
    const long = { artistName: '아주아주긴작가이름을가진검증작가님입니다', workField: '아주 긴 분야 이름을 적은 검증용 금속 공예와 칠보와 도자 작업', brandName: '정말로길고길어서줄바꿈이필요한검증공방이름입니다아주길어요', region: '경기 안성시' }
    const routes = ['/work', '/work/publishing', '/work/messages', '/work/approvals', '/growth/sales', '/growth/sales?tab=고객 반응', '/settings/channels', '/growth/opportunities', '/growth/documents', '/workshop', '/work/exports', '/assets/products', '/work/library', '/brand/changes', '/nope']
    for (const [variant, opts] of [['기본·사진', { photo: true }], ['긴 이름·사진 없음·초안 4개', { names: long, drafts: [1, 2, 3, 4].map((i) => ({ title: '아주 긴 작업 이름을 가진 검증 작업 ' + i + ' — 줄바꿈과 말줄임을 확인합니다' })) }]]) {
      for (const width of [1440, 1280, 1024, 768, 720, 640, 390, 320]) {
        const { page, context } = await fresh(browser, opts, width)
        const problems = []
        for (const route of routes) {
          await page.goto(BASE + route); await settle(page, 250)
          const r = await page.evaluate(() => {
            const doc = document.documentElement
            const nav = document.querySelector('nav[aria-label="모바일 주 메뉴"]')
            window.scrollTo(0, doc.scrollHeight)
            const navTop = nav && getComputedStyle(nav).display !== 'none' ? nav.getBoundingClientRect().top : Infinity
            const main = document.querySelector('main > div')
            const last = main?.lastElementChild?.getBoundingClientRect()
            const wide = [...document.querySelectorAll('main *')].filter((e) => e.getBoundingClientRect().right > innerWidth + 1 && getComputedStyle(e).position !== 'fixed' && !e.closest('[class*="tabs"]')).slice(0, 3).map((e) => e.tagName + '.' + (e.className?.baseVal ?? e.className))
            return { overflow: doc.scrollWidth - innerWidth, covered: last ? last.bottom - navTop : 0, wide }
          })
          if (r.overflow > 0 || r.wide.length) problems.push(route + ' 가로넘침 ' + r.overflow + ' ' + r.wide.join(','))
          if (r.covered > 1) problems.push(route + ' 하단메뉴 가림 ' + Math.round(r.covered))
          if ((variant === '기본·사진' && [1440, 1024, 768, 390, 320].includes(width)) || (variant !== '기본·사진' && [1440, 390, 320].includes(width))) {
            await page.evaluate(() => window.scrollTo(0, 0))
            await page.screenshot({ path: path.join(shots, `${variant === '기본·사진' ? 'base' : 'long'}-${width}${route.replace(/[/?=& ]/g, '_')}.png`), fullPage: true })
          }
        }
        check(`반응형 ${variant} ${width}px${width === 720 ? '(1440의 200% 폭, 뷰포트 축소)' : width === 640 ? '(1280의 200% 폭, 뷰포트 축소)' : ''} 넘침·가림 없음`, !problems.length, problems.join(' | '))
        await context.close()
      }
    }
  }

  // ── 실제 브라우저 200% 확대 ─────────────────────────────
  // 뷰포트를 줄이지 않고 Chromium 자체 페이지 확대(임시 프로필의 기본 확대 200%, Ctrl + 와 같은 설정)를 켠 창에서 확인한다.
  // 1440×900·1280×800 창은 CSS 폭 약 700·630px(하단 메뉴), 2560×1440 창은 약 1270px(사이드바)이 된다.
  // 각 화면에서 Tab으로 모든 초점 요소를 돌며 화면 안에 있고 다른 요소(하단 메뉴·고정 하단 버튼 줄)에 가리지 않는지 본다.
  {
    async function tabAudit(page, max = 90) {
      const problems = [], seen = []
      await page.evaluate(() => { document.activeElement?.blur?.(); window.scrollTo(0, 0) })
      for (let i = 0; i < max; i++) {
        await page.keyboard.press('Tab'); await page.waitForTimeout(80)
        const r = await page.evaluate(() => {
          const e = document.activeElement
          if (!e || e === document.body || e === document.documentElement) return null
          const rect = e.getBoundingClientRect()
          const name = (e.getAttribute('aria-label') || e.textContent || e.value || e.tagName).trim().replace(/\s+/g, ' ').slice(0, 24)
          const overlays = [...document.querySelectorAll('nav[aria-label="모바일 주 메뉴"], footer[aria-label="작업 이동과 저장 상태"]')]
            .filter((o) => getComputedStyle(o).display !== 'none' && ['fixed', 'sticky'].includes(getComputedStyle(o).position) && !o.contains(e))
            // 모달 배경 아래에 깔린 고정 줄은 가리지 않으므로 제외한다(그 줄 가운데를 눌렀을 때 그 줄이 맨 위인 경우만).
            .filter((o) => { const b = o.getBoundingClientRect(); const top = document.elementFromPoint(b.left + b.width / 2, Math.min(b.top + b.height / 2, innerHeight - 1)); return top && o.contains(top) })
          const limit = Math.min(innerHeight, ...overlays.map((o) => o.getBoundingClientRect().top))
          const cx = Math.min(Math.max(rect.left + rect.width / 2, 0), innerWidth - 1)
          const cy = Math.min(Math.max(rect.top + Math.min(rect.height / 2, 12), 0), innerHeight - 1)
          const hit = document.elementFromPoint(cx, cy)
          const tall = rect.height > limit
          const inView = rect.width > 0 && rect.height > 0 && rect.left >= -1 && rect.right <= innerWidth + 1 && rect.top >= -1 && (tall ? rect.top < limit - 12 : rect.bottom <= limit + 1)
          return { id: e.tagName + ':' + name, inView, covered: !(hit && (hit === e || e.contains(hit))), rect: [rect.left, rect.top, rect.width, rect.height].map(Math.round), limit: Math.round(limit) }
        })
        if (!r) continue
        if (seen.length > 1 && r.id === seen[0]) break
        seen.push(r.id)
        if (!r.inView || r.covered) problems.push(r.id + (r.covered ? ' 가림' : ' 화면 밖') + ' ' + JSON.stringify(r.rect) + ' 한계 ' + r.limit)
      }
      return { problems, seen }
    }
    const layoutAudit = (page) => page.evaluate(() => {
      const out = { overflow: document.documentElement.scrollWidth - innerWidth, clipped: [], nav: null }
      for (const e of document.querySelectorAll('main *, [role="dialog"] *, nav[aria-label="모바일 주 메뉴"] *, #management-menu *')) {
        const cs = getComputedStyle(e)
        if (cs.display === 'none' || cs.visibility === 'hidden' || e.clientWidth <= 2 || !e.textContent.trim() || e.closest('[class*="tabs"]')) continue
        const hidden = cs.overflowX !== 'visible' || cs.overflow !== 'visible'
        const scrolls = ['auto', 'scroll'].includes(cs.overflowX) || ['auto', 'scroll'].includes(cs.overflowY)
        if (hidden && !scrolls && cs.textOverflow !== 'ellipsis' && e.scrollWidth > e.clientWidth + 1) out.clipped.push(e.tagName + '.' + String(e.className?.baseVal ?? e.className).split(' ')[0] + ' ' + e.textContent.trim().slice(0, 16))
      }
      const nav = document.querySelector('nav[aria-label="모바일 주 메뉴"]')
      if (nav && getComputedStyle(nav).display !== 'none') out.nav = [...nav.querySelectorAll('a')].map((a) => { const r = a.getBoundingClientRect(); return { t: a.textContent.trim(), ok: r.left >= 0 && r.right <= innerWidth + 1 && r.bottom <= innerHeight + 1 && a.scrollWidth <= a.clientWidth + 1 && a.scrollHeight <= a.clientHeight + 1 } })
      return out
    })
    // Playwright 스크린샷은 확대된 화면에서 CSS 크기로 잘라 왼쪽 위 1/4만 남으므로 CDP로 창 전체를 그대로 찍는다.
    const zoomShot = async (page, name) => {
      const cdp = await page.context().newCDPSession(page)
      const { data } = await cdp.send('Page.captureScreenshot', { format: 'png' })
      fs.writeFileSync(path.join(shots, name), Buffer.from(data, 'base64'))
      await cdp.detach()
    }
    for (const [w, h] of [[1440, 900], [1280, 800], [2560, 1440]]) {
      const z = await openZoomed(2, w, h)
      const { page } = z
      await seed(page, { photo: true, drafts: [{ title: '확대 검증 작업', step: 1, context: '확대 검증 맥락' }] })
      await page.goto(BASE + '/work'); await settle(page, 600)
      const env = await page.evaluate(() => ({ cssWidth: innerWidth, cssHeight: innerHeight, dpr: devicePixelRatio, outer: outerWidth }))
      const tag = `실제 200% 확대 ${w}×${h} 창`
      check(tag + ': 브라우저 확대 적용(창 폭 그대로, CSS 폭 절반·devicePixelRatio 2)', env.dpr === 2 && env.outer === w && env.cssWidth <= w / 2, JSON.stringify(env))
      const narrow = env.cssWidth < 1024
      const screens = [['/work', '제작'], ['/workshop', '공방'], ['/workshop?panel=settings', '설정 대화상자'], ['/workshop?panel=help', '도움 대화상자'], ['/work/publishing', '발행'], ['/settings/channels', '채널 연결'], ['/work/projects/work-verify-0', '제작 편집(고정 하단 버튼)']]
      for (const [route, name] of screens) {
        await page.goto(BASE + route); await settle(page, 600)
        const dialog = route.includes('panel=')
        if (dialog) check(tag + ' ' + name + ' 열림', await page.getByRole('dialog').isVisible())
        const lay = await layoutAudit(page)
        check(tag + ' ' + name + ': 가로 넘침·글자 잘림 없음', lay.overflow <= 0 && !lay.clipped.length, 'overflow ' + lay.overflow + ' ' + lay.clipped.slice(0, 4).join(' | '))
        if (lay.nav) check(tag + ' ' + name + ': 하단 메뉴 5개 모두 보이고 이름 잘림 없음', lay.nav.length === 5 && lay.nav.every((n) => n.ok), JSON.stringify(lay.nav))
        const tab = await tabAudit(page)
        check(tag + ' ' + name + ': Tab 초점 요소가 모두 화면 안·가림 없음', tab.seen.length > 0 && !tab.problems.length, tab.seen.length + '개 ' + tab.problems.slice(0, 4).join(' | '))
        if (dialog) check(tag + ' ' + name + ': 닫기 버튼에 Tab으로 닿음', tab.seen.some((s) => /닫기/.test(s)), tab.seen.join(','))
        if (route.startsWith('/work/projects/')) {
          const foot = await page.evaluate(() => {
            const f = document.querySelector('footer[aria-label="작업 이동과 저장 상태"]')
            const parts = [...f.querySelectorAll('button, a, [aria-live]')].filter((e) => e.getClientRects().length && e.textContent.trim()).map((e) => { const r = e.getBoundingClientRect(); return { t: e.textContent.trim().slice(0, 14), l: r.left, r: r.right, t0: r.top, b: r.bottom } })
            const overlap = []
            for (let i = 0; i < parts.length; i++) for (let j = i + 1; j < parts.length; j++) { const a = parts[i], b = parts[j]; if (a.l < b.r - 1 && b.l < a.r - 1 && a.t0 < b.b - 1 && b.t0 < a.b - 1) overlap.push(a.t + '×' + b.t) }
            window.scrollTo(0, document.documentElement.scrollHeight)
            const fr = f.getBoundingClientRect()
            const last = [...document.querySelector('main').querySelectorAll('input, textarea, select, button, a')].filter((e) => e.getClientRects().length).at(-1)?.getBoundingClientRect()
            return { parts: parts.map((p) => p.t), outside: parts.filter((p) => p.l < 0 || p.r > innerWidth + 1 || p.b > innerHeight + 1).map((p) => p.t), overlap, footerH: Math.round(fr.height), vh: innerHeight, lastHidden: last ? Math.round(last.bottom - fr.top) : null }
          })
          check(tag + ' 제작 편집: 고정 하단 버튼 화면 안·서로 겹침 없음', foot.parts.length >= 2 && !foot.outside.length && !foot.overlap.length, JSON.stringify(foot))
          check(tag + ' 제작 편집: 끝까지 내리면 마지막 입력이 하단 버튼 줄 위로 올라옴', foot.lastHidden !== null && foot.lastHidden <= 1, JSON.stringify(foot))
          await page.evaluate(() => window.scrollTo(0, 0))
          await page.locator('#work-title').focus(); await settle(page, 200)
          await zoomShot(page, `zoom200-${w}-work-project-input-focused.png`)
        }
        await page.evaluate(() => window.scrollTo(0, 0))
        await zoomShot(page, `zoom200-${w}${route.replace(/[/?=& ]/g, '_')}.png`)
      }
      if (!narrow) {
        await page.goto(BASE + '/work'); await settle(page, 500)
        await page.getByRole('button', { name: '주 메뉴 열기' }).focus(); await settle(page)
        const side = await page.evaluate(() => [...document.getElementById('management-menu').querySelectorAll('a, button')].map((e) => { const r = e.getBoundingClientRect(); return { t: e.textContent.trim().slice(0, 8), ok: r.left >= 0 && r.right <= innerWidth && r.top >= 0 && r.bottom <= innerHeight && e.scrollWidth <= e.clientWidth + 1 } }))
        check(tag + ': 사이드바(초점으로 열림) 항목 모두 화면 안·잘림 없음', side.length >= 6 && side.every((s) => s.ok), JSON.stringify(side))
        await zoomShot(page, `zoom200-${w}-sidebar.png`)
      }
      check(tag + ': 콘솔 오류 없음', !z.issues.length, z.issues.join(' | '))
      await z.close()
    }
  }

  await browser.close()
  fs.writeFileSync(path.join(OUT, 'flows.json'), JSON.stringify({ at: new Date().toISOString(), base: BASE, passed: results.filter((r) => r.ok).length, failed: results.filter((r) => !r.ok).length, results }, null, 2))
  console.log('\n' + results.filter((r) => r.ok).length + ' passed, ' + results.filter((r) => !r.ok).length + ' failed')
  process.exit(results.some((r) => !r.ok) ? 1 : 0)
})().catch((e) => { console.error(e); process.exit(2) })
