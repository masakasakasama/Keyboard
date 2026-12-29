"""濁点・小さい字を打ち忘れた語（例: かつこう→学校）が3位以内に出る割合"""
import json
from multiprocessing import Pool
from engines import Mozc, Old
from eval_ja import R
from eval_ja_pred import targets
import judge
T = str.maketrans('がぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽぁぃぅぇぉっゃゅょ', 'かきくけこさしすせそたちつてとはひふへほはひふへほあいうえおつやゆよ')
def run(m):
    e = Old() if m == 'old' else Mozc(); n = h = 0
    for it in targets():
        r = it['read'].translate(T)
        if r == it['read']: continue
        if m != 'old': e('new')
        c = e('type', r)['cands'][:3]; e('cancel'); n += 1; h += any(judge.strict(x, it['gold']) for x in c)
    e.close(); return {'n': n, 'top3': round(100 * h / n, 1)}
if __name__ == '__main__':
    with Pool(2) as p: r = dict(zip(('old', 'mozc'), p.map(run, ('old', 'mozc'))))
    print(r); json.dump(r, open(R + 'ja_dakuten.json', 'w'))
