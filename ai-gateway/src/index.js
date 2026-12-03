/**
 * Shiro AI gateway: helps the app recognise the works found in Telegram channels.
 *
 * The app sends one raw title (as the channel wrote it, often French or truncated) and the
 * AniList entries its own search found. A language model answers which candidate is the same
 * work, or none, plus the official titles it knows, so the app can search AniList again.
 * The model only chooses among real ids: it never invents an entry.
 *
 * Order: shared cache (D1) -> the providers of PROVIDER_ORDER that have a key (Groq, Gemini,
 * OpenAI, NVIDIA) -> Workers AI -> nothing (the app keeps its own logic).
 *
 * Secrets / vars (never committed):
 * - GROQ_API_KEY, GEMINI_API_KEY, OPENAI_API_KEY, NVIDIA_API_KEY (wrangler secret), each optional.
 * - GROQ_MODEL, GEMINI_MODEL, OPENAI_MODEL, NVIDIA_MODEL, OPENROUTER_MODEL, PROVIDER_ORDER: see wrangler.toml.
 * - ALLOWED_APP_IDS: comma separated app ids accepted in the X-Shiro-App header.
 * Bindings: DB (D1, optional), AI (Workers AI, optional).
 */

/** OpenAI-compatible chat endpoints. A provider without its key is skipped. */
const PROVIDERS = {
  groq: { base: "https://api.groq.com/openai/v1", key: "GROQ_API_KEY", model: "GROQ_MODEL", fallback: "openai/gpt-oss-120b", json: true },
  gemini: { base: "https://generativelanguage.googleapis.com/v1beta/openai", key: "GEMINI_API_KEY", model: "GEMINI_MODEL", fallback: "gemini-2.5-flash", json: true },
  openai: { base: "https://api.openai.com/v1", key: "OPENAI_API_KEY", model: "OPENAI_MODEL", fallback: "gpt-4.1-mini", json: true, completionTokens: true },
  nvidia: { base: "https://integrate.api.nvidia.com/v1", key: "NVIDIA_API_KEY", model: "NVIDIA_MODEL", fallback: "meta/llama-3.3-70b-instruct", json: false },
  // Free models (":free"): low per-minute limits, used as a backup behind Gemini.
  openrouter: { base: "https://openrouter.ai/api/v1", key: "OPENROUTER_API_KEY", model: "OPENROUTER_MODEL", fallback: "google/gemma-4-31b-it:free", json: false, timeoutMs: 25000, extra: { reasoning: { effort: "low", exclude: true } } },
};
const DEFAULT_ORDER = "groq,gemini,openai,nvidia,workers-ai";
const PROVIDER_TIMEOUT_MS = 45000;
const FALLBACK_MODEL = "@cf/openai/gpt-oss-120b";
const MAX_CANDIDATES = 10;
const MAX_TITLE = 300;
const DAILY_LIMIT_PER_IP = 3000;
const MATCH_TTL_MS = 90 * 24 * 3600 * 1000;
const EMPTY_TTL_MS = 7 * 24 * 3600 * 1000;
const PROMPT_VERSION = 3;

