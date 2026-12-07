// UI-R0 공용 측정: 원본(DEPTH v28)과 React 화면에서 같은 함수로 배치·글자·고정 영역을 읽는다(읽기 전용).
// 클래스 이름에 의존하지 않도록 태그·역할·위치·계산 스타일로만 고른다.
const measureInPage = () => {
  const vw = innerWidth, vh = innerHeight
  const r4 = (r) => ({ x: Math.round(r.x), y: Math.round(r.y), w: Math.round(r.width), h: Math.round(r.height) })
  const visible = (e) => {
    if (!e.getClientRects().length) return false
    const s = getComputedStyle(e)
    if (s.visibility === 'hidden' || s.display === 'none' || Number(s.opacity) === 0) return false
    if (e.closest('[inert],[aria-hidden=true]') && !e.closest('dialog[open]')) return false
    const r = e.getBoundingClientRect()
    return r.width > 0 && r.height > 0
  }
  const font = (e) => { const s = getComputedStyle(e); return { fs: s.fontSize, fw: s.fontWeight, lh: s.lineHeight, color: s.color, ls: s.letterSpacing, align: s.textAlign } }
  const box = (e) => { const s = getComputedStyle(e); return { bg: s.backgroundColor, bgi: s.backgroundImage === 'none' ? '' : s.backgroundImage.slice(0, 90), border: s.borderTopWidth + ' ' + s.borderTopStyle + ' ' + s.borderTopColor, radius: s.borderTopLeftRadius, pad: s.padding, shadow: s.boxShadow === 'none' ? '' : s.boxShadow.slice(0, 60) } }
  const text = (e) => (e.innerText || e.value || e.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().slice(0, 40)
  const root = document.querySelector('dialog[open], [role=dialog]') && false ? null : document
  const all = [...root.querySelectorAll('body *')]
  const vis = all.filter(visible)
  // 글자 블록(직접 텍스트 노드가 있는 요소)
  const textEls = vis.filter((e) => [...e.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim()) && !['SCRIPT', 'STYLE', 'OPTION'].includes(e.tagName))
  const ext = textEls.reduce((a, e) => { const r = e.getBoundingClientRect(); return { l: Math.min(a.l, r.left), r: Math.max(a.r, r.right), t: Math.min(a.t, r.top), b: Math.max(a.b, r.bottom) } }, { l: 1e9, r: -1e9, t: 1e9, b: -1e9 })
  const h1 = vis.find((e) => e.tagName === 'H1')
  const fixed = vis.filter((e) => { const p = getComputedStyle(e).position; return (p === 'fixed' || p === 'sticky') }).filter((e) => !e.parentElement.closest('*') || ![...vis].some((o) => o !== e && o.contains(e) && ['fixed', 'sticky'].includes(getComputedStyle(o).position)))
  const footers = vis.filter((e) => e.tagName === 'FOOTER' || e.getAttribute('role') === 'contentinfo')
  const headers = vis.filter((e) => (e.tagName === 'HEADER' || e.getAttribute('role') === 'banner') && e.getBoundingClientRect().top < 120 && e.getBoundingClientRect().width > vw * 0.5)
  const navs = vis.filter((e) => e.tagName === 'NAV')
  const controls = vis.filter((e) => e.matches('button, a[href], [role=button]') && !e.closest('[aria-hidden=true]'))
  const inputs = vis.filter((e) => e.matches('input:not([type=hidden]):not([type=checkbox]):not([type=radio]):not([type=file]), textarea, select'))
  const imgs = vis.filter((e) => e.matches('img, svg, canvas, picture, [style*="background-image"]')).filter((e) => { const r = e.getBoundingClientRect(); return r.width >= 40 && r.height >= 40 && !e.closest('svg svg') })
  const headings = vis.filter((e) => /^H[1-4]$/.test(e.tagName))
  const html = document.documentElement, body = document.body
  const bodyStyle = getComputedStyle(body), htmlStyle = getComputedStyle(html)
  // 실제 배경: 화면 중앙 가장 바깥 큰 요소의 배경
  const bgOwner = vis.filter((e) => { const r = e.getBoundingClientRect(); return r.width >= vw * 0.9 && r.height >= vh * 0.6 }).map((e) => ({ tag: e.tagName.toLowerCase(), cls: String(e.className).slice(0, 50), ...box(e) })).filter((b) => b.bg !== 'rgba(0, 0, 0, 0)' || b.bgi).slice(0, 3)
  return {
    url: location.href.replace(/^https?:\/\/[^/]+/, ''), vw, vh,
    doc: { w: html.scrollWidth, h: html.scrollHeight, hscroll: html.scrollWidth > html.clientWidth + 1 },
    bg: { html: htmlStyle.backgroundColor + ' ' + (htmlStyle.backgroundImage === 'none' ? '' : htmlStyle.backgroundImage.slice(0, 80)), body: bodyStyle.backgroundColor + ' ' + (bodyStyle.backgroundImage === 'none' ? '' : bodyStyle.backgroundImage.slice(0, 80)), owners: bgOwner },
    fontFamily: bodyStyle.fontFamily.slice(0, 60),
    textExtent: textEls.length ? { left: Math.round(ext.l), right: Math.round(ext.r), width: Math.round(ext.r - ext.l), top: Math.round(ext.t), bottom: Math.round(ext.b) } : null,
    h1: h1 ? { text: text(h1), ...r4(h1.getBoundingClientRect()), ...font(h1) } : null,
    headings: headings.slice(0, 12).map((e) => ({ tag: e.tagName, text: text(e), ...r4(e.getBoundingClientRect()), fs: getComputedStyle(e).fontSize, fw: getComputedStyle(e).fontWeight })),
    headers: headers.slice(0, 3).map((e) => ({ ...r4(e.getBoundingClientRect()), pos: getComputedStyle(e).position, ...box(e) })),
    footers: footers.slice(0, 4).map((e) => ({ ...r4(e.getBoundingClientRect()), pos: getComputedStyle(e).position, text: text(e), ...box(e) })),
    navs: navs.slice(0, 6).map((e) => ({ label: e.getAttribute('aria-label') || '', ...r4(e.getBoundingClientRect()), pos: getComputedStyle(e).position, items: e.querySelectorAll('a,button').length })),
    fixed: fixed.slice(0, 8).map((e) => ({ tag: e.tagName.toLowerCase(), cls: String(e.className).slice(0, 50), ...r4(e.getBoundingClientRect()), pos: getComputedStyle(e).position, bg: getComputedStyle(e).backgroundColor })),
    controls: controls.slice(0, 40).map((e) => ({ tag: e.tagName.toLowerCase(), text: text(e), ...r4(e.getBoundingClientRect()), fs: getComputedStyle(e).fontSize, fw: getComputedStyle(e).fontWeight, color: getComputedStyle(e).color, ...box(e) })),
    controlCount: controls.length,
    inputs: inputs.slice(0, 12).map((e) => ({ tag: e.tagName.toLowerCase(), type: e.type || '', ...r4(e.getBoundingClientRect()), fs: getComputedStyle(e).fontSize, ...box(e) })),
    images: imgs.slice(0, 10).map((e) => ({ tag: e.tagName.toLowerCase(), ...r4(e.getBoundingClientRect()) })),
    texts: textEls.slice(0, 60).map((e) => ({ tag: e.tagName.toLowerCase(), text: text(e), ...r4(e.getBoundingClientRect()), fs: getComputedStyle(e).fontSize, fw: getComputedStyle(e).fontWeight, color: getComputedStyle(e).color })),
  }
}

module.exports = { measureInPage }
