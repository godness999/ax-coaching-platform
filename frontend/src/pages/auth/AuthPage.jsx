import { useRef, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../app/authState.js'
import { validateAuthInput } from '../../app/authInputs.js'
import BrandLogo from '../../components/brand/BrandLogo.jsx'
import Button from '../../components/common/Button.jsx'
import FormField from '../../components/common/FormField.jsx'
import styles from './AuthPage.module.css'

export function AuthSurface({ title, children }) {
  return <main className={styles.page}>
    <section className={styles.panel} aria-labelledby="auth-title">
      <div className={styles.logo}><BrandLogo to="/login" /></div>
      <h1 id="auth-title">{title}</h1>
      {children}
    </section>
  </main>
}

export default function AuthPage({ signup = false }) {
  const { actions } = useAuth()
  const navigate = useNavigate()
  const { state: routeState } = useLocation()
  const [fields, setFields] = useState({ loginId: '', password: '', passwordConfirmation: '' })
  const [errors, setErrors] = useState({})
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [shown, setShown] = useState(false)
  const locked = useRef(false)
  const title = signup ? '회원가입' : '로그인'

  function update(event) {
    const { name, value } = event.target
    setFields(previous => ({ ...previous, [name]: value }))
    setErrors(previous => ({ ...previous, [name]: undefined,
      ...(name === 'password' && { passwordConfirmation: undefined }) }))
    setMessage('')
  }

  async function submit(event) {
    event.preventDefault()
    if (locked.current) return
    setMessage('')
    const checked = validateAuthInput(fields, signup)
    setErrors(checked.errors)
    const first = Object.keys(checked.errors)[0]
    if (first) {
      event.currentTarget.elements.namedItem(first)?.focus()
      return
    }
    locked.current = true
    setBusy(true)
    try {
      if (signup) {
        await actions.signup(checked.input)
        navigate('/login', { replace: true, state: { signupComplete: true } })
      } else {
        await actions.login(checked.input)
      }
    } catch (error) {
      const code = error.error?.code
      if (code === 'LOGIN_ID_TAKEN') setErrors({ loginId: '이미 사용 중인 아이디예요.' })
      else if (code === 'VALIDATION_FAILED' && error.error.fieldErrors.length) {
        setErrors(Object.fromEntries(error.error.fieldErrors.map(field => [field.field, field.message])))
      } else if (error.retryAfter) setMessage(`요청이 많아요. ${error.retryAfter}초 뒤 다시 시도해 주세요.`)
      else setMessage(error.message || '요청을 완료하지 못했어요. 다시 시도해 주세요.')
    } finally {
      locked.current = false
      setBusy(false)
    }
  }

  const field = (name) => ({ name, value: fields[name], error: errors[name], onChange: update, required: true, disabled: busy })
  return <AuthSurface title={title}>
    {!signup && routeState?.signupComplete && <p className={styles.notice} role="status">가입했어요. 새 아이디로 로그인해 주세요.</p>}
    <form className={styles.form} onSubmit={submit} noValidate aria-busy={busy}>
      <FormField {...field('loginId')} label="아이디" autoComplete="username" autoCapitalize="none" spellCheck={false}
        help={signup ? '영문, 숫자, 밑줄, 하이픈 4자 이상' : undefined} />
      <div className={styles.password}>
        <FormField {...field('password')} id="auth-password" label="비밀번호" type={shown ? 'text' : 'password'}
          autoComplete={signup ? 'new-password' : 'current-password'} help={signup ? '15자 이상 입력해 주세요.' : undefined} />
        {!signup && <Button variant="secondary" size="small" aria-controls="auth-password" aria-pressed={shown}
          onClick={() => setShown(value => !value)}>{shown ? '숨기기' : '보기'}</Button>}
      </div>
      {signup && <FormField {...field('passwordConfirmation')} label="비밀번호 재확인" type="password" autoComplete="new-password" />}
      {message && <p role="alert" className={styles.error}>{message}</p>}
      <Button type="submit" disabled={busy}>{busy ? title + ' 중…' : title}</Button>
    </form>
    <p className={styles.switch}>{signup ? '이미 계정이 있나요?' : '계정이 없나요?'} <Link to={signup ? '/login' : '/signup'}>{signup ? '로그인' : '회원가입'}</Link></p>
  </AuthSurface>
}
