"""実際の文章（UD Japanese-GSD、CC BY-SA 4.0）から切り出した大量の問題で、変換を比べる。
  eval_big.py dev|final 名前=実行ファイル:データ ...
問題は読みが付けられる 2文節以上の切れ目。調整には train、最終評価には dev+test を使う。"""
import sys, re, os, json, random, glob
from multiprocessing import Pool
import jaconv
from engines import Mozc
import judge
C = os.environ.get('GSD', '/home/user/corp/UD_Japanese-GSD')
def items(sp):
    out = {}
    for f in (['train'] if sp == 'dev' else ['dev', 'test']):
        for t in re.findall(r'^# text = (.*)$', open(f'{C}/ja_gsd-ud-{f}.conllu', encoding='utf8').read(), re.M):
            pos = 0
            for m in re.finditer(r'[ぁ-ゖァ-ヺー一-鿿々]+', t):
                s = m[0]
                if not 5 <= len(s) <= 16 or not re.search('[一-鿿].*[ぁ-ゖ].*[一-鿿]', s): continue
                ws = judge._t(s)
                if any(not w.feature.kana or w.feature.kana == '*' or w.feature.pos2 in ('固有名詞', '数詞') for w in ws): continue
                r = ''.join(jaconv.kata2hira(w.surface if re.fullmatch('[ぁ-ゖァ-ヺー]+', w.surface) else w.feature.kana) for w in ws)
                if re.fullmatch('[ぁ-ゔー]+', r): out[r] = (r, s, t[:m.start()][-20:])
    v = sorted(out.values()); random.Random(1).shuffle(v); return v[:1500]
def run(j):
    b, d, its = j; e = Mozc(b, d); o = []; e('clear')
    for r, g, c in its:
        e('new'); e('context', c); cs = e('type', r)['cands']; sp = ''.join(s[1] for s in e('space')['preedit']); e('cancel')
        o.append((r, g, cs[:5], sp, judge.strict(cs[0], g) if cs else False, any(judge.strict(x, g) for x in cs[:3]), judge.loose(sp, g)))
    e.close(); return o
if __name__ == '__main__':
    its = items(sys.argv[1]); conf = [a.replace('=', ':').split(':') for a in sys.argv[2:]]; res = {}
    with Pool(4) as p:
        rs = p.map(run, [(b, d, its[i::4]) for _, b, d in conf for i in range(4)], chunksize=1)
    for k, (n, b, d) in enumerate(conf):
        o = res[n] = [x for y in rs[k * 4:k * 4 + 4] for x in y]; q = lambda i: round(100 * sum(x[i] for x in o) / len(o), 1)
        print(n, len(o), '1番目', q(4), '3番目まで', q(5), '変換キー（表記ゆれ可）', q(6))
    a, z = res[conf[0][0]], res[conf[-1][0]]
    good = [(x, y) for x, y in zip(a, z) if y[6] and not x[6]]; bad = [(x, y) for x, y in zip(a, z) if x[6] and not y[6]]
    print('直った', len(good), '悪くなった', len(bad))
    for t, l in (('直った', good), ('悪化', bad)):
        for x, y in l[:int(os.environ.get('SHOW', 25))]: print(t, x[1], '|', x[3], '→', y[3])
    json.dump(res, open(os.environ.get('OUT', '/dev/null'), 'w'), ensure_ascii=False)
