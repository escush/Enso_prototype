"""다크 리더(MIT)를 엔소의 페이지 도구로 바꿔요.

쓰는 법: python3 -I tools/dark.py <npm의 darkreader 꾸러미 폴더> <설정 파일 폴더> <esbuild 실행 파일>
설정 파일은 다크 리더 저장소의 src/config에 있어요: dynamic-theme-fixes.config, dark-sites.config, detector-hints.config
"""
import json, os, re, subprocess, sys

src, conf, esbuild = sys.argv[1:4]
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/assets/extensions/enso")
s = open(f"{src}/darkreader.js", encoding="utf-8").read()
version = re.search(r"Dark Reader v([\d.]+)", s)[1]


def cut(start, end, new):
    """[start]부터 [end] 앞까지를 바꿔요. 판이 바뀌어 자리를 못 찾으면 멈춰요."""
    global s
    a = s.index(start); assert s.count(start) == 1, start
    b = s.index(end, a); s = s[:a] + new + s[b:]


# 페이지와 이어지지 않는 자리에서 돌아요. 전역 이름을 만들지 않고, 엔소의 다른 도구가 쓰는 browser.runtime도 건드리지 않아요.
cut("(function (global, factory) {", '"use strict";', "const DarkReader = (chrome => { const exports = {};\n")
s = s[:s.rindex("});")] + "return exports; })({ runtime: { onMessage: { addListener() {} } } });\n"
cut("    const isFirefox =\n", "    const isSafari", "    const isFirefox = true;\n")
cut("    if (!window.chrome) {", "    var ThemeEngine;", "")
# 다른 곳에 있는 스타일과 그림은 엔소의 배경 도구에 부탁해요. 로그인 정보 없이, 스타일과 그림만 받아 와요.
cut("        return new Promise((resolve, reject) => {\n            const id = generateUID();", "    chrome.runtime.onMessage.addListener(({type, data",
    "        const got = await browser.runtime.sendMessage({ type: \"nightGet\", url: request.url, text: request.responseType === \"text\" });\n"
    "        if (typeof got !== \"string\") throw new Error(\"no answer\");\n        return got;\n    }\n")
# 사이트의 저장 공간에 스타일을 쌓아 두지 않아요.
cut("    function writeCSSFetchCache(url, cssText) {", "    function readCSSFetchCache", "    function writeCSSFetchCache() {}\n")
cut("    function readCSSFetchCache(url) {", "    function toSVGMatrix", "    function readCSSFetchCache() { return null; }\n")

licence = open(f"{src}/LICENSE", encoding="utf-8").read().strip()
small = subprocess.run([esbuild, "--minify-whitespace", "--minify-syntax", "--charset=utf8", "--legal-comments=none"], input=s, capture_output=True, text=True, check=True).stdout
open(f"{out}/darkreader.js", "w", encoding="utf-8").write(f"/* Dark Reader {version} https://github.com/darkreader/darkreader\n   tools/dark.py로 고쳐서 넣었어요.\n\n{licence}\n*/\n{small}")

NAMES = {"INVERT": "invert", "CSS": "css", "IGNORE INLINE STYLE": "ignoreInlineStyle", "IGNORE IMAGE ANALYSIS": "ignoreImageAnalysis", "IGNORE CSS URL": "ignoreCSSUrl",
         "DISABLE STYLE SHEETS PROXY": "disableStyleSheetsProxy", "DISABLE CUSTOM ELEMENT REGISTRY PROXY": "disableCustomElementRegistryProxy",
         "TARGET": "target", "MATCH": "match", "NO DARK THEME": "none", "SYSTEM THEME": "system", "IFRAME": "iframe"}


def blocks(name):
    for part in re.split(r"^={3,}\s*$", open(f"{conf}/{name}", encoding="utf-8").read().replace("\r", ""), flags=re.M):
        one = {"url": []}; now = "url"
        for line in part.split("\n"):
            if re.fullmatch(r"[A-Z][A-Z ]+", line.strip()) and line == line.strip():
                assert line in NAMES, line
                now = NAMES[line]; one[now] = True if now.startswith("disable") or now in ("none", "system", "iframe") else []
            elif line.strip() and isinstance(one[now], list): one[now].append(line.rstrip() if now == "css" else line.strip())
        if "css" in one: one["css"] = "\n".join(x.strip() for x in one["css"])
        if "target" in one: one["target"] = ",".join(one["target"])
        if one["url"]: yield one


fixes = list(blocks("dynamic-theme-fixes.config")); assert fixes[0]["url"] == ["*"]
sites = [x.strip() for x in open(f"{conf}/dark-sites.config", encoding="utf-8") if x.strip()]
data = {"fixes": fixes, "sites": sites, "hints": list(blocks("detector-hints.config"))}
json.dump(data, open(f"{out}/dark.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print(version, len(small), len(fixes), len(sites), len(data["hints"]))
