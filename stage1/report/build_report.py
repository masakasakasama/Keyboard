"""results/*.json から report.html（1枚で完結）と、公開用の分割版を作る"""
import base64, gzip, json, os, sys
H = os.path.dirname(os.path.abspath(__file__)); R = H + '/../results/'; B = os.environ.get('KBD_BUILD', '/home/user/build')
J = lambda f: json.load(open(R + f))
f, l, p, dk = J('ja_final.json'), J('ja_learn.json'), J('ja_pred.json'), J('ja_dakuten.json')
r, o, m = f['rates'], f['rates']['old'], f['rates']['none']
cat = [('hand/daily', '日常会話（40問）'), ('hand/mail', '仕事のメール（40問）'), ('hand/tech', 'IT・自動車（40問）'), ('hand/mixed', '日英混在（40問）'), ('jsut/general', '一般の文（200問）'), ('ajimee/wiki', 'Wikipedia（200問）')]
key = lambda x: (x['ctx'], x['read'], x['gold']); O = {key(x): x for x in f['rows'] if x['mode'] == 'old'}
D = dict(
 v=dict(oldA=l['old']['AB']['space'], mozA=l['mozc']['AB']['space'], oldW=l['old']['AB_space']['worse'], mozW=l['mozc']['AB_space']['worse'], dakO=dk['old']['top3'], dakM=dk['mozc']['top3'], pc=p['mozc_cont']['all']['half3']),
 c1=[('学習前', l['old']['before']['space'], l['mozc']['before']['space']), ('普段の文で約900回学習した後', l['old']['A']['space'], l['mozc']['A']['space']), ('同じ読みの多い語も学習した後', l['old']['AB']['space'], l['mozc']['AB']['space'])],
 c2=[(n, o[k]['space'], m[k]['space']) for k, n in cat], c3=[(n, o[k]['top5'], m[k]['top5']) for k, n in cat],
 c4=[('渡さない', m['ctx']['space']), ('文章を渡す', r['text']['ctx']['space']), ('続けて打つ', r['cont']['ctx']['space']), ('Zinna修正', r['patch']['ctx']['space'])],
 c5=[('使い始め', p['old']['all']['half3'], p['mozc']['all']['half3']), ('1回使った後', p['old_learned']['all']['half3'], p['mozc_learned']['all']['half3'])],
 c6=[('使い始め', p['old']['all']['saved'], p['mozc']['all']['saved']), ('1回使った後', p['old_learned']['all']['saved'], p['mozc_learned']['all']['saved'])],
 rows=[[x['src'], x['ctx'], x['read'], x['gold'], x['space'], int(x['sl']), O[key(x)]['space'], int(O[key(x)]['sl'])] for x in f['rows'] if x['mode'] == 'none' and not (x['sl'] and O[key(x)]['sl'])],
 worse={k: l[k]['worse_examples'] for k in l},
 lic=[('Mozc（google/mozc 83e3c2b）', '変換エンジン・辞書', '本体 BSD 3条項。辞書は IPAdic・沖縄辞書など各条件に従う'), ('AJIMEE-Bench', '最終評価200問', 'CC BY-SA 3.0（日本語Wikipedia入力誤りデータセット v2 由来）'), ('JSUT / jsut-label', '調整100問・最終評価200問', 'CC BY-SA 3.0・4.0、CC BY 2.0（文により異なる）'), ('UniDic（unidic-lite）', '読みの作成・表記ゆれの判定', 'BSD／LGPL／GPL から選択'), ('Zinna-IME', '前の文章の修正を比較用に使用', 'LICENSE は Unlicense／MIT-0、README は Apache 2.0 と食い違う'), ('自作問題・定型句・学習用の語', '調整80問・最終評価160問ほか', 'このプロジェクトで作成')])
js = lambda s: s.replace('</', '<\\/')
t = open(H + '/template.html').read().replace('/*DATA*/', 'const D=' + js(json.dumps(D, ensure_ascii=False)))
eng = open(B + '/wasm/mozc.js').read(); data = 'var MOZC_DATA="' + base64.b64encode(gzip.compress(open(B + '/mozc.data', 'rb').read(), 9, mtime=0)).decode() + '"'
out = B + '/report'; os.makedirs(out, exist_ok=True)
open(H + '/report.html', 'w').write(t.replace('/*ENGINE*/', '<script>' + js(eng) + '</script><script>' + data + '</script>'))
open(out + '/index.html', 'w').write(t.replace('/*ENGINE*/', '<script src="mozc.js"></script><script src="mozc-data.js"></script>'))
open(out + '/mozc.js', 'w').write(eng); open(out + '/mozc-data.js', 'w').write(data)
for x in (H + '/report.html', *(out + '/' + y for y in os.listdir(out))): print(x, round(os.path.getsize(x) / 1e6, 1), 'MB')
