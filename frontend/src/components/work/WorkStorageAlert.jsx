import Button from '../common/Button'
import styles from './WorkStorageAlert.module.css'

export default function WorkStorageAlert({ error, retry }) {
  return <div className={styles.alert} role="alert">
    <p>제작 작업을 불러오지 못했어요. {error.message}</p>
    <Button variant="secondary" size="small" onClick={retry}>다시 불러오기</Button>
  </div>
}
