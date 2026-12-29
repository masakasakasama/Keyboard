"""「次に来やすいキーを押しやすくする」の効き目を、模擬の指で試算する（本物の指ではない）。
アプリの TouchModel.kt と同じ式・同じ確率表で、強さを変えて押し間違いの割合を数える。 sim_touch.py"""
import os, re, numpy as np
D = os.path.dirname(os.path.abspath(__file__)); A = D + '/../../android/app/src/main/assets/'; T = D + '/../data/'
LV = {'なし': (0, 0), '弱': (.025, .08), '中': (.05, .15), '強': (.09, .27)}
def table(n):
    L = open(A + n + '.tsv', encoding='utf8').read().split('\n'); K = L[0].strip('\t').split(','); ev = np.log(1 / len(K))
    return K, {l.split('\t')[0]: np.array([-float(x) / 10 - ev for x in l.split('\t')[1].split(',')]) for l in L[1:] if l}
KANA = {c: h for h, s in {'あ': 'あいうえお', 'か': 'かきくけこ', 'さ': 'さしすせそ', 'た': 'たちつてと', 'な': 'なにぬねの', 'は': 'はひふへほ', 'ま': 'まみむめも', 'や': 'やゆよ', 'ら': 'らりるれろ', 'わ': 'わをんー'}.items() for c in s}
DK = dict(zip('がぎぐげござじずぜぞだぢづでどばびぶべぼゃゅょっぁぃぅぇぉゔ', 'かきくけこさしすせそたちつてとはひふへほやゆよつあいうえおう')); DK.update(zip('ぱぴぷぺぽ', 'はひふへほ'))
def kana(t):
    o = []
    for c in t:
        b = DK.get(c, c)
        if b in KANA: o.append((KANA[b], b)); c != b and o.append(('゛', '゛')); c in 'ぱぴぷぺぽ' and o.append(('゛', '゛'))
    return o
PK = {k: (1 + i % 3, i // 3) for i, k in enumerate('あかさたなはまやら')}; PK.update({'゛': (1, 3), 'わ': (2, 3)})
FK = {'sym': (0, 0), 'back': (4, 0), 'left': (0, 1), 'right': (4, 1), 'abc': (0, 2), 'space': (4, 2), 'set': (0, 3), 'enter': (4, 3), '、': (3, 3)}
PQ = {c: (i + o, r) for r, (s, o) in enumerate((('qwertyuiop', 0), ('asdfghjkl', .5), ('zxcvbnm', 1.5))) for i, c in enumerate(s)}
def run(name, K, tab, pos, extra, seqs, sig, seed=1):
    ks = K + [k for k in extra]; X = np.array([(pos.get(k) or extra.get(k) or (99, 99)) for k in ks], float); lk = np.array([k in K or k == '、' for k in ks])
    rng = np.random.default_rng(seed); I = []; P = []
    for s in seqs:
        prev = []
        for key, ch in s:
            row = tab.get(''.join(prev[-2:])) if prev else None
            if row is None: row = tab.get(prev[-1] if prev else '^')
            if row is None: row = tab['*']
            I.append(ks.index(key)); P.append(np.concatenate([row, np.zeros(len(extra))])); prev.append(ch)
    I = np.array(I); P = np.array(P); xy = X[I] + rng.normal(0, 1, (len(I), 2)) * sig
    d = -((xy[:, None] - X[None]) ** 2).sum(2); R = {}
    fn = (~lk) & (np.abs(xy[:, None] - X[None]) < .42).all(2)
    for n, (g, m) in LV.items():
        z = d + np.clip(g * P, -m, m) * lk; w = z.argmax(1); w = np.where(fn.any(1), fn.argmax(1), w); R[n] = w != I
    b = R['なし']; print(f'{name} 押した数{len(I)}', ' / '.join(f'{n} {100 * v.mean():.1f}%（助かる{100 * (b & ~v).mean():.1f} 逆に外す{100 * (~b & v).mean():.2f}）' for n, v in R.items()))
def sent(f, c=2): return [l.rstrip('\n').split('\t')[c] for l in open(T + f, encoding='utf8') if l[0] != '#']
ja = sent('ja_jsut_final.tsv') + sent('ja_hand_final.tsv')
rare = [l.split('\t')[0] for l in open(T + 'ja_newwords.tsv', encoding='utf8') if l[0] != '#']
en = [w.lower() for l in sent('en_ewt_final.tsv', 1) for w in re.findall('[A-Za-z]+', l)]
K, tb = table('kana'); KE, te = table('english')
for sg, n in ((.22, '落ち着いて'), (.30, 'ふつうに速く'), (.38, '急いで')):
    run(f'かな・文 {n}', K, tb, PK, FK, [kana(x) for x in ja], sg); run(f'かな・新しい言葉 {n}', K, tb, PK, FK, [kana(x) for x in rare], sg)
    run(f'英語 {n}', KE, te, PQ, {}, [[(c, c) for c in w] for w in en], sg)
for n, (g, m) in LV.items(): print(n, f'境目が動く最大 キー幅の{100 * m:.0f}%  必ず当たる範囲 中心から{100 * (.5 - m):.0f}%以内')
