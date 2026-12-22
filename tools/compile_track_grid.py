"""Build spatial lookup for sampled track blocks. Cell size is 0.25 degrees."""
import gzip,json,struct,sys,math
from pathlib import Path
root=Path(sys.argv[1])
catalog=json.loads((root/'tracks.json').read_text('utf8'))
grid={}
with (root/'tracks.bin').open('rb') as f:
    for code,(offset,size,*_) in catalog.items():
        f.seek(offset)
        block=gzip.decompress(f.read(size))
        p=0
        cells=set()
        while p<len(block):
            length,n=struct.unpack_from('>ii',block,p)
            p+=8+length
            points=list(struct.iter_unpack('>ii',block[p:p+n*8]))
            p+=n*8
            for (y,x),(yy,xx) in zip(points,points[1:]):
                # Expand by 150 m to cover the matching tolerance near cell edges.
                latpad=150/111195
                lonpad=latpad/max(.1,math.cos(math.radians(y/1e5)))
                for a in range(math.floor((min(y,yy)/1e5-latpad)*4),math.floor((max(y,yy)/1e5+latpad)*4)+1):
                    for b in range(math.floor((min(x,xx)/1e5-lonpad)*4),math.floor((max(x,xx)/1e5+lonpad)*4)+1):
                        cells.add(f'{a},{b}')
        for cell in cells:
            grid.setdefault(cell,[]).append(code)
(root/'track_grid.json').write_text(json.dumps(grid,separators=(',',':')),encoding='utf8')
print(len(grid),'cells')
