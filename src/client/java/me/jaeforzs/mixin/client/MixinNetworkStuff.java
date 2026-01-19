package me.jaeforzs.mixin.client;

import com.mojang.datafixers.util.Pair;
import me.jaeforzs.networking.YoHoHoClientNetworking;
import net.minecraft.client.Minecraft;
// Импортируем стандартный компонент перевода для 1.18.2
import net.minecraft.network.chat.TranslatableComponent;
import org.figuramc.figura.avatar.UserData;
import org.figuramc.figura.backend2.NetworkStuff;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

@Mixin(NetworkStuff.class)
public class MixinNetworkStuff {

    @Shadow(remap = false) public static int backendStatus;
    @Shadow(remap = false) public static String disconnectedReason;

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

    @Overwrite(remap = false)
    public static void tick() {
        if (Minecraft.getInstance().getConnection() != null) {
            backendStatus = 3; // CONNECTED
            disconnectedReason = null;
        } else {
            backendStatus = 1; // DISCONNECTED
        }
    }

    @Overwrite(remap = false) public static boolean isConnected() { return Minecraft.getInstance().getConnection() != null; }
    @Overwrite(remap = false) public static boolean canUpload() { return isConnected(); }
    @Overwrite(remap = false) public static int getSizeLimit() { return 100 * 1024 * 1024; }
    @Overwrite(remap = false) private static void checkAPI() {}
    @Overwrite(remap = false) public static void auth() {}
    @Overwrite(remap = false) public static void reAuth() {}
    @Overwrite(remap = false) public static void connect(String token) {}
    @Overwrite(remap = false) public static void disconnect(String reason) {}

    @Overwrite(remap = false)
    public static void getUser(UserData user) {
        if (user.id.version() != 4) return;
        YoHoHoClientNetworking.sendGetUser(user.id);
    }

    @Overwrite(remap = false)
    public static void getAvatar(UserData target, java.util.UUID owner, String id, String hash) {
        if (target.id.version() != 4) return;
        YoHoHoClientNetworking.sendGetAvatar(owner, id, hash);
    }

    /**
     * @author Jaeforzs
     * @reason Логика выбора аватара через пакеты
     */
    @Overwrite(remap = false)
    public static void equipAvatar(List<Pair<UUID, String>> avatars) {
        if (avatars == null || avatars.isEmpty()) {
            YoHoHoClientNetworking.sendEquipAvatar(null);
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

        // ИСПРАВЛЕНИЕ ЗДЕСЬ:
        org.figuramc.figura.gui.FiguraToast.sendToast(new TranslatableComponent("backend.equip_success"));
    }

    @Overwrite(remap = false)
    public static void uploadAvatar(org.figuramc.figura.avatar.Avatar avatar) {
        if (avatar == null || avatar.nbt == null) return;

        String id = (avatar.id == null || avatar.id.isEmpty()) ? UUID.randomUUID().toString() : avatar.id;

        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            net.minecraft.nbt.NbtIo.writeCompressed(avatar.nbt, baos);
            byte[] data = baos.toByteArray();

            String hash = calculateHash(data);

            System.out.println("Mixin: Загрузка " + id + " Hash: " + hash);
            YoHoHoClientNetworking.sendUploadAvatar(id, hash, data);

            baos.close();

            // ИСПРАВЛЕНИЕ ЗДЕСЬ:
            org.figuramc.figura.gui.FiguraToast.sendToast(new TranslatableComponent("backend.upload_success"));

            org.figuramc.figura.avatar.AvatarManager.localUploaded = true;

        } catch (Exception e) {
            e.printStackTrace();
            // ИСПРАВЛЕНИЕ ЗДЕСЬ:
            org.figuramc.figura.gui.FiguraToast.sendToast(
                    new TranslatableComponent("backend.upload_error"),
                    org.figuramc.figura.gui.FiguraToast.ToastType.ERROR
            );
        }
    }

    @Overwrite(remap = false)
    public static void deleteAvatar(String avatar) {
        String id = (avatar == null || avatar.isEmpty()) ? "avatar" : avatar;
        YoHoHoClientNetworking.sendDeleteAvatar(id);

        // ИСПРАВЛЕНИЕ ЗДЕСЬ:
        org.figuramc.figura.gui.FiguraToast.sendToast(new TranslatableComponent("backend.delete_success"));
    }

    @Overwrite(remap = false)
    public static void sendPing(int id, boolean sync, byte[] data) {
        try {
            java.nio.ByteBuffer buffer = org.figuramc.figura.backend2.websocket.C2SMessageHandler.ping(id, sync, data);
            YoHoHoClientNetworking.sendFiguraProto(buffer);
            org.figuramc.figura.backend2.NetworkStuff.pingsSent++;
            if (org.figuramc.figura.backend2.NetworkStuff.lastPing == 0)
                org.figuramc.figura.backend2.NetworkStuff.lastPing = org.figuramc.figura.FiguraMod.ticks;
        } catch (Exception e) {
            org.figuramc.figura.FiguraMod.LOGGER.error("Failed to send ping", e);
        }
    }
}