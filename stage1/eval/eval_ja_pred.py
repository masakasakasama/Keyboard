"""日本語の予測を測る。1字ずつ打ち、目的の語が候補3位以内に初めて出る位置を調べる。
打鍵数: かな1字=1、濁点・半濁点・小さい字は修飾キーを足して2、候補を選ぶ=1。"""
import json, math
from multiprocessing import Pool
from engines import Mozc, Old
from eval_ja import load, SETS, phrases, prime, D, R
import judge
MOD = set('がぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽぁぃぅぇぉっゃゅょ')
taps = lambda s: sum(2 if c in MOD else 1 for c in s)
def strip_particle(p):
    """「会議を」→「会議」。語の後ろの助詞は目的の語に含めない"""
    ws = judge._t(p[1])
    r, g = p[0], p[1]
    while len(ws) > 1 and ws[-1].feature.pos1 == '助詞' and r.endswith(ws[-1].surface):
        r, g = r[:-len(ws[-1].surface)], g[:-len(ws[-1].surface)]; ws = ws[:-1]
    return (r, g)
def targets():
    out = []
    for l in open(D + 'ja_phrases.tsv'):
        if l[0] != '#': c, r, g = l.rstrip('\n').split('\t'); out.append(dict(set='定型句・よく使う語', ctx=c, read=r, gold=g))
    seen = {o['read'] for o in out}
    for it in load('ja_hand_final', 'ja_jsut_final'):
        t = it['ctx'] + it['gold'].split('|')[0]; pos = 0
        for p in phrases(t):
            if not p: continue
            p = strip_particle(p)
            i = t.find(p[1], pos)
            if i < 0: continue
            pos = i + len(p[1])
            if 3 <= len(p[0]) <= 9 and p[1] != p[0] and p[0] not in seen and i >= len(it['ctx']) - 1:
                seen.add(p[0]); out.append(dict(set='文中の語', ctx=t[:i], read=p[0], gold=p[1]))
    return out
def ev(e, it, mode, ctx):
    if mode != 'old':
        e('new')
        if ctx == 'cont' and it['ctx']: prime(e, it['ctx'])
        if ctx and it['ctx']: e('context', it['ctx'])
    st = e('steps', it['read']); e('cancel')
    ranks = [next((i + 1 for i, c in enumerate(s['cands']) if judge.strict(c, it['gold'])), 0) for s in st]
    k = next((i + 1 for i, r in enumerate(ranks) if 0 < r <= 3), 0)
    full = taps(it['read']) + 1
    used = taps(it['read'][:k]) + 1 if k else full
    return dict(it, first=k, ranks=ranks, full=full, used=used, top_half=[c for c in st[math.ceil(len(it['read']) / 2) - 1]['cands'][:3]])
def run(job):
    mode, ctx, items, learn = job
    e = Old() if mode == 'old' else Mozc()
    out = []
    if learn:  # 全部を1回ずつ使った後
        e('clear')
        for it in items:
            for g in it['gold'].split('|')[:1]:
                e('type', it['read'])
                if 'error' in e('pick', g): e('cancel')
    for it in items:
        if mode != 'old' and not learn: e('clear')
        out.append(ev(e, it, mode, ctx))
    e.close(); return out
def summ(rs):
    n = len(rs); h = lambda r: math.ceil(len(r['read']) / 2)
    f = lambda c: round(100 * sum(map(c, rs)) / n, 1)
    return dict(n=n, half3=f(lambda r: 0 < r['ranks'][h(r) - 1] <= 3), two3=f(lambda r: 0 < r['ranks'][1] <= 3), before_end3=f(lambda r: 0 < r['first'] < len(r['read'])), full3=f(lambda r: 0 < r['ranks'][-1] <= 3), saved=round(100 * (1 - sum(r['used'] for r in rs) / sum(r['full'] for r in rs)), 1), taps_full=sum(r['full'] for r in rs), taps_used=sum(r['used'] for r in rs))
if __name__ == '__main__':
    T = targets(); conf = [('old', None, False), ('mozc', None, False), ('mozc', 'text', False), ('mozc', 'cont', False), ('old', None, True), ('mozc', None, True)]
    jobs = [(m, c, T, l) for m, c, l in conf]
    with Pool(4) as p: rs = p.map(run, jobs, chunksize=1)
    out = {}
    for (m, c, l), r in zip(conf, rs):
        k = f"{m}{'_' + c if c else ''}{'_learned' if l else ''}"
        out[k] = {'all': summ(r), **{s: summ([x for x in r if x['set'] == s]) for s in dict.fromkeys(x['set'] for x in r)}, 'ctx': summ([x for x in r if x['ctx']]), 'rows': r}
        print(k, {a: b for a, b in out[k]['all'].items()}); print('    前文あり', out[k]['ctx'])
    json.dump(out, open(R + 'ja_pred.json', 'w'), ensure_ascii=False)
