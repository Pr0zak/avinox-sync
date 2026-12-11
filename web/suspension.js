/* Suspension setup for a FOX 36 GRIP X2 fork and a Float X EVOL shock.
   Loaded before app.js; uses el() and view from app.js at call time.

   The working setup (what the knobs are set to now) autosaves to /api/suspension.
   Saved profiles change only when the rider presses "Save to profile", so the page
   can show how far each knob is from the chosen profile and which way to turn it.

   Dials are drawn the way the rider sees the knob. FOX clicks are counted OUT
   (counter-clockwise) from fully closed, so the knob turns counter-clockwise as the
   click count grows: 0 sits at the clockwise end of a 270 degree sweep. */
"use strict";

const SuspDial = (() => {
  const SWEEP = 270, A0 = 135;
  /* Flat hardware colours (the same in both themes) and the scale accent. */
  const HUES = {
    blue: { fill: "#2f6fe0", accent: "#5b9bff" },
    red: { fill: "#d6352f", accent: "#ff6b62" },
    black: { fill: "#2a2d33", accent: "#5b9bff" },
  };
  const GAP = "#121418";
  let gid = 0;
  const angle = (c, max) => A0 - c * (SWEEP / max);
  const polar = (cx, cy, r, deg) => { const a = (deg - 90) * Math.PI / 180; return [cx + r * Math.cos(a), cy + r * Math.sin(a)]; };
  const f = (n) => n.toFixed(1);
  function arc(cx, cy, r, d1, d2) {
    const [x1, y1] = polar(cx, cy, r, d1), [x2, y2] = polar(cx, cy, r, d2);
    return `M${f(x1)} ${f(y1)} A${r} ${r} 0 0 ${d2 > d1 ? 1 : 0} ${f(x2)} ${f(y2)}`;
  }
  function defs(id) {
    return `<defs><marker id="ah${id}" viewBox="0 0 10 10" refX="5" refY="5" markerWidth="5" markerHeight="5" orient="auto-start-reverse"><path d="M0 0L10 5L0 10z" style="fill:var(--ink2)"/></marker></defs>`;
  }
  /* A flat knob: one solid fill and a white pointer notch from radius `from` to
     `to`, rotated to the setting so the notch points at that click's tick. */
  function knob(hue, cx, cy, r, deg, from, to, alpha = 1, w = Math.max(2, r * 0.18), fillAlpha = alpha) {
    const notch = `<rect x="${f(cx - w / 2)}" y="${f(cy - to)}" width="${f(w)}" height="${f(to - from)}" rx="${f(w / 2)}" fill="#fff" opacity="${alpha}"/>`;
    return `<circle cx="${cx}" cy="${cy}" r="${f(r)}" fill="${HUES[hue].fill}" opacity="${fillAlpha}"/><g transform="rotate(${f(deg)} ${cx} ${cy})">${notch}</g>`;
  }
  /* The fixed scale: one tick per click, 0..max, at the angle the pointer uses. */
  function bezel(cx, cy, r, max, value, profile, accent, every, nums, u, alpha = 1) {
    let s = "";
    for (let c = 0; c <= max; c++) {
      const a = angle(c, max), on = c === value;
      const [x1, y1] = polar(cx, cy, r, a), [x2, y2] = polar(cx, cy, r + (on ? 10 : 5) * u, a);
      s += `<line x1="${f(x1)}" y1="${f(y1)}" x2="${f(x2)}" y2="${f(y2)}" style="stroke:${on ? accent : "var(--mute)"}" stroke-width="${on ? 3 : 1.5}" stroke-linecap="round"/>`;
      if (nums && (c % every === 0 || c === max)) {
        const [tx, ty] = polar(cx, cy, r + 19 * u, a);
        s += `<text x="${f(tx)}" y="${f(ty + 4)}" text-anchor="middle" font-size="11" font-family="ui-monospace,monospace" style="fill:${on ? accent : "var(--ink2)"}" font-weight="${on ? 800 : 500}">${c}</text>`;
      }
    }
    if (profile != null && profile !== value) {
      const [px, py] = polar(cx, cy, r + 3 * u, angle(profile, max));
      s += `<circle cx="${f(px)}" cy="${f(py)}" r="${f(Math.max(3, 4.5 * u))}" fill="none" style="stroke:var(--ink)" stroke-width="1.6" stroke-dasharray="2.5 2"/>`;
    }
    return `<g opacity="${alpha}">${s}</g>`;
  }
  /* The inner knob's scale, printed on the ring face just outside the inner knob.
     It is static (does not turn with the ring) and drawn in white so it reads on
     the blue or red ring. */
  function innerScale(cx, cy, r, len, max, value, profile, alpha) {
    let s = "";
    for (let c = 0; c <= max; c++) {
      const a = angle(c, max), on = c === value;
      const [x1, y1] = polar(cx, cy, r, a), [x2, y2] = polar(cx, cy, r + (on ? len * 1.7 : len), a);
      s += `<line x1="${f(x1)}" y1="${f(y1)}" x2="${f(x2)}" y2="${f(y2)}" stroke="#fff" stroke-opacity="${on ? 1 : 0.7}" stroke-width="${on ? 2.4 : 1.2}" stroke-linecap="round"/>`;
    }
    if (profile != null && profile !== value) {
      const [px, py] = polar(cx, cy, r + len * 0.6, angle(profile, max));
      s += `<circle cx="${f(px)}" cy="${f(py)}" r="${f(Math.max(2.5, len * 0.75))}" fill="none" stroke="#fff" stroke-width="1.4" stroke-dasharray="2 1.6"/>`;
    }
    return `<g opacity="${alpha}">${s}</g>`;
  }
  function base(c, r) {
    return `<circle cx="${c}" cy="${c}" r="${f(r)}" style="fill:var(--panel2);stroke:var(--line)" stroke-width="1"/>`;
  }
  function arrows(id, cx, cy, r, outWord, inWord) {
    const [lx, ly] = polar(cx, cy, r + 10, -44), [rx, ry] = polar(cx, cy, r + 10, 44);
    return `<g font-size="12" font-weight="700" font-family="system-ui,sans-serif" style="fill:var(--ink2)">
      <path d="${arc(cx, cy, r, -20, -60)}" fill="none" style="stroke:var(--ink2)" stroke-width="2" marker-end="url(#ah${id})"/>
      <path d="${arc(cx, cy, r, 20, 60)}" fill="none" style="stroke:var(--ink2)" stroke-width="2" marker-end="url(#ah${id})"/>
      <text x="${f(lx)}" y="${f(ly)}" text-anchor="end">↺ ${outWord}</text><text x="${f(rx)}" y="${f(ry)}" text-anchor="start">${inWord} ↻</text></g>`;
  }
  /* o: {size, max, value, profile, hue, nums, every, arrows:[out,in]} */
  function single(o) {
    const id = ++gid, D = o.size, S = o.arrows ? D * 0.74 : D, c = D / 2, r = S * 0.27, u = S / 250;
    const h = HUES[o.hue];
    return `<svg viewBox="0 0 ${D} ${o.arrows ? D * 0.86 : D}" width="${D}" height="${o.arrows ? D * 0.86 : D}" class="susp-dial">${defs(id)}
      ${base(c, r + S * 0.025)}
      ${bezel(c, c, r + S * 0.035, o.max, o.value, o.profile, h.accent, o.every || 2, o.nums !== false, u)}
      ${knob(o.hue, c, c, r, angle(o.value, o.max), r * 0.28, r * 0.9)}
      ${o.arrows ? arrows(id, c, c, S / 2 + D * 0.03, o.arrows[0], o.arrows[1]) : ""}</svg>`;
  }
  /* o: {size, hue, innerHue, outer, outerMax, outerProfile, inner, innerMax, innerProfile, focus:"outer"|"inner", nums, arrows}
     Both scales always show: the outer ring's outside the ring, the inner knob's
     on the ring face. With a focus, the other adjuster and its scale are dimmed. */
  function pair(o) {
    const id = ++gid, D = o.size, S = o.arrows ? D * 0.74 : D, c = D / 2, R = S * 0.30, r = S * 0.16, u = S / 250;
    const ih = o.innerHue || o.hue, hole = r + S * 0.01, len = S * 0.03;
    const dimO = o.focus === "inner" ? 0.45 : 1, dimI = o.focus === "outer" ? 0.45 : 1;
    return `<svg viewBox="0 0 ${D} ${o.arrows ? D * 0.86 : D}" width="${D}" height="${o.arrows ? D * 0.86 : D}" class="susp-dial">${defs(id)}
      ${base(c, R + S * 0.025)}
      ${o.focus === "inner"
        ? bezel(c, c, R + S * 0.035, o.innerMax, o.inner, o.innerProfile, HUES[ih].accent, 4, o.nums !== false, u, 1)
        : bezel(c, c, R + S * 0.035, o.outerMax, o.outer, o.outerProfile, HUES[o.hue].accent, o.outerMax <= 8 ? 1 : 2, o.nums !== false, u, dimO)}
      ${knob(o.hue, c, c, R, angle(o.outer, o.outerMax), hole + len * 1.7 + S * 0.015, R - S * 0.012, dimO, Math.max(2, S * 0.026), o.focus === "inner" ? 0.75 : 1)}
      ${innerScale(c, c, hole + S * 0.006, len, o.innerMax, o.inner, o.innerProfile, dimI)}
      <circle cx="${c}" cy="${c}" r="${f(hole)}" fill="${GAP}"/>
      ${knob(ih, c, c, r, angle(o.inner, o.innerMax), r * 0.28, r * 0.9, dimI)}
      ${o.arrows ? arrows(id, c, c, S / 2 + D * 0.03, o.arrows[0], o.arrows[1]) : ""}</svg>`;
  }
  function airCap(size) {
    const c = size / 2, r = size * 0.33;
    let t = "";
    for (let i = 0; i < 6; i++) { const [x, y] = polar(c, c, r * 0.8, i * 60); t += `<circle cx="${f(x)}" cy="${f(y)}" r="${f(r * 0.07)}" fill="#17191d"/>`; }
    return `<svg viewBox="0 0 ${size} ${size}" width="${size}" height="${size}" class="susp-dial">
      ${base(c, r * 1.18)}<circle cx="${c}" cy="${c}" r="${f(r)}" fill="#2a2d33"/>${t}
      <circle cx="${c}" cy="${c}" r="${f(r * 0.32)}" fill="#eb6834"/><circle cx="${c}" cy="${c}" r="${f(r * 0.14)}" fill="#2a1a12"/></svg>`;
  }
  /* Drag around the dial like turning the knob: clockwise = clicks in. */
  function turnable(node, max, get, set0) {
    const step = SWEEP / max;
    node.style.touchAction = "none";
    // A slider for keyboards and screen readers: arrow keys turn one click
    // (up/right = one click out, softer), Home/End go to the stops.
    const sync = () => {
      node.setAttribute("aria-valuenow", get());
      node.setAttribute("aria-valuetext", `${get()} clicks out`);
    };
    const set = (v) => { set0(v); sync(); };
    node.setAttribute("role", "slider");
    node.setAttribute("tabindex", "0");
    node.setAttribute("aria-valuemin", "0");
    node.setAttribute("aria-valuemax", String(max));
    sync();
    node.addEventListener("keydown", (e) => {
      const v = get();
      const next = { ArrowUp: v + 1, ArrowRight: v + 1, ArrowDown: v - 1, ArrowLeft: v - 1, Home: 0, End: max }[e.key];
      if (next == null) return;
      e.preventDefault();
      const c = Math.max(0, Math.min(max, next));
      if (c !== v) set(c);
    });
    node.addEventListener("pointerdown", (e) => {
      const b = node.getBoundingClientRect(), cx = b.left + b.width / 2, cy = b.top + b.height / 2;
      const ang = (ev) => Math.atan2(ev.clientX - cx, cy - ev.clientY) * 180 / Math.PI;
      if (Math.hypot(e.clientX - cx, e.clientY - cy) < b.width * 0.12) return;
      const start = get(); let last = ang(e), acc = 0;
      node.setPointerCapture(e.pointerId);
      const move = (ev) => {
        const now = ang(ev); let d = now - last;
        if (d > 180) d -= 360; if (d < -180) d += 360;
        acc += d; last = now;
        const v = Math.max(0, Math.min(max, start - Math.round(acc / step)));
        if (v !== get()) set(v);
      };
      const up = () => { node.removeEventListener("pointermove", move); node.removeEventListener("pointerup", up); node.removeEventListener("pointercancel", up); };
      node.addEventListener("pointermove", move); node.addEventListener("pointerup", up); node.addEventListener("pointercancel", up);
    });
  }
  return { single, pair, airCap, turnable };
})();

