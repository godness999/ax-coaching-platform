import { ApiError, outcomeUnknown } from '../services/api/client'
import { checkNames } from '../services/api/onboarding'
import { textError } from './onboardingWrites'
import { photoChecks, photoLimits } from './questionContent'
import { createServerDraft, draftStoragePrefix } from './serverDraft'

// 화면 입력 → 서버 필드(API 7.2 ProductCreate·ProductPatch). 길이는 UTF-16 코드 단위이며 공백만 있는 값은 null로 저장된다.
export const productFields = {
  name: { label: '상품 이름', max: 200 },
  material: { label: '소재', max: 500 },
  price: { label: '판매 가격', kind: 'money' },
  sizeDescription: { label: '규격·크기', max: 500 },
  productionMethod: { label: '제작 방식', max: 5000 },
  description: { label: '상품 설명', max: 5000 },
}

export const imageFields = {
  requestPrompt: { label: '바꾸고 싶은 분위기', max: 1000 },
  ...Object.fromEntries(checkNames.map((name, i) => [name, { label: photoChecks[i], kind: 'boolean' }])),
}

const blank = (value) => typeof value !== 'string' || value.trim() === ''
export const moneyPattern = /^(0|[1-9][0-9]{0,11})$/

// 금액은 정규 10진 문자열(선행 0 없음, 0~999999999999)이다. 비우면 null(미입력).
function normalize(field, raw) {
  const kind = productFields[field]?.kind ?? imageFields[field]?.kind
  if (kind === 'boolean') return raw === true
  if (kind === 'money') {
    const text = typeof raw === 'string' ? raw.trim() : ''
    return text === '' ? null : /^[0-9]+$/.test(text) ? text.replace(/^0+(?=[0-9])/, '') : text
  }
  return blank(raw) ? null : raw
}

function validateProduct(field, value) {
  if (productFields[field].kind === 'money') return value === null || moneyPattern.test(value) ? null : '0원 이상 999,999,999,999원 이하의 숫자로 입력해 주세요.'
  return textError(field, value, productFields[field].max)
}

const pickValues = (dto, fields, get = (source, field) => source[field]) => Object.fromEntries(Object.keys(fields).map((field) => [field, get(dto, field) ?? null]))

export function createProductDraft(store, product) {
  const { patchProduct } = store.session.api
  const { productId } = product
  return createServerDraft({
    session: store.session,
    resource: 'product:' + productId,
    fields: productFields,
    dto: product,
    read: (dto) => ({ version: dto.version, values: pickValues(dto, productFields) }),
    normalize,
    validate: validateProduct,
    send: (expectedVersion, changes) => patchProduct(productId, expectedVersion, changes),
    fetchLatest: async () => (await store.refresh()).products.find((row) => row.productId === productId),
    onServer: (dto) => store.applyProduct(dto),
    // 사진 업로드·교체도 같은 상품 version을 쓴다. 필드 값이 그대로인 version 변화는 충돌로 보지 않는다.
    queue: store.productQueue(productId),
    rebaseUnchanged: true,
  })
}

export function createImageDraft(store, productId, image) {
  const { patchImage } = store.session.api
  const { productImageId } = image
  const readImage = (dto) => ({ version: dto.version, values: { requestPrompt: dto.requestPrompt ?? null, ...Object.fromEntries(checkNames.map((name) => [name, dto.reviewChecks[name]])) } })
  return createServerDraft({
    session: store.session,
    resource: 'product-image:' + productImageId,
    fields: imageFields,
    dto: image,
    read: readImage,
    normalize,
    validate: (field, value) => imageFields[field].kind === 'boolean' ? null : textError(field, value, imageFields[field].max),
    send: async (expectedVersion, changes) => {
      const body = {}
      const reviewChecks = {}
      for (const [field, value] of Object.entries(changes)) {
        if (field === 'requestPrompt') body.requestPrompt = value
        else reviewChecks[field] = value
      }
      if (Object.keys(reviewChecks).length) body.reviewChecks = reviewChecks
      const result = await patchImage(productId, productImageId, expectedVersion, body)
      store.applyImageResult(result)
      return result.image
    },
    fetchLatest: async () => (await store.refresh()).products.find((row) => row.productId === productId)?.images.find((row) => row.productImageId === productImageId),
    onServer: (dto) => store.applyImage(dto),
    queue: store.productQueue(productId),
    rebaseUnchanged: true,
  })
}

