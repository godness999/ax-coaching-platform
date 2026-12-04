import { isConflict, isValidation, outcomeUnknown } from '../services/api/client.js'

// 서버 자원 하나(작가 프로필, 이야기 답 하나)의 저장 대기 입력과 저장 큐.
// - 서버 성공 저장본(version·values)과 아직 저장하지 않은 입력(draft)을 나눈다.
// - 입력은 디바운스 뒤 저장하고, 같은 자원의 쓰기는 한 줄로 직렬화해 각 요청이 그 시점의 expectedVersion을 쓴다.
// - 응답이 오기 전에 새로 입력한 값은 지우지 않는다(보낸 값과 같은 입력만 정리).
// - 409는 최신 저장본을 다시 읽되 덮어쓰지 않고, 응답 유실은 재조회로 반영 여부를 확인한다.
// - 저장 대기 입력은 이 탭의 sessionStorage에 기준 version과 함께 임시 보관한다(브라우저 시연 저장 키와 분리).
export const draftStoragePrefix = 'ax-coaching-platform:server-draft:v1:'

const sameValue = (a, b) => Object.is(a ?? null, b ?? null)

function readRecord(storage, key) {
  let raw
  try {
    raw = storage.getItem(key)
  } catch {
    return { storage: 'failed' }
  }
  if (raw === null) return { storage: 'ok' }
  try {
    const record = JSON.parse(raw)
    const fieldsOk = (value) => value && typeof value === 'object' && !Array.isArray(value)
    if (record?.v !== 1 || typeof record.baseVersion !== 'string' || !fieldsOk(record.fields) ||
        (record.previous !== null && !(fieldsOk(record.previous) && fieldsOk(record.previous.fields)))) return { storage: 'unreadable' }
    return { storage: 'ok', record }
  } catch {
    return { storage: 'unreadable' }
  }
}

