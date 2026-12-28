"""Turns Unicode's emoji-test.txt (the argument) into the list the app shows: a group per '#', an emoji per line, its skin tones after it."""
import pathlib, re, sys

TONES = {chr(c) for c in range(0x1F3FB, 0x1F400)}
OUT = pathlib.Path(__file__).resolve().parent.parent / "android/src/main/assets/emoji.txt"
groups, by_plain = [], {}
for line in open(sys.argv[1], encoding="utf8"):
    if line.startswith("# group:"):
        groups.append((line[8:].strip(), []))
    elif "; fully-qualified" in line:
        emoji = "".join(chr(int(c, 16)) for c in line.split(";")[0].split())
        tones = {c for c in emoji if c in TONES}
        plain = re.sub("[\U0001F3FB-\U0001F3FF\uFE0F]", "", emoji)
        if not tones:
            by_plain[plain] = [emoji]
            groups[-1][1].append(by_plain[plain])
        elif len(tones) == 1 and plain in by_plain:
            by_plain[plain].append(emoji)
with open(OUT, "w", encoding="utf8") as f:
    for name, emojis in groups:
        if emojis:
            f.write(f"# {name}\n" + "".join(" ".join(e) + "\n" for e in emojis))
print(sum(len(e) for _, e in groups), "emojis in", OUT)
