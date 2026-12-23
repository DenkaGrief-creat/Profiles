package pizza.cherry.prof;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Статистика игрока именно на рейтинге (PO) с cm2news.xyz по новому разделу
 * {@code ranked_v2} ({@code /api/player_profile/<ник>/ranked}): профиль игрока
 * (позиция, винрейт, победы/поражения, матчи, K/D, убийства, смерти, помощь),
 * список матчей для расчёта ADR и история ELO для графика.
 * Берутся только матчи не раньше 15.11.2026; матчи 0:0 (и пустые отменённые)
 * не учитываются и не показываются. Готовые данные кешируются в памяти и на
 * диске ({@code %LOCALAPPDATA%\Profiles\ranked_stats.json}).
 */
public final class Cm2RankedStats {
	/** Путь к разделу ranked_v2 относительно {@link Cm2Api#API_URL}. */
	static final String ENDPOINT = "/ranked";
	/** Матчи раньше этой даты в окно PO не попадают. */
	static final LocalDate MATCH_CUTOFF_DATE = LocalDate.of(2026, 11, 15);
	private static final int CACHE_VERSION = 2;
	/** Сколько хранить готовые суммы, пока игрок не нажал R. */
	private static final long FRESH_MS = 30L * 60L * 1000L;
	/** Устаревший кэш всё ещё показываем мгновенно, пока в фоне идёт обновление. */
	private static final long STALE_SHOW_MS = 24L * 60L * 60L * 1000L;
	private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
	private static final DateTimeFormatter DATE_TIME_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
	private static final Pattern SCORE_PATTERN = Pattern.compile("^\\s*(\\d{1,3})\\s*[:xX/\\-]\\s*(\\d{1,3})\\s*$");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Object DISK_LOCK = new Object();
	private static final Map<String, State> STATES = new ConcurrentHashMap<>();
	private static final Map<String, DiskEntry> DISK = new ConcurrentHashMap<>();
	private static boolean diskLoaded;

	private Cm2RankedStats() {
	}

	public static State get(String rawNickname) {
		String nickname = normalize(rawNickname);
		if (nickname == null) {
			return new State(Status.READY, null, 0L, 0, 0, 0);
		}
		State state = STATES.get(nickname);
		if (state != null) {
			return state;
		}
		loadDisk();
		DiskEntry entry = DISK.get(nickname);
		if (entry != null && (isFresh(entry.at(), System.currentTimeMillis())
				|| isShowableStale(entry.at(), System.currentTimeMillis()))) {
			State ready = new State(Status.READY, entry.stats(), entry.at(), 0, 0, 0);
			STATES.putIfAbsent(nickname, ready);
			State raced = STATES.get(nickname);
			return raced != null ? raced : ready;
		}
		return new State(Status.IDLE, null, 0L, 0, 0, 0);
	}

