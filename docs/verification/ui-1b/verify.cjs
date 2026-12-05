// UI-1B 공통 컴포넌트 격리 브라우저 검증(실제 Chromium, 제품 API·DB·AI 호출 없음).
// 준비: harness가 같은 폴더에 있다. vite.config.mjs로 두 서버를 띄운다.
//   5188 = 작업 트리(UI1B_SRC 생략), 5189 = 기준(UI-1A 토큰 + 기존 공통 컴포넌트, UI1B_SRC=기준 복사본)
// 실행: PW_CORE=<playwright-core 경로> NEW=http://127.0.0.1:5188 BASE=http://127.0.0.1:5189 SHOTS=<저장 폴더> node verify.cjs
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { chromium } = require(process.env.PW_CORE || 'playwright-core')

const NEW = process.env.NEW || 'http://127.0.0.1:5188'
const BASE = process.env.BASE || 'http://127.0.0.1:5189'
const SHOTS = process.env.SHOTS || path.join(process.env.TEMP || '.', 'ui1b-shots')
const EXE = process.env.CHROME || path.join(process.env.LOCALAPPDATA || '', 'ms-playwright/chromium-1248/chrome-win64/chrome.exe')
fs.mkdirSync(SHOTS, { recursive: true })

let pass = 0
const fails = []
const ok = (cond, name, detail = '') => { if (cond) { pass += 1; console.log('PASS', name) } else { fails.push(name + ' ' + detail); console.log('FAIL', name, detail) } }
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

const PROPS = ['color', 'backgroundColor', 'backgroundImage', 'borderTopColor', 'borderTopWidth', 'borderTopStyle', 'borderTopLeftRadius', 'fontSize', 'lineHeight', 'fontWeight', 'letterSpacing', 'minHeight', 'height', 'width', 'paddingTop', 'paddingLeft', 'boxShadow', 'outlineStyle', 'outlineColor', 'outlineWidth', 'filter', 'opacity', 'display', 'position', 'cursor', 'textDecorationLine']

// 구역 안의 모든 요소(와 ::before/::after)의 계산 스타일을 순서대로 모은다.
// 이 요소들은 UI-1B에서 새로 생긴 opt-in 기능(위험 변형·aria-busy·성공/오류/AI 배지·선택 카드)이라 기준과 비교하지 않는다.
const NEW_ONLY = ['danger', 'busy', 'card-sel', 'card-on', 'card-off']
function dumpSection([id, props, skip]) {
  const root = document.getElementById(id)
  const rows = []
  const walk = (el, path) => {
    if (skip.some((name) => el.id === id.replace(/-.*/, '') + '-' + name) || el.closest('#' + id.replace(/-.*/, '') + '-badges span:nth-child(n+4)')) return
    const style = getComputedStyle(el)
    rows.push([path + '<' + el.tagName.toLowerCase() + (el.id ? '#' + el.id.replace(/^[a-z]+-/, '') : '') + '>', Object.fromEntries(props.map((p) => [p, style[p]]))])
    Array.from(el.children).forEach((child, i) => walk(child, path + '/' + i))
  }
  walk(root, id)
  return rows
}

async function open(browser, base, width, height, extra = {}) {
  const context = await browser.newContext({ viewport: { width, height }, ...extra })
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', (e) => errors.push(e.message))
  page.on('console', (m) => { if (m.type() === 'error') errors.push(m.text()) })
  await page.goto(base + '/harness.html')
  await page.waitForSelector('#legacy-primary')
  await page.evaluate(() => document.fonts.ready)
  return { page, context, errors }
}

const css = (page, selector, prop, pseudo) => page.evaluate(([s, p, ps]) => getComputedStyle(document.querySelector(s), ps || null)[p], [selector, prop, pseudo])
const rgb = (text) => (text.match(/[\d.]+/g) || []).map(Number)
const lum = ([r, g, b]) => { const f = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4 }; return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b) }
const contrast = (a, b) => { const [x, y] = [lum(rgb(a)), lum(rgb(b))]; return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05) }

