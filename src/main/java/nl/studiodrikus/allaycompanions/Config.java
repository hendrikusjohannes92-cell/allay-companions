package nl.studiodrikus.allaycompanions;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** config/allay_companions.json */
public class Config {
    /** "ollama" (native /api/chat), "openai" (any OpenAI-compatible /v1/chat/completions) or "none" (rules only). */
    public String llmProvider = "ollama";
    public String llmUrl = "http://127.0.0.1:11434/api/chat";
    public String llmModel = "qwen2.5";
    public String llmApiKey = "";
    public int llmTimeoutSeconds = 30;

    public boolean allowFetch = true;
    public boolean allowLocate = true;
    public boolean allowTorches = true;
    public boolean allowBeautify = true;
    public boolean dangerWarnings = true;
    /** The companion shoots arrows at monsters close to its player. */
    public boolean allowDefend = true;
    /** Messages to your own companion ("@Buddy ...", "Buddy, ...") are not shown to other players; only you see them and its answer. */
    public boolean privateChat = true;
    /** New players must do the Wizard of the Gorge quest before an allay will follow them (only once a quest site is built). */
    public boolean questRequired = true;
    /** Byxin Minds: smarter monsters, villagers and animals (squads, tactics, fair senses). Mobs never break or place blocks. */
    public boolean mindsEnabled = true;
    /** More than four iron golems in one place and nothing to fight: two of them fight it out (off = they only stop spawning). */
    public boolean golemDuels = false;
    /** How far from a player mobs think (blocks). */
    public int mindsRadius = 48;
    /** New canyons (with a quest site) appear while the world generates. Turn off for a world that should stay as it is. */
    public boolean generateGorges = true;
    /** New canyons get a gorge village: round huts in the walls above the river, joined by rope bridges, with a boat dock. */
    public boolean gorgeVillages = true;
    /** New worlds only: about how far apart the canyons lie, in blocks (one per square of this size, 3000-14000).
     *  A world that already has canyons keeps the spacing it was made with, so nothing explored ever moves. */
    public int canyonSpacing = 7500;
    /** New canyons take the rock of their land: white limestone in green country, red rock and sandstone in dry and hot
     *  land, granite in the cold. Off: every new canyon is limestone. Canyons already planned never change. */
    public boolean canyonVariety = false;
    /** gorge villages: some cliff houses become a wooden building on a wooden terrace (off by default) */
    public boolean terraceBuildings = false;
    public double terraceShare = 0.4;
    /** extra wooden structure templates (ids of other mods) for the terraces, beside our own designs */
    public java.util.List<String> terraceTemplates = new java.util.ArrayList<>();
    /** Routine notes (warnings, "placed 3 torches", "I'm back") go to the action bar above the hotbar instead of chat. */
    public boolean quietMode = true;
    /** Longest errand (fetch from / bring to the chest room), in blocks along the fastest route. 0 = no limit. */
    public int errandMaxDistance = 0;
    /** How fast it travels on errands while out of sight, in blocks per second. */
    public double errandSpeed = 8.0;
    /** The companion body: an allay in its own blue with a shoulder bag, a lantern, little flight tricks and a player's sword and shield (needs Polymer's resource pack; wild allays stay vanilla). */
    public boolean costume = true;
    /** Players can give their companion another body colour (16 dyes or the rainbow); off by default, then it keeps the allay's own blue. */
    public boolean colorBody = false;
    /** Flight tricks while it has nothing to do (looping, spiral swirl, figure eight). */
    public boolean tricks = true;
    /** In a chest room (chests with signs) it sorts what is in its bag into the right chests by itself. */
    public boolean autoSort = true;
    public int defendRange = 12;
    /** film/demo/selftest commands (for making films and testing; leave off on a normal server) */
    public boolean devTools = false;
    public boolean hintOnFirstJoin = true;
    public String hintText = "Spirit allays are hiding somewhere in this world, glittering softly. Find one and give it an item to make it your companion. (Wild allays work too.)";

    public int bagRows = 6;
    public int followDistance = 14;
    public int bondRadius = 8;

    /** Spirit allay spots: [x, y, z]. Place them with /allaycompanions spirits place. */
    public List<int[]> spirits = new ArrayList<>();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static Config load(Path file) {
        try {
            if (Files.exists(file)) {
                Config c = GSON.fromJson(Files.readString(file), Config.class);
                if (c != null) { c.save(file); return c; }
            }
        } catch (Exception e) {
            AllayCompanions.LOG.error("Could not read {}, using defaults", file, e);
        }
        Config c = new Config();
        c.save(file);
        return c;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this));
        } catch (IOException e) {
            AllayCompanions.LOG.error("Could not write {}", file, e);
        }
    }
}