// 사진 한 장에 대한 서버 요청(D-IM-04·06·07·08, 요청안 선택). 같은 상품의 저장 큐 안에서, 앞선 입력 저장 뒤 그 시점의 사진 version으로 보낸다.
// 응답을 받지 못하면 재조회한 서버 상태가 요청 결과(done)를 담고 있는지로 판단하고, 자동으로 다시 보내지 않는다.
export function runImageAction(store, draft, productId, imageId, call, done) {
  const before = store.image(productId, imageId)
  return draft.run(async (version) => {
    const result = await call(version)
    store.applyImageResult(result)
    return result.image
  }, (latest) => done(latest, before))
}

export const imageActions = {
  cutout: (store, draft, productId, imageId) => runImageAction(store, draft, productId, imageId,
    (version) => store.session.api.requestCutout(productId, imageId, version), (latest, before) => latest.cutoutRequestedAt !== null && latest.cutoutRequestedAt !== before.cutoutRequestedAt),
  compose: (store, draft, productId, imageId) => runImageAction(store, draft, productId, imageId,
    (version) => store.session.api.requestCompositions(productId, imageId, version), (latest, before) => latest.compositionRequests !== null && BigInt(latest.version) > BigInt(before.version)),
  select: (store, draft, productId, imageId, requestNo) => runImageAction(store, draft, productId, imageId,
    (version) => store.session.api.patchImage(productId, imageId, version, { selectedRequestNo: requestNo }), (latest) => latest.selectedRequestNo === requestNo),
  approve: (store, draft, productId, imageId) => runImageAction(store, draft, productId, imageId,
    (version) => store.session.api.approveReview(productId, imageId, version), (latest) => latest.reviewApprovedAt !== null),
  // 교체는 상품 version도 쓴다. 상품 입력을 먼저 저장한 뒤 큐 안에서 그 시점의 두 version으로 보낸다.
  replace: async (store, draft, productDraft, productId, imageId, file) => {
    if (!await productDraft.flush()) return { ok: false, reason: 'save' }
    return runImageAction(store, draft, productId, imageId,
      (version) => store.session.api.replaceImage(productId, imageId, { file, expectedVersion: version, expectedProductVersion: productDraft.getSnapshot().version }),
      (latest, before) => latest.fileReplacedAt !== before.fileReplacedAt)
  },
}

const newKey = () => globalThis.crypto.randomUUID()

// 상품 만들기(D-PD-02). 한 번의 사용자 행동에 한 키를 쓰고, 결과를 모르는 실패의 재확인은 같은 키·같은 본문을 보낸다.
// 진행 중이면 같은 요청을 돌려줘 연속 클릭·재마운트로 상품이 둘 생기지 않는다. 화면을 열기만 해서는 만들지 않는다.
export function createProductCreator(store) {
  const { createProduct } = store.session.api
  let state = { phase: 'idle', message: '' }
  let attempt = null
  let inflight = null
  const listeners = new Set()
  const set = (next) => { state = next; listeners.forEach((notify) => notify()) }

  async function run() {
    set({ phase: 'creating', message: '' })
    try {
      const { product } = await createProduct(attempt.body, attempt.key)
      attempt = null
      store.applyProduct(product)
      set({ phase: 'idle', message: '' })
      // 대표 상품·단계 준비 같은 서버 판정은 D-ON-01로 다시 읽는다. 실패해도 만들어진 상품은 그대로 둔다.
      try { await store.refresh() } catch { /* 이후 화면 이동·저장 때 다시 읽는다 */ }
      return product.productId
    } catch (error) {
      if (error instanceof ApiError && error.kind === 'http' && error.status === 409 && error.error?.code === 'IDEMPOTENCY_KEY_REUSED') {
        attempt = null
        set({ phase: 'failed', message: '같은 요청이 이미 다른 내용으로 처리됐어요. 다시 눌러 새로 만들어 주세요.' })
      } else if (outcomeUnknown(error)) {
        set({ phase: 'unknown', message: '서버가 상품을 만들었는지 확인하지 못했어요. 같은 요청으로 다시 확인하면 상품이 둘 생기지 않아요.' })
      } else {
        attempt = null
        set({ phase: 'failed', message: [error.message, ...(error.error?.fieldErrors ?? []).map((field) => field.message)].filter(Boolean).join(' ') })
      }
      return null
    } finally {
      inflight = null
    }
  }

  return {
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    // body: 사용자가 이 행동에서 고른 요청 본문. 결과를 모르는 요청이 남아 있으면 그 요청(같은 키·본문)을 다시 보낸다.
    create(body) {
      if (inflight) return inflight
      if (!attempt) attempt = { key: newKey(), body }
      inflight = run()
      return inflight
    },
    hasUnresolved: () => attempt !== null,
  }
}

