"""Generate presentation templates. All evidence slots are explicitly placeholders."""
from pptx import Presentation
from pptx.util import Inches, Pt
from pptx.dml.color import RGBColor
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.enum.shapes import MSO_SHAPE
from pathlib import Path

OUT=Path(__file__).resolve().parents[1]/'slides'
OUT.mkdir(exist_ok=True)
NAVY=RGBColor(8,21,33); PANEL=RGBColor(18,42,57); MINT=RGBColor(72,220,196)
WHITE=RGBColor(235,246,252); GRAY=RGBColor(161,187,203); BLUE=RGBColor(108,136,250)

def label(slide,x,y,w,h,text,size=14,color=WHITE,bold=False,align=PP_ALIGN.LEFT):
    box=slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    frame=box.text_frame; frame.word_wrap=True
    for i,line in enumerate(text.split('\n')):
        p=frame.paragraphs[0] if i==0 else frame.add_paragraph();p.text=line;p.alignment=align
        p.space_after=Pt(10)
        for r in p.runs:r.font.name='Aptos';r.font.size=Pt(size);r.font.bold=bold;r.font.color.rgb=color
    return box

def shape(slide,x,y,w,h,color=PANEL,round=True):
    obj=slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE if round else MSO_SHAPE.RECTANGLE, Inches(x),Inches(y), Inches(w), Inches(h))
    obj.fill.solid();obj.fill.fore_color.rgb=color;obj.line.fill.background()
    return obj

def make_deck(filename,subtitle,slides):
    prs=Presentation();prs.slide_width=Inches(13.333);prs.slide_height=Inches(7.5)
    for n,(title,bullets,accent) in enumerate(slides,1):
        s=prs.slides.add_slide(prs.slide_layouts[6]);s.background.fill.solid();s.background.fill.fore_color.rgb=NAVY
        shape(s,.45,.45,.1,6.6,MINT,False)
        label(s,.85,.45,7,.28,'POLYGLOTMESH  /  INFOTACT SOLUTIONS',10,MINT,True)
        label(s,.85,1.01,11.8,.75,title,30,WHITE,True)
        label(s,.86,1.96,11.3,.35,subtitle,11,GRAY)
        if n==1:
            shape(s,.85,2.65,11.65,3.85)
            label(s,1.3,3.05,10.5,1.6,'GraalVM   ×   Spring WebFlux\nReact   ×   Monaco Editor',26,WHITE,True)
            label(s,1.3,5.3,10.5,.8,accent,14,MINT,True)
        else:
            shape(s,.85,2.65,8.0,3.85)
            for i,entry in enumerate(bullets[:5]):
                label(s,1.2,2.95+i*.70,7.25,.53,'•  '+entry,17,WHITE if i%2==0 else GRAY)
            shape(s,9.1,2.65,3.4,3.85)
            label(s,9.42,3.05,2.82,.38,'EVIDENCE / NOTE',12,MINT,True)
            label(s,9.42,3.55,2.82,2.6,accent,15,WHITE)
        label(s,.85,6.96,7,.22,'Team · Sampreeth / Shagun / Aastha / Fazal',10,GRAY)
        label(s,11.6,6.95,.8,.25,f'{n:02d} / {len(slides):02d}',10,MINT,True,PP_ALIGN.RIGHT)
    prs.save(OUT/filename)

