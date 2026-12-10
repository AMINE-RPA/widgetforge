// Moteur de rendu web des widgets WidgetForge (même format widget.json que l'app Android).
(function () {
  "use strict";

  const LS = window.localStorage;
  const state = {
    weather: null,
    location: JSON.parse(LS.getItem("wf.location") || "null") || { name: "Paris", detail: "Île-de-France, France", lat: 48.8566, lon: 2.3522 },
    battery: 80,
  };

  // ---------- Couleurs ----------
  // ---------- Mode jour / nuit : une couleur « jour|nuit » prend sa seconde valeur la nuit ----------
  function displayMode() { return localStorage.getItem("wf.mode") || "auto"; }
  function isNight() {
    const m = displayMode();
    if (m === "day") return false;
    if (m === "night") return true;
    const d = new Date(), now = d.getHours() * 60 + d.getMinutes();
    const [r, s] = sunTimes();
    return now < r || now >= s;
  }
  function setMode(m) { localStorage.setItem("wf.mode", m); }

  function color(s, fallback) {
    if (!s) return fallback;
    s = s.trim();
    if (s.includes("|")) { const p = s.split("|"); s = (isNight() ? p[1] : p[0]).trim(); }
    if (/^#[0-9a-f]{8}$/i.test(s)) {
      const a = parseInt(s.slice(1, 3), 16) / 255;
      return `rgba(${parseInt(s.slice(3, 5), 16)},${parseInt(s.slice(5, 7), 16)},${parseInt(s.slice(7, 9), 16)},${a.toFixed(3)})`;
    }
    if (/^#[0-9a-f]{6}$/i.test(s)) return s;
    return fallback;
  }

  // Réglages du flou, partagés par tous les widgets (comme les Réglages de l'app).
  function blurSettings() {
    const o = parseInt(localStorage.getItem("wf.opacity") ?? "20", 10);
    const s = parseInt(localStorage.getItem("wf.blur") ?? "5", 10);
    return { opacity: isNaN(o) ? 20 : o, strength: isNaN(s) ? 5 : s };
  }

  function applyGlass(root, spec) {
    root.style.background = background(spec.background);
    const px = blurSettings().strength * 6;
    root.style.backdropFilter = root.style.webkitBackdropFilter = `blur(${px}px)`;
  }

  function setBlur(opacity, strength) {
    if (opacity != null) localStorage.setItem("wf.opacity", opacity);
    if (strength != null) localStorage.setItem("wf.blur", strength);
    document.querySelectorAll(".wf-glass").forEach((el) => el.__spec && applyGlass(el, el.__spec));
  }

  function background(bg) {
    if (!bg || bg.type === "none") return "transparent";
    if (bg.type === "glass") {
      // Flou + voile : couleurs du widget à l'opacité choisie (comme dans l'app).
      const a = (blurSettings().opacity / 100).toFixed(3);
      const cols = (bg.colors && bg.colors.length ? bg.colors : bg.color ? [bg.color] : ["#FFFFFF"]).map((c) => {
        const m = /^#(?:[0-9a-f]{2})?([0-9a-f]{6})$/i.exec((c || "").trim());
        const h = m ? m[1] : "FFFFFF";
        return `rgba(${parseInt(h.slice(0, 2), 16)},${parseInt(h.slice(2, 4), 16)},${parseInt(h.slice(4, 6), 16)},${a})`;
      });
      if (cols.length === 1) cols.push(cols[0]);
      return `linear-gradient(${bg.angle ?? 180}deg, ${cols.join(", ")})`;
    }
    if (bg.type === "gradient" && bg.colors && bg.colors.length > 1) {
      return `linear-gradient(${bg.angle ?? 135}deg, ${bg.colors.map((c) => color(c, "#000")).join(", ")})`;
    }
    const c = bg.type === "gradient" ? (bg.colors || [])[0] : bg.color;
    return color(c, "rgba(16,20,24,.9)");
  }

  // ---------- Dates (motifs Java : HH mm EEEE d MMMM…) ----------
  const LOCALE = "fr-FR";
  function formatDate(pattern, d) {
    const pad = (n) => String(n).padStart(2, "0");
    return pattern.replace(/'([^']*)'|EEEE|EEE|MMMM|MMM|MM|M|dd|d|HH|H|hh|h|mm|m|ss|s|yyyy|yy|a/g, (t, lit) => {
      if (lit !== undefined) return lit;
      switch (t) {
        case "EEEE": return d.toLocaleDateString(LOCALE, { weekday: "long" });
        case "EEE": return d.toLocaleDateString(LOCALE, { weekday: "short" });
        case "MMMM": return d.toLocaleDateString(LOCALE, { month: "long" });
        case "MMM": return d.toLocaleDateString(LOCALE, { month: "short" });
        case "MM": return pad(d.getMonth() + 1);
        case "M": return String(d.getMonth() + 1);
        case "dd": return pad(d.getDate());
        case "d": return String(d.getDate());
        case "HH": return pad(d.getHours());
        case "H": return String(d.getHours());
        case "hh": return pad(d.getHours() % 12 || 12);
        case "h": return String(d.getHours() % 12 || 12);
        case "mm": return pad(d.getMinutes());
        case "m": return String(d.getMinutes());
        case "ss": return pad(d.getSeconds());
        case "s": return String(d.getSeconds());
        case "yyyy": return String(d.getFullYear());
        case "yy": return String(d.getFullYear()).slice(2);
        case "a": return d.getHours() < 12 ? "AM" : "PM";
      }
      return t;
    });
  }

  // ---------- Données dynamiques ----------
  function dayOfYear(d) { return Math.floor((d - new Date(d.getFullYear(), 0, 0)) / 864e5); }
  function yearLen(d) { const y = d.getFullYear(); return (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0 ? 366 : 365; }

  function sunTimes() {
    const w = state.weather;
    return w ? [w.sunrise, w.sunset] : [390, 1170];
  }

  function progress(source, counter, max) {
    const d = new Date();
    const f = (d.getHours() * 3600 + d.getMinutes() * 60 + d.getSeconds()) / 86400;
    let v = 0;
    switch (source) {
      case "day": v = f; break;
      case "week": v = (((d.getDay() + 6) % 7) + f) / 7; break;
      case "month": v = (d.getDate() - 1 + f) / new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate(); break;
      case "year": v = (dayOfYear(d) - 1 + f) / yearLen(d); break;
      case "battery": v = state.battery / 100; break;
      case "counter": v = counter / Math.max(1, max || 10); break;
      case "halfday": v = ((d.getHours() % 12) * 60 + d.getMinutes()) / 720; break;
      case "hour": v = d.getMinutes() / 60; break;
      case "daylight": { const [r, s] = sunTimes(); v = (d.getHours() * 60 + d.getMinutes() - r) / Math.max(1, s - r); break; }
    }
    return Math.min(1, Math.max(0, v));
  }

  function daysUntil(arg) {
    const today = new Date(); today.setHours(0, 0, 0, 0);
    const p = arg.trim().split("-").map(Number);
    let t;
    if (p.length === 2) {
      t = new Date(today.getFullYear(), p[0] - 1, p[1]);
      if (t < today) t = new Date(today.getFullYear() + 1, p[0] - 1, p[1]);
    } else t = new Date(p[0], p[1] - 1, p[2]);
    return Math.round((t - today) / 864e5);
  }

  function greeting() {
    const h = new Date().getHours();
    return h >= 5 && h <= 11 ? "Bonjour" : h <= 17 && h >= 12 ? "Bon après-midi" : h >= 18 && h <= 22 ? "Bonsoir" : "Bonne nuit";
  }

  const ICONS = (c, day) => c === 0 ? (day ? "☀️" : "🌙") : c <= 2 ? (day ? "⛅" : "☁️") : c === 3 ? "☁️" : c === 45 || c === 48 ? "🌫️"
    : c >= 51 && c <= 57 ? "🌦️" : c >= 61 && c <= 67 ? "🌧️" : (c >= 71 && c <= 77) || c === 85 || c === 86 ? "🌨️"
    : c >= 80 && c <= 82 ? "🌦️" : c >= 95 ? "⛈️" : "🌡️";
  const LABELS = (c, day) => c === 0 ? (day ? "Ensoleillé" : "Dégagé") : c <= 2 ? "Éclaircies" : c === 3 ? "Nuageux" : c === 45 || c === 48 ? "Brouillard"
    : c >= 51 && c <= 57 ? "Bruine" : c >= 61 && c <= 67 ? "Pluie" : (c >= 71 && c <= 77) || c === 85 || c === 86 ? "Neige"
    : c >= 80 && c <= 82 ? "Averses" : c >= 95 ? "Orage" : "—";

  const hhmm = (m) => `${String(Math.floor(m / 60)).padStart(2, "0")}:${String(m % 60).padStart(2, "0")}`;

  function expand(text, counter, upper) {
    const w = state.weather;
    const out = String(text || "").replace(/\{([A-Za-z%]+)(?::([^}]*))?\}/g, (all, key, arg) => {
      const d = new Date();
      switch (key) {
        case "counter": return String(counter);
        case "temp": return w ? String(Math.round(w.temp)) : "--";
        case "tmin": return w && w.tmin != null ? String(Math.round(w.tmin)) : "--";
        case "tmax": return w && w.tmax != null ? String(Math.round(w.tmax)) : "--";
        case "feels": return w ? String(Math.round(w.feels)) : "--";
        case "humidity": return w ? String(w.humidity) : "--";
        case "wind": return w ? String(Math.round(w.wind)) : "--";
        case "weatherIcon": return w ? ICONS(w.code, w.isDay) : "🌡️";
        case "weather": return w ? LABELS(w.code, w.isDay) : "…";
        case "city": return state.location.name;
        case "sunrise": return hhmm(sunTimes()[0]);
        case "sunset": return hhmm(sunTimes()[1]);
        case "daylight": case "daylightH": case "daylightM": {
          const [r, s] = sunTimes(); const len = Math.max(0, s - r);
          return key === "daylightH" ? String(Math.floor(len / 60)) : key === "daylightM" ? String(len % 60) : `${Math.floor(len / 60)}h ${len % 60}m`;
        }
        case "battery": return String(state.battery);
        case "day%": case "week%": case "month%": case "year%": return String(Math.floor(progress(key.slice(0, -1)) * 100));
        case "daysUntil": return String(daysUntil(arg || ""));
        case "daysLeftYear": return String(yearLen(d) - dayOfYear(d));
        case "dayOfYear": return String(dayOfYear(d));
        case "week": { const t = new Date(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate())); const n = t.getUTCDay() || 7; t.setUTCDate(t.getUTCDate() + 4 - n); return String(Math.ceil(((t - Date.UTC(t.getUTCFullYear(), 0, 1)) / 864e5 + 1) / 7)); }
        case "year": return String(d.getFullYear());
        case "greeting": return greeting();
        case "weekday": return d.toLocaleDateString(LOCALE, { weekday: "short" }).replace(".", "").slice(0, 3).toUpperCase();
      }
      return all;
    });
    return upper ? out.toUpperCase() : out;
  }

  // ---------- Compteur (interactions) ----------
  function counterKey(spec) { return `wf.counter.${spec.id}`; }
  function getCounter(spec) {
    const raw = JSON.parse(LS.getItem(counterKey(spec)) || "null");
    if (!raw) return 0;
    if (spec.counterReset === "daily" && raw.day !== new Date().toDateString()) return 0;
    return raw.value || 0;
  }
  function setCounter(spec, v) {
    LS.setItem(counterKey(spec), JSON.stringify({ value: Math.max(0, Math.min(999999, v)), day: new Date().toDateString() }));
  }

  // ---------- Polices ----------
  const WEIGHTS = { thin: 100, light: 300, normal: 400, medium: 500, bold: 700, black: 900 };
  const FONTS = { serif: "Georgia, 'Noto Serif', serif", mono: "'JetBrains Mono', ui-monospace, 'Roboto Mono', monospace", cursive: "cursive", condensed: "'Roboto Condensed', 'Arial Narrow', sans-serif" };
  function fontCss(n, s) {
    return `font-size:${(n.size ?? 14) * s}px;font-weight:${WEIGHTS[n.weight] || 400};font-family:${FONTS[n.font] || "Roboto, 'Inter', system-ui, sans-serif"};color:${color(n.color, "#fff")};`;
  }
  const H = { start: "flex-start", left: "flex-start", center: "center", end: "flex-end", right: "flex-end" };
  const V = { top: "flex-start", center: "center", bottom: "flex-end" };

  // ---------- Arc solaire ----------
  function drawSunArc(canvas, n) {
    const dpr = window.devicePixelRatio || 1;
    const w = canvas.clientWidth, h = canvas.clientHeight;
    if (!w || !h) return;
    canvas.width = w * dpr; canvas.height = h * dpr;
    const c = canvas.getContext("2d");
    c.scale(dpr, dpr);
    const col = color(n.color, "#FFC86B"), track = color(n.track, "rgba(255,255,255,.5)");
    const [rise, set] = sunTimes();
    const d = new Date(); const now = d.getHours() * 60 + d.getMinutes();
    const labelPx = n.labels ? (n.size ?? 10) : 0;
    const curveH = labelPx ? h - labelPx * 1.9 : h;
    const inset = 6, horizon = curveH * 0.62, noon = (rise + set) / 2 / 1440;
    const c0 = Math.cos(2 * Math.PI * (rise / 1440 - noon));
    const k = Math.min((horizon - curveH * 0.12) / Math.max(0.05, 1 - c0), (curveH * 0.96 - horizon) / Math.max(0.05, 1 + c0));
    const X = (t) => inset + t * (w - 2 * inset);
    const Y = (t) => horizon - k * (Math.cos(2 * Math.PI * (t - noon)) - c0);
    c.lineWidth = 1.4; c.strokeStyle = track;
    c.globalAlpha = 0.6; c.beginPath(); c.moveTo(0, horizon); c.lineTo(w, horizon); c.stroke(); c.globalAlpha = 1;
    c.beginPath(); for (let i = 0; i <= 96; i++) { const t = i / 96; i ? c.lineTo(X(t), Y(t)) : c.moveTo(X(t), Y(t)); } c.stroke();
    const t0 = rise / 1440, t1 = set / 1440;
    c.save(); c.lineWidth = 3; c.lineCap = "round"; c.strokeStyle = col; c.shadowColor = col; c.shadowBlur = 10;
    c.beginPath(); for (let i = 0; i <= 48; i++) { const t = t0 + (t1 - t0) * i / 48; i ? c.lineTo(X(t), Y(t)) : c.moveTo(X(t), Y(t)); } c.stroke(); c.restore();
    c.save(); c.setLineDash([3, 3]); c.lineWidth = 1.2; c.strokeStyle = track;
    const dashEnd = labelPx ? curveH + labelPx * 0.15 : h;
    [t0, t1].forEach((t) => { c.beginPath(); c.moveTo(X(t), horizon); c.lineTo(X(t), dashEnd); c.stroke(); }); c.restore();
    if (labelPx) {
      c.save(); c.fillStyle = "rgba(255,255,255,.92)"; c.font = `700 ${labelPx}px 'JetBrains Mono', ui-monospace, monospace`; c.textAlign = "center";
      [[t0, "↑ " + hhmm(rise)], [t1, "↓ " + hhmm(set)]].forEach(([t, s]) => {
        const half = c.measureText(s).width / 2;
        c.fillText(s, Math.min(w - half, Math.max(half, X(t))), h - labelPx * 0.35);
      });
      c.restore();
    }
    const tn = now / 1440, isDay = now >= rise && now <= set;
    c.save(); c.fillStyle = isDay ? "#fff" : track; if (isDay) { c.shadowColor = col; c.shadowBlur = 12; }
    c.beginPath(); c.arc(X(tn), Y(tn), 4.5, 0, Math.PI * 2); c.fill(); c.restore();
    if (isDay) { c.lineWidth = 1.5; c.strokeStyle = col; c.beginPath(); c.arc(X(tn), Y(tn), 4.5, 0, Math.PI * 2); c.stroke(); }
  }

  // ---------- Rendu ----------
  function render(spec, scale, hooks) {
    const counter = getCounter(spec);
    const root = document.createElement("div");
    root.className = "wf-widget";
    root.style.cssText = `width:${spec.design?.width ?? 320}px;height:${spec.design?.height ?? 160}px;` +
      `background:${background(spec.background || { type: "color", color: "#E6101418" })};border-radius:${spec.radius ?? 24}px;padding:${spec.padding ?? 16}px;`;
    if (spec.background && spec.background.type === "glass") {
      root.classList.add("wf-glass");
      root.__spec = spec;
      applyGlass(root, spec);
    }
    const wmk = spec.background && spec.background.watermark;
    if (wmk) {
      const w = node(Object.assign({}, wmk, { type: "vtext" }), spec, 1, counter, null, hooks);
      const p = spec.padding ?? 16;
      w.style.position = "absolute"; w.style.left = (p * 0.6) + "px"; w.style.top = p + "px";
      root.appendChild(w);
    }
    const inner = node(spec.root, spec, 1, counter, null, hooks);
    inner.style.position = "relative";
    inner.style.width = "100%"; inner.style.height = "100%";
    root.appendChild(inner);
    attachTap(root, spec.tap, spec, hooks);
    return root;
  }

  function attachTap(el, tap, spec, hooks) {
    if (!tap || tap === "none") return;
    el.classList.add("wf-tap");
    el.addEventListener("click", (e) => {
      e.stopPropagation();
      if (tap.startsWith("counter:")) {
        const arg = tap.slice(8); const c = getCounter(spec);
        setCounter(spec, arg === "reset" ? 0 : arg.startsWith("set:") ? parseInt(arg.slice(4), 10) || 0 : c + (parseInt(arg, 10) || 0));
        hooks.rerender();
      } else if (tap === "refresh") {
        hooks.refreshWeather(true);
      } else if (/^https?:\/\//.test(tap)) {
        window.open(tap, "_blank", "noopener");
      } else {
        const what = { clock: "l'application Horloge", weather: "l'app Météo du téléphone", calendar: "l'agenda", app: "l'app WidgetForge", config: "le choix du widget" }[tap] || tap;
        hooks.toast(`Sur Android, ce toucher ouvre ${what}.`);
      }
    });
  }

  function node(n, spec, s, counter, inherited, hooks) {
    let el;
    const kids = (n.children || []).slice(0, 10);
    const gap = (n.spacing || 0) * s;
    switch (n.type) {
      case "column":
      case "row": {
        el = document.createElement("div");
        const col = n.type === "column";
        el.style.cssText = `display:flex;flex-direction:${col ? "column" : "row"};gap:${gap}px;min-width:0;min-height:0;` +
          (col ? `justify-content:${V[n.valign] || "center"};align-items:${H[n.align] || "flex-start"};`
               : `justify-content:${H[n.align] || "flex-start"};align-items:${V[n.valign] || "center"};`);
        kids.forEach((c) => {
          const ce = node(c, spec, s, counter, col ? (n.align || inherited) : inherited, hooks);
          if (c.fill) ce.style.flex = "1 1 0";
          if (col && !c.fill && (c.type === "progress" || c.type === "sunarc") && c.width == null) ce.style.alignSelf = "stretch";
          el.appendChild(ce);
        });
        break;
      }
      case "box":
      case "stack": {
        el = document.createElement("div");
        el.style.cssText = `display:grid;place-items:${V[n.valign] || "center"} ${H[n.align] || "center"};`;
        kids.forEach((c) => { const ce = node(c, spec, s, counter, n.align || inherited, hooks); ce.style.gridArea = "1/1"; el.appendChild(ce); });
        break;
      }
      case "text":
        el = document.createElement("div");
        el.className = "wf-text";
        el.textContent = expand(n.text, counter, n.upper);
        el.style.cssText = fontCss(n, s) + `text-align:${{ center: "center", end: "right", right: "right" }[n.align || inherited] || "left"};` +
          (n.maxLines ? `display:-webkit-box;-webkit-line-clamp:${n.maxLines};-webkit-box-orient:vertical;overflow:hidden;` : "");
        break;
      case "clock":
      case "date":
        el = document.createElement("div");
        el.className = "wf-text wf-clock";
        el.dataset.format = n.format || (n.type === "clock" ? "HH:mm" : "EEEE d MMMM");
        el.textContent = formatDate(el.dataset.format, new Date());
        el.style.cssText = fontCss(n, s) + "white-space:nowrap;line-height:1;" + (n.upper ? "text-transform:uppercase;letter-spacing:.12em;" : "");
        break;
      case "vtext":
        el = document.createElement("div");
        el.className = "wf-text";
        el.textContent = expand(n.text, counter, n.upper);
        el.style.cssText = fontCss(n, s) + "writing-mode:vertical-rl;transform:rotate(180deg);white-space:nowrap;line-height:1;letter-spacing:.04em;";
        break;
      case "progress": {
        const h = (n.height ?? 6) * s;
        el = document.createElement("div");
        el.style.cssText = `height:${h}px;border-radius:${h}px;background:${color(n.track, "rgba(255,255,255,.2)")};overflow:hidden;` + (n.width == null ? "width:100%;" : "");
        const bar = document.createElement("div");
        bar.style.cssText = `height:100%;width:${progress(n.source, counter, n.max) * 100}%;background:${color(n.color, "#fff")};border-radius:${h}px;transition:width .35s ease;`;
        el.appendChild(bar);
        break;
      }
      case "icon": {
        const px = (n.size ?? 24) * s;
        el = document.createElement("span");
        el.className = "wf-icon";
        el.style.cssText = `display:inline-block;width:${px}px;height:${px}px;flex:none;color:${color(n.color, "#fff")}`;
        el.innerHTML = iconSvg(n.name);
        break;
      }
      case "dots": {
        const cols = Math.max(1, Math.min(24, n.cols ?? 6)), rows = Math.max(1, Math.min(12, n.rows ?? 4));
        const lit = Math.round(progress(n.source, counter, n.max) * cols * rows);
        el = document.createElement("div");
        el.style.cssText = `display:grid;grid-template-columns:repeat(${cols},1fr);grid-template-rows:repeat(${rows},1fr);height:${(n.height ?? 60) * s}px;place-items:center;` + (n.width == null ? "width:100%;align-self:stretch;" : `width:${n.width * s}px;`);
        const on = color(n.color, "#fff"), off = color(n.track, "rgba(255,255,255,.2)");
        for (let i = 0; i < cols * rows; i++) {
          const dot = document.createElement("i");
          dot.style.cssText = `display:block;width:60%;aspect-ratio:1;max-height:60%;border-radius:50%;background:${i < lit ? on : off}`;
          el.appendChild(dot);
        }
        break;
      }
      case "sunarc":
        el = document.createElement("canvas");
        el.className = "wf-sunarc";
        el.style.cssText = `height:${(n.height ?? 48) * s}px;` + (n.width == null ? "width:100%;" : "");
        el._node = n;
        break;
      case "hourly": {
        el = document.createElement("div");
        el.className = "wf-hourly";
        el.style.cssText = "display:flex;align-items:center;" + (n.width == null ? "width:100%;align-self:stretch;" : "");
        const fam = FONTS[n.font] || "Roboto, 'Inter', system-ui, sans-serif";
        const size = (n.size ?? 12) * s;
        hourlySlots(n.count, n.step).forEach((sl) => {
          const c = document.createElement("div");
          c.style.cssText = "flex:1 1 0;display:flex;flex-direction:column;align-items:center;gap:1px;line-height:1.15;";
          c.innerHTML = `<span style="font-size:${size * 0.85}px;color:${color(n.track, "rgba(255,255,255,.7)")};font-family:${fam}"></span>` +
            `<span style="font-size:${size * 1.15}px"></span>` +
            `<span style="font-size:${size}px;font-weight:700;color:${color(n.color, "#fff")};font-family:${fam}"></span>`;
          const sp = c.querySelectorAll("span");
          sp[0].textContent = sl.label; sp[1].textContent = sl.icon; sp[2].textContent = sl.temp;
          el.appendChild(c);
        });
        break;
      }
      case "image":
        el = document.createElement("img");
        el.alt = "";
        el.src = hooks.assetUrl(spec, n.src);
        el.style.objectFit = "contain";
        break;
      default:
        el = document.createElement("div");
        if (n.width == null && n.height == null && n.type === "spacer") { el.style.width = `${(n.size ?? 14) * s}px`; el.style.height = `${(n.size ?? 14) * s}px`; }
    }
    if (n.type === "row" && n.width == null && !n.fill && (n.children || []).some((c) => c.fill)) { el.style.width = "100%"; el.style.alignSelf = "stretch"; }
    if (n.width != null) el.style.width = `${n.width * s}px`;
    if (n.height != null) el.style.height = `${n.height * s}px`;
    if (n.background) el.style.background = background(n.background);
    if (n.radius != null) el.style.borderRadius = `${n.radius * s}px`;
    if (n.padding != null) el.style.padding = `${n.padding * s}px`;
    el.style.boxSizing = "border-box";
    attachTap(el, n.tap, spec, hooks);
    return el;
  }

  function tick(container) {
    const now = new Date();
    container.querySelectorAll(".wf-clock").forEach((el) => { el.textContent = formatDate(el.dataset.format, now); });
  }

  function drawArcs(container) {
    container.querySelectorAll(".wf-sunarc").forEach((c) => drawSunArc(c, c._node));
  }

  // ---------- Météo (Open-Meteo, sans clé) ----------
  // ---------- Icônes monochromes (identiques à l'app) ----------
  function weatherIconName() {
    const w = state.weather;
    if (!w) return "cloud";
    const c = w.code;
    if (c === 0) return w.isDay ? "sun" : "moon";
    if (c <= 2) return w.isDay ? "partly" : "moon";
    if (c === 3) return "cloud";
    if (c === 45 || c === 48) return "fog";
    if ((c >= 51 && c <= 67) || (c >= 80 && c <= 82)) return "rain";
    if ((c >= 71 && c <= 77) || c === 85 || c === 86) return "snow";
    if (c >= 95) return "storm";
    return "cloud";
  }
  function cloudSvg(dy) {
    return `<g transform="translate(0 ${dy})"><rect x="9" y="50" width="82" height="28" rx="14"/><circle cx="32" cy="55" r="18"/><circle cx="55" cy="45" r="24"/><circle cx="75" cy="60" r="16"/></g>`;
  }
  function sunSvg(cx, cy, r) {
    let rays = "";
    for (let i = 0; i < 8; i++) {
      const a = (Math.PI * i) / 4, c = Math.cos(a), s = Math.sin(a);
      rays += `<line x1="${cx + c * r * 1.45}" y1="${cy + s * r * 1.45}" x2="${cx + c * r * 1.9}" y2="${cy + s * r * 1.9}" stroke-width="${r * 0.32}"/>`;
    }
    return `<circle cx="${cx}" cy="${cy}" r="${r}"/><g stroke="currentColor" stroke-linecap="round">${rays}</g>`;
  }
  function iconSvg(name) {
    const n = !name || name === "weather" ? weatherIconName() : name;
    let body;
    switch (n) {
      case "sun": body = sunSvg(50, 50, 20); break;
      case "moon": body = `<mask id="mm"><rect width="100" height="100" fill="#fff"/><circle cx="66" cy="38" r="28" fill="#000"/></mask><circle cx="50" cy="50" r="32" mask="url(#mm)"/>`; break;
      case "partly": body = sunSvg(36, 36, 14) + `<g stroke="var(--wf-bg,transparent)" stroke-width="5">${cloudSvg(14)}</g>` + cloudSvg(14); break;
      case "rain": body = cloudSvg(-10) + `<g stroke="currentColor" stroke-width="7" stroke-linecap="round"><line x1="32" y1="74" x2="26" y2="90"/><line x1="50" y1="74" x2="44" y2="90"/><line x1="68" y1="74" x2="62" y2="90"/></g>`; break;
      case "snow": body = cloudSvg(-10) + `<circle cx="30" cy="80" r="5"/><circle cx="50" cy="88" r="5"/><circle cx="70" cy="80" r="5"/>`; break;
      case "storm": body = cloudSvg(-10) + `<path d="M54 66 L40 83 L50 83 L44 97 L62 77 L52 77Z"/>`; break;
      case "fog": body = `<g stroke="currentColor" stroke-width="8" stroke-linecap="round"><line x1="15" y1="36" x2="85" y2="36"/><line x1="25" y1="52" x2="75" y2="52"/><line x1="15" y1="68" x2="85" y2="68"/></g>`; break;
      case "clock": body = `<g fill="none" stroke="currentColor" stroke-width="7" stroke-linecap="round"><circle cx="50" cy="50" r="38"/><line x1="50" y1="50" x2="50" y2="27"/><line x1="50" y1="50" x2="66" y2="60"/></g>`; break;
      default: body = cloudSvg(0);
    }
    return `<svg viewBox="0 0 100 100" width="100%" height="100%" fill="currentColor">${body}</svg>`;
  }

  async function fetchWeather() {
    const { lat, lon } = state.location;
    const url = `https://api.open-meteo.com/v1/forecast?latitude=${lat}&longitude=${lon}` +
      "&current=temperature_2m,apparent_temperature,weather_code,is_day,relative_humidity_2m,wind_speed_10m" +
      "&daily=sunrise,sunset,temperature_2m_min,temperature_2m_max&hourly=temperature_2m,weather_code&forecast_hours=26&timezone=auto&forecast_days=2";
    const r = await fetch(url);
    if (!r.ok) throw new Error(`HTTP ${r.status}`);
    const j = await r.json();
    const mins = (s) => { const t = s.split("T")[1].split(":"); return +t[0] * 60 + +t[1]; };
    state.weather = {
      temp: j.current.temperature_2m, feels: j.current.apparent_temperature, code: j.current.weather_code,
      isDay: j.current.is_day === 1, humidity: j.current.relative_humidity_2m, wind: j.current.wind_speed_10m,
      sunrise: mins(j.daily.sunrise[0]), sunset: mins(j.daily.sunset[0]),
      tmin: j.daily.temperature_2m_min?.[0], tmax: j.daily.temperature_2m_max?.[0],
      hourly: (j.hourly?.time || []).map((t, i) => ({ time: t, temp: j.hourly.temperature_2m[i], code: j.hourly.weather_code[i] })),
    };
  }

  function hourlySlots(count, step) {
    const n = Math.max(1, Math.min(8, count || 6)), st = Math.max(1, step || 1);
    const now = new Date(); now.setMinutes(0, 0, 0);
    const [rise, set] = sunTimes();
    const pts = (state.weather?.hourly || []).filter((p) => new Date(p.time) >= now).filter((_, i) => i % st === 0).slice(0, n);
    if (!pts.length) return Array.from({ length: n }, (_, i) => ({ label: String((now.getHours() + i * st) % 24).padStart(2, "0") + "h", icon: "·", temp: "--°" }));
    return pts.map((p) => {
      const d = new Date(p.time);
      return {
        label: d.getTime() === now.getTime() ? "Maint." : String(d.getHours()).padStart(2, "0") + "h",
        icon: ICONS(p.code, d.getHours() * 60 >= rise && d.getHours() * 60 <= set),
        temp: Math.round(p.temp) + "°",
      };
    });
  }

  async function searchCity(q) {
    const r = await fetch(`https://geocoding-api.open-meteo.com/v1/search?name=${encodeURIComponent(q)}&count=6&language=fr&format=json`);
    const j = await r.json();
    return (j.results || []).map((x) => ({ name: x.name, detail: [x.admin1, x.country].filter(Boolean).join(", "), lat: x.latitude, lon: x.longitude }));
  }

  function setLocation(loc) {
    state.location = loc;
    state.weather = null;
    LS.setItem("wf.location", JSON.stringify(loc));
  }

  async function initBattery() {
    try {
      if (navigator.getBattery) {
        const b = await navigator.getBattery();
        state.battery = Math.round(b.level * 100);
        b.addEventListener("levelchange", () => { state.battery = Math.round(b.level * 100); });
      }
    } catch (_) { /* ignoré */ }
  }

  function isInteractive(spec) {
    const walk = (n) => (n.tap && /^(counter:|refresh)/.test(n.tap)) || (n.children || []).some(walk);
    return walk(spec.root) || /^(counter:|refresh)/.test(spec.tap || "");
  }

  window.WidgetForge = { state, render, tick, drawArcs, fetchWeather, searchCity, setLocation, initBattery, isInteractive, color, blurSettings, setBlur, displayMode, setMode, isNight };
})();
