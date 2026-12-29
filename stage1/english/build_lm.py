"""英語の単語データを作る。
  build_lm.py CORPUS_DIR OUT CHAT（build_chat.py の学習用の出力）
入力: wordfreq（語の頻度, CC BY-SA 4.0）, WikiText-103（CC BY-SA 3.0）,
      Taskmaster 1-4（CC BY 4.0）, Schema-Guided Dialogue（CC BY-SA 4.0）,
      UD English-EWT の train のみ（CC BY-SA 4.0）,
      会話の文: 英語版 Wikiquote のせりふ（CC BY-SA 4.0）, Tatoeba（CC BY 2.0）
出力: 語彙・単語の出やすさ・直前1語/2語とのつながり（整数コスト = -500*ln P）
"""
import glob, json, math, re, struct, sys
from collections import Counter
from multiprocessing import Pool
import wordfreq
corp, out, chat = sys.argv[1:4]
TOK = re.compile(r"[A-Za-z]+(?:'[A-Za-z]+)*|[.!?;:,()\"]|\S+")
VOCAB_N = 80000
# 一般の頻度表では弱い IT・自動車の語（自作）
EXTRA = """infotainment powertrain drivetrain firmware middleware frontend backend dashboard webhook refactor refactoring
debug debugging timeout localhost dropdown tooltip changelog codebase uptime downtime rollback roadmap standup backlog
onboarding deployment deploy deployed kubernetes docker github gitlab slack jira confluence figma notion chatgpt openai
android iphone ipad macos linux ubuntu windows bluetooth wifi usb json yaml html css javascript typescript python kotlin java
toyota honda nissan mazda subaru suzuki mitsubishi lexus tesla hyundai volkswagen mercedes bmw audi porsche volvo ford
torque chassis steering calibrate calibration lidar radar ecu adas autosar gearbox crankshaft camshaft tailgate dashcam
tokyo osaka kyoto nagoya yokohama sapporo fukuoka shibuya shinjuku""".split()
# 頻度表に混じっている、よくある綴り間違い（自作の一覧）。正しい語とみなさない
MISSPELL = set('''recieve recieved recieving definately seperate seperated seperately occured occuring untill wich beleive believeing acheive acheived
goverment tommorow tommorrow tomorow neccessary necesary accomodate begining existance experiance freind freinds happend immediatly independant
knowlege libary occassion posession realy recomend refered relevent succesful successfull suprise suprised thier truely wierd writting adress
basicly probaly becuase beacuse becasue becuse teh hte taht waht jsut enviroment apparantly arguement embarass foward grammer heigth
liason maintainance millenium noticable paralel persue preceeding priviledge restaraunt rythm shedule sieze tounge tyrany yeild'''.split())
# つなげて書くのは間違いの語。辞書に入れず、2語に分けて直す
MISSPELL |= set('thankyou alot aswell atleast infact eachother incase goodmorning ofcourse highschool noone abit inorder upto youguys loveyou missyou iloveyou howare areyou'.split())
# いつも大文字で始める語（自作の一覧）
ALWAYS = '''monday tuesday wednesday thursday friday saturday sunday january february april june july august september october november december
english japanese american british french german spanish italian chinese korean indian canadian australian european russian mexican
japan america england france germany spain italy china korea india canada australia europe russia mexico london paris christmas google facebook'''.split()
# 名前にも使うが、普通の言葉として打つことが多い語（自作の一覧）
PLAIN = set('''hello hey die mad holiday holy lord lady sun lake hill hills bay creek fox bond mount mountain street university union cup grand empire institute association
academy republic santa saint premier corporation avenue supreme studios billboard angel angels gulf frozen arsenal dean cape hearts bureau giants enterprise commonwealth
phoenix admiral knight regal guardian guardians delta federation springs sonic robin boulevard marvel palm joker doc bang pearl daddy papa mama villa tigers township eagles metro commons
potter mint thunder marines halo herald mega knives marshal cardinals guild baron isle berry cowboys dame paramount buck bulls reds patriots hedgehog titans hawks panthers
swan gems hawk prince princess wars tech dick rob bush rolling jewels tomatoes rotten shuttered plaza virgin eve com op gen vol apple congress senate ministry navy
rose bill mark will may march hope faith grace joy art drew chase hunter carter mason turner baker smith cook parker fisher porter walker shepherd ranger rangers
pope bible colonel earl duke tribune symphony renaissance parasite outta darling cedar ruby luna gothic parkway meteorological heavyweight legion apollo'''.split())
# チャットの略語や、頻度表では弱い口語（自作の一覧）。正しい語とみなし、直さない
CHAT = '''omg nvm brb idk idc lmao lmfao rofl tbh btw fyi asap rn ikr smh ngl imo imho ily wyd wya hmu gtg ttyl thx tysm pls plz ty np yw lmk fr dm dms hbu wbu ofc jk bf gf gn gm tmrw
tmr tn ppl bc u ur r k kk yea yeah yep yup nope nah haha hahaha hahahaha hehe hehehe lol lolol xd xoxo ugh aww awww hmm hmmm umm uh um yay woah whoa ooh oops omw bday vid vids pic pics fam bro sis bestie
lowkey highkey vibe vibes resend wifi app apps emoji emojis selfie selfies insta uber netflix youtube tiktok gonna wanna gotta kinda sorta dunno lemme gimme cuz coz tho thru ya yall
ok okay sup hiya heya hii heyy sooo soo goodnight sushi ramen izakaya matcha onigiri'''.split()
UP = {'ecu': 'ECU', 'adas': 'ADAS', 'autosar': 'AUTOSAR', 'lidar': 'LiDAR', 'usb': 'USB', 'json': 'JSON', 'yaml': 'YAML', 'html': 'HTML', 'css': 'CSS', 'github': 'GitHub', 'gitlab': 'GitLab', 'iphone': 'iPhone', 'ipad': 'iPad', 'macos': 'macOS', 'bmw': 'BMW', 'chatgpt': 'ChatGPT', 'openai': 'OpenAI', 'javascript': 'JavaScript', 'typescript': 'TypeScript', 'pdf': 'PDF', 'url': 'URL', 'api': 'API', 'sql': 'SQL', 'cpu': 'CPU', 'gps': 'GPS', 'ok': 'OK', 'tv': 'TV', 'uk': 'UK', 'usa': 'USA', 'ai': 'AI', 'ceo': 'CEO', 'faq': 'FAQ', 'atm': 'ATM', 'dvd': 'DVD', 'i': 'I'}

