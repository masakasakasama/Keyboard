"""正解の判定。
 strict: 正解の表記のどれかと完全一致
 loose : 漢字とかなの書き分け・送りがなだけの違いなら正解。
         UniDic の見出し語が同じで、使っている漢字も同じ（または片方がかな）の場合に限る。
         「ください/下さい」「分かる/わかる」は同じ。「熱い/厚い」「取る/撮る」は別。
         普通の名詞などを、ひらがなのまま変換できなかったものは正解にしない。
"""
import functools, re, unicodedata, fugashi
_t = fugashi.Tagger()
def norm(s): return re.sub(r'[\s、。,.]', '', unicodedata.normalize('NFKC', s))
KANAOK = {'事', '物', '時', '所', '為', '分かる', '出来る', '様', '訳', '筈', '御', '良い', '無い', '一番', '一緒', '全て', '程', '頃', '達', '方'}
KJ = lambda s: re.sub(r'[^\u4e00-\u9fff々]', '', s)
@functools.lru_cache(200000)
def toks(s):
    return tuple((w.surface, w.feature.lemma or w.surface, w.feature.kana if w.feature.pos1 not in ('助詞', '助動詞') else '', w.feature.pos1, w.feature.pos2) for w in _t(norm(s)))
def same(a, b):  # a=出力, b=正解
    if a[1:3] != b[1:3]: return False
    ka, kb = KJ(a[0]), KJ(b[0])
    if ka == kb or not kb: return True
    if ka: return False
    return '非自立可能' in (b[4] or '') or b[3] in ('副詞', '接続詞', '代名詞', '接頭辞', '接尾辞', '助動詞') or b[1] in KANAOK
def strict(o, g): return norm(o) in {norm(x) for x in g.split('|')}
def loose(o, g):
    if strict(o, g): return True
    t = toks(o)
    return any(len(t) == len(u) and all(map(same, t, u)) for u in (toks(x) for x in g.split('|')))
if __name__ == '__main__':
    for a, b in [('下さい', 'ください'), ('分かる', 'わかる'), ('厚い', '熱い'), ('撮る', '取る'), ('事', 'こと'), ('仕様', '使用'), ('生産', '精算'), ('沸いた','湧いた'), ('作る','創る'),('良い','よい'),('聞く','聴く'),('会う','合う'),('変える','換える'),('暖かい','温かい'),('お掛け','おかけ'),('髪が','神が'),('ご意見','御意見'),('速い','早い'),('初めて','始めて'),('測る','計る'),('観よう','見よう')]:
        print(a, b, loose(a, b))
