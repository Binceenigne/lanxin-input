"""Derive real offline phrase continuations from the checksum-verified bundled Rime dictionary."""
from pathlib import Path
import hashlib,json
ROOT=Path(__file__).resolve().parents[1]
assets=ROOT/'app/src/main/assets';rime=assets/'rime'
pack=json.loads((rime/'PACK.json').read_text('utf-8'))
rows={}
# PACK also describes the binary grammar and the character-reading table. Neither
# is an association corpus, and the slim build intentionally has no grammar file.
sources={rel:expected for rel,expected in pack['files'].items()
         if rel.startswith('cn_dicts/') and rel.endswith('.dict.yaml')}
if not sources:raise ValueError('No dictionary sources in Rime PACK')
for rel,expected in sources.items():
    data=(rime/rel).read_bytes()
    assert hashlib.sha256(data).hexdigest()==expected, 'Dictionary checksum mismatch: '+rel
    for line in data.decode('utf-8').splitlines():
        parts=line.split('\t')
        if len(parts)<3 or not parts[2].isdigit():continue
        word=parts[0]
        if not 2<=len(word)<=12 or not all('\u3400'<=c<='\u9fff' for c in word):continue
        weight=int(parts[2])
        for size in range(1,min(4,len(word)-1)+1):
            prefix,tail=word[:size],word[size:]
            bucket=rows.setdefault(prefix,{})
            bucket[tail]=max(bucket.get(tail,0),weight)
            if len(bucket)>24:
                rows[prefix]=dict(sorted(bucket.items(),key=lambda x:(-x[1],len(x[0]),x[0]))[:12])
rows=dict(sorted(rows.items(),key=lambda pair:(len(pair[0])!=1,-max(pair[1].values()),len(pair[0]),pair[0]))[:60000])
output='\n'.join(prefix+'\t'+'\t'.join(t for t,w in sorted(values.items(),key=lambda x:(-x[1],len(x[0]),x[0]))[:12]) for prefix,values in sorted(rows.items()))+'\n'
data=output.encode('utf-8');(assets/'associations.tsv').write_bytes(data)
(assets/'association-pack.json').write_text(json.dumps({'source':'Rime Frost '+pack['revision'],'sourceFiles':sources,'sha256':hashlib.sha256(data).hexdigest(),'prefixes':len(rows)},indent=2)+'\n','utf-8')
print('Association prefixes:',len(rows),'bytes:',len(data))
