"""砕けた話し言葉の変換。casual.tsv（自作）の奇数番を調整用、偶数番を最終評価用にする。
使い方: python3 eval_casual.py <mozc_kbd> <mozc.data> <kana.lm> <word.wlm> <dev|test|all> [v]"""
import json, os, subprocess, sys, tempfile
exe, data, kana, rank, part = sys.argv[1:6]
Q = [l.rstrip('\n').split('\t') for l in open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'casual.tsv'), encoding='utf8')]
Q = {'dev': Q[::2], 'test': Q[1::2], 'all': Q}[part]
o = [f'fixdata\t{kana}', f'worddata\t{rank}', 'level\t10'] + ([f'stemdata\t{os.environ["STEM"]}'] if 'STEM' in os.environ else [])
for y, _ in Q: o += ['new', 'fix\t1', 'context\t', 'type\t' + y, 'cancel', 'new', 'type\t' + y, 'space', 'cancel']
h = o.index('new')
with tempfile.TemporaryDirectory() as t: r = subprocess.run([exe, '--data=' + data, '--profile=' + t], input='\n'.join(o) + '\n', capture_output=True, text=True).stdout.split('\n')[h:]
a = b = c = 0
for i, (y, w) in enumerate(Q):
    q = json.loads(r[i * 9 + 3]).get('cands', []); s = ''.join(x[1] for x in json.loads(r[i * 9 + 7]).get('preedit', [])); w = w.split('|')
    x, z, k = q[:1] != [] and q[0] in w or (q[:1] == [] and y in w), any(p in w for p in q[:3]), s in w; a += x; b += z; c += k
    if len(sys.argv) > 6 and not (x and k): print('○' if x else '△' if z else '×', y, w[0], '|', *q[:5], '| 変換キー:', s)
print(f'{part} {len(Q)}問: 1番目 {a} ({a/len(Q):.1%}) 3番目まで {b} ({b/len(Q):.1%}) 変換キー {c} ({c/len(Q):.1%})')
