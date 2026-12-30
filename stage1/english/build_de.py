"""ドイツ語の単語データのもとを作る。 build_de.py <作業フォルダ> <キーの確率表の出力>
作業フォルダに: talk.txt（ドイツ語版 Wikipedia の質問コーナー: Auskunft・Café・Fragen zur Wikipedia・Suchhilfe の過去ログ）,
 art.txt（同じく記事の一部）, wq.xml.bz2（ドイツ語版 Wikiquote）, de_gsd-ud-*.conllu（UD German-GSD）。どれも CC BY-SA。単語の頻度は wordfreq（CC BY-SA）
出力: de_train.txt（文。種類 TAB 文）, de_talk_dev/test.txt, de_gsd_dev/test.txt（測定用。学習に入れない）, de_base.lm（語彙・大文字の形・出やすさ）
ä ö ü ß は { | } ~ に置き換える（大文字は [ \\ ] ^）。つながりは build_ngram.cc の de=1 で数える。"""
import sys, re, html, zlib, bz2, math, struct
from collections import Counter, defaultdict
from multiprocessing import Pool
import wordfreq
D, prior = sys.argv[1:3]
MAP = str.maketrans('äöüßÄÖÜẞ', '{|}~[\\]^'); JUNK = str.maketrans('{|}~[\\]^', '        ')
enc = lambda s: s.translate(MAP)
SIG = re.compile(r"(?:<[^>]*>|''+|[-–—~\s(])*\[\[(?::?[a-z\-]+:)?(?:Benutzer(?:in)?|Benutzer(?:in)? Diskussion|User|User talk|BD|Spezial|Special)[ _]?:.*$", re.I)
def clean(l):
    l = SIG.sub('', l.lstrip(' :*#;')); l = re.sub(r'\d\d:\d\d, \d+\. \w+\.? \d{4} \(\w+\).*', '', l)
    l = re.sub(r'\[\[(?:Datei|Bild|File|Kategorie):[^\]]*\]\]', ' ', l); l = re.sub(r'\[\[(?:[^\]|]*\|)?([^\]]*)\]\]', r'\1', l); l = re.sub(r'\[https?://\S+ ?([^\]]*)\]', r'\1', l); l = re.sub(r'https?://\S+', '#', l)
    l = re.sub(r'<[^>]*>', ' ', l).replace("'''", '').replace("''", '')
    for a, b in ('’', "'"), ('‘', "'"), ('“', '"'), ('”', '"'), ('„', '"'), ('«', '"'), ('»', '"'), ('\xad', ''), ('\xa0', ' '), ('&', ' # '): l = l.replace(a, b)
    return re.sub(r'\s+', ' ', l.translate(JUNK)).strip()
OK = re.compile('[A-Za-zÄÖÜäöüß]')
def page(a):
    kind, title, body = a
    body = html.unescape(html.unescape(body)); body = re.sub(r'<!--.*?-->|<ref[^>/]*/>|<ref.*?</ref>|\{\|.*?\|\}|<(math|pre|source|syntaxhighlight|code|poem|gallery)\b.*?</\1>', ' ', body, flags=re.S)
    for _ in range(3): body = re.sub(r'\{\{[^{}]*\}\}', ' ', body)
    k = zlib.crc32(title.encode()) % 40; o = []
    for l in body.split('\n'):
        if not l.strip() or l.lstrip(' :*#')[:1] in '=|!{}<': continue
        if kind == 'W' and l[0] in ' :*#;': continue
        l = clean(l)
        if 12 <= len(l) <= 3000 and len(OK.findall(l)) >= .7 * len(l): o.append(l)
    return kind, 'dev' if k == 0 else 'test' if k == 1 else 'train', o
def pages():
    for f, kind in ('talk.txt', 'R'), ('art.txt', 'W'):
        for p in open(f'{D}/{f}', encoding='utf8').read().split('\x01')[1:]: t, _, b = p.partition('\n'); yield kind, t, b
    x = bz2.open(f'{D}/wq.xml.bz2', 'rt', encoding='utf8').read()
    for m in re.finditer(r'<title>([^<:]*)</title>.*?<text[^>]*>(.*?)</text>', x, re.S): yield 'Q', m[1], m[2]
