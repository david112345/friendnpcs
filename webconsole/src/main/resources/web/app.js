"use strict";

const $ = (id) => document.getElementById(id);
const MAX_LINES = 2000;

// ------------------------------------------------------------------ api

async function api(path, opts = {}) {
  const init = { credentials: "same-origin", headers: { "X-WebConsole": "1" }, ...opts };
  if (init.form) {
    init.method = "POST";
    init.body = new URLSearchParams(init.form);
    delete init.form;
  }
  const r = await fetch(path, init);
  if (r.status === 401) { showLogin(); throw new Error("login"); }
  let data = null;
  try { data = await r.json(); } catch { /* not json */ }
  if (!r.ok) throw new Error((data && data.error) || ("HTTP " + r.status));
  return data;
}

// ------------------------------------------------------------------ login

function showLogin() {
  stopStream();
  $("app").hidden = true;
  $("login").hidden = false;
  $("password").focus();
}

$("login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  $("login-error").textContent = "";
  try {
    const r = await fetch("/api/login", {
      method: "POST", credentials: "same-origin",
      headers: { "X-WebConsole": "1" },
      body: new URLSearchParams({ password: $("password").value }),
    });
    if (!r.ok) {
      let msg = "Login failed.";
      try { msg = (await r.json()).error || msg; } catch {}
      $("login-error").textContent = msg;
      return;
    }
    $("password").value = "";
    startApp();
  } catch (err) {
    $("login-error").textContent = "Can't reach the server.";
  }
});

$("logout").addEventListener("click", async () => {
  try { await api("/api/logout", { method: "POST" }); } catch {}
  showLogin();
});

// ------------------------------------------------------------------ log

const log = $("log");
let follow = true;
let lastSeq = -1;

function classify(t) {
  if (/^\s+at |^\s*\.\.\. \d+ more$/.test(t)) return "trace";
  if (/(ERROR|SEVERE|FATAL)\]|^\S*(Exception|Error)\b|^Caused by: /.test(t)) return "err";
  if (/\bWARN(ING)?\]/.test(t)) return "warn";
  if (/\[WebConsole\].*ran: /.test(t)) return "me";
  if (/joined the game|left the game/.test(t)) return "join";
  if (/: <[^>]+> /.test(t) || /\[Server\]|\[Not Secure\]/.test(t)) return "chat";
  return "";
}

function matches(el) {
  const f = $("filter").value.trim().toLowerCase();
  return !f || el.textContent.toLowerCase().includes(f);
}

function addLine(text) {
  const atBottom = log.scrollHeight - log.scrollTop - log.clientHeight < 40;
  const div = document.createElement("div");
  if (text === "---- new log file ----") div.className = "sep";
  else { const c = classify(text); if (c) div.className = c; }
  div.textContent = text;
  if (!matches(div)) div.hidden = true;
  log.appendChild(div);
  while (log.childElementCount > MAX_LINES) log.firstElementChild.remove();
  if (follow || atBottom) log.scrollTop = log.scrollHeight;
  else $("jump").hidden = false;
}

log.addEventListener("scroll", () => {
  follow = log.scrollHeight - log.scrollTop - log.clientHeight < 40;
  if (follow) $("jump").hidden = true;
});
$("jump").addEventListener("click", () => { log.scrollTop = log.scrollHeight; follow = true; $("jump").hidden = true; });
$("filter").addEventListener("input", () => {
  for (const el of log.children) el.hidden = !matches(el);
  log.scrollTop = log.scrollHeight;
});
$("wrap").addEventListener("change", () => {
  log.classList.toggle("wrap", $("wrap").checked);
  localStorage.setItem("wc.wrap", $("wrap").checked ? "1" : "0");
});
$("clear").addEventListener("click", () => { log.replaceChildren(); });

// ------------------------------------------------------------------ status

function fmtUptime(s) {
  const d = Math.floor(s / 86400), h = Math.floor(s % 86400 / 3600), m = Math.floor(s % 3600 / 60);
  return d ? `${d}d ${h}h` : h ? `${h}h ${m}m` : `${m}m`;
}

function hue(name) {
  let h = 0;
  for (const c of name) h = (h * 31 + c.charCodeAt(0)) >>> 0;
  return h % 360;
}

let players = [];

