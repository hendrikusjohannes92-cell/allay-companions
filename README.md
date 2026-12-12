# Allay Companions

Find a spirit allay, befriend it, give it a name — and talk to it.

Allay Companions turns the allay into a real survival companion. It follows you, carries a double-chest bag,
guides you to places, finds villages and biomes, lights up dark areas, warns you about monsters and can make
the land around you a little more beautiful. You talk to it in normal chat, in your own words and your own language.

**Fully server-side.** Players join with a vanilla client — no client mod, no resource pack.

## Finding your companion
- Server owners place *spirit allays* in the world (`/allaycompanions spirits here` where you stand, or a list in the config
  and `/allaycompanions spirits place`). They float still and glitter softly, visible from far away.
- Give one an item (right-click, the normal allay way). It bonds with you and asks for a name: type it in chat.
- Wild allays (pillager outposts, woodland mansions) can be befriended the same way.
- Every player can have one companion. It waits when you log out and flies back when you return.

## Talking
Start a chat message with its name: `Pip, take me home`, `Pip, zoek een dorp`, `Pip, how do I make a bed?`

| Ask for | It does |
|---|---|
| remember / forget / list places | saves your position under a name |
| guide me to … | flies ahead with a trail of light, distance in the action bar |
| find a village / desert / mansion … | locates it and guides you there |
| light up this area / a torch | places torches on dark ground: yours first, then from its bag |
| collect oak logs (any item) | picks up dropped items of that kind into its bag |
| open your bag | opens a 54-slot double chest (also: sneak + right-click your allay, or `/companion bag`) |
| make it prettier | flowers, grass or trees — only on natural grass, never next to builds |
| make yourself pink | coloured glow and sparkle trail (16 colours) |
| stay / follow / come | |

It knows the **real recipes of your server**, read from the game data at startup — including modded recipes —
so crafting answers are correct instead of guessed.

## The brain
- **Ollama** (local, free, private): set `llmProvider` to `ollama`, `llmUrl` to `http://127.0.0.1:11434/api/chat`,
  `llmModel` to e.g. `qwen2.5` (7B recommended).
- **Any OpenAI-compatible API**: `llmProvider: openai`, the `/v1/chat/completions` URL, model and `llmApiKey`.
- **None**: `llmProvider: none` — simple keyword rules (bag, stay, follow, come, light, find village, places, recipes).
If the model is slow or down, the rules take over automatically.

## Commands
- `/companion` status · `/companion name <name>` · `/companion bag` · `/companion color <colour|none>` · `/companion places` · `/companion stay|follow`
- Admin: `/allaycompanions reload` · `/allaycompanions spirits place|here`

## Config — `config/allay_companions.json`
LLM settings, feature switches (`allowFetch`, `allowLocate`, `allowTorches`, `allowBeautify`, `dangerWarnings`),
`bagRows` (1–6), `followDistance`, `bondRadius`, the first-join hint text and the spirit spots.

For modpacks (all off or unchanged by default, so a plain install plays the same as before):
`canyonSpacing` (how far apart new canyons are planned, 3000–14000, default 7500), `canyonVariety` (new canyons take
the rock of their climate: limestone, red rock, sandstone or granite) and `terraceBuildings` / `terraceShare` /
`terraceTemplates` (some cliff houses in a gorge village become a wooden building on a wooden terrace: a tavern, a
watchtower, a crane house, or wooden structure templates of other mods listed by id, rebuilt in the village's wood).

Data is stored in the world folder: `allay_companions/players.json` and one bag file per player.

Requires Fabric Loader and Fabric API. Minecraft 26.3. MIT licence — © 2026 Studio Drikus.
