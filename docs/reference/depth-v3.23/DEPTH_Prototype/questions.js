'use strict';
// The question workspace and management workspace share records, not navigation.
const questionStages=[['작가님 소개','/questions/about'],['처음 이야기','/questions/start'],['브랜드 정리','/questions/brand'],['상품·사진','/questions/products'],['디자인','/questions/design']];
function isQuestionRoute(path=route){return path.startsWith('/questions/')||path==='/start/brand'}
function questionPhotoComplete(){return state.products.some(p=>p.photos.some(ph=>ph.cut===productCuts[0]&&ph.approved))}
function questionProductReady(){return state.products.some(p=>p.name.trim()&&p.material.trim()&&Number.isFinite(p.price)&&p.price>0)}
function questionFlowComplete(){return state.onboarding.profileDone&&state.onboarding.approved&&state.brand.layers.every(l=>l.approved)&&questionProductReady()&&state.design.items.every(d=>d.approved)&&state.design.complete}
function questionStage(path=route){return path==='/questions/welcome'?-1:path.includes('/complete')?5:path.includes('/design')?4:path.includes('/products')?3:path.includes('/brand')&&path!=='/start/brand'?2:path==='/questions/about'?0:1}
function showQuestionWelcome(){const info=state.preinfo||{};return !state.welcomeSeen&&!state.onboarding.profileDone&&!info.nickname&&!info.field&&!(Number(info.step)>0)&&!state.onboarding.answers.some(value=>String(value||'').trim())}
function questionResume(){if(showQuestionWelcome())return '/questions/welcome';if(!state.onboarding.profileDone)return '/questions/about';if(state.questionReturn?.startsWith('/questions/')&&state.questionReturn!=='/questions/welcome')return state.questionReturn;if(!state.onboarding.approved)return '/questions/start';if(!state.brand.complete)return '/questions/brand';if(!questionProductReady())return '/questions/products';if(!state.design.complete)return '/questions/design';return '/questions/complete'}
function questionWelcomeView(){const wordmark=logo.replace('viewBox="0 0 4537 466"','viewBox="940 0 3597 466"');return `<main class="question-welcome"><div class="question-welcome-splash" aria-hidden="true"><div class="question-welcome-brand">${symbol}${wordmark}</div></div><div class="question-welcome-inner"><h1>작가님의 이야기를<br>브랜드로.</h1><p class="question-welcome-description">작업 이야기를 들려주세요.<br>브랜드와 첫 상품 소개로 정리해 드려요.</p>${btn('작가님 이야기 시작하기','question-welcome-start','','primary')}</div></main>`}
function beginQuestionPreview(){session={id:'preview-questions',preview:true};state=readStore('depth-account:'+session.id,null)||seed(false);state.owner=session.id;state.shop.name||='나의 공방';state.shop.creator||='작가';state.questionMode=true;for(const layer of state.brand.layers){if(!layer.approved&&layer.candidates?.some(c=>c.text?.includes('윗 이야기에서 이어온 기준:')||c.text?.length>500)){layer.candidates=[];layer.selected=null;layer.viewPhase='answer'}}for(let i=0;i<state.design.items.length;i++){const d=state.design.items[i];if(d.brief?.length>200||d.brief?.includes('윗 이야기에서 이어온 기준:'))d.brief=undefined;const old=d.candidates||[];if(old.some(c=>c.reason?.startsWith('반영 요청:')||c.text?.length>350)){if(d.approved){d.candidates=designQuestionChoices(i);if(old[d.selected]&&d.text===old[d.selected].text)d.text=d.candidates[d.selected].text}else{d.candidates=[];d.selected=null;d.viewPhase='answer'}}}writeStore('depth-session',session);persist();setTimeout(hydratePhotos,0)}
const originalGo=go;
go=function(path,restore=false){if(state?.questionMode){if(path==='/start/brand')path='/questions/start';else if(path==='/brand/document')path='/questions/brand';else if(path==='/brand/design')path='/questions/design';else if(path.startsWith('/assets/products'))path=path.replace('/assets/products','/questions/products')}originalGo(path,restore)};
function questionShell(content){const step=questionStage();return `<div class="question-shell" style="--question-stage-column:${Math.min(step+1,5)}"><nav class="question-progress" aria-label="브랜드 준비 과정">${questionStages.map(([title,path],i)=>`<button class="question-stage" aria-label="${i+1}번째 과정: ${title}" data-action="question-stage" data-arg="${i}" ${i===Math.min(step,4)?'aria-current="step"':''}><span class="question-stage-index" aria-hidden="true">${i+1}</span></button>`).join('')}</nav><main>${content}</main></div>`}
function previousAnswers(){const labels=['시작한 이야기','지키는 생각','단골 고객','희망 인상'];return `<details class="question-context"><summary>앞에서 답한 내용 보기</summary><dl class="stack">${labels.map((title,i)=>`<div><dt class="type-caption text-secondary">${title}</dt><dd class="type-small">${esc(state.onboarding.skipped?.[i]?'나중에 답하기로 남겨뒀어요.':state.onboarding.answers[i])}</dd></div>`).join('')}</dl></details>`}
const brandFriendly=['브랜드의 약속','브랜드의 성격','시작한 이야기','고객과 전할 가치','우리 작품을 고를 이유','말투와 문장','눈에 보이는 인상'];
const designFriendly=['색','타이포그래피','이름·로고','사용할 곳','한눈에 보는 스타일'];
const brandQuestions=[
 ['말씀해주신 생각을 브랜드의 약속으로 정리해 볼까요?','앞에서 들려주신 제작 기준을 담아뒀어요. 새로 쓰지 않고, 이 내용으로 방향을 살펴봐도 괜찮아요.'],
 ['작가님이 바라는 인상을 브랜드의 성격으로 풀어볼게요.','앞에서 적어주신 인상을 바탕으로 정리해요. 다른 느낌이 떠오르면 조금만 고쳐주세요.'],
 ['들려주신 시작 이야기를 이렇게 전해보면 어떨까요?','처음 작업을 시작한 계기는 다시 쓰지 않으셔도 돼요. 꼭 남기고 싶은 부분이 있는지만 살펴봐 주세요.'],
 ['말씀해주신 고객에게 어떤 가치를 전하면 좋을까요?','떠올려주신 고객을 기준으로, 작품을 만났을 때 좋은 점을 정리해 볼게요.'],
 ['우리 작품의 어떤 점을 꼭 알아주면 좋을까요?','처음 적어주신 작품·재료 정보를 담아뒀어요. 손이 많이 가는 부분이나 쓰임처럼, 꼭 전하고 싶은 점이 있다면 보태주세요.'],
 ['고객에게는 어떤 말투로 이야기하고 싶으세요?','편안한 말투, 차분한 설명처럼 떠오르는 느낌이면 충분해요. 앞에서 적어주신 말투가 있다면 그대로 이어갈게요.'],
 ['작가님이 바라는 인상을 눈에 보이게 풀어볼게요.','색을 정확히 고를 필요는 없어요. 앞에서 말씀해주신 느낌을 바탕으로 세 가지 방향을 살펴봐요.']
];
function ensureBrandBrief(i){const l=state.brand.layers[i];if(l.brief===undefined){const a=state.onboarding.answers.map((value,index)=>state.onboarding.skipped?.[index]?'':[value,state.onboarding.details?.[index]].filter(v=>v!==undefined&&v!==null&&v!=='').join('\n'));l.brief=[a[1],a[3],a[0],a[2],[state.shop.mainWorks,state.shop.materials].filter(Boolean).join(' · '),state.onboarding.tone||'차분하고 쉬운 존댓말',a[3]][i]||''}return l}
let questionBrandView, questionDesignView;
function brandQuestionChoices(i){
 const brief=(ensureBrandBrief(i).brief||'').trim().replace(/\s+/g,' ').slice(0,100);
 const sets=[
  [['제작의 약속','작품을 만들 때 지키는 기준을 먼저 전합니다.'],['고객과의 약속','고객이 작품을 이해할 수 있게 제작 과정을 설명합니다.'],['오래 지킬 기준','어떤 작품에도 같은 제작 기준을 적용합니다.']],
  [['차분한 성격','차분하게 작품의 이야기를 들려줍니다.'],['가까운 성격','가까운 말로 작업과 사용법을 전합니다.'],['진솔한 성격','과장 없이 작가의 말로 설명합니다.']],
  [['시작의 순간','작업을 시작한 계기부터 이야기합니다.'],['계속한 이유','지금도 작업을 이어가는 이유를 전합니다.'],['처음과 지금','처음의 생각이 지금의 작품으로 이어집니다.']],
  [['고객을 먼저','작품이 필요한 사람에게 쓰임을 설명합니다.'],['사용할 때를 먼저','작품을 만나는 생활 장면을 보여줍니다.'],['관계를 먼저','고객과 이어가고 싶은 관계를 이야기합니다.']],
  [['소재와 기법','소재와 만드는 방식을 먼저 보여줍니다.'],['사용 경험','사용하는 동안 느낄 점을 구체적으로 설명합니다.'],['제작 기준','작품의 형태와 제작 기준을 확인할 수 있게 합니다.']],
  [['간결한 말투','핵심을 짧고 분명하게 말합니다.'],['친근한 말투','편안한 존댓말로 답합니다.'],['작가의 말투','작가가 직접 말하듯 전합니다.']],
  [['여백 있는 인상','여백과 차분한 색으로 작품을 보여줍니다.'],['소재의 인상','재료의 색과 질감을 앞에 둡니다.'],['작품 중심 인상','사진과 간결한 글을 중심에 둡니다.']]
 ];
 return sets[i].map(([title,summary],j)=>({title,summary,text:brief?summary+'\n'+brief:summary,evidence:brief||'',reason:['핵심을 먼저 전하는 방향','사용할 장면을 생각한 방향','만드는 사람의 시선을 담은 방향'][j]}));
}
const designQuestions=[['어떤 색의 조합으로 기억되면 좋을까요?','앞에서 정한 분위기를 색 조합으로 살펴볼게요.'],['어떤 타이포그래피로 읽히면 좋을까요?','글자의 굵기와 간격, 행간을 비교해요.'],['공방 이름이 어떻게 보이면 좋을까요?','이름을 읽기 쉬운 표시로 정리해요.'],['이 브랜드를 어디에서 먼저 보여주고 싶으세요?','필요한 채널에 맞는 판형을 살펴봐요.'],['지금 고른 요소를 어떤 규칙으로 묶을까요?','색과 서체는 유지하고, 여백·간격·모서리 규칙을 비교해요.']];
function ensureDesignBrief(i){const d=state.design.items[i];if(d.brief===undefined)d.brief=['차분하고 작품이 잘 보이는 색 조합','정돈된 SUITE, 본문이 읽기 쉽게',state.shop.name,'인스타그램 피드·스토리, 상품 소개','앞에서 고른 네 요소의 간격과 모서리 규칙'][i]||'';return d}
function designQuestionChoices(i){
 const name=state.shop.name||'작가님의 공방';let choices;
 if(i===0)choices=[
  {title:'차분한 Sage·Forest',text:'주색 #818E88 / 글자 #30302C / 깊은 강조 #000C00 / 면 #FFFFFF',swatches:['#818E88','#30302C','#000C00','#FFFFFF'],reason:'원본 색과 형태가 잘 보이는 조합'},
  {title:'따뜻한 Brown·White',text:'주색 #635043 / 글자 #30302C / 면 #FFFFFF / 보조 #F4F0EC',swatches:['#635043','#30302C','#FFFFFF','#F4F0EC'],reason:'재료의 온기를 살리는 조합'},
  {title:'작품에 집중한 Charcoal',text:'주색 #30302C / 면 #FFFFFF / 선택 #E7ECE9 / 보조 #818E88',swatches:['#30302C','#FFFFFF','#E7ECE9','#818E88'],reason:'사진과 정보를 선명하게 보여주는 조합'}
 ];
 else if(i===1)choices=[
  {title:'단정한 기본형',text:'SUITE 산세리프 · 제목 600 · 본문 400 · 본문 16px · 행간 1.6. 제목은 한 단계 크게, 버튼은 500으로.',typePreview:true,typeFamily:'sans',typeDetail:'SUITE · 제목 600 / 본문 400',reason:'읽기 쉬운 기본 위계'},
  {title:'선명한 강조형',text:'SUITE 산세리프 · 제목 800 · 본문 400 · 본문 16px · 행간 1.5. 제목 대비를 키우고 나머지는 절제.',typePreview:true,typeFamily:'bold',typeDetail:'SUITE · 제목 800 / 본문 400',reason:'제목을 먼저 보여주는 위계'},
  {title:'차분한 세리프형',text:'세리프 제목 · 산세리프 본문. 제목 500 · 본문 400 · 본문 16px · 행간 1.7. 한글 명조 계열 대체 서체 사용.',typePreview:true,typeFamily:'serif',typeDetail:'세리프 제목 500 / SUITE 본문 400',reason:'작품 이야기를 차분하게 전하는 조합'}
 ];
 else if(i===2)choices=[
  {title:'동심원 심벌',text:name+'의 심벌을 세 개의 동심원과 중심 점으로 구성합니다. 이름은 심벌 옆에 별도로 표기합니다.',symbol:'orbit',symbolDetail:'원 세 개와 중심 점',reason:'작은 프로필에서도 형태가 남아요'},
  {title:'겹친 프레임 심벌',text:'같은 중심의 둥근 사각형을 겹쳐 '+name+'의 손작업과 쌓이는 시간을 표현합니다.',symbol:'frame',symbolDetail:'둥근 사각형 세 겹',reason:'라벨과 도장에 쓰기 좋아요'},
  {title:'포개진 원 심벌',text:'원을 세 줄로 포개어 만드는 과정의 층을 표현합니다. 단색에서도 사용할 수 있어요.',symbol:'stack',symbolDetail:'원 세 개의 반복',reason:'작품 태그에 단순하게 적용해요'}
 ];
 else if(i===3)choices=[
  {title:'SNS 먼저',text:'피드 1:1 · 스토리 9:16. 사진 → 제목 → 짧은 설명 순서.',ratioPreview:'피드 1:1 · 스토리 9:16',reason:'짧은 피드와 세로 화면에 맞는 배치'},
  {title:'상품 소개 먼저',text:'상품 대표 사진 1:1 · 상세 설명 연속 영역. 소재·규격·가격·사용 안내 포함.',ratioPreview:'사진 · 정보 · 설명',reason:'상품 상세 정보를 먼저 보여주는 배치'},
  {title:'인쇄와 행사 먼저',text:'소개 카드 A5 · 명함 90×50mm. 수령 일정과 인쇄 사양 확인.',ratioPreview:'소개 카드 · 명함',reason:'인쇄물에서 읽기 쉬운 배치'}
 ];
 else choices=[
  {title:'단정하고 촘촘하게',text:'모서리 8px · 간격 12/20px · 여백 24px. 정보가 많은 영역에 맞는 규칙.',stylePreview:'8|12|24',reason:'작은 화면에서도 간결한 규칙'},
  {title:'균형 있게',text:'모서리 12px · 간격 16/24px · 여백 32px. 글과 이미지에 고르게 적용하는 규칙.',stylePreview:'12|16|32',reason:'정보와 여백을 균형 있게'},
  {title:'넉넉하고 부드럽게',text:'모서리 20px · 간격 20/32px · 여백 40px. 이야기와 작품에 숨 쉴 공간을 주는 규칙.',stylePreview:'20|20|40',reason:'작품과 문장을 여유 있게'}
 ];
 return choices
}
function questionPhotoDetail(productId,photoId,phase='photo'){
 const p=state.products.find(x=>x.id===productId),ph=p?.photos.find(x=>x.id===photoId);
 if(!ph)return page('사진을 찾을 수 없어요.','제품 사진으로 돌아가 주세요.',link('제품 사진','/questions/products/'+productId+'/photos'));
 const b='products.'+state.products.indexOf(p)+'.photos.'+p.photos.indexOf(ph);
 const nav=(backPhase,next,nextPhase)=>`<nav class="question-nav" aria-label="사진 이동">${btn('이전으로','question-photo-step',productId+'|'+photoId+'|'+backPhase,'secondary')}${btn(next,'question-photo-step',productId+'|'+photoId+'|'+nextPhase,'primary')}</nav>`;
 let body='';
 if(phase==='request'&&ph.original){body=`<div class="question-intake-top">${btn('이건 나중에 할게요','question-photo-step',productId+'|'+photoId+'|review','quiet')}</div><div class="question-intro-copy"><h1 class="question-title">사진의 배경이나 빛을 바꿔볼까요?</h1><p class="question-use">원본은 보관해요. 실제 합성 이미지는 이미지 서비스 연결 후 확인할 수 있어요.</p></div>${field('바꾸고 싶은 분위기',''+b+'.prompt','textarea','',{placeholder:'예: 밝은 배경에 자연스러운 그림자'})}<div class="question-tools">${btn('배경 분리 요청','photo-cutout',productId+'|'+photoId,'secondary')}${btn('AI 합성 요청안 3개 보기','photo-compose',productId+'|'+photoId,'secondary')}</div>${ph.candidates?.length?`<p class="type-small">아래는 이미지가 아닌 합성 요청안이에요.</p>${questionChoices(ph.candidates,ph.selected,'photo-select')}`:''}${nav('photo','원본 검수로','review')}`}
 else if(phase==='review'&&ph.original){body=`<div class="question-intro-copy"><h1 class="question-title">원본 사진을 확인해 볼까요?</h1><p class="question-use">형태와 색이 실제 작품과 같은지 확인해 주세요.</p></div><div class="photo-box"><img src="${esc(ph.original)}" alt="올린 제품 사진"></div><div class="question-photo-checks">${['형태·비율','문양','고유 색상','디테일','빛·그림자·경계'].map((n,i)=>check(n+'을 원본과 비교했습니다.',b+'.checks.'+i,ph.checks?.[i])).join('')}</div><div class="question-tools">${btn('검수한 원본 저장','photo-approve',productId+'|'+photoId,'primary')}</div>${nav('request','다른 사진 보기','list')}`}
 else{body=`<div class="question-intro-copy"><h1 class="question-title">올린 사진을 확인해 볼까요?</h1><p class="question-use">지금 가진 제품 사진을 올려주세요. 사진은 언제든 바꿀 수 있어요.</p></div>${ph.original?`<div class="photo-box"><img src="${esc(ph.original)}" alt="올린 제품 사진"></div>`:''}<label class="upload-zone question-upload"><strong class="type-ui">${ph.original?'이 사진 바꾸기':'제품 사진 선택'}</strong><span class="type-small">JPG·PNG·WebP · 최대 5MB</span><input type="file" accept="image/jpeg,image/png,image/webp" data-upload="photo" data-arg="${productId}|${photoId}"></label><nav class="question-nav" aria-label="사진 이동">${btn('사진 목록으로','question-photo-list',productId,'secondary')}${ph.original?btn('사진 작업으로','question-photo-step',productId+'|'+photoId+'|request','primary'):''}</nav>`}
 return page('','',`<div class="question-task"><div class="question-topline"><span class="question-topline-label">제품 사진</span></div><section class="question-surface">${body}</section></div>`)
}
function questionProductsView(path){const parts=path.split('/'),id=parts[3];if(parts[4]==='photos'&&parts[5])return questionPhotoDetail(id,parts[5],parts[6]||'photo');if(!id){return page('','',`<div class="question-task"><div class="question-topline"><span class="question-topline-label">상품 · 시작</span></div><section class="question-surface"><h1 class="question-title">어떤 작품을 먼저 소개할까요?</h1><p class="question-use">이름·소재·가격부터 정리해요. 사진은 나중에 올려도 됩니다.</p>${state.products.length?`<div class="question-photo-list">${state.products.map(p=>`<div class="question-photo-row"><strong>${esc(p.name||'이름 없는 상품')}</strong>${link('상품 이어서 준비','/questions/products/'+p.id)}</div>`).join('')}</div>`:''}<div class="question-tools">${btn('새 상품 준비하기','product-new','','primary')}</div></section></div>`)}const p=state.products.find(p=>p.id===id);if(!p)return questionProductsView('/questions/products');const base='products.'+state.products.indexOf(p);if(parts[4]==='details'){
 const detailIndex=Math.max(0,Math.min(2,Number(parts[5])||0)),details=[
  {title:'작품의 크기는 어느 정도인가요?',use:'정확한 수치가 없다면 비워두셔도 괜찮아요.',input:field('규격·크기',base+'.size','text','',{placeholder:'예: 손목 둘레에 맞춰 조절 가능'})},
  {title:'어떤 방식으로 만드시나요?',use:'제작 과정을 짧게 적어주셔도 좋아요.',input:field('제작 방식',base+'.method','textarea','',{placeholder:'예: 칠보 유약을 올리고 구워 완성해요.'})},
  {title:'작품을 한마디로 소개한다면요?',use:'이 설명은 뒤에서도 다시 바꿀 수 있어요.',input:field('상품 설명',base+'.description','textarea','',{placeholder:'작품의 특징이나 쓰임을 적어주세요.'})}
 ];const detail=details[detailIndex];
 return page('','',`<div class="question-task"><div class="question-topline"><span class="question-topline-label"><span>상품·사진</span><small>${detailIndex+2} / 5</small></span></div><section class="question-surface"><div class="question-intake-top">${btn('이건 나중에 적을게요','question-product-detail-skip',id,'quiet')}</div><div class="question-intro-copy"><h1 class="question-title">${detail.title}</h1><p class="question-use">${detail.use}</p></div><div class="question-product-form">${detail.input}</div><nav class="question-nav" aria-label="질문 이동">${btn('이전으로','question-product-detail-back',id,'secondary')}${btn(detailIndex===2?'제품 사진으로':'다음으로','question-product-detail-next',id,'primary')}</nav></section></div>`)};if(parts[4]==='photos'){const uploaded=p.photos.filter(ph=>ph.original);return page('','',`<div class="question-task"><div class="question-topline"><span class="question-topline-label"><span>상품·사진</span><small>5 / 5</small></span></div><section class="question-surface"><div class="question-intro-copy"><h1 class="question-title">지금 있는 제품 사진을 올려주세요.</h1><p class="question-use">지금 가진 사진을 한 번에 올려주세요. 아직 없다면 다음으로 넘어가도 돼요.</p></div><div class="question-photo-step"><label class="upload-zone question-upload"><strong class="type-ui">${uploaded.length?'사진 더 올리기':'제품 사진 올리기'}</strong><span class="type-small">최대 5장 · JPG, PNG, WebP · 장당 5MB</span><input type="file" accept="image/jpeg,image/png,image/webp" data-upload="product-photos" data-arg="${id}" multiple></label>${uploaded.length?`<div class="question-uploaded">${uploaded.map(ph=>`<button type="button" class="question-uploaded-item" data-action="photo-open" data-arg="${id}|${ph.cut}"><img src="${esc(ph.original)}" alt="${esc(ph.cut)} 원본"><span>${esc(ph.filename||'제품 사진')}</span></button>`).join('')}</div>`:''}<details class="question-more"><summary>사진을 더 찍는다면</summary><p class="type-small text-secondary">정면·윗면·옆면·45도·디테일처럼 작품의 다른 면을 보여주면 좋아요. 지금 모두 준비할 필요는 없어요.</p></details></div>${questionNav('question-product-photo-back','디자인으로 이어가기','photo-finish',id)}</section></div>`)}return page('','',`<div class="question-task"><div class="question-topline"><span class="question-topline-label"><span>상품·사진</span><small>1 / 5</small></span></div><section class="question-surface"><div class="question-intro-copy"><h1 class="question-title">이 브랜드의 어떤 작품을 소개할까요?</h1><p class="question-use">상품의 이름·소재·가격을 알려주세요. 나머지는 필요할 때 덧붙일 수 있어요.</p></div><div class="question-product-form">${field('상품 이름',base+'.name','text','',{placeholder:'예: 칠보 팔찌'})}${field('소재',base+'.material','text','',{placeholder:'예: 순동 칠보와 끈'})}<div class="question-price">${field('판매 가격 (원)',base+'.price','number','',{placeholder:'예: 38000'})}<label class="type-small text-secondary" for="question-price-range">대략적인 가격 가늠하기</label><input id="question-price-range" type="range" min="0" max="300000" step="1000" value="${Math.min(300000,Math.max(0,p.price||0))}" data-price-range="${base}.price"><output class="question-price-output" for="question-price-range" data-price-output>${p.price?money(p.price)+'원':'가격을 정해 주세요'}</output></div></div>${questionNav('question-product-back','다음으로','question-product-save-next',id)}</section></div>`)}
