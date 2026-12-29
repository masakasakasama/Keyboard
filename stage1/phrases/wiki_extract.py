"""日本語版ウィキペディアの配布データ（CC BY-SA 4.0）から、見出し・読みの組と転送を取り出す。
  lbzip2 -dc jawiki-…-pages-articles.xml.bz2 | wiki_extract.py <出力>
本文は使わず、書き出しの「'''見出し'''（よみ、…）」の読みだけを使う。"""
import sys, re, html
out = open(sys.argv[1], 'w', encoding='utf8'); n = 0
LEAD = re.compile(r"'''(.{1,80}?)'''[^（(\n]{0,12}[（(](.{2,120})")
KANA = re.compile(r'[ぁ-ゖァ-ヺー・\s]{2,40}')
T = re.compile(r"\{\{\s*(?:読み仮名(?:_ruby不使用)?|読み仮名 ruby不使用)\s*\|\s*(.+?)\s*\|\s*(.+?)\s*[|}]")
def clean(s): return re.sub(r"'''?|<[^>]+>|\[\[(?:[^|\]]*\|)?([^\]]*)\]\]", r'\1', html.unescape(s)).strip()
title = ns = red = None; got = False; buf = 0
for b in sys.stdin.buffer:
    l = b.decode('utf8', 'ignore')
    if l.startswith('    <title>'): title = html.unescape(l[11:-9]); ns = red = pid = None; got = False; buf = 0
    elif l.startswith('    <id>') and not pid: pid = l[8:-6]
    elif l.startswith('    <ns>'): ns = l[8:-6]
    elif l.startswith('    <redirect title="'):
        red = html.unescape(re.match(r'    <redirect title="(.*)" />', l)[1])
        if ns == '0': out.write(f'R\t{title}\t{red}\n')
    elif ns == '0' and not red and not got and buf < 400 and title:
        buf += 1
        if "'''" not in l and '読み仮名' not in l: continue
        name = re.sub(r' \(.*\)$', '', title); s = html.unescape(l)
        m = T.search(s); r = None
        if m and clean(m[1]).replace(' ', '').replace('　', '') == name.replace(' ', ''): r = clean(m[2])
        else:
            m = LEAD.search(s)
            if m and clean(m[1]).replace(' ', '').replace('　', '') == name.replace(' ', ''): r = clean(m[2])
            elif not m: continue
        got = True; k = KANA.match(r or '')
        k = ''.join(chr(ord(c) - 96) if 'ァ' <= c <= 'ヶ' else c for c in re.sub(r'[・\s]', '', k[0])) if k and (k.end() == len(r) or r[k.end()] in '、，,）)｜|/／;；［[〈<\'"「') else ''
        out.write(f'P\t{title}\t{k}\t{pid}\n'); n += bool(k)
print('読み付き', n)
