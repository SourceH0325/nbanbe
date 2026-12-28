# nbanbe 개발 하네스 & 아키텍처 규칙 (AGENTS.md)

이 문서는 `nbanbe`(GeckoView 기반 커스텀 유튜브 Android 브라우저) 프로젝트에서 기능을 추가하거나 버그를 수정할 때 **충돌과 회귀 버그를 방지하기 위한 표준 작업 규칙**입니다.

---

## 1. 아키텍처 맵

| 레이어 | 핵심 파일 | 역할 |
| :--- | :--- | :--- |
| **앱 진입 / 생명주기** | `app/src/main/java/com/example/nbanbe/NbanbeApplication.kt` | 메인 프로세스 전용 초기화 (`SettingsRepository`, `GeckoEngineManager`, WorkManager) |
| **액티비티 / 화면 제어** | `app/src/main/java/com/example/nbanbe/MainActivity.kt` | PiP, 전체화면 방향/시스템바, 화면 주사율(60/120Hz), 네이티브 공유 |
| **엔진 / 세션 관리** | `app/src/main/java/com/example/nbanbe/engine/GeckoEngineManager.kt` | `GeckoRuntime`, 메인/미니플레이어/OAuth 팝업 세션, Native Messaging, uBlock Origin 관리 |
| **광고 차단 배포** | `app/src/main/java/com/example/nbanbe/engine/AdBlockerProvider.kt` | AMO / GitHub에서 정식 `uBlock Origin` 최신 `.xpi` 조회 및 다운로드 |
| **백그라운드 미디어** | `app/src/main/java/com/example/nbanbe/media/PlaybackService.kt` | Foreground Service, `MediaSessionCompat`, 알림창 썸네일/시크바/5버튼 컨트롤 |
| **설정 저장소** | `app/src/main/java/com/example/nbanbe/data/SettingsRepository.kt` | Jetpack DataStore 기반 모든 사용자 토글·옵션 관리 |
| **UI (Compose)** | `app/src/main/java/com/example/nbanbe/ui/BrowserScreen.kt`, `SettingsScreen.kt`, `DebugOverlay.kt` | 브라우저 레이아웃, 미니플레이어, 설정 화면, 실시간 디버그 오버레이 |
| **내장 WebExtension** | `app/src/main/assets/extensions/yt_customizer/{manifest.json, background.js, content.js, styles.css}` | 유튜브 DOM 필터링, 화질 고정, 백그라운드/PiP 가드, 쇼츠 자동 다음, 광고 슬롯 사전 제거 |
| **버전 / 배포** | `version-info.json`, `build_release.bat`, `verify_harness.bat` | 버전 단일 소스 관리, Debug/Release APK 빌드 및 자동 검증 |

---

## 2. 절대 어기면 안 되는 불변 규칙 (Invariants)

### A. GeckoView & 프로세스 안정성
1. **자식 프로세스 가드**: `NbanbeApplication.onCreate()`에서 `if (getProcessName() != packageName) return`을 절대 제거하지 않는다.
2. **메인 스레드 실행**: `runtime.webExtensionController`의 모든 호출(`list`, `install`, `update`, `enable`, `uninstall`)은 반드시 `Dispatchers.Main.immediate`에서 실행한다.
3. **Google OAuth UA 보호**: YouTube 세션은 Chrome Mobile UA를 쓰되, `accounts.google.com` / `google.com/signin` / OAuth 팝업 세션은 반드시 기본 GeckoView UA(`userAgentOverride = null`)를 유지한다.
4. **SurfaceView 안전**:
   - `BrowserScreen.kt`에서 재생 중인 `GeckoView`를 다른 부모 컨테이너로 이동(reparenting)시키지 않는다.
   - 이미 윈도우에 붙어 있는 `GeckoView` 내부 `SurfaceView`에 `setZOrderMediaOverlay()`를 동적으로 호출하지 않는다.

