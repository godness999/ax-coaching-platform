session={id:'offline-questions-20261119'};
state=readStore('depth-account:'+session.id,null)||seed(false);
state.owner=session.id;
state.questionMode=!questionFlowComplete();
if(!location.hash)location.hash='#'+(questionFlowComplete()?'/work':questionResume());
