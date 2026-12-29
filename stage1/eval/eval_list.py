"""読みと正解の一覧で、1番目・3番目までに出る割合。 eval_list.py <問題.tsv> 名前=実行ファイル:データ …"""
import sys, jaconv
from engines import Mozc
D = [l.rstrip('\n').split('\t')[-2:] for l in open(sys.argv[1], encoding='utf8') if l[0] != '#']; nz = lambda s: jaconv.z2h(s, kana=False, digit=True, ascii=True)
for a in sys.argv[2:]:
    n, b, d = a.replace('=', ':').split(':'); e = Mozc(b, d); e('clear'); one = three = 0; ng = []
    for y, g in D:
        e('new'); c = [nz(x) for x in e('type', y)['cands'][:5]]; e('cancel'); g = [nz(x) for x in g.split('|')]; h = [x in g for x in c]; one += any(h[:1]); three += any(h[:3])
        if not any(h[:1]): ng.append(f'{y}→{g[0]}{c[:3]}')
    print(n, len(D), '1番目', one, '3番目まで', three); print('  ', ' / '.join(ng))
