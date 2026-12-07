import logo from '../../assets/brand/depth-logo.svg'
import symbol from '../../assets/brand/depth-symbol.svg'
import LinkButton from '../../components/common/LinkButton'
import { GridAlerts, GridSlot } from '../../components/grid/GridCanvas'
import { useQuestionShell } from '../../components/questions/questionShell'
import { managementDefaultPath, questionStages, questionWelcomePath } from '../../app/navigation'
import { useOnboarding } from '../../app/onboardingState'
import styles from './WelcomePage.module.css'

// 시작 화면(UI-R2): 원본 welcome 시퀀스. 네 프레임이 그리드의 같은 칸(4열부터 6열, 4행부터 3행)에 겹쳐 차례로 나타난다.
// 로고 2초 → 제목 2초 → 설명 2초 → 마지막 안내와 시작 버튼이 0.5초 만에 나타나 남는다.
// 모든 프레임은 처음부터 DOM에 있어 화면 낭독·키보드가 기다리지 않고, 모션 감소 설정에서는 마지막 안내만 보인다(앞 프레임은 낭독용으로만 남는다).
export default function WelcomePage() {
  const { resumePath, complete } = useOnboarding()
  const notices = useQuestionShell()
  const resuming = resumePath !== questionWelcomePath

  return <>
    <GridSlot role="welcome" className={[styles.frame, styles.intro].join(' ')} data-welcome-frame="logo">
      <div className={styles.logoFrame} role="img" aria-label="DEPTH">
        <img className={styles.symbol} src={symbol} alt="" width="720" height="466" />
        <span className={styles.wordmark}><img src={logo} alt="" width="4537" height="466" /></span>
      </div>
    </GridSlot>
    <GridSlot role="welcome" as="h1" tabIndex={-1} className={[styles.frame, styles.intro, styles.titleFrame].join(' ')} data-welcome-frame="title">
      작가님의 이야기를<br />브랜드로.
    </GridSlot>
    <GridSlot role="welcome" as="p" className={[styles.frame, styles.intro, styles.descriptionFrame].join(' ')} data-welcome-frame="description">작업 이야기를 들려주세요.</GridSlot>
    <GridSlot role="welcome" className={[styles.frame, styles.finale].join(' ')} data-welcome-frame="finale">
      <GridAlerts className={styles.alerts}>{notices}</GridAlerts>
      <p className={styles.lead}>브랜드와 첫 상품 소개로 정리해 드려요.</p>
      <LinkButton to={resuming ? resumePath : questionStages[0].path} variant="primary" className={styles.start}>
        {resuming ? '작가님 이야기 이어하기' : '작가님 이야기 시작하기'}
      </LinkButton>
      <p className={styles.notice}>적고 확정한 내용은 계정에 저장돼요. 저장하지 못한 입력은 이 탭에 임시로 보관해 두었다가 다시 불러와요.</p>
      {complete && <LinkButton to={managementDefaultPath} variant="quiet" size="small">관리 화면으로</LinkButton>}
    </GridSlot>
  </>
}
