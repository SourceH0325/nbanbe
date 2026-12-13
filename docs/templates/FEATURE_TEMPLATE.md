# 새 기능 요청 / 설계 템플릿 (Feature Template)

## 1. 기능 요약
- **기능명**: (예: 재생 속도 기본값 고정)
- **목적**: (왜 필요한지 1~2줄)
- **기본값**: ON / OFF / (선택값)

## 2. 영향 범위 체크
- [ ] `SettingsRepository.kt` (DataStore 키 & 기본값)
- [ ] `SettingsScreen.kt` / `MainActivity.kt` (설정 UI & 콜백)
- [ ] `GeckoEngineManager.kt` (`pushSettingsToExtension` / Native Messaging)
- [ ] `yt_customizer/background.js` (메시지 라우팅 / `currentSettings`)
- [ ] `yt_customizer/content.js` & `styles.css` (DOM/플레이어 제어)
- [ ] `yt_customizer/manifest.json` (버전 증가 필수!)

## 3. 충돌 및 회귀 체크리스트
- [ ] 일반 세로 재생 / 전체화면 전환·종료에 영향 없는가?
- [ ] PiP / 백그라운드 재생 / 알림창 컨트롤이 정상인가?
- [ ] 미니플레이어 진입·확장 시 영상이 멈추거나 검게 변하지 않는가?
- [ ] 영상 초기 로딩 속도를 저하시키지 않는가? (버퍼링 중 무거운 DOM 스캔 금지)
- [ ] `AGENTS.md`의 불변 규칙을 위반하지 않는가?

## 4. 완료 기준 (Definition of Done)
- [ ] `verify_harness.bat` 정적 검사 통과
- [ ] `:app:assembleDebug` 빌드 성공
- [ ] 실기기에서 기능 ON/OFF 및 핵심 시나리오 동작 확인
