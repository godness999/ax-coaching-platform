import { choiceText, primaryProduct, productPhoto } from './onboardingModel'
import { useServerPhoto } from './serverPhoto'
import { confirmedPalette, workshopProfile } from './studioModel'

export function useWorkshopDesign(data) {
  const items = data.stages.design.items
  const candidates = items.map(item => item.approved ? item.candidates[item.selected] : null)
  const [selectedPalette, typeface, symbol, , style] = candidates
  const paletteText = choiceText(items[0])
  const palette = selectedPalette?.editedText && /#[0-9a-f]{6}\b/i.test(paletteText) ? {
    ...selectedPalette, originalText: paletteText, swatches: confirmedPalette(data),
  } : selectedPalette
  candidates[0] = palette
  const product = primaryProduct(data)
  const image = productPhoto(product)
  const photo = useServerPhoto(image)
  const designContext = {
    name: workshopProfile(data).displayName, product, photo: { ...photo, alt: image?.altText },
    palette, typeface, useBrandColors: true,
  }
  return { candidates, symbol, style, designContext }
}
