"""正しく打っている人のじゃまをしないか。 eval_harm.py <実行ファイル> <データ> <表> <珍しい語の一覧(読み TAB 表記)> <fixpの値> …
 1) 辞書にない珍しい語を正しく打ったとき、1番目が別の読みの言葉に変わる割合  2) 文を1字ずつ打つ途中で、1番目が変わる割合  3) 1字ごとの時間"""
import sys, os, time, random
from multiprocessing import Pool
sys.path.insert(0, os.path.dirname(__file__) + '/../eval')
import eval_big
from engines import Mozc
b, d, lm, rare = sys.argv[1:5]
R = [l.split('\t')[0] for l in open(rare, encoding='utf8')]; random.Random(3).shuffle(R); R = R[:500]
I = eval_big.items('dev')[600:760]
def run(p):
    e = Mozc(b, d); e('clear'); e('fixdata', '/home/user/build/' + lm); e('fixp', *p.split(',')); o = [0, 0, 0, 0]; T = [0, 0]
    def top(y, on): e('fix', str(on)); e('new'); t = time.time(); c = e('type', y)['cands'][:3]; T[on] += time.time() - t; e('cancel'); return c
    for y in R: a, z = top(y, 0), top(y, 1); o[0] += a[:1] != z[:1]; o[1] += a[:1] != [] and a[0] not in z
    n = 0
    for y, g, c in I:
        for k in range(3, len(y)): a, z = top(y[:k], 0), top(y[:k], 1); n += 1; o[2] += a[:1] != z[:1]; o[3] += a[0] not in z
    return f'{p}: 珍しい語 {len(R)}語 1番目が変わる {o[0]} 3番目までから消える {o[1]} | 途中 {n}回 1番目が変わる {o[2]} 消える {o[3]} | 1字 {1000*T[0]/(n+len(R)):.1f}→{1000*T[1]/(n+len(R)):.1f} ms'
with Pool(4) as p:
    for x in p.imap(run, sys.argv[5:]): print(x)
