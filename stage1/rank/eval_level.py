"""予測変換の強さ（段）ごとに測る。 eval_level.py <実行ファイル> <データ> <問題.json> <珍しい語の一覧> <段>...
 半分N＝読みの半分を打った時点で、目当ての語がN番目までにある割合。全部N＝打ち終わった時点。
 直し＝ふだんの言い回しに1か所の打ち間違いを入れて、3番目までに正解が出る割合（6種類の平均）。
 じゃま＝辞書にない珍しい語を正しく打って、1番目が別の読みの言葉に変わる割合"""
import sys, os, json, math, random, time, io, contextlib
from multiprocessing import Pool
H = os.path.dirname(os.path.abspath(__file__)); sys.path[:0] = [H + '/../eval', H + '/../typo']
b, d, q, rare = sys.argv[1:5]; LV = sys.argv[5:]
A = sys.argv; sys.argv = ['x', b, d, 'kana_b.lm']; src = open(H + '/../typo/eval_daily.py').read().split('e = Mozc(b, d)')[0]; exec(src.replace('os.path.dirname(os.path.abspath(__file__))', repr(H + '/../typo')))
b, d, q, rare = A[1:5]; Q = json.load(open(q)); B = '/home/user/build/'
RARE = [l.split('\t')[0] for l in open(rare, encoding='utf8')]; random.Random(3).shuffle(RARE); RARE = RARE[:300]
def start(lv):
    e = Mozc(b, d); e('clear'); e('fixdata', B + 'kana_b.lm'); e('worddata', os.environ.get('WLM', B + 'w/word.wlm')); e('stemdata', os.environ.get('STEM', B + 'w/stem.wlm')); e('level', lv); return e
def pred(a):
    lv, it = a; e = start(lv); r = []; t = n = 0
    for x in it:
        e('new'); e('fix', '1'); e('context', x['ctx']); z = time.time(); st = e('steps', x['read']); t += time.time() - z; n += len(st); e('cancel')
        rk = [next((i + 1 for i, c in enumerate(s['cands'][:20]) if judge.strict(c, x['gold'])), 0) for s in st]; L = len(rk); h = rk[math.ceil(L / 2) - 1]
        k = next((i + 1 for i, y in enumerate(rk) if 0 < y <= 3), L); r.append((h == 1, 0 < h <= 3, 0 < h <= 8, rk[-1] == 1, 0 < rk[-1] <= 3, L - k, L + 1))
    e.close(); return lv, r, t, n
def typo(lv):
    e = start(lv); hit = n = 0; e('fix', '1')
    for k in ('隣', '向き', '゛小', '2回', '入替', '抜け'):
        rng = random.Random(5)
        for c, r, g in I:
            x = mk(r, k, rng)
            if x: e('new'); e('context', c); w = e('type', x)['cands'][:3]; e('cancel'); n += 1; hit += any(judge.loose(a, y) for a in w for y in g)
    bad = 0
    for y in RARE:
        o = []
        for on in '01': e('fix', on); e('new'); o.append(e('type', y)['cands'][:1]); e('cancel')
        bad += o[0] != o[1]
    e.close(); return lv, 100 * hit / n, 100 * bad / len(RARE)
if __name__ == '__main__':
    with Pool(4) as p:
        T = p.map_async(typo, LV, 1); P = {}
        for lv, r, t, n in p.imap_unordered(pred, [(lv, Q[i::4]) for lv in LV for i in range(4)]): x = P.setdefault(lv, [[], 0, 0]); x[0] += r; x[1] += t; x[2] += n
        for lv, h, bad in T.get():
            r, t, n = P[lv]; s = [100 * sum(c) / len(r) for c in list(zip(*r))[:5]]
            print(f'段{lv:>2} 半分1 {s[0]:.1f} 半分3 {s[1]:.1f} 半分8 {s[2]:.1f} 全部1 {s[3]:.1f} 全部3 {s[4]:.1f} 省けた字 {100 * sum(x[5] for x in r) / sum(x[6] for x in r):.1f}% | 直し {h:.1f} じゃま {bad:.1f}% | 1字 {1000 * t / n:.1f}ミリ秒', flush=True)
