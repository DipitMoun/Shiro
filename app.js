(() => {
  "use strict";

  const REPO = "DipitMoun/Shiro";
  const RELEASE_API = `https://api.github.com/repos/${REPO}/releases/latest`;
  const RELEASES_PAGE = `https://github.com/${REPO}/releases/latest`;

  const $ = (id) => document.getElementById(id);
  const stateEl = $("getState");
  const buttonsEl = $("getButtons");
  const hintEl = $("getHint");

  const ICON_DOWNLOAD =
    '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' +
    '<path d="M12 3v12"/><path d="m7 11 5 5 5-5"/><path d="M5 20h14"/></svg>';

  const mb = (bytes) => `${Math.round(bytes / 1048576)} Mo`;

  // ---------------------------------------------------------------
  // Quel téléphone ? 64 bits, 32 bits, ou on ne sait pas.
  // ---------------------------------------------------------------
  async function detect() {
    const ua = navigator.userAgent || "";
    // ?bits=64 ou ?bits=32 force le choix (pour tester ou partager un lien direct)
    const forced = new URLSearchParams(location.search).get("bits");
    if (forced === "64" || forced === "32") return { device: "android", bits: forced };
    if (!/Android/i.test(ua)) return { device: "other", bits: null };

    let bits = null;
    const data = navigator.userAgentData;
    if (data && typeof data.getHighEntropyValues === "function") {
      try {
        const high = await data.getHighEntropyValues(["architecture", "bitness"]);
        if (high.bitness === "64" || high.bitness === "32") bits = high.bitness;
      } catch (_) { /* navigateur qui refuse : on laisse le choix */ }
    }
    if (bits === null) {
      if (/aarch64|arm64|x86_64|armv8/i.test(ua)) bits = "64";
      else if (/armv7|armeabi/i.test(ua)) bits = "32";
    }
    return { device: "android", bits };
  }

  // ---------------------------------------------------------------
  // Dernière version publiée
  // ---------------------------------------------------------------
  async function loadRelease() {
    try {
      const cached = sessionStorage.getItem("shiro-release");
      if (cached) {
        const { at, data } = JSON.parse(cached);
        if (Date.now() - at < 10 * 60 * 1000) return data;
      }
    } catch (_) {}
    const response = await fetch(RELEASE_API, { headers: { Accept: "application/vnd.github+json" } });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const json = await response.json();
    const data = {
      name: json.tag_name || json.name,
      date: json.published_at,
      notes: json.body || "",
      url: json.html_url,
      assets: (json.assets || []).map((a) => ({ name: a.name, size: a.size, url: a.browser_download_url })),
    };
    try { sessionStorage.setItem("shiro-release", JSON.stringify({ at: Date.now(), data })); } catch (_) {}
    return data;
  }

  function pick(assets, pattern) {
    return assets.find((a) => pattern.test(a.name) && a.name.endsWith(".apk"));
  }

  // ---------------------------------------------------------------
  // Boutons
  // ---------------------------------------------------------------
  function button(asset, label, bits, primary) {
    const a = document.createElement("a");
    a.className = "btn" + (primary ? " primary" : "");
    a.href = asset.url;
    a.rel = "noopener";
    a.innerHTML = `${ICON_DOWNLOAD}<span class="btn-text"><span>${label}</span><small>${bits} · ${mb(asset.size)}</small></span>`;
    return a;
  }

  function render(release, env) {
    const x64 = pick(release.assets, /arm64-v8a/);
    const x32 = pick(release.assets, /armeabi-v7a/);
    const version = (release.name || "").replace(/^v/, "");
    buttonsEl.replaceChildren();
    buttonsEl.classList.remove("single");
    hintEl.replaceChildren();

    if (!x64 && !x32) {
      stateEl.textContent = "Les fichiers de cette version ne sont pas encore tous en ligne.";
      const a = document.createElement("a");
      a.className = "btn primary";
      a.href = release.url || RELEASES_PAGE;
      a.innerHTML = `${ICON_DOWNLOAD}<span>Voir la version ${version}</span>`;
      buttonsEl.append(a);
      return;
    }

    if (env.device === "android" && env.bits && (env.bits === "64" ? x64 : x32)) {
      const main = env.bits === "64" ? x64 : x32;
      const other = env.bits === "64" ? x32 : x64;
      stateEl.textContent = env.bits === "64" ? "Ton téléphone fonctionne en 64 bits." : "Ton téléphone fonctionne en 32 bits.";
      buttonsEl.classList.add("single");
      buttonsEl.append(button(main, `Télécharger Shiro ${version}`, env.bits === "64" ? "64 bits" : "32 bits", true));
      if (other) {
        const link = document.createElement("a");
        link.className = "get-other";
        link.href = other.url;
        link.textContent = `Version ${env.bits === "64" ? "32" : "64"} bits (${mb(other.size)})`;
        hintEl.append(link);
      }
      return;
    }

    if (env.device === "android") {
      stateEl.textContent = "Quel téléphone as-tu ?";
      if (x64) buttonsEl.append(button(x64, "Téléphone récent", "64 bits", true));
      if (x32) buttonsEl.append(button(x32, "Téléphone ancien", "32 bits", !x64));
      hintEl.textContent = "Pas sûr ? Prends le 64 bits. S’il refuse de s’installer, prends le 32 bits.";
      return;
    }

    stateEl.textContent = "Tu es sur ordinateur. Ouvre cette page sur ton téléphone Android, ou télécharge le fichier pour le lui envoyer.";
    if (x64) buttonsEl.append(button(x64, `Shiro ${version}`, "64 bits", true));
    if (x32) buttonsEl.append(button(x32, `Shiro ${version}`, "32 bits", false));
  }

  // ---------------------------------------------------------------
  // Notes de version (Markdown léger : **gras**, listes à tirets)
  // ---------------------------------------------------------------
  const escapeHtml = (s) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");
  const inline = (s) => escapeHtml(s)
    .replace(/\*\*(.+?)\*\*/g, "<strong>$1</strong>")
    .replace(/`(.+?)`/g, "<code>$1</code>");

  function renderNotes(release) {
    const meta = $("notesMeta");
    const body = $("notesBody");
    const version = (release.name || "").replace(/^v/, "");
    const date = release.date
      ? new Date(release.date).toLocaleDateString("fr-FR", { day: "numeric", month: "long", year: "numeric" })
      : "";
    meta.textContent = [`Version ${version}`, date].filter(Boolean).join(", ");

    const lines = (release.notes || "").split(/\r?\n/);
    const out = [];
    let list = null;
    const closeList = () => { if (list) { out.push(`<ul>${list.join("")}</ul>`); list = null; } };
    for (const raw of lines) {
      const line = raw.trim();
      if (!line) { closeList(); continue; }
      if (/^- /.test(line)) { (list ||= []).push(`<li>${inline(line.slice(2))}</li>`); continue; }
      closeList();
      const heading = /^\*\*(.+)\*\*$/.exec(line);
      out.push(heading ? `<h3>${escapeHtml(heading[1])}</h3>` : `<p>${inline(line)}</p>`);
    }
    closeList();
    body.innerHTML = out.join("") || '<p class="muted">Pas de notes pour cette version.</p>';

    // Notes longues : repliées, avec un bouton pour tout lire.
    const more = $("notesMore");
    if (out.length > 6 && body.scrollHeight > 420) {
      body.classList.add("folded");
      more.hidden = false;
      more.onclick = () => {
        const open = body.classList.toggle("folded");
        more.textContent = open ? "Tout afficher" : "Réduire";
        more.setAttribute("aria-expanded", String(!open));
      };
    }
  }

  // ---------------------------------------------------------------
  // Mur de couvertures : décor, jamais bloquant
  // ---------------------------------------------------------------
  async function loadWall() {
    const conn = navigator.connection;
    if (conn && (conn.saveData || /(^|-)2g$/.test(conn.effectiveType || ""))) return;
    const query = `{
      a: Page(perPage: 24) { media(type: ANIME, sort: TRENDING_DESC, isAdult: false) { coverImage { large color } } }
      m: Page(perPage: 24) { media(type: MANGA, sort: TRENDING_DESC, isAdult: false) { coverImage { large color } } }
    }`;
    let covers = [];
    try {
      const response = await fetch("https://graphql.anilist.co", {
        method: "POST",
        headers: { "Content-Type": "application/json", Accept: "application/json" },
        body: JSON.stringify({ query }),
      });
      if (!response.ok) return;
      const json = await response.json();
      const mix = [...json.data.a.media, ...json.data.m.media].map((m) => m.coverImage).filter((c) => c && c.large);
      // mélange stable pour alterner animés et mangas dans chaque colonne
      covers = mix.map((c, i) => ({ c, k: (i * 7919) % 97 })).sort((x, y) => x.k - y.k).map((x) => x.c);
    } catch (_) { return; }
    if (covers.length < 16) return;

    const wall = $("wall");
    const columns = 8;
    const perColumn = Math.min(6, Math.floor(covers.length / columns));
    for (let i = 0; i < columns; i++) {
      const slice = covers.slice(i * perColumn, (i + 1) * perColumn);
      if (!slice.length) break;
      const col = document.createElement("div");
      col.className = "col";
      col.style.setProperty("--t", `${150 + ((i * 37) % 70)}s`);
      col.style.setProperty("--dir", i % 2 ? "reverse" : "normal");
      // la liste est doublée : la dérive de -50 % boucle sans à-coup
      for (const cover of [...slice, ...slice]) {
        const img = document.createElement("img");
        img.className = "cover";
        img.alt = "";
        img.decoding = "async";
        img.loading = "lazy";
        if (cover.color) img.style.setProperty("--c", cover.color);
        img.addEventListener("load", () => img.classList.add("in"), { once: true });
        img.src = cover.large;
        col.append(img);
      }
      wall.append(col);
    }
    requestAnimationFrame(() => wall.classList.add("on"));
  }

  // ---------------------------------------------------------------
  async function main() {
    const [env, release] = await Promise.all([
      detect(),
      loadRelease().catch(() => null),
    ]);
    if (!release) {
      stateEl.textContent = "Impossible de lire la dernière version pour le moment.";
      const a = document.createElement("a");
      a.className = "btn primary";
      a.href = RELEASES_PAGE;
      a.innerHTML = `${ICON_DOWNLOAD}<span>Ouvrir la page des versions</span>`;
      buttonsEl.append(a);
      $("notesBody").innerHTML = '<p class="muted">Les notes se trouvent sur la page des versions.</p>';
      return;
    }
    render(release, env);
    renderNotes(release);
  }

  main();
  if (document.readyState === "complete") loadWall();
  else window.addEventListener("load", loadWall, { once: true });
})();
