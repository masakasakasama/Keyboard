"""日本語版ウィキペディア（CC BY-SA 4.0）から、見出しごとに「地名か」と「元のつづり」を取り出す。
  lbzip2 -dc … | wiki_places.py <出力>    見出し TAB 地名なら1 TAB 書き出しにあるローマ字のつづり"""
import sys, re, html
out = open(sys.argv[1], 'w', encoding='utf8')
PL = re.compile(r'\[\[Category:[^\]|]*(市町村|自治体|都市|の町|の村|の市|の郡|の州|の県|の地名|の地理|の山|の川|の河川|の島|の湖|の駅|鉄道駅|の空港|観光地|の城|の地区|行政区|の区|の郷鎮|の集落|の教区|の海岸|の半島|の温泉|の公園|の道の駅|の神社|の寺|の美術館|の橋)', re.I)
LAT = re.compile(r"[A-ZÀ-Þ][A-Za-zÀ-ɏ'’.\-]+(?: [A-Za-zÀ-ɏ'’.\-]+){0,4}")
t = ns = None; red = False; lat = ''; pl = False; head = 0
def flush():
    if t and ns == '0' and not red and (pl or lat): out.write(f'{t}\t{int(pl)}\t{lat}\n')
for b in sys.stdin.buffer:
    if b.startswith(b'    <title>'):
        flush(); t = html.unescape(b.decode('utf8', 'ignore')[11:-9]); ns = None; red = pl = False; lat = ''; head = 0
    elif b.startswith(b'    <ns>'): ns = b.decode()[8:-6]
    elif b.startswith(b'    <redirect'): red = True
    elif ns != '0' or red: continue
    elif not pl and b'ategory:' in b and b[:2] == b'[[': pl = bool(PL.search(b.decode('utf8', 'ignore')))
    elif not head and b"'''" in b and b'(' in b.replace('（'.encode(), b'('):
        s = html.unescape(b.decode('utf8', 'ignore'))
        name = re.sub(r' \(.*\)$', '', t); i = s.find("'''" + name)
        if i < 0: continue
        head = 1; s = s[i + 3 + len(name):i + 400]
        s = re.sub(r"<ref.*?(</ref>|/>)|<[^>]+>|'''?", '', s); s = re.sub(r'\{\{(?:lang|Lang)\|[a-z\-]+\|([^}]*)\}\}', r'\1', s); s = re.sub(r'\{\{(?:lang-|Lang-)[a-z\-]+(?:-short)?\|([^}|]*)[^}]*\}\}', r'\1', s); s = re.sub(r'\[\[(?:[^|\]]*\|)?([^\]]*)\]\]', r'\1', s)
        m = re.match(r'[^（(。]{0,10}[（(]([^）)]{2,200})', s)
        if m:
            x = LAT.search(m[1])
            if x and len(x[0]) >= 3: lat = x[0].strip(" .-'")
flush()
