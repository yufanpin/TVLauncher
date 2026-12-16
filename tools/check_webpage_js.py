#!/usr/bin/env python3
"""
WebPage.kt 内联 JS 的静态检查：抓出"页面看起来正常但功能全失效"的隐性错误。
当前只做 node --check 语法校验；后续可扩展更多规则。
用法：python3 tools/check_webpage_js.py
"""
import re
import sys
import subprocess
import tempfile
import os

SRC = "app/src/main/java/com/yufanpin/tvlauncher/server/WebPage.kt"

def extract_js(text: str) -> str:
    blocks = re.findall(r"<script>(.*?)</script>", text, re.S)
    return "\n".join(blocks)

def check_syntax(js: str) -> list:
    errs = []
    with tempfile.NamedTemporaryFile("w", suffix=".js", delete=False, encoding="utf-8") as f:
        f.write(js)
        tmp = f.name
    try:
        r = subprocess.run(["node", "--check", tmp], capture_output=True, text=True)
        if r.returncode != 0:
            errs.append("JS 语法错误：\n" + r.stderr)
            m = re.search(r":(\d+)", r.stderr)
            if m:
                lines = js.split("\n")
                n = int(m.group(1))
                for i in range(max(0, n - 3), min(len(lines), n + 2)):
                    mark = ">>" if i == n - 1 else "  "
                    errs.append(f"{mark} {i+1}: {lines[i]}")
    finally:
        os.unlink(tmp)
    return errs

def check_dom_ids(js: str, html: str) -> list:
    """JS 里 getElementById 引用的 id 必须在 HTML 中存在"""
    errs = []
    ids = set(re.findall(r'id="([A-Za-z][\w-]*)"', html))
    used = set(re.findall(r"getElementById\('([^']+)'\)", js))
    missing = sorted(used - ids)
    if missing:
        errs.append(f"JS 引用了不存在的元素 id: {missing}")
    return errs

def check_handlers(js: str) -> list:
    """内联 onclick 里调用的函数必须有定义"""
    errs = []
    defs = set(re.findall(r"function\s+([A-Za-z_$][\w$]*)\s*\(", js))
    builtins = {
        "if", "else", "for", "while", "return", "catch", "function", "typeof",
        "new", "delete", "void", "switch", "case", "break", "continue",
        "String", "Number", "Boolean", "Array", "Object", "JSON", "Math",
        "Date", "parseInt", "parseFloat", "isNaN", "encodeURIComponent",
        "decodeURIComponent", "setTimeout", "setInterval", "clearTimeout",
        "clearInterval", "fetch", "alert", "confirm", "prompt", "event",
        # 常见对象方法（出现在内联事件表达式里，不是全局函数）
        "replace", "trim", "toLowerCase", "toUpperCase", "split", "join",
        "indexOf", "includes", "slice", "substring", "toString", "padStart",
    }
    calls = set()
    for m in re.findall(r'on(?:click|change|keydown|submit)="([^"]*)"', js):
        for f in re.findall(r"([A-Za-z_$][\w$]*)\s*\(", m):
            calls.add(f)
    missing = sorted(c for c in calls if c not in defs and c not in builtins)
    if missing:
        errs.append(f"内联事件调用了未定义的函数: {missing}")
    return errs

def check_unbalanced_quotes(html: str) -> list:
    """
    内联 onclick 属性里的 JS 不在 <script> 内，node --check 覆盖不到。
    但这里的值多为运行时拼接的模板片段（如 onclick="f('\\''+pkg+'\\')"），
    单独静态解析没有意义，因此这里只做基础的配对检查：
    属性必须以双引号正确闭合，且不含裸的未转义双引号。
    真正的有效性由 Playwright 冒烟测试在运行时验证。
    """
    errs = []
    # onclick="..." 必须以未转义的 " 结束
    for m in re.finditer(r'on(?:click|change|keydown)="', html):
        start = m.end()
        i = start
        while i < len(html):
            if html[i] == "\\":
                i += 2
                continue
            if html[i] == '"':
                break
            i += 1
        else:
            errs.append(f"内联事件属性未闭合，起始位置附近: ...{html[max(0,start-40):start+40]}")
    return errs

def main() -> int:
    if not os.path.exists(SRC):
        print(f"找不到 {SRC}", file=sys.stderr)
        return 1
    text = open(SRC, encoding="utf-8").read()
    js = extract_js(text)
    html = text

    problems = []
    problems += check_syntax(js)
    problems += check_dom_ids(js, html)
    problems += check_handlers(js)
    problems += check_unbalanced_quotes(html)

    if problems:
        print("❌ WebPage 内联 JS 检查未通过：", file=sys.stderr)
        for p in problems:
            print(p, file=sys.stderr)
        return 1
    print(f"✅ WebPage 内联 JS 检查通过（{len(js.splitlines())} 行；语法/元素id/事件函数/引号）")
    return 0

if __name__ == "__main__":
    sys.exit(main())
