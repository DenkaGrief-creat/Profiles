package pizza.cherry.prof;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Последние матчи рейтинга (ranked_v2) с cm2news.xyz из того же ответа
 * {@code /api/player_profile/<ник>/ranked}, что и статистика PO. Берутся только
 * матчи не раньше 15.11.2026; матчи 0:0 и пустые отменённые пропускаются.
 * Результаты кешируются в памяти на минуту.
 */
public final class RankedMatches {
	private static final int LIMIT = 5;
	private static final long FRESH_MS = 60000L;
	private static final Map<String, State> STATES = new ConcurrentHashMap<>();

	private RankedMatches() {
	}

	public static State get(String rawNickname) {
		String nickname = normalize(rawNickname);
		if (nickname == null) {
			return new State(Status.READY, List.of(), 0L);
		}
		State state = STATES.get(nickname);
		return state != null ? state : new State(Status.IDLE, List.of(), 0L);
	}

	public static void request(String rawNickname, boolean force) {
		String nickname = normalize(rawNickname);
		if (nickname == null) {
			return;
		}
		long now = System.currentTimeMillis();
		List<Match> previous;
		synchronized (STATES) {
			State current = STATES.get(nickname);
			if (current != null) {
				if (current.status() == Status.LOADING) {
					return;
				}
				if (!force && current.updatedAt() > 0L && now - current.updatedAt() < FRESH_MS) {
					return;
				}
			}
			previous = current != null ? current.matches() : List.of();
			STATES.put(nickname, new State(Status.LOADING, previous,
					current != null ? current.updatedAt() : 0L));
		}

		List<Match> fallback = previous;
		Cm2Api.submit(() -> {
			try {
				List<Match> matches = fetch(nickname, force);
				STATES.put(nickname, new State(Status.READY, List.copyOf(matches), System.currentTimeMillis()));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				STATES.put(nickname, new State(Status.ERROR, fallback, 0L));
			} catch (Exception e) {
				CherryProfileClient.LOGGER.warn("Не удалось загрузить матчи ranked для {}: {}", nickname, e.toString());
				STATES.put(nickname, new State(Status.ERROR, fallback, 0L));
			}
		});
	}

	private static List<Match> fetch(String nickname, boolean force) throws IOException, InterruptedException {
		JsonObject root = Cm2Api.getJsonCached(Cm2RankedStats.rankedUrl(nickname), force);
		if (root == null) {
			return List.of();
		}
		String status = optString(root, "status", "");
		if (!status.isEmpty() && !"ok".equals(status)) {
			throw new IOException("cm2news returned an error: " + status);
		}
		return parsePayload(root);
	}

	/** Разбор {@code ranked_v2.matches}: только матчи с 15.11.2026, без 0:0, новые сверху. */
	static List<Match> parsePayload(JsonObject root) {
		if (root == null) {
			return List.of();
		}
		JsonObject data = object(root, "data");
		JsonObject ranked = object(data, "ranked_v2");
		if (ranked == null || !optBool(ranked, "available", true) || object(ranked, "profile") == null) {
			return List.of();
		}
		JsonArray array = array(ranked, "matches");
		if (array == null) {
			return List.of();
		}
		List<DatedMatch> dated = new ArrayList<>();
		for (JsonElement element : array) {
			if (element == null || !element.isJsonObject()) {
				continue;
			}
			JsonObject entry = element.getAsJsonObject();
			long createdAt = optLong(entry, "created_at", 0L);
			if (!Cm2RankedStats.afterCutoff(createdAt)) {
				continue;
			}
			int[] score = Cm2RankedStats.parseScore(optString(entry, "score", null));
			if (score != null && score[0] + score[1] <= 0) {
				// Матч 0:0 не учитываем и не показываем в списке.
				continue;
			}
			int kills = optInt(entry, "kills", 0);
			int deaths = optInt(entry, "deaths", 0);
			int assists = optInt(entry, "assists", 0);
			if (score == null && kills == 0 && deaths == 0 && assists == 0) {
				continue;
			}
			String map = optString(entry, "map", optString(entry, "map_raw", "—"));
			String date = Cm2RankedStats.formatDateTime(createdAt);
			String arenaId = optString(entry, "arena_id", optString(entry, "match_id", null));
			boolean hasResult = score != null;
			Integer team1 = hasResult ? score[0] : null;
			Integer team2 = hasResult ? score[1] : null;
			Boolean won = optBoolean(entry, "won");
			dated.add(new DatedMatch(createdAt, new Match(arenaId, map, date, kills, deaths, assists,
					false, true, hasResult, team1, team2, won)));
		}
		dated.sort(Comparator.comparingLong(DatedMatch::createdAt).reversed());
		List<Match> matches = new ArrayList<>(Math.min(LIMIT, dated.size()));
		for (DatedMatch item : dated) {
			matches.add(item.match());
			if (matches.size() >= LIMIT) {
				break;
			}
		}
		return matches;
	}

	private static String normalize(String rawNickname) {
		if (rawNickname == null) {
			return null;
		}
		String nickname = rawNickname.trim().toLowerCase(Locale.ROOT);
		return nickname.isEmpty() ? null : nickname;
	}

	private static JsonObject object(JsonObject object, String key) {
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return null;
		}
		JsonElement element = object.get(key);
		return element.isJsonObject() ? element.getAsJsonObject() : null;
	}

	private static JsonArray array(JsonObject object, String key) {
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return null;
		}
		JsonElement element = object.get(key);
		return element.isJsonArray() ? element.getAsJsonArray() : null;
	}

	private static String optString(JsonObject object, String key, String fallback) {
		if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
			try {
				String value = object.get(key).getAsString();
				return value.isBlank() ? fallback : value;
			} catch (Exception e) {
				return fallback;
			}
		}
		return fallback;
	}

	private static boolean optBool(JsonObject object, String key, boolean fallback) {
		if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
			try {
				return object.get(key).getAsBoolean();
			} catch (Exception e) {
				return fallback;
			}
		}
		return fallback;
	}

	private static Boolean optBoolean(JsonObject object, String key) {
		if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
			try {
				return object.get(key).getAsBoolean();
			} catch (Exception e) {
				return null;
			}
		}
		return null;
	}

	private static int optInt(JsonObject object, String key, int fallback) {
		return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, optLong(object, key, fallback)));
	}

	private static long optLong(JsonObject object, String key, long fallback) {
		if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
			try {
				return object.get(key).getAsLong();
			} catch (Exception e) {
				return fallback;
			}
		}
		return fallback;
	}

	private record DatedMatch(long createdAt, Match match) {
	}

	public enum Status {
		IDLE,
		LOADING,
		READY,
		ERROR
	}

	public record Match(
			String arenaId,
			String map,
			String date,
			int kills,
			int deaths,
			int assists,
			boolean detailsAvailable,
			boolean finished,
			boolean hasResult,
			Integer scoreTeam1,
			Integer scoreTeam2,
			Boolean won) {
	}

	public record State(Status status, List<Match> matches, long updatedAt) {
	}
}
