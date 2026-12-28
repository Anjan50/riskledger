const $ = (id) => document.getElementById(id);
const LEVELS = { LOW: 'Low risk', MEDIUM: 'Medium risk', HIGH: 'High risk' };
const UNSCORED = { INSUFFICIENT_DATA: 'Not enough data', UNSUPPORTED_SECTOR: 'Sector not covered' };
let session = JSON.parse(sessionStorage.getItem('session') ?? 'null');
let page = 0;
let selected = null;
let stream = null;
let pending = null;

/** Builds DOM nodes. Text always goes through textContent, so names from filings can never become markup. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(props)) {
    if (k === 'style') Object.assign(node.style, v);
    else if (k in node) node[k] = v;
    else node.setAttribute(k, v);
  }
  node.append(...children.filter((c) => c != null));
  return node;
}

function svg(tag, attrs, text) {
  const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, v);
  if (text != null) node.textContent = text;
  return node;
}

async function api(path, method = 'GET', body) {
  const response = await fetch(`/api${path}`, {
    method,
    headers: { 'Content-Type': 'application/json', ...(session && { Authorization: `Bearer ${session.accessToken}` }) },
    body: body && JSON.stringify(body),
  });
  if (response.status === 401 && session) signOut();
  const text = await response.text();
  const data = text ? JSON.parse(text) : null;
  if (!response.ok) {
    const fields = Object.entries(data?.errors ?? {}).map(([k, v]) => `${k} ${v}`).join('; ');
    throw new Error(fields || data?.detail || `The request failed (${response.status}).`);
  }
  return data;
}

let toastTimer;
function toast(message) {
  $('toast').textContent = message;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { $('toast').textContent = ''; }, 6000);
}

/** Runs an action with its button disabled, and reports a failure instead of losing it. */
async function run(button, action, onError = (e) => toast(e.message)) {
  button.disabled = true;
  try { await action(); } catch (e) { onError(e); } finally { button.disabled = false; }
}

const date = (iso) => new Date(`${iso}T00:00`).toLocaleDateString(undefined, { year: 'numeric', month: 'short', day: 'numeric' });
const money = (v) => v == null ? 'Not known' : new Intl.NumberFormat('en-US',
  { style: 'currency', currency: 'USD', notation: 'compact', maximumFractionDigits: 1 }).format(v);
const label = (c) => c.riskLevel ? `${c.riskScore}, ${LEVELS[c.riskLevel].toLowerCase()}` : UNSCORED[c.status] ?? 'Not scored yet';

function scale(score, big) {
  return el('div', { className: `scale${big ? ' big' : ''}${score == null ? ' none' : ''}`, 'aria-hidden': 'true' },
    score == null ? null : el('i', { style: { left: `${score}%` } }));
}

async function loadCompanies(changedId) {
  const f = new FormData($('filter-form'));
  const query = new URLSearchParams({ page, size: 12, sort: f.get('sort'), q: f.get('q') });
  if (f.get('level')) query.set('level', f.get('level'));
  const data = await api(`/companies?${query}`);
  $('companies').replaceChildren(...data.content.map((c) => el('li', { className: c.id === changedId ? 'changed' : '' },
    el('button', { onclick: () => open(c.id), 'data-id': c.id, 'aria-current': String(c.id === selected) },
      el('span', { className: 'name', title: c.name }, c.name), el('span', {}, label(c)), scale(c.riskScore)))));
  if (!data.content.length) {
    $('companies').append(el('li', { className: 'muted' }, session?.role === 'VIEWER' ? 'No companies match.' : 'No companies match. Import one by ticker above.'));
  }
  const pages = Math.max(1, data.page.totalPages);
  $('page').textContent = `Page ${page + 1} of ${pages}, ${data.page.totalElements} companies`;
  $('prev').disabled = page === 0;
  $('next').disabled = page + 1 >= pages;
  if (selected == null && data.content.length) await open(data.content[0].id);
}

async function loadEvents() {
  const events = await api('/events');
  $('events').replaceChildren(...events.slice(0, 12).map((e) => {
    const now = e.newScore == null ? 'not scored' : `${e.newScore}, ${LEVELS[e.newLevel].toLowerCase()}`;
    const text = e.type === 'IMPORTED' ? `${e.companyName} added: ${now}`
      : `${e.companyName} filed a ${e.form}: ${e.previousScore ?? 'not scored'} to ${now}`;
    return el('li', {}, text, el('time', { dateTime: e.occurredAt }, new Date(e.occurredAt).toLocaleString()));
  }));
  if (!events.length) $('events').append(el('li', { className: 'muted' }, 'New filings will appear here as SEC publishes them.'));
}

