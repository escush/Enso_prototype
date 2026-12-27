# 보안 / Security

## 엔진

엔소는 Mozilla가 배포하는 GeckoView를 고치지 않고 그대로 써요. 파이어폭스와 같은 엔진이에요. 지금 쓰는 버전은 `app/build.gradle.kts`의 `mozilla` 숫자이고, 앱에서는 **설정 → 엔소 정보 → 브라우저 엔진**에 만든 날짜와 함께 나와요.

새 엔진이 나왔는지는 이렇게 확인해요.

```bash
python3 tools/engine.py
```

*Enso uses Mozilla's published GeckoView, unmodified: the engine in Firefox. The version is the `mozilla` value in `app/build.gradle.kts`, shown with its build date under Settings → About Enso. Run `python3 tools/engine.py` to check for a newer one.*

## 정보를 모으지 않아요

엔소에는 서버가 없어요. 사용 기록, 오류 기록, 광고 식별자를 보내지 않아요. 보고 있는 사이트 말고 앱이 스스로 연결하는 서버는 **설정 → 엔소 정보 → 엔소가 연결하는 곳**에 모두 적혀 있어요. 동기화를 켜면 Mozilla 계정 서버를 쓰고, 내용은 폰에서 암호화한 다음 보내요.

*Enso has no servers and sends no usage data, crash reports or advertising IDs. Every server the app contacts on its own is listed under Settings → About Enso → Where Enso connects. Sync uses Mozilla's servers and is encrypted on your phone first.*

## 설치 파일이 진짜인지 확인하기

설치 파일은 이 저장소의 Releases와 [enso.timmnery.com](https://enso.timmnery.com)에서만 나눠 줘요. 안드로이드는 서명이 다른 파일로는 이미 깔린 엔소를 업데이트해 주지 않아요. 소스에서 직접 만들어 쓸 수도 있어요. 방법은 README에 있어요.

*Official builds come only from this repository's Releases and enso.timmnery.com. Android refuses to update Enso with a file signed by anyone else. You can also build it yourself; see the README.*

## 보안 문제 알리기

이 저장소의 **Security → Report a vulnerability**로 알려 주세요. 공개 글(Issues)에는 적지 말아 주세요.

*Please use Security → Report a vulnerability on this repository rather than a public issue.*
