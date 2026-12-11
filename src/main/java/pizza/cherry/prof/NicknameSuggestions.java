package pizza.cherry.prof;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Подсказки ников для /profile: пока игрок печатает ник, мод спрашивает поиск
 * cm2news, оставляет только настоящие ники (без пробелов и лишнего текста)
 * и проверяет, что профиль с таким ником есть на cherry.pizza.
 */
public final class NicknameSuggestions implements SuggestionProvider<FabricClientCommandSource> {
	public static final NicknameSuggestions INSTANCE = new NicknameSuggestions();

	private static final String SEARCH_URL = "https://cm2news.xyz/api/players/search?q=";
	private static final String GRAPHQL_URL = "https://cherry.pizza/api/graphql";
	private static final String USER_AGENT = "CherryProfile/1.0 (Fabric)";
	private static final int MIN_PREFIX = 2;
	private static final int MAX_RESULTS = 50;
	private static final int VERIFY_BATCH = 25;
	private static final long CACHE_MS = 5 * 60 * 1000L;

	// Ник — одно слово: всё, где есть пробел или текст после него, отбрасываем.
	private static final Pattern WHITESPACE = Pattern.compile("\\s");

	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	private static final ExecutorService POOL = Executors.newCachedThreadPool(runnable -> {
		Thread thread = new Thread(runnable, "cherryprof-suggest");
		thread.setDaemon(true);
		return thread;
	});

	// Готовые ответы поиска и запросы, которые уже выполняются: каждое нажатие
	// клавиши не должно заново дёргать сайт.
	private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();
	private static final Map<String, CompletableFuture<List<String>>> PENDING = new ConcurrentHashMap<>();

	private NicknameSuggestions() {
	}

	@Override
	public CompletableFuture<Suggestions> getSuggestions(CommandContext<FabricClientCommandSource> context,
			SuggestionsBuilder builder) {
		String prefix = builder.getRemaining().trim();
		if (prefix.length() < MIN_PREFIX) {
			return builder.buildFuture();
		}

		String key = prefix.toLowerCase(Locale.ROOT);
		Cached cached = CACHE.get(key);
		if (cached != null && System.currentTimeMillis() - cached.at() < CACHE_MS) {
			return suggestions(cached.names(), builder);
		}

		CompletableFuture<List<String>> pending = PENDING.computeIfAbsent(key,
				ignored -> CompletableFuture.supplyAsync(() -> find(prefix), POOL)
						.whenComplete((names, error) -> {
							PENDING.remove(key);
							if (error != null) {
								CherryProfileClient.LOGGER.warn("Поиск ников по '{}' не удался: {}",
										prefix, error.getMessage());
								return;
							}
							CACHE.put(key, new Cached(System.currentTimeMillis(), names));
						}));

		return pending.thenCompose(names -> suggestions(names, builder))
				.exceptionally(error -> builder.build());
	}

	private static CompletableFuture<Suggestions> suggestions(List<String> names, SuggestionsBuilder builder) {
		for (String name : names) {
			builder.suggest(name);
		}
		return builder.buildFuture();
	}

	/**
	 * Ищет ники на cm2news, чистит список и оставляет только те, у которых есть
	 * профиль на cherry.pizza. Возвращает ники в написании сайта.
	 */
	private static List<String> find(String prefix) {
		List<String> candidates = search(prefix);
		if (candidates.isEmpty()) {
			return List.of();
		}
		return verify(candidates);
	}

	private static List<String> search(String prefix) {
		try {
			String url = SEARCH_URL + URLEncoder.encode(prefix, StandardCharsets.UTF_8);
			HttpRequest request = HttpRequest.newBuilder(URI.create(url))
					.timeout(Duration.ofSeconds(8))
					.header("Accept", "application/json")
					.header("User-Agent", USER_AGENT)
					.GET()
					.build();

			HttpResponse<String> response = HTTP.send(request,
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				return List.of();
			}
			return parse(response.body());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return List.of();
		} catch (Exception e) {
			CherryProfileClient.LOGGER.warn("Поиск ников по '{}' не удался", prefix, e);
			return List.of();
		}
	}