async function legacyComparison(browser) {
  // 기준(기존 컴포넌트)과 작업 트리의 기본 범위 계산 스타일 비교: 기본·호버·포커스·대화상자·처리 창.
  const out = {}
  for (const [label, base] of [['new', NEW], ['base', BASE]]) {
    const { page, context } = await open(browser, base, 1280, 720)
    const dump = { rest: await page.evaluate(dumpSection, ['legacy', PROPS, NEW_ONLY]) }
    await page.hover('#legacy-secondary'); await sleep(350); dump.hoverSecondary = await page.evaluate(dumpSection, ['legacy-buttons', PROPS, NEW_ONLY])
    await page.hover('#legacy-primary'); await sleep(350); dump.hoverPrimary = await page.evaluate(dumpSection, ['legacy-buttons', PROPS, NEW_ONLY])
    await page.hover('#legacy-quiet'); await sleep(350); dump.hoverQuiet = await page.evaluate(dumpSection, ['legacy-buttons', PROPS, NEW_ONLY])
    await page.mouse.move(0, 0); await sleep(350)
    await page.focus('#legacy-f-basic'); await sleep(350); dump.focusInput = await page.evaluate(dumpSection, ['legacy-fields', PROPS, NEW_ONLY])
    await page.click('#legacy-open-dialog'); await sleep(150)
    dump.dialog = await page.evaluate(() => { const d = document.querySelector('#legacy dialog'); const rows = []; const style = getComputedStyle(d); rows.push(['dialog', Object.fromEntries(['backgroundColor', 'borderTopWidth', 'borderTopLeftRadius', 'width', 'color', 'boxShadow', 'paddingTop'].map((p) => [p, style[p]]))]); const bd = getComputedStyle(d, '::backdrop'); rows.push(['backdrop', { backgroundColor: bd.backgroundColor }]); d.querySelectorAll('*').forEach((el, i) => { const s = getComputedStyle(el); rows.push(['d' + i + el.tagName, Object.fromEntries(['color', 'backgroundColor', 'fontSize', 'paddingTop', 'borderBottomWidth', 'borderBottomColor'].map((p) => [p, s[p]]))]) }); return rows })
    await page.keyboard.press('Escape'); await sleep(100)
    await page.click('#legacy-open-run'); await sleep(150)
    dump.job = await page.evaluate(() => { const d = document.querySelector('#legacy dialog'); const rows = []; const style = getComputedStyle(d); rows.push(['job', Object.fromEntries(['backgroundColor', 'width', 'height', 'position', 'paddingTop', 'borderTopLeftRadius', 'display'].map((p) => [p, style[p]]))]); const bd = getComputedStyle(d, '::backdrop'); rows.push(['backdrop', { backgroundColor: bd.backgroundColor }]); d.querySelectorAll('*').forEach((el, i) => { const s = getComputedStyle(el); rows.push(['j' + i + el.tagName, Object.fromEntries(['color', 'backgroundColor', 'fontSize', 'stroke', 'width', 'height', 'opacity'].map((p) => [p, s[p]]))]) }); return rows })
    out[label] = dump
    await context.close()
  }
  const diffs = []
  for (const key of Object.keys(out.base)) {
    const [a, b] = [out.base[key], out.new[key]]
    if (a.length !== b.length) { diffs.push(key + ': 행 수 ' + a.length + ' → ' + b.length); continue }
    a.forEach(([name, props], i) => {
      for (const prop of Object.keys(props)) if (props[prop] !== b[i][1][prop]) diffs.push(`${key} ${name} ${prop}: ${props[prop]} → ${b[i][1][prop]}`)
    })
  }
  return diffs
}

