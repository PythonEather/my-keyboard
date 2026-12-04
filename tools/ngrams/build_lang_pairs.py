#!/usr/bin/env python3
"""Word pairs (next-word suggestions) for Ukrainian, Turkish, Kazakh and Vietnamese.

Source: sentences of the Leipzig Corpora Collection (CC BY 4.0, https://wortschatz.uni-leipzig.de), the same collection that the
Russian and Amharic data of this app come from. Only the Python standard library is needed (Termux: pkg install python).

  build_lang_pairs.py <uk|tr|kk|vi|all> [--corpus file.tar.gz ...] [--dry]

Without --corpus the script finds and downloads the corpora itself (news, web and Wikipedia, 300K sentences each when they exist).
For each language it writes app/src/main/assets/dict/<code>_bi.txt in the format of the other *_bi.txt files:
"word next/weight next/weight ...", weight = round(-2 * ln P(next | word)).
The words are limited to the first 40 000 words of the FrequencyWords list that the app downloads, so a pair always
points at a word that the dictionary knows. 1 sentence in 100 is kept out of the counts and used to measure how often the
right next word is among the 3 suggestions; a file with a poor result is not written.

If a file was written, the line for the Leipzig corpora is added to the licenses text of the About page (once).
"""
import argparse
import collections
import concurrent.futures as cf
import io
import math
import os
import re
import sys
import tarfile
import unicodedata
import urllib.request

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets", "dict")
ABOUT = os.path.join(ROOT, "app", "src", "main", "java", "com", "expressive", "keyboard", "MainActivity.kt")
FREQ = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/{c}/{c}_{s}.txt"
LEIPZIG = "https://downloads.wortschatz-leipzig.de/corpora/{n}.tar.gz"
ISO3 = {"uk": "ukr", "tr": "tur", "kk": "kaz", "vi": "vie"}

VOCAB = 40000     # words that a pair may use (the top of the app's dictionary)
PREV = 20000      # words that get a row
TOP_NEXT = 8      # suggestions per word
MIN_QUALITY = 0.10  # share of held-out next words that must be among the 3 suggestions

_UK = "а-щьюяіїєґ"
_VI = ("a-zàáảãạăằắẳẵặâầấẩẫậèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵđ")
WORD = {
    "uk": re.compile(rf"[{_UK}]+(?:'[{_UK}]+)*(?:-[{_UK}]+)*"),
    "tr": re.compile(r"[a-zçğıöşüâîû]+(?:'[a-zçğıöşüâîû]+)*"),
    "kk": re.compile(r"[а-яёәіңғүұқөһ]+(?:-[а-яёәіңғүұқөһ]+)*"),
    "vi": re.compile(rf"[{_VI}]+"),
}


def lower(lang, s):
    if lang == "tr":
        s = s.replace("I", "ı").replace("İ", "i")
    if lang == "vi":
        s = unicodedata.normalize("NFC", s)
    s = s.lower()
    if lang == "uk":
        s = s.replace("’", "'").replace("ʼ", "'")
    if lang == "tr":
        s = s.replace("’", "'")
    return s


def clean_word(lang, w):
    """Same fixes as Dictionaries.cleaned in the app."""
    w = lower(lang, w)
    if lang == "tr":
        w = w.replace("i\u0307", "i")
    if lang == "uk" and any(c in w for c in "ыэёъ"):
        return None
    return w


def get(url, timeout=60):
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "kb-pairs"}), timeout=timeout) as r:
        return r.read()


def vocabulary(lang):
    words = []
    seen = set()
    for suffix in ("full", "50k"):
        try:
            text = get(FREQ.format(c=lang, s=suffix), 120).decode("utf-8", "replace")
        except Exception as e:
            print(f"  {lang}_{suffix}.txt: {e}")
            continue
        if text.startswith("404"):
            continue
        for line in text.split("\n"):
            w = line.split(" ")[0].strip()
            if not w:
                continue
            w = clean_word(lang, w)
            if w and WORD[lang].fullmatch(w) and w not in seen:
                seen.add(w)
                words.append(w)
                if len(words) >= VOCAB:
                    return words
        if words:
            return words
    return words