// 상품 사진 여러 장의 순차 업로드(D-IM-02). 파일마다 키가 다르고, 성공 응답의 상품 version을 다음 요청이 쓴다.
// phase: queued · sending · saved · failed(서버가 처리하지 않았다고 답함) · unknown(받았는지 모름; 같은 키·같은 version으로 재확인)
// 파일 자체는 이 화면의 메모리에만 있다. 새로고침하면 아직 올리지 못한 파일은 다시 골라야 한다.
// 보내는 중·결과 불명인 요청은 파일 없이 기록(이름·크기·형식·수정 시각·멱등 키·요청 version)만 이 탭의 서버용 임시 보관에 남긴다.
// 새로고침 뒤에는 그 기록을 '결과 불명'으로 보여 서버 사진 목록부터 확인하게 하고, 자동으로 다시 보내지 않는다.
// 사용자가 같은 파일(이름·크기·형식·수정 시각이 같음)을 다시 고르면 그때의 키·version으로 보낸다. 서버는 키와 파일 SHA-256을 함께
// 비교하므로(API 3.6) 이미 저장됐으면 기존 사진을 돌려주고, 내용이 다른 파일이면 409로 거절해 중복이 생기지 않는다.
const uploadRecordKey = (productId) => draftStoragePrefix + 'product-uploads:' + productId
const recordFields = (entry) => ({ name: entry.name, size: entry.size, type: entry.type, lastModified: entry.lastModified, key: entry.key, expectedVersion: entry.expectedVersion })
const validRecord = (row) => row && typeof row.name === 'string' && Number.isInteger(row.size) && typeof row.type === 'string' && Number.isFinite(row.lastModified) &&
  typeof row.key === 'string' && /^[A-Za-z0-9_-]{16,64}$/.test(row.key) && (row.expectedVersion === null || /^(0|[1-9][0-9]*)$/.test(row.expectedVersion))

function readUploadRecord(storage, productId) {
  try {
    const raw = storage.getItem(uploadRecordKey(productId))
    if (raw === null) return []
    const record = JSON.parse(raw)
    return record?.v === 1 && Array.isArray(record.entries) ? record.entries.filter(validRecord) : []
  } catch {
    return []
  }
}