async function themed(browser, width, height) {
  const { page, context, errors } = await open(browser, NEW, width, height)
  const wide = width >= 1000
  for (const [id, primaryText, focusWidth, focusRing, dialogBg, dialogRadius, lineHeight, borderAlpha] of [
    ['onb', 'rgb(20, 42, 52)', '2px', 'rgb(255, 255, 255)', 'rgb(25, 62, 76)', '10px', '24px', '0\.42'],
    ['main', 'rgb(23, 53, 65)', '3px', 'rgb(185, 203, 212)', 'rgb(38, 59, 69)', '8px', '22px', '0\.48'],
  ]) {
    const tag = `[${id}${width}] `
    // 버튼
    ok(await css(page, `#${id}-primary`, 'backgroundColor') === 'rgb(255, 255, 255)', tag + '주요 버튼 배경 흰색')
    ok(await css(page, `#${id}-primary`, 'color') === primaryText, tag + '주요 버튼 글자색 ' + primaryText, await css(page, `#${id}-primary`, 'color'))
    const [minH, fs, lh, fw, pt, pl, rad] = await Promise.all(['minHeight', 'fontSize', 'lineHeight', 'fontWeight', 'paddingTop', 'paddingLeft', 'borderTopLeftRadius'].map((p) => css(page, `#${id}-primary`, p)))
    ok(minH === '44px' && fs === '14px' && lh === lineHeight && fw === '500' && pt === '10px' && pl === '18px' && rad === '6px', tag + '버튼 44px·14/(24|22)·500·10/18·6px', [minH, fs, lh, fw, pt, pl, rad].join(','))
    ok(await css(page, `#${id}-secondary`, 'backgroundColor') === 'rgba(0, 0, 0, 0)' && /255, 255, 255, 0\.5/.test(await css(page, `#${id}-secondary`, 'borderTopColor')), tag + '보조 버튼 투명·흰색 .5 테두리')
    ok(await css(page, `#${id}-quiet`, 'color') === 'rgb(185, 197, 202)', tag + '조용한 버튼 보조색')
    ok(await css(page, `#${id}-danger`, 'backgroundColor') === 'rgb(255, 180, 189)', tag + '위험 버튼 배경')
    ok(contrast(await css(page, `#${id}-primary`, 'color'), await css(page, `#${id}-primary`, 'backgroundColor')) >= 7, tag + '주요 버튼 대비 7:1 이상')
    ok(await css(page, `#${id}-disabled`, 'cursor') === 'not-allowed', tag + '비활성 버튼 커서')
    ok(await css(page, `#${id}-busy`, 'cursor') === 'progress', tag + 'aria-busy 버튼 커서')
    ok(await page.evaluate((i) => document.getElementById(i + '-disabled').disabled, id), tag + '비활성 버튼은 실제로 disabled')
    ok(await css(page, `#${id}-arrow`, 'color') === primaryText, tag + '링크 화살표 색이 글자색과 같음')
    ok(await css(page, `#${id}-link`, 'textDecorationLine') === 'none', tag + '링크 버튼 밑줄 없음')
    // 클릭 콜백 보존
    const before = await page.evaluate(() => window.__calls.clicks)
    await page.click(`#${id}-primary`)
    ok(await page.evaluate(() => window.__calls.clicks) === before + 1, tag + 'onClick 유지')
    // 입력
    ok(await css(page, `#${id}-f-basic`, 'color') === 'rgb(255, 255, 255)' && await css(page, `#${id}-f-basic`, 'backgroundColor') === 'rgba(0, 0, 0, 0)', tag + '기본 입력 투명·흰 글자')
    ok(new RegExp('255, 255, 255, ' + borderAlpha).test(await css(page, `#${id}-f-basic`, 'borderTopColor')), tag + '입력 기본 테두리 ' + borderAlpha)
    ok(await css(page, `#${id}-f-basic`, 'minHeight') === '44px', tag + '입력 최소 44px')
    ok(await css(page, `#${id}-f-basic`, 'color', '::placeholder') === 'rgb(185, 197, 202)', tag + '기본 자리표시자 보조색')
    await page.focus(`#${id}-f-basic`)
    await page.keyboard.press('Shift+Tab'); await page.keyboard.press('Tab'); await sleep(350) // 키보드 초점(focus-visible), 전환 종료 대기
    ok(await css(page, `#${id}-f-basic`, 'backgroundColor') === 'rgb(255, 255, 255)' && await css(page, `#${id}-f-basic`, 'color') === primaryText, tag + '포커스 시 흰 표면·짙은 글자')
    ok(await css(page, `#${id}-f-basic`, 'color', '::placeholder') === 'rgb(91, 112, 122)', tag + '포커스 자리표시자 #5B707A')
    ok(await css(page, `#${id}-f-basic`, 'outlineWidth') === focusWidth && await css(page, `#${id}-f-basic`, 'outlineColor') === focusRing, tag + '포커스 링 ' + focusWidth, await css(page, `#${id}-f-basic`, 'outlineWidth') + ' ' + await css(page, `#${id}-f-basic`, 'outlineColor'))
    ok(contrast('rgb(91, 112, 122)', 'rgb(255, 255, 255)') >= 4.5, tag + '포커스 자리표시자 대비 4.5:1 이상')
    ok(await css(page, `#${id}-f-error`, 'borderTopColor') === 'rgb(255, 180, 189)', tag + '오류 입력 테두리')
    ok(await page.evaluate((i) => { const f = document.getElementById(i + '-f-error'); const m = document.getElementById(f.getAttribute('aria-describedby')); return f.getAttribute('aria-invalid') === 'true' && m && /사용할 수 없/.test(m.textContent) }, id), tag + '오류 입력 aria 연결')
    ok(await css(page, `#${id}-f-error-error`, 'color') === 'rgb(255, 180, 189)', tag + '오류 문구 색')
    ok(await css(page, `#${id}-f-disabled`, 'cursor') === 'not-allowed', tag + '비활성 입력 커서')
    ok(await css(page, `#${id}-f-readonly`, 'color') === 'rgb(185, 197, 202)', tag + '읽기 전용 입력 보조 글자')
    ok(await page.evaluate((i) => document.getElementById(i + '-f-basic').required === true, id), tag + 'required 유지')
    // 비밀번호 보기
    await page.click(`#${id}-pw-toggle`)
    ok(await page.evaluate((i) => document.getElementById(i + '-f-pw').type === 'text' && document.getElementById(i + '-pw-toggle').getAttribute('aria-pressed') === 'true', id), tag + '비밀번호 보기 버튼 동작')
    ok(await page.evaluate((i) => { const el = document.getElementById(i + '-f-pw'); return parseFloat(getComputedStyle(el).paddingRight) >= 44 }, id), tag + '비밀번호 입력 오른쪽 여백 ≥ 44px')
    await page.click(`#${id}-pw-toggle`)
    // 카드
    ok(await css(page, `#${id}-card`, 'borderTopLeftRadius') === '8px', tag + '카드 모서리 8px')
    ok(await css(page, `#${id}-card-on`, 'borderTopWidth') === '1px' && /inset/.test(await css(page, `#${id}-card-on`, 'boxShadow')), tag + '선택 카드 안쪽 추가 테두리')
    ok(await css(page, `#${id}-card-on`, 'content', '::after') === '"✓" / ""', tag + '선택 카드 ✓ 표시(색 외 단서)')
    ok(await css(page, `#${id}-card-sel`, 'borderTopLeftRadius') === '10px', tag + '선택 카드 모서리 10px')
    if (id === 'main') {
      ok(await css(page, `#${id}-card-sel`, 'backgroundColor') === 'rgba(27, 44, 53, 0.65)', tag + 'MAIN 선택 카드 기본 배경')
      await page.hover(`#${id}-card-sel`)
      ok(await css(page, `#${id}-card-sel`, 'backgroundColor') === 'rgba(48, 67, 77, 0.85)', tag + 'MAIN 선택 카드 호버 배경')
      ok(await css(page, `#${id}-card-on`, 'backgroundColor') === 'rgba(53, 76, 88, 0.9)', tag + 'MAIN 선택 카드 선택 배경')
      await page.mouse.move(0, 0)
    }
    ok(lum(rgb(await css(page, `#${id}-card-brown`, 'color'))) > 0.9 && /^rgba\(255, 255, 255, 0\.0\d*\)$/.test(await css(page, `#${id}-card-brown`, 'backgroundColor')), tag + '브라운·세이지 카드가 어두운 표면으로', await css(page, `#${id}-card-brown`, 'backgroundColor'))
    // 배지
    ok(await page.evaluate((i) => Array.from(document.querySelectorAll('#' + i + '-badges span')).length === 6, id), tag + '배지 6종')
    ok(await css(page, `#${id}-badges span:nth-child(4)`, 'color') === 'rgb(194, 232, 211)', tag + '성공 배지 색')
    ok(await css(page, `#${id}-badges span:nth-child(4)`, 'content', '::before') === '"✓" / ""', tag + '성공 배지 기호')
    ok(await css(page, `#${id}-badges span:nth-child(5)`, 'content', '::before') === '"!" / ""', tag + '오류 배지 기호')
    // 머리말
    ok(await css(page, `#${id} h1`, 'color') !== 'rgb(48, 48, 44)', tag + '머리말 제목이 밝은 색')
    // 로고
    ok(await css(page, `#${id}-logo-auto img`, 'filter') === 'invert(1)', tag + '로고 자동 반전')
    ok(await css(page, `#${id}-logo-dark img`, 'filter') === 'none', tag + '로고 tone=dark 유지')
    ok(await css(page, `#${id}-logo-light img`, 'filter') === 'invert(1)', tag + '로고 inverse 호환')
    // 관리 공통
    ok(contrast(await css(page, `#${id}-studio h2`, 'color'), id === 'main' ? 'rgb(35, 54, 62)' : 'rgb(28, 42, 49)') >= 7, tag + '패널 제목 대비')
    ok(contrast(await css(page, `#${id}-studio p`, 'color'), id === 'main' ? 'rgb(35, 54, 62)' : 'rgb(28, 42, 49)') >= 4.5, tag + '패널 본문 대비')
    ok(await css(page, `#${id}-studio strong`, 'color') === 'rgb(52, 53, 47)', tag + '견본 포스터 글자색은 견본 값 유지')
    ok(await css(page, `#${id}-studio .page, #${id}-studio div`, 'color') !== '', tag + '관리 공통 렌더')

    // 대화상자 열기·닫기·초점
    await page.focus(`#${id}-open-dialog`)
    await page.click(`#${id}-open-dialog`); await sleep(150)
    const dlg = `#${id} dialog`
    ok(await css(page, dlg, 'backgroundColor') === dialogBg, tag + '대화상자 표면 ' + dialogBg, await css(page, dlg, 'backgroundColor'))
    ok(await css(page, dlg, 'borderTopWidth') === '1px' && /255, 255, 255, 0\.[34]/.test(await css(page, dlg, 'borderTopColor')), tag + '대화상자 테두리')
    ok(await css(page, dlg, 'borderTopLeftRadius') === (wide ? dialogRadius : '0px'), tag + '대화상자 모서리', await css(page, dlg, 'borderTopLeftRadius'))
    ok(await page.evaluate(() => document.activeElement.tagName === 'H2'), tag + '열릴 때 제목에 초점')
    ok(await page.evaluate((i) => document.querySelector('#' + i + ' dialog').matches(':modal'), id), tag + '모달 열림')
    ok(await css(page, dlg, 'color') !== 'rgb(0, 0, 0)', tag + '대화상자 글자색 상속')
    if (wide) ok(parseFloat(await css(page, dlg, 'width')) <= (id === 'main' ? 720 : 750) + 1, tag + '대화상자 최대 폭')
    ok(await page.evaluate((i) => { const d = document.querySelector('#' + i + ' dialog'); return d.scrollWidth <= d.clientWidth + 1 }, id), tag + '대화상자 가로 넘침 없음')
    ok(await css(page, `${dlg} input`, 'color') === 'rgb(255, 255, 255)', tag + '대화상자 안 입력 테마 상속')
    await page.screenshot({ path: path.join(SHOTS, `dialog-${id}-${width}.png`) })
    await page.keyboard.press('Escape'); await sleep(150)
    ok(await page.evaluate((i) => !document.querySelector('#' + i + ' dialog'), id), tag + 'Esc로 닫힘')
    ok(await page.evaluate((i) => document.activeElement.id === i + '-open-dialog', id), tag + '닫힌 뒤 초점 복귀')

    // AI 처리 창
    await page.click(`#${id}-open-run`); await sleep(200)
    const job = `#${id} dialog`
    const box = await page.evaluate((s) => { const r = document.querySelector(s).getBoundingClientRect(); return [r.x, r.y, r.width, r.height] }, job)
    ok(box[0] === 0 && box[1] === 0 && Math.abs(box[2] - width) <= 1 && Math.abs(box[3] - height) <= 1, tag + '처리 창이 화면 전체', box.join(','))
    const bgImg = await css(page, job, 'backgroundImage')
    const bgCol = await css(page, job, 'backgroundColor')
    if (id === 'main') ok(/linear-gradient\(160deg/.test(bgImg), tag + 'MAIN 처리 창 그라데이션', bgImg)
    else ok(bgImg === 'none' && bgCol === 'rgb(28, 42, 49)', tag + '온보딩 처리 창 단색 #1C2A31', bgImg + ' ' + bgCol)
    ok(await css(page, `${job} h2`, 'fontSize') === '24px' && await css(page, `${job} h2`, 'lineHeight') === '32px', tag + '처리 창 제목 24/32')
    ok(await css(page, `${job} #job-detail`, 'fontSize') === '14px', tag + '처리 창 설명 14')
    const logo = parseFloat(await css(page, `${job} div[aria-hidden]`, 'width'))
    ok(logo >= 84 && logo <= 140, tag + '처리 로고 84~140px', String(logo))
    ok(await page.evaluate(() => document.querySelector('dialog [aria-live]') !== null), tag + '읽기 도우미 라이브 영역 유지')
    ok(await page.evaluate(() => document.activeElement.textContent === '잠깐 멈추기'), tag + '처리 창 취소 버튼에 초점')
    ok(await page.evaluate((s) => { const d = document.querySelector(s); return d.scrollWidth <= d.clientWidth + 1 }, job), tag + '처리 창 가로 넘침 없음')
    await page.screenshot({ path: path.join(SHOTS, `job-run-${id}-${width}.png`) })
    const cancelBefore = await page.evaluate(() => window.__calls.cancel)
    await page.click(`${job} button`); await sleep(120)
    ok(await page.evaluate(() => window.__calls.cancel) === cancelBefore + 1, tag + '취소 콜백 호출')
    ok(await page.evaluate((i) => document.activeElement.id === i + '-open-run' || document.activeElement.tagName !== 'BODY', id), tag + '취소 뒤 초점 유지', await page.evaluate(() => document.activeElement.tagName))
    // 실패
    await page.click(`#${id}-open-fail`); await sleep(200)
    ok(await css(page, `${job} h2`, 'color') !== '', tag + '실패 창 표시')
    ok(await page.evaluate(() => /잠시 멈췄어요/.test(document.querySelector('dialog h2').textContent) && document.querySelector('dialog [data-state=error], dialog[data-state=error]') !== null), tag + '실패 상태 표시')
    ok(await page.evaluate((s) => { const d = document.querySelector(s); return d.scrollWidth <= d.clientWidth + 1 }, job), tag + '실패 창 가로 넘침 없음(긴 문구)')
    await page.screenshot({ path: path.join(SHOTS, `job-fail-${id}-${width}.png`) })
    const retryBefore = await page.evaluate(() => window.__calls.retry)
    await page.click(`${job} button:first-of-type`); await sleep(120)
    ok(await page.evaluate(() => window.__calls.retry) === retryBefore + 1, tag + '다시 준비 콜백 호출')
    await page.keyboard.press('Escape'); await sleep(120) // 처리 중 Esc = 취소 경로
    ok(await page.evaluate(() => !document.querySelector('dialog')), tag + 'Esc가 기존 콜백으로 연결되어 닫힘')

    // 가로 넘침
    ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1), tag + '페이지 가로 스크롤 없음')
    // 키보드 초점 링
    await page.focus(`#${id}-primary`)
    await page.keyboard.press('Shift+Tab'); await page.keyboard.press('Tab')
    ok(await css(page, `#${id}-primary`, 'outlineStyle') === 'solid', tag + '버튼 키보드 초점 링 보임')
    await page.screenshot({ path: path.join(SHOTS, `page-${id}-${width}.png`), fullPage: true })
  }

  // 명시 theme 전달, 중첩 legacy
  await page.click('#explicit-open-dialog'); await sleep(150)
  ok(await css(page, '#explicit dialog', 'backgroundColor') === 'rgb(38, 59, 69)', `[${width}] 테마 밖에서 theme="main" 지정한 대화상자`)
  await page.keyboard.press('Escape'); await sleep(100)
  await page.click('#nested-open-dialog'); await sleep(150)
  ok(await css(page, '#nested dialog', 'backgroundColor') === 'rgb(255, 255, 255)', `[${width}] MAIN 안의 theme="legacy" 대화상자는 기본 표면`)
  await page.keyboard.press('Escape'); await sleep(100)
  ok(errors.length === 0, `[${width}] 콘솔·페이지 오류 없음`, errors.join(' | '))
  await context.close()
}

