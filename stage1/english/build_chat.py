"""会話の文を集める。 build_chat.py <wikiquoteのbz2> <Tatoebaのタブ区切り…> -- <学習用の出力> <評価用の出力>
Wikiquote（CC BY-SA 4.0）は、ドラマや映画のせりふ（「'''名前''': せりふ」の行）だけを使う。Tatoeba は CC BY 2.0。
評価用には、文の20分の1を取り分け、学習に入れない。"""
import sys, bz2, re, html, zlib
i = sys.argv.index('--'); wq, tato = sys.argv[1], sys.argv[2:i]; train, test = sys.argv[i + 1:]
seen = set(); T = open(train, 'w'); E = open(test, 'w'); n = [0, 0, 0]
# 例文集にやたらと出る名前。続きの予測に出ないよう、知らない語として扱う
NAME = re.compile(r"\b(Tom|Mary|John|Alice|Ken|Bob|Jack|Bill|Boston)('s)?\b")
def out(s, k):
    s = re.sub(r'\s+', ' ', s.replace('’', "'").replace('‘', "'").replace('“', '"').replace('”', '"').replace('…', '. ')).strip()
    if not 2 <= len(s) <= 400 or sum(c.isascii() for c in s) < len(s): return
    h = zlib.crc32(re.sub(r'[^a-z]', '', s.lower()).encode())
    if h in seen: return
    seen.add(h); n[k] += 1
    if h % 20 == 0: E.write('TQ'[k] + '\t' + s + '\n'); n[2] += 1
    else: T.write('TQ'[k] + '\t' + (NAME.sub('#', s) if k == 0 else s) + '\n')
for f in tato:
    for l in open(f, encoding='utf8'): out(l.split('\t')[0], 0)
LINE = re.compile(r"^[:*]*\s*(?:<i>)?'''?'?([^':\[\]]{1,40}|\[\[[^\]]{1,60}\]\])(?::'''?'?|'''?'?\s*(?:\([^)]*\)|''[^']*'')?\s*:)\s*(.+)$")
with bz2.open(wq, 'rt', encoding='utf8', errors='ignore') as f:
    for l in f:
        if "''" not in l: continue
        m = LINE.match(html.unescape(l.strip()))
        if not m: continue
        s = re.sub(r"<ref.*?(</ref>|/>)|<[^>]*>|\{\{.*?\}\}", ' ', m.group(2)); s = re.sub(r"\[\[(?:[^\]|]*\|)?([^\]]*)\]\]", r'\1', s)
        s = re.sub(r"''+[^']*''+(?=\s|$)|\[[^\]]*\]|\([^)]*\)", ' ', s).replace("''", ''); out(s, 1)
print('Tatoeba', n[0], 'Wikiquote', n[1], '評価用', n[2])
