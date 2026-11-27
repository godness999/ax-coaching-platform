import { useState } from 'react'
import { exportResult } from '../../services/exportService'
import Button from '../common/Button'
import StatusBadge from '../common/StatusBadge'
import Dialog from './Dialog'
import { Notice } from './QuestionParts'
import styles from './ExportDialog.module.css'

const formats = ['ZIP', 'PDF', 'HTML', 'TXT', 'SVG', 'PNG', '복사']
const channels = ['스마트스토어', '쿠팡', '인스타그램', '웹', '인쇄']
const ratios = ['1:1', '4:3', '9:16', '16:9']
const papers = ['A5', 'A4', '명함 90×50mm', '배너 600×1800mm']

function Select({ label, value, options, onChange, help, render = (v) => v }) {
  return <label className={styles.field}>
    <span>{label}</span>
    <select value={value} onChange={(e) => onChange(e.target.value)}>{options.map((option) => <option key={option} value={option}>{render(option)}</option>)}</select>
    {help && <small>{help}</small>}
  </label>
}

// 확정된 결과(결과함 기록)만 내보낸다. 내보내기에서 새 문구를 만들지 않는다.
// single: 결과물 목록 대신 호출부가 서버에서 확인해 고정한 확정본 하나만 내보낼 때(제작 작업의 상품 소개글, W1-4-4).
//   주면 결과물·확정 버전 선택을 보이지 않고 results·heads를 읽지 않는다. null이면 아직 내보낼 대상이 없다(이유는 lead가 보인다).
//   주지 않으면(undefined) 기존 결과물 목록 방식 그대로다. lead: 옵션 위의 안내, disabled: 대상 확인 중 등 실행을 막을 때.
export default function ExportDialog({ results = [], heads = [], initialSource, initialResultId, onClose, single, lead = null, disabled = false, title = '내보내기 옵션' }) {
  const fixed = single !== undefined
  const sources = fixed ? [] : [...new Set(results.map((r) => r.source))]
  const latest = (source) => results.find(r => r.source === source && heads.some(h => h.resultSource === source && h.latestResultId === r.id))
  const [source, setSource] = useState(initialSource && sources.includes(initialSource) ? initialSource : sources[0])
  const versions = fixed ? [] : results.filter((r) => r.source === source)
  // 결과물 카드에서 특정 확정 버전을 고르고 열면 그 버전을 먼저 선택한다.
  const [resultId, setResultId] = useState(results.some((r) => r.id === initialResultId && r.source === source) ? initialResultId : latest(source)?.id)
  const [options, setOptions] = useState({ format: 'ZIP', channel: '스마트스토어', ratio: '4:3', paper: 'A5', evidence: true })
  const [message, setMessage] = useState(null)
  const [busy, setBusy] = useState(false)
  const result = fixed ? single : versions.find((r) => r.id === resultId)
  // 고정 대상이 바뀌면(호출부가 다시 확인함) 앞 대상의 결과 안내를 지운다.
  const [shownSingle, setShownSingle] = useState(single)
  if (fixed && shownSingle !== single) {
    setShownSingle(single)
    setMessage(null)
  }
  const set = (patch) => setOptions((current) => ({ ...current, ...patch }))

  // exportResult는 PDF의 새 창·복사의 클립보드 쓰기를 첫 await 전에 부르므로, 버튼을 누른 사용자 활성화 안에서 실행된다.
  async function run(override) {
    if (!result || busy || disabled) return
    const used = override ? { ...options, ...override } : options
    if (override) setOptions(used)
    setBusy(true)
    try {
      setMessage({ tone: 'status', text: await exportResult(result, used), format: used.format })
    } catch (error) {
      setMessage({ tone: 'error', text: error.message || '내보내기를 마치지 못했어요. 확정본은 그대로 있어요.', format: used.format })
    }
    setBusy(false)
  }

  return <Dialog title={title} onClose={onClose} wide actions={<>
    <Button variant="secondary" onClick={onClose}>닫기</Button>
    <Button onClick={() => run()} disabled={!result || busy || disabled}>{busy ? '파일을 만드는 중' : '내보내기'}</Button>
  </>}>
    {lead}
    {!result ? !fixed && <Notice>아직 확정한 결과물이 없어요.</Notice> : <>
      <div className={styles.status}><StatusBadge>{result.type}</StatusBadge><StatusBadge tone="pending">확정 v{result.version}</StatusBadge></div>
      <div className={styles.grid}>
        {!fixed && <Select label="결과물" value={source} options={sources} render={(s) => (latest(s) ?? results.find(r => r.source === s)).title} onChange={(value) => { setSource(value); setResultId((latest(value) ?? results.find(r => r.source === value)).id); setMessage(null) }} />}
        {!fixed && <Select label="확정 버전" value={result.id} options={versions.map((r) => r.id)} render={(id) => 'v' + versions.find((r) => r.id === id).version + ' · ' + new Date(versions.find((r) => r.id === id).at).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' })}
          help="다른 버전도 원본 그대로 내보내요." onChange={setResultId} />}
        <Select label="파일 형식" value={options.format} options={formats} help="PDF는 브라우저의 인쇄 창에서 저장해요." onChange={(format) => set({ format })} />
        <Select label="채널 규격" value={options.channel} options={channels} onChange={(channel) => set({ channel })} />
        <Select label="이미지 비율" value={options.ratio} options={ratios} help="SVG·PNG에 적용해요." onChange={(ratio) => set({ ratio })} />
        <Select label="인쇄 용지" value={options.paper} options={papers} help="PDF·HTML 인쇄에 적용해요." onChange={(paper) => set({ paper })} />
      </div>
      <label className={styles.check}><input type="checkbox" checked={options.evidence} onChange={(e) => set({ evidence: e.target.checked })} /> 근거·버전·규격 정보를 함께 포함합니다. (ZIP)</label>
      <details className={styles.preview}><summary>내보낼 확정 글 미리 보기</summary><p>{result.text}</p></details>
      <Notice>확정된 글을 그대로 변환해요. 공개 공유 링크나 실제 채널 게시는 만들지 않아요.</Notice>
    </>}
    {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
    {message?.tone === 'error' && message.format === '복사' && result && <div><Button variant="secondary" onClick={() => run({ format: 'TXT' })} disabled={busy || disabled}>TXT 파일로 받기</Button></div>}
  </Dialog>
}
