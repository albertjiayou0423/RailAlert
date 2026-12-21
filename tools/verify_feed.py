import json,math,gzip,collections,struct
from pathlib import Path
root=Path('app/src/main/assets/rail')
index=json.loads((root/'index.json').read_text('utf8'))
counts=collections.Counter()
seen=set()
ids=set()
expected_tracks=set()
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
            if method in ('shape','previous'):
                expected_tracks.add((code,identifier+'@'+str(arrive)))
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

# Read the same byte ranges and big-endian records as Android TrackIndex.
tracks=json.loads((root/'tracks.json').read_text('utf8'))
with (root/'tracks.bin').open('rb') as stream:
    for code,(offset,size,lat,lon) in tracks.items():
        assert code in seen and stream.tell()==offset and size>0
        assert -90<=lat<=90 and -180<=lon<=180
        block=gzip.decompress(stream.read(size))
        pos=0
        while pos<len(block):
            length,n=struct.unpack_from('>ii',block,pos)
            pos+=8
            assert length>0 and n>=2
            for key in block[pos:pos+length].decode().split(','):
                expected_tracks.remove((code,key))
            pos+=length
            assert pos+n*8<=len(block)
            for y,x in struct.iter_unpack('>ii',memoryview(block)[pos:pos+n*8]):
                assert -9000000<=y<=9000000 and -18000000<=x<=18000000
            pos+=n*8
        assert pos==len(block)
    assert not stream.read(1)
assert not expected_tracks
print(len(tracks),'track blocks verified')
