package pizza.cherry.prof;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Таблица лидеров cherry.pizza: убийства, смерти, время в игре и K/D.
 * Колбэки приходят НЕ в главном потоке.
 */
public final class TopApi {
	private static final String GRAPHQL_URL = "https://cherry.pizza/api/graphql";
	private static final String USER_AGENT = "CherryProfile/1.0 (Fabric)";

	private static final String QUERY = """
			query Top($limit: Int!, $type: String!) {
			  gameStats(first: $limit, filter: {type: {eq: $type}}, order: [{total: DESC}]) {
			    edges {
			      node {
			        total
			        account {
			          nickname
			          mmr
			          gameStats(first: 10, order: [{type: ASC}]) {
			            edges {
			              node {
			                type
			                total
			              }
			            }
			          }
			        }
			      }
			    }
			  }
			}
			""";

	private static final HttpClient HTTP = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(10))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();

	private static final ExecutorService POOL = Executors.newCachedThreadPool(runnable -> {
		Thread thread = new Thread(runnable, "cherryprof-top");
		thread.setDaemon(true);
		return thread;
	});

	private TopApi() {
	}

	/** Вид топа: какой игрок на первом месте. */
	public enum Category {
		KILLS("kills", "kill", "cherryprof.top.title.kills", "cherryprof.top.tab.kills",
				"cherryprof.top.kills", "cherryprof.top.playtime"),
		DEATHS("deaths", "death", "cherryprof.top.title.deaths", "cherryprof.top.tab.deaths",
				"cherryprof.top.deaths", "cherryprof.top.kd"),
		PLAYTIME("playtime", "playtime", "cherryprof.top.title.playtime", "cherryprof.top.tab.playtime",
				"cherryprof.top.playtime", "cherryprof.top.kills"),
		KD("kd", "kill", "cherryprof.top.title.kd", "cherryprof.top.tab.kd",
				"cherryprof.top.kd", "cherryprof.top.kills");

		private final String id;
		private final String statType;
		private final String titleKey;
		private final String tabKey;
		private final String primaryLabelKey;
		private final String secondaryLabelKey;

		Category(String id, String statType, String titleKey, String tabKey,
				String primaryLabelKey, String secondaryLabelKey) {
			this.id = id;
			this.statType = statType;
			this.titleKey = titleKey;
			this.tabKey = tabKey;
			this.primaryLabelKey = primaryLabelKey;
			this.secondaryLabelKey = secondaryLabelKey;
		}

		public String id() {
			return id;
		}

		public String titleKey() {
			return titleKey;
		}

		public String tabKey() {
			return tabKey;
		}

		public String primaryLabelKey() {
			return primaryLabelKey;
		}

		public String secondaryLabelKey() {
			return secondaryLabelKey;
		}

		/** Находит категорию по слову из команды. */
		public static Category byId(String raw) {
			if (raw == null) {
				return null;
			}
			String value = raw.trim().toLowerCase(Locale.ROOT);
			return switch (value) {
				case "kills", "kill" -> KILLS;
				case "deaths", "death" -> DEATHS;
				case "playtime", "time" -> PLAYTIME;
				case "kd", "k/d" -> KD;
				default -> null;
			};
		}
	}

	/** Строка таблицы: ник, убийства, смерти, рейтинг и время в игре (минуты). */
	public record Entry(String nickname, long kills, long deaths, long mmr, long playtimeMinutes) {
		/** Убийства на смерть; без смертей K/D равно числу убийств. */
		public double kd() {
			return deaths <= 0 ? kills : kills / (double) deaths;
		}
	}

	public static void load(Category category, int limit, Consumer<List<Entry>> onSuccess, Consumer<String> onError) {
		POOL.execute(() -> {
			try {
				JsonObject variables = new JsonObject();
				variables.addProperty("limit", limit);
				variables.addProperty("type", category.statType);

				JsonObject payload = new JsonObject();
				payload.addProperty("query", QUERY);
				payload.add("variables", variables);

				HttpRequest request = HttpRequest.newBuilder(URI.create(GRAPHQL_URL))
						.timeout(Duration.ofSeconds(20))
						.header("Content-Type", "application/json")
						.header("Accept", "application/json")
						.header("Origin", "https://cherry.pizza")
						.header("User-Agent", USER_AGENT)
						.POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
						.build();

				HttpResponse<String> response = HTTP.send(request,
						HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
				if (response.statusCode() != 200) {
					onError.accept(Lang.get("cherryprof.error.http", response.statusCode()));
					return;
				}
				onSuccess.accept(parse(response.body(), category));
			} catch (java.io.IOException e) {
				CherryProfileClient.LOGGER.warn("Таблица лидеров не загружена", e);
				onError.accept(Lang.get("cherryprof.error.noConnection"));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				onError.accept(Lang.get("cherryprof.error.interrupted"));
			} catch (Exception e) {
				CherryProfileClient.LOGGER.warn("Ошибка разбора таблицы лидеров", e);
				onError.accept(Lang.get("cherryprof.error.parse"));
			}
		});
	}

	private static List<Entry> parse(String body, Category category) {
		List<Entry> entries = new ArrayList<>();
		JsonElement root = JsonParser.parseString(body);
		if (!root.isJsonObject()) {
			return entries;
		}
		JsonElement dataElement = root.getAsJsonObject().get("data");
		if (dataElement == null || !dataElement.isJsonObject()) {
			return entries;
		}
		JsonElement statsElement = dataElement.getAsJsonObject().get("gameStats");
		if (statsElement == null || !statsElement.isJsonObject()) {
			return entries;
		}
		JsonElement edgesElement = statsElement.getAsJsonObject().get("edges");
		if (edgesElement == null || !edgesElement.isJsonArray()) {
			return entries;
		}

		JsonArray edges = edgesElement.getAsJsonArray();
		for (JsonElement edge : edges) {
			if (!edge.isJsonObject()) {
				continue;
			}
			JsonElement nodeElement = edge.getAsJsonObject().get("node");
			if (nodeElement == null || !nodeElement.isJsonObject()) {
				continue;
			}
			JsonObject node = nodeElement.getAsJsonObject();
			JsonElement accountElement = node.get("account");
			if (accountElement == null || !accountElement.isJsonObject()) {
				continue;
			}
			JsonObject account = accountElement.getAsJsonObject();
			String nickname = account.has("nickname") && !account.get("nickname").isJsonNull()
					? account.get("nickname").getAsString() : "";
			if (nickname.isBlank()) {
				continue;
			}
			long outerTotal = node.has("total") && !node.get("total").isJsonNull()
					? node.get("total").getAsLong() : 0L;
			long mmr = account.has("mmr") && !account.get("mmr").isJsonNull()
					? account.get("mmr").getAsLong() : 0L;
			long kills = 0L;
			long deaths = 0L;
			long playtime = 0L;
			JsonElement accountStats = account.get("gameStats");
			if (accountStats != null && accountStats.isJsonObject()) {
				JsonElement accountEdges = accountStats.getAsJsonObject().get("edges");
				if (accountEdges != null && accountEdges.isJsonArray()) {
					for (JsonElement accountEdge : accountEdges.getAsJsonArray()) {
						if (!accountEdge.isJsonObject()) {
							continue;
						}
						JsonElement statNodeElement = accountEdge.getAsJsonObject().get("node");
						if (statNodeElement == null || !statNodeElement.isJsonObject()) {
							continue;
						}
						JsonObject statNode = statNodeElement.getAsJsonObject();
						String type = statNode.has("type") && !statNode.get("type").isJsonNull()
								? statNode.get("type").getAsString() : "";
						long total = statNode.has("total") && !statNode.get("total").isJsonNull()
								? statNode.get("total").getAsLong() : 0L;
						switch (type) {
							case "kill" -> kills = total;
							case "death" -> deaths = total;
							case "playtime" -> playtime = total;
							default -> {
							}
						}
					}
				}
			}
			switch (category) {
				case KILLS, KD -> kills = outerTotal;
				case DEATHS -> deaths = outerTotal;
				case PLAYTIME -> playtime = outerTotal;
			}
			entries.add(new Entry(nickname, kills, deaths, mmr, playtime));
		}

		if (category == Category.KD) {
			entries.sort((first, second) -> {
				int result = Double.compare(second.kd(), first.kd());
				if (result != 0) {
					return result;
				}
				result = Long.compare(second.kills(), first.kills());
				if (result != 0) {
					return result;
				}
				return first.nickname().compareToIgnoreCase(second.nickname());
			});
		}

		return entries;
	}
}
