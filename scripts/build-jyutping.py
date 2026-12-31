"""离线生成听屿粤拼表。输入文件和版本见 app/src/main/assets/licenses/jyutping.txt。"""
from hashlib import sha256
from pathlib import Path
import re
import sys

source = Path(sys.argv[1])
target = Path(__file__).resolve().parents[1] / "app/src/main/assets"
target.mkdir(parents=True, exist_ok=True)


def rows(name, digest):
    raw = (source / name).read_bytes()
    if sha256(raw).hexdigest() != digest:
        raise ValueError(f"请检查词表版本和完整性 {name}")
    for line in raw.decode("utf-8").splitlines():
        if "\t" in line:
            yield line.split("\t")


def rime(name, digest):
    for word, sound, *weight in rows(name, digest):
        if len(word) > 4 or not all(0x3400 <= ord(c) <= 0x9fff for c in word):
            continue
        syllables = sound.split()
        if len(word) != len(syllables) or not all(re.fullmatch("[a-z]+[1-6]", s) for s in syllables):
            continue
        yield word, " ".join(s[:-1] for s in syllables), int(weight[0].rstrip("%")) if weight else 100


chars = {}
for char, sound, weight in rime("jyut6ping3.chars.dict.yaml", "3e7938a81cc9434b9dca83af719d3b035c8a9aec493eb6edca10fd6036c66f8a"):
    if char not in chars or chars[char][1] < weight:
        chars[char] = (sound, weight)
table = {c: value for c, (value, _) in chars.items()}

# 「听」等字在繁体中也有独立读法。简体优先取对应繁体的常用音。
for simple, alternatives in rows("STCharacters.txt", "ed1d268e0ad028511dcf5b0089faed0a980ad332449ec11d481ceefde6879f41"):
    if len(simple) == 1 and ord(simple) <= 0x9fff:
        for c in alternatives.split():
            if c in chars:
                table[simple] = chars[c][0]
                break
simplify = {c: variants.split()[0] for c, variants in rows(
    "TSCharacters.txt", "6b5a0a799bea2bb22c001f635eaa3fc2904310f0c08addbff275477a80ecf09a")}

# 按长度递增处理，已能由短词、单字正确拼出的词无需重复存储。
def fallback(word):
    parts = []
    while word:
        for size in range(len(word), 0, -1):
            if word[:size] in table:
                parts.append(table[word[:size]])
                word = word[size:]
                break
        else:
            return None
    return " ".join(parts)


words = {}
for word, reading, weight in rime("jyut6ping3.words.dict.yaml", "10c11da85426f226e3d77cae11454842c3e39aa9001a4199c3626822d7b6bfa4"):
    if len(word) > 1:
        for key in (word, "".join(simplify.get(c, c) for c in word)):
            if all(ord(c) <= 0x9fff for c in key) and (key not in words or weight > words[key][1]):
                words[key] = (reading, weight)
for word in sorted(words, key=len):
    if fallback(word) != words[word][0]:
        table[word] = words[word][0]

with (target / "jyutping.tsv").open("w", encoding="utf-8", newline="\n") as out:
    for key in sorted(table):
        out.write(f"{key}\t{table[key]}\n")
print(len(table), sum(len(k) == 1 for k in table))
