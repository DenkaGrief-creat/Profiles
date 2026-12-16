package pizza.cherry.prof;

import java.util.Locale;

import net.minecraft.resources.Identifier;

/**
 * Значок ранга по названию звания из ответа сервера {@code /stats}.
 * Звания: Бронза, Серебро, Золото, Платина (у всех по три ступени I–III),
 * Багрянец (I–III), Гадючий, ТОП-1…ТОП-10. Если звание не распознано — no_rank.
 */
public final class RankIcons {
	private static final String PATH = "textures/gui/ranks/";
	/** Значок для игрока без звания. */
	public static final String NO_RANK = "no_rank";

	private RankIcons() {
	}

	/** Текстура значка для звания. Если звания нет или оно не распознано — значок no_rank. */
	public static Identifier icon(String rank) {
		return iconFromName(iconName(rank));
	}

	/** Текстура значка по имени файла без расширения (например, silver_1). */
	public static Identifier iconFromName(String iconName) {
		String name = iconName == null || iconName.isBlank() ? NO_RANK : iconName;
		return Identifier.fromNamespaceAndPath(CherryProfileClient.MOD_ID, PATH + name + ".png");
	}

	/** Имя файла значка без расширения. */
	public static String iconName(String rank) {
		if (rank == null || rank.isBlank()) {
			return NO_RANK;
		}
		String text = rank.toLowerCase(Locale.ROOT).replace('ё', 'е').trim();
		String[] words = text.split("[^\\p{L}\\p{N}]+");

		// ТОП-10, TOP 10, топ10 — сначала: «топ» есть только у этих званий.
		// В ответе сервера «ТОП» может быть набрано смесью латинских и русских букв.
		for (int i = 0; i < words.length - 1; i++) {
			if (isTopWord(words[i]) && words[i + 1].matches("\\d{1,2}")) {
				String top = topIcon(Integer.parseInt(words[i + 1]));
				if (top != null) {
					return top;
				}
			}
		}
		if (text.matches(".*(?:топ|top)\\d{1,2}.*")) {
			String top = topIcon(Integer.parseInt(text.replaceAll("\\D", "")));
			if (top != null) {
				return top;
			}
		}

		int tier = tier(words);

		if (text.contains("бронз") || text.contains("bronze")) {
			return withTier("bronze", tier);
		}
		if (text.contains("серебр") || text.contains("silver")) {
			return withTier("silver", tier);
		}
		if (text.contains("золот") || text.contains("gold")) {
			return withTier("gold", tier);
		}
		if (text.contains("платин") || text.contains("platinum")) {
			return withTier("platina", tier);
		}
		if (text.contains("багрян") || text.contains("crimson")) {
			return withTier("crimson", tier);
		}
		if (text.contains("гадюч") || text.contains("гадюк") || text.contains("viper")) {
			return "iridescent";
		}
		if (text.contains("iridescent") || text.contains("перелив") || text.contains("радуж")
				|| text.contains("amethyst") || text.contains("аметист")) {
			return withTier("iridescent", tier);
		}
		return NO_RANK;
	}

	/** «ТОП»/«TOP» с любыми сочетаниями латинских и русских букв-двойников. */
	private static boolean isTopWord(String word) {
		if (word.length() != 3) {
			return false;
		}
		return "ттt".indexOf(word.charAt(0)) >= 0
				&& "ооo".indexOf(word.charAt(1)) >= 0
				&& "ппp".indexOf(word.charAt(2)) >= 0;
	}

	/** Ступень звания: I → 1, II → 2, III → 3; 0 — ступень не указана. */
	private static int tier(String[] words) {
		for (String word : words) {
			switch (word) {
				case "i", "1" -> {
					return 1;
				}
				case "ii", "2" -> {
					return 2;
				}
				case "iii", "3" -> {
					return 3;
				}
				default -> {
				}
			}
		}
		return 0;
	}

	private static String withTier(String base, int tier) {
		return tier >= 1 && tier <= 3 ? base + "_" + tier : base + "_1";
	}

	private static String topIcon(int place) {
		return place >= 1 && place <= 10 ? "top" + place : null;
	}
}
