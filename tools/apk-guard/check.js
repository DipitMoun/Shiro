#!/usr/bin/env node
// Guards the Android APK against getting heavier (rule set for the desktop work):
// no new runtime artifact compared with the committed baseline, and the arm64-v8a APK at most
// 1 % bigger than the one in the latest release.
//
//   node tools/apk-guard/check.js --deps deps.txt --baseline tools/apk-guard/android-runtime-artifacts.txt \
//        [--apk app-arm64-v8a-release.apk --reference-bytes 84065313]
//   node tools/apk-guard/check.js --deps deps.txt --baseline <file> --write-baseline
//
// deps.txt is the output of ./gradlew :app:dependencies --configuration releaseRuntimeClasspath
const fs = require("fs");

const NO_REFERENCE = "No arm64-v8a APK in the latest release, cannot compare size";

/** Sorted unique group:artifact names; project modules, constraints and versions dropped. */
function parseArtifacts(gradleDependenciesText) {
  const names = new Set();
  for (const line of gradleDependenciesText.split(/\r?\n/)) {
    if (/\((c|n)\)\s*$/.test(line)) continue;
    const m = line.match(/[+\\]--- ([^\s:]+):([^\s:]+)/);
    if (m) names.add(`${m[1]}:${m[2]}`);
  }
  return [...names].sort();
}

function newArtifacts(current, baseline) {
  const known = new Set(baseline);
  return current.filter((a) => !known.has(a));
}

function sizeVerdict(apkBytes, referenceBytes, maxGrowth = 0.01) {
  if (!Number.isFinite(referenceBytes) || referenceBytes <= 0) {
    throw new Error(`Invalid reference size: ${referenceBytes}`);
  }
  const growth = (apkBytes - referenceBytes) / referenceBytes;
  return { ok: apkBytes <= referenceBytes * (1 + maxGrowth), growth };
}

function parseArgs(argv) {
  const args = {};
  for (let i = 0; i < argv.length; i++) {
    const key = argv[i].replace(/^--/, "");
    if (key === "write-baseline") args[key] = true;
    else args[key] = argv[++i];
  }
  return args;
}

function main() {
  const args = parseArgs(process.argv.slice(2));
  if (!args.deps || !args.baseline) {
    console.error("Usage: check.js --deps <file> --baseline <file> [--write-baseline] [--apk <file> --reference-bytes <n>]");
    process.exit(2);
  }
  const current = parseArtifacts(fs.readFileSync(args.deps, "utf8"));
  if (current.length === 0) {
    console.error(`No dependency found in ${args.deps}`);
    process.exit(1);
  }
  if (args["write-baseline"]) {
    fs.writeFileSync(args.baseline, current.join("\n") + "\n");
    console.log(`${args.baseline}: ${current.length} artifacts`);
    return;
  }

  let failed = false;
  const baseline = fs.readFileSync(args.baseline, "utf8").split(/\r?\n/).filter(Boolean);
  const added = newArtifacts(current, baseline);
  if (added.length) {
    failed = true;
    console.error("New runtime artifacts in the Android release build:");
    for (const a of added) console.error(`  ${a}`);
    console.error("If this is intended, regenerate the baseline with --write-baseline.");
  } else {
    console.log(`Runtime artifacts: ${current.length}, none new.`);
  }

  if ("apk" in args && !args.apk) {
    failed = true;
    console.error("No arm64-v8a release APK was built, cannot compare size");
  } else if (args.apk) {
    const apkBytes = fs.statSync(args.apk).size;
    try {
      const { ok, growth } = sizeVerdict(apkBytes, Number(args["reference-bytes"]));
      const pct = `${growth >= 0 ? "+" : ""}${(growth * 100).toFixed(2)} %`;
      if (ok) console.log(`APK size: ${apkBytes} bytes (${pct}).`);
      else {
        failed = true;
        console.error(`APK grew by ${pct} (${apkBytes} vs ${args["reference-bytes"]} bytes), more than 1 %.`);
      }
    } catch {
      failed = true;
      console.error(NO_REFERENCE);
    }
  }
  if (failed) process.exit(1);
}

if (require.main === module) main();

module.exports = { parseArtifacts, newArtifacts, sizeVerdict };
