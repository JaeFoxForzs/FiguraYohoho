package me.jaeforzs;

import me.jaeforzs.networking.YoHoHoClientNetworking;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v1.ClientCommandManager;
import net.minecraft.network.chat.TextComponent;

import java.util.UUID;

public class FiguraYoHoHoClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// Инициализация сети
		YoHoHoClientNetworking.init();

		// --- ВРЕМЕННЫЙ ТЕСТ (Адаптировано для 1.18.2) ---
		// В 1.18.2 регистрируем прямо в DISPATCHER
		ClientCommandManager.DISPATCHER.register(
				ClientCommandManager.literal("test_network")
						.executes(context -> {
							// Пишем в чат игроку (используем TextComponent)
							context.getSource().sendFeedback(new TextComponent("Отправляю тестовый пакет..."));

							// Отправляем пакет
							YoHoHoClientNetworking.sendGetUser(UUID.randomUUID());

							return 1;
						})
		);
	}
}