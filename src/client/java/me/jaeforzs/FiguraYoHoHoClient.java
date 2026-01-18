package me.jaeforzs;

import me.jaeforzs.networking.YoHoHoClientNetworking;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.network.chat.Component;

import java.util.UUID;

public class FiguraYoHoHoClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// Инициализация твоей сети
		me.jaeforzs.networking.YoHoHoClientNetworking.init();

		// --- ВРЕМЕННЫЙ ТЕСТ ---
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(ClientCommandManager.literal("test_network")
					.executes(context -> {
						// Пишем в чат игроку
						context.getSource().sendFeedback(Component.literal("Отправляю тестовый пакет..."));

						// Отправляем пакет "Запросить пользователя" со случайным UUID
						YoHoHoClientNetworking.sendGetUser(UUID.randomUUID());

						return 1;
					}));
		});
	}
}