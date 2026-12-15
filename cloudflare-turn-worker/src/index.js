// KidShield Cloudflare TURN credential Worker.
// Secrets (wrangler secret put): TURN_KEY_ID, TURN_KEY_API_TOKEN, APP_ACCESS_TOKEN
// The app sends header X-KidShield-Token; this Worker returns short-lived
// ICE servers from Cloudflare Realtime TURN. The long-term TURN secret
// never reaches the phone.

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname !== "/ice-servers") {
      return json({ error: "not found" }, 404);
    }
    if (!env.TURN_KEY_ID || !env.TURN_KEY_API_TOKEN || !env.APP_ACCESS_TOKEN) {
      return json({ error: "worker not configured" }, 500);
    }
    const token = request.headers.get("X-KidShield-Token") || "";
    if (!timingSafeEqual(token, env.APP_ACCESS_TOKEN)) {
      return json({ error: "unauthorized" }, 401);
    }

    const ttl = 3600; // 1 hour, plenty for one viewing session
    const res = await fetch(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${env.TURN_KEY_ID}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${env.TURN_KEY_API_TOKEN}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ ttl }),
      }
    );
    if (!res.ok) {
      return json({ error: "cloudflare turn error", status: res.status }, 502);
    }
    const data = await res.json();
    return json(data, 200);
  },
};

function json(obj, status) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}
