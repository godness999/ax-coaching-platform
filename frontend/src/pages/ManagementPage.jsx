import { useSearchParams } from 'react-router-dom'
import PreparationPage from '../components/common/PreparationPage'
import LinkButton from '../components/common/LinkButton'

export default function ManagementPage({ title, parent }) {
  const [params] = useSearchParams()
  const profile = title === '브랜드 문서' && params.get('panel') === 'profile'
  return <PreparationPage title={profile ? '공방 프로필' : title} parent={parent} description="DEPTH 화면 미리보기">
    {profile
      ? '작가님과 공방의 정보를 편집할 공간이에요. 프로필 입력과 문답 자료 연결은 다음 단계에서 구현합니다.'
      : '이 화면의 본문과 모의 동작은 구현 예정이에요. 지금은 메뉴와 경로를 둘러볼 수 있어요.'}
    {title === '브랜드 문서' && <><br /><br /><LinkButton to={profile ? '/brand/document' : '/brand/document?panel=profile'}>{profile ? '브랜드 문서로' : '공방 프로필 보기'}</LinkButton>{' '}<LinkButton to="/questions/about">브랜드 질문 둘러보기</LinkButton></>}
  </PreparationPage>
}