def probe(name):
    try:
        req = urllib.request.Request(LEIPZIG.format(n=name), method="HEAD", headers={"User-Agent": "kb-pairs"})
        with urllib.request.urlopen(req, timeout=15) as r:
            return name if r.status == 200 else None
    except Exception:
        return None


def find_corpora(lang):
    """Newest corpus of each kind, 300K sentences (100K if there is no bigger one)."""
    iso = ISO3[lang]
    kinds = {"news": range(2025, 2013, -1), "web": range(2021, 2009, -1), "wikipedia": range(2022, 2009, -1), "community": range(2018, 2014, -1)}
    names = [f"{iso}_{k}_{y}_{s}" for k, years in kinds.items() for y in years for s in ("300K", "100K")]
    with cf.ThreadPoolExecutor(16) as ex:
        found = [n for n in ex.map(probe, names) if n]
    best = {}
    for n in found:  # newest year first, 300K before 100K
        kind = n.split("_")[1]
        if kind not in best or (n.endswith("300K") and best[kind].endswith("100K")):
            best[kind] = n
    return list(best.values())


def sentences_of(src):
    """src: the bytes of a Leipzig .tar.gz or the path of one."""
    fileobj = io.BytesIO(src) if isinstance(src, bytes) else open(src, "rb")
    with fileobj, tarfile.open(fileobj=fileobj, mode="r:gz") as t:
        for m in t:
            if m.name.endswith("-sentences.txt"):
                with io.TextIOWrapper(t.extractfile(m), encoding="utf-8", errors="replace") as f:
                    for line in f:
                        yield line.split("\t", 1)[-1].strip()


def corpus_vocabulary(lang, corpora):
    """Words by frequency from the corpora themselves (for a language whose FrequencyWords list is too small, such as Kazakh)."""
    cnt = collections.Counter()
    pat = WORD[lang]
    for src in corpora:
        for k, sent in enumerate(sentences_of(src)):
            if k % 100 == 99:
                continue
            for w in pat.findall(lower(lang, sent)):
                cnt[w] += 1
    return [w for w, c in cnt.most_common(VOCAB) if c >= 3]


def build(lang, corpora, dry, min_sentences=50000, min_quality=MIN_QUALITY):
    print(f"[{lang}] word list ...")
    vocab = vocabulary(lang)
    own_vocab = len(vocab) < 20000
    if own_vocab:
        print(f"[{lang}] the FrequencyWords list has only {len(vocab)} words; counting the words of the corpora instead")
        vocab = corpus_vocabulary(lang, corpora)
    if len(vocab) < 5000:
        print(f"[{lang}] the word list is too small ({len(vocab)}); skipped")
        return False
    ids = {w: i for i, w in enumerate(vocab)}
    n = len(vocab)
    uni = [0] * n
    pairs = collections.defaultdict(int)
    held = []
    count = 0
    pat = WORD[lang]
    for src in corpora:
        print(f"[{lang}] reading {src if isinstance(src, str) else 'download'} ...")
        for sent in sentences_of(src):
            count += 1
            if count % 100 == 0:
                held.append(sent)
                continue
            prev = -1
            for m in re.finditer(pat.pattern + r"|[^\s]", lower(lang, sent)):
                tok = m.group(0)
                i = ids.get(tok) if pat.fullmatch(tok) else None
                if i is None:  # punctuation, a number or a word outside the list ends the pair chain
                    prev = -1
                    continue
                uni[i] += 1
                if prev >= 0:
                    pairs[prev * n + i] += 1
                prev = i
    print(f"[{lang}] {count} sentences, {len(pairs)} distinct pairs")
    if count < min_sentences:
        print(f"[{lang}] fewer than {min_sentences} sentences; the pairs would be too thin, skipped")
        return False
    min_pair = 3 if count >= 400000 else 2
    rows = collections.defaultdict(list)
    for key, c in pairs.items():
        a, b = divmod(key, n)
        if a < PREV and c >= min_pair:
            rows[a].append((c, b))
    out_lines = []
    model = {}
    for a, lst in rows.items():
        lst.sort(reverse=True)
        top = lst[:TOP_NEXT]
        parts = []
        for c, b in top:
            w = max(0, min(127, round(-2 * math.log(c / uni[a]))))
            parts.append(f"{vocab[b]}/{w}")
        model[a] = [b for _, b in top]
        out_lines.append(vocab[a] + " " + " ".join(parts))
    out_lines.sort()
    # held-out check: how often is the real next word among the 3 suggestions?
    hit = tot = 0
    for sent in held:
        prev = -1
        for m in re.finditer(pat.pattern + r"|[^\s]", lower(lang, sent)):
            tok = m.group(0)
            i = ids.get(tok) if pat.fullmatch(tok) else None
            if i is None:
                prev = -1
                continue
            if prev in model:
                tot += 1
                if i in model[prev][:3]:
                    hit += 1
            prev = i
    rate = hit / tot if tot else 0.0
    print(f"[{lang}] {len(out_lines)} rows, {sum(len(v) for v in model.values())} pairs; next word in the 3 suggestions: {rate:.1%} of {tot} checked")
    for w in vocab[:3] + vocab[20:22]:
        i = ids[w]
        if i in model:
            print(f"    {w} -> {', '.join(vocab[b] for b in model[i][:5])}")
    if rate < min_quality:
        print(f"[{lang}] result below {min_quality:.0%}; nothing written")
        return False
    if dry:
        print(f"[{lang}] --dry: nothing written")
        return True
    os.makedirs(ASSETS, exist_ok=True)
    path = os.path.join(ASSETS, f"{lang}_bi.txt")
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out_lines) + "\n")
    print(f"[{lang}] wrote {os.path.relpath(path, ROOT)} ({os.path.getsize(path) // 1024} KB)")
    if own_vocab:
        wl = os.path.join(ASSETS, f"{lang}.txt")
        with open(wl, "w", encoding="utf-8", newline="\n") as f:
            f.write("\n".join(vocab) + "\n")
        print(f"[{lang}] wrote {os.path.relpath(wl, ROOT)}: {len(vocab)} words ({os.path.getsize(wl) // 1024} KB), used instead of the downloaded list")
    return True


