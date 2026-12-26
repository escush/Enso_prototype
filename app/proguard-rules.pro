# 엔진과 동기화 부품은 네이티브 코드에서 이름으로 부르기 때문에 그대로 둬요.
-dontwarn org.mozilla.geckoview.**
-keep class org.mozilla.gecko.util.DebugConfig { *; }
-keep class mozilla.appservices.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
# 오류가 났을 때 어디인지 알아볼 수 있게 이름은 바꾸지 않아요.
-dontobfuscate