const SUSP_ADJ = {
  fork_hsc: { side: "fork", key: "hsc", short: "HSC", part: "outer ring", max: 8, hue: "blue", out: "softer", in: "firmer", partner: "fork_lsc",
    where: "Top of the right fork leg, looking down from the saddle", what: "High-speed compression: square-edge hits, rocks and drops." },
  fork_lsc: { side: "fork", key: "lsc", short: "LSC", part: "inner knob", max: 16, hue: "black", out: "softer", in: "firmer", partner: "fork_hsc",
    where: "Top of the right fork leg, looking down from the saddle", what: "Low-speed compression: brake dive and support in berms." },
  fork_hsr: { side: "fork", key: "hsr", short: "HSR", part: "outer ring", max: 8, hue: "red", out: "faster", in: "slower", partner: "fork_lsr",
    where: "Bottom of the right fork leg, looking up from below", what: "High-speed rebound: how the fork recovers from deep hits." },
  fork_lsr: { side: "fork", key: "lsr", short: "LSR", part: "inner knob", max: 16, hue: "red", out: "faster", in: "slower", partner: "fork_hsr",
    where: "Bottom of the right fork leg, looking up from below", what: "Low-speed rebound: tracking over chatter and roots." },
  shock_lsc: { side: "shock", key: "lsc", short: "LSC", part: "knob", max: 10, hue: "blue", out: "softer", in: "firmer",
    where: "Blue dial beside the climb switch on the shock", what: "Open-mode compression: pedal support and squat under motor torque." },
  shock_lsr: { side: "shock", key: "lsr", short: "LSR", part: "knob", max: 14, hue: "red", out: "faster", in: "slower",
    where: "Red knob on the shock eyelet", what: "Rebound: how fast the rear wheel comes back to the ground." },
};

