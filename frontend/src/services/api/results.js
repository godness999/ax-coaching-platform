import { getOnboarding, requireField, validResultVersion } from './onboarding.js'
import { readPages } from './pages.js'

const labels = { BRAND_DOCUMENT: '브랜드 문서', DESIGN_ASSET: '디자인 자산', STAGE_SUMMARY: '단계 정리' }
export function listResults(transport, source) {
  return readPages(transport, '/api/results' + (source ? '?resultSource=' + encodeURIComponent(source) : ''), dto => {
    requireField(validResultVersion(dto) && Object.hasOwn(labels, dto.documentType) && (!source || dto.resultSource === source))
    return { ...dto, id: dto.resultId, source: dto.resultSource, type: labels[dto.documentType], text: dto.body, at: dto.confirmedAt }
  })
}

// 문답을 연 뒤 다른 탭에서 새 버전을 확정했을 수 있다. 두 조회의 시점이
// 다르면 서버 머리 정보를 다시 읽고, 일치한 버전만 최신으로 표시한다.
export async function readResultHistory(transport, knownHeads) {
  const results = await listResults(transport)
  const newest = new Map()
  for (const row of results) {
    if (!newest.has(row.source) || row.version > newest.get(row.source).version) newest.set(row.source, row)
  }
  const matches = heads => [...newest.values()].every(row =>
    heads.some(h => h.resultSource === row.source && h.latestResultId === row.id && h.latestVersion === row.version))
  const heads = matches(knownHeads) ? knownHeads : (await getOnboarding(transport)).resultHeads
  if (!matches(heads)) throw new Error('결과물 버전이 바뀌었어요. 다시 불러와 주세요.')
  return { results, heads }
}
