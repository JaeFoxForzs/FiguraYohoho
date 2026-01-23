// file: C:/Users/Vladi/MCreatorWorkspaces/figura-yo-ho-ho-template-1.20.1/src/client/java/me/jaeforzs/mixin/client/MixinNetworkStuff.java

package me.jaeforzs.mixin.client;

import com.mojang.datafixers.util.Pair;
import me.jaeforzs.networking.YoHoHoClientNetworking;
import net.minecraft.client.Minecraft;
import org.figuramc.figura.avatar.UserData;
import org.figuramc.figura.backend2.NetworkStuff;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

@Mixin(NetworkStuff.class)
public class MixinNetworkStuff {

    @Shadow(remap = false) public static int backendStatus;
    @Shadow(remap = false) public static String disconnectedReason;

    // Shadow переменных для пинга, чтобы анимации работали корректно
    @Shadow(remap = false) public static int pingsSent;
    @Shadow(remap = false) public static int lastPing;

    private static String calculateHash(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] encodedhash = digest.digest(data);
            StringBuilder hexString = new StringBuilder();
            for (byte b : encodedhash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) { return "hash_error"; }
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onTick(CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            // Эмулируем статус "Подключено", чтобы GUI фигуры не ругался
            if (Minecraft.getInstance().getConnection() != null) {
                backendStatus = 3; // CONNECTED
                disconnectedReason = null;
            } else {
                backendStatus = 1; // DISCONNECTED
            }
            // Отменяем оригинальный tick, чтобы Figura не пыталась ре-авторизоваться в облаке
            ci.cancel();
        }
    }

    @Inject(method = "isConnected", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onIsConnected(CallbackInfoReturnable<Boolean> cir) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            // Для нашего режима мы подключены, если мы на сервере
            cir.setReturnValue(Minecraft.getInstance().getConnection() != null);
        }
    }

    @Inject(method = "canUpload", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onCanUpload(CallbackInfoReturnable<Boolean> cir) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            // Игнорируем uploadRate (лимиты скорости), на своем сервере можно лить быстро
            cir.setReturnValue(Minecraft.getInstance().getConnection() != null);
        }
    }

    @Inject(method = "getSizeLimit", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onGetSizeLimit(CallbackInfoReturnable<Integer> cir) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            cir.setReturnValue(100 * 1024 * 1024); // 100 MB лимит
        }
    }

    // --- БЛОКИРОВКА АВТОРИЗАЦИИ ---
    // Блокируем попытки фигуры постучаться на свои сервера, пока мы в пиратском режиме

    @Inject(method = "checkAPI", at = @At("HEAD"), cancellable = true, remap = false)
    private static void blockCheckAPI(CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) ci.cancel();
    }

    @Inject(method = "auth", at = @At("HEAD"), cancellable = true, remap = false)
    private static void blockAuth(CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) ci.cancel();
    }

    @Inject(method = "reAuth", at = @At("HEAD"), cancellable = true, remap = false)
    private static void blockReAuth(CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) ci.cancel();
    }

    @Inject(method = "connect", at = @At("HEAD"), cancellable = true, remap = false)
    private static void blockConnect(String token, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) ci.cancel();
    }

    @Inject(method = "disconnect", at = @At("HEAD"), cancellable = true, remap = false)
    private static void blockDisconnect(String reason, CallbackInfo ci) {
        // Не даем фигуре разорвать наше соединение
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) ci.cancel();
    }

    // --- ПЕРЕХВАТ ЛОГИКИ ---

    @Inject(method = "getUser", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onGetUser(UserData user, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            // ВАЖНО: Мы убрали проверку "user.id.version() == 4".
            // Теперь это будет работать и для Offline UUID (версия 3), что важно для пираток.
            YoHoHoClientNetworking.sendGetUser(user.id);
            ci.cancel();
        }
    }

    @Inject(method = "getAvatar", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onGetAvatar(UserData target, java.util.UUID owner, String id, String hash, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            YoHoHoClientNetworking.sendGetAvatar(owner, id, hash);
            ci.cancel();
        }
    }

    @Inject(method = "equipAvatar", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onEquipAvatar(List<Pair<UUID, String>> avatars, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            if (avatars == null || avatars.isEmpty()) {
                YoHoHoClientNetworking.sendEquipAvatar(null);
                ci.cancel();
                return;
            }

            UUID playerUUID = Minecraft.getInstance().player.getUUID();
            String idToEquip = null;
            for (Pair<UUID, String> entry : avatars) {
                if (entry.getFirst().equals(playerUUID)) {
                    idToEquip = entry.getSecond();
                    break;
                }
            }

            YoHoHoClientNetworking.sendEquipAvatar(idToEquip);
            org.figuramc.figura.gui.FiguraToast.sendToast(org.figuramc.figura.utils.FiguraText.of("backend.equip_success"));

            ci.cancel();
        }
    }

    @Inject(method = "uploadAvatar", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onUploadAvatar(org.figuramc.figura.avatar.Avatar avatar, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            if (avatar != null && avatar.nbt != null) {
                String id = (avatar.id == null || avatar.id.isEmpty()) ? UUID.randomUUID().toString() : avatar.id;
                try {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    net.minecraft.nbt.NbtIo.writeCompressed(avatar.nbt, baos);
                    byte[] data = baos.toByteArray();
                    String hash = calculateHash(data);

                    System.out.println("Mixin (YoHoHo): Загрузка " + id);
                    YoHoHoClientNetworking.sendUploadAvatar(id, hash, data);
                    baos.close();

                    org.figuramc.figura.gui.FiguraToast.sendToast(org.figuramc.figura.utils.FiguraText.of("backend.upload_success"));
                    org.figuramc.figura.avatar.AvatarManager.localUploaded = true;
                } catch (Exception e) {
                    e.printStackTrace();
                    org.figuramc.figura.gui.FiguraToast.sendToast(org.figuramc.figura.utils.FiguraText.of("backend.upload_error"), org.figuramc.figura.gui.FiguraToast.ToastType.ERROR);
                }
            }
            ci.cancel();
        }
    }

    @Inject(method = "deleteAvatar", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onDeleteAvatar(String avatar, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            String id = (avatar == null || avatar.isEmpty()) ? "avatar" : avatar;
            YoHoHoClientNetworking.sendDeleteAvatar(id);
            org.figuramc.figura.gui.FiguraToast.sendToast(org.figuramc.figura.utils.FiguraText.of("backend.delete_success"));
            ci.cancel();
        }
    }

    @Inject(method = "sendPing", at = @At("HEAD"), cancellable = true, remap = false)
    private static void onSendPing(int id, boolean sync, byte[] data, CallbackInfo ci) {
        if (YoHoHoClientNetworking.isOnYoHoHoServer()) {
            try {
                // Создаем буфер через метод фигуры, чтобы формат совпадал
                java.nio.ByteBuffer buffer = org.figuramc.figura.backend2.websocket.C2SMessageHandler.ping(id, sync, data);
                // Отправляем через нашу сеть
                YoHoHoClientNetworking.sendFiguraProto(buffer);

                // ОБНОВЛЯЕМ СТАТИСТИКУ (важно для работы некоторых Lua скриптов)
                pingsSent++;
                if (lastPing == 0)
                    lastPing = org.figuramc.figura.FiguraMod.ticks;

            } catch (Exception e) {
                org.figuramc.figura.FiguraMod.LOGGER.error("Failed to send ping", e);
            }
            ci.cancel();
        }
    }
}