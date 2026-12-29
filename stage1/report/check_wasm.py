"""画面用(WASM)とLinux版の候補を照合する。改良後の版で、最終評価用の語を1字ずつ打つ"""
import json, subprocess, sys
sys.path.insert(0, '/home/user/keyboard/stage1/eval')
from engines import Mozc
from eval_ja_pred import targets
from eval_ja import load, SETS
L = []
for t in targets()[:400]: L += [('new',), ('steps', t['read']), ('cancel',)]
for t in targets()[:300]: L += [('clear',), ('type', t['read']), ('pick', t['gold'])]
for t in load(*SETS['final']): L += [('new',), ('type', t['read']), ('space',), ('cancel',)]
js = "const fs=require('fs');const M=require('/home/user/build/wasm/mozc_v3.js');(async()=>{const m=await M();m.FS.writeFile('/mozc.data',fs.readFileSync('/home/user/build/mozc_v3.data'));m.FS.mkdir('/profile');m.ccall('kbd_init',null,[],[]);for(const l of fs.readFileSync(0,'utf8').split('\\n'))if(l)console.log(m.ccall('kbd_eval','string',['string'],[l]))})()"
w = [json.loads(x) for x in subprocess.run(['node', '-e', js], input='\n'.join('\t'.join(x) for x in L), capture_output=True, text=True).stdout.splitlines()]
e = Mozc('mozc_kbd_v3', 'mozc_v3.data'); a = [e(*x) for x in L]; assert len(a) == len(w), (len(a), len(w))
F = lambda r: [(s['cands'][:3], s['preedit']) for s in (r if isinstance(r, list) else [r]) if 'cands' in s]
A = [x for r in a for x in F(r)]; W = [x for r in w for x in F(r)]
o = dict(n=len(A), diff3=sum(x != y for x, y in zip(A, W))); print(o); json.dump(o, open('/home/user/keyboard/stage1/results/v2/wasm.json', 'w'))
