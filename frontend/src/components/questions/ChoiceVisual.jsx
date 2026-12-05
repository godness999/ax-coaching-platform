import { useState } from 'react'
import styles from './Question.module.css'

function BrandPhotoPreview({ photo, id }) {
  const [failed, setFailed] = useState(false)
  if (failed) return <span id={id} className={styles.brandPhotoFallback}>참고 사진을 불러오지 못했어요.</span>

  return <img id={id} className={styles.brandPhoto} src={photo.src} alt={photo.alt}
    decoding="async" onError={() => setFailed(true)} />
}

// 후보의 종류(색·서체·심벌·판형·규칙·문장)에 맞는 작은 미리보기
export default function ChoiceVisual({ candidate, photo, photoId }) {
  const c = candidate
  if (photo) return <BrandPhotoPreview key={photo.src} photo={photo} id={photoId} />
  if (c.swatches) return <span className={styles.preview}>
    <span className={styles.chips} role="img" aria-label={'색 조합 ' + c.swatches.join(', ')}>{c.swatches.map((color) => <span key={color} style={{ '--chip': color }} />)}</span>
    <span className={styles.previewCaption}>색의 비율과 대비</span>
  </span>
  if (c.typeFamily) return <span className={styles.preview}>
    <span className={styles.typeSample} data-family={c.typeFamily} aria-hidden="true">Aa <span lang="ko">가나</span></span>
    <span className={styles.previewCaption}>{c.typeDetail}</span>
  </span>
  if (c.symbol) return <span className={styles.preview} role="img" aria-label={c.title + ' 기본 도형 심벌 예시'}>
    <span className={styles.symbol} data-symbol={c.symbol} aria-hidden="true"><i /><i /><i /></span>
    <span className={styles.previewCaption} aria-hidden="true">{c.symbolDetail}</span>
  </span>
  if (c.ratioPreview) return <span className={styles.preview} role="img" aria-label={c.ratioPreview + ' 배치 예시'}>
    <span className={styles.layout} data-layout={c.layout} aria-hidden="true"><i /><i /><i /></span>
    <span className={styles.previewCaption} aria-hidden="true">{c.ratioPreview}</span>
  </span>
  if (c.style) return <span className={styles.preview}>
    <span className={styles.styleLayout} style={{ borderRadius: c.style.radius, padding: Math.min(c.style.padding / 2, 20), gap: Math.min(c.style.gap, 20) }} aria-hidden="true"><i /><i /></span>
    <span className={styles.previewCaption}>간격 {c.style.gap}px · 여백 {c.style.padding}px</span>
  </span>
  return <span className={styles.preview}><span className={styles.textPreview}>{c.summary || c.text}</span></span>
}
