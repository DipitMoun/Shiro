#!/usr/bin/env node
// Compteur de téléchargements de Shiro, d'après les releases GitHub (public, sans jeton).
// Usage : node tools/stats/downloads.js
// GitHub ne compte que des téléchargements, pas des personnes : un APK complet ≈ une installation
// (ou une réinstallation), un patch = une mise à jour faite depuis l'appli. latest.json est lu par
// l'appli au lancement et toutes les 12 h : il est affiché à part, ce ne sont pas des personnes.

const REPO = "DipitMoun/Shiro";

async function main() {
  const releases = [];
  for (let page = 1; ; page++) {
    const res = await fetch(`https://api.github.com/repos/${REPO}/releases?per_page=100&page=${page}`, {
      headers: { Accept: "application/vnd.github+json", "User-Agent": "shiro-stats" },
    });
    if (!res.ok) throw new Error(`GitHub a répondu ${res.status} : ${await res.text()}`);
    const batch = await res.json();
    releases.push(...batch);
    if (batch.length < 100) break;
  }

  let full = 0, patch = 0, checks = 0;
  const rows = [];
  for (const r of releases) {
    let f = 0, p = 0;
    for (const a of r.assets) {
      if (/latest\.json$/.test(a.name)) checks += a.download_count;
      else if (/patch|-to-/.test(a.name)) p += a.download_count;
      else if (/\.apk$/.test(a.name)) f += a.download_count;
    }
    full += f;
    patch += p;
    rows.push({ version: r.tag_name, date: (r.published_at || "").slice(0, 10), apk: f, patchs: p });
  }

  console.table(rows);
  console.log(`APK complets téléchargés : ${full}`);
  console.log(`Mises à jour par patch   : ${patch}`);
  console.log(`Vérifications de mise à jour (latest.json, pas des personnes) : ${checks}`);
}

main().catch((e) => {
  console.error(e.message);
  process.exit(1);
});