def add_license_line():
    marker = "Leipzig Corpora Collection (CC BY 4.0): word lists and pairs for Ukrainian, Turkish, Kazakh and Vietnamese\\n"
    with open(ABOUT, encoding="utf-8") as f:
        s = f.read()
    if marker in s:
        return
    anchor = '"English word pairs: Peter Norvig'
    if anchor not in s:
        print("About text not found; add the Leipzig line by hand")
        return
    line = f'"{marker}" +\n                    '
    s = s.replace(anchor, line + anchor, 1)
    with open(ABOUT, "w", encoding="utf-8", newline="\n") as f:
        f.write(s)
    print("added the Leipzig Corpora Collection line to the About licenses")


def main():
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("lang", help="uk, tr, kk, vi or all")
    ap.add_argument("--corpus", nargs="*", help="Leipzig .tar.gz files you already have (one language at a time)")
    ap.add_argument("--dry", action="store_true", help="count and measure, write nothing")
    ap.add_argument("--min-sentences", type=int, default=50000)
    ap.add_argument("--min-quality", type=float, default=MIN_QUALITY)
    a = ap.parse_args()
    langs = list(ISO3) if a.lang == "all" else [a.lang]
    done = []
    for lang in langs:
        if lang not in ISO3:
            sys.exit(f"unknown language {lang}")
        try:
            if a.corpus:
                corpora = a.corpus
            else:
                names = find_corpora(lang)
                if not names:
                    print(f"[{lang}] no Leipzig corpus found (no network, or the site changed); download .tar.gz files from "
                          f"https://wortschatz.uni-leipzig.de/en/download and pass them with --corpus")
                    continue
                print(f"[{lang}] corpora: {', '.join(names)}")
                corpora = [get(LEIPZIG.format(n=n), 900) for n in names]
            if build(lang, corpora, a.dry, a.min_sentences, a.min_quality):
                done.append(lang)
        except Exception as e:
            print(f"[{lang}] failed: {e}")
    if done and not a.dry:
        add_license_line()
    print("done: " + (", ".join(done) if done else "nothing written"))


if __name__ == "__main__":
    main()
