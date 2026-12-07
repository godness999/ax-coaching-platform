// UI-R0 원본 상태 목록. 원본 자체 QA(source/main/scripts/main-qa.js, source/onboarding/scripts/render-grid-fixtures.js·verify-fixtures.js)의
// 상태 주입 방식을 그대로 따른다. code는 원본 페이지의 전역 범위에서 실행된다.
const MAIN = (path, change = '', panel = '') => `(()=>{const b=seed(true);b.mainWorkspaceEntered=true;b.questionMode=false;b.onboarding.profileDone=true;b.onboarding.approved=true;state=clone(b);${change};job=null;document.querySelectorAll('dialog[open]').forEach(d=>d.close());history.replaceState(null,'','#${path}');render();${panel ? `actions['${panel}']();` : ''}window.scrollTo(0,0)})()`
const EMPTY = 'state=seed(false);state.mainWorkspaceEntered=true;state.questionMode=false;state.opportunities=[]'
const ONB = (route, mods, view, loading = '') => `(()=>{route='${route}';state=seed(true);ensureIntake();${mods};job=null;document.querySelectorAll('dialog[open]').forEach(d=>d.close());history.replaceState(null,'','#${route}');document.querySelector('#app').innerHTML=${view};DEPTH_GRID.layout();${loading}window.scrollTo(0,0)})()`
const choices = (kind, i, phase) => `state.brand.introSeen=true;state.brand.introVersion=4;state.${kind}.active=${i};const it=state.${kind}.${kind === 'brand' ? 'layers' : 'items'}[${i}];it.candidates=${kind}QuestionChoices(${i});it.selected=0;it.viewPhase='${phase}'`
const photoState = `state.products[0].photos=[{id:'photo-grid',cut:'정면 컷',original:window.DEPTH_WORK_VISUAL,filename:'test.png',prompt:'밝게',checks:[false,false,false,false,false]}]`
const direction = `state.onboarding.candidates=[{title:'시작한 이유를 먼저',text:'첫 작업을 시작한 이야기입니다.',reason:'작가의 출발점부터 전해요.'},{title:'만나는 사람을 먼저',text:'작품을 만나는 사람을 소개합니다.',reason:'사용 장면부터 전해요.'},{title:'지키는 기준을 먼저',text:'지키고 싶은 제작 기준입니다.',reason:'제작의 약속부터 전해요.'}];state.onboarding.step=5;state.onboarding.selected=0;state.onboarding.draft=state.onboarding.candidates[0].text`
const loading = (phase) => `job={id:'brand',token:'qa-${phase}',status:'진행 중',phase:${phase},started:Date.now(),trace:['입력한 이야기를 연결하고 있어요.','고르기 쉬운 방향으로 문장을 짧게 다듬고 있어요.'],copy:['작품을 좋아할 사람에게 전할 이야기를 찾고 있어요.','작가님다운 표현을 고르고 있어요.','살펴볼 방향을 준비하고 있어요.']};renderJob();`

