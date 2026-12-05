import { useRef, useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { useAuth } from '../../app/authState.js'
import { validateAuthInput } from '../../app/authInputs.js'
import BrandLogo from '../../components/brand/BrandLogo.jsx'
import Button from '../../components/common/Button.jsx'
import FormField from '../../components/common/FormField.jsx'
import styles from './AuthPage.module.css'

// 로그인·회원가입·로그인 상태 확인·확인 실패가 함께 쓰는 단색 중앙 화면. 인증 영역에만 온보딩 테마를 켠다.
export function AuthSurface({ title, children }) {
  return <main className={styles.page} data-depth-theme="onboarding">
    <section className={styles.panel} aria-labelledby="auth-title">
      <div className={styles.logo}><BrandLogo to="/login" /></div>
      <h1 id="auth-title">{title}</h1>
      {children}
    </section>
  </main>
}

function PasswordField({ id, label, disabled, ...props }) {
  const [shown, setShown] = useState(false)
  return <FormField {...props} id={id} label={label} disabled={disabled} type={shown ? 'text' : 'password'}
    endAction={<button type="button" className={styles.visibility} disabled={disabled}
      aria-controls={id} aria-label={label + (shown ? ' 숨기기' : ' 보기')}
      onClick={() => setShown(value => !value)}>
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.75"
        strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        {shown ?
          <path d="M3 3l18 18M10.6 10.6a2 2 0 0 0 2.8 2.8M9.9 5.2A11 11 0 0 1 12 5c6 0 10 7 10 7a17 17 0 0 1-3.2 3.8M6.2 6.2C3.6 8.3 2 12 2 12s4 7 10 7a10 10 0 0 0 4.1-.9" />
        : <>
          <path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7-10-7-10-7Z" />
          <circle cx="12" cy="12" r="3" />
        </>}
      </svg>
    </button>} />
}

export default function AuthPage({ signup = false }) {
  const { actions } = useAuth()
  const navigate = useNavigate()
  const { state: routeState } = useLocation()
  const [fields, setFields] = useState({ loginId: '', password: '', passwordConfirmation: '' })
  const [errors, setErrors] = useState({})
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  const [submitted, setSubmitted] = useState(false)
  const locked = useRef(false)
  const title = signup ? '회원가입' : '로그인'

  function update(event) {
    const { name, value } = event.target
    const next = { ...fields, [name]: value }
    setFields(next)
    if (submitted) {
      const checked = validateAuthInput(next, signup)
      setErrors(previous => ({ ...previous, [name]: checked.errors[name],
        ...(signup && name === 'password' && { passwordConfirmation: checked.errors.passwordConfirmation }) }))
    }
    setMessage('')
  }

  async function submit(event) {
    event.preventDefault()
    if (locked.current) return
    setSubmitted(true)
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
      if (code === 'LOGIN_ID_TAKEN') setErrors({ loginId: '이미 사용 중인 아이디입니다.' })
      else if (code === 'INVALID_CREDENTIALS') setMessage('아이디 또는 비밀번호를 확인해 주세요.')
      else if (code === 'VALIDATION_FAILED' && error.error.fieldErrors.length) {
        setErrors(Object.fromEntries(error.error.fieldErrors.map(field => [field.field, field.message])))
      } else if (error.retryAfter) setMessage(`요청이 많아요. ${error.retryAfter}초 뒤 다시 시도해 주세요.`)
      else setMessage(error.message || '요청을 완료하지 못했어요. 다시 시도해 주세요.')
    } finally {
      locked.current = false
      setBusy(false)
    }
  }

  const field = (name, help) => ({
    name, value: fields[name], error: errors[name], onChange: update, required: true,
    showRequired: false, disabled: busy, help: signup && !errors[name] ? help : undefined,
  })
  return <AuthSurface title={title}>
    {!signup && routeState?.signupComplete && <p className={styles.notice} role="status">가입했어요. 새 아이디로 로그인해 주세요.</p>}
    <form className={styles.form} onSubmit={submit} noValidate aria-busy={busy}>
      <FormField {...field('loginId', <>4자 이상 입력해 주세요.<br />영문, 숫자, 밑줄(_), 하이픈(-) 사용 가능</>)}
        label="아이디" autoComplete="username" autoCapitalize="none" spellCheck={false} />
      <PasswordField {...field('password', '15자 이상 입력해 주세요.')} id="auth-password" label="비밀번호"
        autoComplete={signup ? 'new-password' : 'current-password'} />
      {signup && <PasswordField {...field('passwordConfirmation')} id="auth-password-confirmation"
        label="비밀번호 확인" autoComplete="new-password" />}
      {message && <p role="alert" className={styles.error}>{message}</p>}
      <Button type="submit" disabled={busy}>{busy ? title + ' 중…' : title}</Button>
    </form>
    <p className={styles.switch}>{signup ? '이미 계정이 있나요?' : '계정이 없나요?'} <Link to={signup ? '/login' : '/signup'}>{signup ? '로그인' : '회원가입'}</Link></p>
  </AuthSurface>
}