const SUSPENSION_WEIGHT_TABLE = [
  { min: 120, max: 130, forkPsi: 71, forkLsr: 9, forkHsr: 8, shockPsi: 135, shockLsr: 9 },
  { min: 130, max: 140, forkPsi: 76, forkLsr: 8, forkHsr: 7, shockPsi: 145, shockLsr: 8 },
  { min: 140, max: 150, forkPsi: 81, forkLsr: 7, forkHsr: 7, shockPsi: 155, shockLsr: 8 },
  { min: 150, max: 160, forkPsi: 85, forkLsr: 7, forkHsr: 6, shockPsi: 165, shockLsr: 7 },
  { min: 160, max: 170, forkPsi: 90, forkLsr: 7, forkHsr: 6, shockPsi: 175, shockLsr: 7 },
  { min: 170, max: 180, forkPsi: 95, forkLsr: 7, forkHsr: 5, shockPsi: 185, shockLsr: 7 },
  { min: 180, max: 190, forkPsi: 99, forkLsr: 6, forkHsr: 4, shockPsi: 195, shockLsr: 6 },
  { min: 190, max: 200, forkPsi: 104, forkLsr: 5, forkHsr: 4, shockPsi: 205, shockLsr: 6 },
  { min: 200, max: 210, forkPsi: 109, forkLsr: 4, forkHsr: 3, shockPsi: 215, shockLsr: 5 },
  { min: 210, max: 220, forkPsi: 113, forkLsr: 3, forkHsr: 2, shockPsi: 225, shockLsr: 4 },
  { min: 220, max: 230, forkPsi: 115, forkLsr: 3, forkHsr: 1, shockPsi: 235, shockLsr: 4 },
  { min: 230, max: 240, forkPsi: 117, forkLsr: 2, forkHsr: 0, shockPsi: 245, shockLsr: 3 },
  { min: 240, max: 260, forkPsi: 120, forkLsr: 1, forkHsr: 0, shockPsi: 260, shockLsr: 2 },
];

function calculateSuspBaseline(weight, style, wheel) {
  let row = SUSPENSION_WEIGHT_TABLE.find((r) => weight >= r.min && weight < r.max);
  if (!row) row = weight < 120 ? SUSPENSION_WEIGHT_TABLE[0] : SUSPENSION_WEIGHT_TABLE[SUSPENSION_WEIGHT_TABLE.length - 1];
  let fp = row.forkPsi, fhsc = 5, flsc = 10, fhsr = row.forkHsr, flsr = row.forkLsr, sp = row.shockPsi, slsc = 5, slsr = row.shockLsr;
  if (wheel === "mullet") sp += 5;
  if (style === "plush") { fp -= 4; sp -= 8; flsc = Math.min(16, flsc + 2); fhsc = Math.min(8, fhsc + 1); slsc = Math.min(10, slsc + 2); }
  else if (style === "enduro") { fp += 4; sp += 8; flsc = Math.max(0, flsc - 2); fhsc = Math.max(0, fhsc - 1); slsc = Math.max(0, slsc - 2); }
  else if (style === "park") { fp += 7; sp += 15; flsc = Math.max(0, flsc - 3); fhsc = Math.max(0, fhsc - 2); fhsr = Math.max(0, fhsr - 1); slsr = Math.max(0, slsr - 1); }
  return { fork: { psi: fp, hsc: fhsc, lsc: flsc, hsr: fhsr, lsr: flsr }, shock: { psi: sp, lsc: slsc, lsr: slsr, lever: "OPEN" } };
}

const SUSP_SYMPTOMS = [
  { name: "Fork dives under braking or in steep berms", summary: "Fork LSC is not holding the front up.",
    remedy: "Turn the fork's inner LSC knob 2 clicks clockwise (firmer). It props the front up under braking without making square-edge hits harsh.",
    action: "Fork LSC 2 clicks firmer", apply: (s) => { s.fork.lsc = Math.max(0, s.fork.lsc - 2); } },
  { name: "Harsh hands and arm pump in rock gardens", summary: "High-speed compression is too firm and spikes on sharp edges.",
    remedy: "Turn the fork's outer HSC ring 2 clicks counter-clockwise (softer). Also check the front tire is at 21–24 psi.",
    action: "Fork HSC 2 clicks softer", apply: (s) => { s.fork.hsc = Math.min(8, s.fork.hsc + 2); } },
  { name: "Rear kicks up on jumps", summary: "Shock rebound is too fast and kicks the rear up when unweighting.",
    remedy: "Turn the red shock rebound knob 2 clicks clockwise (slower).",
    action: "Shock LSR 2 clicks slower", apply: (s) => { s.shock.lsr = Math.max(0, s.shock.lsr - 2); } },
  { name: "Rear packs down and gets harsh over repeated bumps", summary: "Rebound is too slow, so the shock cannot recover before the next hit.",
    remedy: "Turn the red shock rebound knob 2 clicks counter-clockwise (faster).",
    action: "Shock LSR 2 clicks faster", apply: (s) => { s.shock.lsr = Math.min(14, s.shock.lsr + 2); } },
  { name: "Harsh bottom-out on medium drops", summary: "Not enough end-stroke support.",
    remedy: "If sag is right, turn the fork's outer HSC ring 1 click clockwise. For the Float X, add a 0.2 or 0.4 in³ volume spacer to the EVOL air sleeve.",
    action: "Fork HSC 1 click firmer", apply: (s) => { s.fork.hsc = Math.max(0, s.fork.hsc - 1); } },
  { name: "Rear tire skips and loses grip on loose climbs", summary: "The rear is too stiff to follow loose rock and roots.",
    remedy: "Turn the shock rebound dial and the shock LSC dial each 1 click counter-clockwise so the tire can trace the ground under motor torque.",
    action: "Shock LSR and LSC 1 click softer", apply: (s) => { s.shock.lsr = Math.min(14, s.shock.lsr + 1); s.shock.lsc = Math.min(10, s.shock.lsc + 1); } },
  { name: "Front wanders or lifts on steep climbs (120 Nm boost)", summary: "Motor torque squats the rear suspension.",
    remedy: "Turn the blue shock LSC dial 2 clicks clockwise (firmer) to hold the seat angle without losing grip.",
    action: "Shock LSC 2 clicks firmer", apply: (s) => { s.shock.lsc = Math.max(0, s.shock.lsc - 2); } },
];


/* Sag: the rider measures how far the O-ring moved while sitting on the bike in
   riding position. Air springs sag roughly in inverse proportion to pressure, so
   scaling the pressure by measured/target estimates the fix. Air springs ramp up
   through the stroke, so that overshoots: the suggestion goes half way and rounds
   to the pump step. It is a first guess: measure again after each change. */
const SUSP_SAG = {
  fork: { label: "Fork", stroke: 160, target: 17.5, step: 1, lo: 50, hi: 130, mmStep: 1, what: "stanchion",
    how: "Slide the O-ring down to the seal. Get on in riding position, standing with weight on the pedals, then step off gently without compressing it. Measure seal to O-ring." },
  shock: { label: "Shock", stroke: 55, target: 28.5, step: 5, lo: 100, hi: 320, mmStep: 0.5, what: "shaft",
    how: "Climb switch OPEN. Slide the O-ring to the air-can seal, sit in riding position for a few seconds, step off gently. Measure seal to O-ring." },
};

function suspSagRead(s, side) {
  const c = SUSP_SAG[side], r = (s.sag || {})[side];
  if (!r || !(r.mm > 0)) return null;
  const pct = 100 * r.mm / c.stroke;
  const stale = r.psi != null && r.psi !== s[side].psi;
  const ok = Math.abs(pct - c.target) <= 1.5;
  const base = r.psi ?? s[side].psi;
  let psi = Math.round((base + (base * pct / c.target - base) / 2) / c.step) * c.step;
  psi = Math.max(c.lo, Math.min(c.hi, psi));
  return { mm: r.mm, pct, stale, ok, suggest: psi, at: r.at, measuredPsi: base };
}