function renderStatus(s) {
  $("motd").textContent = s.motd || "Server";
  $("version").textContent = s.version || "";
  $("s-online").textContent = `${s.online}/${s.max}`;
  const tps = (s.tps && s.tps[0]) || 0;
  const t = $("s-tps");
  t.textContent = Number(tps).toFixed(1);
  t.className = tps >= 19 ? "good" : tps >= 15 ? "meh" : "bad";
  const ms = $("s-mspt");
  ms.textContent = s.mspt;
  ms.className = s.mspt <= 40 ? "good" : s.mspt <= 50 ? "meh" : "bad";
  const mem = $("s-mem");
  mem.textContent = `${(s.memUsed / 1024).toFixed(1)}/${(s.memMax / 1024).toFixed(1)}G`;
  mem.className = s.memUsed / s.memMax > 0.9 ? "bad" : "";
  $("s-up").textContent = fmtUptime(s.uptime);
  document.title = `${s.online} online · Server console`;

  players = s.players || [];
  $("p-count").textContent = players.length ? `(${players.length})` : "";
  $("no-players").hidden = players.length > 0;
  const ul = $("players");
  ul.replaceChildren(...players.map((p) => {
    const li = document.createElement("li");
    const av = document.createElement("span");
    av.className = "av";
    av.style.background = `hsl(${hue(p.name)} 55% 60%)`;
    av.textContent = p.name[0].toUpperCase();
    const who = document.createElement("div");
    who.className = "who";
    const name = document.createElement("div");
    name.className = "name";
    const b = document.createElement("b");
    b.textContent = p.name;
    name.appendChild(b);
    if (p.op) { const o = document.createElement("span"); o.className = "badge"; o.textContent = "op"; name.appendChild(o); }
    if (p.afk) { const a = document.createElement("span"); a.className = "badge afk"; a.textContent = "afk"; name.appendChild(a); }
    const sub = document.createElement("div");
    sub.className = "sub";
    sub.textContent = `${p.world} · ${p.ping}ms · ❤ ${p.health} · ${p.mode}`;
    sub.title = `${p.x}, ${p.y}, ${p.z}`;
    who.append(name, sub);
    li.append(av, who);
    li.addEventListener("click", () => openPlayer(p.name));
    return li;
  }));
}

// ------------------------------------------------------------------ player actions

let dialogFor = null;

function openPlayer(name) {
  const p = players.find((x) => x.name === name);
  if (!p) return;
  dialogFor = name;
  $("pd-name").textContent = p.name;
  $("pd-info").textContent = `${p.world} at ${p.x}, ${p.y}, ${p.z} · ${p.mode} · ❤ ${p.health} · food ${p.food} · level ${p.level} · ${p.ping}ms`;
  $("player-dialog").showModal();
}

document.querySelectorAll("#player-dialog [data-act]").forEach((btn) => {
  btn.addEventListener("click", async () => {
    const n = dialogFor;
    if (!n) return;
    const act = btn.dataset.act;
    let cmd = null;
    if (act === "msg") {
      const m = prompt(`Message to ${n}:`);
      if (!m) return;
      cmd = `tell ${n} ${m}`;
    } else if (["survival", "creative", "spectator"].includes(act)) {
      cmd = `gamemode ${act} ${n}`;
    } else if (act === "op" || act === "deop") {
      if (!confirm(`${act === "op" ? "Op" : "Deop"} ${n}?`)) return;
      cmd = `${act} ${n}`;
    } else if (act === "kick") {
      const r = prompt(`Kick ${n}. Reason (optional):`, "");
      if (r === null) return;
      cmd = `kick ${n}${r ? " " + r : ""}`;
    } else if (act === "ban") {
      const r = prompt(`BAN ${n}. Reason (optional):`, "");
      if (r === null) return;
      if (!confirm(`Really ban ${n}?`)) return;
      cmd = `ban ${n}${r ? " " + r : ""}`;
    }
    if (cmd) {
      $("player-dialog").close();
      await run(cmd);
    }
  });
});

// ------------------------------------------------------------------ commands

const history = JSON.parse(localStorage.getItem("wc.history") || "[]");
let histPos = history.length;
let draft = "";

async function run(cmd) {
  try {
    const r = await api("/api/command", { form: { command: cmd } });
    if (r && r.ok === false && !r.error) addLine(`> ${cmd}   (unknown command)`);
  } catch (err) {
    if (err.message !== "login") addLine(`! Couldn't send: ${err.message}`);
  }
}

