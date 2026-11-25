import { useServerPhoto } from '../../app/serverPhoto'
import Button from '../common/Button'
import styles from './PhotoImage.module.css'

// 서버에 저장된 사진 한 장(ProductImage). 불러오지 못하면 깨진 이미지 대신 이유와 다시 불러오기를 보여준다.
export default function PhotoImage({ image, alt, compact = false }) {
  const { url, status, message, retry } = useServerPhoto(image)
  return <div className={[styles.box, compact && styles.compact].filter(Boolean).join(' ')}>
    {url ? <img src={url} alt={alt} /> : status === 'error'
      ? <div className={styles.status} role="alert">
        <p>사진을 불러오지 못했어요. {message}</p>
        <Button variant="secondary" size="small" onClick={retry}>사진 다시 불러오기</Button>
      </div>
      : <p className={styles.status} role="status">사진을 불러오고 있어요.</p>}
  </div>
}
