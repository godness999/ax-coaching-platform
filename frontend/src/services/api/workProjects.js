import { workTypes } from '../../app/workDraftModel.js'
import { id, requireField, validLong } from './onboarding.js'
import { readPages } from './pages.js'

const path = '/api/work-projects'
export function view(dto, expectedId) {
  const type = workTypes.find(t => t.code === dto?.workType)
  requireField(type && id(dto.workProjectId) && (!expectedId || dto.workProjectId === expectedId) &&
    validLong(dto.version) && dto.status === 'DRAFT' && Number.isInteger(dto.step) && dto.step >= 0 && dto.step <= 3 &&
    [dto.title, dto.context, dto.concept].every(v => v === null || typeof v === 'string') &&
    (dto.productId === null || id(dto.productId)) && typeof dto.productAvailable === 'boolean' &&
    [dto.createdAt, dto.updatedAt].every(v => typeof v === 'string' && Number.isFinite(Date.parse(v))))
  return { ...dto, id: dto.workProjectId, type: type.value, status: 'draft',
    title: dto.title ?? '', context: dto.context ?? '', concept: dto.concept ?? '' }
}
export const listWorks = (transport) => readPages(transport, path, view)
export async function getWork(transport, projectId) {
  requireField(id(projectId))
  return view((await transport.getJson(path + '/' + projectId)).data, projectId)
}
export async function createWork(transport, { workType, productId, title }, key) {
  const { data } = await transport.sendJson('POST', path, { workType, productId, title }, { accepted: [200, 201], headers: { 'Idempotency-Key': key } })
  return view(data)
}
export async function patchWork(transport, projectId, expectedVersion, fields) {
  requireField(id(projectId))
  const { data } = await transport.sendJson('PATCH', path + '/' + projectId, { expectedVersion, ...fields })
  return view(data, projectId)
}
