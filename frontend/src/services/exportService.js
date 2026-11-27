// 확정본을 브라우저에서 파일로 변환한다. 새 문구를 생성하지 않으며, 다운로드 요청과 실제 저장 완료를 구분한다.

const escapeHtml = (value) => String(value).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c])
// 파일 이름: 금지 문자·제어 문자(줄바꿈 포함)를 '_'로 바꾸고, 끝의 점·공백을 지우며, 긴 제목(상품 소개글은 300자까지)은
// 앞 80자(코드 포인트 단위, 이모지를 가르지 않음)만 쓴다. 이름만 줄이며 파일 안의 제목·본문은 그대로다.
function safeName(value) {
  let out = ''
  let replaced = false
  for (const c of String(value)) {
    const bad = c.codePointAt(0) < 32 || c === '\u007f' || '\\/:*?"<>|'.includes(c)
    if (!bad) out += c
    else if (!replaced) out += '_'
    replaced = bad
  }
  return Array.from(out.trim()).slice(0, 80).join('').replace(/[. ]+$/, '') || 'DEPTH'
}

// 제목·본문의 여러 칸 공백·앞 공백을 화면과 인쇄(PDF)에서도 그대로 보이고(pre-wrap), 공백 없는 긴 문자열은 쪽 안에서 줄을 바꾼다.
export function documentHtml(result, options = {}) {
  const body = escapeHtml(result.text).replace(/\n/g, '<br>')
  return `<!doctype html><html lang="ko"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${escapeHtml(result.title)}</title>
<style>@page{size:${options.paper === 'A4' ? 'A4' : 'A5'};margin:16mm}body{font-family:SUITE,system-ui,sans-serif;color:#30302C;line-height:1.7;max-width:42rem;margin:2rem auto;padding:0 1rem}h1{font-size:1.5rem}h1,p{white-space:pre-wrap;overflow-wrap:anywhere}footer{margin-top:2rem;color:#5d5d57;font-size:.8rem}</style></head>
<body><h1>${escapeHtml(result.title)}</h1><p>${body}</p><footer>확정 v${result.version} · ${escapeHtml(result.type)} · 서버 확정본에서 내보냄</footer></body></html>`
}

export function downloadBlob(filename, blob) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.append(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), 30000)
}

function crc32(bytes) {
  let crc = -1
  for (const byte of bytes) {
    crc ^= byte
    for (let i = 0; i < 8; i++) crc = (crc >>> 1) ^ ((crc & 1) ? 0xedb88320 : 0)
  }
  return (crc ^ -1) >>> 0
}

// 압축 없이 묶는(STORE) 최소 ZIP 작성기
export function makeZip(files) {
  const encoder = new TextEncoder()
  const parts = []
  const central = []
  let offset = 0
  for (const [name, content] of files) {
    const nameBytes = encoder.encode(name)
    const data = typeof content === 'string' ? encoder.encode(content) : content
    const crc = crc32(data)
    const local = new DataView(new ArrayBuffer(30))
    local.setUint32(0, 0x04034b50, true); local.setUint16(4, 20, true); local.setUint16(6, 0x0800, true)
    local.setUint32(14, crc, true); local.setUint32(18, data.length, true); local.setUint32(22, data.length, true); local.setUint16(26, nameBytes.length, true)
    parts.push(new Uint8Array(local.buffer), nameBytes, data)
    const entry = new DataView(new ArrayBuffer(46))
    entry.setUint32(0, 0x02014b50, true); entry.setUint16(4, 20, true); entry.setUint16(6, 20, true); entry.setUint16(8, 0x0800, true)
    entry.setUint32(16, crc, true); entry.setUint32(20, data.length, true); entry.setUint32(24, data.length, true); entry.setUint16(28, nameBytes.length, true); entry.setUint32(42, offset, true)
    central.push(new Uint8Array(entry.buffer), nameBytes)
    offset += 30 + nameBytes.length + data.length
  }
  const size = central.reduce((sum, part) => sum + part.length, 0)
  const end = new DataView(new ArrayBuffer(22))
  end.setUint32(0, 0x06054b50, true); end.setUint16(8, files.length, true); end.setUint16(10, files.length, true); end.setUint32(12, size, true); end.setUint32(16, offset, true)
  return new Blob([...parts, ...central, new Uint8Array(end.buffer)], { type: 'application/zip' })
}