### B. WebExtension (`yt_customizer`) 규칙
5. **매니페스트 버전 증가 필수**: `assets/extensions/yt_customizer/` 내 파일을 1줄이라도 수정하면 반드시 `manifest.json`의 `"version"`을 올린다. (안 올리면 GeckoView가 캐시된 이전 확장을 계속 사용함)
6. **Firefox Xray 래퍼 규칙**:
   - `exportFunction` 내부에서 원본 미디어 메서드를 호출할 때 `origMediaPause.apply(this, arguments)`를 절대 쓰지 않는다 (Xray 권한 오류로 일시정지 전체가 먹통 됨). 반드시 `origMediaPause.call(this)`처럼 인자 없이 호출한다.
   - `webRequest.onBeforeRequest`의 `types`에 `"fetch"`를 넣지 않는다 (Firefox/GeckoView는 `fetch()`와 XHR 모두 `"xmlhttprequest"` 사용).
7. **YouTube DOM / CSS 규칙**:
   - `styles.css`에 `:has(...)` 셀렉터를 쓰지 않는다 (Stylo 렌더링 성능 저하 유발).
   - YouTube Polymer/Lit이 `class`를 덮어쓰므로 동적 태깅은 `classList`가 아닌 **`data-ytb-*` 속성**을 사용한다.
   - `<video>` 요소의 인라인 `width`/`height`를 `removeProperty`로 지우지 않는다 (0px 붕괴 유발).
   - `history.pushState`를 `return undefined`로 삼키지 않는다 (URL과 YouTube SPA DOM이 어긋남).
   - 댓글 제거 시 좋아요/싫어요/공유/구독 액션바가 들어있는 상위 `ytm-item-section-renderer`를 숨기지 않는다.

### C. 성능 & 배포 규칙
8. **디버그 제로 오버헤드**: `debugOverlayEnabled == false`일 때 네이티브 로그 수집(`appendDebugLog`)과 JS 텔레메트리(`DEBUG_EVENT`, `DEBUG_STATS`)는 실행하지 않는다.
9. **버전 단일 관리**: 앱 버전과 GitHub 링크는 `app/build.gradle.kts`에 하드코딩하지 않고 루트의 `version-info.json`에서만 수정한다.
10. **자동 APK/Gradle 빌드 금지 (정적 하네스 전용)**: 사용자가 명시적으로 빌드를 요청하지 않는 한, 에이전트는 Debug/Release APK 빌드(`assembleDebug`, `assembleRelease`, `build_release.bat`, 전체 `verify_harness.bat`)를 임의로 실행하지 않는다. 사용자가 직접 빌드하므로 에이전트는 **정적 하네스 검사(`verify_harness.bat --static-only` / `scripts/verify_harness.ps1 -StaticOnly`)와 JS 문법 검사(`node --check`)까지만** 실행한다.

---

## 3. 표준 작업 절차 (기능 추가 / 수정 시)

1. **설계 확인**: `docs/templates/FEATURE_TEMPLATE.md` 또는 `docs/templates/BUGFIX_TEMPLATE.md` 양식으로 영향 범위를 먼저 정리한다.
2. **최소 변경 원칙**: 새 토글 추가 시 아래 4곳을 한 세트로 동기화한다:
   - `SettingsRepository.kt` (`BrowserSettings` + `Keys` + `settingsFlow` + `setter`)
   - `SettingsScreen.kt` + `MainActivity.kt` (UI 바인딩)
   - `GeckoEngineManager.kt` (`pushSettingsToExtension`)
   - `background.js` + `content.js` (`DEFAULT_SETTINGS` + 동작 로직) + `manifest.json` 버전 증가
3. **정적 하네스 검증만 실행**: 작업 완료 후 루트에서 `verify_harness.bat --static-only` (또는 `scripts/verify_harness.ps1 -StaticOnly`)와 JS 문법 검사(`node --check`)만 실행한다. Debug/Release Gradle 빌드는 사용자가 직접 수행하므로 자동 실행하지 않는다.
4. **배포 빌드 (사용자 직접 실행)**: 사용자가 실기기 배포 시 직접 `build_release.bat` 또는 Gradle 빌드를 실행한다.
5. **릴리즈 노트 작성**: GitHub 릴리즈 업데이트 노트를 작성할 때는 반드시 `docs/templates/RELEASE_NOTE_TEMPLATE.md` 템플릿을 따른다 (아이콘/이모지 미사용, 모던 타이포그래피 스타일).
