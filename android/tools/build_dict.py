#!/usr/bin/env python3
"""意味を調べる辞書と、英語の絵文字の表を作る。
  build_dict.py <EJDict のフォルダ> <jmdict-eng-common の json> <CLDR annotations/en/annotations.json> <assets>
英和は ejdict-hand（CC0）、和英は JMdict（CC BY-SA 4.0、EDRDG）、絵文字は Unicode CLDR。
1行は「見出し TAB 種類(e/j) TAB 入れる言葉 TAB 説明」。見出しの UTF-8 の順に並べ、アプリ側は二分探索で引く。"""
import glob, json, lzma, re, sys
ej, jm, cldr, out = sys.argv[1:5]
POS = {'C': '名', 'U': '名', '名': '名', '自': '自動', '他': '他動', '形': '形', '副': '副', '前': '前', '接': '接', '代': '代', '助': '助動', '間': '間', '冠': '冠'}
rows = set()
def clean(t):
    sound = re.search(r'【([^】|]+)', t); t = re.sub(r'【[^】]*】', '', t)
    items, last = [], None
    for x in t.split(' / '):
        x = x.strip(); m = re.match(r'《([^》]+)》', x); p = POS.get(m[1]) if m else None
        if p: x = x[m.end():].strip()
        x = re.sub(r'《\+[^》]*(?:『[^』]*』[^》]*)*》', '', x).replace('『', '').replace('』', '')
        if not x: continue
        items.append((f'[{p}] ' if p and p != last else '') + x); last = p or last
    return (f'/{sound[1].strip()}/ ' if sound else '') + '\\n'.join(items[:12])
for f in sorted(glob.glob(ej + '/src/*.txt')):
    for l in open(f, encoding='utf-8'):
        w, _, t = l.rstrip('\n').partition('\t')
        if not t: continue
        for k in w.split(','):
            k = k.strip()
            if k: rows.add((k.lower(), 'e', k, clean(t)))
for w in json.load(open(jm, encoding='utf-8'))['words']:
    kan = [k['text'] for k in w['kanji'] if k['common']] or [k['text'] for k in w['kanji']][:1]; kana = [k['text'] for k in w['kana'] if k['common']] or [w['kana'][0]['text']]
    gl = ['; '.join(g['text'] for g in s['gloss'] if g['lang'] == 'eng') for s in w['sense']]; gl = [g for g in gl if g]
    if not gl: continue
    put = gl[0]   # かっこの説明を内側から除く（入れ子や、かっこの中の ; で切れ端を残さない）
    while (n := re.sub(r'\s*\([^()]*\)', '', put)) != put: put = n
    put = re.sub(r'^to (?=\w)', '', put.split('; ')[0].strip())
    usually = 'uk' in w['sense'][0]['misc']; head = (kana[0] if usually and kan else kan[0] if kan else kana[0])
    text = head + (f'【{kana[0]}】' if kan and head != kana[0] else f'【{kan[0]}】' if kan else '') + '\\n' + '\\n'.join(f'{i+1}. {g}' if len(gl) > 1 else g for i, g in enumerate(gl[:8]))
    for k in set(kan + kana): rows.add((k, 'j', put, text))
data = ''.join('\t'.join(r) + '\n' for r in sorted(rows, key=lambda r: (r[0].encode(), r[1:]))).encode()
open(out + '/dict.tsv.xz', 'wb').write(lzma.compress(data, preset=9 | lzma.PRESET_EXTREME)); print(len(rows), '行', len(data))
# 英語の絵文字。よく使う言葉は手で決め、残りは絵文字の名前と一致する語だけにする
HAND = '''thanks 🙏 🥹 💐|thank 🙏 🥹|thx 🙏|congrats 🎉 🥳 👏|congratulations 🎉 🥳 👏|birthday 🎂 🎉 🥳|love ❤️ 😍 🥰|lol 😂 🤣|haha 😂 😆|lmao 🤣 😂|happy 😊 😄 🎉|sad 😢 😭 🥺|sorry 🙏 🙇 😔|night 🌙 😴 💤|morning ☀️ 🌅|hello 👋 😊|hi 👋|hey 👋|bye 👋|yes 👍 🙌|no 🙅 👎|ok 👌 👍|okay 👌 👍|good 👍 😊|great 👍 🎉 ✨|nice 👍 ✨|cool 😎 👍|awesome 🔥 🎉|wow 😮 🤩|fire 🔥|hot 🔥 🥵|cold 🥶 ❄️|tired 😴 😩|sleep 😴 💤|sleepy 🥱 😴|angry 😠 😡|cry 😭 😢|crying 😭|laugh 😂 😆|smile 😊 😄|cute 🥰 😍|please 🙏 🥺|wait ✋ ⏳|think 🤔|idk 🤷|maybe 🤔|sick 🤒 😷|hungry 😋 🍽️|eat 🍽️ 😋|lunch 🍱 🍽️|dinner 🍽️ 🍷|breakfast 🍳 🥐|coffee ☕|tea 🍵 ☕|beer 🍺 🍻|wine 🍷|drink 🍹 🥤|cheers 🍻 🥂|party 🎉 🥳|money 💰 💸|work 💼 💻|home 🏠|car 🚗|train 🚃 🚆|bus 🚌|plane ✈️|flight ✈️|trip ✈️ 🧳|travel ✈️ 🧳|rain ☔ 🌧️|rainy ☔|sunny ☀️|sun ☀️|snow ❄️ ⛄|beach 🏖️ 🌊|music 🎵 🎶|movie 🎬 🍿|game 🎮|phone 📱|photo 📸|picture 📷 🖼️|book 📖 📚|study 📚 ✍️|run 🏃|gym 💪 🏋️|strong 💪|luck 🍀 🤞|kiss 😘 💋|hug 🤗 🫂|dog 🐶 🐕|cat 🐱 🐈|christmas 🎄 🎅|halloween 🎃 👻|time ⏰ ⌚|gift 🎁|present 🎁|star ⭐ 🌟|heart ❤️ 💕|omg 😱 🤯|scared 😨 😱|busy 💦 🏃|excited 🤩 🥳|flower 🌸 💐|food 🍽️ 😋|eyes 👀|look 👀|see 👀|clap 👏|japan 🇯🇵 🗾'''
table = {}
for l in HAND.split('|'): k, *e = l.split(' '); table[k] = e
A = json.load(open(cldr, encoding='utf-8'))['annotations']['annotations']
have = set(re.split(r'[\t\n ]', open(out + '/emoji.tsv', encoding='utf-8').read())); base = {x.replace('\ufe0f', ''): x for x in have}
STOP = set('face hand person man woman button flag light dark white black red blue green orange brown purple yellow large medium small up down left right back end soon on top new free ok cool of with without and men women object symbol sign mark letter'.split())
for e, a in A.items():
    n = a.get('tts', [''])[0].lower(); e = base.get(e.replace('\ufe0f', ''))
    if e and re.fullmatch('[a-z]{3,}', n) and n not in STOP: table.setdefault(n, [e])
open(out + '/emoji_en.tsv', 'w', encoding='utf-8').write(''.join(k + '\t' + ' '.join(v) + '\n' for k, v in sorted(table.items()))); print(len(table), '絵文字の語')