function wrap(text, width) {
  return text.split('\n').flatMap((line) => {
    if (!line) return ['']
    const characters = Array.from(line)
    const lines = []
    for (let i = 0; i < characters.length; i += width) lines.push(characters.slice(i, i + width).join(''))
    return lines
  })
}

function ratioSize(ratio) {
  const [a, b] = (ratio || '1:1').split(':').map(Number)
  return [1080, Math.round(1080 * b / a)]
}

// SVG·PNG 쪽마다 놓을 줄과 기준선: { title: [[글, y]], body: [[글, y]] }. 본문은 30자(28px), 제목은 22자(36px)씩 나눠 이미지 폭(1080) 안에 둔다.
// 제목이 한 줄이면 이전과 같다(쪽마다 위에 제목, 본문은 쪽마다 같은 줄 수). 제목이 여러 줄이면 첫 쪽에 제목 전체를 싣고 이어서 본문을 채운다
// (제목이 한 쪽을 넘으면 다음 쪽으로 이어지고, 둘째 쪽부터는 제목을 다시 싣지 않는다). 제목·본문을 줄이거나 빼지 않는다.
function imagePages(result, height) {
  const lines = wrap(result.text, 30)
  const titleLines = wrap(result.title, 22)
  if (titleLines.length <= 1) {
    const per = Math.max(1, Math.floor((height - 240) / 44))
    return Array.from({ length: Math.ceil(lines.length / per) }, (_, i) => ({
      title: [[result.title, 100]],
      body: lines.slice(i * per, (i + 1) * per).map((line, j) => [line, 180 + j * 44]),
    }))
  }
  const last = height - 104 // 마지막 줄 기준선(한 줄 제목 배치의 본문 마지막 줄과 같음, 아래 버전 표시와 겹치지 않음)
  const pages = []
  let sheet
  let y
  const open = () => { sheet = { title: [], body: [] }; pages.push(sheet); y = 100 }
  open()
  for (const line of titleLines) {
    if (y > last) open()
    sheet.title.push([line, y])
    y += 46
  }
  y += 80 - 46
  for (const line of lines) {
    if (y > last) open()
    sheet.body.push([line, y])
    y += 44
  }
  return pages
}

// XML 1.0에 쓸 수 없는 제어 문자(탭·줄바꿈 제외)는 SVG가 열리지 않게 하므로 빼고(화면·HTML에서도 보이지 않는 문자), 나머지는 이스케이프한다.
const svgText = (value) => escapeHtml(String(value).replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\uFFFE\uFFFF]/g, '')) // eslint-disable-line no-control-regex

function svgPage(result, w, h, sheet) {
  const text = ([value, y], size, weight = '') => `<text x="72" y="${y}" font-family="SUITE, sans-serif" font-size="${size}"${weight} fill="#30302C">${svgText(value)}</text>`
  return `<svg xmlns="http://www.w3.org/2000/svg" xml:space="preserve" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}"><rect width="100%" height="100%" fill="#F2F5F3"/>${sheet.title.map(line => text(line, 36, ' font-weight="600"')).join('')}${sheet.body.map(line => text(line, 28)).join('')}<text x="72" y="${h - 36}" font-family="SUITE, sans-serif" font-size="18" fill="#5d5d57">v${result.version}</text></svg>`
}

async function pngPages(result, ratio) {
  if (document.fonts?.ready) await document.fonts.ready.catch(() => {})
  const [w, h] = ratioSize(ratio)
  const sheets = imagePages(result, h)
  const pages = []
  for (const [page, sheet] of sheets.entries()) {
    const canvas = document.createElement('canvas')
    canvas.width = w
    canvas.height = h
    const c = canvas.getContext('2d')
    if (!c) throw new Error('PNG를 지원하지 않는 브라우저예요. SVG를 선택해 주세요.')
    c.fillStyle = '#F2F5F3'; c.fillRect(0, 0, w, h)
    c.fillStyle = '#30302C'; c.font = '600 36px SUITE, sans-serif'
    sheet.title.forEach(([line, y]) => c.fillText(line, 72, y))
    c.font = '400 28px SUITE, sans-serif'
    sheet.body.forEach(([line, y]) => c.fillText(line, 72, y))
    c.font = '400 18px SUITE, sans-serif'; c.fillText('v' + result.version + ' · ' + (page + 1), 72, h - 36)
    const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
    if (!blob) throw new Error('이미지 파일을 만들지 못했어요. 입력은 유지됩니다.')
    pages.push(new Uint8Array(await blob.arrayBuffer()))
  }
  return pages
}

