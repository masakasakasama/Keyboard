"""数字の言い方の辞書を作る（さんじ→3時、じゅっぷんご→10分後、にせんえん→2000円、日付など）。
  build_numbers.py <N-gramのフォルダ> <mozcのdictionary_oss> <出力>
読みは規則で作る。出やすさは日本語ウェブコーパス2010 の「数字＋助数詞」の回数で決める。"""
import sys, re, glob, lzma, math, statistics, itertools
src, dic, outf = sys.argv[1:4]
ONE = ['', 'いち', 'に', 'さん', 'よん', 'ご', 'ろく', 'なな', 'はち', 'きゅう']
def num(n):   # 0〜9999 と、万の単位
    if n >= 10000: a, b = divmod(n, 10000); return [x + 'まん' + y for x in num(a) for y in (num(b) if b else [''])]
    if n == 0: return ['ぜろ']
    o = ''
    t, n2 = divmod(n, 1000); h, n3 = divmod(n2, 100); j, k = divmod(n3, 10)
    if t: o += {1: 'せん', 3: 'さんぜん', 8: 'はっせん'}.get(t, ONE[t] + 'せん')
    if h: o += {1: 'ひゃく', 3: 'さんびゃく', 6: 'ろっぴゃく', 8: 'はっぴゃく'}.get(h, ONE[h] + 'ひゃく')
    if j: o += ('' if j == 1 else ONE[j]) + 'じゅう'
    last = {4: ['よん', 'し'], 7: ['なな', 'しち'], 9: ['きゅう', 'く']}.get(k, [ONE[k]])
    return [o + x for x in last]
# 助数詞: 表記, ふつうの読み, 型。h=は行（分・本・杯…）, k=か行, s=さ行・た行, n=変化なし
CT = [('分', 'ふん', 'h'), ('本', 'ほん', 'b'), ('杯', 'はい', 'b'), ('匹', 'ひき', 'b'), ('泊', 'はく', 'h'), ('票', 'ひょう', 'b'), ('回', 'かい', 'k'), ('回目', 'かいめ', 'k'), ('階', 'かい', 'K'), ('個', 'こ', 'k'), ('件', 'けん', 'k'), ('ヶ月', 'かげつ', 'k'), ('ヶ所', 'かしょ', 'k'),
      ('冊', 'さつ', 's'), ('歳', 'さい', 's'), ('週間', 'しゅうかん', 's'), ('週目', 'しゅうめ', 's'), ('点', 'てん', 's'), ('頭', 'とう', 's'), ('秒', 'びょう', 'n'), ('番', 'ばん', 'n'), ('番目', 'ばんめ', 'n'), ('枚', 'まい', 'n'), ('台', 'だい', 'n'), ('倍', 'ばい', 'n'), ('度', 'ど', 'n'), ('度目', 'どめ', 'n'), ('名', 'めい', 'n'), ('円', 'えん', 'y'), ('年', 'ねん', 'y'), ('年間', 'ねんかん', 'y'), ('年目', 'ねんめ', 'y'), ('年生', 'ねんせい', 'y'), ('年ぶり', 'ねんぶり', 'y'),
      ('時間', 'じかん', 't'), ('時', 'じ', 't'), ('時半', 'じはん', 't'), ('時頃', 'じごろ', 't'), ('時過ぎ', 'じすぎ', 't'), ('人', 'にん', 'p'), ('人分', 'にんぶん', 'p'), ('人目', 'にんめ', 'p'), ('月', 'がつ', 'm'), ('日', 'にち', 'd'), ('日間', 'にちかん', 'D'), ('位', 'い', 'n'), ('号', 'ごう', 'n'), ('段', 'だん', 'n'), ('話', 'わ', 'n'), ('巻', 'かん', 'k'), ('%', 'ぱーせんと', 'k'), ('km', 'きろめーとる', 'k'), ('kg', 'きろぐらむ', 'k'), ('cm', 'せんちめーとる', 'n'), ('cm', 'せんち', 'n'), ('m', 'めーとる', 'n'), ('g', 'ぐらむ', 'n'), ('ml', 'みりりっとる', 'n')]
