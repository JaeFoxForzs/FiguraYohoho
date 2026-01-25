package me.jaeforzs.networking;

import net.minecraft.resources.ResourceLocation;

public class NetworkingConstants {
    public static final String MOD_ID = "figura_yo_ho_ho";

    // --- C2S (Client -> Server) ---
    public static final ResourceLocation C2S_REQUEST_USER = new ResourceLocation(MOD_ID, "req_user");

    // Чанковая загрузка аватара (добавлено из 1.20.1)
    public static final ResourceLocation C2S_UPLOAD_AVATAR_START = new ResourceLocation(MOD_ID, "upload_avatar_start");
    public static final ResourceLocation C2S_UPLOAD_AVATAR_CHUNK = new ResourceLocation(MOD_ID, "upload_avatar_chunk");
    public static final ResourceLocation C2S_UPLOAD_AVATAR_END = new ResourceLocation(MOD_ID, "upload_avatar_end");

    public static final ResourceLocation C2S_DELETE_AVATAR = new ResourceLocation(MOD_ID, "delete_avatar");
    public static final ResourceLocation C2S_REQUEST_AVATAR_BODY = new ResourceLocation(MOD_ID, "req_avatar_body");
    public static final ResourceLocation C2S_FIGURA_PROTO = new ResourceLocation(MOD_ID, "figura_proto");
    public static final ResourceLocation C2S_EQUIP_AVATAR = new ResourceLocation(MOD_ID, "equip_avatar");

    // --- S2C (Server -> Client) ---
    public static final ResourceLocation S2C_RESPONSE_USER = new ResourceLocation(MOD_ID, "res_user");

    // Чанковая отправка аватара (добавлено из 1.20.1)
    public static final ResourceLocation S2C_RESPONSE_AVATAR_BODY_START = new ResourceLocation(MOD_ID, "res_avatar_body_start");
    public static final ResourceLocation S2C_RESPONSE_AVATAR_BODY_CHUNK = new ResourceLocation(MOD_ID, "res_avatar_body_chunk");
    public static final ResourceLocation S2C_RESPONSE_AVATAR_BODY_END = new ResourceLocation(MOD_ID, "res_avatar_body_end");

    public static final ResourceLocation S2C_FIGURA_PROTO_UPDATE = new ResourceLocation(MOD_ID, "figura_proto_update");
    public static final ResourceLocation S2C_UPLOAD_AVATAR_ACK = new ResourceLocation(MOD_ID, "upload_avatar_ack");
}