def lines(src):
    kind, path, a, b = src
    if kind == 'wiki':
        with open(path, 'rb') as f:
            f.seek(a)
            if a: f.readline()
            while f.tell() < b:
                l = f.readline()
                if not l: break
                t = l.decode('utf8', 'ignore').replace(' @-@ ', '-').replace(' @,@ ', ',').replace(' @.@ ', '.')
                yield re.sub(r" (n't|'s|'re|'ve|'ll|'d|'m)\b", r'\1', t.replace('<unk>', '#'))
    elif kind == 'tm':
        for c in json.load(open(path)):
            for u in c['utterances']: yield u.get('text') or ''
    elif kind == 'sgd':
        for c in json.load(open(path)):
            for u in c['turns']: yield u['utterance']
    elif kind == 'ewt':
        for l in open(path):
            if l.startswith('# text = '): yield l[9:]

def count(src):
    if src[0] == 'chat': return count_lines(src, src[2])
    return count_lines(src, lines(src))
def count_lines(src, L):
    uni, bi, tri, cap = Counter(), Counter(), Counter(), Counter()
    for l in L:
        a, b = None, '<s>'
        for t in TOK.findall(l):
            if t in '.!?;:\n' : a, b = None, '<s>'; continue
            if t in ',"()': a = None; b = ','; continue
            if not t[0].isalpha() or not re.fullmatch(r"[A-Za-z']+", t): a = b = None; continue
            w = t.lower()
            if b != '<s>': cap[(w, t)] += 1
            uni[w] += 1
            if b and b != ',':
                bi[(b, w)] += 1
                if a: tri[(a, b, w)] += 1
            a, b = (b if b != ',' else None), w
    m = 1 if src[0] == 'wiki' else 0
    tri = Counter({k: v for k, v in tri.items() if v > m})
    if src[0] == 'chat': cap['kind'] = src[1]
    return src[0], uni, bi, tri, cap