def stem(r, a): return r[:-len(a[0])] + a[1] if r.endswith(a[0]) else None
def read(n, y, ty):
    R = num(n); o = []
    for r in R:
        e = n % 10; x = [r + y]
        if ty in 'hbksK':
            if r.endswith('し') and e == 4 or r.endswith('く') and e == 9: continue
            cut = {1: ('いち', 'いっ'), 8: ('はち', 'はっ'), 0: ('じゅう', 'じゅっ')}.get(e)
            if e == 6 and ty in 'hbkK': cut = ('ろく', 'ろっ')
            if n % 100 == 0 and ty in 'hbkK': cut = ('ひゃく', 'ひゃっ')
            hy = {'h': 'ぱぴぷぺぽ', 'b': 'ぱぴぷぺぽ'}.get(ty); y2 = 'はひふへほ'.find(y[0]) >= 0 and hy and hy['はひふへほ'.find(y[0])] + y[1:] or y
            if cut and stem(r, cut) is not None and n: x = [stem(r, cut) + y2] + ([r[:-3] + 'じっ' + y2] if e == 0 and r.endswith('じゅう') else []) + ([r + y] if e in (6, 8) else [])
            elif ty == 'h' and e in (3, 4): x = [r + y2]
            elif ty == 'b' and e == 3 or n % 10000 == 1000 and ty == 'b': x = [r + 'ばびぶべぼ'['はひふへほ'.find(y[0])] + y[1:]]
            elif y == 'かい' and e == 3 and ty == 'K': x = [r + 'がい', r + 'かい']
        elif ty in 'ty':
            if e == 4: x = [r[:-2] + 'よ' + y] if r.endswith('よん') else []
            if ty == 't' and e == 9: x = [r + y] if r.endswith('く') else ([r + y] if y == 'じかん' and 0 else [])
            if ty == 'y' and e == 9 and r.endswith('く') or ty == 'y' and e == 7 and r.endswith('しち'): x = []
            if y == 'えん' and e == 4: x = [r + y] if r.endswith('よん') else []; x += [r[:-2] + 'よえん'] if r.endswith('よん') else []
        elif ty == 'p':
            if n in (1, 2): x = []
            if e == 4: x = [r[:-2] + 'よ' + y] if r.endswith('よん') else []
            if e == 9 and r.endswith('く') and not r.endswith('きゅう'): x = []
        elif ty == 'm': x = [r + y] if not (e == 4 and r.endswith('よん') or e == 7 and r.endswith('なな') or e == 9 and r.endswith('きゅう')) else []
        elif ty in 'dD':
            sp = {1: 'ついたち', 2: 'ふつか', 3: 'みっか', 4: 'よっか', 5: 'いつか', 6: 'むいか', 7: 'なのか', 8: 'ようか', 9: 'ここのか', 10: 'とおか', 14: 'じゅうよっか', 20: 'はつか', 24: 'にじゅうよっか'}
            if n in sp: x = [sp[n] + ('かん' if ty == 'D' else '')]
            if n == 1 and ty == 'D': x = ['いちにちかん']
            elif e in (7, 9) and n > 10 and r.endswith(('なな', 'きゅう')): x = []
        else:
            if e == 4 and r.endswith('し') or e == 9 and r.endswith('く') and not r.endswith('きゅう') or e == 7 and r.endswith('しち'): continue
        o += x
    return list(dict.fromkeys(o))
RNG = {'月': range(1, 13), '日': range(1, 32), '時': range(1, 25), '時半': range(1, 24), '時頃': range(1, 25), '時過ぎ': range(1, 25), '分': range(1, 61), '秒': range(1, 61), '年生': range(1, 7), '円': list(range(10, 100, 10)) + list(range(100, 1000, 10)) + list(range(1000, 10000, 100)) + list(range(10000, 1000000, 1000)) + [10**4 * k for k in range(100, 1001, 10)], '年': list(range(1, 101)) + list(range(1900, 2051))}
D = ''.maketrans('０１２３４５６７８９％', '0123456789%')
N = {}; tot = 0
for l in lzma.open(f'{src}/1.xz', 'rt', encoding='utf8'): tot += int(l.rsplit('\t', 1)[1])
for f in (2, 3, 4):
    for l in lzma.open(f'{src}/{f}.xz', 'rt', encoding='utf8', errors='ignore'):
        if l[0] in '0123456789０１２３４５６７８９' and (g := l.rstrip('\n').rsplit('\t', 1)): s = g[0].replace(' ', '').translate(D); N[s] = N.get(s, 0) + int(g[1])
