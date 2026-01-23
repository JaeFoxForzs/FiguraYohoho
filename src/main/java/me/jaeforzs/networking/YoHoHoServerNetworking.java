package me.jaeforzs.networking;

import me.jaeforzs.storage.AvatarStorage;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;

public class YoHoHoServerNetworking {

    public static void init() {

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer newPlayer = handler.player;

            // 1. Отправляем новичку данные о других
            for (ServerPlayer existingPlayer : server.getPlayerList().getPlayers()) {
                if (existingPlayer.getUUID().equals(newPlayer.getUUID())) continue;
                sendUserInfo(newPlayer, existingPlayer.getUUID());
            }

            // 2. Сообщаем другим о новичке
            server.execute(() -> broadcastUpdate(server, newPlayer.getUUID()));
        });

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_REQUEST_USER, (server, player, handler, buf, responseSender) -> {
            UUID targetUuid = buf.readUUID();
            // System.out.println("DEBUG: Запрос инфо о " + targetUuid + " от " + player.getName().getString());
            server.execute(() -> sendUserInfo(player, targetUuid));
        });

        // --- ЗАГРУЗКА И АВТО-ЭКИПИРОВКА ---
        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_UPLOAD_AVATAR, (server, player, handler, buf, responseSender) -> {
            String avatarId = buf.readUtf();
            String clientHash = buf.readUtf(); // Хеш от клиента
            byte[] data = buf.readByteArray();

            server.execute(() -> {
                System.out.println("Server: Получен новый аватар от " + player.getName().getString());

                // 1. УЗНАЕМ, КАКОЙ АВАТАР СЕЙЧАС НАДЕТ
                String oldAvatarId = AvatarStorage.getEquippedAvatarId(player.getUUID());

                // 2. ЕСЛИ ЕСТЬ СТАРЫЙ - УДАЛЯЕМ ЕГО ФАЙЛЫ
                // (Это также удалит запись в active.txt, но мы её сейчас пересоздадим)
                if (oldAvatarId != null) {
                    AvatarStorage.deleteAvatar(player.getUUID(), oldAvatarId);
                    System.out.println("Server: Удален старый файл " + oldAvatarId);
                }

                // 3. СОХРАНЯЕМ НОВЫЙ
                AvatarStorage.saveAvatar(player.getUUID(), avatarId, data);
                AvatarStorage.saveAvatarHash(player.getUUID(), avatarId, clientHash);

                // 4. НАДЕВАЕМ ЕГО (Создаем active.txt заново)
                AvatarStorage.setEquippedAvatar(player.getUUID(), avatarId);

                // 5. Рассылаем всем обновление
                broadcastUpdate(server, player.getUUID());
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

        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_REQUEST_AVATAR_BODY, (server, player, handler, buf, responseSender) -> {
            UUID ownerId = buf.readUUID();
            String avatarId = buf.readUtf();
            String hash = buf.readUtf();

            server.execute(() -> {
                byte[] data = AvatarStorage.readAvatar(ownerId, avatarId);
                if (data != null) {
                    FriendlyByteBuf response = PacketByteBufs.create();
                    response.writeUUID(ownerId);
                    response.writeUtf(avatarId);
                    // Возвращаем тот же хеш, что запросил клиент, или сохраненный
                    response.writeUtf(hash);
                    response.writeByteArray(data);
                    ServerPlayNetworking.send(player, NetworkingConstants.S2C_RESPONSE_AVATAR_BODY, response);
                    // System.out.println("DEBUG: Отправлен файл аватара игроку " + player.getName().getString());
                }
            });
        });

        // Пинги (без изменений)
        ServerPlayNetworking.registerGlobalReceiver(NetworkingConstants.C2S_FIGURA_PROTO, (server, player, handler, buf, responseSender) -> {
            byte[] rawData = new byte[buf.readableBytes()];
            buf.readBytes(rawData);
            if (rawData.length == 0) return;

            if (rawData[0] == 1) { // PING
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