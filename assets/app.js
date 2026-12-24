const $ = id => document.getElementById(id), DAYS = ['Mo','Tu','We','Th','Fr','Sa','Su'];
const TASKS = {math:['Solve math','Problems',3], shake:['Shake the phone','Shakes',30], steps:['Walk','Steps',30], type:['Retype a sentence','',1]};
let S = null, last = '', editing = null, seenHist = '', seenAlarms = '';
const cmd = (n, o = {}) => { App.cmd(n, JSON.stringify(o)); setTimeout(poll, 120); };
const num = id => parseInt($(id).value) || 0;
const text = (id, t) => { if ($(id).textContent !== String(t)) $(id).textContent = t; };
const show = (id, on) => $(id).classList.toggle('hide', !on);
const el = (tag, cls, t) => { const e = document.createElement(tag); if (cls) e.className = cls; if (t != null) e.textContent = t; return e; };

const nav = document.querySelector('nav');
for (const [k, t] of [['home','Watch'],['focus','Focus'],['train','Train'],['alarm','Alarms']]) {
  const b = el('button', k === 'home' ? 'on' : '', t);
  b.onclick = () => { document.querySelectorAll('[data-tab]').forEach(d => d.classList.toggle('hide', d.dataset.tab !== k));
    nav.querySelectorAll('button').forEach(x => x.classList.toggle('on', x === b)); scrollTo(0, 0); };
  nav.append(b);
}

// Settings: every input with data-set="section.key" saves itself
const inputs = [...document.querySelectorAll('[data-set]')];
function commitOne(i) {
  const [sec, key] = i.dataset.set.split('.');
  let v = i.type === 'checkbox' ? i.checked : i.value.trim();
  if (i.type === 'number') { v = Math.min(+i.max, Math.max(+i.min, parseInt(v) || +i.min)); i.value = v; }
  else if ('num' in i.dataset) v = +v;
  if (S.cfg[sec][key] === v) return;
  S.cfg[sec][key] = v;
  cmd('set', {sec, val: {[key]: v}});
  if (i.dataset.set === 'watch.addr') cmd('connect');
  if (i.dataset.set === 'city.f') cmd('weather');
}
const commit = () => { if (inputs.includes(document.activeElement)) commitOne(document.activeElement); };
inputs.forEach(i => i.onchange = () => commitOne(i));
const step = d => $('reps').value = Math.max(0, num('reps') + d);
function setCity() { const q = $('city').value.trim(); if (q) { cmd('city', {q}); $('city').value = ''; } }
function startRun() { if (App.allow('location')) cmd('runStart'); }

function poll() {
  const raw = App.state();
  if (raw === last || raw === '{}') return;
  last = raw; S = JSON.parse(raw); draw();
}

function draw() {
  const c = S.cfg;
  for (const i of inputs) if (i !== document.activeElement) {
    const [s, k] = i.dataset.set.split('.');
    if (i.type === 'checkbox') i.checked = !!c[s][k]; else if (i.value !== String(c[s][k])) i.value = c[s][k];
  }
  show('problem', S.problem); text('problemText', S.problem); show('ringing', S.ringing);
  text('status', S.status); text('battery', S.battery >= 0 ? 'Battery ' + S.battery + '% when connected' : 'Close HryFine and nRF Connect if it does not connect.');
  text('link', c.watch.on ? 'Disconnect' : 'Connect');
  text('callState', S.call === 'ringing' ? 'Ringing on the watch' : S.call && 'Rings ' + S.call); show('callStop', S.call); show('callGo', !S.call);
  text('glasses', S.water + ' of ' + c.water.goal + ' glasses today');
  text('weather', S.weather || 'No forecast yet for ' + c.city.name);
  text('log', (S.log || []).join('\n') || 'Nothing yet');

  const p = S.pomo; show('pomoOn', p); show('pomoOff', !p);
  text('phase', p ? ({work:'Focus',short:'Break',long:'Long break'})[p.phase] + (p.paused ? ', paused' : '') + ' (' + p.round + ' done)' : 'Ready');
  text('pomoLeft', p ? p.left : c.pomo.work + ':00'); text('pomoPause', p && p.paused ? 'Resume' : 'Pause');

  const u = S.pull; show('pullOn', u); show('pullOff', !u);
  if (u) { text('pullState', u.rest ? 'Rest, then set ' + (u.sets.length + 1) + ' of ' + c.pull.sets : 'Set ' + (u.sets.length + 1) + ' of ' + c.pull.sets);
    text('pullRest', u.rest || c.pull.reps + ' reps'); text('pullSets', u.sets.length ? 'Done: ' + u.sets.join(', ') : '');
    show('pullSkip', u.rest); show('pullDo', !u.rest); }

  const r = S.run; show('runOn', r); show('runOff', !r);
  if (r) { text('runKm', r.km + ' km'); text('runTime', r.time); text('runPace', r.pace); text('runGps', r.gps ? 'OK' : 'Weak'); text('runPause', r.paused ? 'Resume' : 'Pause'); }

  const hist = JSON.stringify([S.hist.pull, S.hist.run]);
  if (hist !== seenHist) { seenHist = hist; drawHistory(); }
  const al = JSON.stringify(c.alarms); if (al !== seenAlarms) { seenAlarms = al; drawAlarms(); }
}

