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

export async function getJson(path) {
  let response
  let body
  try {
    response = await fetch(path, { headers: { Accept: 'application/json' }, cache: 'no-store' })
    body = await response.text()
  } catch {
    throw new ApiError('network', '서버에 연결할 수 없어요. 연결 상태를 확인해 주세요.')
  }
  const { status } = response
  if (response.headers.get('content-type')?.split(';')[0].trim().toLowerCase() !== 'application/json') throw invalidResponse(status)
  let envelope
  try {
    envelope = JSON.parse(body)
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