function factorValue(f) {
  if (f.value == null) return f.risk == null ? 'Not known' : '';
  if (['NET_MARGIN', 'REVENUE_GROWTH', 'PAYMENT_HISTORY'].includes(f.code)) return `${(f.value * 100).toFixed(1)}%`;
  return f.value.toFixed(2);
}

function factorTable(a) {
  return el('table', {}, el('thead', {}, el('tr', {}, el('th', {}, 'Factor'), el('th', { className: 'num' }, 'Value'),
    el('th', { className: 'num' }, 'Weight'), el('th', {}, 'Points added'))),
  el('tbody', {}, ...a.factors.map((f) => el('tr', {},
    el('td', {}, f.label, f.note && el('small', {}, f.note)),
    el('td', { className: 'num' }, factorValue(f)), el('td', { className: 'num' }, String(f.weight)),
    el('td', {}, f.points == null ? 'Left out' : `${f.points.toFixed(1)} `,
      f.points ? el('span', { className: 'points', style: { width: `${f.points * 3}px` } }) : null)))));
}

/** One point per period: the newest assessment of it. Periods without a score leave a gap in the line. */
function historyChart(assessments) {
  const seen = new Set();
  const rows = assessments.filter((a) => !seen.has(a.periodEnd) && seen.add(a.periodEnd)).reverse();
  const W = 760, H = 230, L = 34, R = 96, T = 12, B = 26;
  const t = rows.map((r) => Date.parse(r.periodEnd));
  const span = Math.max(1, t.at(-1) - t[0]);
  const x = (i) => rows.length === 1 ? (L + W - R) / 2 : L + (t[i] - t[0]) / span * (W - L - R);
  const y = (s) => T + (100 - s) / 100 * (H - T - B);
  const root = svg('svg', { viewBox: `0 0 ${W} ${H}`, role: 'img', 'aria-label': 'Risk score by reporting period; the same values are in the filings table' });
  for (const [from, to, name, color] of [[60, 100, 'High', 'high'], [35, 60, 'Medium', 'medium'], [0, 35, 'Low', 'low']]) {
    root.append(svg('rect', { x: L, y: y(to), width: W - L - R, height: y(from) - y(to) - 1, fill: `var(--${color})`, opacity: 0.1 }),
      svg('text', { x: W - R + 30, y: (y(from) + y(to)) / 2 + 4 }, name));
  }
  for (const s of [0, 35, 60, 100]) root.append(svg('text', { x: L - 8, y: y(s) + 4, 'text-anchor': 'end' }, s));
  let labelled = { year: '', x: -Infinity };
  rows.forEach((r, i) => {
    const year = r.periodEnd.slice(0, 4);
    if (year !== labelled.year && x(i) - labelled.x > 40) {
      labelled = { year, x: x(i) };
      root.append(svg('text', { x: x(i), y: H - 6, 'text-anchor': 'middle' }, year));
    }
  });
  let path = '';
  rows.forEach((r, i) => { if (r.riskScore != null) path += `${path && rows[i - 1]?.riskScore != null ? 'L' : 'M'}${x(i)} ${y(r.riskScore)}`; });
  root.append(svg('path', { d: path, fill: 'none', stroke: 'var(--series)', 'stroke-width': 2, 'stroke-linejoin': 'round' }));
  rows.forEach((r, i) => {
    if (r.riskScore != null) root.append(svg('circle', { cx: x(i), cy: y(r.riskScore), r: 4, fill: 'var(--series)', stroke: 'var(--surface)', 'stroke-width': 2 }));
  });
  const cross = svg('line', { y1: T, y2: H - B, stroke: 'var(--muted)', visibility: 'hidden' });
  root.append(cross);
  const tip = el('div', { className: 'tip', hidden: true });
  const box = el('div', { className: 'chart' }, root, tip);
  box.onpointermove = (e) => {
    const at = (e.clientX - root.getBoundingClientRect().left) / root.clientWidth * W;
    const i = rows.reduce((best, _, k) => Math.abs(x(k) - at) < Math.abs(x(best) - at) ? k : best, 0);
    cross.setAttribute('x1', x(i)); cross.setAttribute('x2', x(i)); cross.setAttribute('visibility', 'visible');
    tip.hidden = false;
    tip.textContent = `${date(rows[i].periodEnd)}: ${label(rows[i])}`;
    tip.style.left = `${x(i) / W * 100}%`;
    tip.style.top = `${y(rows[i].riskScore ?? 50) / H * 100}%`;
  };
  box.onpointerleave = () => { tip.hidden = true; cross.setAttribute('visibility', 'hidden'); };
  return box;
}