export function createPhotoUploader({ store, productId }) {
  const { storage, api: { uploadImage } } = store.session
  let next = 1
  const recoveredMessage = '새로고침 전에 올리던 사진이에요. 서버에 저장됐는지 확인하지 못했어요. 아래 서버 사진 목록에서 먼저 확인해 주세요. ' +
    '없다면 같은 파일을 다시 고르면 같은 요청으로 확인해 두 번 저장되지 않아요.'
  let entries = readUploadRecord(storage, productId).map((row) => ({ id: 'upload-' + next++, ...row, phase: 'unknown', recovered: true, retryable: false, message: recoveredMessage,
    replayed: false, imageId: null, code: null }))
  let snapshot = entries.map((entry) => ({ ...entry }))
  let chain = Promise.resolve()
  const files = new Map()
  const listeners = new Set()
  // 보관 기록은 결과가 정해지지 않은 요청만 담는다. 저장 실패는 화면 안내에 영향이 없으므로 조용히 넘긴다(파일·업무 자료는 담지 않음).
  function persist() {
    const rows = entries.filter((entry) => entry.recovered || entry.expectedVersion !== null &&
      (entry.phase === 'sending' || entry.phase === 'unknown' || entry.phase === 'queued' && entry.resumed)).map(recordFields)
    try {
      if (rows.length) storage.setItem(uploadRecordKey(productId), JSON.stringify({ v: 1, entries: rows }))
      else storage.removeItem(uploadRecordKey(productId))
    } catch { /* 이 탭의 임시 보관을 쓸 수 없으면 새로고침 뒤 복구 안내만 빠진다 */ }
  }
  const publish = () => { persist(); snapshot = entries.map((entry) => ({ ...entry })); listeners.forEach((notify) => notify()) }
  const patch = (id, change) => { entries = entries.map((entry) => entry.id === id ? { ...entry, ...change } : entry); publish() }
  const find = (id) => entries.find((entry) => entry.id === id)

  function localProblem(file) {
    if (!photoLimits.types.includes(file.type)) return 'JPG·PNG·WebP만 올릴 수 있어요.'
    if (file.size === 0) return '비어 있는 파일이에요.'
    if (file.size > photoLimits.maxBytes) return '5MB보다 커요.'
    return null
  }

  function failureText(error) {
    const fields = (error.error?.fieldErrors ?? []).map((field) => field.message)
    return [error.message, ...fields].filter(Boolean).join(' ')
  }

  async function send(id) {
    const entry = find(id)
    const draft = store.productDraft(productId)
    patch(id, { phase: 'sending', message: '' })
    let sentError = null
    const result = await draft.run(async (version) => {
      const expected = find(id).expectedVersion ?? version
      patch(id, { expectedVersion: expected })
      try {
        const response = await uploadImage(productId, { file: files.get(id), expectedProductVersion: expected }, entry.key)
        store.applyImageResult(response)
        patch(id, { replayed: response.replayed, imageId: response.image.productImageId })
        return store.product(productId)
      } catch (error) {
        sentError = error
        throw error
      }
    }, () => false)
    if (result.ok) {
      files.delete(id)
      patch(id, { phase: 'saved', message: find(id).replayed ? '이미 저장된 사진이에요.' : '' })
      return
    }
    const renew = { key: newKey(), expectedVersion: null }
    if (result.reason === 'save') patch(id, { phase: 'failed', retryable: true, message: '상품 정보를 먼저 저장하지 못해 사진을 올리지 않았어요. 상품 정보 저장 안내를 확인해 주세요.', ...renew })
    else if (result.reason === 'conflict' && sentError?.error?.code === 'IDEMPOTENCY_KEY_REUSED') patch(id, { phase: 'failed', retryable: true,
      message: '새로고침 전에 올리던 파일과 내용이 달라 같은 요청으로 확인할 수 없어요. 서버 사진 목록을 확인한 뒤, 필요하면 다시 올려 새 사진으로 저장해 주세요.', ...renew })
    else if (result.reason === 'conflict') patch(id, { phase: 'failed', retryable: true, message: '상품이 다른 곳에서 먼저 바뀌어 올리지 않았어요. 다시 올리면 최신 내용에 이어서 저장해요.', ...renew })
    else if (result.reason === 'rejected') {
      const code = sentError.error?.code
      patch(id, { phase: 'failed', retryable: !['FILE_TOO_LARGE', 'UNSUPPORTED_MEDIA_TYPE', 'INVALID_IMAGE', 'IMAGE_LIMIT_EXCEEDED'].includes(code), message: failureText(sentError), code, ...renew })
    } else patch(id, { phase: 'unknown', retryable: true, message: '서버가 사진을 받았는지 확인하지 못했어요. 같은 파일을 같은 요청으로 다시 확인할 수 있어요.' })
  }

  async function drain() {
    for (let entry = entries.find((row) => row.phase === 'queued'); entry; entry = entries.find((row) => row.phase === 'queued')) await send(entry.id)
  }
  const schedule = () => { chain = chain.then(drain) }

  return {
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => snapshot,
    // 선택한 파일을 순서대로 올린다. 한 번에 5장을 넘으면 아무것도 올리지 않고 안내만 돌려준다.
    add(fileList) {
      const list = [...fileList]
      if (list.length > photoLimits.perSelection) return { error: `한 번에 ${photoLimits.perSelection}장까지 고를 수 있어요. ${list.length}장을 고르셨어요. ${photoLimits.perSelection}장 이하로 다시 골라주세요.` }
      for (const file of list) {
        const id = 'upload-' + next++
        const problem = localProblem(file)
        if (!problem) files.set(id, file)
        // 새로고침 전 결과 불명 기록과 같은 파일이면 그 요청(키·version)을 이어서 확인한다. 기록은 이 항목으로 옮긴다.
        const same = problem ? null : entries.find((row) => row.recovered && row.name === file.name && row.size === file.size && row.type === file.type && row.lastModified === file.lastModified)
        if (same) entries = entries.filter((row) => row !== same)
        entries = [...entries, { id, name: file.name, size: file.size, type: file.type, lastModified: file.lastModified, phase: problem ? 'failed' : 'queued', retryable: false, message: problem ?? '',
          key: same ? same.key : newKey(), expectedVersion: same ? same.expectedVersion : null, resumed: !!same, replayed: false, imageId: null, code: null }]
      }
      publish()
      schedule()
      return { error: null }
    },
    retry(id) {
      const entry = find(id)
      if (!entry || !files.has(id) || !['failed', 'unknown'].includes(entry.phase) || !entry.retryable) return
      patch(id, { phase: 'queued', message: '' })
      schedule()
    },
    dismiss(id) {
      const entry = find(id)
      // 새로고침 전 기록(파일 없음)은 사용자가 서버 목록을 확인한 뒤 지울 수 있다. 메모리의 결과 불명 요청은 확인 전에 지우지 않는다.
      if (!entry || ['queued', 'sending'].includes(entry.phase) || entry.phase === 'unknown' && !entry.recovered) return
      files.delete(id)
      entries = entries.filter((row) => row.id !== id)
      publish()
    },
    hasUnresolved: () => entries.some((entry) => ['queued', 'sending', 'unknown'].includes(entry.phase) || entry.phase === 'failed' && files.has(entry.id)),
    busy: () => entries.some((entry) => ['queued', 'sending'].includes(entry.phase)),
  }
}
