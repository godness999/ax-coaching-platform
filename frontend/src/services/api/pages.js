import { getJson } from './client'
import { requireField, validLong } from './onboarding'

// 양쪽 목록의 정렬 순서를 유지한다. 페이지 사이에 새 행이 끼어들어 목록이
// 달라졌으면 일부만 담은 목록을 정상 결과로 반환하지 않는다.
export async function readPages(path, toView) {
  const rows = []
  const ids = new Set()
  let total
  for (let page = 0; ; page++) {
    const { data } = await getJson(path + (path.includes('?') ? '&' : '?') + 'page=' + page + '&size=100')
    requireField(data?.page === page && data.size === 100 && validLong(data.totalElements) &&
      Number.isSafeInteger(data.totalPages) && data.totalPages >= 0 && Array.isArray(data.items) &&
      BigInt(data.totalPages) === (BigInt(data.totalElements) + 99n) / 100n &&
      data.hasNext === (page + 1 < data.totalPages) && data.items.length <= 100)
    if (total !== undefined && total !== data.totalElements) throw new Error('목록이 바뀌었어요. 다시 불러와 주세요.')
    total = data.totalElements
    for (const item of data.items) {
      const row = toView(item)
      requireField(!ids.has(row.id))
      ids.add(row.id)
      rows.push(row)
    }
    if (!data.hasNext) {
      requireField(BigInt(rows.length) === BigInt(total))
      return rows
    }
    requireField(data.items.length === 100)
  }
}
