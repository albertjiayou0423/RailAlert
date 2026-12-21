"""Derive unambiguous station mileage references from the GTFS release lines.json."""
import json
import re
import sys
from pathlib import Path
from collections import Counter, defaultdict

lines = json.loads(Path(sys.argv[1]).read_text('utf8'))
index = defaultdict(dict)
for line, rows in lines.items():
    counts = Counter(row[1] for row in rows)
    for row in rows:
        if counts[row[1]] == 1 and re.fullmatch(r'[0-9]+km', row[7]):
            index[row[1]][line] = int(row[7][:-2])
Path('app/src/main/assets/rail/lines.json').write_text(
    json.dumps(index,ensure_ascii=False,separators=(',',':')),encoding='utf8')
