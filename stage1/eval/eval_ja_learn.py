"""学習させた後に、他の変換が悪化しないかを測る。
 A: 普段の入力（調整用の文を文節ごとに打ち、正しい表記を選んで確定）
 B: さらに、同音異義語の多い 85 件を選んで確定
 そのあと、学習に使っていない最終評価用の文を変換する。"""
import json, sys
from multiprocessing import Pool
from engines import Mozc, Old
from eval_ja import load, SETS, phrases, D, R, rates
import judge
def test(e, items, old):
    out = []
    for it in items:
        if not old: e('new')
        bar = e('type', it['read'])['cands']; sp = ''.join(s[1] for s in e('space')['preedit']); e('cancel')
        out.append(dict(bar1=bar[0] if bar else '', space=sp, rl=next((i + 1 for i, c in enumerate(bar) if judge.loose(c, it['gold'])), 0), rs=next((i + 1 for i, c in enumerate(bar) if judge.strict(c, it['gold'])), 0), ss=judge.strict(sp, it['gold']), sl=judge.loose(sp, it['gold'])))
    return out
def learn(e, pairs):
    n = 0
    for r, s in pairs:
        e('type', r); x = e('pick', s)
        if 'error' in x: e('cancel')
        else: n += 1
    return n
def run(which):
    old = which == 'old'; e = Old() if old else Mozc(); e('clear')
    final = load(*SETS['final'])
    A = [(p[0], p[1]) for it in load(*SETS['dev']) for p in phrases(it['ctx'] + it['gold'].split('|')[0]) if p]
    B = [tuple(l.rstrip('\n').split('\t')) for l in open(D + 'ja_learning.tsv') if l[0] != '#']
    LB = [dict(read=r, gold=g) for r, g in B]
    res = {'before': test(e, final, old), 'lb_before': test(e, LB, old)}
    res['nA'] = [learn(e, A), len(A)]; res['A'] = test(e, final, old)
    res['nB'] = [learn(e, B), len(B)]; res['AB'] = test(e, final, old); res['lb_after'] = test(e, LB, old)
    e.close(); return res
if __name__ == '__main__':
    final = load(*SETS['final'])
    with Pool(2) as p: r = dict(zip(('old', 'mozc'), p.map(run, ('old', 'mozc'))))
    summ = {}
    for k, v in r.items():
        s = summ[k] = {'learned': [v['nA'], v['nB']]}
        for st in ('before', 'A', 'AB'): s[st] = rates(v[st])
        for st in ('A', 'AB'):
            for m, f in (('space', lambda x: x['sl']), ('bar', lambda x: x['rl'] == 1)):
                bad = [i for i in range(len(final)) if f(v['before'][i]) and not f(v[st][i])]
                good = [i for i in range(len(final)) if not f(v['before'][i]) and f(v[st][i])]
                s[f'{st}_{m}'] = {'worse': len(bad), 'better': len(good), 'ok_before': sum(map(f, v['before']))}
                if st == 'AB' and m == 'space': s['worse_examples'] = [dict(read=final[i]['read'], gold=final[i]['gold'], before=v['before'][i]['space'], after=v['AB'][i]['space']) for i in bad]
        s['lb'] = [sum(x['rl'] == 1 for x in v['lb_before']), sum(x['rl'] == 1 for x in v['lb_after']), len(v['lb_before'])]
        print(k, json.dumps({a: b for a, b in s.items() if a != 'worse_examples'}, ensure_ascii=False)); print(s['worse_examples'][:6])
    json.dump(summ, open(R + 'ja_learn.json', 'w'), ensure_ascii=False)
