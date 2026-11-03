"""Independent fixed-anchor regression set. Never used by production correction."""
import json
import random
from pathlib import Path

ANCHORS = [
    ("wo'men", '我们'), ("ming'tian", '明天'), ("chi'fan", '吃饭'),
    ("ce'shi", '测试'), ("ji'suan'ji", '计算机'), ("ruan'jian", '软件'),
    ("gong'cheng", '工程'), ("xia'wu", '下午'), ("zhou'san", '周三'),
    ("zhen'de'ma", '真的吗'), ("hao'peng'you", '好朋友'), ("shi'jian", '时间'),
    ("kai'shi", '开始'), ("jie'shu", '结束'), ("jing'chang", '经常'),
    ("shou'ji", '手机'), ("shu'ru", '输入'), ("jian'pan", '键盘'),
    ("gao'xing", '高兴'), ("xue'xi", '学习'),
]


def build():
    positions = {c: (x+offset, y) for y, (row, offset) in enumerate([
        ('qwertyuiop', 0), ('asdfghjkl', .5), ('zxcvbnm', 1.5)]) for x, c in enumerate(row)}
    cases, changes = [], []
    def add(family, raw, clean, target, **extra):
        cases.append(dict(id=f'H{len(cases)+1:04d}', family=family, raw=raw,
                          clean=clean, target=target, mode='ZH26', **extra))
    for spelling, target in ANCHORS:
        raw = spelling.replace("'", '')
        joints, position = [], 0
        for part in spelling.split("'")[:-1]:
            position += len(part); joints.append(position)
        add('clean', raw, raw, target)
        for i, key in enumerate(raw):
            x, y = positions[key]
            for wrong, (xx, yy) in positions.items():
                if wrong != key and abs(xx-x) <= 1.01 and abs(yy-y) <= 1:
                    changes.append(('neighbor_horizontal' if yy == y else 'neighbor_diagonal',
                                    raw[:i]+wrong+raw[i+1:], raw, target, dict(editAt=i)))
            changes.append(('delete', raw[:i]+raw[i+1:], raw, target, dict(editAt=i)))
            changes.append(('duplicate', raw[:i]+key+raw[i:], raw, target, dict(editAt=i)))
            changes.append(('insert_extra', raw[:i]+('k' if key != 'k' else 's')+raw[i:], raw, target, dict(editAt=i)))
            if i+1 < len(raw) and key != raw[i+1]:
                changes.append(('transpose', raw[:i]+raw[i+1]+key+raw[i+2:], raw, target,
                                dict(editAt=i, crossBoundary=i+1 in joints)))
    random.Random(20261104).shuffle(changes)
    seen = set()
    for family, raw, clean, target, extra in changes:
        if (family, raw, clean) in seen: continue
        seen.add((family, raw, clean)); add(family, raw, clean, target, **extra)
    return cases


if __name__ == '__main__':
    target = Path(__file__).resolve().parents[1]/'app/src/androidTest/assets/correction-audit/heldout.json'
    cases = build()
    target.write_text(json.dumps(dict(syntheticOnly=True, seed=20261104, cases=cases), ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    print(len(cases))
