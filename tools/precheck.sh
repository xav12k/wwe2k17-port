#!/usr/bin/env bash
# One check before a push: lists every problem it finds instead of stopping at the first (0.3.13).
#   tools/precheck.sh [path to a rexglue-sdk checkout at SDK_COMMIT, to check that every SDK patch still applies]
set -u
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
bad=0
problem() { echo "PROBLEM: $*"; bad=$((bad + 1)); }

python3 -I tools/audit_clean_tree.py > /tmp/precheck-audit.txt 2>&1 || problem "tree audit: $(tail -3 /tmp/precheck-audit.txt | tr '\n' ' ')"
for f in tools/android/*.sh tools/*.sh; do bash -n "$f" 2> /tmp/precheck-sh.txt || problem "shell syntax in $f: $(head -2 /tmp/precheck-sh.txt)"; done
python3 -I - <<'PY' || bad=$((bad + 1))
import sys, xml.dom.minidom
ok = True
for f in ["android/AndroidManifest.xml"]:
    try: xml.dom.minidom.parse(f)
    except Exception as e: print(f"PROBLEM: XML in {f}: {e}"); ok = False
sys.exit(0 if ok else 1)
PY
if command -v node > /dev/null; then
  python3 -I -c "import re;s=open('android/assets/launcher/index.html').read();open('/tmp/precheck.js','w').write('\n'.join(re.findall(r'<script[^>]*>(.*?)</script>',s,re.S)))"
  node --check /tmp/precheck.js 2> /tmp/precheck-js.txt || problem "launcher script: $(head -3 /tmp/precheck-js.txt | tr '\n' ' ')"
fi
if command -v javac > /dev/null; then
  # Without android.jar only the parse is checked: anything but missing-symbol errors is a real mistake.
  rm -rf /tmp/precheck-java && mkdir -p /tmp/precheck-java
  javac --release 11 -proc:none -d /tmp/precheck-java android/java/io/github/xav12k/wwe2k17/*.java 2>&1 |
    grep "error:" | grep -v "cannot find symbol\|does not exist\|cannot access\|is not abstract and does not override\|method does not override" |
    while read -r line; do echo "PROBLEM: java: $line"; done > /tmp/precheck-javaerr.txt
  [ -s /tmp/precheck-javaerr.txt ] && { cat /tmp/precheck-javaerr.txt; bad=$((bad + $(wc -l < /tmp/precheck-javaerr.txt))); }
fi
if [ $# -ge 1 ] && [ -d "$1/.git" ]; then
  . tools/android/env.sh > /dev/null 2>&1 || true
  git -C "$1" reset -q --hard "${SDK_COMMIT:-HEAD}" && git -C "$1" clean -qfd
  for p in patches/rexglue-sdk/full/*.diff; do
    git -C "$1" apply --whitespace=nowarn "$ROOT/$p" 2> /tmp/precheck-apply.txt || { problem "SDK patch $(basename "$p") does not apply: $(head -2 /tmp/precheck-apply.txt | tr '\n' ' ')"; break; }
  done
fi
echo "precheck: $bad problem(s)"
exit $((bad > 0))
