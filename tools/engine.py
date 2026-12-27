#!/usr/bin/env python3
"""Mozilla가 새 엔진을 냈는지 확인해요. 새 엔진에는 보안 수정이 들어 있어요.

    python3 tools/engine.py          지금 쓰는 엔진과 가장 새 엔진을 보여 줘요. 뒤처졌으면 1로 끝나요.
    python3 tools/engine.py --write  app/build.gradle.kts의 숫자를 가장 새 엔진으로 바꿔요.

파이어폭스는 큰 업데이트가 4주마다, 급한 보안 수정은 그 사이에도 나와요. 일주일에 한 번 돌려 보면 돼요.
"""
import pathlib, re, sys, urllib.request

FILE = pathlib.Path(__file__).resolve().parent.parent / 'app/build.gradle.kts'
LIST = 'https://maven.mozilla.org/maven2/org/mozilla/components/browser-engine-gecko/maven-metadata.xml'

def main():
    text = FILE.read_text(); now = re.search(r'val mozilla = "([\d.]+)"', text)[1]
    page = urllib.request.urlopen(LIST, timeout=30).read().decode()
    # 숫자와 점으로만 된 것이 정식판이에요. 시험판에는 b나 날짜가 붙어요.
    done = [v for v in re.findall(r'<version>([^<]+)</version>', page) if re.fullmatch(r'\d+(\.\d+){1,2}', v)]
    key = lambda v: tuple(map(int, v.split('.'))); new = max(done, key=key)
    print(f'지금 {now}, 가장 새 엔진 {new}')
    if key(now) >= key(new): return 0
    if '--write' not in sys.argv: print('새 엔진이 있어요. --write로 숫자를 바꾼 뒤 다시 만들어 보세요.'); return 1
    FILE.write_text(text.replace(f'val mozilla = "{now}"', f'val mozilla = "{new}"')); print('바꿨어요. 설치 파일을 다시 만들고 시험해 주세요.'); return 0

sys.exit(main())
