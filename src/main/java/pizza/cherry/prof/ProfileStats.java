package pizza.cherry.prof;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/**
 * Рейтинг игрока с игрового сервера.
 *
 * <p>Мод не может получить серверный рейтинг через сайт cherry.pizza, поэтому при открытии
 * профиля он один раз отправляет обычную команду {@code /stats <ник>} и разбирает ответ
 * сервера из чата. Значение запоминается в памяти и показывается в карточке профиля;
 * если сервер не ответил, остаётся рейтинг с сайта.</p>
 *
 * <p>Класс работает только на клиенте и ничего не отправляет на сервер, кроме самой команды
 * {@code /stats}, которую игрок и так может ввести вручную.</p>
 */
public final class ProfileStats {
	/** Как долго не повторять запрос для того же ника. */
	private static final long CACHE_MS = 60_000L;
	/** Общий таймаут ожидания ответа сервера. */
	private static final long RESPONSE_TIMEOUT_MS = 3_500L;
	/** Если сервер замолчал после хотя бы одной строки — считаем ответ законченным. */
	private static final long QUIET_MS = 700L;
	private static final int MAX_LINES = 24;

	private static final Pattern FORMATTING = Pattern.compile("\u00a7.");
	private static final Pattern RATING = Pattern.compile(
			"(?iuU)\\b(?:mmr|ммр|rating|рейтинг|elo|points|очки)\\b[^0-9+\\-]{0,24}([+\\-]?\\d[\\d\\s,._]*)");
	private static final Pattern RANK = Pattern.compile(
			"(?iuU)\\b(?:rank|ранг|титул|звание|лига|место)\\b[^\\p{L}\\p{N}]{0,6}([\\p{L}\\p{N} _+\\-]{1,40})");

	private static final Map<String, Saved> SAVED = new ConcurrentHashMap<>();

	/** Последний ник, для которого сервер не знает команду /stats (чтобы не спамить в лог). */
	private static String noCommandNickname;

	/** Сколько времени закрывать серверное окно, которое /stats открывает вместо профиля. */
	private static long screenGuardUntil;
	private static Screen lastOurScreen;

	private static String pendingNickname;
	private static long pendingStarted;
	private static long pendingDeadline;
	private static long pendingLastLine;
	private static final List<String> pendingLines = new ArrayList<>();

	private ProfileStats() {
	}

	/** Результат разбора ответа {@code /stats} для одного ника. */
	public static final class Saved {
		public Long rating;
		public String rank;
		public long updatedAt;
		public String error;
		public List<String> raw = new ArrayList<>();

		public boolean hasRating() {
			return this.rating != null;
		}

		public boolean hasRank() {
			return this.rank != null && !this.rank.isBlank();
		}
	}