# 目盛り: Mozc の辞書にある「漢数字＋助数詞」などではなく、ふつうの2語の言い回しと同じ式（build_phrases.py）
have = {}; one = {}
for l in lzma.open(f'{src}/1.xz', 'rt', encoding='utf8'): w, c = l.rstrip('\n').rsplit('\t', 1); one[w] = int(c)
d = []; short = {}
for fn in glob.glob(dic + '/dictionary0*.txt'):
    for l in open(fn, encoding='utf8'):
        k, a, b, c, v = l.rstrip('\n').split('\t')[:5]; have[k, v] = int(c)
        if len(v) > 1 and v in one and one[v] > 5000: d.append(int(c) + 500 * math.log(one[v] / tot))
off = statistics.median(d); print('ずれ', round(off))
idd = {l.rstrip('\n').split(' ', 1)[1]: l.split(' ')[0] for l in open(dic + '/id.def', encoding='utf8')}
L, RR = idd['名詞,数,アラビア数字,*,*,*,*'], idd['名詞,接尾,助数詞,*,*,*,*'] if '名詞,接尾,助数詞,*,*,*,*' in idd else '1851'
out = {}
def put(r, s, c, extra=0):
    if len(r) < 3 or not re.fullmatch('[ぁ-ゔー]+', r): return
    k = -500 * math.log(max(c, 30) / tot) + off + extra
    if (r, s) not in out or k < out[r, s]: out[r, s] = k
SUF = {'分': [('前', 'まえ'), ('後', 'ご'), ('間', 'かん'), ('くらい', 'くらい')], '年': [('前', 'まえ'), ('後', 'ご')], '時間': [('前', 'まえ'), ('後', 'ご'), ('半', 'はん')], '日': [('前', 'まえ'), ('後', 'ご')], '週間': [('前', 'まえ'), ('後', 'ご')], 'ヶ月': [('前', 'まえ'), ('後', 'ご'), ('間', 'かん')], '円': [('くらい', 'くらい')], '時': [('から', 'から'), ('まで', 'まで'), ('に', 'に')]}
for c, y, ty in CT:
    for n in RNG.get(c, range(1, 101)):
        for r in read(n, y, ty):
            s = f'{n}{c}'
            if c == '円' and n >= 10000 and n % 10000 == 0: s = f'{n // 10000}万円'
            elif c == '円' and n > 10000: s = f'{n // 10000}万{n % 10000}円'
            elif c == '時' and n > 12 and r[-2:] == 'くじ' and 0: continue
            q = N.get(f'{n}{c}', 0) + N.get(s, 0) * (s != f'{n}{c}')
            put(r, s, q, {'時': -1500 if n <= 24 else 0, '時半': -500, '人': -600}.get(c, 0))   # 短い読みは、途中予測の長い語に負けやすいので少し前へ
            for z, zr in SUF.get(c, []):
                if n <= 100 or c == '円': put(r + zr, s + z, N.get(s + z, q // 30))
for m in range(1, 13):
    for a in read(m, 'がつ', 'm'):
        for dd in range(1, 32):
            for b in read(dd, 'にち', 'd'): put(a + b, f'{m}月{dd}日', N.get(f'{m}月{dd}日', 3000))
for h in range(1, 25):
    for a in read(h, 'じ', 't'):
        for mi in range(5, 60, 5):
            for b in read(mi, 'ふん', 'h'): put(a + b, f'{h}時{mi}分', max(N.get(f'{h}時{mi}分', 0), 3000))
# 同じ読みの、もっとよく使うふつうの言葉（誤解・一階 など）より前に出すかは回数しだい。漢数字の書き方よりは前に出す
with open(outf, 'w', encoding='utf8') as f:
    for (r, s), k in sorted(out.items()): f.write(f'{r}\t{L}\t{RR}\t{int(max(1200, min(9000, k)))}\t{s}\n')
print(len(out), L, RR); print({r: out[k] for k in out for r in [k] if k[0] in ('さんじ', 'じゅっぷんご', 'にせんえん', 'ごにん', 'いっかい', 'ごかい', 'さんがい', 'じゅうじ')})
