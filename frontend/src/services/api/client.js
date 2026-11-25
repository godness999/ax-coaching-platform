export class ApiError extends Error {
  constructor(kind, message, { status, error, meta } = {}) {
    super(message)
    this.kind = kind
    this.status = status
    this.error = error
    this.meta = meta
  }
}

export function invalidResponse(status) {
  return new ApiError('invalid', '서버 응답의 형식을 확인할 수 없어요.', { status })
}

// kind: 'network'(응답 없음) · 'invalid'(형식 불명) · 'http'(오류 envelope). 쓰기에서 network·invalid·5xx는
// 반영 여부를 알 수 없으므로 호출부가 재조회로 확인한다(API 3.6 '멱등 키가 없는 쓰기').
// 조회(GET)는 응답이 오지 않으면 이 시간 뒤 끊는다. 멈춘 조회 하나가 작업 폴링·재조회를 영원히 막지 않게 하기 위함이며,
// 끊긴 조회는 통신 오류(network)로 다뤄 호출부가 다시 조회한다. 쓰기는 끊지 않는다(반영 여부를 모르는 상태를 늘리지 않음).
export const readTimeoutMs = 15000

// options.accepted: 성공으로 받을 상태 코드(기본 200, 후보 생성 접수는 202). options.headers: 추가 요청 헤더(Idempotency-Key 등).
async function requestJson(method, path, body, { accepted = [200], headers = {} } = {}) {
  let response
  let text
  const controller = method === 'GET' ? new AbortController() : null
  const timer = controller && setTimeout(() => controller.abort(), readTimeoutMs)
  try {
    response = await fetch(path, {
      method,
      // multipart(FormData)는 Content-Type을 지정하지 않는다. 브라우저가 boundary를 붙여 설정한다.
      headers: { Accept: 'application/json', ...(body === undefined || body instanceof FormData ? {} : { 'Content-Type': 'application/json' }), ...headers },
      body: body === undefined || body instanceof FormData ? body : JSON.stringify(body),
      cache: 'no-store',
      signal: controller?.signal,
    })
    text = await response.text()
  } catch {
    throw new ApiError('network', controller?.signal.aborted
      ? '서버 응답이 오지 않아 조회를 멈췄어요. 연결 상태를 확인해 주세요.'
      : '서버에 연결할 수 없어요. 연결 상태를 확인해 주세요.')
  } finally {
    clearTimeout(timer)
  }
  const { status } = response
  if (response.headers.get('content-type')?.split(';')[0].trim().toLowerCase() !== 'application/json') throw invalidResponse(status)
  let envelope
  try {
    envelope = JSON.parse(text)
  } catch {
    throw invalidResponse(status)
  }
  const { data, error, meta } = envelope ?? {}
  if (typeof meta?.requestId !== 'string' || !meta.requestId || typeof meta.replayed !== 'boolean') throw invalidResponse(status)
  if (accepted.includes(status) && data !== undefined && error === undefined) return { data, meta, status }
  if (!response.ok && data === undefined && typeof error?.code === 'string' && typeof error.message === 'string' &&
      Array.isArray(error.fieldErrors) && error.fieldErrors.every(field =>
        typeof field?.field === 'string' && typeof field.code === 'string' && typeof field.message === 'string') &&
      error.details && typeof error.details === 'object' && !Array.isArray(error.details)) {
    const apiError = new ApiError('http', error.message, { status, error, meta })
    // 429 AI_RATE_LIMITED: 다시 요청할 수 있을 때까지 기다릴 초(Retry-After, 정수 초만 받는다).
    const retryAfter = response.headers.get('retry-after')
    if (status === 429 && /^[1-9][0-9]{0,8}$/.test(retryAfter ?? '')) apiError.retryAfter = Number(retryAfter)
    throw apiError
  }
  throw invalidResponse(status)
}

// 이미지 파일(D-IM-03)처럼 envelope가 없는 바이너리 응답. 성공은 image/* 본문이며, 실패는 JSON 오류 envelope이다.
// cache: 'no-cache'는 저장된 사본이 있어도 서버에 ETag로 다시 확인한다(교체한 사진이 같은 URL의 옛 사본으로 보이지 않게 함).
export async function getBinary(path) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), readTimeoutMs * 2)
  try {
    let response
    let blob
    try {
      response = await fetch(path, { method: 'GET', headers: { Accept: 'image/*,application/json' }, cache: 'no-cache', signal: controller.signal })
      blob = await response.blob()
    } catch {
      throw new ApiError('network', '서버에 연결할 수 없어요. 연결 상태를 확인해 주세요.')
    }
    const type = response.headers.get('content-type')?.split(';')[0].trim().toLowerCase() ?? ''
    if (response.ok && type.startsWith('image/') && blob.size > 0) return { blob, type }
    if (!response.ok && type === 'application/json') {
      let envelope
      try { envelope = JSON.parse(await blob.text()) } catch { throw invalidResponse(response.status) }
      const error = envelope?.error
      if (typeof error?.code === 'string' && typeof error.message === 'string') throw new ApiError('http', error.message, { status: response.status, error, meta: envelope.meta })
    }
    throw invalidResponse(response.status)
  } finally {
    clearTimeout(timer)
  }
}

export function getJson(path) {
  return requestJson('GET', path)
}

export function sendJson(method, path, body, options) {
  return requestJson(method, path, body, options)
}

// 실패가 확정된 오류(서버가 처리하지 않았다고 답한 4xx)와 반영 여부를 모르는 오류를 나눈다.
export function outcomeUnknown(error) {
  return !(error instanceof ApiError) || error.kind !== 'http' || error.status >= 500
}

export const isConflict = (error) => error?.kind === 'http' && error.status === 409
export const isValidation = (error) => error?.kind === 'http' && error.status === 422
