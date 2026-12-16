package pizza.cherry.prof;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Кэш профилей: повторное открытие окна не тратит запросы к сайту.
 * Профили и данные cm2news живут 5 минут, картинки — до перезапуска и на диске.
 * Всё сохраняется в {@code %LOCALAPPDATA%\Profiles\cache.json}, картинки — в
 * {@code %LOCALAPPDATA%\Profiles\avatars}.
 */
public final class ProfileCache {
	private static final long TTL_MS = 5L * 60L * 1000L;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Object DISK_LOCK = new Object();

	private record Entry<T>(T value, long at) {
		boolean fresh() {
			return System.currentTimeMillis() - at < TTL_MS;
		}
	}

	private static final Map<String, Entry<ProfileData>> PROFILES = new ConcurrentHashMap<>();
	private static final Map<String, Entry<Optional<PlayerExtra>>> EXTRAS = new ConcurrentHashMap<>();
	private static final Map<String, byte[]> AVATARS = new ConcurrentHashMap<>();
	private static boolean diskLoaded;

	private ProfileCache() {
	}

	/** Профиль из памяти или с диска или null, если его нет или он устарел. */
	public static ProfileData profile(String nickname) {
		loadDisk();
		Entry<ProfileData> entry = PROFILES.get(key(nickname));
		return entry != null && entry.fresh() ? entry.value() : null;
	}

	public static void putProfile(String nickname, ProfileData data) {
		loadDisk();
		PROFILES.put(key(nickname), new Entry<>(data, System.currentTimeMillis()));
		saveDisk();
	}

	/** Когда профиль был загружен, в миллисекундах; 0 — профиля в памяти нет. */
	public static long profileTime(String nickname) {
		loadDisk();
		Entry<ProfileData> entry = PROFILES.get(key(nickname));
		return entry == null ? 0L : entry.at();
	}

	/** Клан и страна из памяти или с диска: пустой Optional значит «на cm2news профиля нет». */
	public static Optional<PlayerExtra> extra(String nickname) {
		loadDisk();
		Entry<Optional<PlayerExtra>> entry = EXTRAS.get(key(nickname));
		return entry != null && entry.fresh() ? entry.value() : null;
	}

	public static void putExtra(String nickname, PlayerExtra extra) {
		loadDisk();
		EXTRAS.put(key(nickname), new Entry<>(Optional.ofNullable(extra), System.currentTimeMillis()));
		saveDisk();
	}

	/** Готовое фото по ссылке — из памяти или с диска, без повторного скачивания. */
	public static byte[] avatar(String url) {
		if (url == null) {
			return null;
		}
		byte[] cached = AVATARS.get(url);
		if (cached != null) {
			return cached;
		}
		Path file = avatarPath(url);
		if (file != null && Files.isRegularFile(file)) {
			try {
				byte[] bytes = Files.readAllBytes(file);
				if (bytes.length > 0) {
					AVATARS.put(url, bytes);
					return bytes;
				}
			} catch (Exception exception) {
				CherryProfileClient.LOGGER.warn("Не удалось прочитать картинку из кэша {}", file, exception);
			}
		}
		return null;
	}

	public static void putAvatar(String url, byte[] bytes) {
		if (url == null || bytes == null || bytes.length == 0) {
			return;
		}
		AVATARS.put(url, bytes);
		Path file = avatarPath(url);
		if (file != null) {
			try {
				Files.createDirectories(file.getParent());
				Files.write(file, bytes);
			} catch (Exception exception) {
				CherryProfileClient.LOGGER.warn("Не удалось сохранить картинку в кэш {}", file, exception);
			}
		}
	}

