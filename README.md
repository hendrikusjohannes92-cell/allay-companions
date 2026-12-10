# Allay Companions

**Find a spirit. Earn a friend.**

Every world keeps a few small lights. In this one, they are allays, and someone has taken them away.

**Allay Companions** turns the allay into a real companion: one that follows you, talks with you, carries your things, guards you and always knows the way home. But a friend like that is not handed out. You earn it.

It is fully **server-side**. Players join with a normal Minecraft client, no mod needed.

Download: [Modrinth](https://modrinth.com/mod/allay-companions) · [CurseForge](https://www.curseforge.com/minecraft/mc-mods/allay-companions)

---

## The road to your companion

**The canyons.** New worlds grow deep, green canyons through tall white massifs: layered limestone walls with ivy and moss, ledges full of bushes, and a turquoise river at the bottom that always stays at sea level. They generate with the world, so they are simply there to be found.

**The gorge villages.** Most canyons hide a small village: wooden cliff houses on rough rock ledges, each with a veranda, a door, a bed and its own villager, joined by sagging rope bridges high above the water. You can walk from house to house without a single jump. Their wood follows the land around the canyon (spruce, oak, birch, cherry, jungle, acacia, dark oak or mangrove).

**The spirits.** Somewhere in those walls, spirit allays hide, glittering softly. Find one and it asks the same thing every time: *free us from the Wizard.*

**The villages.** Walk into a gorge village and the villagers tell you the same story: the quest starts for that gorge.

**The vultures.** Griffon vultures circle the rim. Only they know where the Wizard hides. One of their chicks has fallen onto a ledge. Carry it back to the nest and the vultures soar to the snowy peak, where the magic wall in front of a cave breaks.

**The Wizard of the Gorge.** He waits in an ice cave at the top. He splits into copies, and he gets stronger with every player who comes along. Find the real one and strike true.

**Your companion.** When he falls, the freed allays sing, and one of them chooses you.

---

## What your allay does

Talk to it in chat by starting with its name: *"Pip, follow me"*, *"Pip, where is diamond level?"*

- **It listens.** When you speak to it, it flies in front of you, faces you and answers.
- **It follows you**, also over long distances, and it can wait at home or at any spot you give it.
- **It carries a bag** the size of a double chest, which you can open anywhere.
- **It gathers** what you drop and sorts its bag into your chest room by sign (Wood, Ores, Food, Stone...).
- **It guides you** to places it remembers, or to villages and biomes it finds for you.
- **It lights the way**: torches in the dark, or a torch path all the way home.
- **It warns you** when monsters come near, and it draws one away with its own little bow.
- **It chops trees**, replants a sapling and helps with strip mining.
- **It's yours**: give it a name, and a colour.

It talks through a **local AI model** (Ollama) or any **OpenAI-compatible** service. Without one, it understands the most common requests through built-in rules, in English and Dutch. Out of the box it only looks for Ollama on the server itself (127.0.0.1); nothing is sent anywhere else unless the server owner configures an outside service.

---

## A world that pushes back, fairly

So the grind stays fair, the rest of the world got smarter too (**Byxin Minds**):

- **Zombies hunt as a squad**: some come at you head on, others go around the side, until the ring closes.
- **Skeletons** keep their distance and spread out to find a clear shot.
- **A creeper waits** while you watch it. Look away, and it comes.
- **Villagers look after each other**: hurt one and they flee together while the golem comes.
- **Raids come as an army.** They gather, take on the golem first, hold a line of crossbows and keep their casters safe behind.
- **Herds remember**: strike one cow and they all run.
- **Every hostile mob thinks for itself**, in the Nether and the End too: piglins, hoglins, blazes, ghasts, endermen, shulkers, phantoms, slimes, vexes, and even the bosses. We won't spoil how.
- **Iron golems are real guardians**: stronger, smarter about which raider to take first, and never lured away from their village. A golem only turns on you if you hurt a villager or the golem itself. **Iron farms still work**: in lava a golem goes down in seconds and drops its iron as usual.

Monsters have fair senses (sight, sound and scent), and **mobs never break or place blocks.**

---

## Requirements

- Minecraft **26.3**, Fabric Loader **0.20+**, **Fabric API**, Java **25**
- Server-side only. Players need no mod.
- Optional: **Polymer** (polymer-resource-pack) for the vulture models, sent to players automatically
- Optional: an AI model for free conversation, either Ollama on the server or an OpenAI-compatible API key

## Configuration

Everything lives in `config/allay_companions.json`: the AI provider and model, whether new players need the quest (`questRequired`), whether canyons generate (`generateGorges`), whether they get villages (`gorgeVillages`), Byxin Minds on or off (`mindsEnabled`) and its range, bag size, follow distance, which helpers are allowed (fetching, locating, torches, defending) and more. After editing, run `/allaycompanions reload`.

Player commands: `/companion name <name>`, `/companion bag`, `/companion color <color>`, `/companion places`, `/companion stay`, `/companion follow`. Or simply talk to it.

## Building

```
./gradlew build
```

The jar lands in `build/libs/`. Requires JDK 25.

## License

MIT, see [LICENSE](LICENSE). Made by Studio Drikus.