// 반환: 사용자에게 보여줄 결과 문구. 실패는 Error로 던진다.
export async function exportResult(result, options) {
  const name = safeName(result.title) + '_v' + result.version
  const evidence = options.evidence ? [['evidence.txt', `결과물: ${result.title}\n유형: ${result.type}\n확정 버전: v${result.version}\n확정 시각: ${result.at}\n채널 규격: ${options.channel}\n이미지 비율: ${options.ratio}\n인쇄 용지: ${options.paper}\n서버에서 조회한 확정 결과 본문으로 만들었어요.`]] : []
  switch (options.format) {
    case 'TXT': downloadBlob(name + '.txt', new Blob([result.text], { type: 'text/plain;charset=utf-8' })); break
    case 'HTML': downloadBlob(name + '.html', new Blob([documentHtml(result, options)], { type: 'text/html;charset=utf-8' })); break
    case 'SVG': {
      const [width, height] = ratioSize(options.ratio)
      const pages = imagePages(result, height).map(sheet => svgPage(result, width, height, sheet))
      if (pages.length === 1) downloadBlob(name + '.svg', new Blob(pages, { type: 'image/svg+xml' }))
      else downloadBlob(name + '_SVG.zip', makeZip(pages.map((page, i) => [name + '_' + (i + 1) + '.svg', page])))
      break
    }
    case 'PNG': {
      const pages = await pngPages(result, options.ratio)
      if (pages.length === 1) downloadBlob(name + '.png', new Blob([pages[0]], { type: 'image/png' }))
      else downloadBlob(name + '_PNG.zip', makeZip(pages.map((page, i) => [name + '_' + (i + 1) + '.png', page])))
      return `PNG ${pages.length}쪽의 다운로드를 브라우저에 요청했어요. 저장 여부는 브라우저 다운로드 목록에서 확인해 주세요.`
    }
    case 'PDF': {
      const popup = window.open('', '_blank')
      if (!popup) throw new Error('새 창이 차단되어 인쇄 창을 열지 못했어요. 팝업 허용 후 다시 시도하거나 HTML로 내보내 주세요.')
      popup.document.write(documentHtml(result, options))
      popup.document.close()
      popup.focus()
      popup.print()
      return 'PDF 저장용 인쇄 창을 열었어요. 인쇄 설정에서 ‘PDF로 저장’을 골라주세요.'
    }
    case '복사':
      if (!navigator.clipboard?.writeText) throw new Error('이 브라우저에서는 복사를 사용할 수 없어요. TXT로 내보내 주세요.')
      // 권한 거부·문서 초점 없음 등으로 거절되면 성공으로 보이지 않는다(브라우저의 영문 오류 대신 대안을 안내).
      try {
        await navigator.clipboard.writeText(result.text)
      } catch {
        throw new Error('브라우저가 클립보드 복사를 허용하지 않아 복사하지 못했어요. TXT로 내보내거나 미리 보기에서 직접 복사해 주세요.')
      }
      return '확정 글을 클립보드에 복사했어요.'
    default:
      downloadBlob(name + '.zip', makeZip([
        [name + '.txt', result.text],
        ['version.json', JSON.stringify(result, null, 2)],
        ...evidence,
        ['export-spec.json', JSON.stringify(options, null, 2)],
        ['index.html', documentHtml(result, options)],
        ['README.txt', '확정된 글과 버전 원본입니다.\nPDF는 index.html을 열어 인쇄 → PDF 저장으로 내보낼 수 있습니다.\n이 파일은 서버에서 조회한 확정 결과 본문으로 만들었습니다.'],
      ]))
  }
  return options.format + ' 파일 다운로드를 브라우저에 요청했어요. 저장 여부는 브라우저 다운로드 목록에서 확인해 주세요.'
}
