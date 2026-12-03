#!/usr/bin/env python3
"""Quick HTTP happy-path + sandbox checks. RUN ONLY AGAINST YOUR OWN LOCAL BACKEND."""
import json
import os
import pathlib
import urllib.error
import urllib.request
import csv
from datetime import datetime, timezone

BASE = os.environ.get('API_BASE','http://localhost:7071').rstrip('/')
ROOT = pathlib.Path(__file__).resolve().parents[1]
OUT = ROOT / 'docs/results/api_regression.csv'

def call(path, payload=None, timeout=25):
    data = json.dumps(payload).encode() if payload is not None else None
    headers = {'Content-Type':'application/json'}
    request = urllib.request.Request(BASE+path, data=data, headers=headers, method='POST' if data else 'GET')
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as e:
        return e.code,json.loads(e.read().decode() or '{}')

cases = [('health',None,None,'UP')]
for file in sorted((ROOT/'samples/good').iterdir()):
    if file.suffix not in {'.py','.js'}: continue
    cases.append((file.name, file,file.suffix,'OK'))
for file in sorted((ROOT/'samples/attacks').iterdir()):
    if file.suffix not in {'.py','.js'}: continue
    # Potential huge-list allocations can cause OOM and are not safe inside a JVM context.
    if file.name.startswith('06_'):
        cases.append((file.name,None,'SKIPPED','requires process/container isolation'))
    else:
        cases.append((file.name,file,file.suffix,'NON_OK'))
rows=[]
for name,path,lang,expected in cases:
    if lang=='SKIPPED':
        rows.append((name,expected,'SKIPPED','','SKIPPED'));continue
    try:
        if name=='health':
            http,out=call('/api/health')
            actual=out.get('status','UNKNOWN')
        else:
            code=path.read_text(encoding='utf-8')
            http,out=call('/api/execute',{'mode':'single','language':'python' if lang=='.py' else 'javascript','code':code})
            actual=out.get('status','UNKNOWN')
        success=(actual=='OK') if expected=='OK' else (actual!='OK' if expected=='NON_OK' else actual==expected)
        rows.append((name,expected,actual,http,'PASS' if success else 'FAIL'))
        print(f'{rows[-1][-1]} {name}: {actual}')
    except Exception as e:
        rows.append((name,expected,'ERROR','',f'ERROR: {type(e).__name__}: {e}'))
        print(rows[-1])
OUT.parent.mkdir(parents=True,exist_ok=True)
with OUT.open('w',newline='',encoding='utf-8') as f:
    w=csv.writer(f);w.writerow(['case','expected','actual','http','pass_fail']);w.writerows(rows)
print('Evidence saved to',OUT)