function drawHistory() {
  const week = Date.now() - 7 * 864e5, P = S.hist.pull, R = S.hist.run, sum = (a, k) => a.filter(x => x.at > week).reduce((t, x) => t + x[k], 0);
  text('totals', P.length + R.length ? 'Last 7 days: ' + sum(P, 'total') + ' pull-ups, ' + (sum(R, 'm') / 1000).toFixed(1) + ' km' : 'Finished workouts appear here.');
  const all = [...P.map(x => ({...x, kind:'pull', t: x.total + ' pull-ups (' + x.sets.join(', ') + ')'})),
    ...R.map(x => ({...x, kind:'run', t: (x.m / 1000).toFixed(2) + ' km in ' + Math.floor(x.sec / 60) + ':' + String(x.sec % 60).padStart(2, '0') + ', ' + x.pace + ' /km'}))].sort((a, b) => b.at - a.at).slice(0, 30);
  $('history').replaceChildren(...all.map(x => {
    const d = el('div', 'item'), g = el('div', 'grow'), b = el('button', 'plain', 'Delete');
    g.append(el('div', '', x.t), el('div', 'dim', new Date(x.at).toLocaleDateString('en-GB', {weekday:'short', day:'numeric', month:'short'})));
    b.onclick = () => { if (b.textContent === 'Delete') { b.textContent = 'Sure?'; setTimeout(() => b.textContent = 'Delete', 3000); } else cmd('unlog', {kind: x.kind, at: x.at}); };
    d.append(g, b); return d;
  }));
}

const hhmm = a => String(a.h).padStart(2, '0') + ':' + String(a.m).padStart(2, '0');
function drawAlarms() {
  const l = S.cfg.alarms;
  if (!l.length) return $('list').replaceChildren(el('p', 'dim', 'No alarms yet.'));
  $('list').replaceChildren(...[...l].sort((a, b) => a.h * 60 + a.m - b.h * 60 - b.m).map(a => {
    const d = el('div', 'item'), g = el('button', 'grow plain'), c = el('input');
    g.style.textAlign = 'left';
    const t = el('div', '', hhmm(a) + (a.label ? '  ' + a.label : '')); t.style.cssText = 'font-size:22px;color:var(--text)';
    g.append(t, el('div', 'dim', (a.days === 127 ? 'Every day' : DAYS.filter((_, i) => a.days >> i & 1).join(' ') || 'Once') + ', ' + TASKS[a.task][0].toLowerCase()));
    g.onclick = () => edit(a);
    c.type = 'checkbox'; c.checked = a.on; c.setAttribute('aria-label', 'Alarm ' + hhmm(a) + ' on'); c.onchange = () => cmd('alarmSave', {...a, on: c.checked});
    d.append(g, c); return d;
  }));
}
function edit(a) {
  show('editor', a); show('add', !a); if (!a) return editing = null;
  editing = {h: 7, m: 0, label: '', days: 0, task: 'math', n: 3, on: true, ...a};
  $('a-time').value = hhmm(editing); $('a-label').value = editing.label; $('a-task').value = editing.task; taskChanged(); $('a-n').value = editing.n;
  show('a-del', editing.id); drawDays(); $('editor').scrollIntoView();
}
function drawDays() {
  $('a-days').replaceChildren(...DAYS.map((n, i) => { const on = editing.days >> i & 1, b = el('button', on ? 'on' : '', n);
    b.setAttribute('aria-pressed', !!on); b.onclick = () => { editing.days ^= 1 << i; drawDays(); }; return b; }));
}
function taskChanged() { const t = TASKS[$('a-task').value]; text('a-nt', t[1]); show('a-nl', t[1]); $('a-n').value = t[2]; if ($('a-task').value === 'steps') App.allow('steps'); }
function saveAlarm() {
  const [h, m] = ($('a-time').value || '07:00').split(':').map(Number);
  cmd('alarmSave', {...editing, h, m, label: $('a-label').value.trim(), task: $('a-task').value, n: Math.min(200, Math.max(1, num('a-n'))), on: true}); edit(null);
}
function delAlarm() { cmd('alarmDelete', {id: editing.id}); edit(null); }
function testAlarm() { cmd('alarmTest'); text('testNote', 'Test alarm set. Lock the phone now and wait 10 seconds.'); }
setInterval(poll, 500); poll();
