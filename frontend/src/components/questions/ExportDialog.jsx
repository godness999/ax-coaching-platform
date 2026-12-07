import { useEffect, useRef, useState } from 'react'
import { exportResult } from '../../services/exportService'
import Button from '../common/Button'
import WorkIcon from '../work/WorkIcons'
import Dialog from './Dialog'
import { Notice } from './QuestionParts'
import styles from './ExportDialog.module.css'

const formats = {
  PDF: ['PDF 문서', '브라우저 인쇄 창에서 PDF로 저장해요.', 'print'],
  HTML: ['HTML 문서', '브라우저에서 열 수 있는 문서예요.', 'web'],
  ZIP: ['전체 자료 ZIP', '본문과 확정 버전 정보를 묶어요.', 'archive'],
  PNG: ['PNG 이미지', '글을 이미지 파일로 받아요.', 'image'],
  SVG: ['SVG 이미지', '크기를 조절할 수 있는 벡터 이미지예요.', 'vector'],
  TXT: ['TXT 문서', '확정한 본문을 텍스트 파일로 받아요.', 'document'],
  복사: ['텍스트 복사', '확정한 본문을 클립보드에 복사해요.', 'copy'],
}
const channels = ['스마트스토어', '쿠팡', '인스타그램', '웹', '인쇄']
const ratios = ['1:1', '4:3', '9:16', '16:9']
const documentPapers = ['A5', 'A4']
const archivePapers = [...documentPapers, '명함 90×50mm', '배너 600×1800mm']

function Select({ label, value, options, onChange, render = (v) => v }) {
  return <label className={styles.field}>
    <span>{label}</span>
    <select value={value} onChange={(e) => onChange(e.target.value)}>{options.map((option) => <option key={option} value={option}>{render(option)}</option>)}</select>
  </label>
}

function FormatOptions({ value, onChange }) {
  return <div className={styles.formats} role="group" aria-label="파일 형식">
    {Object.entries(formats).map(([format, [label, description, icon]]) =>
      <button type="button" key={format} className={styles.option} aria-pressed={value === format} onClick={() => onChange(format)}>
        <span className={styles.fileMark}><WorkIcon kind={icon} /><span aria-hidden="true">{format === '복사' ? 'TXT' : format}</span></span>
        <span className={styles.selected} aria-hidden="true"><WorkIcon kind="check" /></span>
        <strong>{label}</strong>
        <small>{description}</small>
      </button>)}
  </div>
}

function RatioOptions({ value, onChange }) {
  return <div className={styles.ratios} role="group" aria-label="이미지 비율">
    {ratios.map((ratio) => {
      const [width, height] = ratio.split(':').map(Number)
      const size = Math.min(76 / width, 56 / height)
      return <button type="button" key={ratio} className={styles.option} aria-pressed={value === ratio} onClick={() => onChange(ratio)}>
        <span className={styles.selected} aria-hidden="true"><WorkIcon kind="check" /></span>
        <span className={styles.ratioFrame} aria-hidden="true"><span style={{ inlineSize: width * size, blockSize: height * size }} /></span>
        <strong>{ratio}</strong>
      </button>
    })}
  </div>
}

function TargetSummary({ result, format }) {
  return <dl className={styles.summary}>
    <div><dt>결과물</dt><dd>{result.title}</dd></div>
    <div><dt>파일 형식</dt><dd>{formats[format][0]}</dd></div>
    <div><dt>확정 버전</dt><dd>v{result.version}</dd></div>
  </dl>
}

function ExportStep({ step, title, children }) {
  const heading = useRef(null)
  const previous = useRef(step)
  useEffect(() => {
    if (previous.current !== step) {
      previous.current = step
      heading.current?.focus()
      heading.current?.scrollIntoView({ block: 'nearest' })
    }
  }, [step])
  return <section className={styles.step}>
    <div className={styles.progress} role="progressbar" aria-label="내보내기 진행" aria-valuemin={1} aria-valuemax={3} aria-valuenow={step + 1}>
      <span>파일 내보내기</span><span>{step + 1} / 3</span>
      <span className={styles.track} aria-hidden="true">{[0, 1, 2].map((index) => <i key={index} data-current={index === step || undefined} />)}</span>
    </div>
    <h3 ref={heading} tabIndex={-1}>{title}</h3>
    {children}
  </section>
}

