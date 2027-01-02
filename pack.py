#!/usr/bin/env python3
"""Turns the prebuilt player APK into one game's app: no Gradle, no compiling.
It adds game.zip, renames the app in its binary manifest, swaps the icon, aligns and signs."""
import argparse, glob, json, os, re, shutil, struct, subprocess, sys, zipfile

BASE_ID = "com.pythoneather.pocketplayer"
PLAYER_ACTIVITY = "com.expressive.keyboard.PlayerActivity"
ICON_SLOT = "mipmap/ic_player_slot"
STRING, INT = 0x03, 0x10


def tool(name):
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    found = sorted(glob.glob(os.path.join(sdk, "build-tools", "*", name)),
                   key=lambda p: [int(x) for x in re.findall(r"\d+", p.split(os.sep)[-2])])
    path = found[-1] if found else shutil.which(name)
    if not path:
        sys.exit("missing Android tool: " + name)
    return path


# ---- Android binary XML (the compiled AndroidManifest.xml)

def read_pool(b, at):
    _, header, size, count, styles, flags, start, _ = struct.unpack_from("<HHIIIIII", b, at)
    assert styles == 0, "styled strings in the manifest"
    utf8 = bool(flags & 0x100)
    out = []
    for i in range(count):
        p = at + start + struct.unpack_from("<I", b, at + header + 4 * i)[0]
        if utf8:
            p += 2 if b[p] & 0x80 else 1                      # length in UTF-16 units, not needed
            n = b[p]
            if n & 0x80:
                n = ((n & 0x7F) << 8) | b[p + 1]
                p += 1
            p += 1
            out.append(b[p:p + n].decode("utf-8", "surrogatepass"))
        else:
            n = struct.unpack_from("<H", b, p)[0]
            p += 2
            if n & 0x8000:
                n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", b, p)[0]
                p += 2
            out.append(b[p:p + 2 * n].decode("utf-16-le", "surrogatepass"))
    return out, utf8, size


def write_pool(strings, utf8):
    def size8(n):
        return bytes([n]) if n < 0x80 else bytes([(n >> 8) | 0x80, n & 0xFF])

    offsets, data = [], bytearray()
    for s in strings:
        offsets.append(len(data))
        units = len(s.encode("utf-16-le", "surrogatepass")) // 2
        if utf8:
            raw = s.encode("utf-8", "surrogatepass")
            data += size8(units) + size8(len(raw)) + raw + b"\0"
        else:
            data += struct.pack("<H", units) + s.encode("utf-16-le", "surrogatepass") + b"\0\0"
    data += b"\0" * (-len(data) % 4)
    start = 28 + 4 * len(strings)
    head = struct.pack("<HHIIIIII", 1, 28, start + len(data), len(strings), 0, 0x100 if utf8 else 0, start, 0)
    return head + struct.pack("<%dI" % len(offsets), *offsets) + bytes(data)


def patch_manifest(xml, app_id, name, version, code, icon_ref, landscape, base_id=BASE_ID):
    strings, utf8, pool_size = read_pool(xml, 8)
    rest = bytearray(xml[8 + pool_size:])
    done = set()

    def index(s):                       # always appended: the first strings line up with the resource map
        strings.append(s)
        return len(strings) - 1

    at = 0
    while at < len(rest):
        kind, _, size = struct.unpack_from("<HHI", rest, at)
        if kind == 0x0102:              # start of an element
            tag = strings[struct.unpack_from("<I", rest, at + 20)[0]]
            first, each, count = struct.unpack_from("<HHH", rest, at + 24)
            attrs = {}
            for i in range(count):
                p = at + 16 + first + i * each
                attrs[strings[struct.unpack_from("<I", rest, p + 4)[0]]] = p

            def text_of(a):
                p = attrs.get(a)
                if p is None or rest[p + 15] != STRING:
                    return None
                return strings[struct.unpack_from("<I", rest, p + 16)[0]]

            def set_text(a, value):
                i = index(value)
                p = attrs[a]
                struct.pack_into("<I", rest, p + 8, i)
                struct.pack_into("<HBBI", rest, p + 12, 8, 0, STRING, i)
                done.add(a)

            def set_data(a, kind_, value):
                p = attrs[a]
                struct.pack_into("<I", rest, p + 8, 0xFFFFFFFF)
                struct.pack_into("<HBBI", rest, p + 12, 8, 0, kind_, value)
                done.add(a)

            # the package and everything named after it (provider authorities, permissions)
            for a in list(attrs):
                v = text_of(a)
                if v is not None and (v == base_id or v.startswith(base_id + ".")):
                    set_text(a, app_id + v[len(base_id):])
            if tag == "manifest":
                set_data("versionCode", INT, code)
                set_text("versionName", version)
            elif tag == "application":
                set_text("label", name)
                if icon_ref is not None:
                    for a in ("icon", "roundIcon"):
                        if a in attrs:
                            set_data(a, 0x01, icon_ref)
            elif tag == "activity" and text_of("name") in (PLAYER_ACTIVITY, ".PlayerActivity") and landscape:
                set_data("screenOrientation", INT, 6)          # sensorLandscape
        at += size

    need = {"package", "versionCode", "versionName", "label"} | ({"screenOrientation"} if landscape else set())
    if need - done:
        sys.exit("the engine manifest has no " + ", ".join(sorted(need - done)))
    body = write_pool(strings, utf8) + bytes(rest)
    return struct.pack("<HHI", 3, 8, 8 + len(body)) + body


