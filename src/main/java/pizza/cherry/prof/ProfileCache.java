package pizza.cherry.prof;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Память профилей: повторное открытие окна не тратит запросы к сайту.
 * Данные живут 5 минут, фото — до перезапуска игры.
 */
public final class ProfileCache {
	private static final long TTL_MS = 5L * 60L * 1000L;

	private record Entry<T>(T value, long at) {
		boolean fresh() {
			return System.currentTimeMillis() - at < TTL_MS;
		}
	}

	private static final Map<String, Entry<ProfileData>> PROFILES = new ConcurrentHashMap<>();
	private static final Map<String, Entry<Optional<PlayerExtra>>> EXTRAS = new ConcurrentHashMap<>();
	private static final Map<String, byte[]> AVATARS = new ConcurrentHashMap<>();

	private ProfileCache() {
	}

	/** Профиль из памяти или null, если его нет или он устарел. */
	public static ProfileData profile(String nickname) {
		Entry<ProfileData> entry = PROFILES.get(key(nickname));
		return entry != null && entry.fresh() ? entry.value() : null;
	}

	public static void putProfile(String nickname, ProfileData data) {
		PROFILES.put(key(nickname), new Entry<>(data, System.currentTimeMillis()));
	}

	/** Когда профиль был загружен, в миллисекундах; 0 — профиля в памяти нет. */
	public static long profileTime(String nickname) {
		Entry<ProfileData> entry = PROFILES.get(key(nickname));
		return entry == null ? 0L : entry.at();
	}

	/** Клан и страна из памяти: пустой Optional значит «на cm2news профиля нет». */
	public static Optional<PlayerExtra> extra(String nickname) {
		Entry<Optional<PlayerExtra>> entry = EXTRAS.get(key(nickname));
		return entry != null && entry.fresh() ? entry.value() : null;
	}

	public static void putExtra(String nickname, PlayerExtra extra) {
		EXTRAS.put(key(nickname), new Entry<>(Optional.ofNullable(extra), System.currentTimeMillis()));
	}

	/** Готовое фото по ссылке — без повторного скачивания. */
	public static byte[] avatar(String url) {
		return url == null ? null : AVATARS.get(url);
	}

	public static void putAvatar(String url, byte[] bytes) {
		if (url != null && bytes != null) {
			AVATARS.put(url, bytes);
		}
	}

	private static String key(String nickname) {
		return nickname == null ? "" : nickname.trim().toLowerCase(java.util.Locale.ROOT);
	}
}