def main():
    import os
    wp = f'{corp}/wikitext-103/train.csv'; n = min(os.path.getsize(wp), 260_000_000); k = 16
    src = [('wiki', wp, i * n // k, (i + 1) * n // k) for i in range(k)]
    src += [('tm', p, 0, 0) for p in glob.glob(f'{corp}/Taskmaster/TM-1-2019/*dialogs.json') + glob.glob(f'{corp}/Taskmaster/TM-2*/data/*.json')]  # TM-3・4 は映画の予約ばかりなので使わない
    src += [('sgd', p, 0, 0) for p in glob.glob(f'{corp}/dstc8-schema-guided-dialogue/*/dialogues_*.json')[::12]]
    src += [('ewt', f'{corp}/UD_English-EWT/en_ewt-ud-train.conllu', 0, 0)]
    cl = {'T': [], 'Q': []}
    for l in open(chat): cl[l[0]].append(l[2:-1])
    src += [('chat', k, cl[k][i::n_]) for k, n_ in (('T', 2), ('Q', 12)) for i in range(n_)]
    W = {'wiki': 0.3, 'tm': 0.2, 'sgd': 0.1, 'ewt': 6.0, 'T': 3.0, 'Q': 1.0}
    U, B, T, C = Counter(), Counter(), Counter(), Counter()
    with Pool(4) as p:
        for s, u, b, t, c in p.imap_unordered(count, src):
            w = W[c['kind']] if 'kind' in c else W[s]
            c.pop('kind', None)
            for D, d in ((U, u), (B, b), (T, t)):
                for x, v in d.items(): D[x] += w * v
            C.update(c)
    vocab = [w for w in wordfreq.top_n_list('en', 130000) if re.fullmatch(r"[a-z]+(?:'[a-z]+)*", w)]
    vocab = [w for w in vocab if w not in MISSPELL]
    single = set('ai')
    vocab = [w for w in vocab if len(w) > 1 or w in single]
    # 2〜3字の語は、頻度表に略号の断片が多いので上位だけ残す
    vocab = [w for i, w in enumerate(vocab) if len(w) > 3 or i < 6000][:VOCAB_N]
    vocab += [w for w in dict.fromkeys(EXTRA + CHAT) if w not in set(vocab)]
    # EWT の学習用の文で、固有名詞ではない小文字の語として出たものは、普通の言葉とみなす
    common = set(PLAIN)
    for l in open(f'{corp}/UD_English-EWT/en_ewt-ud-train.conllu'):
        f = l.split('\t')
        if len(f) > 3 and f[3] != 'PROPN' and f[1].islower(): common.add(f[1])
    casing, best = {}, {}
    for (w, t), v in C.items(): best.setdefault(w, Counter())[t] += v
    for w in vocab:
        c = best.get(w)
        if c and w not in common:
            t, v = c.most_common(1)[0]
            if t != w and v >= 0.85 * sum(c.values()) and sum(c.values()) >= 5: casing[w] = t
    for w in ALWAYS + 'toyota honda nissan mazda subaru suzuki mitsubishi lexus tesla hyundai volkswagen mercedes audi porsche volvo tokyo osaka kyoto nagoya yokohama sapporo fukuoka shibuya shinjuku kubernetes android linux ubuntu bluetooth kotlin'.split(): casing[w] = w.capitalize()
    casing.update(UP)
    for w in CHAT:
        if w not in ('ok', 'okay', 'youtube', 'netflix', 'tiktok'): casing.pop(w, None)
    for w in ("i'm", "i'll", "i've", "i'd"): casing[w] = 'I' + w[1:]
    vocab.sort(); ID = {w: i for i, w in enumerate(vocab)}; S = len(vocab)
    ID['<s>'] = S
    tot = sum(U[w] for w in vocab); chatset = set(CHAT)
    # 単語の出やすさ = 頻度表とコーパスの平均
    p = [0.6 * max(wordfreq.word_frequency(w, 'en'), 2e-6 if w in chatset else 2e-8) + 0.4 * U[w] / tot for w in vocab]
    z = sum(p); cost = lambda x: min(65535, max(0, round(-500 * math.log(x))))
    uc = [cost(x / z) for x in p]
    # 絶対値割引（D=0.6）。引いた分は一つ短い履歴に回す
    def table(counts, mn, ctxlen):
        g = {}
        for key, v in counts.items():
            if v < mn or any(x not in ID for x in key): continue
            g.setdefault(tuple(ID[x] for x in key[:-1]), []).append((ID[key[-1]], v))
        rows = []
        for h in sorted(g):
            r = sorted(g[h]); n_ = sum(v for _, v in r)
            # 履歴の全出現数を分母にする（刈り取った分は backoff に回る）
            rows.append((h, r, n_))
        return rows
    h1, h2 = Counter(), Counter()
    for (a, b), v in B.items(): h1[a] += v
    for (a, b, c), v in T.items(): h2[(a, b)] += v
    D = 0.6
    with open(out, 'wb') as f:
        f.write(b'ENLM2\0\0\0')
        bi, tri = table(B, 2, 1), table(T, 2.5, 2)
        f.write(struct.pack('<IIIII', S, len(bi), sum(len(r) for _, r, _ in bi), len(tri), sum(len(r) for _, r, _ in tri)))
        blob = b''.join(w.encode() + b'\0' + casing.get(w, '').encode() + b'\0' for w in vocab)
        f.write(struct.pack('<I', len(blob))); f.write(blob)
        f.write(struct.pack(f'<{S}H', *uc))
        inv = {i: w for w, i in ID.items()}
        for rows, H in ((bi, lambda h: h1[inv[h[0]]]), (tri, lambda h: h2[(inv[h[0]], inv[h[1]])])):
            pos = 0; heads = b''; ids = []; cs = []
            for h, r, _ in rows:
                n_ = max(H(h), sum(v for _, v in r)); kept = 0
                for w, v in r:
                    q = max(v - D, 1e-3) / n_; kept += q; ids.append(w); cs.append(cost(q))
                bo = cost(max(1 - kept, 1e-3))
                heads += struct.pack('<IIIHH', h[0], h[1] if len(h) > 1 else 0, pos, len(r), bo) if len(r) < 65536 else 1 / 0
                pos += len(r)
            f.write(heads); f.write(struct.pack(f'<{len(ids)}I', *ids)); f.write(struct.pack(f'<{len(cs)}H', *cs))
    print('vocab', S, 'bigram', sum(len(r) for _, r, _ in bi), 'trigram', sum(len(r) for _, r, _ in tri), 'cased', len(casing), 'bytes', os.path.getsize(out))
if __name__ == '__main__': main()
