"""Fixed synthetic inputs for candidate-organization observation, not an accuracy benchmark."""
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]

def corpus():
    rows=[]
    def group(category,items,syllables=None):
        for item in items:
            raw,intent=(item.split(':',1)+[''])[:2] if ':' in item else (item,'')
            row=dict(id=f'{len(rows)+1:04d}',category=category,mode='ZH26',raw=raw,intent=intent,before='',after='')
            if syllables is not None:row['declaredSyllables']=syllables
            rows.append(row)
    group('single-complete','a ai an ang ao ba bai ban bao bei ben bi bian chang chi de e en ge hao ji le lv ma ni nv qi shi wo xian yue zhuang'.split(),1)
    group('single-initial','b c ch d j l n q s sh x zh'.split())
    group('common-two',[
        'nihao:你好','gongzuo:工作','shengqi:生气','pengyou:朋友','beijing:北京','shichang:市场','kaishi:开始','zaijian:再见',
        'anxin:安心','tongyi:同意','xinxi:信息','shuru:输入','xuexi:学习','fankui:反馈','kejian:可见','shishi:事实',
        'bushi:不是','zhidao:知道','keyi:可以','xihuan:喜欢','xiexie:谢谢','kuaile:快乐','shuiping:水平','wenti:问题'],2)
    group('common-three',[
        'woaini:我爱你','zenmele:怎么了','jinjianceng:金渐层','xiaoxizhuang:小西装','xieyiduan:写一段','shurufa:输入法',
        'gongzuori:工作日','xinxiliu:信息流','peizhiye:配置页','yonghuci:用户词','haopengyou:好朋友','meiguanxi:没关系',
        'duibuqi:对不起','zheyangzi:这样子','haochide:好吃的','xuexizhe:学习者'],3)
    group('long-phrase',[
        'qianhouduanliantiao:前后端联调','fenbushishiwu:分布式事务','shenjingwangluo:神经网络','shujukushiwugeli:数据库事务隔离',
        'yuyinshibie:语音识别','shouxieshurufa:手写输入法','chuangkouguanliqi:窗口管理器','jiekoujiance:接口检测',
        'zidonghuaceshi:自动化测试','yonghuzidingyi:用户自定义','renjijiaohu:人机交互','genghaodeshurutiyan:更好的输入体验'])
    group('rare-or-specialized',[
        'maodie:耄耋','taotie:饕餮','chichu:踟蹰','juyu:龃龉','tihu:醍醐','kuilong:夔龙','ciba:糍粑','liegou:鬣狗',
        "sian'suan:丝氨酸",'qiaoanchun:鞘氨醇','yingshanshi:硬山式','tangciyou:搪瓷釉','xianweisu:纤维素','gongzhenqiang:共振腔',
        'zhenghelun:整合论','dizhimao:地质锚'])
    group('proper-name',[
        'shenyang:沈阳','chongqing:重庆','changsha:长沙','danzhou:儋州','xuyi:盱眙','bengbu:蚌埠',
        'lueyang:略阳','yuchi:尉迟','ouyang:欧阳','simaguang:司马光','zhugeliang:诸葛亮','leyue:乐悦'])
    group('constructed-phrase',[
        'lanxuciqiao:岚序词桥','shutongmazhou:疏桐码舟','qingxiancizhan:青弦词栈','mohenglianqiao:墨衡链桥',
        'chenluyinjian:晨露音笺','yunqiaomoxu:云桥墨序','lanxincizhou:蓝心词舟','jiyunxieyi:霁云协议'])
    group('abbreviated-or-mixed',[
        'nh:你好','waini:我爱你','wan:我爱你','woni:我爱你','bj:北京','gz:工作','jjianceng:金渐层',
        'jjc:金渐层','xxz:小西装','xiaoxz:小西装','qhdlt:前后端联调','shuruf:输入法'])
    group('explicit-boundary',[
        "xi'an:西安","shi'chang:市场","wo'ai'ni:我爱你","w'o'a'i'n'i", "jin'jian'ceng:金渐层",
        "xiao'xi'zhuang:小西装","qin'ai'de:亲爱的","qinai'de:亲爱的","shui'ping:水平","chang'an:长安",
        "lan'xu'ci'qiao:岚序词桥","qing'xian'ci'zhan:青弦词栈"])
    group('typo-or-alternative',[
        'shebgqi:生气','shnegqi:生气','znemele:怎么了',"zne'me'le:怎么了",'pengyuo:朋友','gongzu:工作','niha:你好','chuangkkou:窗口',
        'shngqi:生气','shengqii:生气','ghuangkou:窗口','xiaoxizhaug:小西装','jinjiancneg:金渐层','qianhouduanliantiao:前后端联调',
        'xinx:信息','beijign:北京'])
    for raw,before,after in [
        ('shichang','去逛一下','买水果'),('shichang','会议的','需要控制'),('hedian','天冷了，','热水吧'),('hedian','反应堆涉及','技术'),
        ('jinjianceng','我家养了一只','猫'),('qianhouduanliantiao','今天软件工程要做','测试'),('lanxuciqiao','这个项目叫','，请记住'),('xiaoxizhuang','买一件','外套')]:
        rows.append(dict(id=f'{len(rows)+1:04d}',category='host-context',mode='ZH26',raw=raw,before=before,after=after,intent=''))
    assert len(rows)>=170 and len({r['id'] for r in rows})==len(rows)
    assert all(0<len(r['raw'])<=48 and all(c in "abcdefghijklmnopqrstuvwxyz'" for c in r['raw']) for r in rows)
    return dict(syntheticOnly=True,purpose='Observe actual candidate ordering; intent is a label, not a fabricated candidate or universal correct answer.',cases=rows)

if __name__=='__main__':
    output=ROOT/'app/src/androidTest/assets/candidate-organization/cases.json'
    output.parent.mkdir(parents=True,exist_ok=True)
    data=corpus();output.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps({'cases':len(data['cases']),'categories':len(set(r['category'] for r in data['cases']))}))
