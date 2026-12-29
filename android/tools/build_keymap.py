"""直前2回のキーから、次に押されやすいキーの表を作る（かな・ローマ字・英語で別）。
  build_keymap.py <言い回しの読みと回数(all.tsv)> <Taskmasterのフォルダ> <assets>
1行 = 直前のキー(0〜2文字) TAB 次のキーごとの -10*ln(確率)（カンマ区切り、並びは1行目）"""
import sys, json, glob, re, math, collections
tsv, tm, out = sys.argv[1:4]
D = dict(zip('がぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽぁぃぅぇぉっゃゅょゎゔ', 'かきくけこさしすせそたちつてとはひふへほはひふへほあいうえおつやゆよわう'))
ROW = {c: r[0] for r in ('あいうえお', 'かきくけこ', 'さしすせそ', 'たちつてと', 'なにぬねの', 'はひふへほ', 'まみむめも', 'やゆよ', 'らりるれろ', 'わをんー') for c in r}
def kana(r):  # 押すキーの並び。濁点・小さい字は「゛」キーを足す
    o = []
    for c in r:
        o.append(D.get(c, c))
        if c in D: o.append('゛')
    return o
V = 'aiueo'; T = {'': 'あいうえお', 'k': 'かきくけこ', 's': 'さしすせそ', 't': 'たちつてと', 'n': 'なにぬねの', 'h': 'はひふへほ', 'm': 'まみむめも', 'r': 'らりるれろ', 'g': 'がぎぐげご', 'z': 'ざじずぜぞ', 'd': 'だぢづでど', 'b': 'ばびぶべぼ', 'p': 'ぱぴぷぺぽ', 'x': 'ぁぃぅぇぉ'}
R = {k: c + v for c, ks in T.items() for k, v in zip(ks, V)}; R.update({'や': 'ya', 'ゆ': 'yu', 'よ': 'yo', 'わ': 'wa', 'を': 'wo', 'ん': 'nn', 'ー': '-', 'ゔ': 'vu', 'じ': 'ji', 'ふ': 'fu'})
def romaji(r):
    o = ''; i = 0
    while i < len(r):
        c = r[i]; n = r[i + 1:i + 2]
        if n and n in 'ゃゅょ' and R.get(c, '').endswith('i'): o += {'し': 'sh', 'ち': 'ch', 'じ': 'j'}.get(c, R[c][0] + 'y') + {'ゃ': 'a', 'ゅ': 'u', 'ょ': 'o'}[n]; i += 2; continue
        if c == 'っ' and n in R: o += R[n][0]
        elif c == 'ん' and n and n not in 'あいうえおなにぬねのやゆよん': o += 'n'
        else: o += R.get(c, '')
        i += 1
    return list(o)
def table(seqs, keys, keyof, name):
    C = collections.defaultdict(collections.Counter)
    for s, w in seqs:
        for i, c in enumerate(s):
            k = keyof(c)
            if k not in keys: continue
            for n in (0, 1, 2):
                if n <= i: C[''.join(s[i - n:i])][k] += w
                elif n == 1: C['^'][k] += w
    with open(f'{out}/{name}.tsv', 'w') as f:
        f.write('\t' + ','.join(keys) + '\n')
        for ctx, cnt in sorted(C.items()):
            base = C[ctx[1:]] if len(ctx) == 2 else C['']; bt = sum(base.values()); t = sum(cnt.values()); a = t * .05 + 1  # 少ない例は短い文脈で補う
            if ctx and t < 1e-6 * sum(C[''].values()): continue
            p = [(cnt[k] + a * (base[k] / bt * .8 + .2 / len(keys))) / (t + a) for k in keys]
            f.write((ctx or '*') + '\t' + ','.join(str(round(-10 * math.log(x))) for x in p) + '\n')
    print(name, len(C))
ph = [(l[0], float(l[6]) ** .75) for l in (x.rstrip('\n').split('\t') for x in open(tsv))]
table([(kana(r), w) for r, w in ph], list('あかさたなはまやらわ゛'), lambda c: ROW.get(c, c), 'kana')
table([(romaji(r), w) for r, w in ph], list('abcdefghijklmnopqrstuvwxyz-'), lambda c: c, 'romaji')
en = collections.Counter()
for f in glob.glob(f'{tm}/TM-[12]*/**/*.json', recursive=True):
    try: d = json.load(open(f))
    except Exception: continue
    for c in d if isinstance(d, list) else []:
        for u in c.get('utterances', []) if isinstance(c, dict) else []:
            en.update(re.findall('[a-z]+', (u.get('text') or '').lower()))
print('英語の語', sum(en.values()))
table([(list(w), n) for w, n in en.items()], list('abcdefghijklmnopqrstuvwxyz'), lambda c: c, 'english')
