export const roles = [
  { name: '메인', labels: '메인|주색|주조색' },
  { name: '서브', labels: '서브|보조색?|부색|강조색' },
  { name: '텍스트', labels: '텍스트(?:색)?|글자(?:색)?|본문색' },
  { name: '배경', labels: '배경(?:색)?|바탕(?:색)?|면' },
]

export function luminance(hex) {
  const [red, green, blue] = [1, 3, 5].map((offset) => {
    const channel = Number.parseInt(hex.slice(offset, offset + 2), 16) / 255
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

export function contrastRatio(a, b) {
  const lightA = luminance(a)
  const lightB = luminance(b)
  return (Math.max(lightA, lightB) + 0.05) / (Math.min(lightA, lightB) + 0.05)
}

export function readableInk(paper, ink) {
  if (ink && contrastRatio(paper, ink) >= 4.5) return ink
  return contrastRatio(paper, '#FFFFFF') >= 4.5 ? '#FFFFFF' : '#000000'
}

export function paletteFor(candidate) {
  const swatches = Array.isArray(candidate?.swatches) ? candidate.swatches : []
  const colors = [...new Set(swatches.filter((color) => typeof color === 'string' && /^#[0-9a-f]{6}$/i.test(color))
    .map((color) => color.toUpperCase()))]
  // API는 색 순서를 정하지 않고, 역할은 생성 원문에 기록한다. 견본에는 서버 swatches 안의 값만 쓴다.
  const labeled = roles.map(({ labels }) => {
    const match = candidate?.originalText?.match(new RegExp(`(?:^|[\\s/·,;()])(?:${labels})\\s*[:：=]?\\s*(#[0-9a-f]{6})\\b`, 'i'))
    const hex = match?.[1].toUpperCase()
    return colors.includes(hex) ? hex : undefined
  })
  const [labeledMain, labeledSub, labeledInk, labeledPaper] = labeled
  const byLight = [...colors].sort((a, b) => luminance(a) - luminance(b))
  const main = labeledMain ?? colors[0]
  const ink = labeledInk ?? (colors.length > 1 ? byLight.find((color) => color !== labeledPaper) : undefined)
  const paper = labeledPaper ?? (colors.length > 1 ? byLight.findLast((color) => color !== ink) : undefined)
  const sub = labeledSub ?? colors.find((color) => ![main, ink, paper].includes(color))
  const values = [main, sub, ink, paper]
  return {
    values, ink, paper, extra: colors.filter((color) => !values.includes(color)),
    inferred: values.some((color, index) => color && !labeled[index]),
  }
}
