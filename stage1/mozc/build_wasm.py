"""bazel が使ったコンパイル命令を em++ 用に置き換えて並列にコンパイルする"""
import json, os, re, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
root = subprocess.check_output(['/home/user/google/bz', 'info', 'execution_root'], stderr=subprocess.DEVNULL, text=True).strip()
src = '/home/user/google/mozc/src'; out = '/home/user/build/wasm'; os.makedirs(out + '/o', exist_ok=True)
d = json.load(open('/home/user/build/aq.json')); seen = {}
# 目的のライブラリから依存関係をたどって、辞書生成用の道具などを除く
for a in d['actions']:
    v = a.get('arguments') or []
    s = [x for x in v if re.search(r'\.(cc|c|cpp|S)$', x) and not x.startswith('-')]
    if len(s) != 1: continue
    s = s[0]
    if re.search(r'(_main|_test|_benchmark)\.cc$|/compiler/|/upb|gtest|gmock|/testing/|python|/java/|benchmark', s) or s in seen: continue
    f = []; i = 0
    while i < len(v):
        x = v[i]
        if x in ('-iquote', '-isystem', '-I'): f += [x, v[i + 1]]; i += 2; continue
        if x.startswith(('-D', '-I', '-iquote', '-isystem', '-std')) and 'redacted' not in x and 'FORTIFY' not in x: f.append(x)
        i += 1
    seen[s] = f
if '--list' in sys.argv: print(len(seen)); print('\n'.join(sorted(seen))); sys.exit()
def one(kv):
    s, f = kv; o = out + '/o/' + re.sub(r'[^\w.]', '_', s) + '.o'
    if os.path.exists(o) and '--force' not in sys.argv: return o, 0, ''
    cxx = s.endswith(('.cc', '.cpp'))
    if not cxx: f = [x for x in f if not x.startswith('-std')]
    r = subprocess.run(['em++' if cxx else 'emcc', '-c', s, '-o', o, '-O2', '-funsigned-char', '-w', '-DABSL_MIN_LOG_LEVEL=100', '-I/home/user/build/wasm/over', '-iquote/home/user/build/wasm/over'] + f, cwd=root, capture_output=True, text=True)
    return o, r.returncode, s + '\n' + r.stderr[:600]
with ThreadPoolExecutor(4) as ex: rs = list(ex.map(one, seen.items()))
bad = [m for _, c, m in rs if c]; print('ok', len(rs) - len(bad), 'ng', len(bad)); print('\n'.join(bad[:int(os.environ.get('N', 6))]))
open(out + '/objs.rsp', 'w').write('\n'.join(o for o, c, _ in rs if not c))
