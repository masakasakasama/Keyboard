"""公開データから日本語の問題文を作る。
 AJIMEE-Bench: 200問すべて最終評価用（調整には使わない）。
 JSUT basic5000: 人が確認した「発音どおりの読み」しかないので、UniDic で
 表記どおりの読み（は/へ/を/長音）を作り、発音に戻すと JSUT の読みと完全に
 一致した文だけを使う。
"""
import json, random, re, sys, yaml, fugashi, jaconv
corp = sys.argv[1]
W = lambda f, rows: open(f, 'w').write(''.join('\t'.join(r) + '\n' for r in rows))
aj = json.load(open(f'{corp}/AJIMEE-Bench/JWTD_v2/v1/evaluation_items.json'))
W('ja_ajimee.tsv', [('wiki', i['context_text'], jaconv.kata2hira(i['input']), '|'.join(i['expected_output'])) for i in aj])
tag = fugashi.Tagger()
OK = re.compile(r'^[ぁ-ゖー、]+$')
V = {c: v for v, cs in {'あ': 'あかさたなはまやらわがざだばぱゃぁ', 'い': 'いきしちにひみりぎじびぴぃ', 'う': 'うくすつぬふむゆるぐずぶぷゅぅ', 'え': 'えけせてねへめれげぜべぺぇ', 'お': 'おこそとのほもよろごぞどぼぽょぉ'}.items() for c in cs}
def longv(s):  # 発音の比較用に長音をそろえる
    o = ''
    for c in s:
        o += (V.get(o[-1], c) if c == 'ー' and o and o[-1] in V else c)
    return o.replace('を', 'お').replace('づ', 'ず').replace('ぢ', 'じ')
def pron(s):
    s = longv(s)
    o = ''
    for c in s:
        p = V.get(o[-1]) if o else None
        o += 'お' if c == 'う' and p == 'お' else 'え' if c == 'い' and p == 'え' else c
    return o
rows = []
for k, v in yaml.safe_load(open(f'{corp}/jsut-label/text_kana/basic5000.yaml')).items():
    t = v['text_level2'].rstrip('。')
    if not 8 <= len(t) <= 30 or re.search(r'[0-9０-９A-Za-zＡ-Ｚａ-ｚ「」『』（）！？・…]', t): continue
    ws = tag(t)
    if any(w.feature.kana in (None, '*') and w.surface != '、' for w in ws): continue
    # 助詞の は/へ/を は表記どおり。かな書きの語はそのままの字を使う
    rd = ''.join(w.surface if w.surface == '、' or re.fullmatch('[ぁ-ゖー]+', w.surface) else jaconv.kata2hira(w.feature.kana) if not re.fullmatch('[ァ-ヶー]+', w.surface) else jaconv.kata2hira(w.surface) for w in ws)
    pr = ''.join('、' if w.surface == '、' else jaconv.kata2hira(w.feature.pron) for w in ws)
    gold = v['kana_level2'].rstrip('。')
    n = lambda s: pron(s.replace('、', ''))
    if n(pr) == n(gold) and OK.match(rd): rows.append((k, t, rd))
print('JSUT 読みが一致した文', len(rows))
random.Random(20261229).shuffle(rows)
W('ja_jsut_dev.tsv', [('general', '', r, t) for _, t, r in rows[:100]])
W('ja_jsut_preddev.tsv', [('general', '', r, t) for _, t, r in rows[300:700]])
W('ja_jsut_final.tsv', [('general', '', r, t) for _, t, r in rows[100:300]])
hm = [l.rstrip('\n').split('\t') for l in open('ja_handmade.tsv') if not l.startswith('#')]
W('ja_hand_dev.tsv', [r for i, r in enumerate(hm) if i % 3 == 0])
W('ja_hand_final.tsv', [r for i, r in enumerate(hm) if i % 3])
