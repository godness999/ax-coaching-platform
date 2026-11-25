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
async function requestJson(method, path, body) {
  let response
  let text
  try {
    response = await fetch(path, {
      method,
      headers: body === undefined ? { Accept: 'application/json' } : { Accept: 'application/json', 'Content-Type': 'application/json' },
      body: body === undefined ? undefined : JSON.stringify(body),
      cache: 'no-store',
    })
    text = await response.text()
  } catch {
    throw new ApiError('network', '서버에 연결할 수 없어요. 연결 상태를 확인해 주세요.')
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
  if (status === 200 && data !== undefined && error === undefined) return { data, meta }
  if (!response.ok && data === undefined && typeof error?.code === 'string' && typeof error.message === 'string' &&
      Array.isArray(error.fieldErrors) && error.fieldErrors.every(field =>
        typeof field?.field === 'string' && typeof field.code === 'string' && typeof field.message === 'string') &&
      error.details && typeof error.details === 'object' && !Array.isArray(error.details)) {
    throw new ApiError('http', error.message, { status, error, meta })
  }
  throw invalidResponse(status)
}

export function getJson(path) {
  return requestJson('GET', path)
}

export function sendJson(method, path, body) {
  return requestJson(method, path, body)
}

// 실패가 확정된 오류(서버가 처리하지 않았다고 답한 4xx)와 반영 여부를 모르는 오류를 나눈다.
export function outcomeUnknown(error) {
  return !(error instanceof ApiError) || error.kind !== 'http' || error.status >= 500
}

export const isConflict = (error) => error?.kind === 'http' && error.status === 409
export const isValidation = (error) => error?.kind === 'http' && error.status === 422
