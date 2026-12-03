#!/usr/bin/env python3
"""Exercise the compare endpoint with exactly ten samples per implementation."""
import csv,json,os,pathlib,urllib.request,datetime
base=os.environ.get('API_BASE','http://localhost:7071').rstrip('/')
req=urllib.request.Request(base+'/api/compare-metrics',data=json.dumps({'pricing':{'productId':'p2','quantity':2,'discountPercent':10},'iterations':10}).encode(),headers={'Content-Type':'application/json'})
with urllib.request.urlopen(req,timeout=240) as res:data=json.load(res)
root=pathlib.Path(__file__).resolve().parents[1]
out=root/'docs/results/comparison.csv';out.parent.mkdir(parents=True,exist_ok=True)
with out.open('w',newline='',encoding='utf-8') as f:
    writer=csv.writer(f);writer.writerow(['timestamp','adapter','sample_index','milliseconds','equal_results']);
    for metric in data['metrics']:
        for i,value in enumerate(metric['sampleMs'],1):writer.writerow([data['timestamp'],metric['adapter'],i,value,data['equalResults']])
assert data['equalResults'],'Pricing implementations returned different results'
print('Comparison recorded:',out)
print(json.dumps(data,indent=2))
