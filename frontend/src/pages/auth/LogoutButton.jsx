import { useRef, useState } from 'react'
import { useAuth } from '../../app/authState.js'
import Button from '../../components/common/Button.jsx'
import styles from './AuthPage.module.css'

// className: 배치하는 쪽이 오류 문구 위치를 정할 때 쓰는 선택 값이다(로그아웃 동작은 같다).
export default function LogoutButton({ className }) {
  const { actions } = useAuth()
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const submitting = useRef(false)
  async function logout() {
    if (submitting.current) return
    submitting.current = true
    setBusy(true)
    setError('')
    try { await actions.logout() } catch (failure) {
      setError(failure.message || '로그아웃을 완료하지 못했어요. 다시 시도해 주세요.')
    } finally {
      submitting.current = false
      setBusy(false)
    }
  }
  return <div className={className ? styles.logout + ' ' + className : styles.logout}>
    <Button variant="secondary" size="small" onClick={logout} disabled={busy}>{busy ? '로그아웃 중…' : '로그아웃'}</Button>
    {error && <p className={styles.error} role="alert">{error}</p>}
  </div>
}