$("cmd-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  hideSuggest();
  const input = $("cmd");
  let text = input.value.trim();
  if (!text) return;
  if (history[history.length - 1] !== text) history.push(text);
  while (history.length > 200) history.shift();
  localStorage.setItem("wc.history", JSON.stringify(history));
  histPos = history.length;
  input.value = "";
  follow = true;
  const cmd = $("mode").value === "say" ? `say ${text}` : text;
  await run(cmd);
});

$("mode").addEventListener("change", () => {
  $("cmd").placeholder = $("mode").value === "say"
    ? "Say something in chat as [Server]"
    : "Type a command (Tab completes, ↑ ↓ history)";
  hideSuggest();
  $("cmd").focus();
});

// command suggestions, like the game's chat box: they pop up as you type, the picked one shows
// as grey text after the cursor, Tab fills it in (Tab again cycles), ↑ ↓ pick, and when there's
// nothing to suggest you get the usage of what comes next or the error in red.
let sugg = [], suggSel = 0, suggStart = 0, suggLine = "", suggCaret = 0, suggTimer = null, suggSeq = 0, cycling = false;
let usage = [], cmdError = null;

function measure(text) {
  const c = measure.c || (measure.c = document.createElement("canvas").getContext("2d"));
  c.font = getComputedStyle($("cmd")).font;
  return c.measureText(text).width;
}

function hideSuggest() {
  sugg = []; usage = []; cmdError = null; cycling = false;
  $("suggest").hidden = true; $("cmdhint").hidden = true; $("ghost").replaceChildren();
}

function token() { return suggLine.slice(suggStart, suggCaret); }

function render() {
  const input = $("cmd"), ul = $("suggest"), hint = $("cmdhint");
  // line the popup up under where the word being completed starts
  const pad = parseFloat(getComputedStyle(input).paddingLeft) || 0;
  const x = Math.max(0, Math.min(input.clientWidth - 160, pad + measure(suggLine.slice(0, suggStart)) - input.scrollLeft - 8));
  ul.style.left = x + "px";
  hint.style.left = x + "px";
  if (sugg.length) {
    ul.replaceChildren(...sugg.map((s, i) => {
      const li = document.createElement("li");
      li.textContent = s.t;
      if (s.tip) { const t = document.createElement("span"); t.className = "tip"; t.textContent = s.tip; li.append(t); }
      if (i === suggSel) li.className = "sel";
      li.addEventListener("mousedown", (e) => { e.preventDefault(); suggSel = i; accept(false); });
      return li;
    }));
    ul.hidden = false;
    hint.hidden = true;
    const sel = ul.querySelector(".sel");
    if (sel) sel.scrollIntoView({ block: "nearest" });
  } else {
    ul.hidden = true;
    const text = cmdError || usage.join("\n");
    hint.textContent = text;
    hint.className = cmdError ? "err" : "";
    hint.hidden = !text;
  }
  // grey ghost text: the rest of the picked suggestion, when the cursor's at the end
  const g = $("ghost");
  g.replaceChildren();
  const s = sugg[suggSel];
  if (s && !cycling && input.selectionStart === input.value.length && input.value === suggLine
      && s.t.toLowerCase().startsWith(token().toLowerCase())) {
    const typed = document.createElement("span");
    typed.textContent = input.value;
    const rest = document.createElement("span");
    rest.className = "rest";
    rest.textContent = s.t.slice(token().length);
    g.append(typed, rest);
    g.scrollLeft = input.scrollLeft;
  }
}

async function fetchSuggest() {
  const input = $("cmd");
  if ($("mode").value === "say" || !input.value.trim()) { hideSuggest(); return; }
  const full = input.value, caret = input.selectionStart;
  const slash = full.startsWith("/") ? 1 : 0;
  const line = full.slice(slash, Math.max(slash, caret));
  const seq = ++suggSeq;
  let r;
  try { r = await api("/api/complete?line=" + encodeURIComponent(line)); } catch { return; }
  if (seq !== suggSeq || input.value !== full) return; // they kept typing
  suggLine = full;
  suggCaret = caret;
  suggStart = Math.min(caret, (r.start || 0) + slash);
  const tok = full.slice(suggStart, caret);
  // tidy the list up the way the game shows it: no "plugin:command" duplicates for the command
  // name, no "minecraft:" in front unless you typed a namespace, and what starts with what you
  // typed comes first
  const named = tok.includes(":");
  const seen = new Set();
  const lower = tok.toLowerCase();
  let list = (r.list || []).filter((s) => named || suggStart !== slash || !s.t.includes(":"))
    .map((s) => (!named && s.t.startsWith("minecraft:") ? { ...s, t: s.t.slice(10) } : s))
    .filter((s) => (seen.has(s.t) ? false : seen.add(s.t)));
  list = [...list.filter((s) => s.t.toLowerCase().startsWith(lower)), ...list.filter((s) => !s.t.toLowerCase().startsWith(lower))];
  // the game hides a list that's only what you already typed
  sugg = list.filter((s) => s.t !== tok);
  suggSel = 0;
  usage = r.usage || [];
  cmdError = sugg.length ? null : (r.error || null);
  cycling = false;
  render();
}

