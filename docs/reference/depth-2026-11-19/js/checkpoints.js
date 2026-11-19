'use strict';
// A checkpoint is a reviewable document made only from the answers on that stage.
const checkpointKeys=['about','start','brand','products','design'];
const checkpointMeta={
 about:{stage:0,label:'작가님 소개',title:'작가님은 이런 작업을 하시네요.',next:'처음 이야기로',back:'작가 정보 다시 보기',nextPath:'/questions/start',backPath:'/questions/about'},
 start:{stage:1,label:'처음 이야기',title:'작가님의 이야기를 이렇게 이해했어요.',next:'브랜드 정리로',back:'이야기 다시 보기',nextPath:'/questions/brand',backPath:'/questions/start'},
 brand:{stage:2,label:'브랜드 정리',title:'작가님의 브랜드를 정리하면 다음과 같아요.',next:'상품 이야기로',back:'브랜드 다시 보기',nextPath:'/questions/products',backPath:'/questions/brand'},
 products:{stage:3,label:'상품·사진',title:'첫 상품을 이렇게 소개할 수 있겠네요.',next:'디자인으로',back:'상품 다시 보기',nextPath:'/questions/design',backPath:'/questions/products'},
 design:{stage:4,label:'디자인',title:'작가님의 브랜드 기준이 모였어요.',next:'완료 화면으로',back:'디자인 다시 보기',nextPath:'/questions/complete',backPath:'/questions/design'}
};
function checkpointRecord(key){state.questionCheckpoints||={};return state.questionCheckpoints[key]||null}
function checkpointSource(key){const s=state.shop,o=state.onboarding,p=state.products[0];const data={
 about:[s.creator,s.field,s.mainWorks,s.materials,state.preinfo?.brand,s.career,s.region,s.reference],
 start:[o.answers,o.details,o.skipped,o.draft],
 brand:state.brand.layers.map(l=>[l.name,l.text,l.approved]),
 products:p?[p.id,p.name,p.material,p.price,p.size,p.method,p.description,p.photos?.filter(ph=>ph.original).map(ph=>[ph.id,ph.filename,ph.cut])]:[],
 design:state.design.items.map(d=>[d.name,d.selected,d.text,d.approved])
};return JSON.stringify(data[key])}
function checkpointAccepted(key){const c=checkpointRecord(key);return !!c?.accepted&&c.signature===checkpointSource(key)}
function checkpointReady(key){const n=checkpointKeys.indexOf(key);if(n<0||checkpointKeys.slice(0,n).some(previous=>!checkpointAccepted(previous)))return false;return key==='about'?!!state.onboarding.profileDone:key==='start'?!!state.onboarding.approved:key==='brand'?state.brand.layers.every(l=>l.approved):key==='products'?questionProductReady():!!state.design.complete}
function checkpointSections(key){const s=state.shop,o=state.onboarding,p=state.products[0],missing='아직 적지 않으셨어요.';
 if(key==='about')return [
  ['작가님과 작업',`작가님: ${s.creator||missing}\n작업 분야: ${s.field||missing}\n주요 작품: ${s.mainWorks||missing}`],
  ['재료와 활동',`재료·기법: ${s.materials||missing}\n작업 기간: ${s.career||missing}`],
  ['공방과 작업 장소',`공방·브랜드: ${state.preinfo?.brand||'아직 정하지 않으셨어요.'}\n작업 지역: ${s.region||missing}`]
 ];
 if(key==='start'){const names=['시작한 계기','지키는 생각','떠올린 고객','바라는 인상','이번 달 목표'];return [
  ['작가님이 들려주신 이야기',names.map((name,i)=>`${name}: ${o.skipped?.[i]?'나중에 답하기':o.answers[i]||missing}`).join('\n')],
  ['함께 고른 첫 방향',o.draft||missing]
 ];}
 if(key==='brand')return [
  ['브랜드의 중심',state.brand.layers.slice(0,3).map(l=>`${l.name}: ${l.text||missing}`).join('\n')],
  ['고객과 작품',state.brand.layers.slice(3,5).map(l=>`${l.name}: ${l.text||missing}`).join('\n')],
  ['말과 이미지의 기준',state.brand.layers.slice(5,7).map(l=>`${l.name}: ${l.text||missing}`).join('\n')]
 ];
 if(key==='products')return [
  ['첫 상품',`${p?.name||missing} · ${p?.material||missing} · ${p?.price?Number(p.price).toLocaleString('ko-KR')+'원':missing}`],
  ['제작과 소개',[p?.size&&`크기: ${p.size}`,p?.method&&`만드는 방식: ${p.method}`,p?.description&&`소개: ${p.description}`].filter(Boolean).join('\n')||'상세 설명은 나중에 보태셔도 돼요.'],
  ['사진',`${p?.photos?.filter(ph=>ph.original).length||0}장 등록했어요.${p?.photos?.some(ph=>ph.original)?' 원본 사진을 기준으로 확인해 주세요.':' 사진은 나중에 올려도 돼요.'}`]
 ];
 return [['선택한 시각 기준',state.design.items.map((d,i)=>`${designFriendly[i]}: ${d.candidates?.[d.selected]?.title||d.text||missing}`).join('\n')],['다음에 쓸 곳','정한 색과 타이포그래피, 이름 표시와 판형을 상품 소개와 게시물에 다시 사용할 수 있어요.']]
}
const checkpointPending=new Map();
function openCheckpoint(key){const meta=checkpointMeta[key];if(!meta)return;const signature=checkpointSource(key),old=checkpointRecord(key);state.questionCheckpoints[key]=old?.signature===signature?old:{signature,sections:[],text:'',accepted:false};go('/questions/checkpoint/'+key)}
function checkpointView(key){const meta=checkpointMeta[key],c=checkpointRecord(key);if(!meta)return page('정리 문서를 찾지 못했어요.','','');const ready=c?.signature===checkpointSource(key)&&c.sections?.length;return page('','',`<div class="question-task"><div class="question-topline"><span class="question-topline-label"><span>${meta.label}</span><small>정리 · ${meta.stage+1} / 5</small></span></div><section class="question-surface question-checkpoint" data-computation-result tabindex="-1"><div class="question-intro-copy"><p class="question-checkpoint-eyebrow">${meta.label} · AI 정리</p><h1 class="question-title">${ready?meta.title:'지금까지의 내용을 정리하고 있어요.'}</h1><p class="question-use">${ready?'들려주신 내용을 한눈에 살펴보세요.':'잠시만 기다려주세요. 다음 단계에서 다시 쓸 내용을 모으고 있어요.'}</p></div>${ready?`<div class="question-checkpoint-document">${c.sections.map(([heading,value])=>`<section><h2>${esc(heading)}</h2><p>${esc(value)}</p></section>`).join('')}</div>`:`<p class="question-hint question-checkpoint-empty" role="status">답변을 확인하고 있어요.</p>`}<nav class="question-nav" aria-label="단계 정리 이동">${btn(meta.back,'checkpoint-back',key,'secondary')}${ready?btn(meta.next,'checkpoint-accept',key,'primary'):''}</nav></section></div>`)}
const checkpointRenderView=renderView;
renderView=function(){const key=route.match(/^\/questions\/checkpoint\/(about|start|brand|products|design)$/)?.[1];if(key){if(!checkpointReady(key)){const previous=checkpointKeys.slice(0,checkpointKeys.indexOf(key)).find(item=>!checkpointAccepted(item));route=previous?'/questions/checkpoint/'+previous:checkpointMeta[key].backPath;return renderView()}state.questionMode=true;state.questionReturn=route;const signature=checkpointSource(key);let c=checkpointRecord(key);if(!c||c.signature!==signature){state.questionCheckpoints||={};state.questionCheckpoints[key]=c={signature,sections:[],text:'',accepted:false}}if(!c.sections.length&&!job&&checkpointPending.get(key)!==c){checkpointPending.set(key,c);queueMicrotask(()=>{if(route==='/questions/checkpoint/'+key&&!job&&checkpointRecord(key)===c)actions['checkpoint-generate'](key);else if(checkpointPending.get(key)===c)checkpointPending.delete(key)})}return questionShell(checkpointView(key))}if(isQuestionRoute(route)){const target=normalizeQuestionPath(route);if(target.startsWith('/questions/checkpoint/')){route=target;return renderView()}}return checkpointRenderView()};
const checkpointQuestionStage=questionStage;
questionStage=function(path=route){const key=path.match(/^\/questions\/checkpoint\/(about|start|brand|products|design)$/)?.[1];return key?checkpointMeta[key].stage:checkpointQuestionStage(path)};
const checkpointNormalize=normalizeQuestionPath;
normalizeQuestionPath=function(path){if(path.startsWith('/questions/checkpoint/'))return path;const step=questionStage(path);for(const key of checkpointKeys){const meta=checkpointMeta[key];if(meta.stage>=step)break;if(!checkpointAccepted(key))return '/questions/checkpoint/'+key}return checkpointNormalize(path)};
const checkpointFlowComplete=questionFlowComplete;
questionFlowComplete=function(){return checkpointFlowComplete()&&checkpointKeys.every(checkpointAccepted)};
act('checkpoint-generate',key=>{if(!checkpointMeta[key]||job)return;const signature=checkpointSource(key),c=state.questionCheckpoints[key]||={};state.questionCheckpoints[key]=c;c.signature=signature;c.accepted=false;checkpointPending.set(key,c);bindJob('checkpoint',checkpointMeta[key].label+' 정리',()=>checkpointSections(key),sections=>{c.sections=sections;c.text=sections.map(([h,v])=>h+'\n'+v).join('\n\n');if(checkpointPending.get(key)===c)checkpointPending.delete(key)},'COM-03')});
act('checkpoint-back',key=>{const meta=checkpointMeta[key];if(meta)go(meta.backPath)});
act('checkpoint-accept',key=>{const meta=checkpointMeta[key],c=checkpointRecord(key);if(!checkpointReady(key)||!meta||!c?.sections?.length||c.signature!==checkpointSource(key))return notify('현재 답변으로 다시 정리한 뒤 확인해 주세요.');c.accepted=true;const id='question-checkpoint-'+key,last=state.results.filter(r=>r.source===id).at(-1);addResult({id,title:meta.label+' 정리 문서',type:'단계 정리',text:c.text,version:last?.text===c.text?last.version:(last?.version||0)+1},'단계 정리');persist();go(meta.nextPath)});
const checkpointIntakeSave=actions['intake-save'];
actions['intake-save']=()=>{const i=ensureIntake(),valid=!!i.nickname.trim()&&!!i.field.trim(),inQuestions=isQuestionRoute();checkpointIntakeSave();if(valid&&inQuestions&&state.onboarding.profileDone)openCheckpoint('about')};
const checkpointOnboardSave=actions['onboard-save'];
actions['onboard-save']=()=>{const o=state.onboarding,valid=o.selected!==null&&!!o.draft.trim(),inQuestions=isQuestionRoute();checkpointOnboardSave();if(valid&&inQuestions&&o.approved)openCheckpoint('start')};
const checkpointBrandFinish=actions['brand-finish'];
actions['brand-finish']=()=>{const inQuestions=isQuestionRoute(),valid=state.brand.layers.every(l=>l.approved);checkpointBrandFinish();if(inQuestions&&valid&&state.brand.complete)openCheckpoint('brand')};
const checkpointPhotoFinish=actions['photo-finish'];
actions['photo-finish']=id=>{const inQuestions=isQuestionRoute(),before=location.hash,p=state.products.find(item=>item.id===id),valid=!!p?.name.trim()&&!!p?.material.trim()&&Number(p?.price)>0;checkpointPhotoFinish(id);if(inQuestions&&valid&&location.hash!==before&&location.hash.replace(/^#/,'')==='/questions/design')openCheckpoint('products')};
const checkpointDesignSave=actions['design-save'];
actions['design-save']=()=>{const inQuestions=isQuestionRoute(),valid=state.design.items.every(d=>d.approved);checkpointDesignSave();if(inQuestions&&valid&&state.design.complete)openCheckpoint('design')};

const checkpointCancelJob=actions['cancel-job'],checkpointDismissJob=actions['dismiss-job'];
actions['cancel-job']=()=>{const key=route.match(/^\/questions\/checkpoint\/(about|start|brand|products|design)$/)?.[1],wasCheckpoint=job?.id==='checkpoint';checkpointCancelJob();if(key&&wasCheckpoint){checkpointPending.delete(key);go(checkpointMeta[key].backPath)}};
actions['dismiss-job']=()=>{const key=route.match(/^\/questions\/checkpoint\/(about|start|brand|products|design)$/)?.[1],wasCheckpoint=job?.id==='checkpoint';checkpointDismissJob();if(key&&wasCheckpoint){checkpointPending.delete(key);go(checkpointMeta[key].backPath)}};
