import { useSession } from './authState.js'
import { useEffect, useState } from 'react'
import { createOnboardingStore, OnboardingContext } from './onboardingState'

export default function OnboardingProvider({ children }) {
  const session = useSession()
  const [store] = useState(() => createOnboardingStore(session))
  useEffect(() => {
    store.load()
    return store.disconnect
  }, [store])
  // 서버에 아직 저장하지 않은 입력이 있으면 새로고침·창 닫기 전에 확인한다(입력은 이 탭에 임시 보관됨).
  useEffect(() => {
    function warn(event) {
      if (!store.hasUnsaved()) return
      event.preventDefault()
      event.returnValue = ''
    }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [store])
  return <OnboardingContext value={store}>{children}</OnboardingContext>
}
