import json,statistics,pathlib
r=pathlib.Path(__file__).parent
out=[]
for file in sorted(r.glob('performance-beta*.txt')):
 for line in file.read_text(encoding='utf8').splitlines():
  if 'BURST_INPUT_PERF_JSON ' not in line: continue
  data=json.loads(line.split('BURST_INPUT_PERF_JSON ',1)[1])
  for kind in ('initials','natural'):
   rows=[x for x in data['runs'] if x['fixture']==kind]
   out.append({'file':file.name,'fixture':kind,'rounds':len(rows),'cadence_ms':data['cadence_ms'],'learned_words':data['learned_words'],'spelling_choices':data.get('spelling_choices',0),**{key:round(statistics.median(x[key]['p95'] for x in rows),3) for key in ('widget_ack_ms','widget_from_request_ms','native_ack_ms')},'native_cpu_total_ms':round(statistics.median(x['native_cpu_total_ms'] for x in rows),3),'max_request_ms':round(max(x['widget_from_request_ms']['max'] for x in rows),3)})
(r/'performance-summary.json').write_text(json.dumps(out,indent=2),encoding='utf8')
print(json.dumps(out,indent=2))
