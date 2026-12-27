# 엔소 / Enso

[English](README.md) | 한국어

PC의 [젠 브라우저](https://zen-browser.app)와 동기화되는 안드로이드 브라우저예요. 엔진은 파이어폭스와 같은 Gecko예요.

*Enso is an Android browser that syncs with Zen Browser on your PC. It runs on Gecko, the engine behind Firefox. The app is in Korean and English.*

> 젠 브라우저나 모질라가 만든 앱이 아니에요. / Unofficial. Not affiliated with Zen Browser or Mozilla.

| 스페이스 | 글랜스 | 작은 영상 창 | 분할 화면 |
|:-:|:-:|:-:|:-:|
| <img src="docs/spaces.webp" width="137" alt="아래에서 올라온 스페이스와 고정 탭 (Spaces and pinned tabs)"> | <img src="docs/glance.webp" width="137" alt="보던 페이지 위에 링크를 겹쳐 보기 (Glance)"> | <img src="docs/pip.webp" width="137" alt="페이지 위에 떠 있는 영상 (Floating video)"> | <img src="docs/split.webp" width="293" alt="펼친 폴드에서 두 페이지를 나란히 보기 (Split view)"> |

## 할 수 있는 것

- **젠에서 이어받은 것:** 스페이스, 에센셜과 고정 탭, 폴더, 분할 화면, 글랜스, 부스트, 컴팩트 모드, 젠과 같은 단축키
- **PC 젠과 동기화:** 탭과 스페이스, 설정, 북마크, 비밀번호, Link Library(링크 스크랩). 폰에서만 쓰는 모바일 스페이스도 PC 젠에서 볼 수 있어요
- **보안:** 비밀 탭과 지문 잠금, 추적 방지, 앱 잠금, 비트워든 로그인과 패스키
- **폴더블:** 접으면 모바일 화면, 펼치면 PC 화면. 반쯤 접으면 영상은 위, 조작은 아래
- **영상:** 크게 보며 조작하는 플레이어, 영상 받기(유튜브는 안 돼요), 크롬캐스트로 TV에서 보기
- **웹앱:** 자주 쓰는 사이트를 홈 화면에 놓고 앱처럼 쓰기
- **꾸미기:** 시작 페이지, 폰 배경화면에서 뽑은 색, 어두운 페이지, 글꼴과 크기, 화면마다 다른 버튼 배치
- **편의:** 기본으로 켜진 광고 차단, 번역, PDF 보기, 크기를 바꿀 수 있는 작은 영상 창, 확장 프로그램

## 필요한 폰

안드로이드 8.0 이상, 64비트(arm64) 폰이에요. 오래된 32비트 폰용은 `-Pabi=armeabi-v7a`를 붙여 직접 만들 수 있어요.

## 소스 구성

| 폴더 | 내용 |
|---|---|
| `app/` | 화면과 기능 |
| `core/` | 젠 동기화 (기록 형식, 암호화, 충돌 처리) |
| `tools/` | 영어 번역 점검, 설치 파일 마무리 |

## 설치 파일 만들기

JDK 21, 안드로이드 SDK 37.2, Gradle 9.9.1이 필요해요.

```bash
gradle :core:test :app:assembleRelease
```

만든 파일은 `app/build/outputs/apk/release/`에 있어요.

- **서명 열쇠는 이 저장소에 없어요.** `enso.jks`와 `signing.properties`를 맨 위 폴더에 넣으면 서명된 파일이 나와요. 없으면 서명하지 않은 파일이 나와요. 열쇠를 잃어버리면 이미 깔린 엔소를 업데이트할 수 없어요. 절대 올리지 마세요.
- 새로 낼 때마다 `app/build.gradle.kts`의 `versionCode`를 1씩 올려요.
- 엔진 보안 업데이트는 같은 파일의 `mozilla` 숫자를 올려서 받아요. `python3 tools/engine.py`가 새 엔진이 나왔는지 알려 주고, `--write`를 붙이면 숫자까지 바꿔요.
- 마지막에 `tools/ready.sh`를 돌리면 처음 켤 때 빨라지도록 준비해서 다시 서명해요.

## 보안

엔진 버전, 앱이 연결하는 서버, 설치 파일 확인 방법, 보안 문제를 알리는 방법은 [SECURITY.md](SECURITY.md)에 있어요.

## 화면의 글과 영어

코드에는 한국어를 `L("...")`로 써요. 영어는 `app/src/main/res/raw/en.txt`에 `한국어<탭>영어`로 한 줄씩 있어요. 글을 바꾸거나 더한 뒤에는 빠진 짝이 없는지 확인해요.

```bash
python3 tools/words.py
```

## 쓴 오픈소스

- Mozilla GeckoView, Android Components: MPL 2.0
- 색 계산: Zen Browser, MPL 2.0
- 아이콘: Ionicons, MIT
- 광고 차단은 앱이 폰에서 따로 받아요: uBlock Origin(GPL 3.0), EasyList(GPL 3.0), filterslists-KO(GPL 3.0)
