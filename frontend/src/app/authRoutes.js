export function sessionRoute(phase, pathname) {
  if (phase === 'checking' || phase === 'error') return phase
  const path = pathname.toLowerCase().replace(/\/+$/, '')
  const authPage = path === '/login' || path === '/signup'
  if (phase === 'anonymous') return authPage ? path.slice(1) : 'redirect-login'
  return authPage ? 'redirect-entry' : 'business'
}
