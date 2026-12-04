#!/usr/bin/env node
// Writes desktop.json, the manifest the desktop app reads to find a newer version.
//
//   node tools/release/make-desktop-json.js --dir out --version-name 0.23.1 --version-code 167 \
//        [--notes-file WHATS-NEW.md] [--base-url URL]
//
// Installer names: shiro-<versionName>-<key>.<ext>, key in PLATFORM_KEYS.
const fs = require("fs");
const path = require("path");
const { readNotes } = require("./notes");

const PLATFORM_KEYS = ["windows-x64", "macos-arm64", "macos-x64", "linux-x64"];

function buildDesktopManifest({ versionName, versionCode, notes, files, baseUrl }) {
  const downloads = {};
  for (const key of PLATFORM_KEYS) {
    const prefix = `shiro-${versionName}-${key}.`;
    const file = files.find((f) => f.startsWith(prefix));
    if (file) downloads[key] = `${baseUrl}/${file}`;
  }
  return { versionCode, versionName, notes, downloads };
}

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i += 2) {
    if (!argv[i].startsWith("--")) throw new Error(`Unexpected argument ${argv[i]}`);
    args[argv[i].slice(2)] = argv[i + 1];
  }
  return args;
}

function main() {
  const args = parseArgs(process.argv.slice(2));
  const versionName = args["version-name"];
  const versionCode = Number(args["version-code"]);
  if (!args.dir || !versionName || !Number.isInteger(versionCode)) {
    console.error("Usage: make-desktop-json.js --dir <folder> --version-name <name> --version-code <code> [--notes-file F] [--base-url URL]");
    process.exit(2);
  }
  const baseUrl = args["base-url"] || `https://github.com/DipitMoun/Shiro/releases/download/v${versionName}`;
  const notesFile = path.resolve(args["notes-file"] || path.join(__dirname, "..", "..", "WHATS-NEW.md"));
  const manifest = buildDesktopManifest({
    versionName,
    versionCode,
    notes: readNotes(notesFile),
    files: fs.readdirSync(args.dir),
    baseUrl,
  });
  const out = path.join(args.dir, "desktop.json");
  fs.writeFileSync(out, JSON.stringify(manifest, null, 2) + "\n");
  console.log(`${out}: ${Object.keys(manifest.downloads).length} installer(s)`);
}

if (require.main === module) main();

module.exports = { buildDesktopManifest, PLATFORM_KEYS };
