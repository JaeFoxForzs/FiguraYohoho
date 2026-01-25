package me.jaeforzs.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

public class AvatarStorage {

    private static final File ROOT_DIR = new File("figura_server_data");

    static {
        if (!ROOT_DIR.exists()) ROOT_DIR.mkdirs();
    }

    private static File getUserDir(UUID uuid) {
        File dir = new File(ROOT_DIR, uuid.toString());
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static void setEquippedAvatar(UUID owner, String avatarId) {
        try {
            File userDir = getUserDir(owner);
            File activeFile = new File(userDir, "active.txt");
            if (avatarId == null || avatarId.isEmpty()) {
                if (activeFile.exists()) activeFile.delete();
            } else {
                Files.write(activeFile.toPath(), avatarId.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) { e.printStackTrace(); }
    }

    public static String getEquippedAvatarId(UUID owner) {
        try {
            File activeFile = new File(getUserDir(owner), "active.txt");
            if (activeFile.exists()) {
                return new String(Files.readAllBytes(activeFile.toPath()), StandardCharsets.UTF_8).trim();
            }
        } catch (IOException e) { e.printStackTrace(); }
        return null;
    }

    public static void saveAvatar(UUID owner, String avatarId, byte[] data) {
        try {
            File avatarFile = new File(getUserDir(owner), avatarId + ".nbt");
            Files.write(avatarFile.toPath(), data);
        } catch (IOException e) { e.printStackTrace(); }
    }

    public static void saveAvatarHash(UUID owner, String avatarId, String hash) {
        try {
            File hashFile = new File(getUserDir(owner), avatarId + ".hash");
            Files.write(hashFile.toPath(), hash.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) { e.printStackTrace(); }
    }

    public static String getAvatarHash(UUID owner, String avatarId) {
        try {
            File hashFile = new File(getUserDir(owner), avatarId + ".hash");
            if (hashFile.exists()) {
                return new String(Files.readAllBytes(hashFile.toPath()), StandardCharsets.UTF_8).trim();
            }
        } catch (IOException e) {}
        File f = new File(getUserDir(owner), avatarId + ".nbt");
        if (f.exists()) return "hash_" + f.lastModified();
        return "unknown_hash";
    }

    public static void deleteAvatar(UUID owner, String avatarId) {
        File userDir = getUserDir(owner);
        new File(userDir, avatarId + ".nbt").delete();
        new File(userDir, avatarId + ".hash").delete();

        String current = getEquippedAvatarId(owner);
        if (avatarId.equals(current)) {
            setEquippedAvatar(owner, null);
        }
    }

    public static byte[] readAvatar(UUID owner, String avatarId) {
        try {
            File avatarFile = new File(getUserDir(owner), avatarId + ".nbt");
            if (avatarFile.exists()) return Files.readAllBytes(avatarFile.toPath());
        } catch (IOException e) { e.printStackTrace(); }
        return null;
    }

    public static String generateUserInfo(UUID owner) {
        JsonObject root = new JsonObject();
        JsonArray equipped = new JsonArray();

        String activeId = getEquippedAvatarId(owner);

        if (activeId != null) {
            File userDir = getUserDir(owner);
            File f = new File(userDir, activeId + ".nbt");

            if (f.exists()) {
                String hash = getAvatarHash(owner, activeId);

                JsonObject entry = new JsonObject();
                entry.addProperty("id", activeId);
                entry.addProperty("owner", owner.toString());
                entry.addProperty("hash", hash);
                entry.addProperty("name", activeId);
                equipped.add(entry);
            }
        }

        root.add("equipped", equipped);

        JsonObject badges = new JsonObject();
        badges.add("pride", new JsonArray());
        badges.add("special", new JsonArray());
        root.add("equippedBadges", badges);
        root.addProperty("trust", 7);

        return root.toString();
    }

    // --- Чанковая загрузка (добавлено из 1.20.1) ---
    private static File getTempDir(UUID owner, String uploadId) {
        File dir = new File(ROOT_DIR, "temp_" + owner.toString() + "_" + uploadId);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static void saveAvatarChunk(UUID owner, String uploadId, int chunkIndex, byte[] chunkData) {
        try {
            File chunkFile = new File(getTempDir(owner, uploadId), "chunk_" + chunkIndex + ".tmp");
            Files.write(chunkFile.toPath(), chunkData);
        } catch (IOException e) { e.printStackTrace(); }
    }

    public static byte[] assembleAvatarFromChunks(UUID owner, String uploadId, int totalChunks) {
        try {
            File tempDir = getTempDir(owner, uploadId);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();

            for (int i = 0; i < totalChunks; i++) {
                File chunkFile = new File(tempDir, "chunk_" + i + ".tmp");
                if (chunkFile.exists()) {
                    byte[] chunk = Files.readAllBytes(chunkFile.toPath());
                    baos.write(chunk);
                } else {
                    System.err.println("Отсутствует чанк " + i);
                    return null;
                }
            }

            deleteTempDir(owner, uploadId);
            return baos.toByteArray();
        } catch (IOException e) {
            e.printStackTrace();
            return null;
        }
    }

    private static void deleteTempDir(UUID owner, String uploadId) {
        File tempDir = new File(ROOT_DIR, "temp_" + owner.toString() + "_" + uploadId);
        if (tempDir.exists() && tempDir.isDirectory()) {
            File[] files = tempDir.listFiles();
            if (files != null) {
                for (File f : files) f.delete();
            }
            tempDir.delete();
        }
    }
}