const SYSTEM_PROMPT = `You identify manga, manhwa, manhua and anime from messy Telegram file names.
You get a raw title (often French, sometimes truncated, with scan-group noise) and a list of AniList candidates.
Answer with strict JSON only, no prose:
{"match": <candidate id or null>, "aliases": [up to 3 official titles of this work: English, romaji or romanized Korean/Chinese], "confidence": <0..1>}
Rules:
- Choose a candidate only if you are confident it is the same work. Prefer the main series over spin-offs and adaptations of another medium.
- If the raw title names a season, prefer the candidate of that season.
- Never answer an id that is not in the list. If unsure, "match": null.
- "aliases" must be titles of the work the raw title refers to, even when no candidate matches.
- When the raw title is not in English (often French), always include as the last alias its literal English translation, even if you do not know the work: it will be used as a search query.`;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    if (url.pathname === "/" && request.method === "GET") {
      return new Response("shiro ai gateway", { status: 200 });
    }
    const route = ROUTES[url.pathname];
    const special = url.pathname === "/v1/announce" || url.pathname === "/v1/providers";
    if (!route && !special) return json({ error: "unknown endpoint" }, 404);
    if (request.method !== "POST") return json({ error: "method not allowed" }, 405);

    const allowed = (env.ALLOWED_APP_IDS || "").split(",").map((s) => s.trim()).filter(Boolean);
    if (!allowed.includes(request.headers.get("X-Shiro-App") || "")) {
      return json({ error: "forbidden" }, 403);
    }

    let body;
    try {
      body = await request.json();
    } catch {
      return json({ error: "invalid json" }, 400);
    }
    const only = url.searchParams.get("only");
    if (url.pathname === "/v1/providers") return providers(env);
    if (url.pathname === "/v1/announce") return announce(env, request, body, only);
    const input = route.sanitize(body);
    if (!input) return json({ error: "invalid request" }, 400);

    await ensureSchema(env);

    const key = await digest(route.cacheText(input));
    const cached = await readCache(env, key);
    if (cached) return json({ ...cached, source: "cache" });

    if (!(await withinQuota(env, request))) {
      return json({ error: "daily limit reached" }, 429);
    }

    const { answer, source, failures } = await askModel(env, route.system, route.user(input), 1500, only);
    // 429 et non 503 : un 503 derrière Cloudflare est pris par l'appli pour une page anti-robot.
  if (!answer) return noModel(failures);

    const result = route.validate(answer, input);
    await writeCache(env, key, result, route.ttl(result));
    return json({ ...result, source });
  },
};

// ---------------------------------------------------------------------------
// Announcement reading: which image captions announce a work, and its exact title
// ---------------------------------------------------------------------------

const MAX_CAPTIONS = 20;
const MAX_CAPTION = 1000;
const ANNOUNCE_VERSION = 1;

const ANNOUNCE_PROMPT = `You read captions of images posted in Telegram channels that share manga, manhwa, manhua and anime files.
In these channels an image with a caption usually announces the work whose files are posted right after it.
Other captions are ads, greetings, polls, questions, jokes, reactions or promotion of another channel: they announce nothing.
For each caption answer:
- "a": true if the caption announces a work (its title is written in it), false otherwise.
- "t": the title of the work, copied exactly as written in the caption (same characters, same language). Leave out labels ("Titre :", "Nom :"), channel tags, emojis, chapter or volume numbers, genres, author, synopsis. Keep a season or part marker written right after the title ("Saison 2"). When the caption gives several titles (original, translated, alternative), take the main one, the first written in Latin letters.
- "al": the other titles of the same work written in the caption (alternative titles, translations), copied exactly; [] if none.
Answer with strict JSON only, no prose: {"r":[{"i":0,"a":true,"t":"...","al":[]}]} with one entry per caption, "i" being the caption index.`;

/**
 * Batch of captions -> one reading per caption. Each caption is cached on its own (the batches
 * differ from one channel to another); only the unknown ones are sent to the model, in one prompt.
 * The title must appear in the caption, otherwise the reading is dropped (the app keeps its rules).
 */
