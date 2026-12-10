package dev.tempest.util;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.InputSupplier;
import net.minecraft.resource.ResourcePack;
import net.minecraft.resource.ResourcePackProfile;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tempest Editor, looks taken from one of your packs: a lot of PvP packs give items like end crystals their own 3D
 * model, and their texture only looks right on that model. So along with the textures, the pack's item model files
 * (items/*.json, models/item/*.json and whatever models / textures those use) are copied too - and if the pack has
 * no model of its own, the normal one is written so another pack's model can't clash with these textures.
 * Entity textures made for OptiFine custom entity models (CEM) are left alone unless a CEM mod is installed,
 * since they'd look scrambled on the normal model.
 */
public final class PackModels {
    private static final Gson GSON = new Gson();
    private static Map<String, List<String>> tracked;
    private static boolean repaired;

    private PackModels() { }

    /** Everything was deleted: forget what we copied. */
    public static void forget() { tracked = new LinkedHashMap<>(); }

    private static Path trackFile() { return CustomPack.dir().resolve("tempest-models.json"); }

    private static Map<String, List<String>> tracked() {
        if (tracked == null) {
            tracked = new LinkedHashMap<>();
            try {
                if (Files.exists(trackFile())) {
                    JsonObject o = JsonParser.parseString(Files.readString(trackFile(), StandardCharsets.UTF_8)).getAsJsonObject();
                    for (var e : o.entrySet()) {
                        List<String> l = new ArrayList<>();
                        for (JsonElement v : e.getValue().getAsJsonArray()) l.add(v.getAsString());
                        tracked.put(e.getKey(), l);
                    }
                }
            } catch (Exception ignored) { }
        }
        return tracked;
    }

    private static void saveTracked() {
        try {
            CustomPack.ensureMeta();
            JsonObject o = new JsonObject();
            for (var e : tracked().entrySet()) {
                JsonArray a = new JsonArray();
                for (String s : e.getValue()) a.add(s);
                o.add(e.getKey(), a);
            }
            Files.writeString(trackFile(), GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (Exception ignored) { }
    }

    /** The item model files that go with a category's item textures. */
    private static List<Identifier> roots(PackLooks.Category cat) {
        List<Identifier> out = new ArrayList<>();
        for (String p : cat.paths()) {
            if (!p.startsWith("textures/item/") || !p.endsWith(".png")) continue;
            String name = p.substring("textures/item/".length(), p.length() - 4);
            out.add(Identifier.ofVanilla("items/" + name + ".json"));
            out.add(Identifier.ofVanilla("models/item/" + name + ".json"));
        }
        return out;
    }

    private static String profileOf(PackLooks.Look look) {
        return look != null && look.look().startsWith("pack:") ? look.look().substring(5) : null;
    }

    /** True when this category still needs its models brought over (e.g. it was applied before this existed). */
    public static boolean needsSync(PackLooks.Category cat, PackLooks.Look look) {
        return profileOf(look) != null && !roots(cat).isEmpty() && !tracked().containsKey(cat.id());
    }

    /**
     * Should this texture be skipped? (An entity texture from a pack that draws that entity with an OptiFine custom
     * model - it only looks right on that model.)
     */
    public static boolean skipTexture(PackLooks.Look look, Identifier id) {
        String profile = profileOf(look);
        if (profile == null || !id.getPath().startsWith("textures/entity/")) return false;
        if (FabricLoader.getInstance().isModLoaded("entity_model_features")) return false;
        String path = id.getPath();
        String file = path.substring(path.lastIndexOf('/') + 1).replace(".png", "");
        String folder = path.substring(0, path.lastIndexOf('/'));
        folder = folder.substring(folder.lastIndexOf('/') + 1);
        for (String n : new String[]{file, folder}) {
            if (read(profile, Identifier.ofVanilla("optifine/cem/" + n + ".jem")) != null) return true;
        }
        return false;
    }

    /** After a category's textures are written: brings the pack's item models along (or takes old ones out). */
    public static void sync(PackLooks.Category cat, PackLooks.Look look) throws IOException {
        List<String> old = tracked().remove(cat.id());
        if (old != null) for (String s : old) {
            Identifier id = Identifier.tryParse(s);
            if (id == null) continue;
            Files.deleteIfExists(CustomPack.fileFor(id));
            Files.deleteIfExists(CustomPack.fileFor(Identifier.of(id.getNamespace(), id.getPath() + ".mcmeta")));
        }
        List<Identifier> roots = roots(cat);
        String profile = profileOf(look);
        if (roots.isEmpty() || profile == null) { saveTracked(); return; }
        Set<Identifier> own = new HashSet<>(PackLooks.ids(cat));        // the category's textures: already written
        List<String> written = new ArrayList<>();
        Deque<Identifier> todo = new ArrayDeque<>(roots);
        Set<Identifier> seen = new HashSet<>();
        while (!todo.isEmpty()) {
            Identifier id = todo.poll();
            if (!seen.add(id) || own.contains(id)) continue;
            Path out = CustomPack.fileFor(id);
            if (Files.exists(out)) continue;                                  // something else of ours: leave it
            byte[] b = read(profile, id);
            boolean fromPack = b != null;
            if (b == null && roots.contains(id)) b = readVanilla(id);
            if (b == null) continue;
            CustomPack.ensureMeta();
            Files.createDirectories(out.getParent());
            Files.write(out, b);
            written.add(id.toString());
            if (id.getPath().endsWith(".png")) {
                Identifier meta = Identifier.of(id.getNamespace(), id.getPath() + ".mcmeta");
                byte[] m = read(profile, meta);
                if (m != null) { Files.write(CustomPack.fileFor(meta), m); written.add(meta.toString()); }
                continue;
            }
            if (!fromPack || !id.getPath().endsWith(".json")) continue;
            try {
                JsonElement json = JsonParser.parseString(new String(b, StandardCharsets.UTF_8));
                collect(json, null, todo);
            } catch (Exception ignored) { }
        }
        tracked().put(cat.id(), written);
        saveTracked();
    }

    /** Finds the models and textures a model / item file points at. */
    private static void collect(JsonElement e, String key, Deque<Identifier> todo) {
        if (e == null || e.isJsonNull()) return;
        if (e.isJsonPrimitive()) {
            if (!e.getAsJsonPrimitive().isString() || key == null) return;
            String v = e.getAsString();
            if (key.equals("model") || key.equals("parent")) {
                if (v.startsWith("builtin/") || v.startsWith("minecraft:builtin/")) return;
                Identifier id = Identifier.tryParse(v);
                if (id != null) todo.add(Identifier.of(id.getNamespace(), "models/" + id.getPath() + ".json"));
            } else if (key.equals("#texture") && !v.startsWith("#")) {
                Identifier id = Identifier.tryParse(v);
                if (id != null) todo.add(Identifier.of(id.getNamespace(), "textures/" + id.getPath() + ".png"));
            }
            return;
        }
        if (e.isJsonArray()) { for (JsonElement x : e.getAsJsonArray()) collect(x, key, todo); return; }
        for (var en : e.getAsJsonObject().entrySet()) {
            if (en.getKey().equals("textures") && en.getValue().isJsonObject()) {
                for (var t : en.getValue().getAsJsonObject().entrySet()) collect(t.getValue(), "#texture", todo);
            } else {
                collect(en.getValue(), en.getKey(), todo);
            }
        }
    }

    private static byte[] read(String profileId, Identifier id) {
        ResourcePackProfile p = MinecraftClient.getInstance().getResourcePackManager().getProfile(profileId);
        if (p == null) return null;
        try (ResourcePack pack = p.createResourcePack()) {
            return bytes(pack.open(ResourceType.CLIENT_RESOURCES, id));
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readVanilla(Identifier id) {
        try { return bytes(MinecraftClient.getInstance().getDefaultResourcePack().open(ResourceType.CLIENT_RESOURCES, id)); }
        catch (Exception e) { return null; }
    }

    private static byte[] bytes(InputSupplier<InputStream> sup) throws IOException {
        if (sup == null) return null;
        try (InputStream in = sup.get()) { return in.readAllBytes(); }
    }

    /**
     * Once, after the game has loaded: looks applied from a pack before this existed get their models brought over
     * (and an entity texture that only fits an OptiFine model goes back to normal), then textures reload.
     */
    public static void tick(MinecraftClient c) {
        if (repaired || c.getOverlay() != null) return;
        repaired = true;
        try {
            boolean changed = false;
            for (PackLooks.Category cat : PackLooks.CATEGORIES) {
                if (cat.isSound()) continue;
                PackLooks.Look look = PackLooks.applied().get(cat.id());
                if (look == null || profileOf(look) == null) continue;
                for (Identifier id : PackLooks.ids(cat)) {
                    if (skipTexture(look, id) && Files.deleteIfExists(CustomPack.fileFor(id))) changed = true;
                }
                if (needsSync(cat, look)) { sync(cat, look); changed = true; }
            }
            if (changed) CustomPack.apply();
        } catch (Exception ignored) { }
    }
}
