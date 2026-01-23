package me.jaeforzs.networking;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Pair;
import me.jaeforzs.mixin.client.AvatarManagerAccessor;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.FriendlyByteBuf;
import org.figuramc.figura.avatar.Avatar;
import org.figuramc.figura.avatar.AvatarManager;
import org.figuramc.figura.avatar.Badges;
import org.figuramc.figura.avatar.UserData;
import org.figuramc.figura.permissions.PermissionManager;
import org.figuramc.figura.permissions.Permissions;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Map;
import java.util.UUID;

public class YoHoHoClientNetworking {

    // Флаг: true если мы на сервере с твоим модом
    private static boolean isYoHoHoServer = false;

    public static boolean isOnYoHoHoServer() {
        return isYoHoHoServer;
    }

    public static void init() {

        // --- ДЕТЕКЦИЯ СЕРВЕРА ---

        // При подключении проверяем, может ли сервер принять наш пакет
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            // Проверяем наличие любого из твоих каналов (например, REQ_USER)
            if (ClientPlayNetworking.canSend(NetworkingConstants.C2S_REQUEST_USER)) {
                isYoHoHoServer = true;
                System.out.println("FiguraYoHoHo: Обнаружен модифицированный сервер! Используем локальную сеть.");
            } else {
                isYoHoHoServer = false;
                System.out.println("FiguraYoHoHo: Обычный сервер. Используем официальный бэкенд Figura.");
            }
        });

        // При отключении сбрасываем флаг
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            isYoHoHoServer = false;
        });

        // ... (Остальной твой код регистрации пакетов S2C_RESPONSE_USER и т.д. оставляем без изменений)

        // 1. ПОЛУЧЕНИЕ ИНФОРМАЦИИ О ИГРОКЕ
        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_USER, (client, handler, buf, responseSender) -> {
            // ... (Твой код обработки JSON, копируй из старого файла)
            // ВАЖНО: Вставь сюда весь код из старого файла для этого пакета
            // Я сократил для удобства чтения, но логика должна остаться той же
            UUID uuid = buf.readUUID();
            int statusCode = buf.readInt();
            String jsonStr = buf.readUtf();

            client.execute(() -> {
                if (statusCode != 200) return;
                Map<UUID, UserData> loadedUsers = AvatarManagerAccessor.getLoadedUsers();
                UserData user = loadedUsers.computeIfAbsent(uuid, UserData::new);
                try {
                    JsonObject json = JsonParser.parseString(jsonStr).getAsJsonObject();
                    ArrayList<Pair<String, Pair<String, UUID>>> avatars = new ArrayList<>();
                    // ... (парсинг JSON) ...
                    JsonArray equippedAvatars = json.getAsJsonArray("equipped");
                    if (equippedAvatars != null) {
                        for (JsonElement element : equippedAvatars) {
                            JsonObject entry = element.getAsJsonObject();
                            UUID owner = UUID.fromString(entry.get("owner").getAsString());
                            String hash = entry.get("hash").getAsString();
                            String id = entry.get("id").getAsString();
                            avatars.add(Pair.of(hash, Pair.of(id, owner)));
                        }
                    }

                    // ... (парсинг badges и trust) ...
                    JsonObject badges = json.getAsJsonObject("equippedBadges");
                    Pair<BitSet, BitSet> badgesPair = Badges.emptyBadges();
                    if (badges != null) {
                        JsonArray pride = badges.getAsJsonArray("pride");
                        if (pride != null) {
                            BitSet prideSet = badgesPair.getFirst();
                            for(int i=0; i<pride.size(); i++) prideSet.set(i, pride.get(i).getAsInt()>=1);
                        }
                        JsonArray special = badges.getAsJsonArray("special");
                        if (special != null) {
                            BitSet specialSet = badgesPair.getSecond();
                            for(int i=0; i<special.size(); i++) specialSet.set(i, special.get(i).getAsInt()>=1);
                        }
                    }

                    JsonElement trust = json.get("trust");
                    if (trust != null) {
                        Permissions.Category cat = Permissions.Category.indexOf(trust.getAsInt());
                        if (cat != null) PermissionManager.setDefaultFor(user.id, cat);
                    }

                    user.loadData(avatars, badgesPair);

                    for (Pair<String, Pair<String, UUID>> av : avatars) {
                        String hash = av.getFirst();
                        String id = av.getSecond().getFirst();
                        UUID owner = av.getSecond().getSecond();
                        if (!org.figuramc.figura.avatar.local.CacheAvatarLoader.checkAndLoad(hash, user)) {
                            sendGetAvatar(owner, id, hash);
                        }
                    }
                } catch (Exception e) { e.printStackTrace(); }
            });
        });

        // 2. ПОЛУЧЕНИЕ ФАЙЛА АВАТАРА
        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_AVATAR_BODY, (client, handler, buf, responseSender) -> {
            // ... (Копируй код из старого файла)
            UUID ownerId = buf.readUUID();
            String avatarId = buf.readUtf();
            String hash = buf.readUtf();
            byte[] data = buf.readByteArray();
            client.execute(() -> {
                try {
                    java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(data);
                    net.minecraft.nbt.CompoundTag nbt = net.minecraft.nbt.NbtIo.readCompressed(bais);
                    org.figuramc.figura.avatar.local.CacheAvatarLoader.save(hash, nbt);
                    UserData user = AvatarManagerAccessor.getLoadedUsers().get(ownerId);
                    if (user != null) {
                        user.loadAvatar(nbt);
                    }
                } catch (Exception e) { e.printStackTrace(); }
            });
        });

        // 3. ПИНГИ
        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_FIGURA_PROTO_UPDATE, (client, handler, buf, responseSender) -> {
            // ... (Копируй код из старого файла)
            byte type = buf.readByte();
            if (type == 1) {
                UUID uuid = buf.readUUID();
                byte[] data = new byte[buf.readableBytes()];
                buf.readBytes(data);
                client.execute(() -> {
                    Avatar avatar = AvatarManager.getLoadedAvatar(uuid);
                    if (avatar != null) {
                        try {
                            FriendlyByteBuf temp = PacketByteBufs.create();
                            temp.writeBytes(data);
                            int pingId = temp.readInt();
                            boolean sync = temp.readBoolean();
                            byte[] actualData = new byte[temp.readableBytes()];
                            temp.readBytes(actualData);
                            avatar.runPing(pingId, actualData);
                        } catch (Exception e) {}
                    }
                });
            }
        });
    }

    // Методы отправки (без изменений)
    public static void sendGetUser(UUID userId) {
        if (!isYoHoHoServer) return; // Не отправляем, если не наш сервер
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUUID(userId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_REQUEST_USER, buf);
    }

    // Добавь проверку во все методы отправки:
    public static void sendUploadAvatar(String avatarId, String hash, byte[] data) {
        if (!isYoHoHoServer) return;
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(avatarId);
        buf.writeUtf(hash);
        buf.writeByteArray(data);
        ClientPlayNetworking.send(NetworkingConstants.C2S_UPLOAD_AVATAR, buf);
    }

    public static void sendDeleteAvatar(String avatarId) {
        if (!isYoHoHoServer) return;
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(avatarId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_DELETE_AVATAR, buf);
    }

    public static void sendEquipAvatar(String avatarId) {
        if (!isYoHoHoServer) return;
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(avatarId == null ? "" : avatarId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_EQUIP_AVATAR, buf);
    }

    public static void sendGetAvatar(UUID ownerId, String avatarId, String hash) {
        if (!isYoHoHoServer) return;
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUUID(ownerId);
        buf.writeUtf(avatarId);
        buf.writeUtf(hash);
        ClientPlayNetworking.send(NetworkingConstants.C2S_REQUEST_AVATAR_BODY, buf);
    }

    public static void sendFiguraProto(ByteBuffer buffer) {
        if (!isYoHoHoServer) return;
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeBytes(buffer.array());
        ClientPlayNetworking.send(NetworkingConstants.C2S_FIGURA_PROTO, buf);
    }
}