const fixtures = [
  // 인증: 원본 최종 런타임은 #/login·#/signup을 문답으로 돌린다(events.js render). 참고용으로 숨은 옛 authView만 렌더한다.
  { id: 'a-login', app: 'onboarding', title: '로그인(원본 숨은 authView)', code: `(()=>{document.querySelector('#app').innerHTML=authView(false)})()` },
  // 온보딩
  ...[1000, 3000, 5000, 7000].map((t) => ({ id: 'o-welcome-' + t / 1000 + 's', app: 'onboarding', title: '시작 시퀀스 ' + t / 1000 + '초', wait: t, code: `(()=>{document.querySelector('#app').innerHTML=questionWelcomeView();DEPTH_GRID.layout()})()` })),
  ...[0, 1, 4, 5].map((i) => ({ id: 'o-about-' + i, app: 'onboarding', title: '작가 소개 ' + i, code: ONB('/questions/about', `state.preinfo.step=${i}`, 'questionShell(questionAboutView())') })),
  { id: 'o-story-0', app: 'onboarding', title: '처음 이야기 1 답변', code: ONB('/questions/start', `state.onboarding.step=0;state.onboarding.storyPane='answer'`, 'questionShell(onboardingView())') },
  { id: 'o-story-0-summary', app: 'onboarding', title: '처음 이야기 1 정리', code: ONB('/questions/start', `state.onboarding.step=0;state.onboarding.storyPane='summary'`, 'questionShell(onboardingView())') },
  { id: 'o-direction-choose', app: 'onboarding', title: '첫 방향 고르기', code: ONB('/questions/start', direction + `;state.onboarding.draftPane='choose'`, 'questionShell(onboardingView())') },
  { id: 'o-direction-review', app: 'onboarding', title: '첫 방향 확인', code: ONB('/questions/start', direction + `;state.onboarding.draftPane='review'`, 'questionShell(onboardingView())') },
  { id: 'o-brand-intro-0', app: 'onboarding', title: '브랜드 안내 1', code: ONB('/questions/brand', `state.brand.introPage=0`, 'questionShell(brandIntroductionView())') },
  { id: 'o-brand-0-choose', app: 'onboarding', title: '브랜드 1 후보', code: ONB('/questions/brand', choices('brand', 0, 'choose'), `questionShell(focusedQuestionView('brand'))`) },
  { id: 'o-brand-0-review', app: 'onboarding', title: '브랜드 1 확인', code: ONB('/questions/brand', choices('brand', 0, 'review'), `questionShell(focusedQuestionView('brand'))`) },
  ...[0, 1, 2, 3, 4].map((i) => ({ id: 'o-design-' + i + '-choose', app: 'onboarding', title: '디자인 ' + (i + 1) + ' 후보', code: ONB('/questions/design', choices('design', i, 'choose'), `questionShell(focusedQuestionView('design'))`) })),
  { id: 'o-design-2-review', app: 'onboarding', title: '디자인 로고 확인', code: ONB('/questions/design', choices('design', 2, 'review'), `questionShell(focusedQuestionView('design'))`) },
  { id: 'o-products', app: 'onboarding', title: '상품 시작', code: ONB('/questions/products', '', `questionShell(questionProductsView(route))`) },
  { id: 'o-product', app: 'onboarding', title: '상품 기본', code: ONB('/questions/products/product-1', '', `questionShell(questionProductsView(route))`) },
  { id: 'o-product-details-0', app: 'onboarding', title: '상품 상세 1', code: ONB('/questions/products/product-1/details/0', '', `questionShell(questionProductsView(route))`) },
  { id: 'o-photos', app: 'onboarding', title: '사진 목록', code: ONB('/questions/products/product-1/photos', photoState, `questionShell(questionProductsView(route))`) },
  { id: 'o-photo', app: 'onboarding', title: '사진 원본', code: ONB('/questions/products/product-1/photos/photo-grid/photo', photoState, `questionShell(questionProductsView(route))`) },
  { id: 'o-photo-request', app: 'onboarding', title: '사진 요청', code: ONB('/questions/products/product-1/photos/photo-grid/request', photoState, `questionShell(questionProductsView(route))`) },
  { id: 'o-photo-review', app: 'onboarding', title: '사진 검수', code: ONB('/questions/products/product-1/photos/photo-grid/review', photoState, `questionShell(questionProductsView(route))`) },
  { id: 'o-checkpoint-about', app: 'onboarding', title: '정리 확인(작가)', code: ONB('/questions/checkpoint/about', `state.questionCheckpoints||={};state.questionCheckpoints.about={signature:checkpointSource('about'),sections:checkpointSections('about')}`, `questionShell(checkpointView('about'))`) },
  { id: 'o-checkpoint-design', app: 'onboarding', title: '정리 확인(디자인)', code: ONB('/questions/checkpoint/design', `state.questionCheckpoints||={};state.questionCheckpoints.design={signature:checkpointSource('design'),sections:checkpointSections('design')}`, `questionShell(checkpointView('design'))`) },
  { id: 'o-complete', app: 'onboarding', title: '완료', code: ONB('/questions/complete', '', 'questionShell(questionCompleteView())') },
  { id: 'o-loading', app: 'onboarding', title: 'AI 처리', wait: 1500, code: ONB('/questions/brand', '', `questionShell(focusedQuestionView('design'))`, loading(1)) },
  // MAIN 관리 화면
  { id: 'm-home', app: 'main', title: '홈', code: MAIN('/home') },
  { id: 'm-home-empty', app: 'main', title: '홈(빈 상태)', code: MAIN('/home', EMPTY) },
  { id: 'm-work', app: 'main', title: '제작', code: MAIN('/work') },
  { id: 'm-work-empty', app: 'main', title: '제작(빈 상태)', code: MAIN('/work', EMPTY) },
  { id: 'm-library', app: 'main', title: '작업 전체', code: MAIN('/work/library') },
  { id: 'm-new', app: 'main', title: '새 작업', code: MAIN('/work/new') },
  ...[0, 1, 2, 3, 4, 5, 6, 7].map((i) => ({ id: 'm-project-' + i, app: 'main', title: '상세페이지 ' + i + '단계', code: MAIN('/work/projects/project-1', `state.projects[0].focusStep=${i}`) })),
  { id: 'm-exports', app: 'main', title: '결과물', code: MAIN('/work/exports') },
  { id: 'm-exports-empty', app: 'main', title: '결과물(빈 상태)', code: MAIN('/work/exports', EMPTY) },
  ...[0, 1, 2].map((i) => ({ id: 'm-export-' + i, app: 'main', title: '내보내기 ' + i, code: MAIN('/flow/export/result-brand-seed', `state.exportDraft={id:'result-brand-seed',focusStep:${i},format:'HTML',ratio:'1:1',returnTo:'/work/exports'}`) })),
  { id: 'm-products', app: 'main', title: '상품·사진', code: MAIN('/assets/products') },
  { id: 'm-product-0', app: 'main', title: '상품 상세 0', code: MAIN('/assets/products/product-1', 'state.products[0].focusStep=0') },
  { id: 'm-photo-0', app: 'main', title: '사진 상세 0', code: MAIN('/assets/products/product-1/photos/photo-qa', `state.products[0].photos=[{id:'photo-qa',cut:'제품 상세',original:window.DEPTH_WORK_VISUAL,focusStep:0,checks:[true,true,true,true,true]}]`) },
  { id: 'm-publishing', app: 'main', title: '발행', code: MAIN('/work/publishing') },
  { id: 'm-publishing-empty', app: 'main', title: '발행(빈 상태)', code: MAIN('/work/publishing', EMPTY) },
  { id: 'm-calendar', app: 'main', title: '캘린더', code: MAIN('/work/calendar') },
  { id: 'm-messages', app: 'main', title: '단골 문자', code: MAIN('/work/messages') },
  { id: 'm-message-0', app: 'main', title: '소식 상세 0', code: MAIN('/work/messages/message-1', 'state.messages[0].focusStep=0') },
  { id: 'm-approvals', app: 'main', title: '승인함', code: MAIN('/work/approvals') },
  { id: 'm-approvals-empty', app: 'main', title: '승인함(빈 상태)', code: MAIN('/work/approvals', EMPTY) },
  { id: 'm-sales', app: 'main', title: '판매', code: MAIN('/growth/sales') },
  { id: 'm-sales-empty', app: 'main', title: '판매(빈 상태)', code: MAIN('/growth/sales', EMPTY) },
  { id: 'm-customers', app: 'main', title: '고객 반응', code: MAIN('/growth/sales?tab=customer') },
  { id: 'm-report-0', app: 'main', title: '리포트 0', code: MAIN('/growth/report', `state.focusReport={step:0,kind:'sales',period:'all',channel:'통합'}`) },
  { id: 'm-channels', app: 'main', title: '채널 연결', code: MAIN('/settings/channels') },
  { id: 'm-opportunities', app: 'main', title: '기회', code: MAIN('/growth/opportunities') },
  { id: 'm-opportunities-empty', app: 'main', title: '기회(빈 상태)', code: MAIN('/growth/opportunities', EMPTY) },
  { id: 'm-opportunity-0', app: 'main', title: '공고 상세 0', code: MAIN('/growth/opportunities/op-1', 'state.opportunities[0].focusStep=0') },
  { id: 'm-documents', app: 'main', title: '사업 문서', code: MAIN('/growth/documents') },
  { id: 'm-document-new', app: 'main', title: '새 사업 문서', code: MAIN('/growth/documents/new') },
  { id: 'm-workshop', app: 'main', title: '공방', code: MAIN('/workshop') },
  { id: 'm-workshop-empty', app: 'main', title: '공방(빈 상태)', code: MAIN('/workshop', EMPTY) },
  { id: 'm-brand-edit', app: 'main', title: '브랜드 기준 편집', code: MAIN('/brand/document?edit=1', 'state.brand.active=0') },
  { id: 'm-design', app: 'main', title: '디자인 기준', code: MAIN('/brand/design', 'state.design.active=0') },
  { id: 'm-changes', app: 'main', title: '브랜드 이력', code: MAIN('/brand/changes') },
  { id: 'm-profile', app: 'main', title: '공방 프로필', code: MAIN('/account/settings/profile') },
  { id: 'm-billing', app: 'main', title: '요금', code: MAIN('/settings/billing') },
  { id: 'm-support', app: 'main', title: '운영팀 문의', code: MAIN('/help/inquiries') },
  { id: 'm-dlg-settings', app: 'main', title: '설정 대화상자', code: MAIN('/home', '', 'workshop-settings') },
  { id: 'm-dlg-help', app: 'main', title: '도움 대화상자', code: MAIN('/home', '', 'workshop-help') },
  { id: 'm-dlg-notifications', app: 'main', title: '알림', code: MAIN('/home', '', 'notifications') },
  { id: 'm-ai-loading', app: 'main', title: '제작 AI 처리', wait: 1500, code: MAIN('/work/projects/project-1', 'state.projects[0].focusStep=4'), after: `(()=>{job={id:'project-text',token:'qa-main',status:'진행 중',phase:1,started:Date.now(),trace:['입력한 상품 자료를 확인하고 있어요.','구성에 맞춰 문장을 다듬고 있어요.'],copy:['상품의 특징을 정리하고 있어요.','브랜드의 말투로 다듬고 있어요.','본문을 준비하고 있어요.']};renderJob()})()` },
  { id: 'm-nav-open', app: 'main', title: '왼쪽 메뉴 열림', code: MAIN('/home'), hover: true },
]

module.exports = { fixtures }
