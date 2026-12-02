"""
12.1.0 alpha 16: only Twemoji stays inside the APK. Every other emoji style is a folder in emoji-packs/ that the app downloads
when the style is picked (EmojiPacks.kt reads emoji-packs/manifest.txt and each file in it).

  python -I tools/emoji/make_packs.py [repository folder]

Run it after build_emoji.py: it moves every style folder of app/src/main/assets/emoji except twemoji into emoji-packs/ and writes
emoji-packs/manifest.txt, one line `style/file bytes` per file. Run it again at any time to rewrite the manifest only.
"""
import os
import shutil
import sys

BUNDLED = "twemoji"


def main(root):
    assets = os.path.join(root, "app", "src", "main", "assets", "emoji")
    packs = os.path.join(root, "emoji-packs")
    os.makedirs(packs, exist_ok=True)
    if os.path.isdir(assets):
        for name in sorted(os.listdir(assets)):
            src = os.path.join(assets, name)
            if name == BUNDLED or not os.path.isdir(src):
                continue
            dst = os.path.join(packs, name)
            if os.path.isdir(dst):
                shutil.rmtree(dst)
            shutil.move(src, dst)
            print("moved", name)
    lines = []
    for style in sorted(os.listdir(packs)):
        folder = os.path.join(packs, style)
        if not os.path.isdir(folder):
            continue
        for f in sorted(os.listdir(folder)):
            lines.append("%s/%s %d" % (style, f, os.path.getsize(os.path.join(folder, f))))
    with open(os.path.join(packs, "manifest.txt"), "w", newline="\n") as out:
        out.write("\n".join(lines) + "\n")
    print(len(lines), "files in the manifest")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else ".")
