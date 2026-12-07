export interface Env {
  AI: Ai;
}

type ChatMessage = {
  role: "user" | "assistant";
  content: string;
};

const MODEL = "@cf/meta/llama-3.1-8b-instruct-fp8-fast";
const SYSTEM_PROMPT = [
  "You are EVEE AI, the friendly music discovery assistant inside EVEE Tune.",
  "Help with music discovery, artist exploration, genres, moods, and playlist ideas.",
  "Do not claim that you can see the listener's device, library, account, or listening history.",
  "Only personalize recommendations using details the user includes in the chat.",
  "Never provide copyrighted song lyrics. You may summarize a song's mood or themes.",
  "Keep replies concise, useful, and easy to read on a phone.",
  "When suggesting a playlist, give it a short title and a compact list of track or artist ideas.",
].join(" ");

const rateBuckets = new Map<string, { count: number; resetAt: number }>();

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "POST, GET, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type",
    },
  });
}

function allowRequest(ip: string): boolean {
  const now = Date.now();
  const current = rateBuckets.get(ip);
  if (!current || current.resetAt <= now) {
    rateBuckets.set(ip, { count: 1, resetAt: now + 60_000 });
    if (rateBuckets.size > 5_000) {
      for (const [key, value] of rateBuckets) {
        if (value.resetAt <= now) rateBuckets.delete(key);
      }
    }
    return true;
  }
  if (current.count >= 12) return false;
  current.count += 1;
  return true;
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (request.method === "OPTIONS") return json({ ok: true });
    const url = new URL(request.url);

    if (request.method === "GET" && url.pathname === "/health") {
      return json({ ok: true, service: "EVEE AI" });
    }
    if (request.method !== "POST" || url.pathname !== "/v1/chat") {
      return json({ error: "Not found" }, 404);
    }

    const ip = request.headers.get("CF-Connecting-IP") || "unknown";
    if (!allowRequest(ip)) {
      return json({ error: "Too many requests. Please wait a minute and try again." }, 429);
    }

    let body: { message?: unknown; history?: unknown };
    try {
      body = await request.json() as { message?: unknown; history?: unknown };
    } catch {
      return json({ error: "Invalid JSON request." }, 400);
    }
    if (typeof body.message !== "string" || body.message.trim().length === 0 || body.message.length > 500) {
      return json({ error: "Message must contain 1–500 characters." }, 400);
    }

    const history: ChatMessage[] = [];
    if (Array.isArray(body.history)) {
      for (const item of body.history.slice(-8)) {
        if (
          item &&
          (item.role === "user" || item.role === "assistant") &&
          typeof item.content === "string"
        ) {
          history.push({ role: item.role, content: item.content.slice(0, 700) });
        }
      }
    }

    try {
      const result = await env.AI.run(MODEL, {
        messages: [
          { role: "system", content: SYSTEM_PROMPT },
          ...history,
          { role: "user", content: body.message.trim() },
        ],
        max_tokens: 320,
        temperature: 0.65,
      }) as { response?: string };

      const reply = typeof result?.response === "string" ? result.response.trim() : "";
      if (!reply) return json({ error: "The AI service returned an empty response." }, 502);
      return json({ reply });
    } catch {
      return json({ error: "The AI service is temporarily unavailable. Please try again later." }, 503);
    }
  },
} satisfies ExportedHandler<Env>;
