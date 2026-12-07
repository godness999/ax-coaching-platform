// DEPLOY-1: photo round trip on the volume, per-client signup limit through X-Real-IP, phase argument.
// Usage: DEPTH_BASE_URL=http://127.0.0.1:18080 DEPTH_BASIC_USER=demo DEPTH_BASIC_PASSWORD=... node <this file>
// (DEPLOY-2: DEPTH_BASE_URL=https://<frontend domain>). Values come from the environment only; nothing is stored.
import { readFileSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { randomUUID } from 'node:crypto'
import { deflateSync } from 'node:zlib'
const base = process.env.DEPTH_BASE_URL ?? 'http://127.0.0.1:18080'
const basic = 'Basic ' + Buffer.from(`${process.env.DEPTH_BASIC_USER}:${process.env.DEPTH_BASIC_PASSWORD}`).toString('base64')
const phase = process.argv[2]
let pass = 0, fail = 0
const check = (name, ok, extra = '') => { ok ? pass++ : fail++; console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${extra ? ' :: ' + extra : ''}`) }
async function req(path, { method = 'GET', headers = {}, body, cookie } = {}) {
  const r = await fetch(base + path, { method, headers: { Authorization: basic, ...(cookie ? { Cookie: cookie } : {}), ...headers }, body })
  const buf = Buffer.from(await r.arrayBuffer())
  let json; try { json = JSON.parse(buf.toString('utf8')) } catch { /* binary */ }
  return { status: r.status, headers: r.headers, buf, json }
}
const jsession = r => (r.headers.getSetCookie().find(c => c.startsWith('JSESSIONID=')) ?? '').split(';')[0]
const JSON_H = { 'Content-Type': 'application/json' }

function png(w, h) {
  const crcTable = Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0 })
  const crc = b => { let c = 0xffffffff; for (const x of b) c = crcTable[(c ^ x) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0 }
  const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]) }
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 2
  const raw = Buffer.alloc((w * 3 + 1) * h); for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) { const o = y * (w * 3 + 1) + 1 + x * 3; raw[o] = x; raw[o + 1] = y; raw[o + 2] = 128 }
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', ihdr), chunk('IDAT', deflateSync(raw)), chunk('IEND', Buffer.alloc(0))])
}

async function session(loginId, password, signup) {
  let r = await req('/api/auth/csrf'); const cookie = jsession(r); const token = r.json.data.token
  if (signup) {
    r = await req('/api/auth/signup', { method: 'POST', cookie, headers: { ...JSON_H, 'X-CSRF-TOKEN': token }, body: JSON.stringify({ loginId, password, passwordConfirmation: password }) })
    if (r.status !== 201) throw new Error('signup ' + r.status)
  }
  r = await req('/api/auth/login', { method: 'POST', cookie, headers: { ...JSON_H, 'X-CSRF-TOKEN': token }, body: JSON.stringify({ loginId, password }) })
  const c = jsession(r); const context = r.json.data.sessionContext
  const t = (await req('/api/auth/csrf', { cookie: c })).json.data.token
  return { cookie: c, h: { 'X-Session-Context': context, 'X-CSRF-TOKEN': t } }
}

// Phase state (test account, IDs) stays outside the repository.
const statePath = join(tmpdir(), 'depth-deploy1-photo-state.json')
if (phase === 'upload') {
  const loginId = `photo${Date.now().toString(36)}`; const password = 'deploy-photo-password-1'
  const s = await session(loginId, password, true)
  let r = await req('/api/products', { method: 'POST', cookie: s.cookie, headers: { ...JSON_H, ...s.h, 'Idempotency-Key': randomUUID() }, body: JSON.stringify({ name: '배포 확인 상품' }) })
  check('create product via proxy -> 201 + relative Location', r.status === 201 && r.headers.get('location')?.startsWith('/api/products/'), `${r.status} ${r.headers.get('location')}`)
  const product = r.json?.data?.product ?? r.json?.data
  const productId = product?.productId; const version = product?.version
  const image = png(64, 48)
  const form = new FormData()
  form.append('file', new Blob([image], { type: 'image/png' }), 'deploy-check.png')
  form.append('expectedProductVersion', String(version))
  r = await req(`/api/products/${productId}/images`, { method: 'POST', cookie: s.cookie, headers: { ...s.h, 'Idempotency-Key': randomUUID() }, body: form })
  const imageId = r.json?.data?.image?.productImageId
  check('photo upload via proxy -> 201', r.status === 201 && !!imageId, `${r.status} ${r.buf.toString('utf8').slice(0, 160)}`)
  r = await req(`/api/products/${productId}/images/${imageId}/file`, { cookie: s.cookie, headers: s.h })
  check('photo download via proxy = same bytes', r.status === 200 && r.buf.equals(image) && r.headers.get('content-type') === 'image/png', `${r.status} ${r.headers.get('content-type')}`)
  writeFileSync(statePath, JSON.stringify({ loginId, password, productId, imageId, sha: image.toString('base64') }))
} else if (phase === 'after-redeploy') {
  const st = JSON.parse(readFileSync(statePath, 'utf8'))
  const s = await session(st.loginId, st.password, false)
  const r = await req(`/api/products/${st.productId}/images/${st.imageId}/file`, { cookie: s.cookie, headers: s.h })
  check('photo still served after backend container replaced (volume + Nginx re-resolve)', r.status === 200 && r.buf.equals(Buffer.from(st.sha, 'base64')), `${r.status}`)
} else if (phase === 'down') {
  const r = await req('/api/auth/csrf')
  check('backend down -> Nginx 503 SERVICE_UNAVAILABLE envelope (JSON)', r.status === 503 && r.json?.error?.code === 'SERVICE_UNAVAILABLE' && r.headers.get('content-type')?.startsWith('application/json'), `${r.status} ${r.buf.toString('utf8').slice(0, 80)}`)
} else if (phase === 'ratelimit') {
  const statuses = []
  for (let i = 0; i < 6; i++) {
    let r = await req('/api/auth/csrf', { headers: { 'X-Real-IP': '203.0.113.7' } }); const cookie = jsession(r); const token = r.json.data.token
    const id = `rl${Date.now().toString(36)}${i}`
    r = await req('/api/auth/signup', { method: 'POST', cookie, headers: { ...JSON_H, 'X-CSRF-TOKEN': token, 'X-Real-IP': '203.0.113.7', 'X-Forwarded-For': `198.51.100.${i}` }, body: JSON.stringify({ loginId: id, password: 'rate-limit-password-1', passwordConfirmation: 'rate-limit-password-1' }) })
    statuses.push(r.status)
  }
  check('client A: 5 signups then 429 (browser X-Forwarded-For ignored)', statuses.slice(0, 5).every(s => s === 201) && statuses[5] === 429, statuses.join(','))
  let r = await req('/api/auth/csrf', { headers: { 'X-Real-IP': '203.0.113.8' } }); const cookie = jsession(r); const token = r.json.data.token
  r = await req('/api/auth/signup', { method: 'POST', cookie, headers: { ...JSON_H, 'X-CSRF-TOKEN': token, 'X-Real-IP': '203.0.113.8' }, body: JSON.stringify({ loginId: `rlb${Date.now().toString(36)}`, password: 'rate-limit-password-1', passwordConfirmation: 'rate-limit-password-1' }) })
  check('client B (other X-Real-IP) not limited by A -> 201', r.status === 201, `${r.status}`)
}
console.log(`RESULT ${pass} PASS / ${fail} FAIL`)
process.exitCode = fail ? 1 : 0
