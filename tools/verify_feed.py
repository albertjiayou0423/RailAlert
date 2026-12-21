import json,math,gzip,collections
from pathlib import Path
root=Path('app/src/main/assets/rail')
index=json.loads((root/'index.json').read_text('utf8'))
counts=collections.Counter()
seen=set()
ids=set()
with gzip.open(root/'segments.bin','rt',encoding='utf8') as source:
    for line in source:
        code,rows=line.split('\t')
        assert code not in seen and code in index['stations']
        seen.add(code)
        for identifier,train,service,origin,depart,arrive,distance,method in json.loads(rows):
            assert (code,identifier,arrive) not in ids
            ids.add((code,identifier,arrive))
            assert train and origin and service in index['dates'] and 0<=depart<arrive
            counts[method]+=1
            assert method in ('shape','previous','peers','schedule')
            if method=='previous':
                assert index['feed']['geometry_version'] < index['feed']['feed_version']
            if distance is None:
                assert method=='schedule'
                continue
            assert 0<distance*3.6/(arrive-depart)<=380
            assert method!='schedule'
            emu=train[0] in 'GCDS'
            f=math.pi/2*(1/(.82 if emu else .49)+1/(.92 if emu else .65))
            t=arrive-depart
            discriminant=t*t-2*f*distance
            if discriminant>=0 and 2*distance/(t+math.sqrt(discriminant))<=(360 if emu else 180)/3.6:
                counts['valid_curve']+=1
            else:
                counts['duration_conflict']+=1
assert len(index['stations'])==len(seen)
print(len(seen),len(ids),counts)
