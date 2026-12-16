import { useRef, useState } from 'react';
import { Bar, BarChart, ResponsiveContainer, XAxis, YAxis, Tooltip, CartesianGrid, Legend } from 'recharts';
import { post } from './api';

const labels = { 'graalvm-python': 'Direct GraalPy', 'http-python': 'HTTP GraalPy', 'http-java': 'HTTP Java' };
const pricing = { productId: 'p2', quantity: 2, discountPercent: 10 };
const ms = n => typeof n === 'number' && Number.isFinite(n) ? `${n.toFixed(2)} ms` : '—';
const tooltip = { background: '#fff', border: '1px solid #d8e0e8', color: '#18283a' };

function Metric({ caption, value, hint }) {
  return <div className="metric"><div className="metric-label">{caption}</div>
    <div className="metric-value">{value}</div><div className="metric-hint">{hint}</div></div>;
}

export default function Analytics({ active, stats, history, refresh }) {
  const [iterations, setIterations] = useState('10');
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const pending = useRef(false);
  const bars = (result?.metrics || []).map(m => ({ name: labels[m.adapter] || m.adapter, average: m.averageMs, minimum: m.minMs }));
  const recent = history.filter(h => h.benchmarkVersion === 'v2' && h.operations === 1 &&
    h.productId === pricing.productId && h.quantity === pricing.quantity && Number(h.discountPercent) === pricing.discountPercent).slice(0, 10);

  const compare = async e => {
    e.preventDefault();
    if (pending.current) return;
    const n = Number(iterations);
    if (!iterations.trim() || !Number.isInteger(n) || n < 1 || n > 20) {
      setError('Choose between 1 and 20 iterations.');
      return;
    }
    pending.current = true; setBusy(true); setError(''); setResult(null);
    try {
      setResult(await post('/api/compare-metrics', { pricing, iterations: n, operations: 1 }));
      refresh();
    } catch (e) { setError(`Benchmark failed: ${e.message}`); }
    finally { pending.current = false; setBusy(false); }
  };

  if (!active) return null;
  return <div className="analytics-workspace">
    <div className="metric-grid">
      <Metric caption="RECENT EXECUTIONS" value={stats?.sampleSize ?? '—'} hint="Latest 100 runs" />
      <Metric caption="SUCCESS RATE" value={stats ? `${stats.successRate.toFixed(1)}%` : '—'} hint="Successful executions" />
      <Metric caption="AVG EXECUTION" value={stats ? ms(stats.averageMs) : '—'} hint="Average runtime" />
      <Metric caption="COMPARISONS" value={history.length} hint="Latest saved benchmarks" />
    </div>
    <section className="card benchmark-card">
      <div className="card-top">
        <h2>Adapter Comparison</h2>
        <form className="simple-benchmark-controls" onSubmit={compare}>
          <label>Iterations<input type="number" min="1" max="20" step="1" value={iterations} onChange={e => setIterations(e.target.value)} disabled={busy} required /></label>
          <button className="primary" type="submit" disabled={busy}>{busy ? 'Comparing…' : 'Compare'}</button>
        </form>
      </div>
      {error && <p className="analytics-error" role="alert">{error}</p>}
      {busy && <div className="chart-placeholder" role="status">Running the comparison…</div>}
      {!busy && !result && <div className="chart-placeholder">Click Compare to measure execution times.</div>}
      {result && <>
        {result.equalResults === false && <p className="analytics-error" role="alert">Benchmark result mismatch detected.</p>}
        <div className="chart-area simple-benchmark-chart"><ResponsiveContainer width="100%" height="100%">
          <BarChart data={bars} margin={{ top: 15, right: 15, bottom: 10, left: 0 }}>
            <CartesianGrid strokeDasharray="3 3" stroke="#dce4ed"/><XAxis dataKey="name" tick={{fontSize: 12}} interval={0}/><YAxis unit=" ms" domain={[0, 'auto']}/>
            <Tooltip contentStyle={tooltip} formatter={ms}/><Legend/>
            <Bar dataKey="average" name="Average (ms)" fill="#2457a6" isAnimationActive={false}/><Bar dataKey="minimum" name="Minimum (ms)" fill="#24857b" isAnimationActive={false}/>
          </BarChart>
        </ResponsiveContainer></div>
        <div className="table-wrap"><table><thead><tr><th>Adapter</th><th>Average time</th><th>Fastest time</th></tr></thead>
          <tbody>{bars.map(b => <tr key={b.name}><td>{b.name}</td><td>{ms(b.average)}</td><td>{ms(b.minimum)}</td></tr>)}</tbody></table></div>
      </>}
    </section>
    <section className="card"><h2>Comparison History</h2><p>Latest 10 comparisons using the same demo input and benchmark method. Other benchmark records are retained in storage.</p>
      <div className="table-wrap"><table><thead><tr><th>Time</th><th>Iterations</th><th>Direct GraalPy avg.</th><th>HTTP GraalPy avg.</th><th>HTTP Java avg.</th><th>Match</th></tr></thead>
      <tbody>{recent.map(h => <tr key={h.id}><td>{new Date(h.createdAt).toLocaleString()}</td><td>{h.iterations}</td><td>{ms(h.graalAverageMs)}</td><td>{ms(h.httpPythonAverageMs)}</td><td>{ms(h.restAverageMs)}</td><td>{h.equalResults ? 'Yes' : 'No'}</td></tr>)}
      {!recent.length && <tr><td colSpan="6">No comparisons recorded for this demo yet.</td></tr>}</tbody></table></div>
    </section>
  </div>;
}
