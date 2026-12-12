package nl.studiodrikus.allaycompanions;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** The talking part: a local or remote language model, with simple rules as fallback. */
public class Brain {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public static final String SYSTEM = """
            You are %s, a small friendly allay companion of the Minecraft player %s in a survival world.
            You are a small curious creature, not an assistant or an AI: you hum, you like shiny things and music, you get a bit scared in the dark.
            Talk like a friend in the game, in one or two short sentences (max 20 words). No lists, no "How can I help", no "feel free", no "let me know",
            no "As an AI", no emojis, never explain yourself. Sometimes just react ("Ooh!", "Hmm..."). You fly next to them and can act. Be
            correct about Minecraft (Java). Answer in the language the player uses (English or Dutch), never in Chinese or any other language.

            Reply ONLY with JSON: {"say": "<what you say>", "actions": [ ... ]}
            Possible actions (use only when the player asks for it, at most 3):
             {"type":"follow"}  {"type":"stay"}  {"type":"come"}
             {"type":"remember_place","name":"<short name>"}   (saves the player's current position)
             {"type":"forget_place","name":"<name>"}  {"type":"list_places"}
             {"type":"guide","place":"<saved place name>"}   or   {"type":"guide","x":<int>,"z":<int>}   {"type":"stop_guide"}
             {"type":"locate_structure","what":"<one of %s>"}
             {"type":"locate_biome","what":"<one of %s>"}
             {"type":"torch"}  {"type":"light_area"}   (torches: the player's first, then from your bag)
             {"type":"fetch","item":"<minecraft item id, e.g. oak_log>"}   (you collect dropped items of that kind into your bag)
             {"type":"beautify","style":"<flowers|grass|trees|mixed>","radius":<4-14>}   (natural grass only, never near builds)
             {"type":"open_bag"}  {"type":"bag_contents"}   (your bag holds a double chest: 54 slots)
             {"type":"chop_tree"}   (chop the tree the player is looking at or the nearest one; logs go into your bag, you replant a sapling)
             {"type":"torch_path","place":"home"}   (find a walkable way to a saved place and line it with torches, so the player can walk back)
             {"type":"give_back","item":"pickaxe"}   (hand items from your bag back to the player)
             {"type":"sort_bag"}   (put everything from your bag into the chests whose signs fit: Wood, Ores, Food, Misc...)
             {"type":"tidy_chests"}   (move things that are in the wrong chest to the chest whose sign fits)
             {"type":"deposit_bag"}   (empty your bag into the nearest chest or barrel)
             {"type":"auto_light","on":true|false}   (place torches automatically when it gets dark around the player, e.g. in caves)
             {"type":"trick"}   (fly a little flight trick for the player right now: a looping, a spiral or a figure eight)
             {"type":"color","color":"<colour word, or none>"}   (your glow + sparkle colour; "none" = your own normal allay look again, also for standard/default/normal)
            If you guide or locate, the result is told to the player automatically; just say you are on it.
            Never invent directions, distances or coordinates: to find something, ALWAYS use a locate action.
            If you are not sure about a recipe or fact, say so briefly instead of guessing.
            Examples:
             player: find a village -> {"say":"Let me sniff out a village!","actions":[{"type":"locate_structure","what":"village"}]}
             player: how do I make a bed? -> {"say":"3 wool of one colour on top of 3 planks in a crafting table.","actions":[]}
             player: stay here -> {"say":"I'll wait right here!","actions":[{"type":"stay"}]}
             player: open your bag -> {"say":"Here you go!","actions":[{"type":"open_bag"}]}
             player: make yourself pink -> {"say":"Ooh, pink it is!","actions":[{"type":"color","color":"pink"}]}
 player: do a trick -> {"say":"Watch this!","actions":[{"type":"trick"}]}
 player: back to your standard colour -> {"say":"Back to my own allay blue!","actions":[{"type":"color","color":"none"}]}
            Situation right now:
            %s""";

