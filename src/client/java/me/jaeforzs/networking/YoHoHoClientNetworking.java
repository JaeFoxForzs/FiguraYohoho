package me.jaeforzs.networking;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.datafixers.util.Pair;
import me.jaeforzs.mixin.client.AvatarManagerAccessor;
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

    public static void init() {

        // 1. ПОЛУЧЕНИЕ ИНФОРМАЦИИ О ИГРОКЕ
        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_USER, (client, handler, buf, responseSender) -> {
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

                    // --- ИСПРАВЛЕННАЯ ЛОГИКА СКАЧИВАНИЯ ---
                    for (Pair<String, Pair<String, UUID>> av : avatars) {
                        String hash = av.getFirst();
                        String id = av.getSecond().getFirst();
                        UUID owner = av.getSecond().getSecond();

                        // Используем метод checkAndLoad:
                        // Если true - аватар найден в кэше и уже загружается.
                        // Если false - аватара нет, нужно скачать.
                        if (!org.figuramc.figura.avatar.local.CacheAvatarLoader.checkAndLoad(hash, user)) {
                            // System.out.println("Client: Аватар не найден в кэше, запрос на сервер: " + id);
                            sendGetAvatar(owner, id, hash);
                        }
                    }

                } catch (Exception e) { e.printStackTrace(); }
            });
        });

        // 2. ПОЛУЧЕНИЕ ФАЙЛА АВАТАРА
        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_AVATAR_BODY, (client, handler, buf, responseSender) -> {
            UUID ownerId = buf.readUUID();
            String avatarId = buf.readUtf();
            String hash = buf.readUtf();
            byte[] data = buf.readByteArray();

            client.execute(() -> {
                try {
                    java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(data);
                    net.minecraft.nbt.CompoundTag nbt = net.minecraft.nbt.NbtIo.readCompressed(bais);

                    // Сохраняем в кэш Фигуры
                    org.figuramc.figura.avatar.local.CacheAvatarLoader.save(hash, nbt);

                    // Принудительно обновляем пользователя
                    UserData user = AvatarManagerAccessor.getLoadedUsers().get(ownerId);
                    if (user != null) {
                        user.loadAvatar(nbt);
                    }
                } catch (Exception e) { e.printStackTrace(); }
            });
        });

        // 3. ПИНГИ
        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_FIGURA_PROTO_UPDATE, (client, handler, buf, responseSender) -> {
            byte type = buf.readByte();
            if (type == 1) { // PING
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

    public static void sendGetUser(UUID userId) {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUUID(userId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_REQUEST_USER, buf);
    }

    public static void sendUploadAvatar(String avatarId, String hash, byte[] data) {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(avatarId);
        buf.writeUtf(hash);
        buf.writeByteArray(data);
        ClientPlayNetworking.send(NetworkingConstants.C2S_UPLOAD_AVATAR, buf);
    }

    public static void sendDeleteAvatar(String avatarId) {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(avatarId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_DELETE_AVATAR, buf);
    }

    public static void sendEquipAvatar(String avatarId) {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUtf(avatarId == null ? "" : avatarId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_EQUIP_AVATAR, buf);
    }

    public static void sendGetAvatar(UUID ownerId, String avatarId, String hash) {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUUID(ownerId);
        buf.writeUtf(avatarId);
        buf.writeUtf(hash);
        ClientPlayNetworking.send(NetworkingConstants.C2S_REQUEST_AVATAR_BODY, buf);
    }

    public static void sendFiguraProto(ByteBuffer buffer) {
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeBytes(buffer.array());
        ClientPlayNetworking.send(NetworkingConstants.C2S_FIGURA_PROTO, buf);
    }
}