MISS = set('''vieleicht villeicht warscheinlich warscheinlichkeit standart seperat entgültig wiederspiegeln aufjedenfall garnicht garnichts ersteinmal nähmlich ziehmlich
intressant orginal rythmus addresse agressiv gallerie reperatur terasse vorraus maschiene tollerant vorallem desweiteren zumindestens einzigste vorraussetzung vorrausgesetzt
wiederrum wiedersprechen wiederspruch kompatiebel bischen dass'''.split()) - {'dass'} | set()
WORD = re.compile(r"[A-Za-zÄÖÜäöüßẞ]+(?:'[A-Za-zÄÖÜäöüß]+)*|[.!?;:]|\S")
def main():
    out = {'train': [], 'dev': [], 'test': []}; seen = set()
    with Pool(4) as p:
        for kind, sp, ls in p.imap(page, pages(), 64):
            if kind != 'R': sp = 'train'
            for l in ls:
                if l not in seen: seen.add(l); out[sp].append((kind, l))
    gsd = {s: [clean(l[9:]) for l in open(f'{D}/de_gsd-ud-{s}.conllu', encoding='utf8') if l.startswith('# text = ')] for s in ('train', 'dev', 'test')}
    held = set(gsd['dev'] + gsd['test']); out['train'] = [x for x in out['train'] if x[1] not in held] + [('E', l) for l in gsd['train']]
    for s, f in ('dev', 'de_talk_dev'), ('test', 'de_talk_test'): open(f'{D}/{f}.txt', 'w').writelines(f'R\t{enc(l)}\n' for _, l in out[s])
    for s in 'dev', 'test': open(f'{D}/de_gsd_{s}.txt', 'w').writelines(f'E\t{enc(l)}\n' for l in gsd[s])
    open(f'{D}/de_train.txt', 'w').writelines(f'{k}\t{enc(l)}\n' for k, l in out['train'])
    print({k: len(v) for k, v in out.items()}, Counter(k for k, _ in out['train']))
    # 単語の数と、文の途中での大文字・小文字
    DET = set('der die das des dem den ein eine einen einem einer eines kein keine keinen mein meine meinen meinem meiner dein deine sein seine seinen unser unsere beim zum zur im am vom ins fürs viel vielen herzlichen besten lieben guten gute gutes schönen schönes nächsten nächste letzten ganzen ersten dieses diese dieser jeden'.split())
    after = defaultdict(lambda: [0, 0])
    cnt = Counter(); form = defaultdict(Counter); wt = {'R': 1, 'W': .3, 'Q': 1, 'E': 6}; tail = Counter(); keys = Counter()
    for k, l in out['train']:
        start = True; prev = ''
        for t in WORD.findall(l):
            if not t[0].isalpha(): prev = ''; start = start and t in '"#' or t in '.!?:'; continue
            w = t.lower().replace('ẞ', 'ß'); cnt[w] += wt[k]
            if not start: form[w][t] += 1
            if prev in DET: after[w][t[0].isupper()] += 1
            start = False; prev = w
    wf = wordfreq.get_frequency_dict('de', wordlist='large'); good = re.compile("[a-zäöüß]+(?:'[a-z]+)?")
    N = sum(cnt.values()); F = {}
    for w in set(cnt) | set(wf):
        if not good.fullmatch(w) or len(w) > 30 or (len(w) == 1 and w not in 'ao'): continue
        c = cnt[w] / N; f = wf.get(w, 0)
        if f < 2e-8 and cnt[w] < 6 or w in MISS: continue
        if re.search('iess|heiss|weiss|reiss|gross|strasse|spass', w) and w not in ('weissagung', 'weissagen', 'grosso'): continue   # スイスのつづり
        F[w] = (.5 * f + .5 * c) if f else .3 * c
    slips = []
    # ß・ウムラウトを省いたり、古いつづりだったりする形は、正しい形のほうがずっと多ければ入れない
    def rival(w):
        for a, b, n in ('ss', 'ß', 8), ('ß', 'ss', 20), ('ae', 'ä', 8), ('oe', 'ö', 8), ('ue', 'ü', 8), ('a', 'ä', 150), ('o', 'ö', 150), ('u', 'ü', 150):
            for m in re.finditer(a, w):
                x = w[:m.start()] + b + w[m.end():]
                if F.get(x, 0) > n * F[w]: return True
        # よくある語の打ち間違い（nciht・vielleciht・wrid）が、もとの文にまざったもの
        if len(w) > 3 and F[w] < 1e-5 and not w.endswith('end'):
            for i in range(len(w) - 1):
                if w[i] != w[i + 1] and F.get(w[:i] + w[i + 1] + w[i] + w[i + 2:], 0) > 2500 * F[w]: slips.append(w); return True
            if len(w) > 5:
                for i in range(1, len(w)):
                    if any(F.get(w[:i] + c + w[i:], 0) > 4000 * F[w] for c in 'abcdefghijklmnopqrstuvwxyzäöüß') or F.get(w[:i] + w[i + 1:], 0) > 4000 * F[w]: slips.append(w); return True
        return False
    bad = {w for w in F if rival(w)}; print('除いた形', len(bad), sorted(bad, key=lambda w: -F[w])[:40]); print('打ち間違い', len(slips), sorted(slips, key=lambda w: -F[w])[:120:2])
    top = sorted((w for w in F if w not in bad), key=lambda w: -F[w])[:110000]
    NOUN = re.compile('.{3,}(ung|ungen|heit|heiten|keit|keiten|schaft|schaften|tion|tionen|tät|ismus|nis|nisse)$')
    disp = {}
    for w in top:
        f = form[w]; n = sum(f.values()); cap = sum(v for t, v in f.items() if t[0].isupper())
        if n >= 2 and cap >= .88 * n: disp[w] = max(((v, t) for t, v in f.items() if t[0].isupper()))[1]
        elif cap >= 3 and after[w][1] >= 5 and after[w][1] >= .85 * sum(after[w]): disp[w] = '+' + w[0].upper() + w[1:]
        elif n < 2 and NOUN.match(w): disp[w] = w[0].upper() + w[1:]
        if w in disp and len(w) > 5 and disp[w].isupper() and disp[w][0] != '+': disp[w] = w[0].upper() + w[1:]
    print('語彙', len(top), '大文字', len(disp), [disp[w] for w in top if w in disp and disp[w][0] == '+'][:60]); print('両方ある', [w for w in top[:3000] if .3 < sum(v for t, v in form[w].items() if t[0].isupper()) / max(1, sum(form[w].values())) < .88][:60])
    A = sorted((enc(w).encode(), enc(disp.get(w, '')).encode(), F[w]) for w in top); T = sum(a[2] for a in A)
    blob = b''.join(a[0] + b'\0' + a[1] + b'\0' for a in A)
    open(f'{D}/de_base.lm', 'wb').write(b'ENLM2G\0\0' + struct.pack('<6I', len(A), 0, 0, 0, 0, len(blob)) + blob + struct.pack(f'<{len(A)}H', *[min(65535, round(-500 * math.log(a[2] / T))) for a in A]))
    # 直前2文字から、次に来るキーの確率（当たり判定用。english.tsv と同じ形）
    AB = 'abcdefghijklmnopqrstuvwxyzäöüß'; C = defaultdict(Counter)
    for w, c in cnt.items():
        if not good.fullmatch(w): continue
        w = w.replace("'", '')
        for i, x in enumerate(w):
            for h in {'*', w[i - 1] if i else '^', w[i - 2:i] if i > 1 else '*'}: C[h][x] += c
    with open(prior, 'w', encoding='utf8') as f:
        f.write('\t' + ','.join(AB) + '\n')
        for h in ['*', '^'] + sorted(k for k in C if k not in '*^'):
            n = sum(C[h].values())
            if n < 200 and len(h) > 1: continue
            f.write(h + '\t' + ','.join(str(round(-10 * math.log((C[h][x] + n * .01 / 30 + 1) / (n * 1.01 + 30)))) for x in AB) + '\n')
if __name__ == '__main__': main()
