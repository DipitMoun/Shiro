// "Quoi de neuf" text shown to testers, shared by make-release.js and make-desktop-json.js.
const fs = require("fs");

function extractNotes(text) {
  const lines = text.split(/\r?\n/);
  const start = lines.findIndex((l) => l.trim() === "### Quoi de neuf");
  if (start < 0) return "";
  const body = [];
  for (const line of lines.slice(start + 1)) {
    if (line.startsWith("### ") || line.trim() === "---") break;
    body.push(line);
  }
  return body.join("\n").trim();
}

function readNotes(file) {
  if (!fs.existsSync(file)) return "";
  return extractNotes(fs.readFileSync(file, "utf8"));
}

module.exports = { extractNotes, readNotes };
