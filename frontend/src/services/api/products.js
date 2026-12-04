import { requireField, validImage, validProduct, validProductHead } from './onboarding.js'

// 상품(D-PD-02·04)과 사진(D-IM-02~08) API. 경로의 ID는 서버가 준 10진 문자열이며 숫자로 바꾸지 않는다.
const idPattern = /^[1-9][0-9]{0,18}$/
function idOf(value) {
  if (typeof value !== 'string' || !idPattern.test(value)) throw new Error('올바르지 않은 ID예요.')
  return value
}
const productPath = (productId) => '/api/products/' + idOf(productId)
const imagePath = (productId, imageId) => productPath(productId) + '/images/' + idOf(imageId)

function productResult(data, productId) {
  requireField(validProduct(data) && (productId === undefined || data.productId === productId))
  return data
}

// ImageResult {image, product: ProductHead}. 응답의 사진은 요청한 상품·사진의 것이어야 한다.
function imageResult(data, productId, imageId) {
  requireField(data && validImage(data.image) && validProductHead(data.product) && data.image.productId === productId &&
    data.product.productId === productId && (imageId === undefined || data.image.productImageId === imageId))
  return { image: data.image, product: data.product }
}

// D-PD-02. 201 새 상품, 200 같은 키 재전송(meta.replayed). 같은 사용자 행동의 재전송은 같은 키·같은 본문을 보낸다(API 3.6).
export async function createProduct(transport, body, idempotencyKey) {
  const { data, meta } = await transport.sendJson('POST', '/api/products', body, { accepted: [200, 201], headers: { 'Idempotency-Key': idempotencyKey } })
  return { product: productResult(data), replayed: meta.replayed }
}

// D-PD-04. 바뀐 필드만 보낸다(생략=유지, null=비우기).
export async function patchProduct(transport, productId, expectedVersion, changes) {
  const { data } = await transport.sendJson('PATCH', productPath(productId), { expectedVersion, ...changes })
  return productResult(data, productId)
}

// D-IM-02. multipart. 파일마다 새 키를 쓰고, 재전송은 같은 파일·같은 expectedProductVersion·같은 키를 보낸다.
export async function uploadImage(transport, productId, { file, expectedProductVersion, cutCode }, idempotencyKey) {
  const form = new FormData()
  form.append('expectedProductVersion', expectedProductVersion)
  if (cutCode) form.append('cutCode', cutCode)
  form.append('file', file, file.name)
  const { data, meta } = await transport.sendJson('POST', productPath(productId) + '/images', form, { accepted: [200, 201], headers: { 'Idempotency-Key': idempotencyKey } })
  return { ...imageResult(data, productId), replayed: meta.replayed }
}

// D-IM-04. 멱등 키를 받지 않으므로 응답이 유실되면 자동 재전송하지 않고 재조회로 확인한다.
export async function replaceImage(transport, productId, imageId, { file, expectedVersion, expectedProductVersion }) {
  const form = new FormData()
  form.append('expectedVersion', expectedVersion)
  form.append('expectedProductVersion', expectedProductVersion)
  form.append('file', file, file.name)
  const { data } = await transport.sendJson('PUT', imagePath(productId, imageId) + '/file', form)
  return imageResult(data, productId, imageId)
}

// D-IM-05. changes: { requestPrompt?, reviewChecks?: {shape?, ...}, selectedRequestNo? }
export async function patchImage(transport, productId, imageId, expectedVersion, changes) {
  const { data } = await transport.sendJson('PATCH', imagePath(productId, imageId), { expectedVersion, ...changes })
  return imageResult(data, productId, imageId)
}

const imageAction = (suffix) => async (transport, productId, imageId, expectedVersion) => {
  const { data } = await transport.sendJson('POST', imagePath(productId, imageId) + '/' + suffix, { expectedVersion })
  return imageResult(data, productId, imageId)
}
export const requestCutout = imageAction('cutout-request') // D-IM-06
export const requestCompositions = imageAction('composition-requests') // D-IM-07
export const approveReview = imageAction('review-approval') // D-IM-08

// D-IM-03. 바이너리 응답(envelope 없음). imageUrl은 서버가 준 경로만 쓴다.
export function fetchImageFile(transport, imageUrl) {
  if (!/^\/api\/products\/[1-9][0-9]{0,18}\/images\/[1-9][0-9]{0,18}\/file$/.test(imageUrl)) throw new Error('올바르지 않은 사진 주소예요.')
  return transport.getBinary(imageUrl)
}
