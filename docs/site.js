// Logique commune du site : dépôt GitHub, catalogue, cadre de widget mis à l'échelle, toast.
(function () {
  "use strict";
  const WF = window.WidgetForge;

  // owner.github.io/repo/ → owner/repo ; sinon dépôt par défaut.
  function repo() {
    const m = location.hostname.match(/^([^.]+)\.github\.io$/i);
    const seg = location.pathname.split("/").filter(Boolean)[0];
    if (m && seg && !seg.endsWith(".html")) return `${m[1]}/${seg}`;
    return "AMINE-RPA/widgetforge";
  }
  const REPO = repo();
  const RAW = `https://raw.githubusercontent.com/${REPO}/main/`;

  async function loadCatalog() {
    const r = await fetch(`${RAW}catalog/index.json?t=${Date.now()}`, { cache: "no-store" });
    if (!r.ok) throw new Error(`Catalogue introuvable (HTTP ${r.status})`);
    return (await r.json()).widgets || [];
  }

  let toastTimer;
  function toast(msg) {
    let el = document.querySelector(".toast");
    if (!el) { el = document.createElement("div"); el.className = "toast"; document.body.appendChild(el); }
    el.textContent = msg;
    el.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove("show"), 2600);
  }

  /** Cadre mis à l'échelle : le widget est rendu à sa taille de conception puis agrandi/réduit. */
  function mount(holder, spec, scale, hooks) {
    holder.innerHTML = "";
    const w = spec.design?.width ?? 320, h = spec.design?.height ?? 160;
    const frame = document.createElement("div");
    frame.className = "wf-frame";
    frame.style.width = `${w * scale}px`;
    frame.style.height = `${h * scale}px`;
    const el = WF.render(spec, scale, hooks);
    el.style.transform = `scale(${scale})`;
    frame.appendChild(el);
    holder.appendChild(frame);
    WF.drawArcs(frame);
    return frame;
  }

  function assetUrl(spec, src) {
    return `${RAW}widgets/${encodeURIComponent(spec.id)}/${encodeURIComponent(src || "")}`;
  }

  function setActiveNav() {
    const page = location.pathname.endsWith("download.html") ? "download" : "widgets";
    document.querySelectorAll("nav a[data-page]").forEach((a) => a.classList.toggle("active", a.dataset.page === page));
    document.querySelectorAll("a[data-repo-link]").forEach((a) => { a.href = `https://github.com/${REPO}`; });
  }

  window.Site = { REPO, RAW, loadCatalog, toast, mount, assetUrl, setActiveNav };
})();
