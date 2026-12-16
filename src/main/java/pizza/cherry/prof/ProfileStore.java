package pizza.cherry.prof;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Общая папка данных мода: кэш профилей, скачанные картинки и статистика /stats.
 * По умолчанию это {@code %LOCALAPPDATA%\Profiles} (на Windows —
 * {@code C:\Users\<имя>\AppData\Local\Profiles}). Папка создаётся автоматически.
 */
public final class ProfileStore {
	private ProfileStore() {
	}

	/** Папка данных мода. */
	public static Path dir() {
		String localAppData = System.getenv("LOCALAPPDATA");
		if (localAppData != null && !localAppData.isBlank()) {
			return Path.of(localAppData, "Profiles");
		}
		String userHome = System.getProperty("user.home", ".");
		return Path.of(userHome, "AppData", "Local", "Profiles");
	}

	/** Создаёт папку данных, если её ещё нет. */
	public static Path ensureDirectory() {
		Path dir = dir();
		try {
			Files.createDirectories(dir);
		} catch (IOException exception) {
			CherryProfileClient.LOGGER.warn("Не удалось создать папку данных мода {}", dir, exception);
		}
		return dir;
	}

	/** Путь к файлу внутри папки данных; сама папка при этом создаётся. */
	public static Path resolve(String fileName) {
		return ensureDirectory().resolve(fileName);
	}

	/** Папка со скачанными картинками (аватары, фоны, рамки). */
	public static Path avatarsDir() {
		Path dir = resolve("avatars");
		try {
			Files.createDirectories(dir);
		} catch (IOException exception) {
			CherryProfileClient.LOGGER.warn("Не удалось создать папку картинок {}", dir, exception);
		}
		return dir;
	}
}
