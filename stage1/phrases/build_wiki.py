"""最近の言葉の辞書を作る。  build_wiki.py <wiki_extract の出力> <閲覧数のフォルダ> <mozcのdictionary_oss> <出力>
見出しと読み: 日本語版ウィキペディア（CC BY-SA 4.0、2026-12-01 時点）。閲覧数: Wikimedia pageviews（CC0、2026年の36時間分）。
Mozc の辞書に同じ組があるものは足さない。値段（出にくさ）は、両方にある語で閲覧数と Mozc の値段の関係を測って決める。"""
import unicodedata, sys, re, glob, math, os, statistics, urllib.parse
from collections import Counter, defaultdict
ext, pv, dic, outf = sys.argv[1:5]; MINV = int(os.environ.get('MINV', 25)); ADD = int(os.environ.get('ADD', 300))
V = Counter()
for f in glob.glob(pv + '/2026*'):
    for l in open(f, encoding='utf8', errors='ignore'):
        t = l.split(' ')
        if len(t) >= 3 and t[2].isdigit(): V[t[1].replace('_', ' ')] += int(t[2])
hira = lambda s: ''.join(chr(ord(c) - 96) if 'ァ' <= c <= 'ヶ' else c for c in s)
base = lambda t: re.sub(r' \(.*\)$', '', t)
P = {}; R = defaultdict(list); W = Counter()
for l in open(ext, encoding='utf8'):
    a = l.rstrip('\n').split('\t')
    if a[0] == 'R': R[a[2]].append(a[1])
    else: P[a[1]] = a[2]
from difflib import SequenceMatcher
ROMA = dict(zip('あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをんがぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽゔっーぁぃぅぇぉゃゅょゎ', 'a i u e o ka ki ku ke ko sa si su se so ta ti tu te to na ni nu ne no ha hi hu he ho ma mi mu me mo ya yu yo ra ri ru re ro wa o n ga gi gu ge go za zi zu ze zo da zi zu de do ba bi bu be bo pa pi pu pe po bu _ _ a i u e o ya yu yo wa'.split()))
LET = dict(zip('ABCDEFGHIJKLMNOPQRSTUVWXYZ', 'えー びー しー でぃー いー えふ じー えいち あい じぇー けー える えむ えぬ おー ぴー きゅー あーる えす てぃー ゆー ぶい だぶりゅー えっくす わい ぜっと'.split()))
def sounds_like(s, k):   # つづりと読みが似ているか。転送元には別の作品名や登場人物も多いため
    a = re.sub('[^a-z]', '', s.lower().replace('ph', 'f').replace('sh', 's').replace('ch', 't').replace('th', 's').replace('x', 'ks')).translate(str.maketrans('lvcqjyf', 'rbkkzih'))
    b = ''.join(ROMA.get(c, '') for c in k).replace('_', '').translate(str.maketrans('yf', 'ih'))
    return bool(a) and SequenceMatcher(None, a, b, False).ratio() >= .6 and a[0] == b[:1]
def kana_only(s): return bool(re.fullmatch('[ぁ-ゖァ-ヺー・]+', s))
# 地名（places.tsv があれば）: 閲覧数が少なくても入れる。書き出しにある元のつづりも、同じ読みで出せるようにする
PLACE = set(); LATIN = {}
if len(sys.argv) > 5:
    for l in open(sys.argv[5], encoding='utf8'):
        t, p, x = l.rstrip('\n').split('\t')
        if p == '1': PLACE.add(t)
        if x: LATIN[t] = x
