import { workTypes } from '../../app/workDraftModel'
import { getJson, sendJson } from './client'
import { id, requireField, validLong } from './onboarding'
import { readPages } from './pages'

const path = '/api/work-projects'
function view(dto, expectedId) {
  const type = workTypes.find(t => t.code === dto?.workType)
  requireField(type && id(dto.workProjectId) && (!expectedId || dto.workProjectId === expectedId) &&
    validLong(dto.version) && dto.status === 'DRAFT' && Number.isInteger(dto.step) && dto.step >= 0 && dto.step <= 3 &&
    [dto.title, dto.context, dto.concept].every(v => v === null || typeof v === 'string') &&
    (dto.productId === null || id(dto.productId)) && typeof dto.productAvailable === 'boolean' &&
    [dto.createdAt, dto.updatedAt].every(v => typeof v === 'string' && Number.isFinite(Date.parse(v))))
  return { ...dto, id: dto.workProjectId, type: type.value, status: 'draft',
    title: dto.title ?? '', context: dto.context ?? '', concept: dto.concept ?? '' }
}
export const listWorks = () => readPages(path, view)
export async function getWork(projectId) {
  requireField(id(projectId))
  return view((await getJson(path + '/' + projectId)).data, projectId)
}
export async function createWork({ workType, productId, title }, key) {
  const { data } = await sendJson('POST', path, { workType, productId, title }, { accepted: [200, 201], headers: { 'Idempotency-Key': key } })
  return view(data)
}
export async function patchWork(projectId, expectedVersion, fields) {
  requireField(id(projectId))
  const { data } = await sendJson('PATCH', path + '/' + projectId, { expectedVersion, ...fields })
  return view(data, projectId)
}