/* "2 clicks clockwise (firmer)" / "add 6 psi" for a change from -> to. */
function suspTurnWords(setting, from, to) {
  const d = to - from;
  if (setting.endsWith("psi")) return d > 0 ? `add ${d} psi` : `let out ${-d} psi`;
  const a = SUSP_ADJ[setting], n = Math.abs(d), w = n === 1 ? "click" : "clicks";
  return d < 0 ? `${n} ${w} clockwise (${a.in})` : `${n} ${w} counter-clockwise (${a.out})`;
}

let suspAi = { feel: "", busy: false, answer: null, error: "", status: null };

// The key row of the Ask AI card: which key the phone uses. The key is set in the app only.
function suspKeyRow(ai) {
  const st = ai.status || {};
  return el("div", { class: "susp-row susp-key" },
    el("span", { class: "note sp", text: st.enabled ? `API key ${st.key_hint} · ${st.used_today} of ${st.daily_limit} today` : "No API key. It is set in the app: Suspension → Ask AI." }));
}

async function suspAskAi() {
  if (!suspAi.feel.trim() || suspAi.busy) return;
  suspAi.busy = true; suspAi.error = ""; suspAi.answer = null; renderSuspensionBody();
  try {
    const res = await fetch("/api/suspension/ask", { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ feel: suspAi.feel, setup: suspState }) });
    const body = await res.json().catch(() => ({}));
    if (res.ok) suspAi.answer = body; else suspAi.error = (typeof body.detail === "string" && body.detail) || `Error ${res.status}`;
  } catch (e) { suspAi.error = "The phone did not answer."; }
  suspAi.busy = false; renderSuspensionBody();
}

const SUSP_FEELS = ["More support and pop on jumps", "Plusher over roots and chatter", "More rear traction on loose climbs",
  "Less brake dive on steeps", "Calmer at high speed in rough terrain"];

const SUSP_LOCAL = "avinox-suspension-local";
let suspState = null;
let suspSaveTimer = null;
let suspSyncNote = "";

function suspDefault() {
  return {
    weight_lbs: 180, style: "balanced", wheel: "29",
    fork: { psi: 94, hsc: 5, lsc: 10, hsr: 4, lsr: 6 }, shock: { psi: 195, lsc: 5, lsr: 6, lever: "OPEN" },
    active_profile: "custom", profiles: [],
  };
}

async function loadSuspensionData() {
  let note = "The phone did not answer: changes are kept in this browser only";
  try {
    const res = await fetch("/api/suspension");
    if (res.status === 401) { location.href = "/login"; return; }
    if (res.ok) { suspState = await res.json(); suspSyncNote = ""; }
    else note = `The phone answered HTTP ${res.status}: changes are kept in this browser only`;
  } catch (e) { /* offline: fall back below */ }
  if (!suspState) {
    try { suspState = JSON.parse(localStorage.getItem(SUSP_LOCAL)); } catch (e) { suspState = null; }
    suspSyncNote = note;
  }
  if (!suspState) suspState = suspDefault();
  suspState.profiles = suspState.profiles || [];
  // Same rule as the phone: no saved choice means the first profile; the old
  // "Working Setup" name means no profile.
  if (!suspState.active_profile) suspState.active_profile = suspState.profiles[0]?.name || "custom";
  else if (suspState.active_profile === "Working Setup") suspState.active_profile = "custom";
}

/* Saves the working setup only; profiles are untouched unless the caller changed them. */
function saveSuspensionData() {
  try { localStorage.setItem(SUSP_LOCAL, JSON.stringify(suspState)); } catch (e) {}
  clearTimeout(suspSaveTimer);
  suspSaveTimer = setTimeout(async () => {
    let note = "The phone did not answer: changes are kept in this browser only";
    try {
      const res = await fetch("/api/suspension", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(suspState) });
      note = res.ok ? "" : `The phone answered HTTP ${res.status}: changes are kept in this browser only`;
    } catch (e) {}
    suspSyncNote = note;
    const n = document.getElementById("susp-sync");
    if (n) { n.textContent = suspSyncNote || "Saved on the phone on each change"; n.classList.toggle("warn", !!suspSyncNote); }
  }, 600);
}

const suspActive = () => suspState.profiles.find((p) => p.name === suspState.active_profile) || null;
const suspGet = (s, id) => s[SUSP_ADJ[id].side][SUSP_ADJ[id].key];

function suspChanges() {
  const p = suspActive();
  if (!p) return [];
  const out = [];
  if (suspState.fork.psi !== p.fork.psi) out.push(["Fork air", p.fork.psi, suspState.fork.psi, " psi"]);
  for (const id of Object.keys(SUSP_ADJ)) {
    const a = SUSP_ADJ[id], now = suspGet(suspState, id), was = suspGet(p, id);
    if (now !== was) out.push([`${a.side === "fork" ? "Fork" : "Shock"} ${a.short}`, was, now, ""]);
  }
  if (suspState.shock.psi !== p.shock.psi) out.push(["Shock air", p.shock.psi, suspState.shock.psi, " psi"]);
  return out;
}

function suspSnapshot(name) {
  return { name, weight_lbs: suspState.weight_lbs, style: suspState.style, wheel: suspState.wheel, fork: { ...suspState.fork }, shock: { ...suspState.shock } };
}

function suspModal(build) {
  // Focus moves into the dialog, Tab stays inside it, and closing returns
  // focus to the control that opened it.
  const opener = document.activeElement;
  const focusables = () => [...box.querySelectorAll('button, [href], input, select, textarea, [tabindex]:not([tabindex="-1"])')]
    .filter((n) => !n.disabled && n.offsetParent !== null);
  const close = () => {
    overlay.remove(); document.removeEventListener("keydown", keys); renderSuspensionBody();
    const again = opener?.id ? document.getElementById(opener.id) : null;
    (again || (opener?.isConnected ? opener : null))?.focus();
  };
  const keys = (e) => {
    if (e.key === "Escape") { close(); return; }
    if (e.key !== "Tab") return;
    const f = focusables(); if (!f.length) return;
    const first = f[0], last = f[f.length - 1];
    if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
    else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
  };
  const box = el("div", { class: "susp-modal card", role: "dialog", "aria-modal": "true" });
  // The editors pass optional parts as null; the DOM would print those as the text "null".
  const fill = box.replaceChildren.bind(box);
  box.replaceChildren = (...kids) => fill(...kids.filter((k) => k != null));
  const overlay = el("div", { class: "susp-overlay", onclick: (e) => { if (e.target === overlay) close(); } }, box);
  document.addEventListener("keydown", keys);
  document.body.append(overlay);
  build(box, close);
  const h = box.querySelector("h2");
  if (h) { h.id ||= "susp-modal-title"; box.setAttribute("aria-labelledby", h.id); }
  (focusables()[0] || box).focus();
  return close;
}

/* Line icons in the nav's style (1.8 stroke, round caps). label = spoken name, or none. */
const ICONS = {
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  turn: '<path d="M20 12a8 8 0 1 1-2.34-5.66"/><path d="M20 4v4.5h-4.5"/>',
  trash: '<path d="M4 7h16M10 11v6M14 11v6M6 7l1 12.5h10L18 7M9 7V4.5h6V7"/>',
  close: '<path d="M6 6l12 12M18 6L6 18"/>',
};
function icon(name, label) {
  const s = el("span", { class: "ico" });
  s.innerHTML = `<svg viewBox="0 0 24 24" ${label ? `role="img" aria-label="${label}"` : 'aria-hidden="true"'}>${ICONS[name]}</svg>`;
  return s;
}

/* Changes several dials at once with a way back: the toast's Undo puts the
   fork and shock settings back as they were and saves that. */