	/** Приводит ник к виду, пригодному для команды и поиска в кэше. */
	public static String normalize(String nickname) {
		if (nickname == null) {
			return null;
		}
		String value = nickname.trim();
		while (value.startsWith("/")) {
			value = value.substring(1).trim();
		}
		if (value.isEmpty() || value.length() > 32) {
			return null;
		}
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (!Character.isLetterOrDigit(c) && c != '_' && c != '-' && c != '.') {
				return null;
			}
		}
		return value;
	}

	/** Запрашивает рейтинг, если он ещё не запрашивался недавно. */
	public static void request(String nickname) {
		request(nickname, false);
	}

	/** Запрашивает рейтинг. {@code force} игнорирует недавний кэш (кнопка «Повторить»). */
	public static void request(String nickname, boolean force) {
		String nick = normalize(nickname);
		if (nick == null) {
			return;
		}

		// В настройках можно оставить только рейтинг с сайта — тогда команду не шлём.
		if (!ProfileConfig.get().serverRating()) {
			return;
		}

		MinecraftClient client = MinecraftClient.getInstance();
		var handler = client.getNetworkHandler();
		if (handler == null || client.player == null) {
			return;
		}

		// Не отправляем /stats, если сервер такую команду не зарегистрировал:
		// иначе в чат придёт «Unknown command», а рейтинга всё равно не будет.
		var dispatcher = handler.getCommandDispatcher();
		if (dispatcher == null || dispatcher.getRoot().getChild("stats") == null) {
			if (!nick.equalsIgnoreCase(noCommandNickname)) {
				noCommandNickname = nick;
				CherryProfileClient.LOGGER.info(
						"Профиль {}: на сервере нет команды /stats, рейтинг будет с сайта", nick);
			}
			return;
		}
		noCommandNickname = null;

		String key = nick.toLowerCase(Locale.ROOT);
		long now = System.currentTimeMillis();
		Saved cached = SAVED.get(key);
		if (!force && cached != null && now - cached.updatedAt < CACHE_MS
				&& (cached.hasRating() || cached.hasRank())) {
			return;
		}

		if (pendingNickname != null && !pendingNickname.equals(key)) {
			finish(false);
		}
		if (pendingNickname != null && !force) {
			return;
		}

		pendingNickname = key;
		pendingStarted = now;
		pendingDeadline = now + RESPONSE_TIMEOUT_MS;
		pendingLastLine = 0L;
		synchronized (pendingLines) {
			pendingLines.clear();
		}

		CherryProfileClient.LOGGER.info("Профиль {}: запрашиваю рейтинг командой /stats {}", nick, nick);
		// Наше окно уже открыто — запоминаем его, чтобы вернуть после серверного.
		Screen current = client.currentScreen;
		if (current instanceof ProfileScreen || current instanceof ProfileSettingsScreen
				|| current instanceof CompareScreen) {
			lastOurScreen = current;
		}
		screenGuardUntil = now + RESPONSE_TIMEOUT_MS;
		handler.sendChatCommand("stats " + nick);
	}

	/** Вызывается из события чата; собирает строки текущего ответа. */
	public static void onMessage(Text message) {
		if (pendingNickname == null || message == null) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now > pendingDeadline + 1_000L) {
			finish(false);
			return;
		}

		String line = FORMATTING.matcher(message.getString()).replaceAll("")
				.replace('\u00a0', ' ')
				.trim();
		if (line.isEmpty() || line.length() > 512) {
			return;
		}

		synchronized (pendingLines) {
			if (pendingLines.size() < MAX_LINES) {
				pendingLines.add(line);
			}
		}
		pendingLastLine = now;
	}

	/** Вызывается каждый клиентский тик: закрывает запрос, когда сервер закончил отвечать. */
	public static void tick() {
		MinecraftClient client = MinecraftClient.getInstance();
		guardProfileScreen(client);

		if (pendingNickname == null) {
			return;
		}
		long now = System.currentTimeMillis();
		boolean disconnected = client.getNetworkHandler() == null || client.player == null;
		boolean timedOut = now >= pendingDeadline;
		boolean quiet = pendingLastLine > 0L && now - pendingLastLine >= QUIET_MS
				&& now - pendingStarted >= 1_500L;
		if (disconnected || timedOut || quiet) {
			finish(disconnected);
		}
	}

	/**
	 * Сервер отвечает на /stats своим окном (сундук, книга и т. п.), и оно перекрывает
	 * профиль. Пока ждём ответ, любое чужое окно закрываем и сразу возвращаем наше.
	 * Окно сервера успевает открыться только внутри тика, до отрисовки, поэтому игрок
	 * его не видит.
	 */
	private static void guardProfileScreen(MinecraftClient client) {
		if (System.currentTimeMillis() > screenGuardUntil) {
			return;
		}
		// Смерть или выход с сервера важнее профиля: такие окна не перекрываем.
		if (client.getNetworkHandler() == null || client.player == null || !client.player.isAlive()) {
			lastOurScreen = null;
			return;
		}

		Screen current = client.currentScreen;
		if (current == null) {
			// Профиль закрыли сами — возвращать некуда.
			lastOurScreen = null;
			return;
		}
		if (isSystemScreen(current)) {
			// Экран смерти, выхода или загрузки не перекрываем.
			lastOurScreen = null;
			return;
		}
		if (current instanceof ProfileScreen || current instanceof ProfileSettingsScreen
				|| current instanceof CompareScreen) {
			lastOurScreen = current;
			return;
		}
		if (lastOurScreen != null) {
			CherryProfileClient.LOGGER.info("Профиль: серверное окно /stats закрыто, возвращаю профиль");
			client.setScreen(lastOurScreen);
		}
	}

	/** Системные окна, которые нельзя закрывать вместо серверного /stats. */
	private static boolean isSystemScreen(Screen screen) {
		String name = screen.getClass().getSimpleName();
		return name.equals("DeathScreen") || name.equals("DisconnectedScreen")
				|| name.equals("TitleScreen") || name.equals("ProgressScreen")
				|| name.equals("DownloadingTerrainScreen");
	}

	/** Наше окно закрыли сами — больше не возвращаем его вместо серверных окон. */
	public static void releaseScreen(Screen screen) {
		if (lastOurScreen == screen) {
			lastOurScreen = null;
		}
	}

	/** Запоминает наше окно, чтобы вернуть его после серверного окна /stats. */
	public static void rememberScreen(Screen screen) {
		if (screen instanceof ProfileScreen || screen instanceof ProfileSettingsScreen
				|| screen instanceof CompareScreen) {
			lastOurScreen = screen;
		}
	}

	/** Рейтинг для отображения: серверный, а если его нет — значение с сайта. */
	public static String displayRating(String nickname, long siteMmr) {
		if (!ProfileConfig.get().serverRating()) {
			return formatNumber(siteMmr);
		}
		Saved saved = get(nickname);
		if (saved != null && saved.hasRating()) {
			return formatNumber(saved.rating);
		}
		if (saved != null && saved.hasRank()) {
			return saved.rank;
		}
		return formatNumber(siteMmr);
	}

	/** Подсказка для блока рейтинга: показывает источник и, если есть, ранг. */
	public static String tooltip(String nickname) {
		if (!ProfileConfig.get().serverRating()) {
			return Lang.get("cherryprof.tip.mmr");
		}
		Saved saved = get(nickname);
		if (saved != null && (saved.hasRating() || saved.hasRank())) {
			if (saved.hasRank()) {
				return Lang.get("cherryprof.tip.rating.rank", saved.rank);
			}
			return Lang.get("cherryprof.tip.rating.server");
		}
		return Lang.get("cherryprof.tip.rating");
	}

	public static Saved get(String nickname) {
		String nick = normalize(nickname);
		return nick == null ? null : SAVED.get(nick.toLowerCase(Locale.ROOT));
	}

	public static boolean isPending(String nickname) {
		String nick = normalize(nickname);
		return nick != null && pendingNickname != null && pendingNickname.equals(nick.toLowerCase(Locale.ROOT));
	}

	/** Формат больших чисел: 12 345. */
	public static String formatNumber(long value) {
		return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
	}

	private static void finish(boolean disconnected) {
		String key = pendingNickname;
		if (key == null) {
			return;
		}

		List<String> lines;
		synchronized (pendingLines) {
			lines = new ArrayList<>(pendingLines);
			pendingLines.clear();
		}
		pendingNickname = null;
		pendingLastLine = 0L;

		Saved saved = SAVED.computeIfAbsent(key, ignored -> new Saved());
		saved.raw = lines;
		if (lines.isEmpty()) {
			saved.error = disconnected ? "notConnected" : "noResponse";
			CherryProfileClient.LOGGER.warn("Профиль {}: сервер не ответил на /stats ({})", key, saved.error);
			return;
		}

		Parsed parsed = parse(lines);
		if (parsed.rating != null) {
			saved.rating = parsed.rating;
		}
		if (parsed.rank != null) {
			saved.rank = parsed.rank;
		}
		if (parsed.rating == null && parsed.rank == null) {
			saved.error = "unparsed";
			CherryProfileClient.LOGGER.warn("Профиль {}: не удалось найти рейтинг в ответе /stats: {}", key, lines);
		} else {
			saved.error = null;
			saved.updatedAt = System.currentTimeMillis();
			CherryProfileClient.LOGGER.info("Профиль {}: /stats — рейтинг {}, ранг '{}'",
					key, saved.rating, saved.rank);
		}
	}

	private record Parsed(Long rating, String rank) {
	}

	private static Parsed parse(List<String> lines) {
		String text = String.join("\n", lines);
		Long rating = null;
		String rank = null;

		Matcher ratingMatcher = RATING.matcher(text);
		if (ratingMatcher.find()) {
			rating = parseNumber(ratingMatcher.group(1));
		}
		Matcher rankMatcher = RANK.matcher(text);
		if (rankMatcher.find()) {
			rank = cleanRank(rankMatcher.group(1));
		}
		return new Parsed(rating, rank);
	}

	private static Long parseNumber(String value) {
		if (value == null) {
			return null;
		}
		boolean negative = value.trim().startsWith("-");
		String digits = value.replaceAll("[^0-9]", "");
		if (digits.isEmpty() || digits.length() > 18) {
			return null;
		}
		try {
			long number = Long.parseLong(digits);
			return negative ? -number : number;
		} catch (NumberFormatException exception) {
			return null;
		}
	}

	private static String cleanRank(String value) {
		String rank = value.trim();
		rank = rank.replaceAll("(?iu)\\s+(?:mmr|ммр|rating|рейтинг|elo|points|очк\\p{L}*)\\b.*$", "");
		rank = rank.replaceAll("(?iu)^(?:player|игрок|игрока|of|is)\\s+", "");
		rank = rank.replaceAll("[\\s:;,.|\\-–—]+$", "");
		if (rank.length() > 40) {
			rank = rank.substring(0, 40).trim();
		}
		return rank.isBlank() ? null : rank;
	}
}
