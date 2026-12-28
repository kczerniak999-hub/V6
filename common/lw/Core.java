package lw;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Everything both versions share: lives, hearts, weapons, cooldowns. */
public class Core {
    public static final int MAX_LIVES = 3;
    public static final String BAN_REASON = "You lost all 3 lives";

    public enum Weapon {
        RIFT("fishing_rod", "Rift Rod", 0),
        STORM("diamond_sword", "Storm Blade", 8),
        FROST("diamond_axe", "Frost Axe", 6),
        VAMPIRE("iron_sword", "Vampire Fang", 8),
        CODEX("written_book", "Codex of Echoes", 0),
        KATANA("netherite_sword", "Katana", 5),
        CLEAVE("netherite_axe", "Cleave", 4),
        SCYTHE("netherite_sword", "Soul Scythe", 6);

        public final String item, title;
        public final int cooldown;
        Weapon(String item, String title, int cooldown) { this.item = item; this.title = title; this.cooldown = cooldown; }
        public String id() { return name().toLowerCase(Locale.ROOT); }
        public static Weapon byId(String id) {
            for (Weapon w : values()) if (w.id().equals(id)) return w;
            return null;
        }
        public String giveCommand(String player) {
            if (this == CODEX) return bookCommand(player);
            String model = ordinal() >= KATANA.ordinal() || this == RIFT ? "item_model='lw:" + id() + "'," : "";
            return "give " + player + " minecraft:" + item + "[" + model + "custom_name=\"" + title + "\","
                + "custom_model_data={strings:[\"" + id() + "\"]},enchantments={\"minecraft:unbreaking\":3}] 1";
        }
        /** Command run when a melee weapon hits. Takes UUIDs. */
        public String hitCommand(UUID attacker, UUID victim) {
            return switch (this) {
                case STORM -> "execute at " + victim + " run summon minecraft:lightning_bolt";
                case FROST -> "effect give " + victim + " minecraft:slowness 3 2";
                case VAMPIRE -> "effect give " + attacker + " minecraft:regeneration 4 1";
                case SCYTHE -> "effect give " + victim + " minecraft:wither 4 1";
                case RIFT, CODEX, KATANA, CLEAVE -> null;
            };
        }
    }

    public enum Page {
        GOLEM("Summon Golem", 5), TOOL("Forge Pickaxe", 10), ORIGIN("Point of Origin", 5),
        SIPHON("Siphon", 50), RANDOM("Randomizer", 50), GATEWAY("Gateway", 10), RUPTURE("Starfall Rupture", 100);

        public final String title;
        public final int cost;
        Page(String title, int cost) { this.title = title; this.cost = cost; }
        public String id() { return name().toLowerCase(Locale.ROOT); }
    }

    private static String link(String label, String command) {
        return "{text:'" + label + "',color:'dark_blue',underlined:true,click_event:{action:'run_command',command:'/lwbook "
            + command + "'}}";
    }

    private static String bookCommand(String player) {
        List<String> pages = new ArrayList<>();
        for (Page p : Page.values()) {
            String extra = link("[Use]", p.id());
            if (p == Page.GATEWAY) extra += ",'\\n\\n'," + link("[Save this spot]", "setgateway");
            pages.add("{text:'" + p.title + "\\n" + p.cost + " levels\\n\\n',extra:[" + extra + "]}");
        }
        return "give " + player + " minecraft:written_book[item_model='lw:codex',custom_model_data={strings:['book']},"
            + "written_book_content={title:'Codex of Echoes',author:'Unknown',pages:[" + String.join(",", pages) + "]}] 1";
    }

    private static final String[] EFFECTS = {"speed", "strength", "resistance", "jump_boost", "slowness", "weakness"};

    /** Commands for one book page. Places are "dimension x y z". */
    public List<String> pageCommands(Page page, UUID id, String player) {
        String at = "execute at " + id + " run ";
        return switch (page) {
            case GOLEM -> List.of(at + "summon minecraft:iron_golem");
            case TOOL -> List.of("give " + player
                + " minecraft:netherite_pickaxe[enchantments={'minecraft:efficiency':5,'minecraft:fortune':3}] 1");
            case ORIGIN -> teleport(id, "origin", player);
            case GATEWAY -> teleport(id, "gateway", player);
            case SIPHON -> List.of("effect give " + player + " minecraft:instant_health 1 4",
                "effect give " + player + " minecraft:absorption 120 0");
            case RANDOM -> List.of("effect give " + player + " minecraft:"
                + EFFECTS[new Random().nextInt(EFFECTS.length)] + " 30 1");
            case RUPTURE -> List.of(at + "particle minecraft:explosion_emitter ~ ~ ~ 6 2 6 0 30",
                "execute at " + id + " as @e[distance=0.1..20,type=!minecraft:item] run damage @s 30 minecraft:magic by " + id);
        };
    }

    private List<String> teleport(UUID id, String name, String player) {
        String[] s = data.getProperty(id + name, "").split(" ");
        return s.length < 4 ? List.of()
            : List.of("execute in " + s[0] + " run tp " + player + " " + s[1] + " " + s[2] + " " + s[3]);
    }

    public void savePlace(UUID id, String name, String place) {
        data.setProperty(id + name, place);
        save();
    }

    private final Path file;
    private final Properties data = new Properties();
    private final Map<String, Long> cooldowns = new HashMap<>();
    public final Map<UUID, UUID> marks = new HashMap<>();

    public Core(Path file) {
        this.file = file;
        if (Files.exists(file)) try (Reader r = Files.newBufferedReader(file)) { data.load(r); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public int lives(UUID id) { return Integer.parseInt(data.getProperty(id.toString(), "" + MAX_LIVES)); }

    public void set(UUID id, int lives) {
        data.setProperty(id.toString(), "" + lives);
        save();
    }

    private void save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (Writer w = Files.newBufferedWriter(file)) { data.store(w, "lives"); }
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    /** Someone at 0 who can join again was pardoned, so they start over. */
    public void join(UUID id) { if (lives(id) <= 0) set(id, MAX_LIVES); }

    /** Returns true if the player is now out of lives. */
    public boolean die(UUID id) {
        int left = Math.max(0, lives(id) - 1);
        set(id, left);
        return left == 0;
    }

    public String hearts(UUID id) {
        int n = lives(id);
        return "§c" + "❤ ".repeat(n) + "§8" + "❤ ".repeat(MAX_LIVES - n);
    }

    /** Commands that put the hearts after a name, above the head and in the tab list. */
    public String[] tagCommands(UUID id, String player) {
        int n = lives(id);
        String team = "lw_" + id.toString().replace("-", "").substring(0, 12);
        return new String[] {
            "team add " + team,
            "team join " + team + " " + player,
            "team modify " + team + " suffix {text:\" " + "❤".repeat(n) + "\",color:\"red\",extra:[{text:\""
                + "❤".repeat(MAX_LIVES - n) + "\",color:\"dark_gray\"}]}"
        };
    }

    public boolean ready(UUID id, Weapon w) {
        long now = System.currentTimeMillis();
        String key = id + w.id();
        if (cooldowns.getOrDefault(key, 0L) > now) return false;
        cooldowns.put(key, now + w.cooldown * 1000L);
        return true;
    }
}
