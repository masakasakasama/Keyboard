"""文をまるごと打ったときの変換。 eval_sent.py <mozc_kbd> <mozc.data> <kana> <word.wlm> <dev|final|new|fresh> [差を見る相手の結果.json] 
結果は OUT（環境変数）に書く。1番目・変換キーの両方を、完全一致と、かな書きの違いを許した一致で数える"""
import json, os, subprocess, sys, tempfile
from multiprocessing import Pool
D = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, D); import judge
exe, data, kana, rank, part = sys.argv[1:6]; S = os.environ.get('SENT', '/tmp/claude-0/s/835255991405/scratchpad/sent')
def rd(f, a=0, b=1, n=None, m=0):
    q = [l.rstrip('\n').split('\t') for l in open(f, encoding='utf8') if not l.startswith('#')]
    return [('', x[0], x[1]) if len(x) == 2 else tuple(x[-3:]) for x in q[a::b]][m:n]
T = {'new': {'離れた語': rd(D + '/context.tsv', 1, 2), 'JSUT新': rd(S + '/jsut_dev.tsv', m=1000, n=3000), 'GSD新': rd(S + '/gsd_train.tsv', m=600, n=2000)},
     'fresh': {'GSD未使用': rd(S + '/gsd_train.tsv', m=2000)},
     'dev': {'離れた語': rd(D + '/context.tsv', 0, 2), '同音語': rd(D + '/homophone.tsv', 0, 2), '砕けた': rd(D + '/casual.tsv', 0, 2), '自作文': rd(D + '/../data/ja_hand_dev.tsv'), 'JSUT': rd(S + '/jsut_dev.tsv', n=1000), 'GSD': rd(S + '/gsd_train.tsv', n=600)},
     'final': {'同音語': rd(D + '/homophone.tsv', 1, 2), '砕けた': rd(D + '/casual.tsv', 1, 2), '自作文': rd(D + '/../data/ja_hand_final.tsv'), 'JSUT': rd(D + '/../data/ja_jsut_final.tsv'), 'GSD': rd(S + '/gsd_test.tsv'), 'AJIMEE': rd(D + '/../data/ja_ajimee.tsv')}}[part]
Q = [(k, *x) for k, v in T.items() for x in v]
def run(k):
    o = [f'fixdata\t{kana}', f'worddata\t{rank}', 'level\t10'] + ([f'stemdata\t{os.environ["STEM"]}'] if 'STEM' in os.environ else []) + [x for x in os.environ.get('KNOBS', '').split(';') if x]; h = len(o)
    for _, c, y, _g in Q[k::4]: o += ['new', 'fix\t1', 'context\t' + c, 'type\t' + y, 'cancel', 'new', 'context\t' + c, 'type\t' + y, 'space', 'cancel']
    with tempfile.TemporaryDirectory() as t: r = subprocess.run([exe, '--data=' + data, '--profile=' + t], input='\n'.join(o) + '\n', capture_output=True, text=True).stdout.split('\n')[h:]
    z = []
    for i, (s, c, y, g) in enumerate(Q[k::4]):
        q = json.loads(r[i * 10 + 3]).get('cands', []); v = ''.join(x[1] for x in json.loads(r[i * 10 + 8]).get('preedit', []))
        z.append([s, c, y, g, q[:6], v] + [int(f(x, g)) for x in ((q or [y])[0], v) for f in (judge.strict, judge.loose)] + [int(any(judge.loose(x, g) for x in q[:3]))])
    return z
if __name__ == '__main__':
    with Pool(4) as p: R = [x for z in p.map(run, range(4)) for x in z]
    for s in list(T) + ['計']:
        x = [r for r in R if s in (r[0], '計')]; n = len(x); print(f'{s}\t{n}\t' + '\t'.join(f'{100 * sum(r[j] for r in x) / n:.1f}' for j in (6, 7, 10, 8, 9)))
    if os.environ.get('OUT'): json.dump(R, open(os.environ['OUT'], 'w'), ensure_ascii=False)
    if len(sys.argv) > 6:
        P = {(x[0], x[1], x[2]): x for x in json.load(open(sys.argv[6]))}; n = 0
        for r in R:
            p = P[r[0], r[1], r[2]]
            if p[9] != r[9]: print('良' if r[9] else '悪', r[0], '|', p[5], '→', r[5], '|', r[3])
