import { useCallback, useEffect, useRef, useState } from 'react';
import Editor from '@monaco-editor/react';
import Analytics from './Analytics';
import { scriptLibraryPage } from './scriptLibrary';
import { api, post, put, del } from './api';

const starter = [
  {
    id: 'py',
    name: 'main.py',
    language: 'python',
    code: "print('Hello, Python!')\nresult = 5 + 7"
  },
  {
    id: 'js',
    name: 'main.js',
    language: 'javascript',
    code: "print('Hello, JavaScript!');\nresult = [2, 4, 6].reduce((a,b) => a+b, 0);"
  },
  {
    id: 'java',
    name: 'main.java',
    language: 'java',
    code: 'public class Main {\n    public static void main(String[] args) {\n        System.out.println("Hello from Java!");\n    }\n}'
  }
];

const loadTabs = () => {
  try {
    const x = JSON.parse(localStorage.getItem('polyglotmesh.tabs'));
    return Array.isArray(x) && x.length
      ? x.map(tab => tab.language === 'java' && tab.name === 'Example.java'
        ? { ...tab, name: 'main.java' }
        : tab)
      : starter;
  } catch {
    return starter;
  }
};

const languageLabel = {
  python: 'Python',
  javascript: 'JavaScript',
  java: 'Java'
};

const defaultPricingInput = '{"productId":"p2","quantity":2,"discountPercent":10}';
const defaultDemoPricingInput = JSON.stringify(JSON.parse(defaultPricingInput), null, 2);
const defaultAuditMap = JSON.stringify({ price: 1500, quantity: 4, discount: 10 }, null, 2);
const defaultAuditCode = `audit["total"] = audit["price"] * audit["quantity"]
audit["payable"] = round(audit["total"] * (1 - audit["discount"] / 100), 2)
print("Updated shared Java map")`;
const defaultPythonPricing = `subtotal = input["basePrice"] * input["quantity"]
result = round(subtotal * (1 - input["discountPercent"] / 100), 2)`;
const defaultJsValidation = `result = input.quantity <= input.stock && input.finalPrice >= 0;`;
const emptyRun = { response: null, failure: '', showStack: false };
const defaultStudioInput = language => language === 'java' ? '' : '{}';

function parseStudioInput(language, text) {
  if (language === 'java') return { stdin: text };
  const input = JSON.parse(text.trim() || '{}');
  if (!input || Array.isArray(input) || typeof input !== 'object') {
    throw new Error('Must be an object');
  }
  return input;
}

function hasStudioInput(language, text) {
  if (language === 'java') return text.length > 0;
  try {
    return Object.keys(parseStudioInput(language, text)).length > 0;
  } catch {
    return true; // Keep invalid input visible as configured until corrected or cleared.
  }
}

const statusIcon = {
  OK: '✓',
  ERROR: '!',
  TIMEOUT: '⏱',
  SANDBOX_VIOLATION: '⛨'
};

// Decorative icons use one consistent stroke style throughout the workspace.
function NavIcon({ name }) {
  const shapes = {
    studio: <><rect x="3" y="4" width="18" height="16" rx="2"/><path d="m9 9-3 3 3 3m6-6 3 3-3 3"/></>,
    metrics: <><path d="M4 19V5m0 14h16M8 15v-4m5 4V7m5 8V9"/></>,
    data: <><ellipse cx="12" cy="6" rx="8" ry="3"/><path d="M4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"/></>,
    library: <><path d="M6 4h9l4 4v12H6zM15 4v5h4M9 12h7m-7 4h7"/></>,
    audit: <><rect x="3" y="4" width="7" height="7" rx="1"/><rect x="14" y="13" width="7" height="7" rx="1"/><path d="M7 11v6h7m3-4V7h-7"/></>,
    pipeline: <><rect x="2" y="9" width="5" height="6" rx="1"/><rect x="10" y="9" width="5" height="6" rx="1"/><rect x="18" y="9" width="4" height="6" rx="1"/><path d="M7 12h3m5 0h3"/></>
  };
  return <svg className="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.65" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{shapes[name]}</svg>;
}

function defineEditorTheme(monaco) {
  monaco.editor.defineTheme('mesh-runtime', {
    base: 'vs-dark',
    inherit: true,
    rules: [
      { token: 'comment', foreground: '9AAEBE' },
      { token: 'keyword', foreground: '8BB8FF' },
      { token: 'string', foreground: 'B5DBA5' },
      { token: 'number', foreground: 'F2C28A' }
    ],
    colors: {
      'editor.background': '#15212e',
      'editor.foreground': '#e0e8f2',
      'editorLineNumber.foreground': '#8194a8',
      'editorLineNumber.activeForeground': '#d5e3f2',
      'editorCursor.foreground': '#a5c9ff',
      'editor.lineHighlightBackground': '#1d2d3d',
      'editor.lineHighlightBorder': '#00000000',
      'editor.selectionBackground': '#365b86',
      'editor.inactiveSelectionBackground': '#2b425a',
      'editorIndentGuide.background1': '#314354',
      'editorIndentGuide.activeBackground1': '#647b93',
      'editorGutter.background': '#15212e',
      'editorWidget.background': '#203244',
      'editorWidget.border': '#43586b'
    }
  });
}