function filingsTable(statements, assessments) {
  const scores = new Map(assessments.toReversed().map((a) => [a.periodEnd, a]));
  return el('div', { className: 'wrap' }, el('table', {}, el('thead', {}, el('tr', {}, el('th', {}, 'Period end'),
    el('th', {}, 'Source'), ...['Revenue, 12 months', 'Debt', 'Net income', 'Score'].map((h) => el('th', { className: 'num' }, h)))),
  el('tbody', {}, ...statements.map((s) => {
    const a = scores.get(s.periodEnd);
    return el('tr', {}, el('td', {}, date(s.periodEnd)),
      el('td', {}, s.sourceUrl ? el('a', { href: s.sourceUrl, target: '_blank', rel: 'noopener' }, `${s.form}, filed ${date(s.filedOn)}`) : 'Entered by hand'),
      ...[s.figures.revenue, s.figures.totalDebt, s.figures.netIncome].map((v) => el('td', { className: 'num' }, money(v))),
      el('td', { className: 'num' }, a ? label(a) : 'Not scored'));
  }))));
}

async function open(id) {
  selected = id;
  for (const b of $('companies').querySelectorAll('button')) b.setAttribute('aria-current', String(b.dataset.id === String(id)));
  const [company, history, statements] = await Promise.all([api(`/companies/${id}`), api(`/risk/${id}?size=100`), api(`/companies/${id}/financials`)]);
  const report = history.content.length ? await api(`/risk/${id}/report`) : null;
  if (selected !== id) return; // another company was opened meanwhile
  const canEdit = session?.role !== 'VIEWER';
  const buttons = el('div', { className: 'buttons' });
  if (company.source === 'SEC' && canEdit) {
    buttons.append(el('button', { onclick: (e) => run(e.target, async () => {
      const r = await api(`/companies/${id}/sync`, 'POST');
      toast(r.newStatements ? `${r.newStatements} new filings loaded and scored.` : 'SEC has no newer filings.');
      await refresh(id);
    }) }, 'Check for filings'));
  }
  buttons.append(el('button', { onclick: () => window.print() }, 'Print report'));
  if (session?.role === 'ADMIN') {
    buttons.append(el('button', { onclick: (e) => confirm(`Delete ${company.name} and its whole history? This cannot be undone.`)
      && run(e.target, async () => { await api(`/companies/${id}`, 'DELETE'); selected = null; $('detail').replaceChildren(); await refresh(); }) }, 'Delete'));
  }
  const facts = [company.ticker, company.industry, company.cik && `CIK ${company.cik}`].filter(Boolean).join(', ');
  const parts = [el('div', { className: 'top' }, el('div', {}, el('h2', {}, company.name), el('p', { className: 'muted' }, facts)), buttons)];
  if (report) {
    const a = report.assessment;
    parts.push(a.riskScore == null
      ? el('p', { className: 'headline' }, UNSCORED[a.status])
      : el('p', { className: 'headline' }, el('strong', {}, String(a.riskScore)), LEVELS[a.riskLevel]),
    scale(a.riskScore, true), el('div', { className: 'ends' }, el('span', {}, '0 Low'), el('span', {}, '35 Medium'), el('span', {}, '60 High')));
    const notes = [...a.notes, ...report.statement.notes];
    if (notes.length) parts.push(el('ul', { className: 'notes' }, ...notes.map((n) => el('li', {}, n))));
    parts.push(el('h2', {}, `What makes up the score, ${date(a.periodEnd)}`), el('div', { className: 'wrap' }, factorTable(a)));
    if (report.changes.length) {
      parts.push(el('h2', {}, `Change since ${date(report.previousPeriodEnd)}: ${report.previousScore} to ${a.riskScore}`),
        el('p', {}, report.changes.slice(0, 4).map((c) => `${c.label} ${c.pointsChange > 0 ? '+' : '−'}${Math.abs(c.pointsChange)}`).join(', ')));
    }
    parts.push(el('h2', {}, 'Score over time'), historyChart(history.content), el('h2', {}, 'Filings'),
      filingsTable(statements, history.content), el('p', { className: 'disclaimer' }, report.disclaimer));
  } else {
    parts.push(el('p', { className: 'headline' }, 'Not scored yet'));
  }
  $('detail').replaceChildren(...parts);
}

async function refresh(changedId) {
  await Promise.all([loadCompanies(changedId), loadEvents()]);
  if (selected != null && (changedId == null || changedId === selected)) await open(selected);
}