function questionCompleteView(){const photoReady=state.products.some(p=>p.photos?.some(ph=>ph.original));return page('','',`<section class="question-finish"><div class="question-check" aria-hidden="true">✓</div><h1>브랜드를 사용할 준비가 되었어요.</h1><p class="question-finish-lead">질문에서 정한 기준과 자료는 관리 화면에서도 그대로 이어집니다.</p><ol class="question-finish-list"><li><span class="question-finish-index">01</span><div><h2>브랜드 문서</h2><p>일곱 가지 기준으로 정리한 문장과 말투</p></div></li><li><span class="question-finish-index">02</span><div><h2>상품·사진</h2><p>${state.products.length}개 상품 · ${photoReady?'제품 사진 등록됨':'사진은 나중에 추가할 수 있어요'}</p></div></li><li><span class="question-finish-index">03</span><div><h2>디자인 시스템</h2><p>색·타이포그래피·심벌·판형·스타일 기준</p></div></li></ol><div class="question-finish-actions">${btn('견본 확인','design-sample')}${btn('브랜드 문서 내보내기','brand-export')}${btn('관리 화면으로 이동','mode-management','','primary')}</div></section>`)}
const originalRenderView=renderView;
function normalizeQuestionPath(path){if(!isQuestionRoute(path))return path;if(path==='/questions/welcome'||showQuestionWelcome())return '/questions/welcome';const step=questionStage(path);if(step>0&&!state.onboarding.profileDone)return '/questions/about';if(step>1&&!state.onboarding.approved)return '/questions/start';if(step>2&&!state.brand.layers.every(l=>l.approved))return '/questions/brand';if(step>3&&!questionProductReady())return '/questions/products';if(step>4&&!questionFlowComplete())return '/questions/design';return path}
renderView=function(){let path=route.split('?')[0];if(isQuestionRoute(path)){path=normalizeQuestionPath(path);route=path;state.questionMode=true;if(path==='/questions/welcome')return questionWelcomeView();state.questionReturn=path;const content=path==='/questions/about'?questionAboutView():path==='/questions/start'||path==='/start/brand'?onboardingView():path==='/questions/brand'?questionBrandView():path.startsWith('/questions/products')?questionProductsView(path):path==='/questions/design'?questionDesignView():questionCompleteView();return questionShell(content)}state.questionMode=false;return originalRenderView()};
const originalShell=shell;
shell=function(content){return originalShell(content).replace('<main class="app-main">',`<main class="app-main"><div class="management-modebar"><div class="status-line">${badge('관리 화면')}<span class="type-small text-secondary">자료·작업·성과를 관리해요.</span></div>${btn('브랜드 질문 이어하기','mode-questions','','secondary')}</div>`)};
function rememberQuestionPosition(){state.questionReturn=route.split('?')[0];state.questionPosition={brand:state.brand.active,design:state.design.active,onboarding:state.onboarding.step}}
function restoreQuestionPosition(){const q=state.questionPosition;if(q){state.brand.active=q.brand;state.design.active=q.design;state.onboarding.step=q.onboarding}}
act('mode-management',()=>{if(isQuestionRoute()&&!questionFlowComplete()){notify('문답을 모두 마치면 관리 화면으로 이동할 수 있어요.');return}if(isQuestionRoute())rememberQuestionPosition();state.questionMode=false;persist();originalGo('/home')});
act('mode-questions',()=>{restoreQuestionPosition();state.questionMode=true;go(questionResume())});
act('question-welcome-start',()=>{state.welcomeSeen=true;persist();go('/questions/about')});
act('question-stage',n=>{const i=Number(n);if(i>0&&!ensure(state.onboarding.profileDone,'먼저 작가님 이름과 작업 분야를 알려주세요.'))return;if(i>1&&!ensure(state.onboarding.approved,'처음 나눈 이야기의 방향을 먼저 골라주세요.'))return;if(i>2&&!ensure(state.brand.layers.every(l=>l.approved),'브랜드 이야기를 한 영역씩 마저 정리해 주세요.'))return;if(i>3&&!ensure(questionProductReady(),'상품 이름·소재·가격을 먼저 정리해 주세요. 사진은 나중에 올려도 돼요.'))return;go(questionStages[i][1])});
act('question-brand-prev',()=>{if(state.brand.active>0)state.brand.active--;else go('/questions/start')});
act('question-brand-layer',n=>{const i=Number(n);if(i>state.brand.active&&!ensure(state.brand.layers.slice(0,i).every(l=>l.approved),'앞의 영역부터 확정해 주세요.'))return;state.brand.active=i});
act('question-brand-next',()=>{actions['brand-approve']();if(!state.brand.layers[state.brand.active].approved)return;state.brand.lastApproved=state.brand.active;persist();if(state.brand.active<6)state.brand.active++;else actions['brand-finish']()});
act('question-manage-brand',()=>{rememberQuestionPosition();state.questionMode=false;originalGo('/brand/document')});
act('question-product-back',()=>go('/questions/products'));
act('question-product-save-next',id=>{actions['product-save'](id);const p=state.products.find(x=>x.id===id);if(p?.name.trim()&&p.material.trim()&&Number.isFinite(p.price)&&p.price>0)go('/questions/products/'+id+'/details')});
act('question-product-detail-back',id=>{const n=Math.max(0,Math.min(2,Number(route.split('/')[5])||0));go(n?'/questions/products/'+id+'/details/'+(n-1):'/questions/products/'+id)});
act('question-product-detail-next',id=>{const n=Math.max(0,Math.min(2,Number(route.split('/')[5])||0));go(n===2?'/questions/products/'+id+'/photos':'/questions/products/'+id+'/details/'+(n+1))});
act('question-product-detail-skip',id=>actions['question-product-detail-next'](id));
act('question-product-photo-back',id=>go('/questions/products/'+id+'/details/2'));
act('question-photo-list',id=>{const pid=id||route.split('/')[3];go('/questions/products/'+pid+'/photos')});
act('question-photo-step',arg=>{const[id,cut,phase]=arg.split('|');go(phase==='list'?'/questions/products/'+id+'/photos':'/questions/products/'+id+'/photos/'+cut+(phase==='photo'?'':'/'+phase))});
act('question-product-next',id=>{actions['product-save'](id);const p=state.products.find(p=>p.id===id);if(!p.name.trim()||!p.material.trim()||!Number.isFinite(p.price)||p.price<=0)return;const cut=productCuts.find(c=>!p.photos.some(ph=>ph.cut===c&&ph.approved));if(cut)actions['photo-open'](id+'|'+cut);else actions['photo-finish'](id)});
act('question-design-prev',()=>{if(state.design.active>0)state.design.active--;else go('/questions/products')});
act('question-design-layer',n=>{const i=Number(n);if(i>state.design.active&&!ensure(state.design.items.slice(0,i).every(d=>d.approved),'앞의 항목부터 확정해 주세요.'))return;state.design.active=i});
act('question-design-next',()=>{actions['design-approve']();if(!state.design.items[state.design.active].approved)return;if(state.design.active<4)state.design.active++;else actions['design-save']()});
const baseOnboardSave=actions['onboard-save'];
actions['onboard-save']=()=>{const o=state.onboarding;if(!o.draft.trim()||o.selected===null){baseOnboardSave();return}if(o.changedSinceApproval){state.brand.layers.forEach(l=>l.approved=false);state.brand.complete=false;state.design.items.forEach(d=>d.approved=false);state.design.complete=false;o.changedSinceApproval=false}if(isQuestionRoute()){state.brand.introSeen=false;state.brand.introPage=0}baseOnboardSave();if(o.approved){const last=state.results.filter(r=>r.source==='brand-first-document').at(-1);addResult({id:'brand-first-document',title:(state.shop.name||'우리 공방')+' 첫 브랜드 문서',type:'브랜드 문서',text:o.draft,version:last&&last.text!==o.draft?last.version+1:last?.version||1},'브랜드 문서')}};
const baseBrandFinish=actions['brand-finish'],baseDesignSave=actions['design-save'],baseBrandGenerate=actions['brand-generate'],baseDesignGenerate=actions['design-generate'];
actions['brand-finish']=()=>{const inQuestions=isQuestionRoute();if(state.brand.layers.every(l=>l.approved)){const text=state.brand.layers.map(l=>l.name+'\n'+l.text).join('\n\n'),last=state.results.filter(r=>r.source==='brand-document').at(-1);if(last&&last.text!==text)state.brand.version++}baseBrandFinish();if(inQuestions&&state.brand.layers.every(l=>l.approved)&&!state.products.length)actions['product-new']()};
actions['design-save']=()=>{if(!state.design.items.every(d=>d.approved)){notify('디자인 다섯 항목을 모두 확정해 주세요.');return}if(isQuestionRoute()&&!ensure(state.brand.layers.every(l=>l.approved)&&questionProductReady(),'브랜드 기준과 상품 정보를 먼저 마쳐 주세요.'))return;baseDesignSave();if(isQuestionRoute()&&state.design.complete)go('/questions/complete')};
actions['brand-generate']=()=>{if(!isQuestionRoute())return baseBrandGenerate();const i=state.brand.active,l=ensureBrandBrief(i);bindJob('brand-layer','브랜드 '+l.name+' 제안',()=>brandQuestionChoices(i),c=>{l.candidates=c;l.selected=null;l.approved=false;state.brand.complete=false},'B2-0'+(i+1))};
actions['design-generate']=()=>{if(!isQuestionRoute())return baseDesignGenerate();const i=state.design.active,d=ensureDesignBrief(i);bindJob('design','디자인 시안 제안',()=>designQuestionChoices(i),c=>{d.candidates=c;d.selected=null;d.approved=false;state.design.complete=false},i===4?'B3-05.a B3-05.b':'B3-0'+(i+1))};
actions['logout']=()=>{closePanel();state.questionMode=true;go('/questions/start')};
const baseAccount=actions['account'];actions['account']=()=>{baseAccount();$('#panel').innerHTML=$('#panel').innerHTML.replace('로그아웃','질문으로 돌아가기')};
function ensureIntake(){state.preinfo||={step:0,nickname:state.shop.creator&&state.shop.creator!=='작가'?state.shop.creator:'',brand:state.shop.name&&state.shop.name!=='나의 공방'?state.shop.name:'',field:'',career:'',region:state.shop.region||'',mainWorks:'',materials:'',reference:''};state.onboarding.details||={};if(state.onboarding.extra){const index=Math.min(state.onboarding.step||0,4);state.onboarding.details[index]||=state.onboarding.extra;state.onboarding.extra=''}return state.preinfo}
function careerRange(){const career=String(ensureIntake().career||''),raw=Number(career.match(/^(\d+)\s*년/)?.[1]||0),years=raw>=1900&&raw<=new Date().getFullYear()?new Date().getFullYear()-raw:raw,max=Math.max(40,Math.ceil(years/10)*10),atEnd=years>=max;return `<div class="question-goal"><label class="question-goal-label" for="question-career-range">활동 기간 <output data-career-output for="question-career-range" aria-live="polite">${years?years+'년'+(atEnd?'+':''):esc(career||'아직 정하지 않았어요')}</output></label><input class="question-goal-range" id="question-career-range" type="range" min="0" max="${max}" step="1" value="${Math.min(years,max)}" data-career-range aria-describedby="question-career-hint"><div class="question-goal-scale"><span>0년</span><span>${Math.round(max/2)}년</span><span>${max}년+</span></div><p class="question-hint" id="question-career-hint">대략적인 기간이면 충분해요. 아직 모르겠다면 다음으로 넘어가셔도 돼요.</p></div>`}
function questionAboutView(){
 const info=ensureIntake(),step=Math.max(0,Math.min(6,Number(info.step)||0)),first=step===0;
 const optional=[
  {title:'주로 어떤 작품을 만드시나요?',use:'대표 작품이나 자주 만드는 것부터 들려주세요.',body:field('만드는 작품','preinfo.mainWorks','textarea','',{placeholder:'예: 칠보 팔찌와 작은 장신구'})},
  {title:'자주 쓰는 재료나 기법이 있나요?',use:'생각나는 것만 알려주셔도 좋아요.',body:field('재료와 기법','preinfo.materials','text','',{placeholder:'예: 순동 위에 칠보 유약을 올려 구워요.'})},
  {title:'공방이나 브랜드 이름이 있나요?',use:'없다면 적지 않고 다음으로 넘어가셔도 돼요.',body:field('공방·브랜드 이름','preinfo.brand','text','',{placeholder:'이름이 있다면 적어주세요.'})},
  {title:'작업을 시작한 지 얼마나 되셨나요?',use:'정확하지 않아도 괜찮아요. 대략적인 기간을 골라주세요.',body:careerRange()},
  {title:'주로 어디에서 작업하시나요?',use:'지도에서 지역을 누르고, 더 자세한 곳을 골라주세요.',body:workshopRegionMap(info)},
  {title:'작품을 더 볼 수 있는 곳이 있나요?',use:'없다면 비워두고 다음으로 가셔도 돼요.',body:field('홈페이지 또는 SNS','preinfo.reference','text','',{placeholder:'링크 또는 계정명'})}
 ];
 const current=optional[step-1],body=first?`${field('어떻게 불러드릴까요?','preinfo.nickname','text','작가명이나 편한 호칭을 알려주세요.',{placeholder:'예: 남성숙'})}${field('주로 어떤 작업을 하시나요?','preinfo.field','text','한 가지 분야로 딱 정하지 않으셔도 괜찮아요.',{placeholder:'예: 칠보 공예'})}`:current.body;
 const nextLabel=first?'작품 이야기로':step===6?'브랜드 이야기 시작하기':'다음으로';
 return page('','',`<div class="intro-workspace"><div class="question-topline"><span class="question-topline-label"><span>작가님 소개</span><small>${step+1} / 7</small></span></div><section class="question-surface${step===5?' question-region-surface':''}"><div class="question-intake-top">${first?'':btn('이건 나중에 적을게요','intake-skip','','quiet')}</div><div class="question-intro-copy"><h1 class="question-title">${first?'어떤 이름으로, 어떤 작업을 하고 계신가요?':current.title}</h1><p class="question-use">${first?'이름과 작업 분야만 알려주세요.':current.use}</p></div><div class="intro-fields">${body}</div><nav class="question-intake-actions" aria-label="소개 이동">${first?'':btn('이전으로','intake-prev','','secondary')}${btn(nextLabel,step===6?'intake-save':'intake-next','','primary')}</nav></section></div>`)
}
act('intake-next',()=>{const i=ensureIntake();if(i.step===0&&!validation([['preinfo.nickname',i.nickname.trim()?'':'편하게 부를 이름을 알려주세요.'],['preinfo.field',i.field.trim()?'':'어떤 작업을 하시는지 짧게 알려주세요.']]))return;i.step=Math.min(6,i.step+1)});
act('intake-prev',()=>{const i=ensureIntake();i.step=Math.max(0,i.step-1)});
act('intake-skip',()=>{const i=ensureIntake();if(i.step>=6)actions['intake-save']();else i.step++});
act('workshop-province',code=>{const info=ensureIntake();if(!workshopRegions[code])return;info.provinceCode=code;info.region=''});
act('workshop-city',value=>{const [code,city]=value.split('|'),region=workshopRegions[code];if(!region||!region[1].split(' ').includes(city))return;const info=ensureIntake();info.provinceCode=code;info.region=region[0]+' '+city});
act('intake-save',()=>{const i=ensureIntake();if(!i.nickname.trim()||!i.field.trim()){i.step=0;notify('이름과 작업 분야부터 알려주세요.');return}Object.assign(state.shop,{creator:i.nickname.trim(),name:i.brand.trim()||i.nickname.trim()+' 작가의 작업실',field:i.field.trim(),career:i.career.trim(),region:i.region.trim(),mainWorks:i.mainWorks.trim(),materials:i.materials.trim(),reference:i.reference.trim()});const firstVisit=!state.onboarding.profileDone;state.onboarding.profileDone=true;if(firstVisit)state.onboarding.step=0;mark('A-08 COM-01 COM-08');go('/questions/start')});
act('question-story-detail',()=>{const o=state.onboarding,v=o.answers[o.step],valid=o.step===4?Number(v)>0&&Number.isInteger(Number(v)):String(v||'').trim().length>=5;if(!valid){notify(o.step===4?'슬라이더에서 목표 수량을 골라주세요.':'작가님의 생각을 한 문장만 들려주세요.');return}o.storyPane='detail'});
act('question-story-summary',()=>{const o=state.onboarding;o.storyPane='summary';o.summary='';actions['onboard-summary']()});
act('question-story-next',()=>{const o=state.onboarding,before=o.step;actions['onboard-next']();if(o.step!==before||job?.id==='brand-drafts')o.storyPane='answer'});
act('question-skip',()=>{const o=state.onboarding;if(o.step>=5)return;o.skipped||={};o.skipped[o.step]=true;o.summary='';o.followup='';o.storyPane='answer';if(o.step<4){o.step++;persist();return}state.shop.goal=0;bindJob('brand-drafts','브랜드 초안 3안',()=>templateChoices('브랜드 첫 초안'),choices=>{o.candidates=choices;o.step=5},'B1-05.a B1-06')});
const baseOnboardNext=actions['onboard-next'];actions['onboard-next']=()=>{const step=state.onboarding.step;baseOnboardNext();if(state.onboarding.step!==step||job?.id==='brand-drafts'){state.onboarding.skipped||={};delete state.onboarding.skipped[step];persist()}};
const baseOnboardPrev=actions['onboard-prev'];actions['onboard-prev']=()=>{const o=state.onboarding;if(isQuestionRoute()&&o.step<5&&o.storyPane==='summary'){o.storyPane='detail';return}if(isQuestionRoute()&&o.step<5&&o.storyPane==='detail'){o.storyPane='answer';return}if(isQuestionRoute()&&o.step===0){go('/questions/about');ensureIntake().step=6}else{baseOnboardPrev();o.storyPane='answer'}};
const baseProductNew=actions['product-new'];actions['product-new']=()=>{baseProductNew();const product=state.products.at(-1);if(isQuestionRoute()||state.questionMode){product.name=(state.shop.mainWorks||'').split(/[,\n]/)[0].trim()||product.name;product.material=state.shop.materials||''}};

