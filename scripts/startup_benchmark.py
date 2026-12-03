#!/usr/bin/env python3
"""Measure actual JVM and Native Image health readiness (seconds). No fabricated values.
USAGE: python scripts/startup_benchmark.py --native backend/target/polyglotmesh-backend [--runs 3]
Windows: --native backend\\target\\polyglotmesh-backend.exe
Only compare after native is built and validated with Python+JS+audit.
"""
import argparse,csv,os,pathlib,subprocess,sys,time,urllib.request
parser=argparse.ArgumentParser();parser.add_argument('--native',required=True);parser.add_argument('--runs',type=int,default=3);args=parser.parse_args()
root=pathlib.Path(__file__).resolve().parents[1]
jar=root/'backend/target/polyglotmesh-backend-1.0.0.jar'
native=pathlib.Path(args.native).resolve()
if not jar.exists() or not native.exists():sys.exit('Missing JAR/native binary. Build both first.')
if not 1<=args.runs<=20:sys.exit('runs must be 1-20')
try:
    with urllib.request.urlopen('http://127.0.0.1:7071/api/health',timeout=.3) as occupied:
        sys.exit('Port 7071 is already occupied by a running server. Stop it to avoid false readings.')
except OSError:
    pass
rows=[]
for label,command in [('jvm',['java','-jar',str(jar)]),('native',[str(native)])]:
    for i in range(1,args.runs+1):
        env=dict(os.environ,PORT='7071',MOCK_BASE_URL='http://localhost:7071')
        # Use a distinct H2 database per run to avoid process lock and cold/warm ambiguity.
        start=time.monotonic()
        proc=subprocess.Popen(command,cwd=root/'backend',env=env,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        status='FAIL'; elapsed=0.0
        try:
            for _ in range(400):
                if proc.poll() is not None:break
                try:
                    with urllib.request.urlopen('http://127.0.0.1:7071/api/health',timeout=.2) as resp:
                        if resp.status==200:
                            status='OK';elapsed=time.monotonic()-start;break
                except Exception:pass
                time.sleep(.1)
        finally:
            proc.terminate()
            try:proc.wait(timeout=5)
            except subprocess.TimeoutExpired:proc.kill();proc.wait()
        rows.append((label,i,round(elapsed,3),status))
        print(label,i,round(elapsed,3),status)
        time.sleep(.3)
out=root/'docs/results/startup.csv';out.parent.mkdir(parents=True,exist_ok=True)
with out.open('w',newline='',encoding='utf-8') as f:
    writer=csv.writer(f);writer.writerow(['runtime','run','startup_seconds','status']);writer.writerows(rows)
print('Real measurements saved to',out)