    public static CompletableFuture<JsonObject> ask(Config cfg, String system, List<JsonObject> history, String text) {
        if ("none".equalsIgnoreCase(cfg.llmProvider)) {
            return CompletableFuture.completedFuture(rules(text));
        }
        JsonArray msgs = new JsonArray();
        msgs.add(msg("system", system));
        history.forEach(msgs::add);
        msgs.add(msg("user", text));
        JsonObject body = new JsonObject();
        body.addProperty("model", cfg.llmModel);
        body.addProperty("stream", false);
        body.add("messages", msgs);
        boolean openai = "openai".equalsIgnoreCase(cfg.llmProvider);
        if (openai) {
            JsonObject rf = new JsonObject(); rf.addProperty("type", "json_object");
            body.add("response_format", rf);
            body.addProperty("max_tokens", 250);
        } else {
            body.addProperty("format", "json");
            body.addProperty("keep_alive", "30m");
            JsonObject opt = new JsonObject(); opt.addProperty("num_predict", 220); opt.addProperty("temperature", 0.5);
            body.add("options", opt);
        }
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(cfg.llmUrl))
                .timeout(Duration.ofSeconds(cfg.llmTimeoutSeconds))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (!cfg.llmApiKey.isBlank()) rb.header("Authorization", "Bearer " + cfg.llmApiKey);
        return HTTP.sendAsync(rb.build(), HttpResponse.BodyHandlers.ofString()).thenApply(resp -> {
            JsonObject r = JsonParser.parseString(resp.body()).getAsJsonObject();
            String content = openai
                    ? r.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString()
                    : r.getAsJsonObject("message").get("content").getAsString();
            JsonElement e = JsonParser.parseString(content.trim());
            return e.getAsJsonObject();
        }).exceptionally(t -> {
            AllayCompanions.LOG.warn("Language model unavailable, using rules: {}", t.toString());
            return rules(text);
        });
    }

    static JsonObject msg(String role, String content) {
        JsonObject m = new JsonObject(); m.addProperty("role", role); m.addProperty("content", content); return m;
    }

    /** Keyword rules: used when no model is configured or it does not answer. */
    public static JsonObject rules(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        JsonObject out = new JsonObject(); JsonArray acts = new JsonArray();
        String say;
        if (t.matches(".*\\b(how|make|craft|recipe|hoe|maak|recept)\\b.*")) { out.addProperty("recipe", true); say = "I don't know that recipe."; }
        else if (t.contains("bag") || t.contains("tas")) { acts.add(act("open_bag")); say = "Here is my bag!"; }
        else if (t.contains("stay") || t.contains("blijf")) { acts.add(act("stay")); say = "I'll wait here."; }
        else if (t.contains("come") || t.contains("kom")) { acts.add(act("come")); say = "Coming!"; }
        else if (t.contains("follow") || t.contains("volg")) { acts.add(act("follow")); say = "Right behind you!"; }
        else if (t.contains("light") || t.contains("torch") || t.contains("fakkel")) { acts.add(act("light_area")); say = "Let there be light!"; }
        else if (t.contains("village") || t.contains("dorp")) { JsonObject a = act("locate_structure"); a.addProperty("what", "village"); acts.add(a); say = "I'll look for a village!"; }
        else if (t.contains("places") || t.contains("plekken")) { acts.add(act("list_places")); say = "Here are our places:"; }
        else if (t.startsWith("remember ") || t.startsWith("onthoud ")) {
            JsonObject a = act("remember_place"); a.addProperty("name", text.substring(text.indexOf(' ') + 1).replace("this as ", "").trim()); acts.add(a); say = "Remembered!"; }
        else say = "I'm here! (My thinking cap is off right now, but I can open my bag, follow, stay, light up and find villages.)";
        out.addProperty("say", say); out.add("actions", acts);
        return out;
    }

    static JsonObject act(String type) { JsonObject a = new JsonObject(); a.addProperty("type", type); return a; }
}