C = {}; PL = set(); LAT = {}
for t, r in P.items():
    s = base(t); v = V[t] + sum(V[x] for x in R.get(t, ()))
    if kana_only(s): r = hira(s.replace('・', ''))
    if r and re.fullmatch('[ぁ-ゖー]{2,24}', r): 
        C[r, s] = C.get((r, s), 0) + v
        if t in PLACE: PL.add((r, s))
        x = LATIN.get(t)
        if x and re.fullmatch('[ァ-ヺー・]+', s) and re.fullmatch("[A-Za-zÀ-ɏ .'-]{3,24}", x) and sounds_like(unicodedata.normalize('NFKD', x), r):
            LAT[r, x] = max(LAT.get((r, x), 0), v); PL.add((r, s))   # つづりと読みが合う外国の名前は、地名と同じ扱い
    if re.fullmatch('[A-Z]{3,5}', s): C[''.join(LET[c] for c in s), s] = v   # 大文字の略語は1字ずつ読む
    for x in R.get(t, ()):   # 転送元がかなだけなら、それも1つの言葉（読みの転送は、見出しの読みとして使う）
        b = base(x)
        if kana_only(b):
            k = hira(b.replace('・', ''))
            if re.search('[ァ-ヺ]', b) and len(k) >= 3: C[k, b] = max(C.get((k, b), 0), V[x])
            if re.search('[A-Za-z]', s) and not re.search('[一-鿿ぁ-ゖ]', s) and len(k) >= 3 and sounds_like(s, k): C[k, s] = max(C.get((k, s), 0), v // 2)
for l in open(sys.path[0] + '/brand_words.tsv', encoding='utf8'):
    if l[0] != '#': r, s = l.rstrip('\n').split('\t'); C[r, s] = max(400, V[s] // 2)
have = {}; KEYS = set()
for f in glob.glob(dic + '/dictionary0*.txt'):
    for l in open(f, encoding='utf8'):
        k, a, b, c, v = l.rstrip('\n').split('\t')[:5]; have[k, v] = min(int(c), have.get((k, v), 99999)); KEYS.add(k)
# 目盛り合わせ
B = defaultdict(list)
for (r, s), v in C.items():
    if v >= MINV and (r, s) in have and len(s) >= 2: B[int(math.log2(v))].append(have[r, s])
med = {k: statistics.median(x) for k, x in B.items() if len(x) >= 30}; print('閲覧数の段と値段の中央', {k: (len(B[k]), med[k]) for k in sorted(med)})
n = sum(len(B[k]) for k in med); mx = sum(k * len(B[k]) for k in med) / n; my = sum(med[k] * len(B[k]) for k in med) / n
sl = sum(len(B[k]) * (k - mx) * (med[k] - my) for k in med) / sum(len(B[k]) * (k - mx) ** 2 for k in med); print('傾き', round(sl), '中心', round(mx, 1), round(my))
bad = [l.strip() for l in open(dic + '/suggestion_filter.txt', encoding='utf8') if l[0] != '#' and len(l.strip()) > 1]
NG = re.compile('性行為|性器|性交|AV女優|アダルト|セックス|クンニ|フェラチオ|オナニー|自慰|強姦|レイプ|ポルノ|風俗|売春|買春|陰茎|陰核|肛門|射精|乳房|巨乳|ソープランド|体位|裏ビデオ|近親|獣姦|児童性|痴漢|盗撮|ペニス|オーガズム|自殺|殺人|刺殺|殺害|殺傷|焼死|死体|心中事件|虐待|無差別|惨殺|監禁|誘拐|わいせつ|暴行|リンチ')   # 急に候補に出ると困る言葉
for k, v in LAT.items():
    if k not in C: C[k] = v; PL.add(k)
rows = []
for (r, s), v in C.items():
    if v < (1 if (r, s) in PL else MINV) or (r, s) in have or len(r) < 3 or len(s) < 2 or len(s) > 24: continue
    if re.fullmatch('[ぁ-ゖー]+', s) and v < MINV * 20: continue          # ひらがなだけの語はよく見られるものだけ
    if re.search(r'^\d|一覧|登場人物|\d+年|[:：/／]|曖昧', s) or s in bad or NG.search(s): continue
    c = my + sl * (math.log2(v) - mx) + ADD
    if (r, s) in LAT: c += 900   # 元のつづりは、カタカナの後ろ
    if len(r) <= 4: c += 600      # 短い読みや、同じ読みの言葉がもうあるものは、ふつうの言葉をじゃましないように後ろへ
    if r in KEYS: c += 600
    rows.append((r, s.replace('　', ' '), v, int(min(9500, max(4200, c)))))
for r, s, v, c in list(rows):   # ゔぁ → ば でも出す
    q = r
    for a, b in zip('ゔぁ ゔぃ ゔぇ ゔぉ ゔ'.split(), 'ばびべぼぶ'): q = q.replace(a, b)
    if q != r and (q, s) not in C: rows.append((q, s, v, c + 100))
rows.sort(key=lambda x: -x[2])
open(outf, 'w', encoding='utf8').writelines(f'{r}\t1920\t1920\t{c}\t{s}\n' for r, s, v, c in rows)
print('追加', len(rows)); print(' '.join(f'{s}({r}){v}/{c}' for r, s, v, c in rows[:60]))
