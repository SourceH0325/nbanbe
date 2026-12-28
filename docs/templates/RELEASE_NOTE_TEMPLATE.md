# GitHub Release Notes Template (nbanbe)

> 작성 원칙:
> - 이모지 및 아이콘 문자(유니코드 심볼 포함)를 일절 사용하지 않습니다.
> - 제목·메타 테이블·구분선(`---`)·굵은 키워드 리드(`**항목** — 설명`)로 모던하고 간결한 타이포그래피 계층을 유지합니다.
> - 사용자가 실제로 체감하는 변화 위주로 작성하고, 내부 구현 세부는 `Performance & Build` 섹션에 간략히 요약합니다.

---

```markdown
# nbanbe v{{VERSION}}

> {{ONE_LINE_RELEASE_SUMMARY}}

| 항목 | 내용 |
| :--- | :--- |
| Version | `v{{VERSION}}` (code `{{VERSION_CODE}}`) |
| Extension | `yt_customizer v{{EXTENSION_VERSION}}` |
| Target | Android 10+ (`arm64-v8a`) |

---

## Highlights

- **{{HIGHLIGHT_1_TITLE}}** — {{HIGHLIGHT_1_DESC}}
- **{{HIGHLIGHT_2_TITLE}}** — {{HIGHLIGHT_2_DESC}}
- **{{HIGHLIGHT_3_TITLE}}** — {{HIGHLIGHT_3_DESC}}

---

## Added

### {{CATEGORY_A}}
- **{{FEATURE_NAME}}** — {{FEATURE_DESC}}

### {{CATEGORY_B}}
- **{{FEATURE_NAME}}** — {{FEATURE_DESC}}

---

## Fixed

- **{{BUG_AREA}}** — {{BUG_FIX_DESC}}

---

## Performance & Build

- **{{OPT_AREA}}** — {{OPT_DESC}}

---

## Install & Upgrade

1. 아래 Assets에서 `nbanbe-v{{VERSION}}-release.apk`를 다운로드해 설치합니다.
2. 기존 버전이 설치되어 있는 경우 데이터 손실 없이 덮어쓰기 업데이트가 가능합니다.

**Full Changelog**: https://github.com/SourceH0325/nbanbe/compare/v{{PREV_VERSION}}...v{{VERSION}}
```
