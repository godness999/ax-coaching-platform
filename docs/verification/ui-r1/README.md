# UI-R1 공통 그리드·UI 부품 검증

UI-R1에서 만든 `frontend/src/components/grid/`를 DEPTH v28 원본과 비교하고 기능을 확인한 기록이다. 부품은 아직 제품 화면에 연결하지 않았다(R2~R5에서 연결). 검증은 검증 전용 하네스 `frontend/dev/grid-harness.html`에서 했다. 이 하네스는 개발 서버에서만 열리고 `vite build` 입력이 아니므로 `dist`에 들어가지 않는다.

## 실행

```bash
# frontend에서
node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5199 --strictPort
# 저장소 루트에서 (OUT은 저장소 밖)
PW_CORE=<playwright-core> BASE=http://127.0.0.1:5199 OUT=<dir> node docs/verification/ui-r1/compare.cjs
PW_CORE=<playwright-core> BASE=http://127.0.0.1:5199 OUT=<dir> node docs/verification/ui-r1/functional.cjs
PW_CORE=<playwright-core> BASE=http://127.0.0.1:5199 node docs/verification/ui-r1/compare-parts.cjs
```

`compare.cjs`는 원본을 `$TEMP/v28x/DEPTH_complete_v28`(환경 변수 `V28`)에서 직접 띄운다. 원본 상태는 `../ui-r0/fixtures-original.cjs`로 주입하며, 원본 fixture는 앞 상태에 의존하므로 `IDS`를 줄 때도 원래 순서를 지킨다(예: `o-about-0,o-story-0,o-direction-choose`).

## 결과 (2026-12-06, HEAD `3b07b3d` 위 미커밋)

- **원본 비교** (`compare.cjs`): 1280×720, 1920×1080, 390×844에서 다섯 상태를 비교했다. 상태는 o-about-0, o-story-0, o-direction-choose, m-project-4, m-project-1이다. 각 상태를 기본, 진행 hover, 다음 hover로 열었고 m-project-4는 '+' 상세 열림도 열었다. 위치·크기는 ±2px 안이고, 글자 크기·줄 높이·색·배경·테두리·모서리·불투명도가 같다. 남은 차이는 원형 화살표의 `font-weight` 600과 400 하나다. 화살표는 `font-size: 0`이라 화면에 보이지 않는다. React 오류, `/api` 요청, 가로 스크롤은 모두 0이다.
- **부품 스타일** (`compare-parts.cjs`): 작업 선택지(선택됨·글자), 오류 안내, 작업 본문 버튼, MAIN 바닥 줄의 계산 스타일을 1280×720과 390×844에서 원본과 비교했다. 처음 비교에서 선택지 배경·글자 크기·설명 색과 오류 안내 글자·모서리·테두리 색이 원본의 마지막 덮어쓰기 규칙과 달라 고쳤다. 고친 뒤 차이는 0이다.
- **기능** (`functional.cjs`): 89/89 PASS다. 확인한 항목:
  - 넘겨받은 핸들러 호출(이전·다음·건너뛰기·진행 단계·도구·본문 버튼·나중에 이어하기 링크)
  - 비활성 화살표는 핸들러를 부르지 않고 opacity .25
  - 선택 전 차단과 선택 후 해제, `aria-busy`
  - Tab 순서, focus-visible, Enter·Space
  - 진행 표시: 키보드 초점과 터치(hover:none)에서 공개
  - '+' 상세 대화상자: 열기, Escape, 초점 복귀
  - `role=alert`가 본문 맨 위에 보임
  - 모션 감소일 때 전환 시간 0
  - 9개 크기 × 7개 상태에서 가로 스크롤·잘림 없음. 크기는 1280×720, 1920×1080, 390×844, 1280×560, 1280×500, 390×640, 768×600, 1100×700, 320×568이다.
  - 넘칠 때는 본문 안에서만 스크롤(EX-06). 높이 560px 미만에서만 페이지가 스크롤된다.
  - 긴 본문이면 입력 칸 글자가 10px까지 줄고 칸 안에서 스크롤된다.
  - 오류 0, `/api`·외부 요청 0
- **EX-05**: 원본의 축소 비율을 그대로 유지했다. 1280×720 문답 화면에서 입력 라벨은 약 9.3px, 도움말은 약 8.7px로 보인다. 가독성 하한은 승인되지 않아 적용하지 않았고, 후속 결정 사항으로 남긴다.
