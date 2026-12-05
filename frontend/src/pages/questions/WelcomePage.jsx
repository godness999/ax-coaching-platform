import logo from '../../assets/brand/depth-logo.svg'
import symbol from '../../assets/brand/depth-symbol.svg'
import PageHeader from '../../components/common/PageHeader'
import LinkButton from '../../components/common/LinkButton'
import { managementDefaultPath, questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import styles from './WelcomePage.module.css'

// 시작 화면(UI-3A): 로고 → 제목 → 설명 → 시작 묶음이 같은 중심에 차례로 나타난다.
// 모든 프레임은 처음부터 DOM에 있어 화면 낭독·키보드가 기다리지 않고, 모션 감소 설정에서는 한 번에 쌓아 보여 준다.
export default function WelcomePage() {
  const { resumePath, complete } = useOnboarding()
  const resuming = resumePath !== questionWelcomePath

  return <div className={styles.welcome}>
    <div className={styles.sequence}>
      <div className={[styles.frame, styles.intro, styles.logoFrame].join(' ')} role="img" aria-label="DEPTH">
        <img className={styles.symbol} src={symbol} alt="" width="720" height="466" />
        <span className={styles.wordmark}><img src={logo} alt="" width="4537" height="466" /></span>
      </div>
      <div className={[styles.frame, styles.intro, styles.titleFrame].join(' ')}>
        <PageHeader title={'작가님의 이야기를\n브랜드로.'} centered className={styles.title} />
      </div>
      <p className={[styles.frame, styles.intro, styles.descriptionFrame].join(' ')}>작업 이야기를 들려주세요.</p>
      <div className={[styles.frame, styles.finale].join(' ')}>
        <p className={styles.lead}>브랜드와 첫 상품 소개로 정리해 드려요.</p>
        <LinkButton to={resuming ? resumePath : questionStages[0].path} variant="primary" className={styles.start}>
          {resuming ? '작가님 이야기 이어하기' : '작가님 이야기 시작하기'}
        </LinkButton>
        <p className={styles.notice}>적고 확정한 내용은 계정에 저장돼요. 저장하지 못한 입력은 이 탭에 임시로 보관해 두었다가 다시 불러와요.</p>
        {complete && <LinkButton to={managementDefaultPath} variant="quiet" size="small">관리 화면으로</LinkButton>}
      </div>
    </div>
  </div>
}
