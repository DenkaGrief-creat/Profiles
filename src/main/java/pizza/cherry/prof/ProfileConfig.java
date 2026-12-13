package pizza.cherry.prof;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Настройки мода: цвет интерфейса и вид шкалы K/D. Хранятся в
 * config/cherryprof.json, применяются сразу и переживают перезапуск.
 *
 * <p>Цвет задаётся оттенком (0–359): из него собираются и яркие надписи,
 * и тёмные панели окна. Насыщенность и яркость панелей постоянные,
 * поэтому любой оттенок остаётся читаемым на тёмном фоне.
 */
public final class ProfileConfig {
	public static final int DEFAULT_HUE = 42;
	private static final float SATURATION = 0.72F;
	private static final float BRIGHTNESS = 0.95F;

	public enum KdStyle {
		ARC,
		BAR
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static ProfileConfig instance;

	private int hue = DEFAULT_HUE;
	private KdStyle kdStyle = KdStyle.BAR;

	private ProfileConfig() {
	}

	public static ProfileConfig get() {
		if (instance == null) {
			instance = read();
		}
		return instance;
	}

	private static ProfileConfig read() {
		ProfileConfig config = new ProfileConfig();
		Path path = path();
		if (!Files.exists(path)) {
			return config;
		}

		try {
			ProfileConfig saved = GSON.fromJson(Files.readString(path), ProfileConfig.class);
			if (saved != null) {
				config.hue = Math.floorMod(saved.hue, 360);
				config.kdStyle = saved.kdStyle == null ? KdStyle.BAR : saved.kdStyle;
			}
		} catch (Exception e) {
			CherryProfileClient.LOGGER.warn("Настройки профиля не прочитаны, беру значения по умолчанию", e);
		}
		return config;
	}

	public void save() {
		try {
			Path path = path();
			Files.createDirectories(path.getParent());
			Files.writeString(path, GSON.toJson(this));
			CherryProfileClient.LOGGER.info("Настройки профиля сохранены: оттенок {} (цвет #{}, шкала K/D {})",
					hue, String.format("%06X", accent() & 0xFFFFFF), kdStyle);
		} catch (IOException e) {
			CherryProfileClient.LOGGER.warn("Настройки профиля не сохранены", e);
		}
	}

	private static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve("cherryprof.json");
	}

	/** Яркий цвет интерфейса, собранный из оттенка. */
	public int accent() {
		return hueColor(hue, SATURATION, BRIGHTNESS);
	}

	/** Тёмный оттенок того же цвета — для фона, рамок и плашек окна. */
	public int shade(float saturation, float brightness) {
		return hueColor(hue, saturation, brightness);
	}

	public int hue() {
		return hue;
	}

	public void hue(int value) {
		this.hue = Math.floorMod(value, 360);
	}

	public KdStyle kdStyle() {
		return kdStyle;
	}

	public void kdStyle(KdStyle style) {
		this.kdStyle = style;
	}

	/** Яркий цвет для любого оттенка — нужен для градиента на ползунке. */
	public static int colorForHue(int hue) {
		return hueColor(hue, SATURATION, BRIGHTNESS);
	}

	/** Оттенок 0–359 в цвет ARGB с заданными насыщенностью и яркостью. */
	public static int hueColor(int hue, float saturation, float brightness) {
		float sector = Math.floorMod(hue, 360) / 60.0F;
		int index = (int) Math.floor(sector);
		float fraction = sector - index;

		float p = brightness * (1.0F - saturation);
		float q = brightness * (1.0F - saturation * fraction);
		float t = brightness * (1.0F - saturation * (1.0F - fraction));

		float red;
		float green;
		float blue;
		switch (index % 6) {
			case 0 -> {
				red = brightness;
				green = t;
				blue = p;
			}
			case 1 -> {
				red = q;
				green = brightness;
				blue = p;
			}
			case 2 -> {
				red = p;
				green = brightness;
				blue = t;
			}
			case 3 -> {
				red = p;
				green = q;
				blue = brightness;
			}
			case 4 -> {
				red = t;
				green = p;
				blue = brightness;
			}
			default -> {
				red = brightness;
				green = p;
				blue = q;
			}
		}

		return 0xFF000000
				| (Math.round(red * 255.0F) << 16)
				| (Math.round(green * 255.0F) << 8)
				| Math.round(blue * 255.0F);
	}
}
