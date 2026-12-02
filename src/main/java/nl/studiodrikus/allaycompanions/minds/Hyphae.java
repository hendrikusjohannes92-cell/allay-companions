package nl.studiodrikus.allaycompanions.minds;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Hyphae v2.0 in Java: the behaviour-tree engine of ByxIn (Bombyx hyphae/behavior_tree.h, bt_loader.h,
 * condition_expr.h), with the same .bt.json format and the same condition language, so a tree written for one
 * runs in the other.
 *
 * Node types: sequence, selector, parallel (success_threshold, failure_threshold), condition ("check": an
 * expression over the world model), action ("topic" + "payload"), retry (max_attempts), timeout (timeout_ms),
 * invert, repeat (count).
 *
 * Fail-safe like the original: a key the world model does not have is "undefined"; undefined is false, ordering
 * comparisons with a non-number are false, so a guard can never pass on missing state. Malformed expressions throw
 * when the tree is loaded, never while it runs.
 */
public final class Hyphae {
    private Hyphae() {}

    public enum Status { SUCCESS, FAILURE, RUNNING }

    /** What a tree reads (the world model) and does (actions by topic). */
    public interface Context {
        Object get(String key);                                   // null = undefined
        Status act(String topic, JsonObject payload);
        long nowMs();
    }

    public abstract static class Node {
        String name = "";
        public abstract Status tick(Context c);
        public void reset() {}
    }

    // ------------------------------------------------------------------ composites
    abstract static class Composite extends Node {
        final List<Node> children = new ArrayList<>();
        int current;
        @Override public void reset() { for (Node n : children) n.reset(); current = 0; }
    }
    static final class Sequence extends Composite {
        @Override public Status tick(Context c) {
            while (current < children.size()) {
                Status s = children.get(current).tick(c);
                if (s == Status.RUNNING) return s;
                if (s == Status.FAILURE) { current = 0; return s; }
                current++;
            }
            current = 0; return Status.SUCCESS;
        }
    }
    static final class Selector extends Composite {
        @Override public Status tick(Context c) {
            while (current < children.size()) {
                Status s = children.get(current).tick(c);
                if (s == Status.RUNNING) return s;
                if (s == Status.SUCCESS) { current = 0; return s; }
                current++;
            }
            current = 0; return Status.FAILURE;
        }
    }
    static final class Parallel extends Composite {
        final int successThreshold, failureThreshold;
        Parallel(int s, int f) { successThreshold = s; failureThreshold = f; }
        @Override public Status tick(Context c) {
            int ok = 0, bad = 0;
            for (Node n : children) { Status s = n.tick(c); if (s == Status.SUCCESS) ok++; else if (s == Status.FAILURE) bad++; }
            int need = successThreshold < 0 ? children.size() : successThreshold;
            if (bad >= failureThreshold) { reset(); return Status.FAILURE; }
            if (ok >= need) { reset(); return Status.SUCCESS; }
            return Status.RUNNING;
        }
    }

    // ------------------------------------------------------------------ leaves
    static final class Condition extends Node {
        final Expr expr;
        Condition(Expr e) { expr = e; }
        @Override public Status tick(Context c) { return Expr.truthy(expr.eval(c::get)) ? Status.SUCCESS : Status.FAILURE; }
    }
    static final class Action extends Node {
        final String topic; final JsonObject payload;
        Action(String t, JsonObject p) { topic = t; payload = p; }
        @Override public Status tick(Context c) { return c.act(topic, payload); }
    }

