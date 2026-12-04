const test = require("node:test");
const assert = require("node:assert");
const { parseArtifacts, newArtifacts, sizeVerdict } = require("./check");

test("parses group:artifact from gradle dependencies output", () => {
  const text = "+--- com.squareup.okhttp3:okhttp:5.4.0\n|    \\--- com.squareup.okio:okio:3.9.0 -> 3.10.2\n+--- project :core:common\n\\--- org.jsoup:jsoup:1.18.1 (*)";
  assert.deepEqual(parseArtifacts(text), ["com.squareup.okhttp3:okhttp", "com.squareup.okio:okio", "org.jsoup:jsoup"]);
});

test("ignores header lines, constraints and duplicates", () => {
  const text = "releaseRuntimeClasspath - Runtime classpath of 'release'.\n+--- a.b:c:1.0\n+--- a.b:c:{strictly 1.0} -> 1.0 (c)\n\\--- a.b:c -> 1.0\n\n(*) - Indicates repeated occurrences";
  assert.deepEqual(parseArtifacts(text), ["a.b:c"]);
});

test("reports artifacts missing from the baseline", () => {
  assert.deepEqual(newArtifacts(["a:b", "c:d"], ["a:b"]), ["c:d"]);
});

test("a version bump of a known artifact is not new", () => {
  const before = parseArtifacts("+--- com.squareup.okhttp3:okhttp:5.3.0");
  const after = parseArtifacts("+--- com.squareup.okhttp3:okhttp:5.4.0");
  assert.deepEqual(newArtifacts(after, before), []);
});

test("growth up to 1 percent passes", () => {
  assert.equal(sizeVerdict(84_905_966, 84_065_313).ok, true);
  assert.equal(sizeVerdict(84_906_000, 84_065_313).ok, false);
  assert.equal(sizeVerdict(80_000_000, 84_065_313).ok, true);
});

test("missing reference size fails", () => {
  assert.throws(() => sizeVerdict(84_000_000, NaN), /reference/);
  assert.throws(() => sizeVerdict(84_000_000, 0), /reference/);
});

test("an empty --apk fails instead of skipping the size check", () => {
  const { spawnSync } = require("node:child_process");
  const path = require("node:path");
  const fs = require("node:fs");
  const os = require("node:os");
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apk-guard-"));
  const deps = path.join(dir, "deps.txt");
  fs.writeFileSync(deps, "+--- a.b:c:1.0\n");
  fs.writeFileSync(path.join(dir, "baseline.txt"), "a.b:c\n");
  const run = spawnSync(process.execPath, [path.join(__dirname, "check.js"), "--deps", deps,
    "--baseline", path.join(dir, "baseline.txt"), "--apk", "", "--reference-bytes", "84065313"], { encoding: "utf8" });
  assert.equal(run.status, 1);
  assert.match(run.stderr, /No arm64-v8a release APK was built/);
});
