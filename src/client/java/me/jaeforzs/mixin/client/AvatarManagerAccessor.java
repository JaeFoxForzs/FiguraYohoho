package me.jaeforzs.mixin.client;

import org.figuramc.figura.avatar.AvatarManager;
import org.figuramc.figura.avatar.UserData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.UUID;

@Mixin(AvatarManager.class)
public interface AvatarManagerAccessor {
    @Accessor(value = "LOADED_USERS", remap = false)
    static Map<UUID, UserData> getLoadedUsers() {
        throw new AssertionError();
    }
}