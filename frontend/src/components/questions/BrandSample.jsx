import { aboutAnswer, choiceText, workshopName } from '../../app/onboardingModel'
import styles from './BrandSample.module.css'

const fonts = {
  sans: { family: 'var(--font-ui)', weight: 600 },
  bold: { family: 'var(--font-ui)', weight: 800 },
  serif: { family: 'Georgia, "Noto Serif KR", "Nanum Myeongjo", AppleMyungjo, Batang, serif', weight: 500 },
}

function luminance(hex) {
  const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) => c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4)
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

// 문답에서 확정한 색·서체·심벌·판형·규칙과 문장으로 조립한 공방 프로필 견본(플랫폼 DEPTH 테마와 별개)
export default function BrandSample({ data }) {
  const [color, typeface, logo, layout, rule] = data.stages.design.items.map((item) => item.candidates[item.selected] || {})
  const swatches = color.attributes?.swatches || ['#818E88', '#30302C', '#000C00', '#FFFFFF']
  // 글자는 가장 어두운 색, 바탕은 가장 밝은 색으로 두어 확정 색 조합 안에서 대비를 지킨다.
  const byLight = [...swatches].sort((a, b) => luminance(a) - luminance(b))
  const [primary, text, accent, surface] = [swatches[0], byLight[0], byLight[1], byLight.at(-1)]
  const font = fonts[typeface.attributes?.typeFamily] || fonts.sans
  const style = rule.attributes?.style || { radius: 12, gap: 16, padding: 32 }
  const name = workshopName(data)
  const product = data.products.find(p => p.productId === data.primaryProductId)
  const story = choiceText(data.stages.brand.items[2]) || choiceText(data.stages.start.direction)
  const tone = choiceText(data.stages.brand.items[5])

  return <article className={styles.sample} style={{ '--sample-primary': primary, '--sample-text': text, '--sample-accent': accent, '--sample-surface': surface, '--sample-radius': style.radius + 'px', '--sample-gap': style.gap + 'px', '--sample-padding': style.padding + 'px', '--sample-font': font.family, '--sample-weight': font.weight }}
    aria-label="확정 스타일 견본">
    <div className={styles.chips} role="img" aria-label={'확정한 색 ' + swatches.join(', ')}>{swatches.map((c, i) => <span key={i} style={{ background: c }} />)}</div>
    <div className={styles.profile}>
      <div className={styles.media}>
        <div className={styles.symbolBox}><span className={styles.symbol} data-symbol={logo.attributes?.symbol || 'orbit'} aria-hidden="true"><i /><i /><i /></span></div>
      </div>
      <div className={styles.copy}>
        <p className={styles.eyebrow}>{aboutAnswer(data, 'workField') || '작업 분야'}</p>
        <h3>{name || aboutAnswer(data, 'artistName')}</h3>
        {!name && <p className={styles.note}>공방 이름을 정하지 않아 작가 호칭으로 표시했어요.</p>}
        <p>{story}</p>
        {tone && <p className={styles.tone}>{tone}</p>}
        {product && <p className={styles.product}>{product.name} · {product.material} · {product.price}원</p>}
      </div>
    </div>
    <p className={styles.caption}>{logo.title || '심벌'} · {typeface.title || '서체'} · {layout.title || '판형'} · {rule.title || '규칙'}</p>
  </article>
}