function DemoCode({ label, code }) {
  return <div className="demo-code-block">
    <div className="demo-code-header"><b>{label}</b><span>Read-only</span></div>
    <pre><code>{code}</code></pre>
  </div>;
}

function AuditDemo() {
  return <div className="demo-body demo-source-workspace">
    <p>Demonstrates Java-Python interoperability through GraalVM by modifying a shared Java map directly, without intermediate JSON serialization.</p>
    <DemoCode label="Initial Java map (JSON view)" code={'{\n  "price": 1000\n}'}/>
    <DemoCode label="Java map creation" code={'Map<String, Object> audit = new LinkedHashMap<>();\naudit.put("price", 1000);'}/>
    <DemoCode label="Python script" code={"audit['price'] = audit['price'] + 500\nresult = audit['price']"}/>
    <DemoCode label="Java readback" code={'audit.get("price")'}/>
    <p>Run the audit to inspect the updated map value and interoperability flags in the console.</p>
  </div>;
}

function PricingDemo({ pricingInput, setPricingInput }) {
  const [catalog, setCatalog] = useState({ products: null, error: false });
  useEffect(() => {
    let active = true;
    api('/api/data/products').then(products => {
      if (active) setCatalog({ products: Array.isArray(products) ? products : [], error: false });
    }).catch(() => {
      if (active) setCatalog({ products: null, error: true });
    });
    return () => { active = false; };
  }, []);

  let productId = null;
  try {
    const input = JSON.parse(pricingInput);
    if (input && typeof input === 'object' && !Array.isArray(input)) {
      productId = Object.prototype.hasOwnProperty.call(input, 'productId') ? String(input.productId) : 'p2';
    }
  } catch { /* The existing Run action reports invalid JSON. */ }
  const product = catalog.products?.find(row => row.id === productId);

  return <div className="demo-body demo-source-workspace">
    <p>Use MongoDB product data, Python pricing and JavaScript stock validation in one workflow.</p>
    <div className="demo-request">
      <div className="demo-request-heading"><label htmlFor="demo-pricing-input">Pricing input</label><button type="button" className="secondary demo-reset" onClick={() => setPricingInput(defaultDemoPricingInput)}>Reset input</button></div>
      <textarea id="demo-pricing-input" aria-label="Pricing input JSON" value={pricingInput} onChange={e => setPricingInput(e.target.value)} spellCheck={false} rows={4}/>
    </div>
    <DemoCode label="Java product lookup" code={'Map<String, Object> product = db.product(productId);\ndouble basePrice = ((Number) product.get("price")).doubleValue();'}/>
    {product ? <DemoCode label="MongoDB product data" code={JSON.stringify(product, null, 2)}/>
      : <p className="demo-source-note" role="status">{productId === null ? 'Enter valid pricing JSON to preview the product.' : catalog.error ? 'Product preview is unavailable; the pipeline will retrieve the data when executed.' : !catalog.products ? 'Loading product data…' : 'No product matches the supplied product ID.'}</p>}
    <p className="demo-source-note">Scripts are shown using runtime input names; the backend generates equivalent code with the actual values.</p>
    <DemoCode label="Python pricing" code={'result = round(\n    input["basePrice"] * input["quantity"] *\n    (1 - input["discountPercent"] / 100), 2\n)'}/>
    <DemoCode label="Java price verification" code={'double expected = PricingMath.calculate(\n    basePrice, quantity, discount);\nboolean validPrice = Double.isFinite(fromPython)\n    && fromPython >= 0\n    && Math.abs(expected - fromPython) <= 0.011;'}/>
    <DemoCode label="JavaScript business validation" code={'result = (input.quantity <= input.stock)\n      && (input.finalPrice >= 0);'}/>
  </div>;
}

