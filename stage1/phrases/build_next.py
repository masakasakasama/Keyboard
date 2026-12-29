"""確定した後の「次の語」の表を作る。日本語ウェブコーパス2010 の形態素 N-gram から、
直前1〜3語ごとに、続きやすい語句を頻度順に選ぶ。
  build_next.py <N-gramのフォルダ> <出力>   1行 = 直前の語句 TAB 続き|読み,続き|読み,..."""
import sys, re, lzma, heapq, collections
from multiprocessing import Pool
import fugashi, jaconv
src, outf = sys.argv[1:3]
JA = re.compile('^[ぁ-ゖァ-ヺー一-鿿々]+$'); PU = {'。': '。', '、': '、', '!': '！', '?': '？'}
WEB = re.compile('ブログ|名無し|ゲスト|トラックバック|コメント|サイト|ページ|キーワード|クリック|記事|カテゴリ|リンク|検索|一覧|掲示板|投稿|アダルト|エロ|レンタル|魔法のことば|クチコミ|ポイント|動画|表示|無料|ダウンロード|コラム|当社|弊社サ|ポルノ|セックス')
tag = None
def init():
    global tag; tag = fugashi.Tagger()
RD = {'日本': 'にほん', '私': 'わたし', '明日': 'あした', '今日': 'きょう', '昨日': 'きのう', '他': 'ほか', '方': 'ほう', '入る': 'はいる'}
def kana(w):
    t = w.surface
    return t if re.fullmatch('[ぁ-ゖー]+', t) else RD.get(t) or jaconv.kata2hira(t if re.fullmatch('[ァ-ヺー]+', t) else w.feature.kana)
def ok(x):
    """直前の語句とつなげて解析し、切れ目と読みが正しい続きだけを残す"""
    a, it = x; out = []
    for sc, b, c in it:
        if b in PU: out.append((sc, PU[b], PU[b], c)); continue
        ws = tag(a + b if a not in PU else b); pos = 0 if a not in PU else len(a); tail = []
        for w in ws:
            if pos >= len(a): tail.append(w)
            elif pos + len(w.surface) > len(a): break
            pos += len(w.surface)
        if not tail or sum(len(w.surface) for w in tail) != len(b): continue
        if any(not w.feature.kana or w.feature.kana == '*' for w in tail): continue
        f, l = tail[0].feature, tail[-1].feature; cf = l.cForm or ''
        if l.pos1 in ('動詞', '形容詞', '助動詞', '接尾辞') and cf and not cf.startswith(('終止形', '連体形', '意志推量形', '命令形')): continue
        if l.pos1 in ('接頭辞', '記号', '補助記号', '連体詞') and len(b) == 1 or f.pos1 in ('記号', '補助記号'): continue
        if '数詞' in (f.pos2, l.pos2) or f.pos2 == '助数詞' or l.pos1 == '接頭辞': continue
        if re.search('(っ|ござい|まし|でし|ませ|でご|をご|にご|をお|にお|しよ)$', b): continue
        if b in 'さしな' or len(b) == 1 and not (f.pos1 == '助詞' or f.pos1 == '助動詞' and b in 'だ' or re.match('[一-鿿]', b)): continue
        if any(w.feature.pos1 == '名詞' and re.fullmatch('[ぁ-ゖ]', w.surface) for w in tail): continue
        if f.pos1 == '接尾辞' or len(b) == 1 and f.pos1 != '助詞': sc *= 0.4
        out.append((sc, b, ''.join(map(kana, tail)), c))
    out.sort(key=lambda o: -o[0]); return a, out[:TOP]
def read(n):
    """(直前の語句, 続き, 回数)。直前の語句ごとに多いものだけ残す"""
    d = collections.defaultdict(list)
    for l in lzma.open(f'{src}/{n}.xz', 'rt', encoding='utf8', errors='ignore'):
        g, c = l.rstrip('\n').rsplit('\t', 1); c = int(c); t = g.split(' ')
        for k in range(1, min(3, n - 1) + 1):
            if n - k > 4: continue
            nx = t[k:]
            if n - k == 1 and nx[0] in PU: b = nx[0]
            else:
                b = ''.join(nx)
                if not JA.match(b) or len(b) > 10 or WEB.search(b): continue
            a = ''.join(t[:k])
            if k == 3 and len(a) > 9: continue
            if a not in ('、', '。') and (not JA.match(a) or len(a) > 12): continue
            h = d[a]; e = (c, b)
            if len(h) < 40: heapq.heappush(h, e)
            elif e > h[0]: heapq.heapreplace(h, e)
    return dict(d)
def main():
    M = collections.defaultdict(dict)
    with Pool(4, init) as p:
        for d in p.imap_unordered(read, range(2, 8)):
            for a, h in d.items():
                m = M[a]
                for c, b in h: m[b] = max(m.get(b, 0), c)
        print('直前の語句', len(M), flush=True)
        J = []
        for a, m in M.items():
            if len(a) == 1 and not re.match('[ぁ-ゖ、。一-鿿]', a): continue
            if sum(heapq.nlargest(TOP, m.values())) < MINC: continue
            J.append((a, heapq.nlargest(TOP * 2, ((c * len(b) ** W * (0.3 if b in PU else 1), b, c) for b, c in m.items()))))
        T = {a: o for a, o in p.imap_unordered(ok, J, 500) if len(o) > 1}
    # 短い語句と上位が同じなら、長い語句の行は要らない
    keep = {}
    for a, o in T.items():
        sh = next((T[a[i:]] for i in range(1, len(a)) if a[i:] in T), None)
        if sh and [x[1] for x in sh[:5]] == [x[1] for x in o[:5]]: continue
        keep[a] = o
    with open(outf, 'w') as f:
        for a, o in sorted(keep.items()): f.write(a + '\t' + ','.join((b if b == r else f'{b}|{r}') for _, b, r, _ in o) + '\n')
    print('表', len(keep), '件 続き', sum(map(len, keep.values())))
import os
W = float(os.environ.get('W', 0.4)); MINC = int(os.environ.get('MINC', 50000)); TOP = 8
if __name__ == '__main__': main()
