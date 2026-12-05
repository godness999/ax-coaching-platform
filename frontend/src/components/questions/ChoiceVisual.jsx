import { useState } from 'react'
import DesignSpecimen from './DesignSpecimen'
import styles from './Question.module.css'

function BrandPhotoPreview({ photo, id }) {
  const [failed, setFailed] = useState(false)
  if (failed) return <span id={id} className={styles.brandPhotoFallback}>참고 사진을 불러오지 못했어요.</span>

  return <img id={id} className={styles.brandPhoto} src={photo.src} alt={photo.alt}
    decoding="async" onError={() => setFailed(true)} />
}

export default function ChoiceVisual({ candidate, photo, id, itemKey, designContext, review = false }) {
  if (photo) return <BrandPhotoPreview key={photo.src} photo={photo} id={id} />
  if (designContext) return <DesignSpecimen {...{ candidate, itemKey, designContext, review, id }} />
  return <span className={styles.preview}><span className={styles.textPreview}>{candidate.summary || candidate.text}</span></span>
}
