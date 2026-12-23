package pizza.cherry.prof;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.lang.reflect.Field;
import java.net.URI;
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

/**
 * Подсказки ников для /profile: пока игрок печатает ник, мод спрашивает
 * cherry.pizza (GraphQL) об аккаунтах, чей ник начинается с введённого текста.
 * Сайт отдаёт их через публичный список статистики, поэтому подсказки совпадают
 * с реальными профилями cherry.pizza.
 */
public final class NicknameSuggestions implements SuggestionProvider<FabricClientCommandSource> {
	public static final NicknameSuggestions INSTANCE = new NicknameSuggestions();

	private static final String GRAPHQL_URL = "https://cherry.pizza/api/graphql";
	private static final String USER_AGENT = "Profiles/1.0 (Fabric)";
	private static final int MIN_PREFIX = 2;
	private static final int MAX_RESULTS = 50;
	private static final long CACHE_MS = 5 * 60 * 1000L;

	// Берём только статистику playtime: она есть у каждого игравшего аккаунта
	// и даёт ровно одну строку на игрока, без повторов.
	private static final String QUERY = """
			query Suggestions($prefix: String!) {
			  gameStats(
			    first: %d
			    filter: {type: {eq: "playtime"}, account: {nickname: {startsWith: $prefix}}}
			    order: [{account: {nickname: ASC}}]
			  ) {
			    edges {
			      node {
			        account {
			          nickname
			        }
			      }
			    }
			  }
			}""".formatted(MAX_RESULTS);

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

	/** Узел /compare той ветки команд, к которой уже привязаны подсказки. */
	private static CommandNode<?> patchedCompare;
	private static boolean patchWarned;

	private NicknameSuggestions() {
	}

	@Override
	public CompletableFuture<Suggestions> getSuggestions(CommandContext<FabricClientCommandSource> context,
			SuggestionsBuilder builder) {
		String prefix = builder.getRemaining().trim();
		// Игроки на сервере — сразу и без запроса к сайту.
		List<String> online = onlineNames(prefix);
		if (prefix.length() < MIN_PREFIX) {
			return suggestions(online, builder);
		}

		String key = prefix.toLowerCase(Locale.ROOT);
		Cached cached = CACHE.get(key);
		if (cached != null && System.currentTimeMillis() - cached.at() < CACHE_MS) {
			return suggestions(merge(online, cached.names()), builder);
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

		return pending.thenCompose(names -> suggestions(merge(online, names), builder))
				.exceptionally(error -> builder.build());
	}

	/** Ники игроков из таб-листа, которые начинаются с введённого текста. */
	private static List<String> onlineNames(String prefix) {
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.getConnection() == null) {
			return List.of();
		}
		String lower = prefix.toLowerCase(Locale.ROOT);
		List<String> names = new ArrayList<>();
		for (var entry : client.getConnection().getOnlinePlayers()) {
			String name = entry.getProfile().name();
			if (name != null && !name.isEmpty() && name.toLowerCase(Locale.ROOT).startsWith(lower)) {
				names.add(name);
			}
		}
		return names;
	}

	/** Сначала ники с сервера, потом ники с сайта, без повторов. */
	private static List<String> merge(List<String> first, List<String> second) {
		List<String> all = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (String name : first) {
			if (seen.add(name.toLowerCase(Locale.ROOT))) {
				all.add(name);
			}
		}
		for (String name : second) {
			if (seen.add(name.toLowerCase(Locale.ROOT))) {
				all.add(name);
			}
		}
		return all;
	}

	private static CompletableFuture<Suggestions> suggestions(List<String> names, SuggestionsBuilder builder) {
		for (String name : names) {
			builder.suggest(name);
		}
		return builder.buildFuture();
	}

