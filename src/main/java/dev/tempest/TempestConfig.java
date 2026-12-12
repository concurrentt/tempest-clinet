package dev.tempest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import dev.tempest.util.FavoriteServer;
import dev.tempest.util.Waypoint;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TempestConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("tempest.json");
    /** The last config that read back fine - used if tempest.json is ever damaged (e.g. the PC lost power mid-save). */
    private static final Path BACKUP = PATH.resolveSibling("tempest.json.bak");
    private static TempestConfig instance = new TempestConfig();

    /** module id -> enabled */
    public Map<String, Boolean> enabled = new LinkedHashMap<>();
    /** "module.setting" -> serialized value */
    public Map<String, String> settings = new LinkedHashMap<>();
    /** hud module id -> {x, y} */
    public Map<String, int[]> hud = new LinkedHashMap<>();
    public List<Waypoint> waypoints = new ArrayList<>();
    /** Quick-join list shown on the main menu. */
    public List<FavoriteServer> favoriteServers = new ArrayList<>();
    /** Lower-case names of confirmed Tempest friends. */
    public List<String> friends = new ArrayList<>();
    /** Tempest online service address (see util/TempestNet). Empty = use the built-in default. */
    public String backendUrl = "";
    /** Mod ids starred in the mod menu (shown first). */
    public List<String> favoriteMods = new ArrayList<>();
    /** Chat Tabs: regular expressions; matching chat lines are hidden (see /tempest filter). */
    public List<String> chatFilters = new ArrayList<>();
    /** Total time spent in a world/server, in milliseconds. */
    public long playtimeMs = 0;
    /** server address (or "singleplayer") -> milliseconds played. */
    public Map<String, Long> playtimeServers = new LinkedHashMap<>();
    /** Auto-updater: a release version the player chose to skip ("Skip this version"). */
    public String skippedUpdate = "";
    /**
     * Accounts screen: the Application (client) ID of the Microsoft (Azure) app used to sign in to extra accounts.
     * Not a secret - it only names the app on Microsoft's sign-in page. The logins themselves are never kept here.
     */
    public String accountsClientId = "";
    /** Name of the config last loaded or saved (shown as active in the Configs screen). */
    public String activeConfig = "";
    /** Per-Server Setups: server host -> config name loaded automatically when you join it. */
    public Map<String, String> serverConfigs = new LinkedHashMap<>();

    /** Chat Macros: keys that send a chat message or command. */
    public List<ChatMacro> chatMacros = new ArrayList<>();

    public static class ChatMacro {
        /** GLFW key code, -1 = no key yet. */
        public int key = -1;
        /** Message to send; starting with "/" makes it a command. */
        public String text = "";
    }

    public static TempestConfig get() { return instance; }

    /**
     * Bumped whenever the enabled map may have changed wholesale (config loaded or switched), so modules re-read
     * their on/off state. Module.isEnabled() is called very often (some hooks run per block while chunks are built),
     * so it keeps a cached copy instead of looking the map up every time.
     */
    private static volatile int generation;

    public static int generation() { return generation; }

    public static void touch() { generation++; }

    public static void load() {
        if (Files.exists(PATH) || Files.exists(BACKUP)) {
            try {
                TempestConfig c = read(PATH);
                if (c == null) {
                    // damaged or empty: keep a copy of it for the record, and use the last good one
                    try { if (Files.exists(PATH)) Files.copy(PATH, PATH.resolveSibling("tempest.json.broken"), StandardCopyOption.REPLACE_EXISTING); } catch (IOException ignored) { }
                    c = read(BACKUP);
                    if (c != null) System.err.println("[Tempest] tempest.json was damaged - loaded the backup (tempest.json.bak) instead");
                }
                if (c != null) {
                    if (c.enabled == null) c.enabled = new LinkedHashMap<>();
                    if (c.settings == null) c.settings = new LinkedHashMap<>();
                    if (c.hud == null) c.hud = new LinkedHashMap<>();
                    if (c.waypoints == null) c.waypoints = new ArrayList<>();
                    if (c.favoriteServers == null) c.favoriteServers = new ArrayList<>();
                    if (c.friends == null) c.friends = new ArrayList<>();
                    if (c.favoriteMods == null) c.favoriteMods = new ArrayList<>();
                    if (c.playtimeServers == null) c.playtimeServers = new LinkedHashMap<>();
                    if (c.chatFilters == null) c.chatFilters = new ArrayList<>();
                    if (c.chatMacros == null) c.chatMacros = new ArrayList<>();
                    if (c.serverConfigs == null) c.serverConfigs = new LinkedHashMap<>();

                    // Preserve the old View Model custom-FOV settings after moving FOV into QOL.
                    String oldCustomFov = c.settings.get("view_model.custom_fov");
                    String oldFov = c.settings.get("view_model.fov");
                    if ("true".equalsIgnoreCase(oldCustomFov)) c.enabled.putIfAbsent("custom_fov", true);
                    if (oldFov != null) c.settings.putIfAbsent("custom_fov.fov", oldFov);

                    instance = c;
                    touch();
                }
            } catch (Exception e) {
                System.err.println("[Tempest] Could not read config, using defaults: " + e);
            }
        }
    }

    /** Reads a config file; null if it's missing, empty or damaged. */
    private static TempestConfig read(Path p) {
        try {
            if (!Files.exists(p)) return null;
            String text = Files.readString(p, StandardCharsets.UTF_8);
            if (text.isBlank()) return null;
            return GSON.fromJson(text, TempestConfig.class);
        } catch (Exception e) {
            System.err.println("[Tempest] Could not read " + p.getFileName() + ": " + e);
            return null;
        }
    }

    /**
     * Saves safely: written to a temporary file first and then swapped in, so a crash or power cut in the middle can
     * never leave a half-written tempest.json (which used to mean losing every setting). The previous good file is
     * kept as tempest.json.bak.
     */
    public static synchronized void save() {
        try {
            Path tmp = PATH.resolveSibling("tempest.json.tmp");
            Files.writeString(tmp, GSON.toJson(instance), StandardCharsets.UTF_8);
            if (Files.exists(PATH) && Files.size(PATH) > 2) Files.copy(PATH, BACKUP, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(tmp, PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[Tempest] Could not save config: " + e);
        }
    }
}
