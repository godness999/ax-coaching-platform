import { useEffect, useState } from 'react'
import { photoLimits } from './questionContent'

// 사진 원본 Blob은 localStorage가 아닌 IndexedDB에 따로 보관한다(이 브라우저 시연용).
const dbName = 'ax-coaching-platform-depth'
const storeName = 'photo-assets'
let opening = null

function openDb() {
  if (!opening) {
    opening = new Promise((resolve, reject) => {
      if (!window.indexedDB) { reject(new Error('unavailable')); return }
      const request = window.indexedDB.open(dbName, 1)
      request.onupgradeneeded = () => request.result.createObjectStore(storeName)
      request.onsuccess = () => resolve(request.result)
      request.onerror = () => reject(request.error)
      request.onblocked = () => reject(new Error('blocked'))
    }).catch((error) => { opening = null; throw error })
  }
  return opening
}

function run(mode, action) {
  return openDb().then((db) => new Promise((resolve, reject) => {
    const transaction = db.transaction(storeName, mode)
    const request = action(transaction.objectStore(storeName))
    transaction.oncomplete = () => resolve(request.result)
    transaction.onerror = () => reject(transaction.error)
    transaction.onabort = () => reject(transaction.error || new Error('aborted'))
  }))
}

export function savePhotoAsset(id, blob) {
  return run('readwrite', (store) => store.put(blob, id))
}

export function loadPhotoAsset(id) {
  return run('readonly', (store) => store.get(id)).then((value) => value instanceof Blob ? value : null)
}

export function newId(prefix) {
  return prefix + '-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 8)
}

// { url, status: 'loading' | 'ready' | 'missing' | 'error' }
export function usePhotoUrl(assetId) {
  const [state, setState] = useState({ assetId: null, url: null, status: 'loading' })
  useEffect(() => {
    if (!assetId) return undefined
    let url = null
    let alive = true
    loadPhotoAsset(assetId).then((blob) => {
      if (!alive) return
      if (!blob) { setState({ assetId, url: null, status: 'missing' }); return }
      url = URL.createObjectURL(blob)
      setState({ assetId, url, status: 'ready' })
    }, () => { if (alive) setState({ assetId, url: null, status: 'error' }) })
    return () => {
      alive = false
      if (url) URL.revokeObjectURL(url)
    }
  }, [assetId])
  if (!assetId) return { url: null, status: 'missing' }
  return state.assetId === assetId ? state : { url: null, status: 'loading' }
}

// 한 번에 최대 5장. 형식·크기를 확인하고 IndexedDB에 저장이 끝난 사진만 목록에 더한다.
export async function storePhotoFiles(fileList) {
  const files = [...fileList]
  if (files.length > photoLimits.perSelection) return { saved: [], problems: [`한 번에 ${photoLimits.perSelection}장까지 고를 수 있어요. ${files.length}장을 고르셨어요. ${photoLimits.perSelection}장 이하로 다시 골라주세요.`] }
  const saved = []
  const problems = []
  for (const file of files) {
    if (!photoLimits.types.includes(file.type)) { problems.push(`${file.name}: JPG·PNG·WebP만 올릴 수 있어요.`); continue }
    if (file.size > photoLimits.maxBytes) { problems.push(`${file.name}: 5MB보다 커요.`); continue }
    const assetId = newId('asset')
    try {
      await savePhotoAsset(assetId, file)
      saved.push({ assetId, filename: file.name, type: file.type, size: file.size })
    } catch {
      problems.push(`${file.name}: 이 브라우저에 사진을 보관하지 못했어요(저장 공간 부족 또는 사용 불가).`)
    }
  }
  return { saved, problems }
}
