import { useCallback, useEffect, useState } from 'react'
import { useSession } from './authState.js'

// 서버 사진(D-IM-03)을 바이너리로 받아 object URL로 보여준다. 이 브라우저의 사진 저장소(IndexedDB)와 섞지 않고, 서버 사진을 그쪽에 복사하지 않는다.
// 파일을 바꾼 사진은 같은 URL이므로 fileReplacedAt이 바뀌면 다시 받고(저장된 사본이 있어도 서버에 다시 확인), 이전 object URL은 해제한다.
// { url, status: 'loading' | 'ready' | 'error', message, retry }. 조회에 실패해도 다른 저장소의 사진으로 바꿔 보여주지 않는다.
export function useServerPhoto(image) {
  const { fetchImageFile } = useSession().api
  const source = image ? image.imageUrl : null
  const replaced = image?.fileReplacedAt ?? ''
  const [attempt, setAttempt] = useState(0)
  const [state, setState] = useState({ key: null, url: null, status: 'loading', message: '' })
  const key = source === null ? null : [source, replaced, attempt].join('|')
  useEffect(() => {
    if (source === null) return undefined
    let alive = true
    let url = null
    // StrictMode에서 즉시 정리될 효과는 사진을 요청하기 전에 건너뛴다.
    Promise.resolve().then(async () => {
      if (!alive) return
      const { blob } = await fetchImageFile(source)
      if (!alive) return
      url = URL.createObjectURL(blob)
      setState({ key, url, status: 'ready', message: '' })
    }).catch((error) => {
      if (alive) setState({ key, url: null, status: 'error', message: error.message })
    })
    return () => {
      alive = false
      if (url) URL.revokeObjectURL(url)
    }
  }, [key, source, fetchImageFile])
  const retry = useCallback(() => setAttempt((count) => count + 1), [])
  if (source === null) return { url: null, status: 'none', message: '', retry }
  return state.key === key ? { ...state, retry } : { url: null, status: 'loading', message: '', retry }
}
