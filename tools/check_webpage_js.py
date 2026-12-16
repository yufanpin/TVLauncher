#!/usr/bin/env python3
"""
从 WebPage.kt 提取内联 <script> 并做 JS 语法检查。
Kotlin 编译不会校验 JS 语法，一个引号错误就会让整个后台页面脚本不执行
（页面看起来正常，但所有交互失效）。这个检查必须在 CI 里跑。
用法：python3 tools/check_webpage_js.py
"""
import re
import sys
import subprocess
import tempfile
import os

SRC = "app/src/main/java/com/yufanpin/tvlauncher/server/WebPage.kt"

def main() -> int:
    if not os.path.exists(SRC):
        print(f"找不到 {SRC}", file=sys.stderr)
        return 1
    text = open(SRC, encoding="utf-8").read()
    blocks = re.findall(r"<script>(.*?)</script>", text, re.S)
    if not blocks:
        print("未找到 <script> 块", file=sys.stderr)
        return 1
    js = "\n".join(blocks)
    with tempfile.NamedTemporaryFile("w", suffix=".js", delete=False, encoding="utf-8") as f:
        f.write(js)
        tmp = f.name
    try:
        r = subprocess.run(["node", "--check", tmp], capture_output=True, text=True)
        if r.returncode != 0:
            print("❌ WebPage 内联 JS 语法错误：\n" + r.stderr, file=sys.stderr)
            # 打印出错行上下文便于定位
            m = re.search(r":(\d+)", r.stderr)
            if m:
                lines = js.split("\n")
                n = int(m.group(1))
                for i in range(max(0, n - 3), min(len(lines), n + 2)):
                    mark = ">>" if i == n - 1 else "  "
                    print(f"{mark} {i+1}: {lines[i]}", file=sys.stderr)
            return 1
        print(f"✅ WebPage 内联 JS 语法检查通过（{len(js.splitlines())} 行）")
        return 0
    finally:
        os.unlink(tmp)

if __name__ == "__main__":
    sys.exit(main())