/** EventSource cannot send an Authorization header, so the stream is read with fetch. */
async function listen() {
  stream?.abort();
  const own = stream = new AbortController();
  while (session && !own.signal.aborted) {
    try {
      const response = await fetch('/api/events/stream', { headers: { Authorization: `Bearer ${session.accessToken}` }, signal: own.signal });
      if (response.status === 401) return signOut();
      if (!response.ok) throw new Error('stream refused');
      $('live').textContent = 'Watching for filings';
      $('live').classList.add('on');
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
      for (let buffer = '';;) {
        const { done, value } = await reader.read();
        if (done) break;
        buffer += value;
        const messages = buffer.split('\n\n');
        buffer = messages.pop();
        for (const m of messages) {
          const data = m.split('\n').find((l) => l.startsWith('data:'));
          if (data) await refresh(JSON.parse(data.slice(5)).companyId).catch((e) => toast(e.message));
        }
      }
    } catch { /* reconnect below */ }
    if (own.signal.aborted) return;
    $('live').textContent = 'Reconnecting';
    $('live').classList.remove('on');
    await new Promise((r) => setTimeout(r, 3000));
    if (session && !own.signal.aborted) await refresh().catch(() => {}); // catch up on what was missed
  }
}

async function signIn(token) {
  session = token;
  sessionStorage.setItem('session', JSON.stringify(session));
  await start();
}

function signOut() {
  session = null;
  selected = null;
  sessionStorage.removeItem('session');
  stream?.abort();
  $('detail').replaceChildren();
  $('app').hidden = true;
  $('login').hidden = false;
}

async function start() {
  if (!session) api('/auth/options').then((o) => { $('demo').hidden = !o.demo; }).catch(() => {});
  $('login').hidden = !!session;
  $('app').hidden = !session;
  if (!session) return;
  $('import-form').hidden = $('add-private').hidden = session.role === 'VIEWER';
  listen();
  await refresh().catch((e) => toast(e.message));
}

$('login-form').onsubmit = (e) => {
  e.preventDefault();
  const form = e.target;
  const error = form.querySelector('.error');
  error.textContent = '';
  run(e.submitter ?? form.querySelector('button'), async () => {
    const token = await api('/auth/login', 'POST', Object.fromEntries(new FormData(form)));
    form.reset();
    await signIn(token);
  }, (x) => { error.textContent = x.message; });
};
$('demo').onclick = (e) => run(e.target, async () => signIn(await api('/auth/demo', 'POST')),
  (x) => { $('login-form').querySelector('.error').textContent = x.message; });
$('import-form').onsubmit = (e) => {
  e.preventDefault();
  const f = new FormData(e.target);
  run(e.submitter ?? e.target.querySelector('button'), async () => {
    const c = await api('/companies/import', 'POST', { identifier: f.get('identifier').trim(), asOf: f.get('asOf') || null });
    e.target.reset();
    selected = c.id;
    await refresh(c.id);
  });
};
$('private-form').onsubmit = (e) => {
  e.preventDefault();
  const form = e.target;
  const f = Object.fromEntries([...new FormData(form)].filter(([, v]) => v !== ''));
  const error = form.querySelector('.error');
  error.textContent = '';
  run(e.submitter ?? form.querySelector('.primary'), async () => {
    const { name, onTime, ...figures } = f;
    const c = pending ? await api(`/companies/${pending}`, 'PUT', { name }) : await api('/companies', 'POST', { name });
    pending = c.id; // kept if the figures are refused, so trying again does not register the company twice
    await api('/financials', 'POST', { ...figures, companyId: c.id, onTimePaymentRate: onTime == null ? null : +(onTime / 100).toFixed(4) });
    await api('/risk/assess', 'POST', { companyId: c.id });
    pending = null;
    $('private-dialog').close();
    form.reset();
    selected = c.id;
    await refresh(c.id);
  }, (x) => { error.textContent = x.message; });
};
let typing;
$('filter-form').oninput = () => { clearTimeout(typing); typing = setTimeout(() => { page = 0; loadCompanies().catch((e) => toast(e.message)); }, 250); };
$('filter-form').onsubmit = (e) => e.preventDefault();
const turn = (by) => { page += by; loadCompanies().catch((e) => toast(e.message)); };
$('prev').onclick = () => turn(-1);
$('next').onclick = () => turn(1);
$('add-private').onclick = () => $('private-dialog').showModal();
$('private-cancel').onclick = () => $('private-dialog').close();
$('logout').onclick = signOut;
start();
