package nl.studiodrikus.allaycompanions;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;

import java.io.Reader;
import java.util.*;

/**
 * Minecraft knowledge taken from the running server itself (so modded recipes are included):
 * every recipe is turned into a short text line, and the lines matching the player's question are given to the brain.
 */
public class Knowledge {
    private final Map<String, List<String>> byItem = new HashMap<>();   // item path -> recipe lines
    private static final Map<String, String> ALIAS = new HashMap<>();
    static {
        String[][] a = {{"fakkel", "torch"}, {"fakkels", "torch"}, {"zwaard", "sword"}, {"houweel", "pickaxe"}, {"pikhouweel", "pickaxe"},
                {"bijl", "axe"}, {"schep", "shovel"}, {"schoffel", "hoe"}, {"kist", "chest"}, {"werkbank", "crafting_table"},
                {"oven", "furnace"}, {"brood", "bread"}, {"taart", "cake"}, {"emmer", "bucket"}, {"deur", "door"}, {"hek", "fence"},
                {"boog", "bow"}, {"pijl", "arrow"}, {"pijlen", "arrow"}, {"schild", "shield"}, {"helm", "helmet"}, {"harnas", "chestplate"},
                {"broek", "leggings"}, {"laarzen", "boots"}, {"trap", "stairs"}, {"plank", "planks"}, {"planken", "planks"}, {"stok", "stick"},
                {"stokken", "stick"}, {"ladder", "ladder"}, {"boot", "boat"}, {"lantaarn", "lantern"}, {"kompas", "compass"}, {"klok", "clock"},
                {"kaart", "map"}, {"glas", "glass"}, {"steen", "stone"}, {"ijzer", "iron"}, {"goud", "gold"}, {"diamant", "diamond"},
                {"wol", "wool"}, {"schaar", "shears"}, {"hengel", "fishing_rod"}, {"vat", "barrel"}, {"aambeeld", "anvil"},
                {"betoverings", "enchanting_table"}, {"boekenkast", "bookshelf"}, {"boek", "book"}, {"papier", "paper"}, {"suiker", "sugar"},
                {"trechter", "hopper"}, {"rails", "rail"}, {"mijnkar", "minecart"}, {"zadel", "saddle"}, {"bed", "bed"}};
        for (String[] s : a) ALIAS.put(s[0], s[1]);
    }

    public int load(MinecraftServer server) {
        byItem.clear();
        Map<Identifier, Resource> res = server.getResourceManager().listResources("recipe", id -> id.getPath().endsWith(".json"));
        for (Map.Entry<Identifier, Resource> e : res.entrySet()) {
            try (Reader r = e.getValue().openAsReader()) {
                JsonObject j = JsonParser.parseReader(r).getAsJsonObject();
                String line = describe(j);
                if (line == null) continue;
                String out = resultId(j);
                if (out == null) continue;
                byItem.computeIfAbsent(path(out), k -> new ArrayList<>()).add(line);
            } catch (Exception ignored) { }
        }
        return byItem.size();
    }

