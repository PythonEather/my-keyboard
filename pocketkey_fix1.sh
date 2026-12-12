#!/data/data/com.termux/files/usr/bin/bash
# PocketKey fix 1: the beta 2 build failed because PocketActions extends PreviewActions, which was private and final.
# This opens PreviewActions up, and moves the version to 12.2.0 beta 3 so the Release workflow starts again.
# Run from the repo root: bash pocketkey_fix1.sh
set -e
[ -f app/build.gradle.kts ] || { echo "Run this from the repo root."; exit 1; }
python3 - <<'PY'
import sys, os
def edit(path, fn):
    s = open(path, encoding='utf-8').read()
    n = fn(s)
    if n == s:
        sys.exit("No change made in " + path)
    open(path, 'w', encoding='utf-8').write(n)
def rep(s, old, new, label):
    if s.count(old) != 1:
        sys.exit("Anchor not found exactly once: " + label)
    return s.replace(old, new)

def live(s):
    s = rep(s, 'private class PreviewActions(', 'internal open class PreviewActions(', 'class')
    s = rep(s, '    private val state: KeyboardState,\n    private val context: Context,\n    private val view: View,',
               '    protected val state: KeyboardState,\n    protected val context: Context,\n    private val view: View,', 'ctor')
    return s
edit('app/src/main/java/com/expressive/keyboard/LivePreview.kt', live)

def gradle(s):
    s = rep(s, 'versionCode = 215', 'versionCode = 216', 'versionCode')
    return rep(s, 'versionName = "12.2.0beta2"', 'versionName = "12.2.0beta3"', 'versionName')
edit('app/build.gradle.kts', gradle)

edit('CHANGELOG.md', lambda s: rep(s, '## 12.2.0 beta 2\n', '## 12.2.0 beta 3\n', 'changelog'))
old = 'release-notes/12.2.0beta2.md'
txt = open(old, encoding='utf-8').read().replace('12.2.0 beta 2', '12.2.0 beta 3')
open('release-notes/12.2.0beta3.md', 'w', encoding='utf-8').write(txt)
os.remove(old)
print("PocketKey fix 1 applied.")
PY
echo "Done. Next: git add -A && git commit -m '12.2.0 beta 3: PocketKey build fix' && git push"