	public static void request(String rawNickname, boolean force) {
		String nickname = normalize(rawNickname);
		if (nickname == null) {
			return;
		}
		long now = System.currentTimeMillis();
		Stats previous;
		loadDisk();
		DiskEntry disk = DISK.get(nickname);
		synchronized (STATES) {
			State current = STATES.get(nickname);
			if (current != null) {
				if (current.status() == Status.LOADING) {
					return;
				}
				boolean fresh = current.updatedAt() > 0L && isFresh(current.updatedAt(), now);
				if (!force && fresh) {
					return;
				}
			}
			if (!force && disk != null && isFresh(disk.at(), now)
					&& (current == null || disk.at() >= current.updatedAt())) {
				STATES.put(nickname, new State(Status.READY, disk.stats(), disk.at(), 0, 0, 0));
				return;
			}
			previous = current != null ? current.stats() : (disk != null ? disk.stats() : null);
			long previousAt = current != null ? current.updatedAt()
					: (disk != null ? disk.at() : 0L);
			STATES.put(nickname, new State(Status.LOADING, previous, previousAt, 0, 0, 0));
		}

		Cm2Api.submit(() -> {
			try {
				Stats stats = fetch(nickname, force);
				long finishedAt = System.currentTimeMillis();
				STATES.put(nickname, new State(Status.READY, stats, finishedAt, 0, 0, 0));
				if (stats != null && stats.complete()) {
					storeDisk(nickname, stats, finishedAt);
				}
				if (stats == null) {
					CherryProfileClient.LOGGER.info(
							"Статистика PO {} с cm2news: игрок не зарегистрирован в рейтинге", nickname);
				} else {
					CherryProfileClient.LOGGER.info(
							"Статистика PO {} с cm2news: убийств {}, смертей {}, K/D {}, ADR {}, урон {}, раундов {}, матчей {}",
							nickname, stats.kills(), stats.deaths(),
							String.format(Locale.ROOT, "%.2f", stats.kd()),
							String.format(Locale.ROOT, "%.1f", stats.adr()),
							stats.damage(), stats.rounds(), stats.matches());
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				STATES.put(nickname, new State(Status.ERROR, previous, 0L, 0, 0, 0));
			} catch (Exception e) {
				CherryProfileClient.LOGGER.warn("Не удалось загрузить статистику PO для {}: {}",
						nickname, e.toString());
				STATES.put(nickname, new State(Status.ERROR, previous, 0L, 0, 0, 0));
			}
		});
	}

	static String rankedUrl(String nickname) {
		return Cm2Api.API_URL + URLEncoder.encode(nickname, StandardCharsets.UTF_8) + ENDPOINT;
	}

	private static Stats fetch(String nickname, boolean force) throws IOException, InterruptedException {
		JsonObject root = Cm2Api.getJsonCached(rankedUrl(nickname), force);
		if (root == null) {
			throw new IOException("cm2news не знает игрока " + nickname);
		}
		String status = optString(root, "status", "");
		if (!status.isEmpty() && !"ok".equals(status)) {
			throw new IOException("cm2news вернул ошибку: " + status);
		}
		return parsePayload(root);
	}

	/**
	 * Разбор ответа {@code /api/player_profile/<ник>/ranked}. Возвращает {@code null},
	 * если игрок не зарегистрирован в рейтинге или профиль пуст.
	 */
	static Stats parsePayload(JsonObject root) {
		if (root == null) {
			return null;
		}
		JsonObject data = object(root, "data");
		if (data == null) {
			return null;
		}
		JsonObject ranked = object(data, "ranked_v2");
		if (ranked == null || !optBool(ranked, "available", true)) {
			return null;
		}
		JsonObject profile = object(ranked, "profile");
		if (profile == null) {
			return null;
		}

		long kills = Math.max(0L, optLong(profile, "kills", 0L));
		long deaths = Math.max(0L, optLong(profile, "death", 0L));
		long assists = Math.max(0L, optLong(profile, "assists", 0L));
		long wins = Math.max(0L, optLong(profile, "win", 0L));
		long losses = Math.max(0L, optLong(profile, "lose", 0L));
		long position = optLong(profile, "position", -1L);
		if (position <= 0L) {
			position = -1L;
		}
		Double winrateValue = optDouble(profile, "winrate");
		double winrate = winrateValue != null ? winrateValue : -1.0;
		Double kdValue = optDouble(profile, "kd");
		double kd = kdValue != null ? kdValue : (deaths > 0L ? kills / (double) deaths : kills);

		long damage = 0L;
		long rounds = 0L;
		int validMatches = 0;
		List<MatchBrief> briefs = new ArrayList<>();
		JsonArray matches = array(ranked, "matches");
		if (matches != null) {
			for (JsonElement element : matches) {
				if (element == null || !element.isJsonObject()) {
					continue;
				}
				JsonObject entry = element.getAsJsonObject();
				long createdAt = optLong(entry, "created_at", 0L);
				if (!afterCutoff(createdAt)) {
					continue;
				}
				int[] score = parseScore(optString(entry, "score", null));
				if (score != null && score[0] + score[1] <= 0) {
					// Матч 0:0 не учитываем и не показываем.
					continue;
				}
				int entryKills = clampInt(optLong(entry, "kills", 0L));
				int entryDeaths = clampInt(optLong(entry, "deaths", 0L));
				int entryAssists = clampInt(optLong(entry, "assists", 0L));
				if (score == null && entryKills == 0 && entryDeaths == 0 && entryAssists == 0) {
					// Отменённый/пустой матч без счёта и без статистики.
					continue;
				}
				int entryRounds = score != null ? score[0] + score[1] : 0;
				long entryDamage = entryRounds > 0
						? Math.max(0L, optLong(entry, "damage", 0L)) : 0L;
				String arenaId = optString(entry, "arena_id", optString(entry, "match_id", null));
				String map = optString(entry, "map", optString(entry, "map_raw", null));
				briefs.add(new MatchBrief(arenaId, map, formatDate(createdAt),
						entryKills, entryDeaths, entryAssists,
						entryDamage, entryRounds, 0L));
				validMatches++;
				damage += entryDamage;
				rounds += entryRounds;
			}
		}

		long playMatches = optLong(profile, "play_match", -1L);
		long totalMatches = playMatches >= 0L ? Math.max(playMatches, validMatches) : validMatches;
		List<EloPoint> history = parseHistory(ranked);
		SiteProfile site = new SiteProfile(position, winrate, wins, losses, totalMatches,
				kd, kills, deaths, assists);
		return new Stats(kills, deaths, damage, rounds, 0L, totalMatches, true, briefs, site, history);
	}

	private static List<EloPoint> parseHistory(JsonObject ranked) {
		List<EloPoint> history = new ArrayList<>();
		JsonArray array = array(ranked, "elo_history");
		if (array == null) {
			return history;
		}
		for (JsonElement element : array) {
			if (element == null || !element.isJsonObject()) {
				continue;
			}
			JsonObject entry = element.getAsJsonObject();
			Long elo = optLong(entry, "elo");
			if (elo == null) {
				continue;
			}
			long createdAt = optLong(entry, "created_at", 0L);
			if (!afterCutoff(createdAt)) {
				continue;
			}
			history.add(new EloPoint(elo, createdAt, optString(entry, "match_id", null)));
		}
		history.sort((a, b) -> Long.compare(a.createdAt(), b.createdAt()));
		return history;
	}

	/** Секунды эпохи, начиная с которых матчи попадают в окно PO. */
	static long cutoffEpochSeconds() {
		return MATCH_CUTOFF_DATE.atStartOfDay(ZoneId.systemDefault()).toEpochSecond();
	}

	/** Дата матча не раньше 15.11.2026; неизвестная дата (0) не отсекается. */
	static boolean afterCutoff(long createdAtSeconds) {
		return createdAtSeconds <= 0L || createdAtSeconds >= cutoffEpochSeconds();
	}

	static String formatDate(long epochSeconds) {
		if (epochSeconds <= 0L) {
			return "";
		}
		try {
			return DATE_FORMAT.format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()));
		} catch (Exception e) {
			return "";
		}
	}

	static String formatDateTime(long epochSeconds) {
		if (epochSeconds <= 0L) {
			return "";
		}
		try {
			return DATE_TIME_FORMAT.format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()));
		} catch (Exception e) {
			return "";
		}
	}

	/** Счёт вида {@code "6:13"} в пару чисел; {@code null}, если счёта нет. */
	static int[] parseScore(String score) {
		if (score == null || score.isBlank()) {
			return null;
		}
		Matcher matcher = SCORE_PATTERN.matcher(score);
		if (!matcher.matches()) {
			return null;
		}
		try {
			return new int[]{Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))};
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static boolean isFresh(long at, long now) {
		return at > 0L && now - at >= 0L && now - at < FRESH_MS;
	}

	private static boolean isShowableStale(long at, long now) {
		return at > 0L && now - at >= 0L && now - at < STALE_SHOW_MS;
	}

	private static Path diskPath() {
		return ProfileStore.resolve("ranked_stats.json");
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
			Path path = diskPath();
			if (!Files.isRegularFile(path)) {
				return;
			}
			try {
				JsonElement rootElement = JsonParser.parseString(Files.readString(path));
				if (rootElement == null || !rootElement.isJsonObject()) {
					return;
				}
				JsonObject players = rootElement.getAsJsonObject().getAsJsonObject("players");
				if (players == null) {
					return;
				}
				long now = System.currentTimeMillis();
				int loaded = 0;
				for (Map.Entry<String, JsonElement> item : players.entrySet()) {
					if (item.getValue() == null || !item.getValue().isJsonObject()) {
						continue;
					}
					JsonObject node = item.getValue().getAsJsonObject();
					long at = optLong(node, "at", 0L);
					if (!isShowableStale(at, now)) {
						continue;
					}
					if (optLong(node, "v", 0L) != CACHE_VERSION) {
						// Старый кеш (до ranked_v2) не содержит новых полей — перезагрузим с сайта.
						continue;
					}
					JsonObject siteNode = object(node, "site");
					if (siteNode == null) {
						continue;
					}
					List<MatchBrief> briefs = new ArrayList<>();
					JsonArray briefsArray = array(node, "briefs");
					if (briefsArray != null) {
						for (JsonElement briefElement : briefsArray) {
							if (briefElement == null || !briefElement.isJsonObject()) {
								continue;
							}
							JsonObject briefNode = briefElement.getAsJsonObject();
							briefs.add(new MatchBrief(
									optString(briefNode, "arenaId", null),
									optString(briefNode, "map", null),
									optString(briefNode, "date", ""),
									clampInt(optLong(briefNode, "kills", 0L)),
									clampInt(optLong(briefNode, "deaths", 0L)),
									clampInt(optLong(briefNode, "assists", 0L)),
									Math.max(0L, optLong(briefNode, "damage", 0L)),
									Math.max(0L, optLong(briefNode, "rounds", 0L)),
									Math.max(0L, optLong(briefNode, "durationSeconds", 0L))));
						}
					}
					List<EloPoint> history = new ArrayList<>();
					JsonArray historyArray = array(node, "history");
					if (historyArray != null) {
						for (JsonElement pointElement : historyArray) {
							if (pointElement == null || !pointElement.isJsonObject()) {
								continue;
							}
							JsonObject pointNode = pointElement.getAsJsonObject();
							Long elo = optLong(pointNode, "elo");
							if (elo == null) {
								continue;
							}
							history.add(new EloPoint(elo,
									optLong(pointNode, "createdAt", 0L),
									optString(pointNode, "matchId", null)));
						}
					}
					Double storedWinrate = optDouble(siteNode, "winrate");
					Double storedKd = optDouble(siteNode, "kd");
					SiteProfile site = new SiteProfile(
							optLong(siteNode, "position", -1L),
							storedWinrate != null ? storedWinrate : -1.0,
							Math.max(0L, optLong(siteNode, "wins", 0L)),
							Math.max(0L, optLong(siteNode, "losses", 0L)),
							Math.max(0L, optLong(siteNode, "matches", 0L)),
							storedKd != null ? storedKd : 0.0,
							Math.max(0L, optLong(siteNode, "kills", 0L)),
							Math.max(0L, optLong(siteNode, "deaths", 0L)),
							Math.max(0L, optLong(siteNode, "assists", 0L)));
					Stats stats = new Stats(
							Math.max(0L, optLong(node, "kills", 0L)),
							Math.max(0L, optLong(node, "deaths", 0L)),
							Math.max(0L, optLong(node, "damage", 0L)),
							Math.max(0L, optLong(node, "rounds", 0L)),
							Math.max(0L, optLong(node, "playtimeSeconds", 0L)),
							Math.max(0L, optLong(node, "matches", 0L)),
							true, briefs, site, history);
					DISK.put(item.getKey().toLowerCase(Locale.ROOT), new DiskEntry(stats, at));
					loaded++;
				}
				if (loaded > 0) {
					CherryProfileClient.LOGGER.info(
							"Статистика PO взята из кеша {}: игроков {}", path, loaded);
				}
			} catch (Exception exception) {
				CherryProfileClient.LOGGER.warn("Файл статистики PO не прочитан {}", path, exception);
			}
		}
	}

	private static void storeDisk(String nickname, Stats stats, long at) {
		synchronized (DISK_LOCK) {
			DISK.put(nickname, new DiskEntry(stats, at));
			JsonObject players = new JsonObject();
			long now = System.currentTimeMillis();
			for (Map.Entry<String, DiskEntry> item : DISK.entrySet()) {
				DiskEntry entry = item.getValue();
				if (entry == null || !isFresh(entry.at(), now) || entry.stats() == null) {
					continue;
				}
				Stats stored = entry.stats();
				JsonObject node = new JsonObject();
				node.addProperty("v", CACHE_VERSION);
				node.addProperty("kills", stored.kills());
				node.addProperty("deaths", stored.deaths());
				node.addProperty("damage", stored.damage());
				node.addProperty("rounds", stored.rounds());
				node.addProperty("playtimeSeconds", stored.playtimeSeconds());
				node.addProperty("matches", stored.matches());
				SiteProfile site = stored.site();
				if (site != null) {
					JsonObject siteNode = new JsonObject();
					siteNode.addProperty("position", site.position());
					siteNode.addProperty("winrate", site.winrate());
					siteNode.addProperty("wins", site.wins());
					siteNode.addProperty("losses", site.losses());
					siteNode.addProperty("matches", site.matches());
					siteNode.addProperty("kd", site.kd());
					siteNode.addProperty("kills", site.kills());
					siteNode.addProperty("deaths", site.deaths());
					siteNode.addProperty("assists", site.assists());
					node.add("site", siteNode);
				}
				JsonArray history = new JsonArray();
				for (EloPoint point : stored.history()) {
					JsonObject pointNode = new JsonObject();
					pointNode.addProperty("elo", point.elo());
					pointNode.addProperty("createdAt", point.createdAt());
					if (point.matchId() != null) {
						pointNode.addProperty("matchId", point.matchId());
					}
					history.add(pointNode);
				}
				node.add("history", history);
				JsonArray briefs = new JsonArray();
				for (MatchBrief brief : stored.briefs()) {
					JsonObject briefNode = new JsonObject();
					if (brief.arenaId() != null) {
						briefNode.addProperty("arenaId", brief.arenaId());
					}
					if (brief.map() != null) {
						briefNode.addProperty("map", brief.map());
					}
					if (brief.date() != null) {
						briefNode.addProperty("date", brief.date());
					}
					briefNode.addProperty("kills", brief.kills());
					briefNode.addProperty("deaths", brief.deaths());
					briefNode.addProperty("assists", brief.assists());
					briefNode.addProperty("damage", brief.damage());
					briefNode.addProperty("rounds", brief.rounds());
					briefNode.addProperty("durationSeconds", brief.durationSeconds());
					briefs.add(briefNode);
				}
				node.add("briefs", briefs);
				node.addProperty("at", entry.at());
				players.add(item.getKey(), node);
			}
			JsonObject root = new JsonObject();
			root.addProperty("version", CACHE_VERSION);
			root.add("players", players);
			Path path = diskPath();
			try {
				Files.createDirectories(path.getParent());
				Files.writeString(path, GSON.toJson(root));
			} catch (Exception exception) {
				CherryProfileClient.LOGGER.warn("Файл статистики PO не сохранён {}", path, exception);
			}
		}
	}

	private static int clampInt(long value) {
		return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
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
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return fallback;
		}
		try {
			String value = object.get(key).getAsString();
			return value.isBlank() ? fallback : value;
		} catch (Exception e) {
			return fallback;
		}
	}

	private static boolean optBool(JsonObject object, String key, boolean fallback) {
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return fallback;
		}
		try {
			return object.get(key).getAsBoolean();
		} catch (Exception e) {
			return fallback;
		}
	}

	private static long optLong(JsonObject object, String key, long fallback) {
		Long value = optLong(object, key);
		return value != null ? value : fallback;
	}

	private static Long optLong(JsonObject object, String key) {
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return null;
		}
		JsonElement element = object.get(key);
		if (!element.isJsonPrimitive()) {
			return null;
		}
		try {
			return element.getAsLong();
		} catch (Exception e) {
			try {
				double value = Double.parseDouble(element.getAsString().trim().replace(',', '.'));
				return Double.isNaN(value) || Double.isInfinite(value) ? null : Math.round(value);
			} catch (Exception ignored) {
				return null;
			}
		}
	}

	private static Double optDouble(JsonObject object, String key) {
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return null;
		}
		JsonElement element = object.get(key);
		if (!element.isJsonPrimitive()) {
			return null;
		}
		try {
			double value = element.getAsDouble();
			return Double.isNaN(value) || Double.isInfinite(value) ? null : value;
		} catch (Exception e) {
			try {
				double value = Double.parseDouble(element.getAsString().trim().replace(',', '.'));
				return Double.isNaN(value) || Double.isInfinite(value) ? null : value;
			} catch (Exception ignored) {
				return null;
			}
		}
	}

	public enum Status {
		IDLE,
		LOADING,
		READY,
		ERROR
	}

	private record DiskEntry(Stats stats, long at) {
	}

	/** Статистика профиля ranked_v2 с сайта (поля из {@code ranked_v2.profile}). */
	public record SiteProfile(long position, double winrate, long wins, long losses,
			long matches, double kd, long kills, long deaths, long assists) {
	}

	/** Точка истории ELO для графика. */
	public record EloPoint(long elo, long createdAt, String matchId) {
	}

	public record MatchBrief(String arenaId, String map, String date, int kills, int deaths,
			int assists, long damage, long rounds, long durationSeconds) {
		public MatchBrief(String map, String date, int kills, int deaths, int assists,
				long damage, long rounds) {
			this(null, map, date, kills, deaths, assists, damage, rounds, 0L);
		}
	}

	public record Stats(long kills, long deaths, long damage, long rounds,
			long playtimeSeconds, long matches, boolean complete, List<MatchBrief> briefs,
			SiteProfile site, List<EloPoint> history) {
		/** Старый формат без профиля сайта (локальные/тестовые данные). */
		public Stats(long kills, long deaths, long damage, long rounds,
				long playtimeSeconds, long matches, boolean complete, List<MatchBrief> briefs) {
			this(kills, deaths, damage, rounds, playtimeSeconds, matches, complete, briefs,
					null, List.of());
		}

		public Stats(long kills, long deaths, long damage, long rounds,
				long playtimeSeconds, long matches, boolean complete) {
			this(kills, deaths, damage, rounds, playtimeSeconds, matches, complete, List.of());
		}

		public Stats {
			briefs = briefs == null ? List.of() : List.copyOf(briefs);
			history = history == null ? List.of() : List.copyOf(history);
		}

		/** K/D как на сайте: при нуле смертей равен числу убийств. */
		public double kd() {
			return this.deaths > 0L ? this.kills / (double) this.deaths : this.kills;
		}

		/** ADR — средний урон за раунд. */
		public double adr() {
			return this.rounds > 0L ? this.damage / (double) this.rounds : 0.0;
		}
	}

	public record State(Status status, Stats stats, long updatedAt,
			int pages, int detailsDone, int detailsTotal) {
	}
}
