package pizza.cherry.prof;

/**
 * Лестница очков PO по званиям: диапазоны очков и соседние ступени.
 * Нужна для экрана статистики рейтинга и шкалы до следующего звания.
 */
public final class RankLadder {
	private static final Step[] STEPS = {
			step("bronze_3", 0L, 166L),
			step("bronze_2", 167L, 333L),
			step("bronze_1", 334L, 499L),
			step("silver_3", 500L, 599L),
			step("silver_2", 600L, 699L),
			step("silver_1", 700L, 799L),
			step("gold_3", 800L, 933L),
			step("gold_2", 934L, 1066L),
			step("gold_1", 1067L, 1199L),
			step("platina_3", 1200L, 1299L),
			step("platina_2", 1300L, 1399L),
			step("platina_1", 1400L, 1499L),
			step("crimson_3", 1500L, 1599L),
			step("crimson_2", 1600L, 1699L),
			step("crimson_1", 1700L, 1799L),
			step("iridescent", 1800L, null)
	};

	private RankLadder() {
	}

	public static Progress progress(String rank, Long points) {
		if (points == null) {
			return null;
		}
		int index = rank != null ? indexOf(RankIcons.iconName(rank)) : -1;
		if (index < 0) {
			index = indexForPoints(points);
		}
		if (index < 0 || index >= STEPS.length - 1) {
			return null;
		}
		long from = STEPS[index].from();
		long to = STEPS[index + 1].from();
		if (to <= from) {
			return null;
		}
		float fraction = (float) ((points - from) / (double) (to - from));
		fraction = Math.max(0.0F, Math.min(1.0F, fraction));
		return new Progress(to, Math.max(0L, to - points), fraction);
	}

	public static Position around(String rank, Long points) {
		int index = -1;
		String displayIcon = null;
		if (rank != null) {
			String icon = RankIcons.iconName(rank);
			index = indexOf(icon);
			if (index >= 0) {
				displayIcon = icon;
			} else if (!RankIcons.NO_RANK.equals(icon)) {
				displayIcon = icon;
			}
		}
		if (index < 0 && points != null) {
			index = indexForPoints(points);
		}
		if (index < 0) {
			return null;
		}
		Step current = STEPS[index];
		if (displayIcon == null) {
			displayIcon = current.icon();
		}
		Step lower = index > 0 ? STEPS[index - 1] : null;
		Step higher = index < STEPS.length - 1 ? STEPS[index + 1] : null;
		long rangeFrom = lower != null ? lower.from() : current.from();
		long rangeTo = higher != null ? higher.from() : current.from();
		float fraction;
		if (rangeTo > rangeFrom && points != null) {
			fraction = (float) ((points - rangeFrom) / (double) (rangeTo - rangeFrom));
			fraction = Math.max(0.0F, Math.min(1.0F, fraction));
		} else if (rangeTo > rangeFrom) {
			fraction = (float) ((current.from() - rangeFrom) / (double) (rangeTo - rangeFrom));
			fraction = Math.max(0.0F, Math.min(1.0F, fraction));
		} else {
			fraction = higher == null ? 1.0F : 0.0F;
		}
		return new Position(displayIcon, current, lower, higher, fraction);
	}

	private static int indexOf(String icon) {
		for (int i = 0; i < STEPS.length; i++) {
			if (STEPS[i].icon().equals(icon)) {
				return i;
			}
		}
		return -1;
	}

	private static int indexForPoints(long points) {
		for (int i = STEPS.length - 1; i >= 0; i--) {
			if (points >= STEPS[i].from()) {
				return i;
			}
		}
		return 0;
	}

	private static Step step(String icon, long from, Long to) {
		int separator = icon.lastIndexOf('_');
		String family = icon;
		String tier = null;
		if (separator > 0) {
			family = icon.substring(0, separator);
			String suffix = icon.substring(separator + 1);
			switch (suffix) {
				case "1" -> tier = "I";
				case "2" -> tier = "II";
				case "3" -> tier = "III";
				default -> family = icon;
			}
		}
		return new Step(icon, family, tier, from, to);
	}

	public record Progress(long nextPoints, long leftPoints, float fraction) {
	}

	public record Position(String icon, Step current, Step lower, Step higher, float fraction) {
	}

	public record Step(String icon, String family, String tier, long from, Long to) {
	}
}
