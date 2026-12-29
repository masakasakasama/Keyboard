"""打ち間違いを混ぜた入力で、正しい言葉が候補に出るか。と、正しい入力をじゃましないか。
  eval_typo.py dev|final 名前=実行ファイル:データ[:表[:fixpの値,…]] …
打ち間違いは作り物: 1問に1か所。隣のキー60% / フリックの向き20% / 1字抜け8% / 同じ字を2回8% / 前後の入れ替わり4%。本人の実際の間違いではない。"""
import sys, os, random, json, re
from multiprocessing import Pool
sys.path.insert(0, os.path.dirname(__file__) + '/../eval')
import eval_big, judge
from engines import Mozc
G = [['あいうえお', 'かきくけこ', 'さしすせそ'], ['たちつてと', 'なにぬねの', 'はひふへほ'], ['まみむめも', 'や_ゆ_よ', 'らりるれろ'], ['_____', 'わをんー_', '_____']]
AT = {ch: (r, c, d) for r in range(4) for c in range(3) for d, ch in enumerate(G[r][c]) if ch != '_'}
BASE = dict(zip('がぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽぁぃぅぇぉっゃゅょ', 'かきくけこさしすせそたちつてとはひふへほはひふへほあいうえおつやゆよ'))
def near(ch, rng):   # 隣のキーを押す
    m = ch in BASE; b = BASE.get(ch, ch)
    if b not in AT: return None
    r, c, d = AT[b]; o = [G[r + y][c + x][d] for y, x in ((0, 1), (0, -1), (1, 0), (-1, 0)) if 0 <= r + y < 4 and 0 <= c + x < 3]
    o = [x for x in o if x != '_']
    if not o: return None
    n = rng.choice(o)
    if m: n = next((k for k, v in BASE.items() if v == n), n)
    return n
def flick(ch, rng):
    m = ch in BASE; b = BASE.get(ch, ch)
    if b not in AT: return None
    r, c, d = AT[b]; o = [x for x in G[r][c] if x not in ('_', b)]; n = rng.choice(o) if o else None
    if n and m: n = next((k for k, v in BASE.items() if v == n), n)
    return n
def typo(r, rng):
    for _ in range(50):
        i = rng.randrange(len(r)); q = rng.random()
        if q < .8:
            n = (near if q < .6 else flick)(r[i], rng)
            if n and n != r[i]: return r[:i] + n + r[i + 1:], '隣' if q < .6 else '向き'
        elif q < .88 and 0 < i: return r[:i] + r[i + 1:], '抜け'
        elif q < .96: return r[:i] + r[i] + r[i:], '2回'
        elif i + 1 < len(r) and r[i] != r[i + 1]: return r[:i] + r[i + 1] + r[i] + r[i + 2:], '入替'
def run(j):
    (n, b, d, lm, pr), its = j; e = Mozc(b, d); e('clear'); o = []
    if lm: assert e('fixdata', '/home/user/build/' + lm) == {}
    if pr: e('fixp', *pr.split(','))
    for r, g, c, t, k in its:
        x = []
        for y in (r, t):
            e('new'); e('context', c); x.append(e('type', y)['cands']); e('cancel')
        o.append((g, r, t, k, [judge.loose(w, g) for w in x[0][:3]], [judge.loose(w, g) for w in x[1][:5]], x[0][:3], x[1][:5]))
    e.close(); return o
if __name__ == '__main__':
    its = [x for x in eval_big.items(sys.argv[1]) if len(x[0]) <= 14]; D = os.path.dirname(__file__) + '/../data/'
    if sys.argv[1] == 'dev': its = its[:int(os.environ.get('N', 600))]
    for f in ['ja_newwords.tsv'] if sys.argv[1] == 'final' else []: its += [(a, b.split('|')[0], '') for a, b in (l.rstrip('\n').split('\t') for l in open(D + f) if l[0] != '#')]
    rng = random.Random(7); its = [(r, g, c, *typo(r, rng)) for r, g, c in its]
    conf = []
    for a in sys.argv[2:]:
        n, v = a.split('=', 1); v = v.split(':'); conf.append((n, v[0], v[1], v[2] if len(v) > 2 else '', v[3] if len(v) > 3 else ''))
    with Pool(4) as p: rs = p.map(run, [(c, its[i::4]) for c in conf for i in range(4)], chunksize=1)
    R = {c[0]: [x for y in rs[k * 4:k * 4 + 4] for x in y] for k, c in enumerate(conf)}
    base = R[conf[0][0]]
    for n, o in R.items():
        q = lambda f: round(100 * sum(map(f, o)) / len(o), 1); ks = {}
        for x in o: ks.setdefault(x[3], []).append(any(x[5][:3]))
        worse = sum(bool(a[4] and a[4][0]) and not (b[4] and b[4][0]) for a, b in zip(base, o))
        print(n, len(o), '| 間違い入力→正解 1番目', q(lambda x: any(x[5][:1])), '3番目まで', q(lambda x: any(x[5][:3])), '| 正しい入力 1番目', q(lambda x: any(x[4][:1])), '3番目まで', q(lambda x: any(x[4])), '1番目が悪化', worse, '|', {k: f'{round(100 * sum(v) / len(v))}%({len(v)})' for k, v in ks.items()})
    if os.environ.get('SHOW'):
        o = R[conf[-1][0]]
        for a, b in [x for x in zip(base, o) if x[0][4][:1] == [True] and x[1][4][:1] != [True]][:15]: print('悪化', b[1], b[0], b[6])
        for x in [x for x in o if not any(x[5][:3])][:20]: print('直らず', x[3], x[2], '←', x[0], x[7])