# ---- the APK

# used by the keyboard only, never by a game
KEYBOARD_ONLY = ("assets/dict/", "assets/ml/", "assets/ja/", "assets/zh/", "assets/docs/", "assets/examples/")
KEYBOARD_LIBS = ("libmaterialboard_swipe.so", "libmaterialboard_pt.so")


def keyboard_only(n):
    if n.startswith("assets/emoji/"):
        return n != "assets/emoji/emoji.txt"           # kb.emoji search reads the list
    return n.startswith(KEYBOARD_ONLY) or (n.startswith("lib/") and n.rsplit("/", 1)[-1] in KEYBOARD_LIBS)

def icon_slot(apk):
    """(resource id, file inside the APK) of the empty icon the engine ships."""
    dump = subprocess.run([tool("aapt2"), "dump", "resources", apk], check=True, capture_output=True, text=True).stdout
    ref = None
    for line in dump.splitlines():
        m = re.search(r"resource (0x[0-9a-f]+) (\S+)", line)
        if m:
            if ref is not None:
                break
            if m.group(2).split(":")[-1] == ICON_SLOT:
                ref = int(m.group(1), 16)
        elif ref is not None:
            f = re.search(r"\(file\) (\S+)", line)
            if f:
                return ref, f.group(1)
    sys.exit("the engine APK has no icon slot")


def is_landscape(game):
    with zipfile.ZipFile(game) as z:
        m = json.loads(z.read("plugin.json").decode("utf-8-sig"))
    turn = m.get("orientation", "")
    if turn in ("portrait", "any"):
        return False
    return turn == "landscape" or str(m.get("display", "")).startswith("landscape")


def main():
    ap = argparse.ArgumentParser()
    for a in ("engine", "game", "name", "id", "version", "code", "abi", "out", "keystore", "alias"):
        ap.add_argument("--" + a, required=True)
    ap.add_argument("--icon")
    ap.add_argument("--base", default=BASE_ID)
    a = ap.parse_args()                                  # the key password comes from the PASS variable
    if not re.fullmatch(r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+", a.id):
        sys.exit("bad package ID: " + a.id)

    slot = icon_slot(a.engine) if a.icon else (None, None)
    unsigned, aligned = a.out + ".unsigned", a.out + ".aligned"
    os.makedirs(os.path.dirname(os.path.abspath(a.out)), exist_ok=True)
    with zipfile.ZipFile(a.engine) as src, zipfile.ZipFile(unsigned, "w") as dst:
        abis = {n.split("/")[1] for n in src.namelist() if n.startswith("lib/")}
        if abis and a.abi not in abis:
            sys.exit("the engine has no code for " + a.abi + ", only " + ", ".join(sorted(abis)))
        for info in src.infolist():
            n = info.filename
            if re.fullmatch(r"META-INF/(MANIFEST\.MF|.*\.(SF|RSA|DSA|EC))", n) or n == "assets/player/game.zip" or keyboard_only(n):
                continue
            if n.startswith("lib/") and n.split("/")[1] != a.abi:
                continue
            data = src.read(info)
            if n == "AndroidManifest.xml":
                data = patch_manifest(data, a.id, a.name, a.version, int(a.code), slot[0], is_landscape(a.game), a.base)
            elif n == slot[1]:
                with open(a.icon, "rb") as f:
                    data = f.read()
            entry = zipfile.ZipInfo(n, info.date_time)
            entry.compress_type = info.compress_type            # stored files must stay stored
            dst.writestr(entry, data)
        dst.write(a.game, "assets/player/game.zip", zipfile.ZIP_STORED)

    align = tool("zipalign")
    if subprocess.run([align, "-f", "-P", "16", "4", unsigned, aligned], capture_output=True).returncode != 0:
        subprocess.run([align, "-f", "-p", "4", unsigned, aligned], check=True)   # older build tools
    subprocess.run([tool("apksigner"), "sign", "--ks", a.keystore, "--ks-key-alias", a.alias,
                    "--ks-pass", "env:PASS", "--key-pass", "env:PASS", "--min-sdk-version", "26",
                    "--v4-signing-enabled", "false", "--out", a.out, aligned], check=True)
    os.remove(unsigned)
    os.remove(aligned)
    print("built", a.out)


if __name__ == "__main__":
    main()