function suspUndoable(what, change) {
  const before = { fork: { ...suspState.fork }, shock: { ...suspState.shock } };
  change();
  saveSuspensionData(); renderSuspensionBody();
  showToast(what, "Undo", () => {
    suspState.fork = before.fork; suspState.shock = before.shock;
    saveSuspensionData(); renderSuspensionBody();
  });
}

function suspHint(text, ok) {
  return el("div", { class: `susp-hint ${ok ? "ok" : ""}` }, el("span", { class: "susp-hint-ico", "aria-hidden": "true" }, icon(ok ? "check" : "turn")), el("span", { text }));
}

function openDialEditor(id) {
  suspModal((box, close) => {
    let cur = id;
    const draw = () => {
      const a = SUSP_ADJ[cur], p = suspActive(), v = suspGet(suspState, cur), pv = p ? suspGet(p, cur) : null;
      const set = (x) => { suspState[a.side][a.key] = Math.max(0, Math.min(a.max, x)); saveSuspensionData(); draw(); };
      const title = a.partner ? `Fork ${a.key.endsWith("c") ? "compression" : "rebound"}` : `Shock ${a.key === "lsc" ? "compression (LSC)" : "rebound (LSR)"}`;
      let dialHtml;
      if (a.partner) {
        const o = a.part === "outer ring" ? cur : a.partner, i = a.part === "inner knob" ? cur : a.partner;
        const O = SUSP_ADJ[o], I = SUSP_ADJ[i];
        dialHtml = SuspDial.pair({ size: 330, hue: O.hue, innerHue: I.hue, outer: suspGet(suspState, o), outerMax: O.max, outerProfile: p ? suspGet(p, o) : null,
          inner: suspGet(suspState, i), innerMax: I.max, innerProfile: p ? suspGet(p, i) : null, focus: cur === o ? "outer" : "inner", arrows: [a.out, a.in] });
      } else {
        dialHtml = SuspDial.single({ size: 330, max: a.max, value: v, profile: pv, hue: a.hue, arrows: [a.out, a.in] });
      }
      const dialWrap = el("div", { class: "susp-bigdial" });
      dialWrap.innerHTML = dialHtml;
      const dial = dialWrap.firstElementChild;
      const hadFocus = document.activeElement?.id === "susp-dial";
      dial.id = "susp-dial";
      dial.setAttribute("aria-label", `${title}, ${a.part}`);
      SuspDial.turnable(dial, a.max, () => suspGet(suspState, cur), set);
      if (hadFocus) queueMicrotask(() => dial.focus());

      let hint;
      if (pv == null) hint = suspHint(`Clockwise ↻ turns it in (${a.in}). Counter-clockwise ↺ turns it out (${a.out}).`, false);
      else if (v === pv) hint = suspHint(`Matches "${p.name}".`, true);
      else { const n = Math.abs(v - pv); hint = suspHint(`To match "${p.name}", turn the ${a.part} ${n} ${n === 1 ? "click" : "clicks"} ${pv < v ? "clockwise" : "counter-clockwise"} to ${pv}.`, false); }

      box.replaceChildren(
        el("div", { class: "susp-modal-head" }, el("div", {}, el("h2", { text: title }), el("p", { class: "note", text: a.where })),
          el("button", { type: "button", class: "susp-x", "aria-label": "Close", onclick: close }, icon("close"))),
        a.partner ? (() => {
          const o = a.part === "outer ring" ? cur : a.partner, i = a.part === "inner knob" ? cur : a.partner;
          return el("div", { class: "susp-seg" },
            el("button", { type: "button", class: cur === o ? "on" : "", text: `${SUSP_ADJ[o].short} · outer ring`, onclick: () => { cur = o; draw(); } }),
            el("button", { type: "button", class: cur === i ? "on" : "", text: `${SUSP_ADJ[i].short} · inner knob`, onclick: () => { cur = i; draw(); } }));
        })() : null,
        dialWrap,
        el("p", { class: "note susp-center", text: a.what }),
        el("div", { class: "susp-steps" },
          el("button", { type: "button", class: "susp-step", onclick: () => set(v - 1) }, el("b", { text: "↻ 1 click in" }), el("small", { text: a.in })),
          el("div", { class: "susp-count" }, el("b", { text: String(v) }), el("small", { text: `of ${a.max} out` })),
          el("button", { type: "button", class: "susp-step", onclick: () => set(v + 1) }, el("b", { text: "1 click out ↺" }), el("small", { text: a.out }))),
        hint,
        el("div", { class: "susp-actions" },
          el("button", { type: "button", class: "susp-btn ghost", disabled: pv == null || pv === v, text: pv != null ? `Reset to ${pv}` : "Reset", onclick: () => set(pv) }),
          el("button", { type: "button", class: "susp-btn", text: "Done", onclick: close })),
      );
    };
    draw();
  });
}

function openAirEditor(side) {
  suspModal((box, close) => {
    const fork = side === "fork", step = fork ? 1 : 5, lo = fork ? 50 : 100, hi = fork ? 130 : 320;
    const draw = () => {
      const p = suspActive(), v = suspState[side].psi, pv = p ? p[side].psi : null;
      const set = (x) => { suspState[side].psi = Math.max(lo, Math.min(hi, x)); saveSuspensionData(); draw(); };
      box.replaceChildren(
        el("div", { class: "susp-modal-head" }, el("div", {}, el("h2", { text: fork ? "Fork air" : "Shock air" }),
          el("p", { class: "note", text: fork ? "Schrader valve under the orange cap, top of the left leg" : "Schrader valve on the EVOL air can" })),
          el("button", { type: "button", class: "susp-x", "aria-label": "Close", onclick: close }, icon("close"))),
        el("div", { class: "susp-steps", style: "margin-top:18px" },
          el("button", { type: "button", class: "susp-step", onclick: () => set(v - step) }, el("b", { text: `− ${step}` }), el("small", { text: "softer" })),
          el("div", { class: "susp-count air" }, el("b", { text: String(v) }), el("small", { text: "psi" })),
          el("button", { type: "button", class: "susp-step", onclick: () => set(v + step) }, el("b", { text: `+ ${step}` }), el("small", { text: "firmer" }))),
        el("p", { text: fork ? "Target sag 17.5%, about 1.10\" (28 mm) of stanchion." : "Target sag 28.5%, about 0.62\" (15.7 mm) of shaft." }),
        el("p", { class: "note", text: "After adding air, compress it about 25% of travel 10 times to equalize the chambers, then check again." }),
        pv == null ? null : v === pv ? suspHint(`Matches "${p.name}".`, true)
          : suspHint(`To match "${p.name}", ${pv > v ? "add" : "let out"} ${Math.abs(pv - v)} psi to reach ${pv}.`, false),
        el("div", { class: "susp-actions" },
          el("button", { type: "button", class: "susp-btn ghost", disabled: pv == null || pv === v, text: pv != null ? `Reset to ${pv}` : "Reset", onclick: () => set(pv) }),
          el("button", { type: "button", class: "susp-btn", text: "Done", onclick: close })),
      );
    };
    draw();
  });
}

