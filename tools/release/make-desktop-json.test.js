const test = require("node:test");
const assert = require("node:assert");
const { buildDesktopManifest } = require("./make-desktop-json");
const { extractNotes } = require("./notes");

const baseUrl = "https://github.com/DipitMoun/Shiro/releases/download/v0.23.1";

test("maps installer names to platform keys", () => {
  const m = buildDesktopManifest({
    versionName: "0.23.1", versionCode: 167, notes: "", baseUrl,
    files: ["shiro-0.23.1-windows-x64.msi", "shiro-0.23.1-macos-arm64.dmg", "shiro-0.23.1-macos-x64.dmg", "shiro-0.23.1-linux-x64.deb"],
  });
  assert.deepEqual(m.downloads, {
    "windows-x64": `${baseUrl}/shiro-0.23.1-windows-x64.msi`,
    "macos-arm64": `${baseUrl}/shiro-0.23.1-macos-arm64.dmg`,
    "macos-x64": `${baseUrl}/shiro-0.23.1-macos-x64.dmg`,
    "linux-x64": `${baseUrl}/shiro-0.23.1-linux-x64.deb`,
  });
  assert.equal(m.versionCode, 167);
  assert.equal(m.versionName, "0.23.1");
});

test("a missing installer is simply absent", () => {
  const m = buildDesktopManifest({ versionName: "0.23.1", versionCode: 167, notes: "", baseUrl, files: ["shiro-0.23.1-windows-x64.msi", "desktop.json"] });
  assert.deepEqual(Object.keys(m.downloads), ["windows-x64"]);
});

test("files of another version are ignored", () => {
  const m = buildDesktopManifest({ versionName: "0.23.1", versionCode: 167, notes: "", baseUrl, files: ["shiro-0.23.0-windows-x64.msi"] });
  assert.deepEqual(m.downloads, {});
});

test("notes come from the first Quoi de neuf section", () => {
  const text = "# Shiro\n\n### Quoi de neuf\n\n- Version ordinateur\n- Bandeau de mise a jour\n\n### Avant\n\n- vieux\n\n### Quoi de neuf\n- autre";
  assert.equal(extractNotes(text), "- Version ordinateur\n- Bandeau de mise a jour");
  const m = buildDesktopManifest({ versionName: "0.23.1", versionCode: 167, notes: extractNotes(text), baseUrl, files: [] });
  assert.equal(m.notes, "- Version ordinateur\n- Bandeau de mise a jour");
});

test("the manifest has exactly the fields the desktop app reads", () => {
  const m = buildDesktopManifest({ versionName: "0.23.1", versionCode: 167, notes: "n", baseUrl, files: [] });
  assert.deepEqual(Object.keys(m).sort(), ["downloads", "notes", "versionCode", "versionName"]);
});
