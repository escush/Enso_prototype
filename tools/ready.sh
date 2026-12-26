#!/bin/bash
# 설치 파일에 "자주 쓰는 코드 목록"을 넣어, 안드로이드 15부터는 설치할 때 그 코드를 미리 준비해 두게 해요. 그러면 처음 켤 때도 빨라요.
#
#   tools/ready.sh <안드로이드 SDK> <만든 apk> <내보낼 apk>
#
# 목록은 빌드할 때 이름이 줄어든 뒤의 것(R8이 고쳐 쓴 것)을 써요. 끝나면 enso.jks로 다시 서명해요.
set -e
sdk=$1; in=$(realpath "$2"); out=$3; root=$(cd "$(dirname "$0")/.." && pwd)
tools=$(ls -d "$sdk"/build-tools/* | tail -1); gen=$sdk/cmdline-tools/latest/bin/profgen
list=$root/app/build/intermediates/r8_art_profile/release/minifyReleaseWithR8/baseline-prof.txt
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
mkdir -p "$work/assets/art-profile"
"$gen" bin "$list" --apk "$in" --output "$work/assets/art-profile/baseline.prof" --profile-format v0_1_5_s
cp "$in" "$work/a.apk"
(cd "$work" && zip -q -X a.apk assets/art-profile/baseline.prof)
"$tools/zipalign" -f -P 16 4 "$work/a.apk" "$work/b.apk"
get() { sed -n "s/^$1=//p" "$root/signing.properties"; }
ENSO_PASS=$(get password) "$tools/apksigner" sign --ks "$root/$(get file)" --ks-key-alias "$(get alias)" --ks-pass env:ENSO_PASS --key-pass env:ENSO_PASS --out "$out" "$work/b.apk"
rm -f "$out.idsig"
"$tools/zipalign" -c -P 16 4 "$out"
echo "목록 $(stat -c %s "$work/assets/art-profile/baseline.prof")바이트를 넣었어요"