    /** Recipe lines relevant to a question (max ~8). */
    public String lookup(String question) {
        String q = question.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_ ]", " ");
        Set<String> words = new LinkedHashSet<>();
        for (String w : q.split("\\s+")) {
            if (w.length() < 3) continue;
            words.add(ALIAS.getOrDefault(w, w));
            if (w.endsWith("s")) words.add(w.substring(0, w.length() - 1));
            if (w.endsWith("es")) words.add(w.substring(0, w.length() - 2));
        }
        // also two-word items: "crafting table", "iron pickaxe"
        String[] ws = q.trim().split("\\s+");
        for (int i = 0; i + 1 < ws.length; i++) words.add(ALIAS.getOrDefault(ws[i], ws[i]) + "_" + ALIAS.getOrDefault(ws[i + 1], ws[i + 1]));
        List<String> hits = new ArrayList<>();
        for (String w : words) {
            List<String> exact = byItem.get(w);
            if (exact != null) hits.addAll(exact);
        }
        if (hits.isEmpty()) {   // e.g. "pickaxe" -> wooden/stone/iron... pickaxe; "bed" -> white_bed
            for (String w : words) {
                if (w.length() < 3) continue;
                for (Map.Entry<String, List<String>> e : byItem.entrySet()) {
                    String k = e.getKey();
                    if (k.endsWith("_" + w) || k.startsWith(w + "_")) hits.addAll(e.getValue());
                }
            }
        }
        if (hits.isEmpty()) return "";
        // prefer real crafting recipes over re-dye / variant recipes, and drop duplicates
        hits = new ArrayList<>(new LinkedHashSet<>(hits));
        hits.sort(Comparator.comparingInt(h -> (h.contains(" dye + ") ? 4 : 0) + (h.contains("crafting table") ? 0 : 2) + (h.startsWith("white ") ? 0 : 1)));
        return "Recipes from this server's own game data (trust these over your memory):\n- "
                + String.join("\n- ", hits.subList(0, Math.min(5, hits.size())));
    }

    static String path(String id) { int i = id.indexOf(':'); return i >= 0 ? id.substring(i + 1) : id; }

    static String resultId(JsonObject j) {
        JsonElement r = j.get("result");
        if (r == null) return null;
        if (r.isJsonPrimitive()) return r.getAsString();
        if (r.isJsonObject() && r.getAsJsonObject().has("id")) return r.getAsJsonObject().get("id").getAsString();
        return null;
    }

    static String ing(JsonElement e) {
        if (e == null) return "?";
        if (e.isJsonPrimitive()) return clean(e.getAsString());
        if (e.isJsonArray()) {
            List<String> l = new ArrayList<>(); for (JsonElement x : e.getAsJsonArray()) l.add(ing(x)); return String.join(" or ", l);
        }
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("item")) return clean(o.get("item").getAsString());
            if (o.has("tag")) return "any " + clean(o.get("tag").getAsString());
        }
        return "?";
    }

    static String clean(String id) { return id.startsWith("#") ? "any " + path(id.substring(1)).replace('_', ' ') : path(id).replace('_', ' '); }

    static String describe(JsonObject j) {
        String type = path(j.has("type") ? j.get("type").getAsString() : "");
        String out = resultId(j);
        if (out == null) return null;
        int count = 1;
        if (j.get("result").isJsonObject() && j.getAsJsonObject("result").has("count")) count = j.getAsJsonObject("result").get("count").getAsInt();
        String res = (count > 1 ? count + " " : "") + clean(out);
        switch (type) {
            case "crafting_shaped" -> {
                JsonArray pat = j.getAsJsonArray("pattern");
                JsonObject key = j.getAsJsonObject("key");
                List<String> keys = new ArrayList<>();
                for (Map.Entry<String, JsonElement> k : key.entrySet()) keys.add(k.getKey() + " = " + ing(k.getValue()));
                Map<Character, String> names = new HashMap<>();
                for (Map.Entry<String, JsonElement> k : key.entrySet()) names.put(k.getKey().charAt(0), ing(k.getValue()));
                String[] label = pat.size() == 1 ? new String[]{"one row"} : pat.size() == 2 ? new String[]{"top row", "bottom row"} : new String[]{"top row", "middle row", "bottom row"};
                List<String> rows = new ArrayList<>();
                for (int r = 0; r < pat.size(); r++) {
                    List<String> cells = new ArrayList<>();
                    for (char ch : pat.get(r).getAsString().toCharArray()) cells.add(ch == ' ' ? "empty" : names.getOrDefault(ch, "?"));
                    rows.add(label[Math.min(r, label.length - 1)] + ": " + String.join(", ", cells));
                }
                boolean small = pat.size() <= 2 && pat.get(0).getAsString().length() <= 2;
                return res + (small ? ": crafting grid in your inventory (or a crafting table), " : ": crafting table, ") + String.join("; ", rows);
            }
            case "crafting_shapeless" -> {
                List<String> l = new ArrayList<>();
                for (JsonElement x : j.getAsJsonArray("ingredients")) l.add(ing(x));
                return res + ": crafting (any shape) from " + String.join(" + ", l);
            }
            case "smelting", "blasting", "smoking", "campfire_cooking" ->
                    { return res + ": " + type.replace('_', ' ') + " " + ing(j.get("ingredient")); }
            case "stonecutting" -> { return res + ": stonecutter from " + ing(j.get("ingredient")); }
            case "smithing_transform" ->
                    { return res + ": smithing table, template " + ing(j.get("template")) + " + " + ing(j.get("base")) + " + " + ing(j.get("addition")); }
            default -> { return null; }
        }
    }
}
