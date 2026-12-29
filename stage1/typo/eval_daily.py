"""ふだんの言い回し（ja_phrases, ja_hand_dev）に、種類ごとに打ち間違いを1つ入れて、3番目までに正解が出るか。 eval_daily.py <実行ファイル> <データ> <表> [fixpの値] [final]"""
import sys, os, random
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)) + '/../eval')
from eval_typo import near, flick
from engines import Mozc
import judge
b, d, lm = sys.argv[1:4]; D = os.path.dirname(os.path.abspath(__file__)) + '/../data/'
I = []
for f in (['ja_hand_final.tsv'] if 'final' in sys.argv else ['ja_phrases.tsv', 'ja_hand_dev.tsv']):
    for l in open(D + f, encoding='utf8'):
        if l[0] != '#':
            c, r, g = l.rstrip('\n').split('\t')[-3:]
            if 4 <= len(r) <= 16: I.append((c, r, g.split('|')))
def mk(r, k, rng):
    for _ in range(80):
        i = rng.randrange(len(r))
        if k in '隣向き': n = (near if k == '隣' else flick)(r[i], rng); x = n and r[:i] + n + r[i + 1:]
        elif k == '抜け': x = r[:i] + r[i + 1:] if i else None
        elif k == '2回': x = r[:i] + r[i] + r[i:]
        elif k == '入替': x = r[:i] + r[i + 1] + r[i] + r[i + 2:] if i + 1 < len(r) else None
        else:
            j = 'かがきぎくぐけげこごさざしじすずせぜそぞただちぢつづてでとどはばひびふぶへべほぼやゃゆゅよょつっ'; p = j.rfind(r[i]); x = r[:i] + j[p ^ 1] + r[i + 1:] if p >= 0 else None
        if x and x != r: return x
e = Mozc(b, d); e('clear'); print(e('fixdata', '/home/user/build/' + lm), len(I), '問')
p = [a for a in sys.argv[4:] if ',' in a]
if p: e('fixp', *p[0].split(','))
for k in ('隣', '向き', '゛小', '2回', '入替', '抜け'):
    rng = random.Random(5); n = a = z = 0; ng = []; ok = []
    for c, r, g in I:
        x = mk(r, k, rng)
        if not x: continue
        e('new'); e('context', c); q = e('type', x)['cands'][:3]; e('cancel'); h = [any(judge.loose(w, y) for y in g) for w in q]
        n += 1; a += any(h[:1]); z += any(h); (ok if any(h) else ng).append(f'{x}→{g[0]}' + ('' if any(h) else f' {q}'))
    print(k, n, f'1番目 {100*a/n:.0f}% 3番目まで {100*z/n:.0f}%'); print('   ○', ' / '.join(ok[:7])); print('   ×', ' / '.join(ng[:7]))