// queue: 같은 서버 자원(version)을 함께 쓰는 여러 입력이 한 줄로 보내도록 공유하는 큐(없으면 이 입력만의 큐).
// rebaseUnchanged: 재조회한 저장본에서 이 입력의 필드 값이 그대로면, 저장 대기 입력이 있어도 기준 version만 옮긴다
//   (후보 항목처럼 한 version을 여러 필드·요청이 나눠 쓰는 자원에서 자기 쓰기로 생긴 version 변화를 충돌로 보지 않기 위함).
export function createServerDraft({ session, resource, fields, dto: initialDto, read, normalize, validate, send, fetchLatest, onServer, delay = 800, queue, rebaseUnchanged = false }) {
  const { storage, signal } = session
  const key = draftStoragePrefix + resource
  const listeners = new Set()
  let timer = null
  signal.addEventListener('abort', () => clearTimeout(timer), { once: true })
  let chain = Promise.resolve()
  let retired = false
  let state

  const fieldNames = Object.keys(fields)
  const pick = (source) => Object.fromEntries(Object.entries(source ?? {}).filter(([field]) => fieldNames.includes(field)))
  // 보관 입력 중 지금 저장본과 다른 값만 남긴다.
  const differing = (draft, values) => Object.fromEntries(Object.entries(draft).filter(([field, raw]) => !sameValue(normalize(field, raw), values[field])))

  function set(patch) {
    state = { ...state, ...patch }
    listeners.forEach((notify) => notify())
  }

  function persist() {
    if (state.storage === 'unreadable' || retired) return
    const empty = !Object.keys(state.draft).length && !state.previous
    try {
      if (empty) storage.removeItem(key)
      else storage.setItem(key, JSON.stringify({ v: 1, resource, baseVersion: state.version, fields: state.draft, previous: state.previous }))
      if (state.storage !== 'ok') set({ storage: 'ok' })
    } catch {
      if (state.storage !== 'failed') set({ storage: 'failed' })
    }
  }

  // 시작 상태: 서버 저장본 + 이 탭의 임시 보관 입력. 같은 기준 version에서 시작한 입력만 다시 채우고,
  // 그 뒤 저장본이 바뀌었으면 '이전 입력'으로만 보여준다(자동으로 저장하거나 덮어쓰지 않음).
  function initial(dto) {
    const base = read(dto)
    const { storage: storageStatus, record } = readRecord(storage, key)
    let draft = {}
    let previous = null
    if (record) {
      const fieldsFromRecord = differing(pick(record.fields), base.values)
      if (record.baseVersion === base.version) draft = fieldsFromRecord
      else if (Object.keys(fieldsFromRecord).length) previous = { baseVersion: record.baseVersion, fields: fieldsFromRecord }
      if (!previous && record.previous) {
        const kept = differing(pick(record.previous.fields), base.values)
        if (Object.keys(kept).length) previous = { baseVersion: String(record.previous.baseVersion), fields: kept }
      }
    }
    return {
      version: base.version, values: base.values, draft, previous, storage: storageStatus,
      phase: Object.keys(draft).length ? 'dirty' : 'idle', restored: Object.keys(draft).length > 0,
      message: '', fieldErrors: {}, savedAt: null, latestUnavailable: false,
    }
  }

  function adopt(dto) {
    const base = read(dto)
    onServer(dto)
    set({ version: base.version, values: base.values, latestUnavailable: false })
  }

  function changes() {
    const result = {}
    const errors = {}
    for (const [field, raw] of Object.entries(state.draft)) {
      const value = normalize(field, raw)
      if (sameValue(value, state.values[field])) continue
      const message = validate(field, value)
      if (message) errors[field] = message
      else result[field] = value
    }
    return { result, errors }
  }

  function removeSent(sent) {
    const draft = { ...state.draft }
    for (const [field, raw] of Object.entries(sent)) if (Object.is(draft[field], raw)) delete draft[field]
    set({ draft: differing(draft, state.values) })
  }

  function settled() {
    persist()
    const pending = Object.keys(changes().result).length > 0
    set({ phase: pending ? 'dirty' : 'idle', message: '', fieldErrors: {}, savedAt: Date.now(), restored: false })
  }

  async function loadConflict(message) {
    let dto
    try {
      dto = await fetchLatest()
    } catch {
      set({ phase: 'conflict', latestUnavailable: true, message: message + ' 최신 저장본을 불러오지 못했어요. 연결을 확인한 뒤 다시 불러와 주세요.' })
      return false
    }
    adopt(dto)
    const remaining = differing(state.draft, state.values)
    set({ draft: remaining })
    persist()
    if (!Object.keys(remaining).length) {
      set({ phase: 'idle', message: '', fieldErrors: {} })
      return true
    }
    set({ phase: 'conflict', message })
    return false
  }

  async function failed(error, expected, sent, sentValues) {
    if (isConflict(error)) return loadConflict('다른 곳에서 먼저 저장했어요. 최신 저장본과 지금 입력을 비교해 주세요.')
    if (isValidation(error)) {
      const fieldErrors = Object.fromEntries(error.error.fieldErrors.map((item) => [item.field, item.message]))
      set({ phase: 'invalid', fieldErrors, message: error.message || '입력을 확인해 주세요.' })
      return false
    }
    if (!outcomeUnknown(error)) {
      set({ phase: 'failed', message: `저장하지 못했어요 (HTTP ${error.status}). ${error.message}` })
      return false
    }
    // 응답을 받지 못했거나 서버 오류: 반영되었는지 모르므로 다시 보내지 않고 최신 저장본을 읽어 확인한다.
    set({ phase: 'checking', message: '' })
    let dto
    try {
      dto = await fetchLatest()
    } catch {
      set({ phase: 'failed', message: '저장 결과를 확인하지 못했어요. 입력은 이 탭에 보관했어요. 연결을 확인한 뒤 다시 저장해 주세요.' })
      return false
    }
    const latest = read(dto)
    if (Object.entries(sentValues).every(([field, value]) => sameValue(latest.values[field], value))) {
      adopt(dto)
      removeSent(sent)
      settled()
      return true
    }
    if (latest.version === expected) {
      // 시간 제한으로 기다리기를 멈춘 요청은 서버가 늦게 반영할 수 있으므로 실패로 단정하지 않는다.
      // 다시 저장하면 같은 version으로 보내므로, 그 사이 늦게 반영됐다면 409로 드러나 최신 저장본과 비교된다(중복 반영 없음).
      set({ phase: 'failed', message: error.timedOut
        ? '서버 응답이 오지 않아 저장됐는지 아직 확인하지 못했어요. 지금 서버 저장본에는 반영되지 않았고, 입력은 그대로 두었어요.'
        : (error.kind === 'http' ? `저장하지 못했어요 (HTTP ${error.status}). ` : '저장하지 못했어요. ') + '입력은 그대로 두었어요.' })
      return false
    }
    adopt(dto)
    set({ phase: 'conflict', message: '저장 결과를 확인하는 사이 다른 곳에서 저장했어요. 최신 저장본과 지금 입력을 비교해 주세요.' })
    return false
  }

  async function sendOnce(values) {
    const sent = Object.fromEntries(Object.keys(values).map((field) => [field, state.draft[field]]))
    const expected = state.version
    set({ phase: 'saving', message: '', fieldErrors: {} })
    let dto
    try {
      dto = await send(expected, values)
    } catch (error) {
      return failed(error, expected, sent, values)
    }
    adopt(dto)
    removeSent(sent)
    settled()
    return true
  }

  async function drain() {
    // 저장 중 새 입력이 생기면 이어서 보낸다. 서버 정규화 차이로 끝없이 돌지 않도록 횟수를 제한한다.
    for (let round = 0; round < 8; round++) {
      if (state.phase === 'conflict') return false
      const { result, errors } = changes()
      if (Object.keys(errors).length) {
        set({ phase: 'invalid', fieldErrors: errors, message: '입력을 확인해 주세요.' })
        return false
      }
      if (!Object.keys(result).length) {
        set({ draft: differing(state.draft, state.values) })
        persist()
        set({ phase: 'idle', fieldErrors: {}, message: '' })
        return true
      }
      if (!await sendOnce(result)) return false
    }
    return Object.keys(changes().result).length === 0
  }

  function enqueue(task) {
    if (queue) return queue(task)
    const run = chain.then(task)
    chain = run.then(() => {}, () => {})
    return run
  }

  function schedule() {
    clearTimeout(timer)
    timer = setTimeout(() => { timer = null; draft.flush() }, delay)
  }

  const draft = {
    resource,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => state,
    value(field) {
      return Object.hasOwn(state.draft, field) ? state.draft[field] : state.values[field]
    },
    edit(patch) {
      if (retired) return
      const fieldErrors = { ...state.fieldErrors }
      Object.keys(patch).forEach((field) => delete fieldErrors[field])
      const conflict = state.phase === 'conflict'
      set({ draft: { ...state.draft, ...pick(patch) }, fieldErrors, restored: false,
        phase: conflict || state.phase === 'saving' || state.phase === 'checking' ? state.phase : 'dirty' })
      persist()
      if (!conflict) schedule()
    },
    // 다음 단계 이동·정리·질문 요청 전에 호출한다. 모든 입력이 저장되면 true.
    flush() {
      clearTimeout(timer)
      timer = null
      if (retired) return Promise.resolve(false)
      return enqueue(drain)
    },
    // 같은 자원을 바꾸는 다른 요청(정리·질문)도 저장 큐 안에서, 앞선 입력 저장 뒤 그 시점의 version으로 보낸다.
    // confirm(dto): 응답을 받지 못했을 때 재조회한 저장본에 요청 결과가 반영되었는지 판단한다.
    run(request, confirm) {
      clearTimeout(timer)
      timer = null
      return enqueue(async () => {
        if (!await drain()) return { ok: false, reason: 'save' }
        set({ phase: 'saving', message: '' })
        try {
          const dto = await request(state.version)
          adopt(dto)
          settled()
          return { ok: true, dto }
        } catch (error) {
          if (isConflict(error)) {
            await loadConflict('다른 곳에서 먼저 저장했어요. 최신 저장본을 확인해 주세요.')
            if (state.phase !== 'conflict') set({ phase: 'idle', message: '다른 곳에서 먼저 저장해 요청하지 않았어요. 최신 저장본을 확인한 뒤 다시 요청해 주세요.' })
            return { ok: false, reason: 'conflict', error }
          }
          if (!outcomeUnknown(error)) {
            set({ phase: 'idle', message: '' })
            return { ok: false, reason: 'rejected', error }
          }
          try {
            const dto = await fetchLatest()
            adopt(dto)
            if (confirm(dto)) { settled(); return { ok: true, dto } }
          } catch {
            set({ phase: 'idle', message: '' })
            return { ok: false, reason: 'unknown', error }
          }
          set({ phase: 'idle', message: '' })
          return { ok: false, reason: 'failed', error }
        }
      })
    },
    retry() {
      if (state.phase === 'conflict') return Promise.resolve(false)
      set({ phase: 'dirty' })
      return draft.flush()
    },
    reloadLatest() {
      return enqueue(() => loadConflict('다른 곳에서 먼저 저장했어요. 최신 저장본과 지금 입력을 비교해 주세요.'))
    },
    // 충돌 해결 1: 최신 저장본을 기준으로 지금 입력을 저장한다(사용자가 명시적으로 고른 경우만).
    keepMine() {
      if (state.phase !== 'conflict' || state.latestUnavailable) return Promise.resolve(false)
      set({ phase: 'dirty', message: '' })
      return draft.flush()
    },
    // 충돌 해결 2: 최신 저장본을 쓰고 지금 입력은 '이전 입력'으로 남긴다.
    takeLatest() {
      if (state.phase !== 'conflict' || state.latestUnavailable) return
      const fields = differing(state.draft, state.values)
      set({ draft: {}, previous: Object.keys(fields).length ? { baseVersion: state.version, fields } : state.previous, phase: 'idle', message: '', fieldErrors: {} })
      persist()
    },
    restorePrevious() {
      if (!state.previous || state.phase === 'conflict') return
      set({ draft: { ...state.previous.fields, ...state.draft }, previous: null, phase: 'dirty', restored: false })
      persist()
      schedule()
    },
    discardPrevious() {
      set({ previous: null })
      persist()
    },
    // 저장하지 않은 입력(복구한 입력 포함)을 버리고 서버 저장본으로 돌아간다.
    discardDraft() {
      if (state.phase === 'saving' || state.phase === 'checking') return
      clearTimeout(timer)
      timer = null
      set({ draft: {}, phase: 'idle', restored: false, message: '', fieldErrors: {} })
      persist()
    },
    // 읽을 수 없는 임시 보관 기록은 사용자가 지우기 전에는 덮어쓰지 않는다.
    discardUnreadable() {
      try {
        storage.removeItem(key)
        set({ storage: 'ok' })
        persist()
      } catch {
        set({ storage: 'failed' })
      }
    },
    // 다른 화면의 재조회로 새 저장본을 받았을 때: 입력·요청이 없을 때만 기준을 바꾼다.
    // 입력이 남아 있으면 기준을 옮기지 않아 다음 저장이 409로 충돌을 드러낸다(조용히 덮어쓰지 않음).
    serverChanged(dto) {
      const base = read(dto)
      if (retired || BigInt(base.version) < BigInt(state.version)) return
      if (Object.keys(state.draft).length || state.phase !== 'idle') {
        const unchanged = fieldNames.every((field) => sameValue(base.values[field], state.values[field]))
        // 충돌 화면도 그 뒤 이 필드와 무관한 version 변화만 있었다면 기준을 옮겨, '지금 입력으로 저장하기'가 다시 409로 막히지 않게 한다.
        if (!rebaseUnchanged || !unchanged || state.latestUnavailable || !['dirty', 'idle', 'invalid', 'conflict'].includes(state.phase)) return
        set({ version: base.version })
        if (Object.keys(state.draft).length) persist()
        return
      }
      set({ version: base.version, values: base.values })
    },
    // 서버의 자원이 다른 것으로 바뀌어(예: 후보 묶음 교체) 이 입력을 더 보낼 수 없을 때. 대기 중인 저장을 멈추고
    // 임시 보관 기록은 그대로 남긴다(지우지도 다시 쓰지도 않음).
    retire() {
      clearTimeout(timer)
      timer = null
      retired = true
    },
    isRetired: () => retired,
    hasUnsaved() {
      const { result, errors } = changes()
      return Object.keys(result).length > 0 || Object.keys(errors).length > 0 || ['saving', 'checking', 'conflict'].includes(state.phase)
    },
    fields,
  }
  state = initial(initialDto)
  return draft
}
