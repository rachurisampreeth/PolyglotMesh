import test from 'node:test';
import assert from 'node:assert/strict';
import { scriptLibraryPage } from '../src/scriptLibrary.js';

const scripts = Array.from({length: 150}, (_, i) => ({id: String(i), title: `Script ${i}`, language: ['java', 'python', 'javascript'][i % 3]}));
test('all 150 scripts are reachable with no duplicates or missing entries', () => {
  const first = scriptLibraryPage(scripts, '', 'all', 1);
  assert.equal(first.total, 150);
  assert.equal(first.pages, 13);
  const collected = Array.from({length: first.pages}, (_, i) => scriptLibraryPage(scripts, '', 'all', i + 1).items).flat();
  assert.deepEqual(collected, scripts);
});
test('case-insensitive search and language filters work together', () => {
  const page = scriptLibraryPage(scripts, '  SCRIPT 1  ', 'python', 1);
  const expected = scripts.filter(s => s.language === 'python' && s.title.toLowerCase().includes('script 1'));
  assert.equal(page.total, expected.length);
  assert.deepEqual(page.items, expected.slice(0, 12));
});
test('page clamps after a deletion and handles an empty library', () => {
  assert.equal(scriptLibraryPage(scripts.slice(0, 144), '', 'all', 13).page, 12);
  const empty = scriptLibraryPage([], '', 'all', 2);
  assert.equal(empty.page, 1);
  assert.equal(empty.total, 0);
  assert.deepEqual(empty.items, []);
});
