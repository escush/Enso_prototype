#!/usr/bin/env python3
"""영어 화면 점검: 코드의 L("...")에 영어 짝이 모두 있는지, L() 없이 남은 한국어가 없는지 봐요."""
import glob, os, re, sys
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main')
en = dict(l.split('\t', 1) for l in open(R + '/res/raw/en.txt', encoding='utf8').read().split('\n') if l)
bad = []; used = set()
for f in glob.glob(R + '/java/**/*.kt', recursive=True):
    t = open(f, encoding='utf8').read(); name = os.path.basename(f)
    for m in re.finditer(r'\bL\("((?:[^"\\]|\\.)*)"', t):
        used.add(m[1])
        if m[1] not in en: bad.append(f'{name}: 영어가 없어요: {m[1]}')
    rest = re.sub(r'\bL\("(?:[^"\\]|\\.)*"', 'L(', t)
    rest = re.sub(r'/\*.*?\*/', '', rest, flags=re.S)
    for l in rest.split('\n'):
        l = re.sub(r'(?<!:)//.*', '', l)
        if re.search(r'"[^"\']*[가-힣][^"\']*"', l) and 'Regex(' not in l and 'Lang.en' not in l: bad.append(f'{name}: L()이 빠졌어요: {l.strip()[:120]}')
for k, v in en.items():
    if set(re.findall(r'\{(\d)', k)) != set(re.findall(r'\{(\d)', v)): bad.append('자리가 달라요: ' + k)
    if k not in used: bad.append('쓰이지 않아요: ' + k)
print('\n'.join(bad) or f'{len(used)}개 모두 좋아요'); sys.exit(bool(bad))