	private static Path avatarPath(String url) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8));
			String name = HexFormat.of().formatHex(digest) + ".bin";
			return ProfileStore.avatarsDir().resolve(name);
		} catch (Exception exception) {
			return null;
		}
	}

	private static String key(String nickname) {
		return nickname == null ? "" : nickname.trim().toLowerCase(Locale.ROOT);
	}

	private static Path diskPath() {
		return ProfileStore.resolve("cache.json");
	}

	private static void loadDisk() {
		if (diskLoaded) {
			return;
		}
		synchronized (DISK_LOCK) {
			if (diskLoaded) {
				return;
			}
			diskLoaded = true;
			Path path = ProfileStore.resolve("cache.json");
			if (!Files.isRegularFile(path)) {
				return;
			}
			try {
				JsonElement rootElement = JsonParser.parseString(Files.readString(path));
				if (rootElement == null || !rootElement.isJsonObject()) {
					return;
				}
				JsonObject root = rootElement.getAsJsonObject();
				long now = System.currentTimeMillis();
				int profiles = 0;
				JsonElement profilesElement = root.get("profiles");
				if (profilesElement != null && profilesElement.isJsonObject()) {
					for (Map.Entry<String, JsonElement> item : profilesElement.getAsJsonObject().entrySet()) {
						if (item.getValue() == null || !item.getValue().isJsonObject()) {
							continue;
						}
						JsonObject node = item.getValue().getAsJsonObject();
						long at = longValue(node, "at", 0L);
						if (at <= 0L || now - at >= TTL_MS) {
							continue;
						}
						JsonElement dataElement = node.get("data");
						if (dataElement == null || !dataElement.isJsonObject()) {
							continue;
						}
						try {
							ProfileData data = profileFromJson(dataElement.getAsJsonObject());
							PROFILES.putIfAbsent(key(item.getKey()), new Entry<>(data, at));
							profiles++;
						} catch (Exception ignored) {
							// Одна повреждённая запись не должна ломать остальной кэш.
						}
					}
				}
				int extras = 0;
				JsonElement extrasElement = root.get("extras");
				if (extrasElement != null && extrasElement.isJsonObject()) {
					for (Map.Entry<String, JsonElement> item : extrasElement.getAsJsonObject().entrySet()) {
						if (item.getValue() == null || !item.getValue().isJsonObject()) {
							continue;
						}
						JsonObject node = item.getValue().getAsJsonObject();
						long at = longValue(node, "at", 0L);
						if (at <= 0L || now - at >= TTL_MS) {
							continue;
						}
						boolean present = booleanValue(node, "present", false);
						PlayerExtra extra = null;
						if (present) {
							JsonElement dataElement = node.get("data");
							if (dataElement == null || !dataElement.isJsonObject()) {
								continue;
							}
							try {
								extra = extraFromJson(dataElement.getAsJsonObject());
							} catch (Exception ignored) {
								continue;
							}
						}
						EXTRAS.putIfAbsent(key(item.getKey()), new Entry<>(Optional.ofNullable(extra), at));
						extras++;
					}
				}
				if (profiles > 0 || extras > 0) {
					CherryProfileClient.LOGGER.info(
							"Кэш профилей взят с диска {}: профилей {}, доп. данных {}",
							path, profiles, extras);
				}
			} catch (Exception exception) {
				CherryProfileClient.LOGGER.warn("Файл кэша профилей не прочитан {}", path, exception);
			}
		}
	}

	private static void saveDisk() {
		synchronized (DISK_LOCK) {
			JsonObject root = new JsonObject();
			JsonObject profiles = new JsonObject();
			long now = System.currentTimeMillis();
			for (Map.Entry<String, Entry<ProfileData>> item : PROFILES.entrySet()) {
				Entry<ProfileData> entry = item.getValue();
				if (entry == null || entry.value() == null || now - entry.at() >= TTL_MS) {
					continue;
				}
				JsonObject node = new JsonObject();
				node.addProperty("at", entry.at());
				node.add("data", profileToJson(entry.value()));
				profiles.add(item.getKey(), node);
			}
			root.add("profiles", profiles);
			JsonObject extras = new JsonObject();
			for (Map.Entry<String, Entry<Optional<PlayerExtra>>> item : EXTRAS.entrySet()) {
				Entry<Optional<PlayerExtra>> entry = item.getValue();
				if (entry == null || now - entry.at() >= TTL_MS) {
					continue;
				}
				JsonObject node = new JsonObject();
				node.addProperty("at", entry.at());
				PlayerExtra extra = entry.value() == null ? null : entry.value().orElse(null);
				node.addProperty("present", extra != null);
				if (extra != null) {
					node.add("data", extraToJson(extra));
				}
				extras.add(item.getKey(), node);
			}
			root.add("extras", extras);
			Path path = diskPath();
			try {
				Files.createDirectories(path.getParent());
				Files.writeString(path, GSON.toJson(root));
			} catch (Exception exception) {
				CherryProfileClient.LOGGER.warn("Файл кэша профилей не сохранён {}", path, exception);
			}
		}
	}

	private static JsonObject profileToJson(ProfileData data) {
		JsonObject json = new JsonObject();
		addString(json, "accountId", data.accountId());
		addString(json, "nickname", data.nickname());
		addString(json, "displayName", data.displayName());
		addString(json, "accountType", data.accountType());
		json.addProperty("mmr", data.mmr());
		json.addProperty("prime", data.prime());
		json.addProperty("kills", data.kills());
		json.addProperty("deaths", data.deaths());
		json.addProperty("shots", data.shots());
		json.addProperty("damage", data.damage());
		json.addProperty("bombPlants", data.bombPlants());
		json.addProperty("bombDefuses", data.bombDefuses());
		json.addProperty("receivedDamage", data.receivedDamage());
		json.addProperty("pickups", data.pickups());
		json.addProperty("playtimeMinutes", data.playtimeMinutes());
		if (data.registeredAt() != null) {
			json.addProperty("registeredAt", data.registeredAt().toString());
		}
		addString(json, "mailSha256", data.mailSha256());
		return json;
	}

	private static ProfileData profileFromJson(JsonObject json) {
		String registeredRaw = stringValue(json, "registeredAt", null);
		Instant registeredAt = null;
		if (registeredRaw != null && !registeredRaw.isBlank()) {
			try {
				registeredAt = Instant.parse(registeredRaw);
			} catch (Exception ignored) {
				// Дата не критична для карточки.
			}
		}
		return new ProfileData(
				stringValue(json, "accountId", ""),
				stringValue(json, "nickname", ""),
				stringValue(json, "displayName", null),
				stringValue(json, "accountType", "DEFAULT"),
				longValue(json, "mmr", 0L),
				booleanValue(json, "prime", false),
				longValue(json, "kills", 0L),
				longValue(json, "deaths", 0L),
				longValue(json, "shots", 0L),
				longValue(json, "damage", 0L),
				longValue(json, "bombPlants", 0L),
				longValue(json, "bombDefuses", 0L),
				longValue(json, "receivedDamage", 0L),
				longValue(json, "pickups", 0L),
				longValue(json, "playtimeMinutes", 0L),
				registeredAt,
				stringValue(json, "mailSha256", null));
	}

	private static JsonObject extraToJson(PlayerExtra extra) {
		JsonObject json = new JsonObject();
		addString(json, "clanName", extra.clanName());
		addString(json, "clanRole", extra.clanRole());
		addString(json, "country", extra.country());
		addString(json, "role", extra.role());
		addString(json, "avatarFrameUrl", extra.avatarFrameUrl());
		addString(json, "backgroundUrl", extra.backgroundUrl());
		addString(json, "backgroundPosterUrl", extra.backgroundPosterUrl());
		addString(json, "backgroundKind", extra.backgroundKind());
		if (extra.backgroundDim() != null) {
			json.addProperty("backgroundDim", extra.backgroundDim());
		}
		if (extra.backgroundGlass() != null) {
			json.addProperty("backgroundGlass", extra.backgroundGlass());
		}
		if (extra.backgroundGlassBlur() != null) {
			json.addProperty("backgroundGlassBlur", extra.backgroundGlassBlur());
		}
		if (extra.backgroundGlassOpacity() != null) {
			json.addProperty("backgroundGlassOpacity", extra.backgroundGlassOpacity());
		}
		return json;
	}

	private static PlayerExtra extraFromJson(JsonObject json) {
		return new PlayerExtra(
				stringValue(json, "clanName", null),
				stringValue(json, "clanRole", null),
				stringValue(json, "country", null),
				stringValue(json, "role", null),
				stringValue(json, "avatarFrameUrl", null),
				stringValue(json, "backgroundUrl", null),
				stringValue(json, "backgroundPosterUrl", null),
				stringValue(json, "backgroundKind", null),
				nullableInt(json, "backgroundDim"),
				nullableBoolean(json, "backgroundGlass"),
				nullableFloat(json, "backgroundGlassBlur"),
				nullableInt(json, "backgroundGlassOpacity"));
	}

	private static void addString(JsonObject json, String key, String value) {
		if (value != null) {
			json.addProperty(key, value);
		}
	}

	private static String stringValue(JsonObject json, String key, String fallback) {
		JsonElement element = json.get(key);
		return element != null && element.isJsonPrimitive() ? element.getAsString() : fallback;
	}

	private static long longValue(JsonObject json, String key, long fallback) {
		JsonElement element = json.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return fallback;
		}
		try {
			return element.getAsLong();
		} catch (Exception ignored) {
			return fallback;
		}
	}

	private static boolean booleanValue(JsonObject json, String key, boolean fallback) {
		JsonElement element = json.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return fallback;
		}
		try {
			return element.getAsBoolean();
		} catch (Exception ignored) {
			return fallback;
		}
	}

	private static Integer nullableInt(JsonObject json, String key) {
		JsonElement element = json.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return null;
		}
		try {
			return element.getAsInt();
		} catch (Exception ignored) {
			return null;
		}
	}

	private static Float nullableFloat(JsonObject json, String key) {
		JsonElement element = json.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return null;
		}
		try {
			return element.getAsFloat();
		} catch (Exception ignored) {
			return null;
		}
	}

	private static Boolean nullableBoolean(JsonObject json, String key) {
		JsonElement element = json.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
			return null;
		}
		try {
			return element.getAsBoolean();
		} catch (Exception ignored) {
			return null;
		}
	}
}
