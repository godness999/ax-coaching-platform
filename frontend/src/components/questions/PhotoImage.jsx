import { useState } from 'react'
import { useServerPhoto } from '../../app/serverPhoto'
import Button from '../common/Button'
import WorkIcon from '../work/WorkIcons'
import styles from './PhotoImage.module.css'

export default function PhotoImage({ image, alt, compact = false, large = false, cover = false }) {
  const { url, status, message, retry } = useServerPhoto(image)
  const [invalidUrl, setInvalidUrl] = useState(null)
  const invalid = url && invalidUrl === url
  const mode = cover ? styles.cover : large ? styles.large : compact ? styles.compact : ''
  return <div className={[styles.box, mode].filter(Boolean).join(' ')}>
    {url && !invalid ? <>
      <img src={url} alt={alt} onError={() => setInvalidUrl(url)} />
      {cover && <span className={styles.registered}>등록한 사진</span>}
    </> : status === 'error' || invalid
      ? <div className={styles.status} role="alert">
        <p>사진을 불러오지 못했어요. {invalid ? '이미지 파일을 열 수 없어요.' : message}</p>
        <Button variant="secondary" size="small" onClick={retry}>사진 다시 불러오기</Button>
      </div>
      : status === 'none' ? <div className={styles.status}><WorkIcon kind="photo" /><p>등록한 사진이 없어요.</p></div>
        : <p className={styles.status} role="status">사진을 불러오고 있어요.</p>}
  </div>
}