	private static List<String> parse(String body) {
		List<String> names = new ArrayList<>();
		JsonElement root = JsonParser.parseString(body);
		if (!root.isJsonObject()) {
			return names;
		}
		JsonObject object = root.getAsJsonObject();
		JsonArray results = object.has("results") && object.get("results").isJsonArray()
				? object.getAsJsonArray("results") : new JsonArray();

		// Сайт может отдавать "ник плюс ещё текст" и один ник в разном регистре —
		// берём только чистые ники и убираем повторы без учёта регистра.
		Set<String> seen = new HashSet<>();
		for (JsonElement element : results) {
			if (!element.isJsonPrimitive()) {
				continue;
			}
			String name = element.getAsString().trim();
			if (name.isEmpty() || WHITESPACE.matcher(name).find()) {
				continue;
			}
			if (!seen.add(name.toLowerCase(Locale.ROOT))) {
				continue;
			}
			names.add(name);
			if (names.size() >= MAX_RESULTS) {
				break;
			}
		}
		return List.copyOf(names);
	}

	/** Проверяет пачкой, что у ников есть аккаунт на cherry.pizza. */
	private static List<String> verify(List<String> candidates) {
		List<String> verified = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (int from = 0; from < candidates.size(); from += VERIFY_BATCH) {
			List<String> batch = candidates.subList(from, Math.min(from + VERIFY_BATCH, candidates.size()));
			for (String name : verifyBatch(batch)) {
				if (seen.add(name.toLowerCase(Locale.ROOT))) {
					verified.add(name);
				}
			}
		}
		return List.copyOf(verified);
	}

	private static List<String> verifyBatch(List<String> names) {
		StringBuilder query = new StringBuilder("query(");
		JsonObject variables = new JsonObject();
		for (int i = 0; i < names.size(); i++) {
			if (i > 0) {
				query.append(", ");
			}
			query.append("$n").append(i).append(": String!");
		}
		query.append(") {");
		for (int i = 0; i < names.size(); i++) {
			query.append(" a").append(i)
					.append(": accountByNickname(nickname: $n").append(i)
					.append(") { nickname }");
			variables.addProperty("n" + i, names.get(i));
		}
		query.append(" }");

		JsonObject payload = new JsonObject();
		payload.addProperty("query", query.toString());
		payload.add("variables", variables);

		try {
			HttpRequest request = HttpRequest.newBuilder(URI.create(GRAPHQL_URL))
					.timeout(Duration.ofSeconds(8))
					.header("Accept", "application/json")
					.header("Content-Type", "application/json")
					.header("Origin", "https://cherry.pizza")
					.header("User-Agent", USER_AGENT)
					.POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
					.build();

			HttpResponse<String> response = HTTP.send(request,
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			if (response.statusCode() != 200) {
				return List.of();
			}
			return parseVerified(response.body(), names.size());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return List.of();
		} catch (Exception e) {
			CherryProfileClient.LOGGER.warn("Проверка ников на cherry.pizza не удалась", e);
			return List.of();
		}
	}

	/** Достаёт из ответа только существующие аккаунты (в написании сайта). */
	private static List<String> parseVerified(String body, int expected) {
		List<String> names = new ArrayList<>();
		JsonElement root = JsonParser.parseString(body);
		if (!root.isJsonObject()) {
			return names;
		}
		JsonElement dataElement = root.getAsJsonObject().get("data");
		if (dataElement == null || !dataElement.isJsonObject()) {
			return names;
		}
		JsonObject data = dataElement.getAsJsonObject();
		for (int i = 0; i < expected; i++) {
			JsonElement account = data.get("a" + i);
			if (account == null || !account.isJsonObject()) {
				continue;
			}
			JsonElement nickname = account.getAsJsonObject().get("nickname");
			if (nickname == null || !nickname.isJsonPrimitive()) {
				continue;
			}
			String name = nickname.getAsString();
			if (!name.isEmpty()) {
				names.add(name);
			}
		}
		return names;
	}

	private record Cached(long at, List<String> names) {
	}
}
