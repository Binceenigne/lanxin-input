"""Deterministic synthetic keyboard audit corpus; contains no observed user input."""
from __future__ import annotations
import json, random
from pathlib import Path

WORDS = [
    ('shengqi', '生气'), ('zenmele', '怎么了'), ('nihao', '你好'),
    ('pengyou', '朋友'), ('beijing', '北京'), ('zaijian', '再见'),
    ('gongzuo', '工作'), ('zhongguo', '中国'), ('shangban', '上班'),
    ('xihuan', '喜欢'), ('shijie', '世界'), ('fangbian', '方便'),
    ('zhuangtai', '状态'), ('chuangkou', '窗口'),
]

def build():
    positions = {c: (x+offset, y) for y, (row, offset) in enumerate([
        ('qwertyuiop', 0), ('asdfghjkl', .5), ('zxcvbnm', 1.5)]) for x, c in enumerate(row)}
    cases = []
    def add(family, raw, clean, target, **extra):
        cases.append(dict(id=f'{len(cases)+1:04d}', family=family, raw=raw,
                          clean=clean, target=target, mode='ZH26', **extra))
    for clean, target in WORDS:
        add('clean', clean, clean, target)
    mutations = []
    for clean, target in WORDS:
        for i, letter in enumerate(clean):
            x, y = positions[letter]
            for wrong, (xx, yy) in positions.items():
                if wrong == letter or abs(yy-y)>1 or abs(xx-x)>1.01: continue
                family = 'neighbor_horizontal' if yy==y else 'neighbor_diagonal'
                mutations.append((family, clean[:i]+wrong+clean[i+1:], clean, target, i))
            mutations.append(('delete', clean[:i]+clean[i+1:], clean, target, i))
            mutations.append(('duplicate', clean[:i]+letter+clean[i:], clean, target, i))
            insert='k' if letter!='k' else 's'
            mutations.append(('insert_extra', clean[:i]+insert+clean[i:], clean, target, i))
            if i+1<len(clean) and letter!=clean[i+1]:
                mutations.append(('transpose', clean[:i]+clean[i+1]+letter+clean[i+2:], clean, target, i))
    # Fixed shuffle and controls avoid grouping all observations for one word together.
    random.Random(20261103).shuffle(mutations)
    seen=set()
    for family, raw, clean, target, i in mutations:
        key=(family,raw,clean)
        if key in seen: continue
        seen.add(key);add(family,raw,clean,target,editAt=i)
    curated = [
        ('explicit_boundary','shebg\'qi','shengqi','生气'),
        ('explicit_boundary','zne\'me\'le','zenmele','怎么了'),
        ('explicit_boundary','sheng\'qi','shengqi','生气'),
        ('explicit_boundary','xi\'an','xian','西安'),
        ('explicit_boundary','tian\'an\'men','tiananmen','天安门'),
        ('wrong_boundary','shengq\'i','shengqi','生气'),
        ('repeated_boundary','xi\'\'an','xian','西安'),
        ('multi_error','shnebgqi','shengqi','生气'),
        ('multi_error','shebgqo','shengqi','生气'),
        ('multi_error','zneemele','zenmele','怎么了'),
        ('multi_error','bejiimg','beijing','北京'),
        ('multi_error','mihaoo','nihao','你好'),
        ('abbreviation','nh','nihao','你好'),
        ('abbreviation','zml','zenmele','怎么了'),
        ('abbreviation','waini','woaini','我爱你'),
        ('abbreviation','woyqcf','womenyiquchifan','我们一起吃饭'),
        ('valid_control','shenqi','shenqi','神奇'),
        ('valid_control','shengqi','shengqi','生气'),
        ('valid_control','shia','shia','是啊'),
        ('valid_control','nian','nian','年'),
        ('valid_control','bing','bing','并'),
        ('v_alias','nvhai','nvhai','女孩'),
        ('v_alias','lvse','lvse','绿色'),
        ('v_alias','jvzi','juzi','句子'),
        ('v_literal','v','v','v'),
        ('v_literal','va','va','va'),
        ('v_literal','ve','ve','ve'),
        ('initial','n','n',''),('initial','b','b',''),
        ('fuzzy_initial','lihao','nihao','你好'),
        ('fuzzy_initial','zongguo','zhongguo','中国'),
        ('fuzzy_initial','cifan','chifan','吃饭'),
        ('fuzzy_final','beijin','beijing','北京'),
        ('fuzzy_final','shenqi','shengqi','生气'),
        ('fuzzy_final','tangan','tanggang',''),
        ('rare_word','jinjianceng','jinjianceng','金渐层'),
        ('rare_word','jijnianceng','jinjianceng','金渐层'),
        ('homophone','hedianreshui','hedianreshui','喝点热水'),
        ('homophone','hedianjishu','hedianjishu','核电技术'),
        ('domain','qianhouduanliantiao','qianhouduanliantiao','前后端联调'),
        ('mixed_english','hello','hello','hello'),
        ('mixed_english','bug','bug','bug'),
        ('mixed_english','java','java','java'),
        ('mixed_english','vscode','vscode','vscode'),
        ('mixed_english','deepseek','deepseek','deepseek'),
        ('mixed_english','api','api','api'),
    ]
    for row in curated: add(*row)
    for prefix, suffix, raw, clean, target in [
        ('天气冷了，记得','', 'hedianreshui','hedianreshui','喝点热水'),
        ('反应堆涉及','', 'hedianjishu','hedianjishu','核电技术'),
        ('这只猫是','', 'jinjianceng','jinjianceng','金渐层'),
        ('软件工程会议之后需要做','', 'qianhouduanliantiao','qianhouduanliantiao','前后端联调'),
        ('我有点','', 'shebgqi','shengqi','生气'),
        ('你','，要不要帮忙？', 'znemele','zenmele','怎么了'),
    ]: add('context',raw,clean,target,before=prefix,after=suffix)
    for count in [4,8,16,32]:
        add('long_invalid','sj'*count+'k'+'sj'*count,'','',observeOnly=True)
    add('long_sentence','jintiantianqihenhaowomenyiquchifanhaobuh a'.replace(' ',''),'','',observeOnly=True)
    add('long_sentence','jintian tianqihenhaowomen yiquchifan'.replace(' ',''),'','',observeOnly=True)
    boundaries={'shengqi':[5],'zenmele':[3,5],'nihao':[2],'pengyou':[4],'beijing':[3],'zaijian':[3],'gongzuo':[4],'zhongguo':[5],'shangban':[5],'xihuan':[2],'shijie':[3],'fangbian':[4],'zhuangtai':[6],'chuangkou':[6]}
    for case in cases:
        if case['family']=='transpose':case['crossBoundary']=case['editAt']+1 in boundaries[case['clean']]
    for raw,target in [('a','啊'),('e','饿'),('ai','爱'),('en','嗯'),('ou','哦'),('an','安'),('shengpi','生僻')]:add('valid_short_or_distant_control',raw,raw,target)
    return cases

if __name__ == '__main__':
    root=Path(__file__).resolve().parents[1]
    cases=build()
    dest=root/'app/src/androidTest/assets/correction-audit/cases.json'
    dest.parent.mkdir(parents=True,exist_ok=True)
    dest.write_text(json.dumps({'syntheticOnly':True,'seed':20261103,'cases':cases},ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    counts={k:sum(c['family']==k for c in cases) for k in sorted({c['family'] for c in cases})}
    print(json.dumps({'cases':len(cases),'families':counts}))
