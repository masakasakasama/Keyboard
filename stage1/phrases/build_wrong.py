"""ウェブの言い回しを実際に Mozc で変換させ、いちばん多い書き方と違うものが1番目に出たら、その言い回しを辞書に足す。
  build_wrong.py <N-gramのフォルダ> <mozcのdictionary_oss> <実行ファイル> <データ> <出力>
1つの読みに対し、いちばん多い書き方が SHARE 以上を占めるものだけを使う（人によって割れるものは触らない）。"""
import sys, os, re, math, pickle, collections, lzma
from multiprocessing import Pool
import fugashi, jaconv
src, dic, binf, data, outf = sys.argv[1:6]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)) + '/../eval')
MIN = {2: 2000, 3: 1500, 4: 1000, 5: 1000}; SHARE = float(os.environ.get('SHARE', .65))
JA = re.compile('^[ぁ-ゖァ-ヺー一-鿿々]+$'); CONTENT = {'名詞', '代名詞', '動詞', '形容詞', '形状詞', '副詞', '接続詞', '連体詞', '感動詞', '接頭辞'}
tag = None; eng = None
def init():
    global tag; tag = fugashi.Tagger()
def cands():
    for n in MIN:
        for l in lzma.open(f'{src}/{n}.xz', 'rt', encoding='utf8', errors='ignore'):
            g, c = l.rstrip('\n').rsplit('\t', 1); c = int(c); s = g.replace(' ', '')
            if c >= MIN[n] and 2 <= len(s) <= 12 and JA.match(s): yield g.split(' '), s, c
def check(x):
    t, s, c = x; ws = tag(s)
    if any(not w.feature.kana or w.feature.kana == '*' for w in ws): return None
    f, l = ws[0].feature, ws[-1].feature
    if f.pos1 not in CONTENT or f.pos2 in ('非自立可能', '数詞') and f.pos1 != '形容詞': return None
    if ws[-1].surface in ('さ', 'せ', 'れ', 'ござい', 'まし', 'でし', 'っ') or l.pos1 in ('接頭辞', '連体詞') or l.pos2 == '数詞': return None
    if l.pos1 in ('動詞', '形容詞', '助動詞') and re.match('未然形|語幹|仮定形|連用形-(促音便|撥音便|イ音便|ウ音便)', l.cForm or ''): return None
    if sum(w.feature.pos1 == '名詞' for w in ws) > 2 or any(w.feature.pos2 == '固有名詞' for w in ws): return None
    if re.search('ブログ|名無し|ゲスト|トラックバック|コメント|サイト|ページ|キーワード|クリック|記事|ああ', s): return None
    r = ''.join(jaconv.kata2hira(w.surface if re.fullmatch('[ぁ-ゖァ-ヺー]+', w.surface) else w.feature.kana) for w in ws)
    return (r, s, tuple(t), c) if re.fullmatch('[ぁ-ゔー]+', r) and 3 <= len(r) <= 14 else None
def conv(rs):
    global eng, J
    import judge as J
    from engines import Mozc
    if eng is None: eng = Mozc(binf, data); eng('clear')
    o = []
    for r, s, t, c, sh in rs:
        eng('new'); a = (eng('type', r)['cands'] or [''])[0]; eng('cancel')
        # 予測で長くなった1番目は、変換の間違いではない
        if a != s and not a.startswith(s) and not J.loose(a, s): o.append((r, s, t, c, sh, a))
    return o
if __name__ == '__main__':
    cache = '/home/user/build/wrong.rows'
    if not os.path.exists(cache):
        with Pool(4, init) as p: rows = [x for x in p.imap_unordered(check, cands(), 2000) if x]
        G = collections.defaultdict(list)
        for r, s, t, c in rows: G[r].append((c, s, t))
        Q = []
        for r, v in G.items():
            v.sort(reverse=True); sh = v[0][0] / sum(x[0] for x in v)
            if re.search('[一-鿿ァ-ヺ]', v[0][1]): Q.append((r, v[0][1], v[0][2], v[0][0], sh))
        pickle.dump(Q, open(cache, 'wb')); print('読み', len(G), '調べる', len(Q), flush=True)
    Q = pickle.load(open(cache, 'rb')); Q = [x for x in Q if x[4] >= SHARE and len(x[0]) <= 12]; Q.sort(key=lambda x: -x[3]); Q = Q[int(os.environ.get('FROM', 0)):int(os.environ.get('TO', 400000))]
    with Pool(4) as p: W = [x for y in p.imap_unordered(conv, [Q[i:i + 500] for i in range(0, len(Q), 500)]) for x in y]
    W.sort(key=lambda x: -x[3]); pickle.dump(W, open(outf, 'wb')); print('調べた', len(Q), '違った', len(W), flush=True)
    for x in W[:60] + W[1000:1040] + W[-20:]: print(x[0], x[1], x[3], round(x[4], 2), '今:', x[5])