function scheduleSuggest(ms = 90) {
  clearTimeout(suggTimer);
  suggTimer = setTimeout(fetchSuggest, ms);
}

/** Fills in the picked suggestion. With cycle, the list stays so Tab can go to the next one. */
function accept(cycle) {
  const input = $("cmd");
  const s = sugg[suggSel];
  if (!s) return;
  input.value = suggLine.slice(0, suggStart) + s.t + suggLine.slice(suggCaret);
  const at = suggStart + s.t.length;
  input.setSelectionRange(at, at);
  if (cycle && sugg.length > 1) {
    cycling = true;
    render();
    suggSel = (suggSel + 1) % sugg.length; // next Tab moves on
  } else {
    hideSuggest();
    scheduleSuggest(0); // what comes after it
  }
}

$("cmd").addEventListener("keydown", (e) => {
  const input = $("cmd");
  if (e.key === "Tab") {
    e.preventDefault();
    if ($("mode").value === "say") return;
    if (!sugg.length) { scheduleSuggest(0); return; }
    if (cycling && e.shiftKey) suggSel = (suggSel - 2 + sugg.length * 2) % sugg.length;
    accept(true);
    return;
  }
  if (sugg.length && !cycling && !$("suggest").hidden && (e.key === "ArrowUp" || e.key === "ArrowDown")) {
    e.preventDefault();
    suggSel = (suggSel + (e.key === "ArrowUp" ? -1 : 1) + sugg.length) % sugg.length;
    render();
    return;
  }
  if (e.key === "Escape") { hideSuggest(); return; }
  if (e.key === "ArrowUp") {
    if (histPos === history.length) draft = input.value;
    if (histPos > 0) { histPos--; input.value = history[histPos]; e.preventDefault(); hideSuggest(); }
  } else if (e.key === "ArrowDown") {
    if (histPos < history.length) {
      histPos++;
      input.value = histPos === history.length ? draft : history[histPos];
      e.preventDefault();
      hideSuggest();
    }
  }
});
$("cmd").addEventListener("input", () => { cycling = false; scheduleSuggest(); });
$("cmd").addEventListener("scroll", () => { $("ghost").scrollLeft = $("cmd").scrollLeft; });
$("cmd").addEventListener("click", () => scheduleSuggest());
$("cmd").addEventListener("focus", () => scheduleSuggest());
$("cmd").addEventListener("blur", () => setTimeout(hideSuggest, 150));

// ------------------------------------------------------------------ live stream

let es = null;

function stopStream() {
  if (es) { es.close(); es = null; }
  $("dot").classList.remove("on");
}

function startStream() {
  stopStream();
  es = new EventSource("/api/events");
  es.addEventListener("open", () => { $("dot").classList.add("on"); $("dot").title = "Connected"; });
  es.addEventListener("log", (e) => {
    const seq = Number(e.lastEventId);
    if (seq <= lastSeq) return;
    lastSeq = seq;
    addLine(JSON.parse(e.data));
  });
  es.addEventListener("status", (e) => renderStatus(JSON.parse(e.data)));
  es.addEventListener("error", async () => {
    $("dot").classList.remove("on");
    $("dot").title = "Reconnecting…";
    // EventSource retries by itself; if we got logged out, stop and show the login.
    try { await api("/api/status"); } catch { /* showLogin already called on 401 */ }
  });
}

async function startApp() {
  try {
    renderStatus(await api("/api/status"));
  } catch { return; }
  $("login").hidden = true;
  $("app").hidden = false;
  startStream();
  $("cmd").focus();
}

// ------------------------------------------------------------------ boot

log.classList.toggle("wrap", localStorage.getItem("wc.wrap") !== "0");
$("wrap").checked = localStorage.getItem("wc.wrap") !== "0";
startApp();
