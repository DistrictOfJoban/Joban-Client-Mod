package com.lx862.jcm.mod.data;

import com.google.gson.*;
import com.lx862.jcm.mod.Constants;
import com.lx862.jcm.mod.util.JCMLogger;
import org.mtr.mapping.holder.MinecraftServer;
import org.mtr.mapping.holder.PlayerEntity;
import org.mtr.mapping.holder.WorldSavePath;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TransactionHistoryManager {
    public static final int MAX_ENTRY_LIMIT = 50;
    private static final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private static final JsonParser jsonParser = new JsonParser();

    public static void appendEntry(PlayerEntity player, TransactionEntry newEntry) {
        List<TransactionEntry> newEntries = getLogs(player);
        newEntries.add(newEntry);
        saveLogs(newEntries, player);
    }

    private static void saveLogs(List<TransactionEntry> entries, PlayerEntity player) {
        try {
            Path savePath = getSavePath(player.getServer(), player.getUuidAsString());
            savePath.getParent().toFile().mkdirs();

            entries.sort((a, b) -> Long.compare(b.time(), a.time()));

            while(entries.size() > MAX_ENTRY_LIMIT) { // Clamp
                entries.remove(entries.size()-1);
            }

            // Write to json
            JsonObject jsonObject = new JsonObject();
            JsonArray entryArray = new JsonArray();
            for(TransactionEntry entry : entries) {
                JsonObject entryJson = toJson(entry);
                entryArray.add(entryJson);
            }
            jsonObject.add("entries", entryArray);

            /* Atomic replace: writing in place meant a crash mid-write left a
               truncated JSON, and the read path then WIPED the player's whole
               history on the parse failure (see getLogs). Temp file +
               ATOMIC_MOVE either leaves the old file or the new one — never a
               half-written one. */
            final Path tmpPath = savePath.resolveSibling(savePath.getFileName() + ".tmp");
            Files.write(tmpPath, gson.toJson(jsonObject).getBytes());
            try {
                Files.move(tmpPath, savePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException notSupported) {
                Files.move(tmpPath, savePath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            JCMLogger.error("Error saving transaction record to JSON file: {}", e.getMessage());
        }
    }

    public static List<TransactionEntry> getLogs(PlayerEntity player) {
        Path savePath = getSavePath(player.getServer(), player.getUuidAsString());
        savePath.getParent().toFile().mkdirs();

        List<TransactionEntry> entries = new ArrayList<>();
        try {
            if (Files.exists(savePath)) {
                JsonObject jsonObject = jsonParser.parse(String.join("", Files.readAllLines(savePath))).getAsJsonObject();
                JsonArray entryArray = jsonObject.getAsJsonArray("entries");
                for (JsonElement element : entryArray) {
                    entries.add(fromJson(element.getAsJsonObject()));
                }
            }
        } catch (Exception e) {
            JCMLogger.error("Failed to read transaction record from JSON file!", e);
            /* Keep the corrupt file for inspection instead of wiping it: a
             * truncated write used to destroy the entire history here. */
            try {
                final Path brokenPath = savePath.resolveSibling(savePath.getFileName() + ".broken-" + System.currentTimeMillis());
                Files.move(savePath, brokenPath);
                JCMLogger.warn("Corrupt transaction record moved to {}", brokenPath.toString());
            } catch (Exception ignored) {
            }
        }

        entries.sort((a, b) -> Long.compare(b.time(), a.time()));
        return entries;
    }

    public static Path getSavePath(MinecraftServer server, String playerUuid) {
        Path saveDirectory = server.getSavePath(WorldSavePath.getRootMapped()).resolve(Constants.MOD_ID).resolve("player_data");
        saveDirectory.toFile().mkdirs();
        return saveDirectory.resolve(playerUuid + ".json");
    }

    private static TransactionEntry fromJson(JsonObject jsonObject) {
        return new TransactionEntry(
                jsonObject.get("source").getAsString(),
                jsonObject.get("amount").getAsInt(),
                jsonObject.get("time").getAsLong()
        );
    }

    private static JsonObject toJson(TransactionEntry entry) {
        JsonObject jsonObject = new JsonObject();
        jsonObject.addProperty("source", entry.source());
        jsonObject.addProperty("amount", entry.amount());
        jsonObject.addProperty("time", entry.time());
        return jsonObject;
    }
}