async function reducedMotion(browser) {
  const { page, context } = await open(browser, NEW, 1280, 720, { reducedMotion: 'reduce' })
  await page.click('#main-open-run'); await sleep(150)
  const name = await page.evaluate(() => getComputedStyle(document.querySelector('dialog svg polygon')).animationName)
  ok(name === 'none', '[motion] 감소 설정에서 회전 없음', name)
  ok(await page.evaluate(() => document.querySelectorAll('dialog ol li').length === 3), '[motion] 감소 설정에서도 처리 단계 목록 표시')
  await context.close()
  const m2 = await open(browser, NEW, 1280, 720)
  await m2.page.click('#main-open-run'); await sleep(150)
  const running = await m2.page.evaluate(() => getComputedStyle(document.querySelector('dialog svg polygon')).animationName)
  ok(running !== 'none', '[motion] 기본 설정에서는 회전 표시', running)
  await m2.context.close()
}

;(async () => {
  const browser = await chromium.launch({ executablePath: EXE, headless: true })
  try {
    const diffs = await legacyComparison(browser)
    console.log('--- 기본(legacy) 범위 계산 스타일 차이 ' + diffs.length + '건')
    diffs.slice(0, 60).forEach((d) => console.log('  DIFF', d))
    ok(diffs.length === 0, '기본 범위가 기존 컴포넌트와 같은 계산 스타일', diffs.length + '건')
    await themed(browser, 1280, 720)
    await themed(browser, 390, 844)
    await reducedMotion(browser)
  } finally {
    await browser.close()
  }
  console.log(`\nPASS ${pass} / FAIL ${fails.length}`)
  fails.forEach((f) => console.log('  FAIL:', f))
  process.exit(fails.length ? 1 : 0)
})()
