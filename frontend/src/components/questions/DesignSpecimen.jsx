import { useState } from 'react'
import styles from './DesignSpecimen.module.css'
import questionStyles from './Question.module.css'

const roles = [
  { name: '메인', labels: '메인|주색|주조색' },
  { name: '서브', labels: '서브|보조색?|부색|강조색' },
  { name: '텍스트', labels: '텍스트(?:색)?|글자(?:색)?|본문색' },
  { name: '배경', labels: '배경(?:색)?|바탕(?:색)?|면' },
]
const typeWeights = [300, 400, 500, 600, 700, 800]
const headingWeights = new Map([['sans', 600], ['bold', 800], ['serif', 500]])
const symbols = new Set(['orbit', 'frame', 'stack'])

function luminance(hex) {
  const [red, green, blue] = [1, 3, 5].map((offset) => {
    const channel = Number.parseInt(hex.slice(offset, offset + 2), 16) / 255
    return channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

function paletteFor(candidate) {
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

function PaletteSpecimen({ candidate, review, id }) {
  const { values, ink, paper, extra, inferred } = paletteFor(candidate)
  const lights = ink && paper ? [luminance(ink), luminance(paper)] : null
  const ratio = lights ? (Math.max(...lights) + 0.05) / (Math.min(...lights) + 0.05) : null

  return <span id={id} className={styles.paletteSpecimen} data-review={review}>
    {review && <strong>색상 라이브러리 · 역할별 색상</strong>}
    <span className={styles.paletteStrip} aria-hidden="true">
      {roles.map(({ name }, index) => <span key={name} style={{ '--swatch': values[index] }} />)}
    </span>
    <span className={styles.paletteLegend}>
      {roles.map(({ name }, index) => <span key={name} className={styles.paletteEntry}>
        {review && <span className={styles.roleSwatch} style={{ '--swatch': values[index] }} aria-hidden="true" />}
        <span>{name}</span><code>{values[index] ?? '색상 없음'}</code>
      </span>)}
    </span>
    {extra.length > 0 && <span className={styles.extraSwatches}>
      <span>추가 색상</span>{extra.map((color) => <code key={color} className={styles.extraColor}>
        <span className={styles.roleSwatch} style={{ '--swatch': color }} aria-hidden="true" />{color}
      </code>)}
    </span>}
    {review && <>
      <span className={styles.contrast}>
        {ratio === null ? '텍스트와 배경의 대비를 계산할 수 없어요.' :
          `텍스트 / 배경 대비 ${(Math.floor(ratio * 100) / 100).toFixed(2)}:1 · 본문 기준 ${ratio >= 4.5 ? '충족' : '미달'}`}
        <span>WCAG 일반 크기 텍스트 기준 4.5:1</span>
      </span>
      {inferred && <span className={styles.caption}>역할 표기가 없는 색은 견본에서 용도를 정해 표시했어요.</span>}
    </>}
  </span>
}

function headingWeight(candidate) {
  const weight = candidate?.typeDetail?.match(/제목\s*[:：]?\s*([1-9]00)\b/)?.[1]
  return weight ? Number(weight) : headingWeights.get(candidate?.typeFamily) ?? 600
}

function TypeSpecimen({ candidate, review, id }) {
  if (!review) return <span id={id} className={styles.typePreview} data-family={candidate.typeFamily}>
    <span className={styles.typeSample} style={{ fontWeight: headingWeight(candidate) }} aria-hidden="true">
      Aa <span lang="ko">가나</span>
    </span>
    <span className={styles.caption}>{candidate.typeDetail}</span>
  </span>

  return <section className={styles.typeSpecimen} data-family={candidate.typeFamily} aria-label="서체 굵기 견본">
    <div className={styles.typeHeading}>
      <h2>TYPE SPECIMEN</h2>
      <strong>{candidate.title}</strong>
      <span className={styles.caption}>{candidate.typeDetail || '서체 조합 설명이 없어요.'}</span>
    </div>
    <div className={styles.typeWeights}>
      {typeWeights.map((weight) => <div key={weight} className={styles.typeRow} style={{ fontWeight: weight }}>
        <code>{weight}</code>
        <span lang="ko">작가의 손끝에서 시작한 이야기</span>
        <span className={styles.typeLatin}>Aa Bb 123</span>
      </div>)}
    </div>
    <div className={styles.typeUsage}>
      <strong>v28 사용 규격 예시</strong>
      <span>제목 <b>800</b> · 32px / 1.3</span>
      <span>본문 <b>400</b> · 16px / 1.6</span>
      <span>정보 <b>500</b> · 13px / 1.5</span>
    </div>
  </section>
}

function SymbolSpecimen({ candidate, id }) {
  return <span id={id} className={styles.symbolPreview}>
    <span className={styles.symbolStage}>
      <span className={questionStyles.symbol} data-symbol={candidate.symbol} role="img" aria-label={candidate.title}>
        <i /><i /><i />
      </span>
    </span>
    <span className={styles.caption}>{candidate.symbolDetail}</span>
  </span>
}

function ApplicationPhoto({ photo, name }) {
  const [failed, setFailed] = useState(false)
  if (photo.url && !failed) return <img className={styles.applicationPhoto} src={photo.url}
    alt={photo.alt || name + ' 사진'} decoding="async" onError={() => setFailed(true)} />
  const message = failed || photo.status === 'error' ? '사진을 불러오지 못했어요.'
    : photo.status === 'loading' ? '사진을 불러오고 있어요.' : '등록된 상품 사진이 없어요.'
  return <span className={styles.applicationPhotoFallback}>{message}</span>
}

function ApplicationSpecimen({ candidate, designContext, review, id }) {
  const { name, product, photo } = designContext
  const work = product?.name || '작품 제목'
  const artwork = <ApplicationPhoto key={photo.url} photo={photo} name={work} />
  const { layout, ratioPreview } = candidate

  return <span id={id} className={styles.application} data-review={review}>
    <span className={styles.applicationStage} data-layout={layout}>
      {layout === 0 && <span className={styles.socialFormats}>
        <span className={styles.formatGroup}>
          <span className={styles.feed}>{artwork}<span className={styles.socialTitle}><small>{name}</small><strong>{work}</strong></span></span>
          <span>피드 1:1</span>
        </span>
        <span className={styles.formatGroup}>
          <span className={styles.story}>{artwork}<span className={styles.socialTitle}><small>{name}</small><strong>{work}</strong></span></span>
          <span>스토리 9:16</span>
        </span>
      </span>}
      {layout === 1 && <span className={`${styles.paper} ${styles.productSheet}`}>
        <small>{name}</small>
        <span className={styles.productHero}>{artwork}</span>
        <strong>{work}</strong>
        <span className={styles.productCopy}>
          {product?.material && <small>소재 · {product.material}</small>}
          <span>소재의 표정과 만드는 이야기를 전합니다.</span>
        </span>
      </span>}
      {layout === 2 && <span className={styles.printFormats}>
        <span className={`${styles.paper} ${styles.printSheet}`}>
          <small>소개 카드 · {name}</small>
          <span className={styles.printPhoto}>{artwork}</span>
          <strong>{work}</strong>
        </span>
        <span className={styles.businessCard}>
          <strong>{name}</strong>
          <small>명함 · 90×50mm</small>
        </span>
      </span>}
    </span>
    <span className={styles.caption}>{ratioPreview}</span>
  </span>
}

function StyleSpecimen({ candidate, designContext, id }) {
  const { radius, gap, padding } = candidate.style
  const { ink, paper } = paletteFor(designContext.palette)
  const { typeface } = designContext
  return <span id={id} className={styles.stylePreview}>
    <span className={styles.styleSpecimen} data-family={typeface?.typeFamily} style={{
      borderRadius: radius, gap, padding, '--specimen-ink': ink, '--specimen-paper': paper,
    }}>
      <span className={styles.styleKicker}>BRAND SYSTEM</span>
      <strong style={{ fontWeight: headingWeight(typeface) }}>작품의 이야기를 전합니다.</strong>
      <span className={styles.styleRule} aria-hidden="true" />
      <span className={styles.styleCopy}>작가의 손끝에서 시작한 작은 장면</span>
    </span>
    <span className={styles.caption}>모서리 {radius}px · 간격 {gap}px · 여백 {padding}px</span>
  </span>
}

export default function DesignSpecimen({ candidate, itemKey, designContext, review, id }) {
  if (itemKey === 'DESIGN_PALETTE') return <PaletteSpecimen {...{ candidate, review, id }} />
  if (itemKey === 'DESIGN_TYPOGRAPHY' && headingWeights.has(candidate.typeFamily)) return <TypeSpecimen {...{ candidate, review, id }} />
  if (itemKey === 'DESIGN_LOGO' && symbols.has(candidate.symbol)) return <SymbolSpecimen candidate={candidate} id={id} />
  if (itemKey === 'DESIGN_FORMAT' && [0, 1, 2].includes(candidate.layout)) return <ApplicationSpecimen {...{ candidate, designContext, review, id }} />
  if (itemKey === 'DESIGN_STYLE' && ['radius', 'gap', 'padding'].every((key) => Number.isInteger(candidate.style?.[key]))) {
    return <StyleSpecimen candidate={candidate} designContext={designContext} id={id} />
  }
  return <span id={id} className={styles.caption}>이 방향의 시각 견본 정보가 없어요.</span>
}
