"""日本語の変換を測る。  eval_ja.py dev|final"""
import json, re, sys, os
from multiprocessing import Pool
import jaconv
from engines import Mozc, Old
import judge
D = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../data/')
R = os.environ.get('KBD_RESULTS') or os.path.join(os.path.dirname(os.path.abspath(__file__)), '../results/')
def load(*fs): return [dict(zip(('cat', 'ctx', 'read', 'gold'), l.rstrip('\n').split('\t')), src=f.split('_')[1]) for f in fs for l in open(D + f + '.tsv') if l[0] != '#']
SETS = {'dev': ('ja_hand_dev', 'ja_jsut_dev'), 'final': ('ja_hand_final', 'ja_jsut_final', 'ja_ajimee')}

def phrases(ctx):
    """前の文章を文節に分け、(読み, 表記) を返す"""
    out = []
    for w in judge._t(ctx):
        f = w.feature
        k = jaconv.kata2hira(f.kana) if f.kana and f.kana != '*' else None
        if re.fullmatch('[ぁ-ゖー]+', w.surface): k = w.surface
        if f.pos1 in ('補助記号', '記号', '空白') or k is None: out.append(None); continue
        if out and out[-1] and f.pos1 in ('助詞', '助動詞', '接尾辞'): out[-1] = (out[-1][0] + k, out[-1][1] + w.surface)
        elif out and out[-1] and out[-1][2:] == ('名詞',) and f.pos1 == '名詞': out[-1] = (out[-1][0] + k, out[-1][1] + w.surface, '名詞')
        else: out.append((k, w.surface, f.pos1) if f.pos1 in ('名詞', '接頭辞') else (k, w.surface))
        if out[-1][2:] == ('接頭辞',): out[-1] = out[-1][:2] + ('名詞',)
    return out
def prime(e, ctx, n=2):
    """直前の n 文節を Mozc で実際に打って確定する（続けて打っている状態を再現）"""
    ps = phrases(ctx); tail = []
    while ps and ps[-1] and len(tail) < n: tail.insert(0, ps.pop())
    ok = 0
    for p in tail:
        e('type', p[0]); r = e('pick', p[1])
        if 'error' in r: e('cancel'); e('new'); ok = 0
        else: ok += 1
    return ok

def run(job):
    mode, items = job
    e = Old() if mode == 'old' else Mozc('mozc_kbd_ctx' if mode == 'patch' else None)
    out = []
    for it in items:
        if mode != 'old': e('clear')   # 学習なしの状態で測る
        primed = None
        if mode == 'cont' and it['ctx']: primed = prime(e, it['ctx'])
        if mode in ('text', 'patch', 'cont') and it['ctx']: e('context', it['ctx'])
        bar = e('type', it['read'])['cands']
        sp = ''.join(s[1] for s in e('space')['preedit'])
        e('cancel')
        rank = lambda f: next((i + 1 for i, c in enumerate(bar) if f(c, it['gold'])), 0)
        out.append(dict(it, mode=mode, primed=primed, bar=bar[:5], space=sp, rs=rank(judge.strict), rl=rank(judge.loose), ss=judge.strict(sp, it['gold']), sl=judge.loose(sp, it['gold'])))
    e.close(); return out
def rates(rs):
    n = len(rs); p = lambda f: round(100 * sum(map(f, rs)) / n, 1)
    return dict(n=n, top1_strict=p(lambda r: r['rs'] == 1), top5_strict=p(lambda r: 0 < r['rs'] <= 5), top1=p(lambda r: r['rl'] == 1), top5=p(lambda r: 0 < r['rl'] <= 5), space_strict=p(lambda r: r['ss']), space=p(lambda r: r['sl']))
if __name__ == '__main__':
    sp = sys.argv[1]; items = load(*SETS[sp]); jobs = []
    for m in ('old', 'none', 'text', 'cont', 'patch'):
        k = 2 if m == 'old' else 4
        jobs += [(m, items[i::k]) for i in range(k)]
    with Pool(4) as p: rows = [r for x in p.map(run, jobs, chunksize=1) for r in x]
    res = {}
    for m in ('old', 'none', 'text', 'cont', 'patch'):
        g = [r for r in rows if r['mode'] == m]
        res[m] = {'all': rates(g), 'ctx': rates([r for r in g if r['ctx']])}
        for c in sorted({(r['src'], r['cat']) for r in g}): res[m]['/'.join(c)] = rates([r for r in g if (r['src'], r['cat']) == c])
        print(m, res[m]['all']); print('   前文あり', res[m]['ctx'])
    c = [r for r in rows if r['mode'] == 'cont' and r['ctx']]
    print('続けて打つ再現ができた割合', sum(bool(r['primed']) for r in c), '/', len(c))
    json.dump({'rates': res, 'rows': rows}, open(R + f'ja_{sp}.json', 'w'), ensure_ascii=False)
