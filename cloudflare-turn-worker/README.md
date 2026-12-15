# KidShield Cloudflare TURN Worker (15 Dec 2026)

Video lag khatam karne ke liye: Firebase data ke liye, Cloudflare TURN video relay ke liye.
Cloudflare Realtime TURN: har mahine 1,000 GB free, uske baad $0.05/GB.

## Setup (ek baar, ~10 minute)
1. https://dash.cloudflare.com par free account banao / login karo.
2. Left menu: **Realtime → TURN Server** → **Create TURN key** (naam: kidshield).
   Key ID aur secret dikhega — secret sirf ek baar dikhta hai, sambhal kar rakho, chat me mat bhejo.
3. Computer par is folder me:
   - `npx wrangler login`
   - `npx wrangler secret put TURN_KEY_ID` (key ID dalo)
   - `npx wrangler secret put TURN_KEY_API_TOKEN` (secret dalo)
   - `npx wrangler secret put APP_ACCESS_TOKEN` (koi lamba random password khud banao, yehi app me dalega)
   - `npx wrangler deploy`
4. Deploy ke baad URL milega, jaise `https://kidshield-turn.<tumhara-naam>.workers.dev`
5. Parent app → Live Monitor → TURN settings me Worker URL aur wahi APP_ACCESS_TOKEN dalo.
   App dono phone ke liye temporary TURN password khud le lega. Secret key phone par kabhi nahi jayegi.

## Test
`curl -H "X-KidShield-Token: <token>" https://kidshield-turn.<naam>.workers.dev/ice-servers`
Jawab me iceServers ki list aani chahiye (stun + turn urls, username, credential).
