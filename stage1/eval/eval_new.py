"""最近の言葉（data/ja_newwords.tsv）が候補に出るか。 eval_new.py 名前=実行ファイル:データ …"""
import sys
from engines import Mozc
D = [l.rstrip('\n').split('\t') for l in open(sys.path[0] + '/../data/ja_newwords.tsv', encoding='utf8') if l[0] != '#']
for a in sys.argv[1:]:
    n, b, d = a.replace('=', ':').split(':'); e = Mozc(b, d); r = []
    for y, g in D: e('clear'); c = e('type', y)['cands']; e('cancel'); r.append(next((i + 1 for i, w in enumerate(c) if w in g.split('|')), 0))
    p = lambda k: sum(0 < x <= k for x in r)
    print(n, len(D), '問 1番目', p(1), '3番目まで', p(3), '全候補', p(99)); print('  出ない:', ' '.join(g for (y, g), x in zip(D, r) if not x))