function CodePanel({
  tabs,
  activeId,
  setActiveId,
  updateCode,
  addTab,
  renameTab,
  removeTab,
  editorRef
}) {
  const active = tabs.find(t => t.id === activeId) || tabs[0];

  return (
    <section className="pane editor-pane">

      <div className="pane-bar">
        <span className="pane-heading">CODE WORKSPACE</span>

        <div className="pane-actions">
          <button onClick={renameTab} title="Rename tab">
            Rename
          </button>

          <button onClick={removeTab} title="Close tab">
            ×
          </button>

          <button
            className="plus"
            onClick={addTab}
            title="New tab"
          >
            ＋ New
          </button>
        </div>
      </div>

      <div
        className="tabs"
        role="tablist"
        aria-label="Editor tabs"
      >
        {tabs.map(t => (
          <button
            key={t.id}
            role="tab"
            aria-selected={t.id === activeId}
            className={`tab ${t.id === activeId ? 'active' : ''}`}
            onClick={() => setActiveId(t.id)}
          >
            <span className={`lang-dot ${t.language}`}></span>
            {t.name}
          </button>
        ))}
      </div>

      <div className="editor-mount">
        <Editor
          path={active.name + active.id}
          language={active.language}
          beforeMount={defineEditorTheme}
          theme="mesh-runtime"
          value={active.code}
          onChange={v => updateCode(v || '')}
          onMount={editor => {
            editorRef.current = editor;
          }}
          options={{
            minimap: { enabled: false },
            fontSize: 14,
            lineHeight: 24,
            automaticLayout: true,
            wordWrap: 'on',
            padding: { top: 16, bottom: 16 },
            scrollBeyondLastLine: false,
            fontFamily: "'Cascadia Code', Consolas, monospace"
          }}
        />
      </div>

      <div className="editor-footer">
        <span>{languageLabel[active.language]} · UTF-8</span>
        <span>Ctrl + Enter to run</span>
      </div>

    </section>
  );
}

function ConsolePanel({
  response,
  running,
  failure,
  setShowStack,
  showStack,
  emptyMessage
}) {
  const status = running ? 'RUNNING' : failure ? 'ERROR' : response?.status;

  return (
    <section className="pane console-pane">

      <div className="pane-bar">
        <span className="pane-heading">CONSOLE OUTPUT</span>

        <span
          className={`status ${
            status ? status.toLowerCase() : 'idle'
          }`}
        >
          {status
            ? `${statusIcon[status] || '•'} ${status}`
            : '● Ready'}
        </span>
      </div>

      <div className="console-body" aria-live="polite">

        {running ? (

          <div className="info">
            <span className="spinner" />
            Execution in progress…
          </div>

        ) : failure ? (

          <pre className="error-text">{failure}</pre>

        ) : !response ? (

          <div className="empty-panel">
            {emptyMessage || <>
              Run your first snippet to see its output here.
              <br />
              <small>
                Python and JavaScript use restricted GraalVM contexts; Java runs in a separate Docker container.
              </small>
            </>}
          </div>

        ) : (
          <>

            {!!response.output && (
              <pre className="stdout">
                {response.output}
              </pre>
            )}

            {response.result !== null &&
              response.result !== undefined && (

                <div className="result-line">
                  <span>result</span>

                  <pre>
                    {typeof response.result === 'object'
                      ? JSON.stringify(response.result, null, 2)
                      : String(response.result)}
                  </pre>
                </div>

              )}

            {response.error && (

              <div className="error-box">
                <strong>{response.error}</strong>

                {response.stack?.length > 0 && (
                  <>
                    <button
                      onClick={() => setShowStack(!showStack)}
                    >
                      {showStack ? 'Hide' : 'Show'} guest stack trace ▾
                    </button>

                    {showStack && (
                      <pre>
                        {response.stack.join('\n')}
                      </pre>
                    )}
                  </>
                )}
              </div>

            )}

            {!!response.steps?.length && (

              <div className="execution-steps">
                <b>Execution steps</b>

                {response.steps.map((s, i) => (
                  <div key={i}>
                    {s.language}
                    <span>
                      {s.status} · {s.elapsedMs}ms
                    </span>
                  </div>
                ))}
              </div>

            )}

            <div className="runtime-meta">
              Execution time: {response.elapsedMs} ms
            </div>

          </>
        )}

      </div>

    </section>
  );
}

