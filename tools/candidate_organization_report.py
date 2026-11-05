"""Summarize only the fixed synthetic candidate audit; screenshots remain authoritative.

Usage: python tools/candidate_organization_report.py --evidence-dir D:/.../audit
No device/user-store access, network calls, ranking changes or runtime dependencies.
"""
import argparse
import csv
import json
import statistics
from pathlib import Path


def jsonlines(folder):
    rows = []
    for path in sorted(folder.glob('results-*.jsonl'), key=lambda p: int(p.stem.split('-')[-1])):
        text = path.read_text(encoding='utf-8')
        lines = text.splitlines()
        if not text.endswith('\n'):
            lines = lines[:-1]  # A power loss may leave an incomplete record; never invent it.
        rows.extend(json.loads(line) for line in lines)
    return rows


def han(text):
    return bool(text) and all('\u3400' <= c <= '\u9fff' or '\U00020000' <= c <= '\U000323af' for c in text)


def summarize(root):
    corpus = json.loads((Path(__file__).resolve().parents[1] / 'app/src/androidTest/assets/candidate-organization/cases.json').read_text(encoding='utf-8'))
    assert corpus['syntheticOnly']
    source = root / 'captures'
    ifly = {r['case']['id']: r for r in jsonlines(source / 'ifly-offline-matrix-v1')}
    repaired = {r['case']['id']: r for r in jsonlines(source / 'ifly-recovered-v1')}
    blue = {r['case']['id']: r for r in jsonlines(source / 'lanxin-clean-matrix-v1')}
    ocr = {}
    for profile in ['ifly-offline-matrix-v1', 'ifly-recovered-v1']:
        path = root / (profile + '-ocr-v2.jsonl')
        if path.exists():
            for line in path.read_text(encoding='utf-8').splitlines():
                r = json.loads(line)
                ocr[r['case']['id']] = r
    combined = []
    for case in corpus['cases']:
        ident = case['id']
        assert ident in ifly and ident in blue, ident
        vendor, local = ifly[ident], blue[ident]
        assert vendor['rawVerified'] and local['rawVerified'], ident
        screens = [vendor['strip']] + vendor['pages']
        recovered = any((source / 'ifly-offline-matrix-v1' / p['image']).stat().st_size < 1000 for p in screens)
        if recovered:
            vendor = repaired[ident]
            assert vendor['rawVerified']
        profile = 'ifly-recovered-v1' if recovered else 'ifly-offline-matrix-v1'
        for row, directory in [(vendor, profile), (local, 'lanxin-clean-matrix-v1')]:
            for shot in [row['strip']] + row['pages']:
                assert (source / directory / shot['image']).stat().st_size >= 1000
        frame = local['frame']['candidates']
        native = local['native']
        rawlen = len(case['raw'])
        prefix = next((i + 1 for i, c in enumerate(native) if 0 < c['consumedRaw'] < rawlen), None)
        literal_prefix = next((i + 1 for i, c in enumerate(native) if 0 < c['consumedRaw'] < rawlen and not c['edits']), None)
        single = next((i + 1 for i, c in enumerate(native) if len(c['text']) == 1 and han(c['text'])), None)
        literal_single_prefix = next((i + 1 for i, c in enumerate(native) if len(c['text']) == 1 and han(c['text']) and 0 < c['consumedRaw'] < rawlen and not c['edits']), None)
        emoji = next((i + 1 for i, c in enumerate(frame) if c['source'] == 'EMOJI'), None)
        combined.append(dict(case=case, iflyProfile=profile, recapturedAfterPrefixProbe=recovered,
            iflyOcr=ocr.get(ident), ifly=vendor, lanxin=local,
            measurements=dict(nativeWindow=len(native), firstNativePrefix=prefix, firstNativeLiteralPrefix=literal_prefix,
                firstNativeSingleHan=single, firstNativeLiteralSinglePrefix=literal_single_prefix,
                firstStripEmoji=emoji, top20NativeRepairs=sum(bool(c['edits']) for c in native[:20]),
                top20NativeWhole=sum(c['consumedRaw'] == rawlen for c in native[:20]),
                stripSources=[c['source'] for c in frame])))
    return combined


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--evidence-dir', type=Path, required=True)
    args = parser.parse_args()
    root = args.evidence_dir.resolve()
    rows = summarize(root)
    assert len(rows) == 180 and len({r['case']['id'] for r in rows}) == 180
    stats = []
    for category in dict.fromkeys(r['case']['category'] for r in rows):
        group = [r for r in rows if r['case']['category'] == category]
        observed = [r['measurements']['firstNativePrefix'] for r in group if r['measurements']['firstNativePrefix'] is not None]
        literal = [r['measurements']['firstNativeLiteralPrefix'] for r in group if r['measurements']['firstNativeLiteralPrefix'] is not None]
        single_literal = [r['measurements']['firstNativeLiteralSinglePrefix'] for r in group if r['measurements']['firstNativeLiteralSinglePrefix'] is not None]
        stats.append(dict(category=category, cases=len(group),
            nativePrefixObserved=len(observed), nativePrefixNotObserved=len(group)-len(observed),
            nativePrefixMedianIfObserved=statistics.median(observed) if observed else None,
            nativeLiteralPrefixObserved=len(literal),nativeLiteralPrefixNotObserved=len(group)-len(literal),
            nativeLiteralPrefixMedianIfObserved=statistics.median(literal) if literal else None,
            nativeLiteralSinglePrefixObserved=len(single_literal),nativeLiteralSinglePrefixNotObserved=len(group)-len(single_literal),
            nativeLiteralSinglePrefixMedianIfObserved=statistics.median(single_literal) if single_literal else None,
            stripEmojiCases=sum(r['measurements']['firstStripEmoji'] is not None for r in group)))
    (root / 'comparison.json').write_text(json.dumps(dict(syntheticOnly=True,
        warning='IFLY OCR is a fallible transcription, not ground truth, quality scores or an accuracy benchmark.',
        stats=stats, rows=rows), ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    with (root / 'comparison.csv').open('w', encoding='utf-8-sig', newline='') as out:
        writer = csv.writer(out)
        writer.writerow(['编号','分类','原始拼音','意向标签（非判分答案）','前文','后文','讯飞首屏OCR（需核图）','蓝心首屏真实元数据','蓝心原生前缀首次位置（窗口192）','蓝心原生无纠错前缀首次位置','蓝心原生无纠错单汉字前缀首次位置','蓝心原生单汉字首次位置','蓝心Emoji首次位置','讯飞图像是否补拍'])
        for r in rows:
            c, m = r['case'], r['measurements']
            transcription = r.get('iflyOcr')
            texts = [x['text'] for x in transcription['pages'][0]['cells']] if transcription else []
            writer.writerow([c['id'],c['category'],c['raw'],c['intent'],c['before'],c['after'],'；'.join(texts),
                '；'.join(x['text'] for x in r['lanxin']['frame']['candidates']),m['firstNativePrefix'],m['firstNativeLiteralPrefix'],m['firstNativeLiteralSinglePrefix'],m['firstNativeSingleHan'],m['firstStripEmoji'],r['recapturedAfterPrefixProbe']])
    gallery = []
    for r in rows:
        item = {k:r[k] for k in ['case','iflyProfile','recapturedAfterPrefixProbe','measurements']}
        for name in ['ifly','lanxin']:
            row = r[name]
            item[name] = dict(strip=dict(image=row['strip']['image']),pages=[dict(image=p['image']) for p in row['pages']])
        item['lanxin']['frame'] = dict(candidates=r['lanxin']['frame']['candidates'])
        item['iflyOcr'] = dict(pages=[dict(cells=[{k:c[k] for k in ['text','possibleEmoji']} for c in r['iflyOcr']['pages'][0]['cells']])]) if r['iflyOcr'] else None
        gallery.append(item)
    payload = json.dumps(gallery, ensure_ascii=False).replace('</', '<\\/')
    document = '''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>蓝心 × 讯飞 · 180组真实候选对照</title><style>
*{box-sizing:border-box}body{margin:0;background:#f1f3f6;color:#263445;font:15px system-ui,sans-serif}header{position:sticky;top:0;background:#fffef9f5;border-bottom:1px solid #ccd4de;padding:16px 24px;z-index:1}h1{font-size:21px;margin:0 0 8px}p{line-height:1.6}select,input,button{font:inherit;padding:8px;border:1px solid #b6c2d2;background:white;border-radius:4px}main{max-width:1320px;margin:auto;padding:20px}.pair{background:white;border:1px solid #d5dce4;margin:0 0 24px;padding:16px}.pair h2{font-size:18px;margin:0 0 8px}.columns{display:grid;grid-template-columns:1fr 1fr;gap:18px}figure{margin:0}img{max-width:100%;height:auto;display:block;border:1px solid #d9dfe6}figcaption{font-weight:600;margin:8px 0}.meta{font-size:13px;color:#536276;line-height:1.7;overflow-wrap:anywhere}details{margin-top:10px}summary{cursor:pointer}code{background:#edf2f7;padding:2px 4px}small{color:#65768b}.notice{color:#8a481d}@media(max-width:700px){.columns{grid-template-columns:1fr}header{padding:12px}main{padding:10px}}
</style><header><h1>180组真实候选对照 · 离线／中文26键</h1><small>选择分类、输入编号或拼音，再切换原始截图。讯飞文字为OCR辅助转录，罕见字与Emoji务必核对图片；这不是准确率评分。</small><p style="margin:10px 0 0"><select id="category"><option value="">全部分类</option></select> <input id="query" placeholder="编号／拼音／词语"> <select id="shot"><option value="strip">首屏</option><option value="page0" selected>展开第1屏</option><option value="page1">展开第2屏</option></select> <span id="count"></span></p></header><main id="content"></main>
<script>const rows=PAYLOAD;const $=id=>document.getElementById(id);const esc=s=>String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
for(const c of [...new Set(rows.map(r=>r.case.category))]){const o=document.createElement('option');o.value=c;o.textContent=c;$('category').append(o)}
function image(r,engine){const v=engine==='ifly'?r.ifly:r.lanxin;const kind=$('shot').value;const s=kind==='strip'?v.strip:v.pages[kind==='page0'?0:1];return 'captures/'+(engine==='ifly'?r.iflyProfile:'lanxin-clean-matrix-v1')+'/'+s.image}
function render(){const q=$('query').value.trim().toLowerCase();const filtered=rows.filter(r=>(!$('category').value||r.case.category===$('category').value)&&(!q||[r.case.id,r.case.raw,r.case.intent].some(s=>s.toLowerCase().includes(q))));$('count').textContent=filtered.length+'组';$('content').innerHTML=filtered.map(r=>{const c=r.case,m=r.measurements,ocr=r.iflyOcr;const trans=ocr?ocr.pages[0].cells.map(x=>x.possibleEmoji?'[彩色图形]':x.text).join(' / '):'未转录';const local=r.lanxin.frame.candidates.map(x=>x.text+' ['+x.source+'; 消费'+x.consumedRaw+']').join(' / ');return `<section class="pair"><h2>${esc(c.id)} · <code>${esc(c.raw)}</code> · ${esc(c.category)}</h2><div class="meta">意向标签：${esc(c.intent||'—')}　前文：${esc(c.before||'—')}　后文：${esc(c.after||'—')}</div>${r.recapturedAfterPrefixProbe?'<p class="notice">中断后图像补拍；这4组在前缀点选实验之后重录，保留初次原文回读记录，不当作未学习排序证据。</p>':''}<div class="columns"><figure><figcaption>讯飞 16.0.1</figcaption><img loading="lazy" src="${image(r,'ifly')}" alt="讯飞 ${esc(c.raw)} 实际截图"><details><summary>首屏OCR辅助转录</summary><p class="meta">${esc(trans)}</p></details></figure><figure><figcaption>蓝心 Beta9 · 干净个人词库</figcaption><img loading="lazy" src="${image(r,'lanxin')}" alt="蓝心 ${esc(c.raw)} 实际截图"><details><summary>真实候选来源和消费范围</summary><p class="meta">${esc(local)}</p><p class="meta">原生窗口${m.nativeWindow}项；首次前缀：${m.firstNativePrefix??'未在窗口内观察到'}；首次单汉字：${m.firstNativeSingleHan??'未观察到'}；首个Emoji：${m.firstStripEmoji??'无'}。</p></details></figure></div></section>`}).join('')}
for(const id of ['category','query','shot'])$(id).addEventListener(id==='query'?'input':'change',render);render();</script></html>'''.replace('PAYLOAD', payload)
    (root / 'comparison.html').write_text(document, encoding='utf-8')
    print(json.dumps(dict(cases=len(rows),categories=len(stats),recaptured=sum(r['recapturedAfterPrefixProbe'] for r in rows),stats=stats),ensure_ascii=False,indent=2))


if __name__ == '__main__':
    main()
