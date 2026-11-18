import { usePhotoUrl } from '../../app/photoAssetStorage'
import styles from './PhotoImage.module.css'

const statusText = {
  loading: '사진을 불러오고 있어요.',
  missing: '이 브라우저에서 원본 사진을 찾지 못했어요. 사진을 다시 올려주세요.',
  error: '이 브라우저의 사진 보관함을 열 수 없어요. 사진 정보는 남아 있어요.',
}

export default function PhotoImage({ assetId, alt, compact = false }) {
  const { url, status } = usePhotoUrl(assetId)
  return <div className={[styles.box, compact && styles.compact].filter(Boolean).join(' ')}>
    {url ? <img src={url} alt={alt} /> : <p className={styles.status} role={status === 'loading' ? 'status' : undefined}>{statusText[status]}</p>}
  </div>
}
