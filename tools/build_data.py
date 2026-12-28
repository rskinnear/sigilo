"""Builds from data/raw: dictionaries (what the keyboard ships), languages (what can be added to it) and data/eval (what
measures them). With names after it, only those: `build_data.py de pt`. A new language is one more entry in LANGS."""
import bz2, ctypes, hashlib, itertools, json, math, pathlib, re, sys, zipfile
from collections import Counter, defaultdict
from concurrent.futures import ProcessPoolExecutor
from multiprocessing import Process

ROOT = pathlib.Path(__file__).resolve().parent.parent
RAW, BUILD, PACKS, EVAL = ROOT / "data/raw", ROOT / "dictionaries", ROOT / "languages", ROOT / "data/eval"
MAX_WORDS = 60_000
START = "^"
# Half of the example sentences are about them, so they would be suggested everywhere.
EXAMPLE_PEOPLE = {"tom", "mary", "tom's", "mary's"}
SPLIT_PIECES = set("don didn doesn isn wasn aren couldn wouldn shouldn hasn haven hadn weren ain won can".split())
LANGS = {
    "es": dict(tatoeba="spa", letters="a-záéíóúüñ", single=set("aeouy"), min_bigram=2,
               dicts=[RAW / "rla/es_CO/es_CO", RAW / "rla/es_AR/es_AR"], extra=ROOT / "data/extra/es-CO.txt"),
    "en": dict(tatoeba="eng", letters="a-z'", single=set("ai"), min_bigram=4,
               dicts=[pathlib.Path("/usr/share/hunspell/en_US")], extra=None),
    # These have a name, so they become a file that the app can add.
    "de": dict(tatoeba="deu", letters="a-zäöüß'", single=set(), min_bigram=2, people={"maria", "toms", "marias"},
               # Nouns go with a capital, and many are also something else without it: the sentences say which is usual.
               cased=True, not_cased=set("sie ihr ihnen ihre ihren ihrem ihrer ihres du dich dir".split()),
               dicts=[RAW / "lo/de_DE_frami"], extra=None, name="Deutsch", rows="qwertzuiopü asdfghjklöä yxcvbnm",
               credits="FrequencyWords by Hermit Dave (CC BY-SA 4.0); Tatoeba contributors (CC BY 2.0 FR); igerman98 by Bjoern Jacke and frami by Franz Michael Baumann (GPL 2 or 3)"),
    "pt": dict(tatoeba="por", letters="a-zàáâãçéêíóôõúü", single=set("aeoéàó"), min_bigram=2, people={"maria"},
               dicts=[RAW / "lo/pt_BR"], extra=None, name="Português (Brasil)", rows="qwertyuiop asdfghjkl zxcvbnm",
               credits="FrequencyWords by Hermit Dave (CC BY-SA 4.0); Tatoeba contributors (CC BY 2.0 FR); VERO by Raimundo Santos Moura (LGPL 3 or MPL)"),
}


class Hunspell:
    lib = ctypes.CDLL("libhunspell-1.7.so.0")
    lib.Hunspell_create.restype = ctypes.c_void_p
    lib.Hunspell_spell.argtypes = [ctypes.c_void_p, ctypes.c_char_p]
    lib.Hunspell_get_dic_encoding.argtypes = [ctypes.c_void_p]
    lib.Hunspell_get_dic_encoding.restype = ctypes.c_char_p

    def __init__(self, base):
        self.h = self.lib.Hunspell_create(f"{base}.aff".encode(), f"{base}.dic".encode())
        self.enc = self.lib.Hunspell_get_dic_encoding(self.h).decode()

    def ok(self, word):
        try:
            return bool(self.lib.Hunspell_spell(self.h, word.encode(self.enc)))
        except UnicodeEncodeError:
            return False


def held_out(sentence):
    """2% of the sentences never reach the language model: they measure it."""
    return hashlib.sha1(sentence.lower().encode()).digest()[0] < 5


def sentences(code):
    for line in bz2.open(RAW / f"tatoeba/{code}.tsv.bz2", "rt", encoding="utf8"):
        yield line.rstrip("\n").split("\t")[2].replace("’", "'")


def count(lang, part, parts):
    """The words and pairs of one part of the sentences, and the ones kept apart to measure."""
    cfg = LANGS[lang]
    token = re.compile(rf"[{cfg['letters']}]+")
    people = EXAMPLE_PEOPLE | cfg.get("people", set())
    corpus, pairs_seen, kept_out, capitals = Counter(), Counter(), [], Counter()
    for s in itertools.islice(sentences(cfg["tatoeba"]), part, None, parts):
        toks = [t.strip("'") for t in token.findall(s.lower())]
        if held_out(s):
            kept_out.append(toks)
        else:
            corpus.update(toks)
            if cfg.get("cased"):  # +1 with a capital, -1 without it, where a capital means something
                for t in re.findall(rf"[{cfg['letters']}{cfg['letters'].upper()}]+", s)[1:]:
                    capitals[t.lower()] += 1 if t[0].isupper() else -1
            pairs_seen.update(f"{a} {b}" for a, b in zip([START, *toks], toks) if b not in people)
    return corpus, pairs_seen, kept_out, capitals