    // ------------------------------------------------------------------ decorators
    abstract static class Decorator extends Node {
        Node child;
        @Override public void reset() { child.reset(); }
    }
    static final class Invert extends Decorator {
        @Override public Status tick(Context c) {
            Status s = child.tick(c);
            return s == Status.SUCCESS ? Status.FAILURE : s == Status.FAILURE ? Status.SUCCESS : s;
        }
    }
    static final class Retry extends Decorator {
        final int max; int tries;
        Retry(int m) { max = m; }
        @Override public Status tick(Context c) {
            Status s = child.tick(c);
            if (s == Status.FAILURE && ++tries < max) { child.reset(); return Status.RUNNING; }
            tries = 0; return s;
        }
        @Override public void reset() { super.reset(); tries = 0; }
    }
    static final class Repeat extends Decorator {
        final int count; int done;
        Repeat(int n) { count = n; }
        @Override public Status tick(Context c) {
            Status s = child.tick(c);
            if (s == Status.FAILURE) { done = 0; return s; }
            if (s == Status.SUCCESS && ++done >= count) { done = 0; return s; }
            if (s == Status.SUCCESS) child.reset();
            return Status.RUNNING;
        }
        @Override public void reset() { super.reset(); done = 0; }
    }
    static final class Timeout extends Decorator {
        final long ms; long started = -1;
        Timeout(long m) { ms = m; }
        @Override public Status tick(Context c) {
            if (started < 0) started = c.nowMs();
            if (c.nowMs() - started > ms) { reset(); return Status.FAILURE; }
            Status s = child.tick(c);
            if (s != Status.RUNNING) started = -1;
            return s;
        }
        @Override public void reset() { super.reset(); started = -1; }
    }

    // ------------------------------------------------------------------ the loader (bt_loader.h)
    public static Node load(String json) { return parse(JsonParser.parseString(json)); }

    public static Node parse(JsonElement e) {
        if (!e.isJsonObject() || !e.getAsJsonObject().has("type")) throw new IllegalArgumentException("BTLoader: node missing \"type\" field");
        JsonObject j = e.getAsJsonObject();
        String type = j.get("type").getAsString();
        Node n = switch (type) {
            case "sequence" -> children(new Sequence(), j);
            case "selector" -> children(new Selector(), j);
            case "parallel" -> children(new Parallel(intOr(j, "success_threshold", -1), intOr(j, "failure_threshold", 1)), j);
            case "condition" -> new Condition(Expr.parse(j.has("check") ? j.get("check").getAsString() : "false"));
            case "action" -> new Action(j.has("topic") ? j.get("topic").getAsString() : "", j.has("payload") && j.get("payload").isJsonObject() ? j.getAsJsonObject("payload") : new JsonObject());
            case "retry" -> child(new Retry(intOr(j, "max_attempts", 3)), j);
            case "timeout" -> child(new Timeout(intOr(j, "timeout_ms", 1000)), j);
            case "invert" -> child(new Invert(), j);
            case "repeat" -> child(new Repeat(intOr(j, "count", 1)), j);
            default -> throw new IllegalArgumentException("BTLoader: unknown node type: " + type);
        };
        n.name = j.has("name") ? j.get("name").getAsString() : "";
        return n;
    }
    static int intOr(JsonObject j, String k, int d) { return j.has(k) ? j.get(k).getAsInt() : d; }
    static Node children(Composite c, JsonObject j) {
        if (!j.has("children") || !j.get("children").isJsonArray()) throw new IllegalArgumentException("BTLoader: composite node needs \"children\"");
        for (JsonElement ch : j.getAsJsonArray("children")) c.children.add(parse(ch));
        return c;
    }
    static Node child(Decorator d, JsonObject j) {
        if (!j.has("child")) throw new IllegalArgumentException("BTLoader: decorator needs \"child\"");
        d.child = parse(j.get("child"));
        return d;
    }

    // ------------------------------------------------------------------ condition expressions (condition_expr.h)
    /** A compiled expression: given the world model, its value (null = undefined). */
    public interface Expr {
        Object eval(Function<String, Object> world);

        static boolean truthy(Object v) {
            if (v == null) return false;
            if (v instanceof Boolean b) return b;
            if (v instanceof Number n) return n.doubleValue() != 0;
            if (v instanceof String s) return !s.isEmpty();
            return true;
        }
        Object NULL = new Object() { @Override public String toString() { return "null"; } };

        static Expr parse(String src) { return new ExprParser(src).parseAll(); }
    }

