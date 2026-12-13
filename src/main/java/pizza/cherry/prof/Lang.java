package pizza.cherry.prof;

import net.minecraft.network.chat.Component;

/**
 * Все надписи окна берутся из ресурсов: assets/cherryprof/lang.
 * Так мод работает и на русском, и на английском.
 */
public final class Lang {
	private Lang() {
	}

	public static String get(String key, Object... args) {
		return Component.translatable(key, args).getString();
	}
}
