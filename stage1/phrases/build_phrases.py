"""言い回し辞書を作る。日本語ウェブコーパス2010 の形態素 N-gram（頻度1000以上）から、
文節として切れのよいつながりだけを取り出し、Mozc の辞書形式で書き出す。
  build_phrases.py <N-gramのフォルダ> <mozcのdictionary_oss> <出力>
費用は Mozc の辞書にもある語で目盛りを合わせる（-500*log(確率)+ずれの中央値）。"""
import sys, re, glob, math, lzma, statistics, collections
from multiprocessing import Pool
import fugashi, jaconv
src, dic, outf = sys.argv[1:4]
MIN = {1: 5000, 2: 4000, 3: 3000, 4: 2000, 5: 1500, 6: 1000, 7: 1000}
JA = re.compile('^[ぁ-ゖァ-ヺー一-鿿々]+$')
CONTENT = {'名詞', '代名詞', '動詞', '形容詞', '形状詞', '副詞', '接続詞', '連体詞', '感動詞', '接頭辞'}
tag = None
def init():
    global tag; tag = fugashi.Tagger()
def cands(n):
    for l in lzma.open(f'{src}/{n}.xz', 'rt', encoding='utf8', errors='ignore'):
        g, c = l.rstrip('\n').rsplit('\t', 1); c = int(c)
        if c < MIN[n]: continue
        t = g.split(' ')
        s = ''.join(t)
        if JA.match(s) and len(s) <= 16: yield n, t, s, c
def check(x):
    n, t, s, c = x
    ws = tag(s)
    if any(not w.feature.kana or w.feature.kana == '*' for w in ws): return None
    f, l = ws[0].feature, ws[-1].feature
    if f.pos1 not in CONTENT or f.pos2 == '非自立可能' and f.pos1 in ('動詞', '形容詞'): return None
    if n > 1:
        if t[-1] in ('さ', 'せ', 'れ', 'ござい', 'まし', 'でし'): return None
        if re.search('ブログ|名無し|ゲスト|トラックバック|コメントを|サイト|ページ|キーワード|クリック|記事|ああ', s): return None  # ウェブページの決まり文句
        cf = l.cForm or ''
        if l.pos1 in ('動詞', '形容詞', '助動詞'):
            if not cf.startswith(('終止形', '意志推量形', '命令形')): return None
            if l.pos1 == '助動詞' and ws[-1].surface in ('だ', 'な', 'た') and n > 5: return None
        elif l.pos1 == '助詞':
            if l.pos2 not in ('終助詞', '接続助詞') or ws[-1].surface in ('が', 'と', 'し'): return None
        elif l.pos1 in ('名詞', '副詞', '感動詞', '接尾辞'):
            if n > 2 or any(w.feature.pos1 in ('助詞', '助動詞') for w in ws): return None
            if l.pos1 == '名詞' and l.pos2 == '数詞' or f.pos2 == '数詞': return None
        else: return None
        if n > 2 and sum(w.feature.pos1 == '名詞' for w in ws) > 2: return None
    r = ''.join(w.surface if re.fullmatch('[ぁ-ゖー]+', w.surface) else jaconv.kata2hira(w.surface) if re.fullmatch('[ァ-ヺー]+', w.surface) else jaconv.kata2hira(w.feature.kana) for w in ws)
    return (n, t, s, r, c) if re.fullmatch('[ぁ-ゔー]+', r) else None
def main():
    ent = {}; bysurf = collections.defaultdict(list)
    for fn in glob.glob(f'{dic}/dictionary0*.txt'):
        for l in open(fn, encoding='utf8'):
            k, a, b, w, v = l.rstrip('\n').split('\t')[:5]; e = (int(w), int(a), int(b))
            if (k, v) not in ent or e < ent[k, v]: ent[k, v] = e
            bysurf[v].append((k, e))
    bad = {l.strip() for l in open(f'{dic}/suggestion_filter.txt') if l[0] != '#'}; bad = {b for b in bad if len(b) > 1}
    total = sum(int(l.rsplit('\t', 1)[1]) for l in lzma.open(f'{src}/1.xz', 'rt', encoding='utf8'))
    rows = []
    with Pool(4, init) as p:
        for n in MIN:
            r = [x for x in p.imap_unordered(check, cands(n), 2000) if x]; print(n, len(r), flush=True); rows += r
    best = {}
    for n, t, s, r, c in rows:
        if (r, s) not in best or c > best[r, s][1]: best[r, s] = (t, c)
    lp = lambda c: -500 * math.log(c / total)
    off = statistics.median(ent[k][0] - lp(c) for k, (t, c) in best.items() if k in ent and len(t) == 1)
    print('目盛りのずれ', off, '合計', total)
    def edge(surf, read, first):
        es = [e for k, e in bysurf.get(surf, []) if (read.startswith(k) if first else read.endswith(k))]
        return min(es) if es else None
    idd = dict(l.rstrip('\n').split(' ', 1) for l in open(f'{dic}/id.def', encoding='utf8'))
    okl = lambda i: not re.match('助詞|助動詞|記号|BOS|その他|動詞,接尾|動詞,非自立|形容詞,非自立|名詞,接尾|名詞,非自立|形容詞,接尾', idd[str(i)])
    okr = lambda i: not re.search('未然|連用タ|体言接続特殊|接頭詞|仮定', idd[str(i)])
    out = []
    for (r, s), (t, c) in best.items():
        if (r, s) in ent or len(r) < 3 or any(b in s for b in bad): continue
        a, b = edge(t[0], r, True), edge(t[-1], r, False)
        if a and b and okl(a[1]) and okr(b[2]): out.append((r, a[1], b[2], max(0, round(lp(c) + off)), s, len(t), c))
    out.sort(key=lambda x: -x[-1])
    with open(outf, 'w') as f:
        for o in out: f.write('\t'.join(map(str, o)) + '\n')
    print('言い回し', len(out))
if __name__ == '__main__': main()
