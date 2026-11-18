import { useState } from 'react'
import { createOnboardingStore, OnboardingContext } from './onboardingState'

export default function OnboardingProvider({ children }) {
  const [store] = useState(createOnboardingStore)
  return <OnboardingContext value={store}>{children}</OnboardingContext>
}
