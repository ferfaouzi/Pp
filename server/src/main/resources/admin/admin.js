'use strict';
// Aucun texte venu des utilisateurs n'est inséré comme HTML : tout passe par textContent.
const $ = id => document.getElementById(id), view = $('view');
let tokens = JSON.parse(sessionStorage.getItem('t') || 'null'), me = null;
const RANK = { USER: 0, SUPPORT: 1, MODERATOR: 2, ADMIN: 3, SUPERADMIN: 4 };
const ERR = { wrong_code: 'Code incorrect ou expiré.', sms_not_configured: "La passerelle SMS n'est pas configurée sur le serveur.", too_many_requests: 'Trop de demandes. Réessayez plus tard.', forbidden: "Votre rôle ne permet pas cette action.", invalid_phone: 'Numéro non valide.', reason_required: 'Écrivez un motif.', session_expired: 'Session terminée. Reconnectez-vous.' };
function say(t) { $('msg').textContent = t || ''; }
function el(tag, props, ...kids) { const e = document.createElement(tag); for (const [k, v] of Object.entries(props || {})) k.startsWith('on') ? e.addEventListener(k.slice(2), v) : (e[k] = v); e.append(...kids.filter(k => k != null)); return e; }
async function call(method, path, body, raw, again) {
  const r = await fetch('/api/v1' + path, { method, headers: { ...(tokens ? { Authorization: 'Bearer ' + tokens.accessToken } : {}), ...(body ? { 'Content-Type': 'application/json' } : {}) }, body: body ? JSON.stringify(body) : undefined });
  if (r.status === 401 && tokens && !again) { const f = await fetch('/api/v1/auth/refresh', { method: 'POST', body: JSON.stringify({ refreshToken: tokens.refreshToken }) }); if (f.ok) { keep(await f.json()); return call(method, path, body, raw, true); } keep(null); boot(); throw new Error('session_expired'); }
  if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error || 'http_' + r.status);
  return raw ? r.blob() : r.status === 204 ? null : r.json();
}
function keep(t) { tokens = t; t ? sessionStorage.setItem('t', JSON.stringify(t)) : sessionStorage.removeItem('t'); }
const run = f => async (...a) => { say(''); try { await f(...a); } catch (e) { say(ERR[e.message] || 'Erreur : ' + e.message); } };
const date = ms => new Date(ms).toLocaleString('fr-TN'), dt = m => m == null ? 'sans prix' : (m / 1000).toLocaleString('fr-TN', { minimumFractionDigits: 3 }) + ' DT';
const can = r => RANK[me.role] >= RANK[r];
const act = (label, f, cls) => el('button', { type: 'button', textContent: label, className: cls || '', onclick: run(async () => { await f(); await show(current); }) });
const ask = q => { const v = prompt(q); if (!v || !v.trim()) throw new Error('reason_required'); return v.trim(); };
const item = (title, lines, buttons, img) => el('div', { className: 'item' }, img ? el('img', { src: img, alt: '' }) : null, el('div', {}, el('h3', { textContent: title }), ...lines.filter(Boolean).map(t => el('p', { className: 'muted', textContent: t, style: 'margin:4px 0' })), el('div', { className: 'row' }, ...buttons.filter(Boolean))));
const fill = (list, f) => view.append(...(list.length ? list.map(f) : [el('p', { className: 'muted', textContent: 'Rien ici.' })]));
let current = 'stats', filter = { listings: 'PENDING', orders: 'DISPUTED', q: '' };
function tools(options, key) { const s = options && el('select', { onchange: e => { filter[key] = e.target.value; show(current); } }, ...options.map(([v, t]) => el('option', { value: v, textContent: t, selected: v === filter[key] }))); const q = key === 'orders' ? null : el('input', { type: 'search', placeholder: 'Rechercher', value: filter.q, onchange: e => { filter.q = e.target.value; show(current); } }); q && q.setAttribute('aria-label', 'Rechercher'); view.append(el('div', { className: 'row' }, s || null, q)); }
const pages = {
  stats: ['Vue générale', 'SUPPORT', async () => { const s = await call('GET', '/admin/stats'); const L = { users: 'comptes', newUsers7d: 'nouveaux en 7 jours', blockedUsers: 'comptes bloqués', activeListings: 'annonces en ligne', pendingListings: 'à vérifier', openReports: 'signalements ouverts', negotiations: 'négociations', acceptedNegotiations: 'accords', orders: 'commandes', disputes: 'litiges', messages: 'messages' };
    view.append(el('div', { className: 'stats' }, ...Object.entries(L).map(([k, t]) => el('div', {}, el('b', { textContent: s[k] }), t)), el('div', {}, el('b', { textContent: dt(s.receivedMillimes), style: 'font-size:20px' }), 'commandes reçues, valeur déclarée')));
    if (can('ADMIN')) view.append(el('div', { className: 'row', style: 'margin-top:20px' }, 'Exports pour Excel :', ...[['users', 'Comptes'], ['listings', 'Annonces'], ['orders', 'Commandes']].map(([k, t]) => el('button', { type: 'button', textContent: t, onclick: run(async () => { const a = el('a', { href: URL.createObjectURL(await call('GET', '/admin/export/' + k, null, true)), download: 'tunisoum-' + k + '.csv' }); a.click(); }) })))); }],
  listings: ['Annonces', 'SUPPORT', async () => { tools([['PENDING', 'À vérifier'], ['APPROVED', 'Acceptées'], ['REJECTED', 'Refusées'], ['', 'Toutes']], 'listings');
    fill(await call('GET', '/admin/listings?moderation=' + filter.listings + '&q=' + encodeURIComponent(filter.q)), r => { const l = r.listing, p = '/admin/listings/' + l.id;
      return item(l.title, [dt(l.priceMillimes) + ' · ' + l.governorate + ' · ' + l.sellerName + ' · ' + l.phone, l.description, r.moderationNote && 'Motif : ' + r.moderationNote, date(r.updatedAt) + (r.promoted ? ' · mise en avant' : '')], [
        can('MODERATOR') && r.moderation !== 'APPROVED' && act('Accepter', () => call('POST', p + '/moderate', { decision: 'APPROVED' }), 'main'), can('MODERATOR') && r.moderation !== 'REJECTED' && act('Refuser', () => call('POST', p + '/moderate', { decision: 'REJECTED', note: ask('Motif affiché au vendeur') }), 'danger'),
        ...(can('ADMIN') && r.moderation === 'APPROVED' ? [7, 15, 30].map(d => act('Mettre en avant ' + d + ' j', () => call('POST', p + '/promote', { days: d }))) : []), can('ADMIN') && r.promoted && act('Retirer la mise en avant', () => call('POST', p + '/promote', { days: 0 }))], l.media[0] && '/media/' + l.media[0] + '/t.jpg'); }); }],
  users: ['Comptes', 'SUPPORT', async () => { tools(null, 'users'); fill(await call('GET', '/admin/users?q=' + encodeURIComponent(filter.q)), u => { const p = '/admin/users/' + u.id;
      return item((u.name || 'Sans nom') + (u.verified ? ' · vérifié' : '') + (u.blocked ? ' · BLOQUÉ' : ''), [u.phone + ' · ' + u.type + ' · ' + u.role, u.listings + ' annonces · ' + u.reports + ' signalements · depuis le ' + date(u.createdAt)], u.id === me.id ? [] : [
        can('MODERATOR') && (u.blocked ? act('Débloquer', () => call('POST', p + '/block', { blocked: false })) : act('Bloquer', () => call('POST', p + '/block', { blocked: true, reason: ask('Motif du blocage') }), 'danger')),
        can('ADMIN') && act(u.verified ? 'Retirer « vérifié »' : 'Marquer vérifié', () => call('POST', p + '/verify', { verified: !u.verified })), can('SUPERADMIN') && el('select', { onchange: run(async e => { await call('POST', p + '/role', { role: e.target.value }); await show('users'); }) }, ...['USER', 'SUPPORT', 'MODERATOR', 'ADMIN'].map(r => el('option', { value: r, textContent: r, selected: r === u.role })))]); }); }],
  reports: ['Signalements', 'SUPPORT', async () => fill(await call('GET', '/admin/reports'), r => item(r.reason + ' · ' + r.label, [r.details, 'Par ' + r.reporter + ' · ' + date(r.createdAt)], [act('Clore', () => call('POST', '/admin/reports/' + r.id + '/resolve', { resolution: ask('Décision prise') })), can('MODERATOR') && r.target === 'LISTING' && act("Refuser l'annonce", () => call('POST', '/admin/listings/' + r.targetId + '/moderate', { decision: 'REJECTED', note: ask('Motif affiché au vendeur') }), 'danger')]))],
  orders: ['Commandes et litiges', 'SUPPORT', async () => { tools([['DISPUTED', 'Litiges'], ['', 'Toutes']], 'orders'); fill(await call('GET', '/admin/orders?status=' + filter.orders), o => item(o.title, [o.quantity + ' unités · ' + dt(o.totalMillimes) + ' · ' + o.status, 'Acheteur ' + o.buyer + ' · Vendeur ' + o.seller, ...o.events.map(e => date(e.at) + ' · ' + e.action + (e.note ? ' : ' + e.note : ''))], can('ADMIN') && o.status === 'DISPUTED' ? [act('Clore comme reçue', () => call('POST', '/admin/orders/' + o.id + '/settle', { status: 'RECEIVED', note: ask('Décision') })), act('Annuler la commande', () => call('POST', '/admin/orders/' + o.id + '/settle', { status: 'CANCELLED', note: ask('Décision') }), 'danger')] : [])); }],
  audit: ['Historique', 'ADMIN', async () => fill(await call('GET', '/admin/audit'), a => item(a.action, [a.target, a.details, a.actor + ' · ' + date(a.at)], []))],
};
async function show(k) { current = k; const [, , f] = pages[k]; view.replaceChildren(); for (const b of $('nav').children) b.dataset.k === k ? b.setAttribute('aria-current', 'page') : b.removeAttribute('aria-current'); await f(); }
async function boot() {
  $('login').hidden = !!tokens; $('bar').hidden = !tokens; view.replaceChildren(); if (!tokens) return;
  me = await call('GET', '/me'); if (me.role === 'USER') { keep(null); boot(); say("Ce compte n'a pas accès à l'administration."); return; }
  $('nav').replaceChildren(...Object.entries(pages).filter(([, p]) => can(p[1])).map(([k, p]) => { const b = el('button', { type: 'button', textContent: p[0], onclick: run(() => show(k)) }); b.dataset.k = k; return b; })); await show('stats');
}
$('send').onclick = run(async () => { await call('POST', '/auth/code', { phone: $('phone').value }); $('codeRow').hidden = $('enter').hidden = false; $('code').focus(); });
$('login').onsubmit = e => { e.preventDefault(); run(async () => { if ($('enter').hidden) return $('send').click(); keep(await call('POST', '/auth/verify', { phone: $('phone').value, code: $('code').value, device: 'admin web' })); $('code').value = ''; await boot(); })(); };
$('out').onclick = run(async () => { await call('POST', '/auth/logout').catch(() => {}); keep(null); await boot(); });
run(boot)();
