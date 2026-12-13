# nbanbe

**nbanbe**는 **Mozilla GeckoView** 엔진과 Jetpack Compose 기반으로 제작된 Android용 커스텀 모바일 웹 YouTube 브라우저입니다.

> **면책 조항 (Disclaimer)**  
> 이 프로젝트는 독립적인 오픈소스 웹 브라우저 프로젝트이며, **Google LLC 또는 YouTube와 어떠한 제휴·승인·관련도 없습니다.** 모든 상표권은 각 소유자에게 있습니다.

---

## 주요 기능

- **광고 차단 (uBlock Origin 자동 연동)**  
  앱 내부에 바이너리를 동봉하지 않고 공식 배포처(AMO / GitHub)에서 최신 `uBlock Origin`을 안전하게 설치·업데이트합니다.
- **SponsorBlock 자동 스킵**  
  [SponsorBlock](https://sponsor.ajay.app/) 공개 API를 통해 영상 내 스폰서(PPL)·자체 홍보·구독 멘트·인트로/아웃트로 구간을 자동으로 건너뜁니다.
- **백그라운드 재생 & PiP (Picture-in-Picture)**  
  화면이 꺼지거나 앱을 벗어나도 오디오/PiP 재생을 유지하며, 알림창 미디어 컨트롤(썸네일·시크바·재생/일시정지/탐색)을 제공합니다.
- **듀얼 세션 인앱 미니플레이어**  
  영상 재생 중 홈·채널·검색 화면으로 이동해도 재생을 끊지 않고 하단 미니플레이어로 시청을 이어갈 수 있습니다.
- **콘텐츠 필터링 & UI 커스터마이징**  
  쇼츠(Shorts) 위치별 표시/숨김, 쇼츠 URL 일반 플레이어 리다이렉트, 쇼츠 자동 다음 영상, 커뮤니티 게시물 필터링, 댓글 제거(일반 영상 + 쇼츠), Gemini/AI 요소 제거.
- **편의 기능**  
  일반/쇼츠 선호 화질 고정, 화면 주사율 선택(자동/60Hz/120Hz), 취침 타이머, 반자동 가로 전체화면(세로 회전 시 자동 종료), 네이티브 공유 시트, 외부 YouTube 링크 바로 열기(`VIEW` / `SEND`), 드래그 가능한 실시간 디버그 오버레이.

---

## 설치 방법

1. GitHub **Releases** 페이지에서 최신 `nbanbe-release-v*.apk` 파일을 다운로드합니다.
2. Android 기기에서 다운로드한 APK를 설치합니다. (출처를 알 수 없는 앱 설치 허용 필요)
3. 첫 실행 시 uBlock Origin 확장이 자동으로 준비됩니다.

---

## 빌드 및 검증 (개발자용)

### 요구 사항
- Android Studio / JDK 17+
- Android SDK (API 35)

### 자동 검증 (정적 규칙 검사 + 디버그 빌드)
```bat
verify_harness.bat
```

### 배포 APK 빌드 (`dist/` 출력)
```bat
build_release.bat
```

앱 버전 및 GitHub 링크는 루트의 `version-info.json`에서 단일 관리합니다.

---

## 오픈소스 & 크레딧

- **Mozilla GeckoView** (MPL 2.0) — 웹 렌더링 및 WebExtension 런타임
- **uBlock Origin** (GPLv3) — 런타임 공식 배포처 연동
- **SponsorBlock API** (`sponsor.ajay.app`) — 스폰서 구간 메타데이터 제공