async function announce(env, request, body, only = null) {
  const captions = (Array.isArray(body?.captions) ? body.captions : [])
    .slice(0, MAX_CAPTIONS)
    .map((c) => (typeof c === "string" ? c.trim().slice(0, MAX_CAPTION) : ""));
  if (captions.length === 0) return json({ error: "invalid request" }, 400);

  await ensureSchema(env);
  const keys = await Promise.all(captions.map((c) => digest(`announce|v${ANNOUNCE_VERSION}|${c}`)));
  const results = new Array(captions.length).fill(null);
  await Promise.all(
    keys.map(async (key, i) => {
      if (!captions[i]) results[i] = { a: false, t: "", al: [] };
      else results[i] = await readCache(env, key);
    }),
  );
  const missing = results.map((r, i) => (r ? -1 : i)).filter((i) => i >= 0);
  if (missing.length === 0) return json({ results, source: "cache" });

  if (!(await withinQuota(env, request))) return json({ error: "daily limit reached" }, 429);

  const user = JSON.stringify({ captions: missing.map((i, n) => ({ i: n, text: captions[i] })) });
  const { answer, source, failures } = await askModel(env, ANNOUNCE_PROMPT, user, 4000, only);
  // 429 et non 503 : un 503 derrière Cloudflare est pris par l'appli pour une page anti-robot.
  if (!answer) return noModel(failures);

  const byIndex = new Map();
  for (const entry of Array.isArray(answer?.r) ? answer.r : []) {
    if (Number.isInteger(entry?.i)) byIndex.set(entry.i, entry);
  }
  await Promise.all(
    missing.map(async (i, n) => {
      const entry = byIndex.get(n);
      if (!entry) return; // the model skipped it: no answer, nothing cached
      const reading = validateReading(entry, captions[i]);
      results[i] = reading;
      await writeCache(env, keys[i], reading, MATCH_TTL_MS);
    }),
  );
  return json({ results, source });
}

/** The title and aliases are kept only if they are written in the caption. */
function validateReading(entry, caption) {
  const haystack = normalizeTitle(caption);
  const inCaption = (text) => {
    const needle = normalizeTitle(text);
    return needle.length >= 1 && haystack.includes(needle);
  };
  const title = typeof entry?.t === "string" ? entry.t.trim().slice(0, MAX_TITLE) : "";
  if (entry?.a !== true || !title || !inCaption(title)) return { a: false, t: "", al: [], ok: entry?.a !== true };
  const aliases = (Array.isArray(entry?.al) ? entry.al : [])
    .filter((a) => typeof a === "string" && a.trim().length >= 2)
    .map((a) => a.trim().slice(0, MAX_TITLE))
    .filter((a, i, all) => a !== title && all.indexOf(a) === i && inCaption(a))
    .slice(0, 5);
  return { a: true, t: title, al: aliases, ok: true };
}

/**
 * Each provider of PROVIDER_ORDER in turn until one answers; the failures are returned with the
 * 429 when none does. [only] restricts to one provider (to test it).
 */
async function askModel(env, system, user, maxTokens = 1500, only = null) {
  const failures = [];
  // The app waits 90 s: every provider together must answer well before.
  const deadline = Date.now() + 60000;
  const order = (env.PROVIDER_ORDER || DEFAULT_ORDER).split(",").map((s) => s.trim()).filter(Boolean);
  for (const name of order) {
    if (only && name !== only) continue;
    if (name === "workers-ai") {
      if (!env.AI) continue;
      const answer = await askWorkersAi(env, system, user, maxTokens).catch((e) => {
        console.log("workers ai failed", String(e));
        failures.push("workers-ai: " + String(e).slice(0, 200));
        return null;
      });
      if (answer) return { answer, source: "workers-ai", failures };
      continue;
    }
    const provider = PROVIDERS[name];
    if (!provider || !env[provider.key]) continue;
    if (Date.now() > deadline) break;
    const answer = await askProvider(env, provider, system, user, maxTokens, deadline).catch((e) => {
      console.log(name + " failed", String(e));
      failures.push(name + ": " + String(e).slice(0, 600));
      return null;
    });
    if (answer) return { answer, source: name, failures };
  }
  return { answer: null, source: null, failures };
}

