import { useServerRead } from '../../app/serverRead'
import { useSession } from '../../app/authState.js'
import Button from '../common/Button'
import Dialog from './Dialog'
import ExportDialog from './ExportDialog'

export default function BrandExportDialog({ head, onClose }) {
  const { listResults } = useSession().api
  const { value, loading, error, retry } = useServerRead(listResults, head.resultSource)
  const selected = value?.find(r => r.id === head.latestResultId && r.version === head.latestVersion)
  if (selected) return <ExportDialog results={value} heads={[head]} initialSource={selected.source} initialResultId={selected.id} onClose={onClose} />
  return <Dialog title="브랜드 문서 내보내기" onClose={onClose} actions={<Button onClick={onClose}>닫기</Button>}>
    {loading ? <p role="status">확정 v{head.latestVersion} 본문을 불러오고 있어요.</p> : <div role="alert">
      <p>{error?.message ?? '선택한 확정 버전의 본문을 찾을 수 없어요.'}</p><Button onClick={retry}>다시 불러오기</Button>
    </div>}
  </Dialog>
}
