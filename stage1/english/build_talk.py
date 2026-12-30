"""英語版 Wikipedia の質問コーナー（Wikipedia:Reference desk の過去ログ、CC BY-SA）から、人が書いた文だけを取り出す。
build_talk.py <wikitext（\\x01題名、改行、本文 の繰り返し）> <学習用> <評価用>   評価用は、ページの20分の1（学習に入れない）"""
import sys, re, html, zlib
src, train, test = sys.argv[1:]
T = open(train, 'w'); E = open(test, 'w'); seen = set(); n = [0, 0]
SIG = re.compile(r"(?:<[^>]*>|''+|[-–—~\s])*\[\[(?::?[a-z\-]+:)?(?:User|User talk|Special)[ _:].*$", re.I)
for page in open(src, encoding='utf8').read().split('\x01')[1:]:
    title, _, body = page.partition('\n'); k = zlib.crc32(title.encode()) % 20 == 0
    body = html.unescape(html.unescape(body)); body = re.sub(r'<!--.*?-->|<ref.*?(?:</ref>|/>)|\{\|.*?\|\}|<(math|pre|source|syntaxhighlight|code|blockquote|poem)\b.*?</\1>', ' ', body, flags=re.S)
    for _ in range(3): body = re.sub(r'\{\{[^{}]*\}\}', ' ', body)
    for l in body.split('\n'):
        if not l.strip() or l.lstrip(' :*#')[:1] in '=|!{}<' : continue
        l = SIG.sub('', l.lstrip(' :*#;')); l = re.sub(r'\d\d:\d\d, \d+ \w+ \d{4} \(UTC\).*', '', l)
        l = re.sub(r'\[\[(?:[^\]|]*\|)?([^\]]*)\]\]', r'\1', l); l = re.sub(r'\[https?://\S+ ?([^\]]*)\]', r'\1', l); l = re.sub(r'https?://\S+', '#', l)
        l = re.sub(r'<[^>]*>', ' ', l).replace("'''", '').replace("''", '').replace('’', "'").replace('‘', "'").replace('“', '"').replace('”', '"')
        l = re.sub(r'\s+', ' ', l).strip()
        if len(l) < 12 or len(l) > 3000 or sum(c.isalpha() and c.isascii() for c in l) < .7 * len(l): continue
        h = hash(l)
        if h in seen: continue
        seen.add(h); (E if k else T).write('R\t' + l + '\n'); n[k] += 1
print('学習用', n[0], '評価用', n[1])
