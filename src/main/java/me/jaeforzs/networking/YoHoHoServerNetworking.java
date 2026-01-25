package me.jaeforzs.networking;

import me.jaeforzs.storage.AvatarStorage;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class YoHoHoServerNetworking {

    private static class UploadInfo {
        UUID owner;
        String avatarId;
        String hash;
        int totalChunks;
        int receivedChunks;
        long lastChunkTime;
    }

    private static final Map<UUID, Map<String, UploadInfo>> uploads = new HashMap<>();

    public static void init() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer newPlayer = handler.player;

            for (ServerPlayer existingPlayer : server.getPlayerList().getPlayers()) {
                if (existingPlayer.getUUID().equals(newPlayer.getUUID())) continue;
                sendUserInfo(newPlayer, existingPlayer.getUUID());
            }

            server.execute(() -> broadcastUpdate(server, newPlayer.getUUID()));
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_REQUEST_USER, (server, player, handler, buf, responseSender) -> {
            UUID targetUuid = buf.readUUID();
            server.execute(() -> sendUserInfo(player, targetUuid));
        });

        // --- ЧАНКОВАЯ ЗАГРУЗКА АВАТАРА (адаптировано из 1.20.1) ---
        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_UPLOAD_AVATAR_START, (server, player, handler, buf, responseSender) -> {
            String uploadId = buf.readUtf();
            String avatarId = buf.readUtf();
            String clientHash = buf.readUtf();
            int totalChunks = buf.readInt();
            int totalSize = buf.readInt();

            server.execute(() -> {
                System.out.println("Начало загрузки " + avatarId + ", чанков: " + totalChunks);

                UploadInfo info = new UploadInfo();
                info.owner = player.getUUID();
                info.avatarId = avatarId;
                info.hash = clientHash;
                info.totalChunks = totalChunks;
                info.receivedChunks = 0;
                info.lastChunkTime = System.currentTimeMillis();

                uploads.computeIfAbsent(player.getUUID(), k -> new HashMap<>()).put(uploadId, info);

                FriendlyByteBuf ackBuf = PacketByteBufs.create();
                ackBuf.writeUtf(uploadId);
                ackBuf.writeBoolean(true);
                ServerPlayNetworking.send(player, NetworkingConstants.S2C_UPLOAD_AVATAR_ACK, ackBuf);
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_UPLOAD_AVATAR_CHUNK, (server, player, handler, buf, responseSender) -> {
            String uploadId = buf.readUtf();
            int chunkIndex = buf.readInt();
            byte[] chunkData = buf.readByteArray();

            server.execute(() -> {
                Map<String, UploadInfo> userUploads = uploads.get(player.getUUID());
                if (userUploads == null) return;

                UploadInfo info = userUploads.get(uploadId);
                if (info == null) return;

                AvatarStorage.saveAvatarChunk(player.getUUID(), uploadId, chunkIndex, chunkData);
                info.receivedChunks++;
                info.lastChunkTime = System.currentTimeMillis();

                FriendlyByteBuf ackBuf = PacketByteBufs.create();
                ackBuf.writeUtf(uploadId);
                ackBuf.writeInt(chunkIndex);
                ServerPlayNetworking.send(player, NetworkingConstants.S2C_UPLOAD_AVATAR_ACK, ackBuf);
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_UPLOAD_AVATAR_END, (server, player, handler, buf, responseSender) -> {
            String uploadId = buf.readUtf();

            server.execute(() -> {
                Map<String, UploadInfo> userUploads = uploads.get(player.getUUID());
                if (userUploads == null) return;

                UploadInfo info = userUploads.get(uploadId);
                if (info == null) return;

                byte[] fullData = AvatarStorage.assembleAvatarFromChunks(info.owner, uploadId, info.totalChunks);

                if (fullData != null) {
                    String oldAvatarId = AvatarStorage.getEquippedAvatarId(info.owner);
                    if (oldAvatarId != null) {
                        AvatarStorage.deleteAvatar(info.owner, oldAvatarId);
                    }

                    AvatarStorage.saveAvatar(info.owner, info.avatarId, fullData);
                    AvatarStorage.saveAvatarHash(info.owner, info.avatarId, info.hash);
                    AvatarStorage.setEquippedAvatar(info.owner, info.avatarId);

                    System.out.println("Аватар собран и сохранен: " + info.avatarId);
                    broadcastUpdate(server, info.owner);
                } else {
                    System.err.println("Ошибка сборки аватара " + info.avatarId);
                }

                userUploads.remove(uploadId);
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_DELETE_AVATAR, (server, player, handler, buf, responseSender) -> {
            String avatarId = buf.readUtf();
            server.execute(() -> {
                AvatarStorage.deleteAvatar(player.getUUID(), avatarId);
                System.out.println("Server: Удален аватар " + avatarId);
                broadcastUpdate(server, player.getUUID());
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_EQUIP_AVATAR, (server, player, handler, buf, responseSender) -> {
            String avatarId = buf.readUtf();
            if (avatarId.isEmpty()) avatarId = null;

            String finalId = avatarId;
            server.execute(() -> {
                AvatarStorage.setEquippedAvatar(player.getUUID(), finalId);
                System.out.println("Server: Игрок " + player.getName().getString() + " надел " + finalId);
                broadcastUpdate(server, player.getUUID());
            });
        });

        // --- ЧАНКОВАЯ ОТПРАВКА АВАТАРА (адаптировано из 1.20.1) ---
        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_REQUEST_AVATAR_BODY, (server, player, handler, buf, responseSender) -> {
            UUID ownerId = buf.readUUID();
            String avatarId = buf.readUtf();
            String hash = buf.readUtf();

            server.execute(() -> {
                byte[] data = AvatarStorage.readAvatar(ownerId, avatarId);
                if (data == null) return;

                int chunkSize = 30000;
                int totalChunks = (int) Math.ceil(data.length / (double) chunkSize);
                String responseId = UUID.randomUUID().toString();

                FriendlyByteBuf startBuf = PacketByteBufs.create();
                startBuf.writeUUID(ownerId);
                startBuf.writeUtf(avatarId);
                startBuf.writeUtf(hash);
                startBuf.writeUtf(responseId);
                startBuf.writeInt(totalChunks);
                startBuf.writeInt(data.length);
                ServerPlayNetworking.send(player, NetworkingConstants.S2C_RESPONSE_AVATAR_BODY_START, startBuf);

                for (int i = 0; i < totalChunks; i++) {
                    int start = i * chunkSize;
                    int end = Math.min(start + chunkSize, data.length);
                    int length = end - start;
                    byte[] chunk = new byte[length];
                    System.arraycopy(data, start, chunk, 0, length);

                    FriendlyByteBuf chunkBuf = PacketByteBufs.create();
                    chunkBuf.writeUUID(ownerId);
                    chunkBuf.writeUtf(responseId);
                    chunkBuf.writeInt(i);
                    chunkBuf.writeByteArray(chunk);
                    ServerPlayNetworking.send(player, NetworkingConstants.S2C_RESPONSE_AVATAR_BODY_CHUNK, chunkBuf);
                }

                FriendlyByteBuf endBuf = PacketByteBufs.create();
                endBuf.writeUUID(ownerId);
                endBuf.writeUtf(responseId);
                ServerPlayNetworking.send(player, NetworkingConstants.S2C_RESPONSE_AVATAR_BODY_END, endBuf);
            });
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_FIGURA_PROTO, (server, player, handler, buf, responseSender) -> {
            byte[] rawData = new byte[buf.readableBytes()];
            buf.readBytes(rawData);
            if (rawData.length == 0) return;

            if (rawData[0] == 1) {
                server.execute(() -> {
                    for (ServerPlayer otherPlayer : server.getPlayerList().getPlayers()) {
                        if (otherPlayer.getUUID().equals(player.getUUID())) continue;
                        FriendlyByteBuf pingBuf = PacketByteBufs.create();
                        pingBuf.writeByte(1);
                        pingBuf.writeUUID(player.getUUID());
                        pingBuf.writeBytes(rawData, 1, rawData.length - 1);
                        ServerPlayNetworking.send(otherPlayer, NetworkingConstants.S2C_FIGURA_PROTO_UPDATE, pingBuf);
                    }
                });
            }
        });
    }

    private static void sendUserInfo(ServerPlayer receiver, UUID targetUuid) {
        String jsonResponse = AvatarStorage.generateUserInfo(targetUuid);
        FriendlyByteBuf responseBuf = PacketByteBufs.create();
        responseBuf.writeUUID(targetUuid);
        responseBuf.writeInt(200);
        responseBuf.writeUtf(jsonResponse);
        ServerPlayNetworking.send(receiver, NetworkingConstants.S2C_RESPONSE_USER, responseBuf);
    }

    private static void broadcastUpdate(MinecraftServer server, UUID targetUuid) {
        String jsonResponse = AvatarStorage.generateUserInfo(targetUuid);
        FriendlyByteBuf responseBuf = PacketByteBufs.create();
        responseBuf.writeUUID(targetUuid);
        responseBuf.writeInt(200);
        responseBuf.writeUtf(jsonResponse);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(player, NetworkingConstants.S2C_RESPONSE_USER, responseBuf);
        }
    }
}