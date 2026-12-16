package pizza.cherry.prof;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class RankedMatches {
   public static final String TEMPLATE = "ranked_competitive_de";
   private static final int LIMIT = 5;
   private static final int MAX_PAGES = 12;
   private static final long FRESH_MS = 60000L;
   private static final String MATCH_API = "https://cm2news.xyz/api/profile/match/";
   private static final Map<String, RankedMatches.State> STATES = new ConcurrentHashMap<>();

   private RankedMatches() {
   }

   public static RankedMatches.State get(String rawNickname) {
      String nickname = normalize(rawNickname);
      if (nickname == null) {
         return new RankedMatches.State(RankedMatches.Status.READY, List.of(), 0L);
      } else {
         RankedMatches.State state = STATES.get(nickname);
         return state != null ? state : new RankedMatches.State(RankedMatches.Status.IDLE, List.of(), 0L);
      }
   }

   public static void request(String rawNickname, boolean force) {
      String nickname = normalize(rawNickname);
      if (nickname != null) {
         long now = System.currentTimeMillis();
         List<RankedMatches.Match> previous;
         synchronized (STATES) {
            RankedMatches.State current = STATES.get(nickname);
            if (current != null) {
               if (current.status() == RankedMatches.Status.LOADING) {
                  return;
               }

               if (!force && current.updatedAt() > 0L && now - current.updatedAt() < 60000L) {
                  return;
               }
            }

            previous = current != null ? current.matches() : List.of();
            STATES.put(nickname, new RankedMatches.State(RankedMatches.Status.LOADING, previous, current != null ? current.updatedAt() : 0L));
         }

         Cm2Api.submit(() -> {
            try {
               List<RankedMatches.Match> matches = fetch(nickname);
               STATES.put(nickname, new RankedMatches.State(RankedMatches.Status.READY, List.copyOf(matches), System.currentTimeMillis()));
            } catch (InterruptedException var6) {
               Thread.currentThread().interrupt();
               STATES.put(nickname, new RankedMatches.State(RankedMatches.Status.ERROR, previous, 0L));
            } catch (Exception var7) {
               CherryProfileClient.LOGGER.warn("Не удалось загрузить матчи ranked для {}: {}", nickname, var7.toString());
               STATES.put(nickname, new RankedMatches.State(RankedMatches.Status.ERROR, previous, 0L));
            }
         });
      }
   }

   private static List<RankedMatches.Match> fetch(String nickname) throws IOException, InterruptedException {
      String base = Cm2Api.API_URL + URLEncoder.encode(nickname, StandardCharsets.UTF_8);
      List<JsonObject> entries = new ArrayList<>();
      String cursor = null;
      String url = base + "/extras?parts=matches";

      for (int page = 0; page < MAX_PAGES && entries.size() < LIMIT; page++) {
         JsonObject root = Cm2Api.getJson(url);
         if (root == null) {
            break;
         }

         if (!"ok".equals(optString(root, "status", ""))) {
            throw new IOException("cm2news returned an error");
         }

         JsonObject data = root.has("data") && root.get("data").isJsonObject() ? root.getAsJsonObject("data") : null;
         if (data == null) {
            break;
         }

         JsonArray recent = data.has("recent_matches") && data.get("recent_matches").isJsonArray() ? data.getAsJsonArray("recent_matches") : null;
         if (recent != null) {
            for (JsonElement element : recent) {
               if (element != null && element.isJsonObject()) {
                  JsonObject entry = element.getAsJsonObject();
                  if ("ranked_competitive_de".equals(optString(entry, "template", ""))) {
                     entries.add(entry);
                     if (entries.size() >= LIMIT) {
                        break;
                     }
                  }
               }
            }
         }

         if (entries.size() >= LIMIT) {
            break;
         }

         boolean hasNext = optBool(data, "has_next_page", false);
         String nextCursor = optString(data, "end_cursor", null);
         if (!hasNext || nextCursor == null || nextCursor.isBlank() || nextCursor.equals(cursor)) {
            break;
         }

         cursor = nextCursor;
         url = base + "/extras?first=25&cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8);
      }

      List<RankedMatches.Match> matches = new ArrayList<>();
      for (JsonObject entry : entries) {
         matches.add(buildMatch(entry, nickname));
      }

      return matches;
   }

   private static RankedMatches.Match buildMatch(JsonObject entry, String nickname) {
      String arenaId = optString(entry, "arena_id", null);
      String map = optString(entry, "map", null);
      String date = optString(entry, "date", "");
      int kills = optInt(entry, "kills", 0);
      int deaths = optInt(entry, "deaths", 0);
      int assists = optInt(entry, "assists", 0);
      boolean finished = optBool(entry, "finished", false);
      boolean detailsAvailable = optBool(entry, "details_available", arenaId != null);
      boolean hasResult = false;
      Integer scoreTeam1 = null;
      Integer scoreTeam2 = null;
      Boolean won = null;

      if (arenaId != null && !arenaId.isBlank() && detailsAvailable) {
         try {
            JsonObject detailRoot = Cm2Api.getJson(MATCH_API + URLEncoder.encode(arenaId, StandardCharsets.UTF_8));
            if (detailRoot != null && "ok".equals(optString(detailRoot, "status", ""))) {
               JsonObject detail = detailRoot.has("data") && detailRoot.get("data").isJsonObject() ? detailRoot.getAsJsonObject("data") : null;
               if (detail != null) {
                  if (map == null || map.isBlank()) {
                     map = optString(detail, "map", null);
                  }

                  finished = optBool(detail, "finished", finished);
                  if (detail.has("score") && detail.get("score").isJsonObject()) {
                     JsonObject score = detail.getAsJsonObject("score");
                     Integer team1 = optInteger(score, "team1");
                     Integer team2 = optInteger(score, "team2");
                     if (team1 != null && team2 != null) {
                        scoreTeam1 = team1;
                        scoreTeam2 = team2;
                        hasResult = true;
                     }
                  }

                  String winnerTeam = optString(detail, "winner_team", null);
                  if ((winnerTeam == null || winnerTeam.isBlank()) && finished && scoreTeam1 != null && scoreTeam2 != null && !scoreTeam1.equals(scoreTeam2)) {
                     winnerTeam = scoreTeam1 > scoreTeam2 ? "team1" : "team2";
                  }

                  String playerTeam = findPlayerTeam(detail, nickname);
                  if (finished && playerTeam != null && winnerTeam != null && !winnerTeam.isBlank()) {
                     won = winnerTeam.equalsIgnoreCase(playerTeam) ? Boolean.TRUE : Boolean.FALSE;
                  }
               }
            }
         } catch (InterruptedException var17) {
            Thread.currentThread().interrupt();
         } catch (Exception var18) {
            CherryProfileClient.LOGGER.debug("Не удалось загрузить детали матча {}: {}", arenaId, var18.toString());
         }
      }

      if (!finished) {
         won = null;
      }

      return new RankedMatches.Match(
         arenaId, map != null && !map.isBlank() ? map : "—", date, kills, deaths, assists, finished, hasResult, scoreTeam1, scoreTeam2, won
      );
   }

   private static String findPlayerTeam(JsonObject detail, String nickname) {
      if (detail.has("players") && detail.get("players").isJsonArray()) {
         JsonArray players = detail.getAsJsonArray("players");

         for (JsonElement element : players) {
            if (element != null && element.isJsonObject()) {
               JsonObject player = element.getAsJsonObject();
               String name = optString(player, "nickname", null);
               if (name != null && name.trim().equalsIgnoreCase(nickname)) {
                  return optString(player, "team", null);
               }
            }
         }
      }

      return null;
   }

   private static String normalize(String rawNickname) {
      if (rawNickname == null) {
         return null;
      } else {
         String nickname = rawNickname.trim().toLowerCase(Locale.ROOT);
         return nickname.isEmpty() ? null : nickname;
      }
   }

   private static String optString(JsonObject object, String key, String fallback) {
      if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
         try {
            String value = object.get(key).getAsString();
            return value.isBlank() ? fallback : value;
         } catch (Exception var4) {
            return fallback;
         }
      } else {
         return fallback;
      }
   }

   private static boolean optBool(JsonObject object, String key, boolean fallback) {
      if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
         try {
            return object.get(key).getAsBoolean();
         } catch (Exception var4) {
            return fallback;
         }
      } else {
         return fallback;
      }
   }

   private static int optInt(JsonObject object, String key, int fallback) {
      Integer value = optInteger(object, key);
      return value != null ? value : fallback;
   }

   private static Integer optInteger(JsonObject object, String key) {
      if (object != null && object.has(key) && !object.get(key).isJsonNull()) {
         try {
            return object.get(key).getAsInt();
         } catch (Exception var3) {
            try {
               return Integer.parseInt(object.get(key).getAsString().trim());
            } catch (Exception var4) {
               return null;
            }
         }
      } else {
         return null;
      }
   }

   public enum Status {
      IDLE,
      LOADING,
      READY,
      ERROR;
   }

   public record Match(
      String arenaId,
      String map,
      String date,
      int kills,
      int deaths,
      int assists,
      boolean finished,
      boolean hasResult,
      Integer scoreTeam1,
      Integer scoreTeam2,
      Boolean won
   ) {
   }

   public record State(RankedMatches.Status status, List<RankedMatches.Match> matches, long updatedAt) {
   }
}
