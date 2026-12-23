"""Build the offline backoff model from Tatoeba's English CC0 export.

Run from the project root with the path to eng_sentences_CC0.tsv.bz2.
Only retain frequent transitions between words in the keyboard dictionary.
"""
import bz2
import collections
import re
import sys
from pathlib import Path

raw = Path("app/src/main/res/raw")
known = set((raw / "words.txt").read_text().lower().split()) | {"i", "a"}
counts = collections.defaultdict(collections.Counter)
seen = set()
with bz2.open(sys.argv[1], "rt", encoding="utf-8") as sentences:
    for line in sentences:
        text = line.split("\t")[2].strip().lower().replace("’", "'")
        if text in seen:
            continue
        seen.add(text)
        for phrase in re.split("[^a-z' ]+", text):
            words = phrase.split()
            for i, word in enumerate(words):
                if word not in known or word in {"tom", "mary", "john", "shit", "fuck"}:
                    continue
                for n in (1, 2):
                    if i >= n and all(w in known for w in words[i-n:i]):
                        counts[" ".join(words[i-n:i])][word] += 1
with (raw / "phrases.txt").open("w") as output:
    for context, following in sorted(counts.items()):
        top = [w for w, count in following.most_common(8) if count >= 3]
        if top:
            print(context, " ".join(top), sep="\t", file=output)
