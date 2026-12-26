"""가상 폰에서 실제로 돈 코드의 목록(profman --dump-classes-and-methods 결과)을 앱에 넣을 목록으로 바꿔요.

    python3 tools/profile.py used.txt expanded.txt

used.txt      가상 폰에서 뽑은 목록
expanded.txt  지금 목록을 풀어 쓴 것 (app/build/intermediates/r8_art_profile/check/expandCheckArtProfileWildcards/baseline-prof.txt)
"""
import re, sys
from pathlib import Path

OUT = Path(__file__).parent.parent / "app/src/main/baselineProfiles"
bare = lambda l: re.sub(r"^[HSP]+(?=[L\[])", "", l).split("+")[0]
made = re.compile(r"\$\$|\$r8\$|Lambda\d")   # 빌드할 때마다 번호가 바뀌는 이름. 빌드 도구가 알아서 따라 넣어요.

used = [l.strip() for l in open(sys.argv[1]) if l.strip() and not l.startswith("[") and not made.search(l)]
have = {bare(l.strip()) for l in open(sys.argv[2])}
more = sorted({l for l in used if bare(l) not in have and not bare(l).startswith("Lcom/timmnery/enso/")}, key=bare)
(OUT / "used.txt").write_text("# 가상 폰에서 켜고 쓰는 동안 실제로 돈 코드. tools/profile.py가 만들어요.\n" + "\n".join(more) + "\n")
# 켤 때 도는 코드(S 표시)는 R8이 첫 번째 dex에 모아요. 흩어져 있으면 켤 때 파일을 여기저기 읽어야 해요.
first = sorted({bare(l).split("->")[0] for l in used if re.match(r"[HP]*S[HP]*L", l)})
(OUT / "startup-prof.txt").write_text("\n".join(first) + "\n")
print(len(more), "줄 추가, 켤 때 쓰는 클래스", len(first), "개")
