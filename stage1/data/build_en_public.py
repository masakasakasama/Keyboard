"""UD English-EWT (CC BY-SA 4.0) から英語の問題文を選ぶ。
dev → 調整用、test → 最終評価用。train は言語モデルの学習だけに使う。"""
import random, re, sys
from collections import defaultdict
corp = sys.argv[1]
def sents(sp):
    g = None
    for l in open(f'{corp}/UD_English-EWT/en_ewt-ud-{sp}.conllu'):
        if l.startswith('# newdoc id = '): g = l[14:].split('-')[0]
        if l.startswith('# text = '): yield g, l[9:].strip()
def pick(sp, per):
    by = defaultdict(list)
    for g, t in sents(sp):
        ws = t.split()
        if 4 <= len(ws) <= 18 and re.fullmatch(r"[A-Za-z',.!? -]+", t) and not t.isupper() and not re.search(r'[a-z]\.[a-z]', t):
            by[g].append((g, t))
    out = []
    for g in sorted(by):
        random.Random(7).shuffle(by[g]); out += by[g][:per]
    return out
hm = [l.rstrip('\n').split('\t') for l in open('en_handmade.tsv') if l[0] != '#']
W = lambda f, r: open(f, 'w').write(''.join('\t'.join(x) + '\n' for x in r))
W('en_ewt_dev.tsv', pick('dev', 24)); W('en_ewt_final.tsv', pick('test', 48))
W('en_hand_dev.tsv', [r for i, r in enumerate(hm) if i % 3 == 0]); W('en_hand_final.tsv', [r for i, r in enumerate(hm) if i % 3])