// single은 상품 소개글 호출부에서 조회해 고정한 확정본이다.
export default function ExportDialog({ results = [], heads = [], initialSource, initialResultId, onClose, single, lead = null, disabled = false, title = '내보내기 옵션' }) {
  const fixed = single !== undefined
  const sources = fixed ? [] : [...new Set(results.map((r) => r.source))]
  const latest = (source) => results.find((r) => r.source === source && heads.some((head) => head.resultSource === source && head.latestResultId === r.id))
  const [source, setSource] = useState(initialSource && sources.includes(initialSource) ? initialSource : sources[0])
  const versions = fixed ? [] : results.filter((r) => r.source === source)
  const [resultId, setResultId] = useState(() => versions.find((r) => r.id === initialResultId)?.id ?? latest(source)?.id ?? versions[0]?.id)
  const [options, setOptions] = useState({ format: 'ZIP', channel: '스마트스토어', ratio: '4:3', paper: 'A5', evidence: true })
  const [step, setStep] = useState(0)
  const [message, setMessage] = useState(null)
  const [busy, setBusy] = useState(false)
  const result = fixed ? single : versions.find((r) => r.id === resultId)
  const [target, setTarget] = useState(single)
  if (fixed && single && target !== single) {
    setTarget(single)
    if (target?.id !== single.id || target?.version !== single.version) {
      setStep(0)
      setMessage(null)
    }
  }
  const activeTarget = useRef(null)
  useEffect(() => {
    activeTarget.current = result?.id
    return () => { activeTarget.current = null }
  }, [result?.id])

  const set = (patch) => setOptions((current) => ({ ...current, ...patch }))
  const image = options.format === 'PNG' || options.format === 'SVG'
  const print = options.format === 'PDF' || options.format === 'HTML'
  const archive = options.format === 'ZIP'
  function chooseFormat(format) {
    const usesPaper = format === 'PDF' || format === 'HTML'
    set({ format, paper: usesPaper && !documentPapers.includes(options.paper) ? 'A5' : options.paper })
  }

  // 인쇄 창과 클립보드는 사용자가 누른 이벤트에서 바로 실행한다.
  async function run(override) {
    if (!result || busy || disabled) return
    const used = override ? { ...options, ...override } : options
    if (override) setOptions(used)
    setBusy(true)
    setMessage(null)
    try {
      const text = await exportResult(result, used)
      if (activeTarget.current !== result.id) return
      setMessage({ tone: 'status', text })
      setStep(2)
    } catch (error) {
      if (activeTarget.current !== result.id) return
      setMessage({ tone: 'error', text: error.message || '내보내기를 마치지 못했어요.', format: used.format })
      setStep(1)
    } finally {
      setBusy(false)
    }
  }

  const stepTitle = step === 0 ? '어떤 파일로 받을까요?'
    : step === 1 ? image ? '어떤 비율로 만들까요?' : '내보낼 정보를 확인해요.'
      : options.format === 'PDF' ? 'PDF 저장용 인쇄 창을 열었어요.' : options.format === '복사' ? '복사했어요.' : '다운로드를 요청했어요.'
  return <Dialog title={title} onClose={onClose} wide theme="main" actions={<>
    {result && step > 0 && <Button variant="quiet" disabled={busy} onClick={() => { setStep(step - 1); setMessage(null) }}>이전으로</Button>}
    <Button variant="secondary" onClick={onClose}>{step === 2 ? '원래 화면으로' : '닫기'}</Button>
    {result && (step === 0
      ? <Button onClick={() => setStep(1)} disabled={disabled}>다음으로</Button>
      : <Button onClick={() => run()} disabled={busy || disabled}>{busy ? '파일을 만드는 중…' : step === 2 ? '다시 받기' : message?.tone === 'error' ? '다시 시도' : '파일 받기'}</Button>)}
  </>}>
    {lead}
    {result && <ExportStep step={step} title={stepTitle}>
      {step === 0 && <>
        <p className={styles.target}>{result.title} · 확정 v{result.version}</p>
        {!fixed && <div className={styles.grid}>
          <Select label="결과물" value={source} options={sources} render={(s) => (latest(s) ?? results.find((r) => r.source === s)).title}
            onChange={(value) => { setSource(value); setResultId((latest(value) ?? results.find((r) => r.source === value)).id) }} />
          <Select label="확정 버전" value={result.id} options={versions.map((r) => r.id)}
            render={(id) => { const version = versions.find((r) => r.id === id); return 'v' + version.version + ' · ' + new Date(version.at).toLocaleString('ko-KR', { timeZone: 'Asia/Seoul' }) }} onChange={setResultId} />
        </div>}
        <FormatOptions value={options.format} onChange={chooseFormat} />
      </>}
      {step > 0 && <TargetSummary result={result} format={options.format} />}
      {step === 1 && <>
        {image && <RatioOptions value={options.ratio} onChange={(ratio) => set({ ratio })} />}
        {archive && <div className={styles.grid}>
          <Select label="채널 규격" value={options.channel} options={channels} onChange={(channel) => set({ channel })} />
          <Select label="기록할 이미지 비율" value={options.ratio} options={ratios} onChange={(ratio) => set({ ratio })} />
          <Select label="기록할 인쇄 용지" value={options.paper} options={archivePapers} onChange={(paper) => set({ paper })} />
        </div>}
        {print && <Select label="인쇄 용지" value={options.paper} options={documentPapers} onChange={(paper) => set({ paper })} />}
        {archive && <label className={styles.check}><input type="checkbox" checked={options.evidence} onChange={(event) => set({ evidence: event.target.checked })} />근거·버전·규격 정보를 함께 포함해요.</label>}
        <details className={styles.preview}><summary>내보낼 확정 글 미리 보기</summary><p>{result.text}</p></details>
      </>}
      {message && <Notice tone={message.tone} role={message.tone === 'error' ? 'alert' : 'status'}>{message.text}</Notice>}
      {message?.tone === 'error' && message.format === '복사' &&
        <div><Button variant="secondary" onClick={() => run({ format: 'TXT' })} disabled={busy || disabled}>TXT 파일로 받기</Button></div>}
    </ExportStep>}
    {!result && !fixed && <Notice>아직 확정한 결과물이 없어요.</Notice>}
  </Dialog>
}