export default function App() {

  const [tabs, setTabs] = useState(loadTabs);
  const [activeId, setActiveId] = useState(() => tabs.find(t => t.id === 'py')?.id || tabs[0].id);
  const [section, setSection] = useState('studio');

  const [studioInputs, setStudioInputs] = useState({});
  const [inputOpen, setInputOpen] = useState(false);
  const [pricingInput, setPricingInput] = useState(defaultDemoPricingInput);
  const [auditCustom, setAuditCustom] = useState(false);
  const [pipelineCustom, setPipelineCustom] = useState(false);
  const [auditInput, setAuditInput] = useState(defaultAuditMap);
  const [auditCode, setAuditCode] = useState(defaultAuditCode);
  const [customPricingInput, setCustomPricingInput] = useState(defaultPricingInput);
  const [pricingPython, setPricingPython] = useState(defaultPythonPricing);
  const [pricingJs, setPricingJs] = useState(defaultJsValidation);

  const [runs, setRuns] = useState({});
  const [busyKey, setBusyKey] = useState(null);
  const [healthy, setHealthy] = useState(null);
  const [snippets, setSnippets] = useState([]);
  const [loadedSnippet, setLoadedSnippet] = useState({});
  const [librarySearch, setLibrarySearch] = useState('');
  const [libraryLanguage, setLibraryLanguage] = useState('all');
  const [libraryPage, setLibraryPage] = useState(1);
  const [libraryError, setLibraryError] = useState('');
  const [libraryLoading, setLibraryLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const saveInFlight = useRef(false);
  const library = scriptLibraryPage(snippets, librarySearch, libraryLanguage, libraryPage);

  const [stats, setStats] = useState(null);
  const [history, setHistory] = useState([]);

  const [dataTab, setDataTab] = useState('products');
  const [records, setRecords] = useState([]);
  const [dataError, setDataError] = useState('');

  const editorRef = useRef(null);
  const executionInFlight = useRef(false);

  const active =
    tabs.find(t => t.id === activeId) || tabs[0];
  const studioInput = studioInputs[active.id] ?? defaultStudioInput(active.language);
  const inputConfigured = hasStudioInput(active.language, studioInput);
  const updateStudioInput = text => setStudioInputs(prev => ({ ...prev, [active.id]: text }));
  const custom = section === 'audit' ? auditCustom : section === 'pipeline' && pipelineCustom;
  const mode = section === 'audit' || section === 'pipeline' ? `${section}${custom ? '-custom' : ''}` : 'single';
  const runKey = mode === 'single' ? `tab:${active.id}` : mode;
  const { response, failure, showStack } = runs[runKey] || emptyRun;
  const running = busyKey === runKey;
  const busy = busyKey !== null;

  const setShowStack = value => setRuns(prev => ({
    ...prev, [runKey]: { ...emptyRun, ...prev[runKey], showStack: value }
  }));

  useEffect(() => {
    try {
      localStorage.setItem('polyglotmesh.tabs', JSON.stringify(tabs));
    } catch (e) {
      // Saved scripts live in H2; a full browser draft cache must not break the workspace.
      console.warn('Could not cache editor tabs locally', e);
    }
  }, [tabs]);

  const fetchSnippets = useCallback(async () => {
    setLibraryLoading(true);
    try {
      setSnippets(await api('/api/snippets'));
      setLibraryError('');
    } catch (e) {
      setLibraryError(`Could not load saved scripts: ${e.message}`);
    } finally {
      setLibraryLoading(false);
    }
  }, []);

  const refresh = useCallback(() => {
    api('/api/health')
      .then(() => setHealthy(true))
      .catch(() => setHealthy(false));

    api('/api/metrics')
      .then(setStats)
      .catch(() => {});

    api('/api/metrics/history')
      .then(setHistory)
      .catch(() => {});
  }, []);

  useEffect(() => {
    refresh();
    fetchSnippets();

    const timer = setInterval(refresh, 5000);

    return () => clearInterval(timer);
  }, [refresh, fetchSnippets]);

  useEffect(() => {
    api(`/api/data/${dataTab}`)
      .then(rows => {
        setRecords(rows);
        setDataError('');
      })
      .catch(e => { setRecords([]); setDataError(e.message); });
  }, [dataTab, section]);

  const updateCode = (code) => {
    setTabs(prev =>
      prev.map(t =>
        t.id === activeId
          ? { ...t, code }
          : t
      )
    );
  };

  const openLanguage = language => {
    const base = starter.find(t => t.language === language);
    const existing = tabs.find(t => t.id === base.id && t.language === language)
      || tabs.find(t => t.language === language);
    if (existing) {
      setActiveId(existing.id);
    } else {
      const tab = { ...base, id: crypto.randomUUID() };
      setTabs(prev => [...prev, tab]);
      setActiveId(tab.id);
    }
    setSection('studio');
  };

  const addTab = () => {
    const language = prompt(
      'Choose language: python, javascript or java',
      'python'
    );

    if (
      !language ||
      !['python', 'javascript', 'java'].includes(
        language.toLowerCase().trim()
      )
    ) {
      return;
    }

    const lang = language.toLowerCase().trim();

    const name = prompt(
      'File name',
      lang === 'python'
        ? 'untitled.py'
        : lang === 'java'
          ? 'Untitled.java'
          : 'untitled.js'
    );

    if (!name) return;

    const id = crypto.randomUUID();

    setTabs(old => [
      ...old,
      {
        id,
        name: name.slice(0, 70),
        language: lang,
        code: ''
      }
    ]);

    setActiveId(id);
  };

  const renameTab = () => {
    const name = prompt('New tab name', active.name);

    if (name) {
      setTabs(old =>
        old.map(t =>
          t.id === activeId
            ? { ...t, name: name.slice(0, 70) }
            : t
        )
      );
    }
  };

  const removeTab = () => {
    if (tabs.length === 1) return;

    const next = tabs.filter(t => t.id !== activeId);

    setTabs(next);
    setStudioInputs(prev => {
      const updated = { ...prev };
      delete updated[activeId];
      return updated;
    });
    setActiveId(next[0].id);
  };

  const run = useCallback(async (mode = 'single') => {
    if (executionInFlight.current) return;
    const tab = tabs.find(t => t.id === activeId) || tabs[0];
    const key = mode === 'single' ? `tab:${tab.id}` : mode;
    const writeResult = result => setRuns(prev => ({
      ...prev, [key]: { ...emptyRun, ...result }
    }));

    let input = {};
    if (mode !== 'audit') {
      try {
        input = mode === 'single'
          ? parseStudioInput(tab.language, studioInputs[tab.id] ?? defaultStudioInput(tab.language))
          : JSON.parse(mode === 'pipeline' ? pricingInput : mode === 'pipeline-custom'
            ? customPricingInput : auditInput);
        if (!input || Array.isArray(input) || typeof input !== 'object') {
          throw new Error('Must be an object');
        }
      } catch (e) {
        if (mode === 'single') setInputOpen(true);
        writeResult({ failure: `Invalid JSON input: ${e.message}` });
        return;
      }
    }

    if (mode === 'single' && !tab.code.trim()) {
      writeResult({ failure: 'Enter some code before running.' });
      return;
    }

    if ((mode === 'audit-custom' && !auditCode.trim()) ||
        (mode === 'pipeline-custom' && (!pricingPython.trim() || !pricingJs.trim()))) {
      writeResult({ failure: 'Enter code in each custom script before running.' });
      return;
    }
    executionInFlight.current = true;
    setBusyKey(key);
    writeResult({});
    try {
      const payload = mode === 'single'
        ? { mode, language: tab.language, code: tab.code, input }
        : mode === 'audit-custom' ? { mode, input, pythonCode: auditCode }
        : mode === 'pipeline-custom' ? { mode, input, pythonCode: pricingPython, javascriptCode: pricingJs }
        : { mode, input };
      writeResult({ response: await post('/api/execute', payload) });
      refresh();
    } catch (e) {
      writeResult({ failure: e.message });
      refresh();
    } finally {
      executionInFlight.current = false;
      setBusyKey(null);
    }
  }, [tabs, activeId, studioInputs, pricingInput, auditInput, auditCode, customPricingInput, pricingPython, pricingJs, refresh]);

  useEffect(() => {
    const keydown = e => {
      if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' &&
          ['studio', 'audit', 'pipeline'].includes(section)) {
        e.preventDefault();
        run(mode);
      }
    };
    window.addEventListener('keydown', keydown);
    return () => window.removeEventListener('keydown', keydown);
  }, [run, section, mode]);

  const save = async (asNew = false) => {
    if (saveInFlight.current) return;
    const editing = asNew ? null : loadedSnippet[active.id];
    const name = prompt(editing ? 'Update saved script' : 'Save as a new script', editing?.title || active.name);
    if (!name?.trim()) return;
    if (name.trim().length > 80) { alert('Script names must be 80 characters or fewer.'); return; }
    saveInFlight.current = true;
    setSaving(true);
    try {
      const payload = {
        title: name.trim(),
        language: active.language,
        code: active.code
      };

      const saved = editing
        ? await put(
            `/api/snippets/${editing.id}`,
            {
              ...payload,
              expectedVersion: editing.version
            }
          )
        : await post('/api/snippets', payload);

      setLoadedSnippet(prev => ({
        ...prev,
        [active.id]: saved
      }));

      await fetchSnippets();

      alert('Saved successfully');

    } catch (e) {
      alert(`Could not save: ${e.message}`);
    } finally {
      saveInFlight.current = false;
      setSaving(false);
    }
  };

  const load = s => {
    const tab = {
      id: crypto.randomUUID(),
      name: s.title,
      language: s.language,
      code: s.code
    };

    setTabs(prev => [...prev, tab]);

    setLoadedSnippet(prev => ({
      ...prev,
      [tab.id]: s
    }));

    setActiveId(tab.id);
    setSection('studio');
  };

  const deleteSnippet = async s => {
    if (!confirm(`Delete ${s.title}?`)) return;

    try {
      await del(`/api/snippets/${s.id}`);

      setLoadedSnippet(prev =>
        Object.fromEntries(
          Object.entries(prev).filter(
            ([, val]) => val.id !== s.id
          )
        )
      );

      fetchSnippets();

    } catch (e) {
      alert(e.message);
    }
  };

  return (
    <div className="app-shell">

      {/* SIDEBAR */}

      <aside className="sidebar">

        <div className="brand">
          <span className="brand-mark" aria-hidden="true">
            <svg viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinejoin="round">
              <path d="M16 3 28 10v12l-12 7L4 22V10zM4 10l12 7 12-7M16 17v12"/>
              <path d="m10 6.5 12 7v7l-6 3.5" stroke="#8bb8ff"/>
            </svg>
          </span>

          <div>
            <b>
              POLYGLOT<span>MESH</span>
            </b>

            <small>RUNTIME STUDIO</small>
          </div>
        </div>

        <div className="sidebar-label">
          WORKSPACE
        </div>

        {[
          ['studio', 'Code Studio'],
          ['metrics', 'Analytics'],
          ['data', 'MongoDB Data'],
          ['library', 'Script Library']
        ].map(([key, name]) => (

          <button
            key={key}
            className={`nav-item ${
              section === key ? 'selected' : ''
            }`}
            onClick={() => setSection(key)}
          >
            <span><NavIcon name={key} /></span>
            {name}
          </button>

        ))}

        <div className="sidebar-label sections-label quick-label">
          QUICK ACCESS
        </div>

        {['java', 'javascript', 'python'].map(language => (
          <button
            key={language}
            className={`template-item quick-item ${section === 'studio' && active.language === language ? 'quick-selected' : ''}`}
            aria-pressed={section === 'studio' && active.language === language}
            onClick={() => openLanguage(language)}
          >
            <span className={`lang-dot ${language}`} />
            {languageLabel[language]}
          </button>
        ))}
        <button
          className={`template-item quick-item ${section === 'audit' ? 'quick-selected' : ''}`}
          aria-pressed={section === 'audit'}
          onClick={() => setSection('audit')}
        >
          <NavIcon name="audit" />
          HashMap Audit
        </button>
        <button
          className={`template-item quick-item ${section === 'pipeline' ? 'quick-selected' : ''}`}
          aria-pressed={section === 'pipeline'}
          onClick={() => setSection('pipeline')}
        >
          <NavIcon name="pipeline" />
          Run Pricing Pipeline
        </button>

        <div className="sidebar-label sections-label">
          SAVED SCRIPTS
        </div>

        {snippets.slice(0, 4).map(s => (

          <button
            className="template-item"
            key={s.id}
            title={`Open version ${s.version}`}
            onClick={() => load(s)}
          >
            <NavIcon name="library" /> {s.title}
          </button>

        ))}

        <div className="sidebar-bottom">

          <div className="server-dot">
            <span
              className={
                healthy ? 'online' : 'offline'
              }
            ></span>

            {healthy === null
              ? 'Checking backend'
              : healthy
                ? 'Backend connected'
                : 'Backend offline'}
          </div>

          <small>GraalVM · Spring WebFlux</small>

        </div>

      </aside>

      {/* MAIN CONTENT */}

      <main className="main-content">

        {/* HEADER */}

        <header className="topbar">

          <div>
            <h1>
              {{ studio: 'Code Studio', metrics: 'Execution Analytics',
                data: 'MongoDB Explorer', library: 'Script Library',
                audit: 'HashMap Audit', pipeline: 'Run Pricing Pipeline' }[section]}
            </h1>
          </div>

        </header>

        {/* BACKEND WARNING */}

        {healthy === false && (

          <div className="backend-warning">
            ⚠ Backend is unreachable at localhost:7071.
            Start <code>mvn spring-boot:run</code> from
            the backend folder.
          </div>

        )}

        {/* CODE STUDIO */}

        {section === 'studio' && (
          <>

            <div className="studio-toolbar">

              <div className="toolbar-caption">
                EDITOR & EXECUTION
              </div>

              <div className="action-group">

                <button
                  className="secondary"
                  onClick={() => save()}
                  disabled={saving}
                >
                  {saving ? 'Saving…' : 'Save Script'}
                </button>
                {loadedSnippet[active.id] && <button className="secondary" disabled={saving} onClick={() => save(true)}>Save as New</button>}

                <button
                  type="button"
                  className={`secondary studio-input-toggle${inputOpen ? ' input-open' : ''}`}
                  aria-expanded={inputOpen}
                  aria-controls="studio-input-panel"
                  onClick={() => setInputOpen(open => !open)}
                  title={inputConfigured ? 'Input is configured for this tab' : 'Optional program input'}
                >
                  <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><rect x="2.5" y="4" width="15" height="12" rx="2"/><path d="m6 8 2 2-2 2m5 0h3"/></svg>
                  Input{inputConfigured && <span className="studio-input-indicator" aria-label="Configured"/>}
                </button>

                <button
                  className="primary"
                  disabled={busy}
                  onClick={() => run()}
                >
                  {running
                    ? '◌ Running…'
                    : busy ? 'Execution in progress' : '▶ Run Code'}
                </button>

              </div>

            </div>

            <section id="studio-input-panel" className="input-panel studio-input-panel" hidden={!inputOpen}>
              <div className="pane-bar">
                <label className="pane-heading" htmlFor="studio-input-text">
                  {active.language === 'java' ? 'Standard input' : 'Input data (JSON)'}
                </label>
                <div className="pane-actions">
                  <button type="button" onClick={() => updateStudioInput(defaultStudioInput(active.language))}>Clear</button>
                  <button type="button" onClick={() => setInputOpen(false)}>Close</button>
                </div>
              </div>
              <textarea
                id="studio-input-text"
                value={studioInput}
                onChange={e => updateStudioInput(e.target.value)}
                placeholder={active.language === 'java' ? 'Enter standard input…' : '{ }'}
                spellCheck={false}
                rows={3}
              />
              <div className="studio-input-hint">
                {active.language === 'java'
                  ? <>Passed to <code>System.in</code> as plain text.</>
                  : <>Available as <code>input</code> in {languageLabel[active.language]} scripts.</>}
                <span>Input remains active when this panel is closed.</span>
              </div>
            </section>

            <div className={`split studio-split${inputOpen ? '' : ' input-collapsed'}`}>

              <CodePanel
                tabs={tabs}
                activeId={activeId}
                setActiveId={setActiveId}
                updateCode={updateCode}
                addTab={addTab}
                renameTab={renameTab}
                removeTab={removeTab}
                editorRef={editorRef}
              />

              <ConsolePanel
                response={response}
                running={running}
                failure={failure}
                setShowStack={setShowStack}
                showStack={showStack}
              />

            </div>

          </>
        )}

        {/* POLYGLOT DEMONSTRATIONS */}
        {(section === 'audit' || section === 'pipeline') && (
          <>
            <div className="studio-toolbar">
              <div className="toolbar-caption">
                {section === 'audit' ? 'OBJECT INTEROPERABILITY' : 'CROSS-LANGUAGE EXECUTION'}
              </div>
              <div className="action-group">
                <div className="mode-switch" role="group" aria-label="Execution mode">
                  <button className={!custom ? 'mode-active' : ''} aria-pressed={!custom}
                    onClick={() => section === 'audit' ? setAuditCustom(false) : setPipelineCustom(false)}>Demo Mode</button>
                  <button className={custom ? 'mode-active' : ''} aria-pressed={custom}
                    onClick={() => section === 'audit' ? setAuditCustom(true) : setPipelineCustom(true)}>Custom Mode</button>
                </div>
                <button className="primary" disabled={busy} onClick={() => run(mode)}>
                  {running ? 'Running…' : busy ? 'Execution in progress' :
                    section === 'audit' ? 'Run HashMap Audit' : 'Run Pricing Pipeline'}
                </button>
              </div>
            </div>
            <div className="split demo-split">
              <section className="pane demo-pane">
                <div className="pane-bar">
                  <span className="pane-heading">{section === 'audit' ? 'SHARED JAVA MAP' : 'PRICING WORKFLOW'}</span>
                </div>
                {custom ? (
                  <div className="demo-body custom-workspace">
                    {section === 'audit' ? <>
                      <label className="custom-field">Java map input
                        <textarea aria-label="Custom audit JSON" value={auditInput} onChange={e => setAuditInput(e.target.value)} spellCheck={false} maxLength={2097152} rows={7}/>
                      </label>
                      <label className="custom-field">Python script
                        <textarea className="custom-code" aria-label="Custom audit Python" value={auditCode} onChange={e => setAuditCode(e.target.value)} spellCheck={false} maxLength={16000} rows={7}/>
                        <small>Use audit["key"], audit["object"]["key"] or audit["array"][0] to access and update values.</small>
                      </label>
                      <p>The console reports the original and updated Java map values, along with object identity and serialization status.</p>
                    </> : <>
                      <label className="custom-field">Pricing input
                        <textarea aria-label="Custom pricing JSON" value={customPricingInput} onChange={e => setCustomPricingInput(e.target.value)} spellCheck={false} maxLength={16000} rows={4}/>
                      </label>
                      <label className="custom-field">Python pricing
                        <textarea className="custom-code" aria-label="Custom pricing Python" value={pricingPython} onChange={e => setPricingPython(e.target.value)} spellCheck={false} maxLength={16000} rows={6}/>
                        <small>Read input["basePrice"], input["quantity"], input["discountPercent"]. Assign a nonnegative numeric result, rounded to two decimal places.</small>
                      </label>
                      <div className="demo-stage"><span>Java</span><b>Price validation</b><p>Ensures the calculated price is a finite number within the permitted range, with no more than two decimal places.</p></div>
                      <label className="custom-field">JavaScript business validation
                        <textarea className="custom-code" aria-label="Custom pricing JavaScript" value={pricingJs} onChange={e => setPricingJs(e.target.value)} spellCheck={false} maxLength={16000} rows={5}/>
                      </label>
                    </>}
                    <button className="secondary demo-reset custom-reset" disabled={running} onClick={() => {
                      if (section === 'audit') { setAuditInput(defaultAuditMap); setAuditCode(defaultAuditCode); }
                      else { setCustomPricingInput(defaultPricingInput); setPricingPython(defaultPythonPricing); setPricingJs(defaultJsValidation); }
                    }}>Reset custom example</button>
                  </div>
                ) : section === 'audit' ? (
                  <AuditDemo/>
                ) : (
                  <PricingDemo pricingInput={pricingInput} setPricingInput={setPricingInput}/>
                )}
              </section>
              <ConsolePanel
                response={response}
                running={running}
                failure={failure}
                setShowStack={setShowStack}
                showStack={showStack}
                emptyMessage={section === 'audit' ? 'Run the audit to see the actual shared-map result.' : 'Run the pricing pipeline to see the actual price, validation result and execution steps.'}
              />
            </div>

          </>
        )}

        {/* ANALYTICS */}

        <Analytics active={section === 'metrics'} stats={stats} history={history} refresh={refresh}/>

        {/* MONGODB DATA */}

        {section === 'data' && (

          <section className="card">

            <div className="card-top">

              <div>
                <h2>Data collections</h2>

                <p>
                  Read-only MongoDB collections.
                  Guest scripts can call
                  <code>db.find('products')</code>.
                </p>
              </div>

              <div className="action-group">

                {['products', 'orders'].map(t => (

                  <button
                    key={t}
                    className={
                      t === dataTab
                        ? 'primary'
                        : 'secondary'
                    }
                    onClick={() => setDataTab(t)}
                  >
                    {t}
                  </button>

                ))}

              </div>

            </div>

            {dataError && (
              <p className="error-text">
                {dataError}
              </p>
            )}

            <div className="document-grid">

              {records.map(row => (

                <pre
                  key={row.id}
                  className="document-card"
                >
                  {JSON.stringify(row, null, 2)}
                </pre>

              ))}

              {!records.length && (
                <p>No documents</p>
              )}

            </div>

          </section>

        )}

        {/* SCRIPT LIBRARY */}

        {section === 'library' && (

          <section className="card">

            <div className="card-top">

              <div>
                <h2>Saved scripts</h2>
                <p>{snippets.length} scripts saved in your library.</p>
              </div>

              <button
                className="secondary"
                onClick={fetchSnippets}
                disabled={libraryLoading}
              >
                {libraryLoading ? 'Loading…' : 'Refresh'}
              </button>

            </div>

            <div className="library-controls">
              <label>Search by name<input type="search" placeholder="Search saved scripts" value={librarySearch} onChange={e => { setLibrarySearch(e.target.value); setLibraryPage(1); }}/></label>
              <label>Language<select value={libraryLanguage} onChange={e => { setLibraryLanguage(e.target.value); setLibraryPage(1); }}>
                <option value="all">All languages</option><option value="java">Java</option><option value="python">Python</option><option value="javascript">JavaScript</option>
              </select></label>
            </div>
            {libraryError && <p className="analytics-error" role="alert">{libraryError}</p>}
            <div className="library-grid">

              {library.items.map(s => (

                <div
                  className="library-card"
                  key={s.id}
                >

                  <span className="tag">
                    {s.language}
                  </span>

                  <h3>{s.title}</h3>

                  <small>
                    v{s.version} ·{' '}
                    {new Date(
                      s.updatedAt
                    ).toLocaleString()}
                  </small>

                  <div>

                    <button
                      className="secondary"
                      onClick={() => load(s)}
                    >
                      Open / Edit
                    </button>

                    <button
                      className="danger"
                      onClick={() =>
                        deleteSnippet(s)
                      }
                    >
                      Delete
                    </button>

                  </div>

                </div>

              ))}

              {!library.items.length && !libraryLoading && !libraryError && (
                <p>{snippets.length ? 'No scripts match your search.' : 'No saved scripts yet. Save a script from Code Studio.'}</p>
              )}
            </div>
            {library.total > 0 && <div className="library-pagination">
              <span>Showing {library.start + 1}–{library.start + library.items.length} of {library.total}</span>
              <div className="action-group">
                <button className="secondary" disabled={library.page === 1} onClick={() => setLibraryPage(library.page - 1)}>Previous</button>
                <span>Page {library.page} of {library.pages}</span>
                <button className="secondary" disabled={library.page === library.pages} onClick={() => setLibraryPage(library.page + 1)}>Next</button>
              </div>
            </div>}

          </section>

        )}

      </main>

    </div>
  );
}
