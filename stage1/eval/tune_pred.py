"""調整用の文だけで、言い回し辞書の大きさと予測の減点の強さを比べる（最終評価用は使わない）"""
import os, sys, math, itertools
from multiprocessing import Pool
import eval_ja_pred as P, judge
from eval_ja import load, phrases
from engines import Mozc
def targets(*sets):
    out = []; seen = set()
    for it in load(*sets):
        t = it['ctx'] + it['gold'].split('|')[0]; pos = 0
        for p in phrases(t):
            if not p: continue
            p = P.strip_particle(p); i = t.find(p[1], pos)
            if i < 0: continue
            pos = i + len(p[1])
            if 3 <= len(p[0]) <= 12 and p[1] != p[0] and p[0] not in seen and i >= len(it['ctx']) - 1:
                seen.add(p[0]); out.append(dict(set='', ctx=t[:i], read=p[0], gold=p[1]))
    return out
def run(j):
    (b, d, k, *x), T, C = j; os.environ.update(zip(('PRED_K', 'PRED_N', 'PRED_R'), (k, *(x or ('3', '5'))))); e = Mozc(b, d); r = []
    for it in T: r.append(P.ev(e, it, 'mozc', None))
    e('clear'); ok = b5 = 0
    for it in C:
        e('new'); bar = e('type', it['read'])['cands']; b5 += any(judge.loose(c, it['gold']) for c in bar[:5])
        ok += judge.loose(''.join(s[1] for s in e('space')['preedit']), it['gold']); e('cancel')
    e.close(); return r, ok, b5
if __name__ == '__main__':
    T = targets('ja_hand_dev', 'ja_jsut_dev', 'ja_jsut_preddev')[:800]; C = load('ja_hand_dev', 'ja_jsut_dev')
    conf = [tuple(a.split(':')) for a in sys.argv[1:]]
    with Pool(4) as p:
        for c, (r, ok, b5) in zip(conf, p.imap(run, [((c), T, C) for c in conf])):
            s = P.summ(r); h5 = sum(0 < x['ranks'][math.ceil(len(x['read'])/2)-1] <= 5 for x in r) / len(r) * 100
            print(':'.join(c), s['n'], '半分3位', s['half3'], '半分5位', round(h5, 1), '最後まで3位', s['full3'], '打鍵削減', s['saved'], '| 変換', ok, b5, '/', len(C), flush=True)
