"""確定後の「次の語」の問題。文節の後と、内容語の後（助詞の前）で、次に続く文字列を当てる"""
from eval_ja import load
import judge
def points(*sets):
    out = []; seen = set()
    for it in load(*sets):
        t = it['ctx'] + it['gold'].split('|')[0]
        if t in seen: continue
        seen.add(t); ws = judge._t(t); pos = 0
        for i, w in enumerate(ws[:-1]):
            pos += len(w.surface); n = ws[i + 1].feature
            if w.feature.pos1 in ('補助記号', '記号', '接頭辞') or n.pos1 in ('接尾辞', '補助記号', '記号') : continue
            if w.feature.pos1 in ('動詞', '形容詞', '助動詞') and n.pos1 in ('助動詞', '助詞'): continue   # 活用の途中では確定しない
            out.append((t[:pos], t[pos:], n.pos1 in ('助詞', '助動詞')))
    return out
def score(P, cands):
    """当たり = 候補が実際の続きと一致。next2 は2文字以上の候補での当たり"""
    r = dict(n=len(P), some=0, top3=0, top5=0, top5_long=0, chars=0)
    for (a, b, _), c in zip(P, cands):
        h = [x for x in c[:5] if b.startswith(x)]
        r['some'] += bool([x for x in c if any('ぁ' <= ch <= '鿿' for ch in x)]); r['top3'] += any(b.startswith(x) for x in c[:3]); r['top5'] += bool(h); r['top5_long'] += any(len(x) > 1 for x in h); r['chars'] += max(map(len, h), default=0)
    n = r['n']; return {k: v if k == 'n' else round(v / n, 2) if k == 'chars' else round(100 * v / n, 1) for k, v in r.items()}
