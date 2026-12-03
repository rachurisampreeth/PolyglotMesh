#!/usr/bin/env python3
"""Static file checks only. This is NOT a substitute for Maven/npm/native builds."""
import csv, json, pathlib, py_compile, sys, xml.etree.ElementTree as ET, zipfile
from pptx import Presentation
root = pathlib.Path(__file__).resolve().parents[1]
checks=[]
def ok(name, callable_):
    try:
        detail=callable_(); checks.append((name,'PASS',detail or ''))
    except Exception as exc:
        checks.append((name,'FAIL',f'{type(exc).__name__}: {exc}'))

def check_poms():
    for name in ['backend/pom.xml','fallback-native-js/pom.xml']:
        r=ET.parse(root/name).getroot()
        assert r.tag.endswith('project')
    return '2 XML documents parsed'
def check_json():
    names=['frontend/package.json','postman/PolyglotMesh.postman_collection.json','postman/PolyglotMesh.local.postman_environment.json','samples/sample_products.json']
    for name in names: json.loads((root/name).read_text(encoding='utf-8'))
    return f'{len(names)} JSON files parsed'
def check_python():
    for x in root.rglob('*.py'): py_compile.compile(str(x),doraise=True)
    return 'Python code compiled to bytecode without executing dangerous samples'
def check_board():
    with (root/'TASK_BOARD.csv').open(encoding='utf-8',newline='') as f:rows=list(csv.DictReader(f))
    assert len(rows)==80
    assert set(x['owner'] for x in rows)=={'Sampreeth','Shagun','Aastha','Fazal'}
    return '80 team/day rows'
def check_tests():
    with (root/'tests/test_cases.csv').open(encoding='utf-8',newline='') as f:rows=list(csv.DictReader(f))
    assert len(rows)>=40
    assert all(not x['actual_result'] for x in rows)
    return f'{len(rows)} test scenarios, genuine results not fabricated'
def check_slides():
    files=list((root/'slides').glob('*.pptx'))
    assert len(files)==2
    for file in files:
        prs=Presentation(file)
        assert len(prs.slides)>=8
    return '2 valid PPTX templates'
checks_fns=[('Maven POM XML',check_poms),('JSON syntax',check_json),('Python source',check_python),('80-task board',check_board),('Test case matrix',check_tests),('Slide packages',check_slides)]
for name,func in checks_fns:ok(name,func)
report='PolyglotMesh static verification\n'+ '='*35+'\n'+'\n'.join(f'{name}: {status}. {detail}' for name,status,detail in checks)
report+='\n\nNOT VERIFIED: Java compilation/Maven tests, npm install/Vite build, real API/GUI behavior, Native Image build, GitHub access, recorded results, final submission.\n'
(root/'VALIDATION_REPORT.txt').write_text(report,encoding='utf-8')
print(report)
if any(status=='FAIL' for _,status,_ in checks):sys.exit(1)
