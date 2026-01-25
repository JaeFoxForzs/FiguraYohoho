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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class YoHoHoClientNetworking {

    private static class ChunkedDownload {
        UUID ownerId;
        String avatarId;
        String hash;
        int totalChunks;
        int totalSize;
        byte[][] chunks;
        int received = 0;
    }

    private static boolean isYoHoHoServer = false;
    private static final Map<String, ChunkedDownload> activeDownloads = new HashMap<>();

    public static boolean isOnYoHoHoServer() {
        return isYoHoHoServer;
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (ClientPlayNetworking.canSend(NetworkingConstants.C2S_REQUEST_USER)) {
                isYoHoHoServer = true;
                System.out.println("FiguraYoHoHo: Обнаружен модифицированный сервер! Используем локальную сеть.");
            } else {
                isYoHoHoServer = false;
                System.out.println("FiguraYoHoHo: Обычный сервер. Используем официальный бэкенд Figura.");
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            isYoHoHoServer = false;
        });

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
                            for (int i = 0; i < pride.size(); i++)
                                prideSet.set(i, pride.get(i).getAsInt() >= 1);
                        }
                        JsonArray special = badges.getAsJsonArray("special");
                        if (special != null) {
                            BitSet specialSet = badgesPair.getSecond();
                            for (int i = 0; i < special.size(); i++)
                                specialSet.set(i, special.get(i).getAsInt() >= 1);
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
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_AVATAR_BODY_START, (client, handler, buf, responseSender) -> {
            UUID ownerId = buf.readUUID();
            String avatarId = buf.readUtf();
            String hash = buf.readUtf();
            String responseId = buf.readUtf();
            int totalChunks = buf.readInt();
            int totalSize = buf.readInt();

            client.execute(() -> {
                ChunkedDownload download = new ChunkedDownload();
                download.ownerId = ownerId;
                download.avatarId = avatarId;
                download.hash = hash;
                download.totalChunks = totalChunks;
                download.totalSize = totalSize;
                download.chunks = new byte[totalChunks][];
                activeDownloads.put(responseId, download);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_AVATAR_BODY_CHUNK, (client, handler, buf, responseSender) -> {
            UUID ownerId = buf.readUUID();
            String responseId = buf.readUtf();
            int chunkIndex = buf.readInt();
            byte[] chunkData = buf.readByteArray();

            client.execute(() -> {
                ChunkedDownload download = activeDownloads.get(responseId);
                if (download == null) return;

                if (chunkIndex >= 0 && chunkIndex < download.totalChunks) {
                    download.chunks[chunkIndex] = chunkData;
                    download.received++;
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_RESPONSE_AVATAR_BODY_END, (client, handler, buf, responseSender) -> {
            UUID ownerId = buf.readUUID();
            String responseId = buf.readUtf();

            client.execute(() -> {
                ChunkedDownload download = activeDownloads.remove(responseId);
                if (download == null) return;

                ByteArrayOutputStream baos = new ByteArrayOutputStream(download.totalSize);
                for (int i = 0; i < download.totalChunks; i++) {
                    if (download.chunks[i] != null) {
                        baos.write(download.chunks[i], 0, download.chunks[i].length);
                    } else {
                        System.err.println("Отсутствует чанк " + i);
                        return;
                    }
                }

                byte[] fullData = baos.toByteArray();

                try {
                    ByteArrayInputStream bais = new ByteArrayInputStream(fullData);
                    net.minecraft.nbt.CompoundTag nbt = net.minecraft.nbt.NbtIo.readCompressed(bais);
                    org.figuramc.figura.avatar.local.CacheAvatarLoader.save(download.hash, nbt);

                    UserData user = AvatarManagerAccessor.getLoadedUsers().get(download.ownerId);
                    if (user != null) {
                        user.loadAvatar(nbt);
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                }
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(NetworkingConstants.S2C_FIGURA_PROTO_UPDATE, (client, handler, buf, responseSender) -> {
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

    public static void sendGetUser(UUID userId) {
        if (!isYoHoHoServer) return;
        FriendlyByteBuf buf = PacketByteBufs.create();
        buf.writeUUID(userId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_REQUEST_USER, buf);
    }

    public static void sendUploadAvatar(String avatarId, String hash, byte[] data) {
        if (!isYoHoHoServer) return;

        int chunkSize = 30000;
        int totalChunks = (int) Math.ceil(data.length / (double) chunkSize);
        String uploadId = UUID.randomUUID().toString();

        FriendlyByteBuf startBuf = PacketByteBufs.create();
        startBuf.writeUtf(uploadId);
        startBuf.writeUtf(avatarId);
        startBuf.writeUtf(hash);
        startBuf.writeInt(totalChunks);
        startBuf.writeInt(data.length);
        ClientPlayNetworking.send(NetworkingConstants.C2S_UPLOAD_AVATAR_START, startBuf);

        for (int i = 0; i < totalChunks; i++) {
            int start = i * chunkSize;
            int end = Math.min(start + chunkSize, data.length);
            int length = end - start;
            byte[] chunk = new byte[length];
            System.arraycopy(data, start, chunk, 0, length);

            FriendlyByteBuf chunkBuf = PacketByteBufs.create();
            chunkBuf.writeUtf(uploadId);
            chunkBuf.writeInt(i);
            chunkBuf.writeByteArray(chunk);
            ClientPlayNetworking.send(NetworkingConstants.C2S_UPLOAD_AVATAR_CHUNK, chunkBuf);
        }

        FriendlyByteBuf endBuf = PacketByteBufs.create();
        endBuf.writeUtf(uploadId);
        ClientPlayNetworking.send(NetworkingConstants.C2S_UPLOAD_AVATAR_END, endBuf);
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