function openProfiles() {
  suspModal((box, close) => {
    const draw = () => {
      const changes = suspChanges(), active = suspActive();
      const rowFor = (p) => {
        const on = active && p.name === active.name;
        return el("div", { class: `susp-prof ${on ? "on" : ""}` },
          el("button", { type: "button", class: "susp-prof-main", onclick: () => {
            if (changes.length && !on && !confirm(`${changes.length} unsaved ${changes.length === 1 ? "change" : "changes"} to "${active.name}" will be lost. Load "${p.name}"?`)) return;
            Object.assign(suspState, { weight_lbs: p.weight_lbs, style: p.style, wheel: p.wheel, fork: { ...p.fork }, shock: { ...p.shock, lever: suspState.shock.lever }, active_profile: p.name });
            saveSuspensionData(); close();
          } },
            el("b", {}, p.name, on ? icon("check", "in use") : null),
            el("span", { class: "mono note", text: `Fork ${p.fork.psi} psi · ${p.fork.hsc}/${p.fork.lsc}/${p.fork.hsr}/${p.fork.lsr}  ·  Shock ${p.shock.psi} psi · ${p.shock.lsc}/${p.shock.lsr}` })),
          el("button", { type: "button", class: "susp-x", "aria-label": `Delete ${p.name}`, onclick: () => {
            if (!confirm(`Delete "${p.name}"? It is removed for the phone and this page.`)) return;
            suspState.profiles = suspState.profiles.filter((x) => x.name !== p.name);
            if (suspState.active_profile === p.name) suspState.active_profile = "custom";
            saveSuspensionData(); draw();
          } }, icon("trash")));
      };
      box.replaceChildren(
        el("div", { class: "susp-modal-head" }, el("h2", { text: "Profiles" }),
          el("button", { type: "button", class: "susp-x", "aria-label": "Close", onclick: close }, icon("close"))),
        active && changes.length ? el("div", { class: "susp-unsaved" },
          el("b", { text: `${changes.length} unsaved ${changes.length === 1 ? "change" : "changes"} from "${active.name}"` }),
          ...changes.map(([l, a, b, u]) => el("div", { class: "mono", text: `${l}: ${a} → ${b}${u}` })),
          el("button", { type: "button", class: "susp-btn", text: `Save to "${active.name}"`, onclick: () => {
            const i = suspState.profiles.findIndex((x) => x.name === active.name);
            suspState.profiles[i] = suspSnapshot(active.name); saveSuspensionData(); draw();
          } })) : null,
        el("div", { class: "susp-prof-list" }, ...suspState.profiles.map(rowFor)),
        el("div", { class: "susp-actions" },
          el("button", { type: "button", class: "susp-btn ghost", text: "Save as new…", onclick: () => {
            const name = (prompt("Name this profile (e.g. Moab slickrock):") || "").trim();
            if (!name) return;
            const i = suspState.profiles.findIndex((x) => x.name.toLowerCase() === name.toLowerCase());
            if (i >= 0) suspState.profiles[i] = suspSnapshot(suspState.profiles[i].name); else suspState.profiles.push(suspSnapshot(name));
            suspState.active_profile = i >= 0 ? suspState.profiles[i].name : name;
            saveSuspensionData(); draw();
          } }),
          el("button", { type: "button", class: "susp-btn ghost", disabled: !active, text: "No profile", onclick: () => { suspState.active_profile = "custom"; saveSuspensionData(); draw(); } }),
          el("button", { type: "button", class: "susp-btn ghost", disabled: suspState.profiles.length < 1, text: "Compare", onclick: () => compareView() })),
        el("p", { class: "note", text: "Fork values read HSC/LSC/HSR/LSR, shock LSC/LSR, in clicks out from closed." }),
      );
    };
    const compareView = () => {
      const opts = [{ ...suspSnapshot("Current dials") }, ...suspState.profiles];
      const selA = el("select", { class: "susp-select" }, ...opts.map((p, i) => el("option", { value: i, text: p.name })));
      const selB = el("select", { class: "susp-select" }, ...opts.map((p, i) => el("option", { value: i, text: p.name })));
      selB.value = opts.length > 1 ? "1" : "0";
      const tbody = el("tbody");
      const upd = () => {
        const A = opts[+selA.value], B = opts[+selB.value];
        const rows = [["Fork air", A.fork.psi, B.fork.psi, 1], ["Fork HSC", A.fork.hsc, B.fork.hsc, 0, "fork_hsc"], ["Fork LSC", A.fork.lsc, B.fork.lsc, 0, "fork_lsc"],
          ["Fork HSR", A.fork.hsr, B.fork.hsr, 0, "fork_hsr"], ["Fork LSR", A.fork.lsr, B.fork.lsr, 0, "fork_lsr"], ["Shock air", A.shock.psi, B.shock.psi, 1],
          ["Shock LSC", A.shock.lsc, B.shock.lsc, 0, "shock_lsc"], ["Shock LSR", A.shock.lsr, B.shock.lsr, 0, "shock_lsr"]];
        tbody.replaceChildren(...rows.map(([l, a, b, psi, id]) => {
          const d = b - a;
          const w = d === 0 ? "same" : psi ? `${d > 0 ? "+" : ""}${d} psi` : d > 0 ? `${d} ${SUSP_ADJ[id].out}` : `${-d} ${SUSP_ADJ[id].in}`;
          return el("tr", {}, el("td", { text: l }), el("td", { class: "mono", text: String(a) }), el("td", { class: "mono", text: String(b) }),
            el("td", { class: d ? "susp-amber" : "note", text: w }));
        }));
      };
      selA.onchange = upd; selB.onchange = upd; upd();
      box.replaceChildren(
        el("div", { class: "susp-modal-head" }, el("h2", { text: "Compare setups" }),
          el("button", { type: "button", class: "susp-x", "aria-label": "Back", onclick: draw }, icon("close"))),
        el("div", { class: "susp-two" }, el("label", {}, el("span", { class: "note", text: "A" }), selA), el("label", {}, el("span", { class: "note", text: "B" }), selB)),
        el("table", { class: "susp-table" }, el("thead", {}, el("tr", {}, el("th", { text: "Setting" }), el("th", { text: "A" }), el("th", { text: "B" }), el("th", { text: "B vs A" }))), tbody),
        el("p", { class: "note", text: "Clicks are counted out from closed: more clicks is softer for compression and faster for rebound." }),
        el("button", { type: "button", class: "susp-btn", text: "Back to profiles", onclick: draw }),
      );
    };
    draw();
  });
}

let suspRoot = null;