def build(lang, cfg, counted):
    whole = re.compile(rf"[{cfg['letters']}]+$")
    corpus, pairs_seen, kept_out, capitals = Counter(), Counter(), [], Counter()
    for c, p, k, u in counted:
        corpus.update(c), pairs_seen.update(p), kept_out.extend(k), capitals.update(u)
    nouns = {w for w, n in capitals.items() if n > 1} - cfg.get("not_cased", set())
    freq = Counter()
    for line in open(RAW / f"freq/{lang}.txt", encoding="utf8"):
        w, c = line.split(" ")
        if whole.match(w):
            freq[w] = int(c)
    # The subtitles split "don't" in two, so those come from the sentences, brought to the same scale.
    scale = sum(freq.values()) / sum(corpus.values())
    for w, c in corpus.items():
        if "'" in w or (lang == "en" and w in SPLIT_PIECES):
            freq[w] = int(c * scale)
    total = sum(freq.values())
    if cfg["extra"]:
        for line in open(cfg["extra"], encoding="utf8"):
            if line.strip() and not line.startswith("#"):
                w, per_million = line.split()
                freq[w] = max(freq[w], int(float(per_million) * total / 1e6))
    extra = {l.split()[0] for l in open(cfg["extra"], encoding="utf8") if l.strip() and l[0] != "#"} if cfg["extra"] else set()

    dicts = [Hunspell(d) for d in cfg["dicts"]]
    words = []
    for w, c in sorted(freq.items(), key=lambda x: (-x[1], x[0])):
        if c < 5 or len(words) == MAX_WORDS:
            break
        if w.startswith("'") or w.endswith("'") or (len(w) == 1 and w not in cfg["single"]):
            continue
        shown = w if w in extra else next((f for f in ([w.capitalize()] if w in nouns else []) + [w, w.capitalize(), w.upper()] if any(d.ok(f) for d in dicts)), None)
        if shown:
            words.append((shown, c))
    index = {w.lower(): i for i, (w, _) in enumerate(words)}
    kept = sum(c for _, c in words)

    follows = defaultdict(Counter)
    for pair, c in pairs_seen.items():
        prev, word = pair.split(" ")
        if word in index and (prev == START or prev in index):
            follows[index.get(prev, -1)][index[word]] += c
    eval_sentences = [" ".join(t) for t in kept_out if 3 <= len(t) <= 14 and all(w in index for w in t) and not (EXAMPLE_PEOPLE | cfg.get("people", set())) & set(t)]

    words_text = "".join(f"{w} {round(-100 * math.log(c / kept))}\n" for w, c in words)
    pairs, lines = 0, []
    for prev in sorted(follows):
        nxt = [(i, c) for i, c in sorted(follows[prev].items(), key=lambda x: (-x[1], x[0])) if c >= cfg["min_bigram"]]
        if nxt:
            pairs += len(nxt)
            lines.append(f"{prev} {sum(follows[prev].values())} " + " ".join(f"{i}:{c}" for i, c in nxt) + "\n")
    for folder in (BUILD, PACKS, EVAL):
        folder.mkdir(exist_ok=True)
    if "name" in cfg:
        pack(lang, cfg, words_text, "".join(lines))
    else:
        (BUILD / f"{lang}.words.txt").write_text(words_text, encoding="utf8")
        (BUILD / f"{lang}.pairs.txt").write_text("".join(lines), encoding="utf8")
    eval_sentences = sorted(set(eval_sentences), key=lambda s: hashlib.sha1(s.encode()).hexdigest())[:4000]
    (EVAL / f"{lang}.txt").write_text("\n".join(eval_sentences) + "\n", encoding="utf8")
    print(lang, len(words), "words,", pairs, "pairs,", len(eval_sentences), "held-out sentences")


def pack(lang, cfg, words, pairs):
    """One file with everything the app needs to know of a language. The same sources always give the same bytes."""
    about = "".join(f"{k}={v}\n" for k, v in (("format", 1), ("code", lang), ("name", cfg["name"]), ("rows", cfg["rows"]), ("credits", cfg["credits"])))
    with zipfile.ZipFile(PACKS / f"{lang}.sigilo", "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, text in (("language.txt", about), ("words.txt", words), ("pairs.txt", pairs)):
            z.writestr(zipfile.ZipInfo(name), text, zipfile.ZIP_DEFLATED)


def swipes(split):
    """Real swipes, in key widths from the top left corner of the letters."""
    kept = dropped = 0
    with open(EVAL / f"swipes.{split}.tsv", "w", encoding="utf8") as out:
        for part in sorted((RAW / "futo").glob(f"{split}.*.part")):
            for line in open(part, encoding="utf8", errors="ignore"):
                try:
                    r = json.loads(line)
                except json.JSONDecodeError:
                    continue  # the slices cut their first and last line
                word = r["word"].lower().replace("’", "'").strip(".,;:!?\"'()")
                if r["distance"] >= 100_000 or not r["orientation"].startswith("portrait") or not re.fullmatch(r"[a-z']{2,}", word):
                    dropped += 1
                    continue
                before = r["sentence"].split()[: r["word_idx"]]
                before = [w.lower().replace("’", "'").strip(".,;:!?\"'()") for w in before[-3:]]
                pts = " ".join(f"{p['x'] * 10:.2f},{p['y'] * 3 * 1.35:.2f}" for p in r["data"])
                out.write(f"{word}\t{' '.join(before)}\t{r['session'][-12:]}\t{pts}\n")
                kept += 1
    print("swipes", split, kept, "kept,", dropped, "dropped")


def language(lang, parts):
    with ProcessPoolExecutor(max_workers=parts) as pool:
        counted = list(pool.map(count, [lang] * parts, range(parts), [parts] * parts))
    build(lang, LANGS[lang], counted)


if __name__ == "__main__":
    # Independent of each other, so they run side by side.
    wanted = sys.argv[1:] or [*LANGS, "swipes"]
    jobs = [Process(target=language, args=(lang, 4 if lang == "en" else 2)) for lang in LANGS if lang in wanted]
    jobs += [Process(target=swipes, args=(split,)) for split in ("dev", "test") if "swipes" in wanted]
    for job in jobs:
        job.start()
    for job in jobs:
        job.join()
    sys.exit(any(job.exitcode for job in jobs))
