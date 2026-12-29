import json, os, shutil, subprocess, tempfile
B = os.environ.get('KBD_BUILD', '/home/user/build')
class Proc:
    def __init__(s, cmd): s.p = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, encoding='utf8')
    def __call__(s, *a):
        s.p.stdin.write('\t'.join(a) + '\n'); s.p.stdin.flush()
        return json.loads(s.p.stdout.readline())
    def close(s): s.p.stdin.close(); s.p.wait()
class Mozc(Proc):
    def __init__(s, binary=None, data=None):
        binary = binary or os.environ.get('KBD_BIN', 'mozc_kbd'); data = data or os.environ.get('KBD_DATA', 'mozc.data')
        s.dir = tempfile.mkdtemp()
        super().__init__([f'{B}/{binary}', f'--data={B}/{data}', f'--profile={s.dir}'])
    def close(s): super().close(); shutil.rmtree(s.dir, ignore_errors=True)
class Old(Proc):
    def __init__(s):
        cp = ':'.join([f'{B}/old/old.jar', '/opt/tools/kotlinx-coroutines-core-jvm-1.10.2.jar', '/opt/tools/kotlinx-coroutines-test-jvm-1.10.2.jar'])
        super().__init__(['java', '-Xmx2g', '-cp', cp, 'RunnerKt', f'{B}/old/assets'])
