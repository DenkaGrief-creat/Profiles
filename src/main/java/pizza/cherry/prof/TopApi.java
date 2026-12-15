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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Таблица лидеров cherry.pizza: первые игроки по числу убийств.
 * Колбэки приходят НЕ в главном потоке.
 */
public final class TopApi {
	private static final String GRAPHQL_URL = "https://cherry.pizza/api/graphql";
	private static final String USER_AGENT = "CherryProfile/1.0 (Fabric)";

	private static final String QUERY = """
			query Top($limit: Int!) {
			  gameStats(first: $limit, filter: {type: {eq: "kill"}}, order: [{total: DESC}]) {
			    edges {
			      node {
			        total
			        account {
			          nickname
			          mmr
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

	/** Строка таблицы: ник, убийства и рейтинг с сайта. */
	public record Entry(String nickname, long kills, long mmr) {
	}

	public static void load(int limit, Consumer<List<Entry>> onSuccess, Consumer<String> onError) {
		POOL.execute(() -> {
			try {
				JsonObject variables = new JsonObject();
				variables.addProperty("limit", limit);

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
				onSuccess.accept(parse(response.body()));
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

	private static List<Entry> parse(String body) {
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
			long kills = node.has("total") && !node.get("total").isJsonNull() ? node.get("total").getAsLong() : 0L;
			long mmr = account.has("mmr") && !account.get("mmr").isJsonNull() ? account.get("mmr").getAsLong() : 0L;
			entries.add(new Entry(nickname, kills, mmr));
		}
		return entries;
	}
}
