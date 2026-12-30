"""並べ替えの重みを決める。 fit.py <feat> <表> <調整用.json> [最終評価用.json]
json は [{ctx, read, gold, set, st: 1字打つごとの候補}]。調整用は半分で合わせ、残り半分で確かめる"""
import sys, json, math, subprocess, os
import numpy as np
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)) + '/../eval'); import judge
NF = 9
def rows(feat, tab, R, n=40):
    q = []; ix = []
    for i, it in enumerate(R):
        for k, c in enumerate(it['st']):
            c = [x for x in c[:n] if '\t' not in x]
            if c: q.append('\t'.join([it['ctx'].replace('\t', ' ').replace('\n', ' '), it['read'][:k + 1]] + c)); ix.append((i, k, len(c), [judge.strict(x, it['gold']) for x in c]))
    b = np.frombuffer(subprocess.run([feat, tab], input='\n'.join(q) + '\n', capture_output=True, text=False if 0 else None, encoding=None) .stdout if 0 else subprocess.run([feat, tab], input=('\n'.join(q) + '\n').encode(), capture_output=True).stdout, 'f4').reshape(-1, NF)
    o = []; p = 0
    for i, k, m, g in ix: o.append((i, k, b[p:p + m], g)); p += m
    assert p == len(b); return o
def ev(w, T, R, sel=lambda i: True):
    r = np.zeros(5); n = sv = fl = 0
    for i, k, F, g in T:
        if not sel(i): continue
        L = len(R[i]['read']); o = np.argsort(-(F @ w), kind='stable'); rk = next((j + 1 for j, z in enumerate(o[:20]) if g[z]), 0)
        if k == 0: hit = L
        if 0 < rk <= 3 and hit == L: hit = min(hit, k + 1)
        if k == math.ceil(L / 2) - 1: r[:3] += [rk == 1, 0 < rk <= 3, 0 < rk <= 8]
        if k == L - 1: r[3:] += [rk == 1, 0 < rk <= 3]; n += 1; sv += L - hit; fl += L + 1
    return ' '.join(f'{a}{x:5.1f}' for a, x in zip(('半分1', '半分3', '半分8', '全部1', '全部3'), r / n * 100)) + f' 省けた字{sv / fl * 100:5.1f} ({n})'
def fit(cols, T, sel, full=1.0, it=250, l2=1e-3):
    T = [(F[:, cols], np.array(g, 'f4'), k) for i, k, F, g in T if sel(i) and any(g)]
    n = max(len(a) for a, *_ in T); X = np.zeros((len(T), n, len(cols)), 'f4'); M = np.full((len(T), n), -1e9, 'f4'); G = np.zeros((len(T), n), 'f4')
    for i, (a, g, _) in enumerate(T): X[i, :len(a)] = a; M[i, :len(a)] = 0; G[i, :len(a)] = g
    w = np.zeros(len(cols)); w[0] = 1; m = v = 0
    for t in range(1, it + 1):
        s = X @ w + M; s -= s.max(1, keepdims=True); p = np.exp(s); p /= p.sum(1, keepdims=True); q = p * G; q /= q.sum(1, keepdims=True) + 1e-12
        g = -np.einsum('ij,ijk->k', q - p, X) / len(T) + l2 * w; m = .9 * m + .1 * g; v = .99 * v + .01 * g * g; w = w - .05 * (m / (1 - .9 ** t)) / (np.sqrt(v / (1 - .99 ** t)) + 1e-8)
    o = np.zeros(NF); o[cols] = w; return o
if __name__ == '__main__':
    feat, tab, dev = sys.argv[1:4]; R = json.load(open(dev)); T = rows(feat, tab, R); e = np.eye(NF)[0]; tr = lambda i: i % 2 == 0; te = lambda i: i % 2 == 1
    print('並べ替えなし', ev(e, T, R, te))
    for name, c in (('文脈なし', [0, 3, 4, 5, 6, 7, 8]), ('文脈だけ', [0, 1, 2]), ('全部', list(range(NF)))): w = fit(c, T, tr); print(name, ev(w, T, R, te), w.round(2).tolist())
    w = fit(list(range(NF)), T, lambda i: True); print('重み', w.round(3).tolist())
    for s in dict.fromkeys(x['set'] for x in R): f = lambda i: i % 2 and R[i]['set'] == s; print(' ', s, ev(e, T, R, f), '→', ev(fit(list(range(NF)), T, tr), T, R, f))
    if len(sys.argv) > 4:
        R = json.load(open(sys.argv[4])); T = rows(feat, tab, R); print('最終評価', ev(e, T, R), '→', ev(w, T, R))
