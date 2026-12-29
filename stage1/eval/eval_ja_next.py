"""確定した直後の「次の語」を、実際のエンジンで測る。最後の文節を打って選び、続けて出る候補を調べる。
  eval_ja_next.py dev|final  比べる版は 表示名:実行ファイル:データ"""
import sys, json
from multiprocessing import Pool
from engines import Mozc
from eval_ja import phrases, R
from next_common import points, score
def run(j):
    (b, d), P = j; e = Mozc(b, d); out = []
    for a, *_ in P:
        ps = phrases(a); p = ps[-1] if ps else None
        if not p: out.append(None); continue
        e('clear'); e('context', a[:len(a) - len(p[1])]); e('type', p[0]); r = e('pick', p[1])
        if 'error' in r: e('cancel'); out.append(None)
        else: out.append(r['cands'])
    e.close(); return out
if __name__ == '__main__':
    sets = {'dev': ('ja_hand_dev', 'ja_jsut_dev'), 'final': ('ja_hand_final', 'ja_jsut_final')}[sys.argv[1]]
    P = points(*sets); V = [x.split(':') for x in sys.argv[2:]]; res = {}
    with Pool(4) as p: O = p.map(run, [((b, d), P[i::2]) for _, b, d in V for i in (0, 1)], chunksize=1)
    for i, (n, *_) in enumerate(V):
        o = [None] * len(P); o[0::2], o[1::2] = O[2 * i], O[2 * i + 1]
        k = [j for j in range(len(P)) if o[j] is not None]
        res[n] = score([P[j] for j in k], [o[j] for j in k]); print(n, res[n], '確定を再現できず', len(P) - len(k))
        if i: print([(P[j][0][-8:], o[j][:6]) for j in k[::len(k) // 12]])
    if sys.argv[1] == 'final': json.dump(res, open(R + 'ja_next.json', 'w'), ensure_ascii=False)