/** Which providers have a key, and the models each one offers (to pick GROQ_MODEL & co). */
async function providers(env) {
  const out = {};
  for (const [name, provider] of Object.entries(PROVIDERS)) {
    if (!env[provider.key]) {
      out[name] = { key: false };
      continue;
    }
    const model = env[provider.model] || provider.fallback;
    try {
      const response = await fetch(provider.base + "/models", {
        headers: { Authorization: `Bearer ${env[provider.key]}` },
        signal: AbortSignal.timeout(15000),
      });
      const data = await response.json().catch(() => null);
      const ids = (Array.isArray(data?.data) ? data.data : []).map((m) => String(m.id).replace(/^models\//, ""));
      out[name] = { key: true, http: response.status, model, modelListed: model.split(",").map((m) => m.trim()).filter((m) => ids.includes(m)), models: ids.slice(0, 80) };
    } catch (e) {
      out[name] = { key: true, model, error: String(e).slice(0, 200) };
    }
  }
  out["workers-ai"] = { binding: Boolean(env.AI), model: env.WORKERS_AI_MODEL || FALLBACK_MODEL };
  out.order = env.PROVIDER_ORDER || DEFAULT_ORDER;
  return json(out);
}

// ---------------------------------------------------------------------------
// Input
// ---------------------------------------------------------------------------

function sanitize(body) {
  const kind = body?.kind === "ANIME" ? "ANIME" : body?.kind === "MANGA" ? "MANGA" : null;
  const query = typeof body?.query === "string" ? body.query.trim().slice(0, MAX_TITLE) : "";
  if (!kind || query.length < 2) return null;
  const season = Number.isInteger(body?.season) && body.season > 0 && body.season < 100 ? body.season : null;
  const candidates = Array.isArray(body?.candidates)
    ? body.candidates
        .filter((c) => Number.isInteger(c?.id))
        .slice(0, MAX_CANDIDATES)
        .map((c) => ({
          id: c.id,
          titles: (Array.isArray(c.titles) ? c.titles : [])
            .filter((t) => typeof t === "string" && t.trim())
            .map((t) => t.trim().slice(0, MAX_TITLE))
            .slice(0, 8),
          format: typeof c.format === "string" ? c.format.slice(0, 20) : null,
          year: Number.isInteger(c.year) ? c.year : null,
        }))
    : [];
  return { kind, query, season, candidates };
}

function userMessage(input) {
  return JSON.stringify({
    kind: input.kind,
    raw_title: input.query,
    season: input.season,
    candidates: input.candidates,
  });
}

// ---------------------------------------------------------------------------
// Models
// ---------------------------------------------------------------------------

/**
 * A model setting may list several models ("a,b,c"): an overloaded or retired one (503, 404,
 * 429) hands over to the next instead of failing the whole provider.
 */
async function askProvider(env, provider, system, user, maxTokens, deadline = Date.now() + 60000) {
  const models = (env[provider.model] || provider.fallback).split(",").map((m) => m.trim()).filter(Boolean);
  const errors = [];
  // Two rounds: "high demand" 503s come and go within seconds.
  for (let round = 0; round < 2; round++) {
    if (round > 0) await new Promise((r) => setTimeout(r, 2000));
    for (const model of models) {
      if (Date.now() > deadline) {
        errors.push("time budget spent");
        throw new Error(errors.join(" | "));
      }
      try {
        return await askProviderModel(env, provider, model, system, user, maxTokens);
      } catch (e) {
        errors.push(model + ": " + String(e.message || e).slice(0, 120));
        if (!/http (404|429|500|502|503|504)|unreadable|timeout|abort/i.test(String(e))) throw new Error(errors.join(" | "));
        if (/timeout|abort/i.test(String(e))) throw new Error(errors.join(" | "));
      }
    }
  }
  throw new Error(errors.join(" | "));
}

async function askProviderModel(env, provider, model, system, user, maxTokens) {
  const body = {
    model,
    messages: [
      { role: "system", content: system },
      { role: "user", content: user },
    ],
  };
  if (provider.completionTokens) {
    // Recent OpenAI models refuse max_tokens and a custom temperature.
    body.max_completion_tokens = maxTokens;
  } else {
    body.max_tokens = maxTokens;
    body.temperature = 0;
  }
  if (provider.json) body.response_format = { type: "json_object" };
  if (provider.extra) Object.assign(body, provider.extra);
  const response = await fetch(provider.base + "/chat/completions", {
    method: "POST",
    headers: {
      Authorization: `Bearer ${env[provider.key]}`,
      "Content-Type": "application/json",
      Accept: "application/json",
    },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(provider.timeoutMs || PROVIDER_TIMEOUT_MS),
  });
  if (!response.ok) {
    const detail = (await response.text().catch(() => "")).slice(0, 160);
    throw new Error(`http ${response.status} ${detail}`);
  }
  const data = await response.json();
  const answer = parseAnswer(data?.choices?.[0]?.message?.content);
  if (!answer) throw new Error("unreadable answer");
  return answer;
}

async function askWorkersAi(env, system, user, maxTokens = 1500) {
  const data = await env.AI.run(env.WORKERS_AI_MODEL || FALLBACK_MODEL, {
    messages: [
      { role: "system", content: system },
      { role: "user", content: user },
    ],
    max_tokens: maxTokens,
    temperature: 0,
    reasoning: { effort: "low" },
  });
  // Depending on the model, the text is in "response" (string, or already parsed JSON) or in
  // an OpenAI-like "choices" list.
  const raw = data?.response ?? data?.choices?.[0]?.message?.content ?? data?.result?.response;
  const answer = raw && typeof raw === "object" ? raw : parseAnswer(raw);
  if (!answer) throw new Error("unreadable answer: " + JSON.stringify(data).slice(0, 300));
  return answer;
}

/** The first JSON object of the model's text, whatever it wrote around it. */
function parseAnswer(text) {
  if (typeof text !== "string") return null;
  const start = text.indexOf("{");
  const end = text.lastIndexOf("}");
  if (start < 0 || end <= start) return null;
  try {
    return JSON.parse(text.slice(start, end + 1));
  } catch {
    return null;
  }
}

// ---------------------------------------------------------------------------
// Yes/no questions about how files are grouped
// ---------------------------------------------------------------------------

const JUDGE_PROMPT = `You help organise manga, manhwa, manhua and anime files posted in Telegram channels.
You answer one yes/no question about titles. Answer with strict JSON only, no prose:
{"yes": true|false, "confidence": <0..1>}
Questions:
- "chapter_of": the channel posts the series WORK, and some files are named TITLE (file name samples given). TITLE starts with WORK. Answer yes if the rest of TITLE is the title of a chapter or episode of WORK, so the files belong to WORK. Chapter titles are often ordinary phrases, frequently in French, that you may not know: that is expected. Answer no only if you actually know a separate work called TITLE (a sequel, spin-off or side story with its own entry, like "Naruto Shippuden" or "Solo Leveling: Ragnarok"), or if the rest of TITLE is clearly a season or part marker.
- "same_work": answer yes if WORK and TITLE are the same series, written in another language, spelling or romanization. Sequels, spin-offs and different seasons are not the same work.
If you are unsure, answer {"yes": false, "confidence": 0}.`;

const QUESTIONS = new Set(["chapter_of", "same_work"]);

function sanitizeJudge(body) {
  const kind = body?.kind === "ANIME" ? "ANIME" : body?.kind === "MANGA" ? "MANGA" : null;
  const question = QUESTIONS.has(body?.question) ? body.question : null;
  const work = typeof body?.work === "string" ? body.work.trim().slice(0, MAX_TITLE) : "";
  const title = typeof body?.title === "string" ? body.title.trim().slice(0, MAX_TITLE) : "";
  if (!kind || !question || work.length < 2 || title.length < 2) return null;
  const samples = (Array.isArray(body?.samples) ? body.samples : [])
    .filter((s) => typeof s === "string" && s.trim())
    .map((s) => s.trim().slice(0, MAX_TITLE))
    .slice(0, 5);
  return { kind, question, work, title, samples };
}

function validateJudge(answer) {
  const confidence = Math.max(0, Math.min(1, Number(answer?.confidence) || 0));
  return { yes: answer?.yes === true, confidence };
}

const ROUTES = {
  "/v1/match": {
    system: SYSTEM_PROMPT,
    sanitize,
    user: userMessage,
    validate,
    cacheText: (input) =>
      `match|v${PROMPT_VERSION}|${input.kind}|${input.season ?? 0}|${normalizeTitle(input.query)}|` +
      input.candidates.map((c) => c.id).sort((a, b) => a - b).join(","),
    ttl: (result) => (result.match === null ? EMPTY_TTL_MS : MATCH_TTL_MS),
  },
  "/v1/judge": {
    system: JUDGE_PROMPT,
    sanitize: sanitizeJudge,
    user: (input) =>
      JSON.stringify({
        question: input.question,
        kind: input.kind,
        WORK: input.work,
        TITLE: input.title,
        file_name_samples: input.samples,
      }),
    validate: validateJudge,
    cacheText: (input) =>
      `judge|v${PROMPT_VERSION}|${input.question}|${input.kind}|${normalizeTitle(input.work)}|${normalizeTitle(input.title)}`,
    ttl: () => MATCH_TTL_MS,
  },
};

/** Only real candidate ids, a bounded confidence, a few clean aliases. */
function validate(answer, input) {
  const ids = new Set(input.candidates.map((c) => c.id));
  const raw = Number(answer?.match);
  const match = Number.isInteger(raw) && ids.has(raw) ? raw : null;
  const confidence = Math.max(0, Math.min(1, Number(answer?.confidence) || 0));
  const aliases = (Array.isArray(answer?.aliases) ? answer.aliases : [])
    .filter((a) => typeof a === "string" && a.trim().length >= 2)
    .map((a) => a.trim().slice(0, MAX_TITLE))
    .filter((a, i, all) => all.indexOf(a) === i)
    .slice(0, 3);
  return { match, confidence: match === null ? Math.min(confidence, 0.5) : confidence, aliases };
}

// ---------------------------------------------------------------------------
// Shared cache and quota (D1, optional)
// ---------------------------------------------------------------------------

let schemaReady = false;

async function ensureSchema(env) {
  if (!env.DB || schemaReady) return;
  await env.DB.batch([
    env.DB.prepare("CREATE TABLE IF NOT EXISTS answers (k TEXT PRIMARY KEY, v TEXT NOT NULL, e INTEGER NOT NULL)"),
    env.DB.prepare("CREATE TABLE IF NOT EXISTS quota (k TEXT PRIMARY KEY, n INTEGER NOT NULL)"),
  ]);
  schemaReady = true;
}

function normalizeTitle(text) {
  return text
    .toLowerCase()
    .normalize("NFD")
    .replace(/[̀-ͯ]/g, "")
    .replace(/[^a-z0-9぀-ヿ一-鿿가-힯]+/g, " ")
    .trim();
}

async function digest(text) {
  const bytes = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(bytes)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function readCache(env, key) {
  if (!env.DB) return null;
  const row = await env.DB.prepare("SELECT v, e FROM answers WHERE k = ?").bind(key).first();
  if (!row || Date.now() > row.e) return null;
  return JSON.parse(row.v);
}

async function writeCache(env, key, value, ttlMs) {
  if (!env.DB) return;
  await env.DB.prepare("INSERT OR REPLACE INTO answers (k, v, e) VALUES (?, ?, ?)")
    .bind(key, JSON.stringify(value), Date.now() + ttlMs)
    .run();
}

async function withinQuota(env, request) {
  if (!env.DB) return true;
  const ip = request.headers.get("CF-Connecting-IP") || "unknown";
  const day = new Date().toISOString().slice(0, 10);
  const key = `${day}|${ip}`;
  const row = await env.DB.prepare(
    "INSERT INTO quota (k, n) VALUES (?, 1) ON CONFLICT(k) DO UPDATE SET n = n + 1 RETURNING n",
  )
    .bind(key)
    .first();
  return (row?.n ?? 0) <= DAILY_LIMIT_PER_IP;
}

/**
 * Every provider failed. When they all say their daily allowance is spent, the app is told
 * "daily limit" so it waits an hour instead of retrying every few minutes.
 */
function noModel(failures) {
  const spent = failures.length > 0 && failures.every((f) => /quota|per-day|daily|neurons|401|invalid api key/i.test(f));
  return json({ error: spent ? "daily limit reached (providers)" : "no model available", detail: failures }, 429);
}

function json(value, status = 200) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}
