package pizza.cherry.prof;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Один раз за запуск проверяет последний релиз мода на GitHub и пишет в чат,
 * если вышла версия новее установленной.
 */
public final class UpdateCheck {
	private static final String RELEASE_URL =
			"https://api.github.com/repos/DenkaGrief-creat/cherry-prof/releases/latest";
	private static final String USER_AGENT = "CherryProfile/1.0 (Fabric)";

	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(8))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	private static final ExecutorService POOL = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "cherryprof-update");
		thread.setDaemon(true);
		return thread;
	});

	private static boolean started;
	private static boolean told;

	private UpdateCheck() {
	}

	/** Вызывается каждый тик: проверка идёт один раз, когда игрок уже в мире. */
	public static void tick(Minecraft client) {
		if (started || client == null || client.player == null) {
			return;
		}
		started = true;
		POOL.execute(() -> {
			String latest = fetchLatest();
			if (latest == null) {
				return;
			}
			String current = currentVersion();
			if (!isNewer(latest, current)) {
				CherryProfileClient.LOGGER.info("Мод обновлён: у вас {}, последняя {}", current, latest);
				return;
			}
			CherryProfileClient.LOGGER.info("Доступна новая версия мода: {} (у вас {})", latest, current);
			client.execute(() -> {
				if (told || client.player == null) {
					return;
				}
				told = true;
				client.gui.getChat().addClientSystemMessage(
						Component.literal(Lang.get("cherryprof.update.available", latest, current)));
			});
		});
	}

	/** Версия установленного мода, например 1.4.9. */
	private static String currentVersion() {
		return FabricLoader.getInstance().getModContainer(CherryProfileClient.MOD_ID)
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("0");
	}

	/** Тег последнего релиза без «v» и без пометки версии игры: v1.4.9+26.1 → 1.4.9. */
	private static String fetchLatest() {
		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(RELEASE_URL))
					.timeout(Duration.ofSeconds(10))
					.header("Accept", "application/vnd.github+json")
					.header("User-Agent", USER_AGENT)
					.GET()
					.build();
			HttpResponse<String> response = HTTP.send(request,
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				return null;
			}
			JsonElement root = JsonParser.parseString(response.body());
			if (!root.isJsonObject()) {
				return null;
			}
			JsonObject release = root.getAsJsonObject();
			if (!release.has("tag_name") || release.get("tag_name").isJsonNull()) {
				return null;
			}
			return clean(release.get("tag_name").getAsString());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			CherryProfileClient.LOGGER.info("Проверка обновлений не удалась: {}", e.toString());
			return null;
		}
	}

	private static String clean(String tag) {
		String value = tag.trim();
		while (value.startsWith("v") || value.startsWith("V")) {
			value = value.substring(1);
		}
		int plus = value.indexOf('+');
		return plus < 0 ? value : value.substring(0, plus);
	}

	/** Сравнивает версии по числам через точку: 1.5.0 новее 1.4.9. */
	static boolean isNewer(String latest, String current) {
		String[] left = latest.split("\\.");
		String[] right = current.split("\\.");
		int size = Math.max(left.length, right.length);
		for (int i = 0; i < size; i++) {
			int a = number(left, i);
			int b = number(right, i);
			if (a != b) {
				return a > b;
			}
		}
		return false;
	}

	private static int number(String[] parts, int index) {
		if (index >= parts.length) {
			return 0;
		}
		String digits = parts[index].replaceAll("[^0-9].*$", "");
		if (digits.isEmpty()) {
			return 0;
		}
		try {
			return Integer.parseInt(digits);
		} catch (NumberFormatException e) {
			return 0;
		}
	}
}
