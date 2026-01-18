package me.jaeforzs;

import me.jaeforzs.networking.YoHoHoServerNetworking;
import net.fabricmc.api.ModInitializer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FiguraYoHoHo implements ModInitializer {
	public static final String MOD_ID = "figura_offline";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Привет пиратский сервер!");
		YoHoHoServerNetworking.init();
	}
}