    static final class ExprParser {
        final String s; int i;
        ExprParser(String s) { this.s = s; }
        RuntimeException err(String m) { return new IllegalArgumentException("ConditionExpr: " + m + " at " + i + " in \"" + s + "\""); }
        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        boolean eat(String t) { ws(); if (s.startsWith(t, i)) { i += t.length(); return true; } return false; }

        Expr parseAll() {
            Expr e = or();
            ws();
            if (i != s.length()) throw err("unexpected text");
            return e;
        }
        Expr or() {
            Expr l = and();
            while (eat("||")) { Expr a = l, b = and(); l = w -> Expr.truthy(a.eval(w)) || Expr.truthy(b.eval(w)); }
            return l;
        }
        Expr and() {
            Expr l = unary();
            while (eat("&&")) { Expr a = l, b = unary(); l = w -> Expr.truthy(a.eval(w)) && Expr.truthy(b.eval(w)); }
            return l;
        }
        Expr unary() {
            ws();
            if (i < s.length() && s.charAt(i) == '!' && !s.startsWith("!=", i)) { i++; Expr e = unary(); return w -> !Expr.truthy(e.eval(w)); }
            return comparison();
        }
        Expr comparison() {
            Expr l = primary();
            for (String op : new String[]{"==", "!=", "<=", ">=", "<", ">"}) {
                if (eat(op)) {
                    Expr r = primary();
                    return switch (op) {
                        case "==" -> w -> eq(l.eval(w), r.eval(w));
                        case "!=" -> w -> !eq(l.eval(w), r.eval(w));
                        default -> w -> {
                            Object a = l.eval(w), b = r.eval(w);
                            if (!(a instanceof Number x) || !(b instanceof Number y)) return false;   // fail closed
                            double p = x.doubleValue(), q = y.doubleValue();
                            return switch (op) { case "<" -> p < q; case "<=" -> p <= q; case ">" -> p > q; default -> p >= q; };
                        };
                    };
                }
            }
            return l;
        }
        static boolean eq(Object a, Object b) {
            Object x = a == null ? Expr.NULL : a, y = b == null ? Expr.NULL : b;
            if (x instanceof Number p && y instanceof Number q) return p.doubleValue() == q.doubleValue();
            return x.equals(y);
        }
        Expr primary() {
            ws();
            if (i >= s.length()) throw err("expected a value");
            char ch = s.charAt(i);
            if (ch == '(') { i++; Expr e = or(); if (!eat(")")) throw err("missing )"); return e; }
            if (ch == '"') {
                int j = s.indexOf('"', i + 1);
                if (j < 0) throw err("unterminated string");
                String lit = s.substring(i + 1, j); i = j + 1;
                return w -> lit;
            }
            if (Character.isDigit(ch) || ch == '-' || ch == '.') {
                int j = i + 1;
                while (j < s.length() && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.' || s.charAt(j) == 'e' || s.charAt(j) == 'E')) j++;
                double v;
                try { v = Double.parseDouble(s.substring(i, j)); } catch (NumberFormatException e) { throw err("bad number"); }
                i = j;
                return w -> v;
            }
            if (Character.isLetter(ch) || ch == '_') {
                int j = i + 1;
                while (j < s.length() && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_' || s.charAt(j) == '.')) j++;
                String id = s.substring(i, j); i = j;
                return switch (id) {
                    case "true" -> w -> true;
                    case "false" -> w -> false;
                    case "null" -> w -> Expr.NULL;
                    default -> w -> w.apply(id);
                };
            }
            throw err("unexpected '" + ch + "'");
        }
    }

    /** A small world model for tests and for trees outside the game. */
    public static Context mapContext(Map<String, Object> m, Function<String, Status> actions) {
        return new Context() {
            @Override public Object get(String k) { return m.get(k); }
            @Override public Status act(String topic, JsonObject p) { return actions.apply(topic); }
            @Override public long nowMs() { return System.currentTimeMillis(); }
        };
    }

    static JsonArray arr(JsonElement... es) { JsonArray a = new JsonArray(); for (JsonElement e : es) a.add(e); return a; }
}