mid=[
('Mid-Project Review',[],'WORKING SOURCE • TEST RESULTS TO BE ADDED'),
('Problem & Objective',['Build a multi-language learning IDE','Connect React/Monaco to Spring WebFlux','Execute Python and JavaScript inside GraalVM','Enforce restricted contexts and bounded execution'], 'Show project goal and product overview'),
('System Architecture',['Monaco multi-tab editor + output console','Spring WebFlux async APIs + boundedElastic','Shared GraalVM Engine / fresh Context','H2 and JPA for saved scripts & logs'], '[PLACEHOLDER] architecture screenshot'),
('Sandbox Controls',['No host file / network access','No native / process / thread creation','Code, statement, timeout and output caps','Guest stacks mapped to four status types'], '[PLACEHOLDER] denied file-read result'),
('Polyglot HashMap Audit',['Java creates a mutable HashMap with price=1000','Python changes price to 1500 via proxy','Java directly reads the original Map','No JSON serialization between languages'], '[PLACEHOLDER] screenshot of actual audit response'),
('Execution Experience',['Python/JS execution and Java highlighting','Run, loading spinner and console output','JSON input + red error presentation','Code tabs remember their own contents'], '[PLACEHOLDER] full UI screenshot'),
('Testing Progress',['Spring Boot unit + integration test code','Positive/negative sample scripts and Postman','10 sandbox attack probes supplied','Actual pass/fail evidence must be recorded'], '[PLACEHOLDER] real test log and failures'),
('Mid-Review Next Steps',['Native Image compilation on matching GraalVM','Compare equivalent pricing calculations','MongoMock and Java/Python/JS pricing pipeline','Complete dashboard and full regression'], 'Do not claim unverified features succeeded')]
make_deck('mid_review.pptx','Mid-review presentation template',mid)
final=[
('Final Project Review',[],'END-TO-END SOURCE PROVIDED • VALIDATION PENDING'),
('Original 20-Day Scope',['Four members: leadership, backend, frontend, QA','80 assigned tasks tracked in TASK_BOARD.csv','Milestones: v0.5, v0.7, v1.0','Technical + procedural acceptance gates'], '[PLACEHOLDER] task board progress'),
('Backend & APIs',['Spring WebFlux and documented JSON contracts','Timeout and statement-limit bounded interpreter','MongoMock products and orders','H2/JPA snippets + execution/comparison logs'], '[PLACEHOLDER] Postman/API screenshot'),
('Frontend Studio',['Vite + React + Monaco code tabs','Java/Python/JS syntax highlighting','Console statuses and collapsible guest stack','JSON input, Run and Ctrl+Enter'], '[PLACEHOLDER] live browser screenshot'),
('HashMap Audit & Pipeline',['Java Map handed to Python proxy','Java reads modified Map without JSON','Java product data -> GraalPy pricing','GraalJS validates price/stock'], '[PLACEHOLDER] actual pipeline response'),
('Security Validation',['Restricted Context policy and bounded queue','10 attack scripts + 5+ positive scripts','Timeout and post-timeout recovery test','Residual OS-level isolation risks disclosed'], '[PLACEHOLDER] real attack-test evidence'),
('Price Comparison',['GraalPy adapter versus local Java HTTP adapter','Both evaluate same pricing formula','10 iterations and result matching check','Artificial delay makes latency comparison illustrative'], '[PLACEHOLDER] actual metric bar chart'),
('Native AOT Build',['Spring native-image Maven plugin configured','JDK25 recommended for pinned Polyglot version','Full binary must pass Python/JS/audit endpoints','JS-only CLI fallback is NOT full-Spring AOT'], '[PLACEHOLDER] real build log / binary file'),
('Startup Measurements',['Compare JVM JAR versus full native executable','Record health readiness in seconds','Use 3+ real repetitions on the same machine','No speedup claim without captured data'], '[PLACEHOLDER] actual startup.csv chart'),
('QA & Documentation',['Importable Postman requests + environment','40-case test matrix with expected/actual columns','Release checklist and demo script','Bug sheet needs genuine observed entries'], '[PLACEHOLDER] test-case sheet / screenshots'),
('Risks & Lessons',['Untrusted code requires OS/container isolation','Native AOT compatibility needs target-machine testing','Avoid unfair microbenchmark conclusions','H2 state and version conflicts need validation'], 'Report blockers as blockers, not successes'),
('Team Demo & Handover',['Show actual working backend and browser','Run audit, pipeline, CRUD and metrics live','Show measured build/benchmark evidence','Rehearse, tag releases, record and submit'], '[PLACEHOLDER] add real demo/video link')]
make_deck('final_review.pptx','Final-review presentation template',final)
print('Saved', [str(x) for x in OUT.glob('*.pptx')])
