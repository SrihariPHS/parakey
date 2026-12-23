"""Pass the directory containing LatinIME {locale}_wordlist.combined.gz files."""
from pathlib import Path
import sys, gzip, re, unicodedata
for locale in ('es','fr','de','pt_BR'):
    words = {}
    with gzip.open(Path(sys.argv[1]) / (locale + '_wordlist.combined.gz'),'rt') as lines:
        for line in lines:
            m = re.match(r' word=([^,]+),f=(\d+),flags=,', line)
            if m and int(m[2]) >= 65 and m[1].isalpha():
                words.setdefault(m[1].lower(), m[1])
            if len(words) >= 60000:
                break
    assert len(words) > 5000
    def entry(word):
        key = ''.join(c for c in unicodedata.normalize('NFD', word.lower().replace('ß', 'ss')) if not unicodedata.combining(c))
        return key + ' ' + word
    entries = sorted(map(entry, words.values()), key=lambda line: line[:2])
    Path('app/src/main/res/raw/lang_'+locale.lower()+'.txt').write_text('\n'.join(entries)+'\n')
