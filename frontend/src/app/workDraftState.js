import { createContext, useContext, useSyncExternalStore } from 'react'
import { isConflict, outcomeUnknown } from '../services/api/client'
import { createServerQueue } from './serverQueue'
import { useServerRead } from './serverRead'

export const WorkDraftContext = createContext(null)

export function createWorkDraftStore(session) {
  const { createWork, getWork, patchWork } = session.api
  const queues = new Map()
  const listeners = new Set()
  let generation = 0
  let channel
  function refresh() {
    generation++
    listeners.forEach(notify => notify())
  }
  function announce() {
    refresh()
    try { channel?.postMessage('changed') } catch { /* 저장은 서버에서 완료됐다. */ }
  }
  async function save(base, fields) {
    if (!Object.keys(fields).length) {
      const work = await getWork(base.id)
      return work.version === base.version ? { work } : { error: 'conflict' }
    }
    try {
      const work = await patchWork(base.id, base.version, fields)
      announce()
      return { work }
    } catch (err) {
      if (isConflict(err)) { refresh(); return { error: 'conflict' } }
      if (!outcomeUnknown(err)) throw err
      const work = await getWork(base.id)
      // 같은 상품 재선택은 유효성 검사 요청이다. 값이 같다는 사실만으로
      // 유실된 no-op의 성공을 증명할 수 없으므로 명시적인 재시도를 받는다.
      const changed = Object.entries(fields).some(([k, v]) => (v ?? '') !== (base[k] ?? ''))
      if (changed && work.version !== base.version &&
          Object.entries(fields).every(([k, v]) => (v ?? '') === (work[k] ?? '')) &&
          (!fields.productId || work.productAvailable)) {
        announce()
        return { work }
      }
      refresh()
      return { error: work.version !== base.version ? 'conflict' : '저장 반영을 확인하지 못했어요. 다시 저장해 주세요.' }
    }
  }
  return {
    session,
    subscribe(notify) { listeners.add(notify); return () => listeners.delete(notify) },
    getSnapshot: () => generation,
    connect() {
      channel = typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel('ax-coaching-server-work:' + session.accountId)
      if (channel) channel.onmessage = refresh
      window.addEventListener('focus', refresh)
      return () => { channel?.close(); channel = null; window.removeEventListener('focus', refresh) }
    },
    async create(body, key) {
      const work = await createWork(body, key)
      announce()
      return work
    },
    save(base, fields) {
      if (!queues.has(base.id)) queues.set(base.id, createServerQueue())
      return queues.get(base.id)(() => save(base, fields)).catch(err => ({
        error: err.kind === 'http' && err.status === 404 ? 'missing' : err.error?.fieldErrors?.map(f => f.message).join(' ') || err.message,
      }))
    },
  }
}

export function useWorkStore() {
  return useContext(WorkDraftContext)
}

export function useWorkQuery(id) {
  const store = useWorkStore()
  const generation = useSyncExternalStore(store.subscribe, store.getSnapshot)
  const { listWorks, getWork } = store.session.api
  return useServerRead(id === undefined ? listWorks : getWork, id, generation)
}
