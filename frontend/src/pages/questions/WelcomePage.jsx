import logo from '../../assets/brand/depth-logo.svg'
import symbol from '../../assets/brand/depth-symbol.svg'
import PageHeader from '../../components/common/PageHeader'
import LinkButton from '../../components/common/LinkButton'
import { managementDefaultPath, questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import styles from './WelcomePage.module.css'

export default function WelcomePage() {
  const { resumePath, complete } = useOnboarding()
  const resuming = resumePath !== questionWelcomePath

  return <div className={styles.welcome}>
    <div className={styles.splash} aria-hidden="true"><div className={styles.brand}>
      <img className={styles.symbol} src={symbol} alt="" width="720" height="466" />
      <img className={styles.logo} src={logo} alt="" width="4537" height="466" />
    </div></div>
    <div className={styles.inner}>
      <PageHeader title={'작가님의 이야기를\n브랜드로.'} centered />
      <p className={styles.description}>작업 이야기를 들려주세요.<br />브랜드와 첫 상품 소개로 정리해 드려요.</p>
      <LinkButton to={resuming ? resumePath : questionStages[0].path} variant="primary" className={styles.start}>
        {resuming ? '작가님 이야기 이어하기' : '작가님 이야기 시작하기'}
      </LinkButton>
      <p className={styles.notice}>작가 소개와 처음 이야기는 서버에 저장돼요. 방향 제안부터 이후 단계의 생성·확정은 연결 준비 중이에요.</p>
      {complete && <LinkButton to={managementDefaultPath} variant="quiet" size="small">관리 화면으로</LinkButton>}
    </div>
  </div>
}