	/** Ищет на cherry.pizza аккаунты, ник которых начинается с введённого текста. */
	private static List<String> find(String prefix) {
		JsonObject variables = new JsonObject();
		variables.addProperty("prefix", prefix);

		JsonObject payload = new JsonObject();
		payload.addProperty("query", QUERY);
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
			return parse(response.body(), prefix);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return List.of();
		} catch (Exception e) {
			CherryProfileClient.LOGGER.warn("Поиск ников по '{}' не удался", prefix, e);
			return List.of();
		}
	}

	/** Достаёт ники из gameStats и убирает повторы без учёта регистра. */
	private static List<String> parse(String body, String prefix) {
		List<String> names = new ArrayList<>();
		JsonElement root = JsonParser.parseString(body);
		if (!root.isJsonObject()) {
			return names;
		}
		JsonElement dataElement = root.getAsJsonObject().get("data");
		if (dataElement == null || !dataElement.isJsonObject()) {
			return names;
		}
		JsonElement statsElement = dataElement.getAsJsonObject().get("gameStats");
		if (statsElement == null || !statsElement.isJsonObject()) {
			return names;
		}
		JsonElement edgesElement = statsElement.getAsJsonObject().get("edges");
		if (edgesElement == null || !edgesElement.isJsonArray()) {
			return names;
		}

		String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
		Set<String> seen = new HashSet<>();
		JsonArray edges = edgesElement.getAsJsonArray();
		for (JsonElement edge : edges) {
			if (!edge.isJsonObject()) {
				continue;
			}
			JsonElement nodeElement = edge.getAsJsonObject().get("node");
			if (nodeElement == null || !nodeElement.isJsonObject()) {
				continue;
			}
			JsonElement accountElement = nodeElement.getAsJsonObject().get("account");
			if (accountElement == null || !accountElement.isJsonObject()) {
				continue;
			}
			JsonElement nicknameElement = accountElement.getAsJsonObject().get("nickname");
			if (nicknameElement == null || !nicknameElement.isJsonPrimitive()) {
				continue;
			}
			String name = nicknameElement.getAsString();
			if (name.isEmpty() || !name.toLowerCase(Locale.ROOT).startsWith(lowerPrefix)) {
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

	/**
	 * Если на сервере уже есть своя команда {@code /compare}, её аргументы попадают в дерево
	 * подсказок чата вместе с нашими. Ставим подсказки ников на все аргументы этой команды,
	 * чтобы подсказки работали при любом наборе аргументов сервера.
	 */
	public static void attachToCommandTree(Minecraft client) {
		if (client == null || client.getConnection() == null) {
			return;
		}
		CommandNode<?> root = rootCommandNode(client);
		CommandNode<?> compare = root == null ? null : root.getChild("compare");
		if (compare == null || compare == patchedCompare) {
			return;
		}
		patchedCompare = compare;
		for (CommandNode<?> child : compare.getChildren()) {
			patchArgument(child, 0);
		}
	}

	private static CommandNode<?> rootCommandNode(Minecraft client) {
		SuggestionBox suggestions = client.getConnection().commandSuggestions();
		if (suggestions == null) {
			return null;
		}
		try {
			SuggestionContext context = client.getConnection().getSuggestionsProvider();
			if (context == null) {
				return null;
			}
			return suggestions.parse("", context).parseResults().getContext().getRootNode();
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static void patchArgument(CommandNode<?> node, int depth) {
		if (node instanceof ArgumentCommandNode<?, ?> argument) {
			if ((Object) argument.getCustomSuggestions() != INSTANCE) {
				try {
					setCustomSuggestions(argument);
				} catch (ReflectiveOperationException | RuntimeException exception) {
					if (!patchWarned) {
						patchWarned = true;
						CherryProfileClient.LOGGER.warn(
								"Не удалось включить подсказки ников для /compare: {}", exception.toString());
					}
				}
			}
		}
		if (depth < 2) {
			for (CommandNode<?> child : node.getChildren()) {
				patchArgument(child, depth + 1);
			}
		}
	}

	/** Поле с подсказкой в Brigadier приватное; ищем его по типу, чтобы не зависеть от имени. */
	private static void setCustomSuggestions(ArgumentCommandNode<?, ?> node) throws ReflectiveOperationException {
		for (Field field : ArgumentCommandNode.class.getDeclaredFields()) {
			if (SuggestionProvider.class.isAssignableFrom(field.getType())) {
				field.setAccessible(true);
				field.set(node, INSTANCE);
				return;
			}
		}
	}

	private record Cached(long at, List<String> names) {
	}
}
