import { useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { useOnboarding } from '../../app/onboardingState'
import { brandLayerText, brandStatus, firstLine, workshopProfile } from '../../app/studioModel'
import { DesignIcon } from '../../components/studio/StudioIcons'
import { ActionLink, Panel, Pill, StudioPage } from '../../components/studio/StudioParts'
import WorkFocusShell from '../../components/work/WorkFocusShell'
import WorkIcon from '../../components/work/WorkIcons'
import focus from '../../components/work/WorkFocus.module.css'
import styles from './OpportunitiesPage.module.css'

const opportunitiesPath = '/growth/opportunities'
const documentsPath = '/growth/documents'
const newDocumentPath = documentsPath + '/new'
const documentTypes = [
  { id: 'plan', title: '사업계획서', description: '사업의 방향과 실행 계획', icon: 'document' },
  { id: 'ir', title: 'IR', description: '사업의 가치와 근거', icon: 'sales' },
  { id: 'proposal', title: '협업 제안서', description: '함께 만들고 싶은 일', icon: 'partnership' },
]

function Paper({ workshop, title, description, icon = 'document', excerpt, version }) {
  return <span className={styles.paper}>
    <span className={styles.paperTop}><span>{workshop}</span><DesignIcon kind={icon} /></span>
    <strong className={styles.paperTitle}>{title}</strong>
    <span>{description}</span>
    {excerpt && <span className={styles.excerpt}>{excerpt}</span>}
    <span className={styles.rules} aria-hidden="true"><i /><i /><i /></span>
    <span className={styles.paperFoot}>문서 견본{version && ' · 브랜드 ' + version}</span>
  </span>
}

export default function OpportunitiesPage() {
  const [params] = useSearchParams()
  const saved = params.get('saved') === '1'
  const { data } = useOnboarding()
  const profile = workshopProfile(data)
  const brand = brandStatus(data)

  return <StudioPage title={saved ? '보관한 공고를 살펴봐요.' : '우리 공방과 이어질 기회를 찾아요.'}
    description="지역과 작업 분야를 기준으로 살펴보고, 필요한 자료를 준비합니다."
    actions={<ActionLink to={saved ? opportunitiesPath : opportunitiesPath + '?saved=1'}>{saved ? '모든 공고로' : '보관한 공고'}</ActionLink>}>
    <div className={styles.opportunities}>
      <Panel className={styles.list} title={saved ? '관심 공고 보관함' : '새로운 기회'} titleId="opportunities-list" action={<Pill>미연동</Pill>}>
        <div className={styles.listHead} aria-label="공고 정보"><span>공고 유형</span><span>지역</span><span>마감일</span></div>
        <div className={styles.empty}>
          <DesignIcon kind="calendar" />
          <h3>{saved ? '보관한 공고를 확인할 수 없어요.' : '아직 공고를 불러올 수 없어요.'}</h3>
          <p>{saved ? '관심 공고 보관과 조회 기능은 준비 중이에요.' : '공고 조회가 연결되면 제목과 조건을 확인하고 관심 공고를 보관할 수 있어요.'}</p>
        </div>
      </Panel>
      <Panel as="aside" className={styles.aside} title="자료 준비" titleId="opportunities-paper">
        <h3>쌓아둔 이야기를<br />필요한 문서로.</h3>
        <div className={styles.tilt}><Paper workshop={profile.displayName} title="공방 소개서" description="작가와 작업의 이야기"
          excerpt={firstLine(brandLayerText(data, 0), 100)} version={brand.document ? brand.version : undefined} /></div>
        <ActionLink to={documentsPath} kind="primary" className={styles.documentsLink}>사업·제안 문서 만들기<span aria-hidden="true">→</span></ActionLink>
      </Panel>
    </div>
  </StudioPage>
}

export function DocumentsPage() {
  const { data } = useOnboarding()
  const { displayName } = workshopProfile(data)

  return <StudioPage eyebrow="사업·제안 문서" title="공방의 이야기를 문서로 이어가요."
    description="저장한 브랜드와 상품 자료를 사업·제안 문서의 출발점으로 활용할 수 있어요."
    actions={<ActionLink to={opportunitiesPath} kind="quiet">기회로 돌아가기</ActionLink>}>
    <div className={styles.documents}>
      <div className={styles.documentIntro}>
        <h2>쌓아둔 기준에서<br />필요한 문서로.</h2>
        <p>공방 소개와 상품의 특징을 문서의 목적에 맞게 정리해 보세요.</p>
        <ActionLink to={newDocumentPath} kind="primary">새 문서 준비</ActionLink>
      </div>
      <div className={styles.paperGrid}>
        {documentTypes.map(({ id, title, description, icon }) => <Link key={id} to={newDocumentPath + '?type=' + id} className={styles.paperLink}>
          <Paper workshop={displayName} title={title} description={description} icon={icon} />
        </Link>)}
      </div>
    </div>
    <Panel title="기존 문서" titleId="document-records" action={<Pill>미연동</Pill>}>
      <p className={styles.note}>작성한 사업·제안 문서를 조회할 수 있도록 준비 중이에요.</p>
    </Panel>
  </StudioPage>
}

export function NewDocumentPage() {
  const navigate = useNavigate()
  const { data } = useOnboarding()
  const [params] = useSearchParams()
  const initial = params.get('type')
  const [selected, setSelected] = useState(() => documentTypes.some(({ id }) => id === initial) ? initial : '')
  const { displayName } = workshopProfile(data)
  return <WorkFocusShell name="새 문서" title="어떤 문서를 준비할까요?" description="공방 자료를 어떤 문서에 담을지 골라 보세요."
    focusKey="new-business-document" exitTo={documentsPath} exitLabel="사업·제안 문서로"
    back={{ label: '목록으로', onClick: () => navigate(documentsPath) }}
    next={{ label: '문서 만들기', disabled: true, describedBy: 'document-create-status' }}
    status={<span id="document-create-status">사업·제안 문서 생성은 아직 준비 중이에요.</span>}>
    <div className={styles.paperGrid} role="group" aria-label="문서 유형">
      {documentTypes.map(({ id, title, description, icon }) => <button key={id} type="button" className={focus.option + ' ' + styles.paperOption}
        aria-pressed={id === selected} onClick={() => setSelected(id)}>
        <span className={styles.paperArt} aria-hidden="true"><Paper workshop={displayName} title={title} description={description} icon={icon} /></span>
        <span className={styles.paperChoiceDetails}>
          <span className={focus.optionCopy}><strong>{title}</strong><small>{description}</small></span>
          <span className={focus.radio} aria-hidden="true"><WorkIcon kind="check" /></span>
        </span>
      </button>)}
    </div>
  </WorkFocusShell>
}