beginQuestionPreview();

const ordinaryChoices=templateChoices;
templateChoices=function(topic,context=''){
 if(topic!=='브랜드 첫 초안')return ordinaryChoices(topic,context);
 const a=state.onboarding.answers.map((value,index)=>state.onboarding.skipped?.[index]?'':[value,state.onboarding.details?.[index]].filter(Boolean).join('\n').trim()),shop=state.shop.name||'우리 공방';
 const known=i=>a[i]?a[i].slice(0,100):'';
 return [
  {title:'시작한 이유를 먼저',text:a[0]?`${shop}의 시작: ${known(0)}`:'작업을 시작한 이야기를 중심으로 소개해요.',reason:'작가의 출발점부터 전하기',evidence:a[0]||''},
  {title:'만나는 사람을 먼저',text:a[2]?`${shop}가 만날 사람: ${known(2)}`:'이 작품을 만나는 사람과 장면을 중심으로 소개해요.',reason:'고객이 작품을 만나는 장면부터 전하기',evidence:a[2]||''},
  {title:'지키는 기준을 먼저',text:a[1]?`${shop}가 지킬 기준: ${known(1)}`:'작품을 만들며 지키고 싶은 기준부터 소개해요.',reason:'제작의 약속부터 전하기',evidence:a[1]||''}
 ]
};
