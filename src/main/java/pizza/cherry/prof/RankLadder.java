package pizza.cherry.prof;

/**
 * Пороги очков PO по званиям: сколько очков нужно для каждого звания.
 * Нужны для шкалы «сколько осталось до следующего звания».
 *
 * <p>Точные пороги известны не для всех званий. Известные значения отмечены
 * в таблице, остальные посчитаны как ровные шаги между ними. Если появится
 * точный список, правится только массив {@link #STEPS}.</p>
 */
public final class RankLadder {
	/** Звание и очки PO, с которых оно начинается. */
	private record Step(String icon, long points) {
	}

	// Известные пороги: Серебро I — 786, Платина III — 1258, Платина II — 1326,
	// Платина I — 1441, Багрянец III — 1535, ТОП-6 — 1584, ТОП-1 — 2085.
	private static final Step[] STEPS = {
			new Step("bronze_1", 546),
			new Step("bronze_2", 626),
			new Step("bronze_3", 706),
			new Step("silver_1", 786),
			new Step("silver_2", 866),
			new Step("silver_3", 946),
			new Step("gold_1", 1026),
			new Step("gold_2", 1106),
			new Step("gold_3", 1186),
			new Step("platina_3", 1258),
			new Step("platina_2", 1326),
			new Step("platina_1", 1441),
			new Step("crimson_3", 1535),
			new Step("crimson_2", 1555),
			new Step("crimson_1", 1570),
			new Step("iridescent", 1578),
			new Step("top10", 1580),
			new Step("top9", 1581),
			new Step("top8", 1582),
			new Step("top7", 1583),
			new Step("top6", 1584),
			new Step("top5", 1700),
			new Step("top4", 1800),
			new Step("top3", 1900),
			new Step("top2", 2000),
			new Step("top1", 2085)
	};

	private RankLadder() {
	}

	/** Сколько очков осталось до следующего звания и какая часть пути пройдена. */
	public record Progress(long nextPoints, long leftPoints, float fraction) {
	}

	/**
	 * Прогресс до следующего звания.
	 *
	 * @param rank   звание из ответа сервера
	 * @param points очки PO из ответа сервера
	 * @return прогресс или {@code null}, если звание или очки неизвестны
	 */
	public static Progress progress(String rank, Long points) {
		if (rank == null || points == null) {
			return null;
		}
		String icon = RankIcons.iconName(rank);
		int index = -1;
		for (int i = 0; i < STEPS.length; i++) {
			if (STEPS[i].icon().equals(icon)) {
				index = i;
				break;
			}
		}
		// Выше ТОП-1 расти некуда.
		if (index < 0 || index >= STEPS.length - 1) {
			return null;
		}

		long from = STEPS[index].points();
		long to = STEPS[index + 1].points();
		if (to <= from) {
			return null;
		}
		float fraction = (float) ((points - from) / (double) (to - from));
		fraction = Math.max(0.0F, Math.min(1.0F, fraction));
		return new Progress(to, Math.max(0L, to - points), fraction);
	}
}