function renderSuspensionBody() {
  if (!suspRoot) return;
  const s = suspState, p = suspActive(), changes = suspChanges();
  const changedAdj = (...ids) => ids.filter((id) => p && suspGet(s, id) !== suspGet(p, id));
  const badgeFor = (...ids) => {
    const c = changedAdj(...ids);
    if (!c.length) return null;
    if (c.length > 1) return `${c.length} changed`;
    const d = suspGet(s, c[0]) - suspGet(p, c[0]);
    return `${SUSP_ADJ[c[0]].short} ${d > 0 ? "+" : ""}${d}`;
  };
  const vals = (items) => el("div", { class: "susp-vals" }, ...items.map(([n, v, u, ch]) =>
    el("span", {}, el("span", { class: "note", text: n + " " }), el("b", { class: ch ? "susp-amber" : "", text: String(v) }), el("span", { class: "note", text: u }))));
  const tile = (label, badge, onclick, ...kids) => el(onclick ? "button" : "div", { type: onclick ? "button" : null, class: "susp-tile", onclick },
    el("span", { class: "susp-tile-label", text: label }), badge ? el("span", { class: "susp-badge", text: badge }) : null, ...kids);
  const svgNode = (html) => { const d = el("div", { class: "susp-dialwrap" }); d.innerHTML = html; return d; };
  const view = (t) => el("div", { class: "susp-view", text: t });

  // Header: profile pill
  const pill = el("button", { type: "button", class: `susp-pill ${!p ? "none" : changes.length ? "mod" : "ok"}`, onclick: openProfiles,
    text: `${p ? p.name : "No profile"}${changes.length ? ` • ${changes.length} unsaved` : " ▾"}` });

  // Rider (inline on the web: there is room)
  const base = calculateSuspBaseline(s.weight_lbs, s.style, s.wheel);
  const wv = el("b", { class: "mono", text: `${s.weight_lbs} lb` });
  const rider = el("section", { class: "card susp-rider" },
    el("div", { class: "susp-row" }, el("h2", { text: "Rider and bike" }), el("span", { class: "sp" }), wv),
    el("input", { type: "range", min: "120", max: "260", step: "1", value: String(s.weight_lbs), "aria-label": "Weight with gear",
      oninput: (e) => { s.weight_lbs = +e.target.value; wv.textContent = `${s.weight_lbs} lb`; saveSuspensionData(); },
      onchange: () => renderSuspensionBody() }),
    el("div", { class: "susp-two" },
      el("label", {}, el("span", { class: "note", text: "Riding style" }),
        el("select", { class: "susp-select", onchange: (e) => { s.style = e.target.value; saveSuspensionData(); renderSuspensionBody(); } },
          ...[["balanced", "Balanced"], ["plush", "Plush"], ["enduro", "Enduro"], ["park", "Bike park"]].map(([k, t]) => el("option", { value: k, text: t, selected: s.style === k })))),
      el("label", {}, el("span", { class: "note", text: "Rear wheel" }),
        el("select", { class: "susp-select", onchange: (e) => { s.wheel = e.target.value; saveSuspensionData(); renderSuspensionBody(); } },
          el("option", { value: "29", text: "29\" (stock)", selected: s.wheel === "29" }), el("option", { value: "mullet", text: "27.5\" mullet", selected: s.wheel === "mullet" })))),
    el("div", { class: "susp-row" },
      el("span", { class: "note sp", text: `Suggested start: fork ${base.fork.psi} psi, ${base.fork.hsc}/${base.fork.lsc}/${base.fork.hsr}/${base.fork.lsr} · shock ${base.shock.psi} psi, ${base.shock.lsc}/${base.shock.lsr}.` }),
      el("button", { type: "button", class: "susp-btn ghost", text: "Set dials to suggested start", onclick: () => suspUndoable("Dials set to the suggested start", () => {
        s.fork = { ...base.fork }; s.shock = { ...base.shock, lever: s.shock.lever };
      }) })),
    s.wheel === "mullet" ? el("p", { class: "susp-amber", text: "Also set the wheel size in Avinox Ride." }) : null,
  );

  const isCh = (id) => changedAdj(id).length > 0;
  const fork = el("section", { class: "card" },
    el("div", { class: "susp-row" }, el("h2", { text: "Fork" }), el("span", { class: "note", text: "FOX 36 Factory GRIP X2, 160 mm, sag 17.5% (1.10\")" })),
    view("Top of the fork legs, looking down from the saddle"),
    el("div", { class: "susp-tiles" },
      tile("Left leg: air", p && s.fork.psi !== p.fork.psi ? `${s.fork.psi - p.fork.psi > 0 ? "+" : ""}${s.fork.psi - p.fork.psi} psi` : null, () => openAirEditor("fork"),
        svgNode(SuspDial.airCap(130)), vals([["Air", s.fork.psi, " psi", p && s.fork.psi !== p.fork.psi]])),
      tile("Right leg: compression", badgeFor("fork_hsc", "fork_lsc"), () => openDialEditor("fork_lsc"),
        svgNode(SuspDial.pair({ size: 130, hue: "blue", innerHue: "black", outer: s.fork.hsc, outerMax: 8, inner: s.fork.lsc, innerMax: 16,
          outerProfile: p?.fork.hsc, innerProfile: p?.fork.lsc, nums: false })),
        vals([["HSC", s.fork.hsc, "/8", isCh("fork_hsc")], ["LSC", s.fork.lsc, "/16", isCh("fork_lsc")]])),
    ),
    view("Bottom of the right leg, looking up from below"),
    el("div", { class: "susp-tiles" },
      tile("Rebound", badgeFor("fork_hsr", "fork_lsr"), () => openDialEditor("fork_lsr"),
        svgNode(SuspDial.pair({ size: 130, hue: "red", outer: s.fork.hsr, outerMax: 8, inner: s.fork.lsr, innerMax: 16,
          outerProfile: p?.fork.hsr, innerProfile: p?.fork.lsr, nums: false })),
        vals([["HSR", s.fork.hsr, "/8", isCh("fork_hsr")], ["LSR", s.fork.lsr, "/16", isCh("fork_lsr")]])),
      el("div", { class: "susp-tile susp-legend" }, ...["Outer ring = high speed", "Inner knob = low speed", "0 = turned fully clockwise", "Count clicks out ↺"].map((t) => el("span", { class: "note", text: t }))),
    ),
  );

  const lever = el("div", { class: "susp-lever" }, ...["OPEN", "FIRM"].map((v) =>
    el("button", { type: "button", class: s.shock.lever === v ? `on ${v.toLowerCase()}` : "", text: v, onclick: (e) => { e.stopPropagation(); s.shock.lever = v; saveSuspensionData(); renderSuspensionBody(); } })));
  const shockDial = (id) => {
    const a = SUSP_ADJ[id];
    return el("button", { type: "button", class: "susp-mini", onclick: () => openDialEditor(id) },
      svgNode(SuspDial.single({ size: 92, max: a.max, value: suspGet(s, id), profile: p ? suspGet(p, id) : null, hue: a.hue, nums: false })),
      vals([[a.short, suspGet(s, id), `/${a.max}`, isCh(id)]]));
  };
  const shock = el("section", { class: "card" },
    el("div", { class: "susp-row" }, el("h2", { text: "Shock" }), el("span", { class: "note", text: "FOX Float X Factory EVOL, 185×55, sag 28.5% (0.62\")" })),
    el("div", { class: "susp-tiles" },
      el("div", { class: "susp-tile" },
        el("span", { class: "susp-tile-label", text: "Air" }),
        p && s.shock.psi !== p.shock.psi ? el("span", { class: "susp-badge", text: `${s.shock.psi - p.shock.psi > 0 ? "+" : ""}${s.shock.psi - p.shock.psi} psi` }) : null,
        el("button", { type: "button", class: "susp-airbig", onclick: () => openAirEditor("shock") },
          el("b", { class: p && s.shock.psi !== p.shock.psi ? "susp-amber" : "", text: String(s.shock.psi) }), el("span", { class: "note", text: " psi" })),
        el("span", { class: "note", text: "Climb switch" }), lever),
      el("div", { class: "susp-tile" }, el("span", { class: "susp-tile-label", text: "Dials" }),
        badgeFor("shock_lsc", "shock_lsr") ? el("span", { class: "susp-badge", text: badgeFor("shock_lsc", "shock_lsr") }) : null,
        el("div", { class: "susp-minis" }, shockDial("shock_lsc"), shockDial("shock_lsr"))),
    ),
  );

  // Diagnose
  const remedy = el("div", { class: "susp-remedy", hidden: true });
  const diag = el("section", { class: "card" },
    el("div", { class: "susp-row" }, el("h2", { text: "Symptoms" }), el("span", { class: "note", text: "Pick a symptom to apply a change to the dials." })),
    el("select", { class: "susp-select", onchange: (e) => {
      const sym = SUSP_SYMPTOMS[+e.target.value];
      if (!sym) { remedy.hidden = true; return; }
      remedy.hidden = false;
      remedy.replaceChildren(el("b", { text: sym.summary }), el("p", { text: sym.remedy }),
        el("button", { type: "button", class: "susp-btn", text: `Apply: ${sym.action}`, onclick: () => suspUndoable(`Applied: ${sym.action}`, () => sym.apply(s)) }));
    } }, el("option", { value: "", text: "What does it feel like?" }), ...SUSP_SYMPTOMS.map((x, i) => el("option", { value: i, text: x.name }))),
    remedy,
  );


  // Sag: enter the measured sag, see it against the target and the air to fix it.
  const sagRow = (side) => {
    const c = SUSP_SAG[side], r = suspSagRead(s, side);
    const input = el("input", { type: "number", class: "susp-select susp-sag-in", min: "0", max: String(c.stroke), step: String(c.mmStep),
      value: r ? String(r.mm) : "", placeholder: "mm", "aria-label": `${c.label} sag in mm`,
      onchange: (e) => {
        const mm = parseFloat(e.target.value);
        s.sag = s.sag || {};
        if (mm > 0) s.sag[side] = { mm, psi: s[side].psi, at: new Date().toISOString().slice(0, 10) };
        else delete s.sag[side];
        saveSuspensionData(); renderSuspensionBody();
      } });
    const targetMm = c.stroke * c.target / 100;
    let hint = null;
    if (r && r.stale) hint = suspHint(`Measured at ${r.measuredPsi} psi; the air is now ${s[side].psi} psi.`, false);
    else if (r && r.ok) hint = suspHint(`${r.pct.toFixed(1)}% is on target.`, true);
    else if (r) {
      const d = r.suggest - s[side].psi;
      hint = el("div", { class: "susp-hint" }, el("span", { class: "susp-hint-ico", "aria-hidden": "true" }, icon("turn")),
        el("span", { class: "sp", text: `${r.pct > c.target ? "Sag above target" : "Sag below target"}. About ${r.suggest} psi (${d > 0 ? "+" : ""}${d}).` }),
        d ? el("button", { type: "button", class: "susp-btn", text: `Set ${r.suggest} psi`, onclick: () => { s[side].psi = r.suggest; saveSuspensionData(); renderSuspensionBody(); } }) : null);
    }
    return el("div", { class: "susp-sag" },
      el("div", { class: "susp-row" },
        el("b", { text: c.label }), el("span", { class: "note sp", text: `target ${c.target}% = ${targetMm.toFixed(1)} mm (${(targetMm / 25.4).toFixed(2)}") of ${c.what}` })),
      el("div", { class: "susp-row" }, input, el("span", { class: "note", text: "mm" }),
        r ? el("b", { class: `mono ${r.ok ? "" : "susp-amber"}`, text: `${r.pct.toFixed(1)}%` }) : el("span", { class: "note", text: "not measured" }),
        r ? el("span", { class: "note", text: `${(r.mm / 25.4).toFixed(2)}" · at ${r.measuredPsi} psi${r.at ? ` · ${r.at}` : ""}` }) : null),
      hint,
      el("details", { class: "note" }, el("summary", { text: "How to measure" }), el("p", { text: c.how })));
  };
  const sag = el("section", { class: "card" },
    el("div", { class: "susp-row" }, el("h2", { text: "Sag" }), el("span", { class: "note", text: "Set air first, then damping." })),
    sagRow("fork"), sagRow("shock"));

  // Ask AI: describe a feel, get small changes to apply.
  const ai = suspAi, ans = ai.answer;
  const ta = el("textarea", { class: "susp-select susp-ai-in", rows: "3", placeholder: "e.g. The rear feels dead on jumps and I want more pop, but keep it grippy on roots.",
    oninput: (e) => { ai.feel = e.target.value; askBtn.disabled = aiOff || ai.busy || !ai.feel.trim(); } });
  ta.value = ai.feel;
  const aiOff = ai.status && !ai.status.enabled;
  const askBtn = el("button", { type: "button", class: "susp-btn", disabled: aiOff || ai.busy || !ai.feel.trim(), text: ai.busy ? "Thinking…" : "Ask AI", onclick: suspAskAi });
  let result = null;
  if (ai.error) result = el("p", { class: "susp-amber", text: ai.error });
  else if (ans) {
    const live = ans.changes.filter((c) => s[c.side][c.key] !== c.to);
    result = el("div", { class: "susp-remedy" },
      el("p", { text: ans.summary }),
      ans.changes.length ? el("div", { class: "susp-ai-list" }, ...ans.changes.map((c) => {
        const done = s[c.side][c.key] === c.to;
        return el("div", { class: `susp-ai-row ${done ? "done" : ""}` },
          el("div", { class: "susp-row" }, el("b", { text: c.label }),
            el("span", { class: "mono", text: `${c.from} → ${c.to}${c.unit === "psi" ? " psi" : ""}` }),
            el("span", { class: "note sp", text: done ? "applied" : suspTurnWords(c.setting, c.from, c.to) })),
          el("span", { class: "note", text: c.why }));
      })) : el("p", { class: "note", text: "No dial changes suggested." }),
      ans.notes && ans.notes.length ? el("ul", { class: "note susp-ai-notes" }, ...ans.notes.map((n) => el("li", { text: n }))) : null,
      el("div", { class: "susp-actions" },
        el("button", { type: "button", class: "susp-btn", disabled: !live.length, text: live.length ? `Apply ${live.length} ${live.length === 1 ? "change" : "changes"}` : "Applied",
          onclick: () => suspUndoable(`Applied ${live.length} ${live.length === 1 ? "change" : "changes"}`, () => { live.forEach((c) => { s[c.side][c.key] = c.to; }); }) }),
        el("button", { type: "button", class: "susp-btn ghost", text: "Clear", onclick: () => { ai.answer = null; renderSuspensionBody(); } })),
      el("p", { class: "note", text: "Applies to the dials here." }));
  }
  const aiCard = el("section", { class: "card" },
    el("div", { class: "susp-row" }, el("h2", { text: "Ask AI" }), el("span", { class: "note", text: "Describe how the bike should feel; get suggested dial changes." })),
    el("div", { class: "susp-chips" }, ...SUSP_FEELS.map((f) => el("button", { type: "button", class: "susp-chip", text: f,
      onclick: () => { ai.feel = f; renderSuspensionBody(); } }))),
    ta,
    el("div", { class: "susp-row" }, el("span", { class: "note sp", text: aiOff ? "Off until a key is added in the app." : "Uses the sag readings and current dials." }), askBtn),
    result,
    suspKeyRow(ai));

  suspRoot.replaceChildren(
    el("div", { class: "susp-head" }, el("div", {}, el("p", { class: "note", style: "margin:0", text: `${suspState.fork?.model || "FOX 36 GRIP X2"} fork, ${suspState.shock?.model || "FOX Float X"} shock. Clicks are counted out from fully closed.` })), pill),
    el("div", { class: "susp-grid" }, el("div", { class: "susp-col" }, fork, sag), el("div", { class: "susp-col" }, shock, rider, diag, aiCard)),
    el("p", { id: "susp-sync", class: `note susp-center ${suspSyncNote ? "warn" : ""}`, text: suspSyncNote || "Saved on the phone on each change" }),
  );
}

async function renderSuspension() {
  await loadSuspensionData();
  try { const r = await fetch("/api/suspension/ask"); if (r.ok) suspAi.status = await r.json(); } catch (e) {}
  suspRoot = el("div", { class: "susp" });
  view.replaceChildren(suspRoot);
  renderSuspensionBody();
}
