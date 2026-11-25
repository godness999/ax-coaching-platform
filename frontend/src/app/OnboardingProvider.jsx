import { useEffect, useState } from 'react'
import { createOnboardingStore, OnboardingContext } from './onboardingState'

export default function OnboardingProvider({ children }) {
  const [store] = useState(createOnboardingStore)
  useEffect(() => {
    store.load()
    return store.disconnect
  }, [store])
  return <OnboardingContext value={store}>{children}</OnboardingContext>
}
