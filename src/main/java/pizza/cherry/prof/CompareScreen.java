package pizza.cherry.prof;

import java.util.List;
import java.util.Locale;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

/**
 * Сравнение двух профилей: две колонки, лучшее значение подсвечено
 * цветом интерфейса. Данные берутся из памяти или с cherry.pizza.
 */
public class CompareScreen extends Screen {
	private static final int PANEL_WIDTH = 520;
	private static final int PANEL_HEIGHT = 230;
	private static final int PADDING = 16;
	private static final int LEFT_COLUMN = 150;
	private static final int RIGHT_COLUMN = PANEL_WIDTH - 150;

	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int LABEL_COLOR = 0xFF8C99A5;
	private static final int WARN_COLOR = 0xFFFF6B6B;
	private static final int HINT_COLOR = 0xFF55606B;

	private static final long WINDOW_FADE_MS = 380L;

	private final String firstName;
	private final String secondName;
	private final long openTimeMs = System.currentTimeMillis();
	private float windowAlpha = 1.0F;

	private ProfileData left;
	private ProfileData right;
	private String leftError = "";
	private String rightError = "";

	public CompareScreen(String firstName, String secondName) {
		super(Text.literal(Lang.get("cherryprof.compare.title")));
		this.firstName = firstName;
		this.secondName = secondName;
	}

	@Override
	protected void init() {
		CherryProfileClient.LOGGER.info("Сравнение {} и {}: окно создано", this.firstName, this.secondName);
		load(0);
		load(1);
	}

	private void load(int side) {
		String nickname = side == 0 ? this.firstName : this.secondName;

		ProfileData cached = ProfileCache.profile(nickname);
		if (cached != null) {
			assign(side, cached);
			return;
		}

		ProfileApi.load(nickname,
				profile -> MinecraftClient.getInstance().execute(() -> {
					ProfileCache.putProfile(nickname, profile);
					if (MinecraftClient.getInstance().currentScreen != this) {
						return;
					}
					assign(side, profile);
				}),
				error -> MinecraftClient.getInstance().execute(() -> {
					CherryProfileClient.LOGGER.warn("Сравнение: профиль {} не загружен — {}", nickname, error);
					if (MinecraftClient.getInstance().currentScreen != this) {
						return;
					}
					if (side == 0) {
						this.leftError = error;
					} else {
						this.rightError = error;
					}
				}));
	}

	private void assign(int side, ProfileData profile) {
		if (side == 0) {
			this.left = profile;
		} else {
			this.right = profile;
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		float fade = easeOutCubic(MathHelper.clamp(
				(System.currentTimeMillis() - this.openTimeMs) / (float) WINDOW_FADE_MS, 0.0F, 1.0F));
		this.windowAlpha = fade;

		context.fill(0, 0, this.width, this.height, withAlpha(0x99000000, fade));

		float scale = Math.min(1.0F, Math.min((this.height - 20) / (float) PANEL_HEIGHT,
				(this.width - 20) / (float) PANEL_WIDTH)) * ProfileConfig.get().uiScale();
		scale = Math.max(0.4F, scale);

		int slide = Math.round((1.0F - fade) * 10.0F);
		float x = (this.width - PANEL_WIDTH * scale) / 2.0F;
		float y = (this.height - PANEL_HEIGHT * scale) / 2.0F + slide;

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);

		renderCard(context);

		String hint = Lang.get("cherryprof.common.close");
		text(context, hint, PANEL_WIDTH - PADDING - scaledWidth(hint, 1.0F), PANEL_HEIGHT - 16, 1.0F, HINT_COLOR);

		context.getMatrices().popMatrix();
	}

	private void renderCard(DrawContext context) {
		context.fill(2, 2, PANEL_WIDTH + 2, PANEL_HEIGHT + 2, bg(0x66000000));
		context.fill(0, 0, PANEL_WIDTH, PANEL_HEIGHT, bg(ProfileConfig.get().shade(0.45F, 0.11F)));
		context.fill(0, 0, PANEL_WIDTH, 28, bg(ProfileConfig.get().shade(0.55F, 0.075F)));
		border(context, 0, 0, PANEL_WIDTH, PANEL_HEIGHT, bg(ProfileConfig.get().shade(0.35F, 0.18F)));

		text(context, Lang.get("cherryprof.compare.title"), PADDING, 11, 1.0F, LABEL_COLOR);
		String brand = Lang.get("cherryprof.profile.brand");
		text(context, brand, PANEL_WIDTH - PADDING - scaledWidth(brand, 1.0F), 11, 1.0F, accent());
		context.fill(PADDING, 28, PANEL_WIDTH - PADDING, 29, bg(ProfileConfig.get().shade(0.40F, 0.11F)));

		// Имена игроков по колонкам.
		String first = fit(this.firstName, 200, 1.5F);
		text(context, first, LEFT_COLUMN - scaledWidth(first, 1.5F), 38, 1.5F, accent());
		String second = fit(this.secondName, 200, 1.5F);
		text(context, second, RIGHT_COLUMN, 38, 1.5F, accent());

		List<Row> rows = rows();
		int rowY = 64;
		for (Row row : rows) {
			text(context, Lang.get(row.key()), PANEL_WIDTH / 2 - scaledWidth(Lang.get(row.key()), 1.0F) / 2,
					rowY, 1.0F, LABEL_COLOR);

			int leftColor = color(row, true);
			int rightColor = color(row, false);

			String leftText = row.leftText();
			String rightText = row.rightText();
			text(context, leftText, LEFT_COLUMN - scaledWidth(leftText, 1.0F), rowY, 1.0F, leftColor);
			text(context, rightText, RIGHT_COLUMN, rowY, 1.0F, rightColor);
			rowY += 20;
		}

		context.fill(PADDING, 200, PANEL_WIDTH - PADDING, 201, bg(ProfileConfig.get().shade(0.40F, 0.11F)));

		if (this.left == null && !this.leftError.isEmpty()) {
			text(context, this.leftError, LEFT_COLUMN - 60, 206, 1.0F, WARN_COLOR);
		}
		if (this.right == null && !this.rightError.isEmpty()) {
			text(context, this.rightError, RIGHT_COLUMN - 40, 206, 1.0F, WARN_COLOR);
		}
	}

	/** Строка сравнения: ключ надписи, числа для сравнения и готовый текст. */
	private record Row(String key, double leftValue, double rightValue, boolean lowerIsBetter,
			String leftText, String rightText) {
	}

	private List<Row> rows() {
		String loading = Lang.get("cherryprof.compare.loading");
		if (this.left == null || this.right == null) {
			return List.of(
					new Row("cherryprof.compare.kd", 0, 0, false, loading, loading),
					new Row("cherryprof.compare.mmr", 0, 0, false, loading, loading),
					new Row("cherryprof.compare.accuracy", 0, 0, false, loading, loading),
					new Row("cherryprof.compare.kills", 0, 0, false, loading, loading),
					new Row("cherryprof.compare.deaths", 0, 0, true, loading, loading),
					new Row("cherryprof.compare.playtime", 0, 0, false, loading, loading),
					new Row("cherryprof.compare.damage", 0, 0, false, loading, loading));
		}

		return List.of(
				new Row("cherryprof.compare.kd", this.left.kd(), this.right.kd(), false,
						kd(this.left), kd(this.right)),
				new Row("cherryprof.compare.mmr", this.left.mmr(), this.right.mmr(), false,
						formatCount(this.left.mmr()), formatCount(this.right.mmr())),
				new Row("cherryprof.compare.accuracy", this.left.accuracyPercent(), this.right.accuracyPercent(),
						false, percent(this.left), percent(this.right)),
				new Row("cherryprof.compare.kills", this.left.kills(), this.right.kills(), false,
						formatCount(this.left.kills()), formatCount(this.right.kills())),
				new Row("cherryprof.compare.deaths", this.left.deaths(), this.right.deaths(), true,
						formatCount(this.left.deaths()), formatCount(this.right.deaths())),
				new Row("cherryprof.compare.playtime", this.left.playtimeMinutes(), this.right.playtimeMinutes(),
						false, playtime(this.left), playtime(this.right)),
				new Row("cherryprof.compare.damage", this.left.damage(), this.right.damage(), false,
						formatCount(this.left.damage()), formatCount(this.right.damage())));
	}

	/** Лучшее значение получает цвет интерфейса, худшее — серый. */
	private int color(Row row, boolean leftSide) {
		if (this.left == null || this.right == null) {
			return HINT_COLOR;
		}
		if (row.leftValue() == row.rightValue()) {
			return TEXT_COLOR;
		}
		boolean leftBetter = row.lowerIsBetter()
				? row.leftValue() < row.rightValue()
				: row.leftValue() > row.rightValue();
		boolean better = leftSide == leftBetter;
		return better ? accent() : LABEL_COLOR;
	}

	private static String kd(ProfileData data) {
		return String.format(Locale.ROOT, "%.2f", data.kd());
	}

	private static String percent(ProfileData data) {
		return String.format(Locale.ROOT, "%.1f %%", data.accuracyPercent());
	}

	private static String playtime(ProfileData data) {
		if (data.playtimeMinutes() < 60) {
			return data.playtimeMinutes() + " мин";
		}
		return String.format(Locale.ROOT, "%.1f ч", data.playtimeMinutes() / 60.0);
	}

	private static String formatCount(long value) {
		return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
	}

	private int accent() {
		return ProfileConfig.get().accent();
	}

	private void border(DrawContext context, int x, int y, int width, int height, int color) {
		context.fill(x, y, x + width, y + 1, color);
		context.fill(x, y + height - 1, x + width, y + height, color);
		context.fill(x, y, x + 1, y + height, color);
		context.fill(x + width - 1, y, x + width, y + height, color);
	}

	private void text(DrawContext context, String text, int x, int y, float scale, int color) {
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);
		context.drawTextWithShadow(this.textRenderer, text, 0, 0, withAlpha(color, this.windowAlpha));
		context.getMatrices().popMatrix();
	}

	private int scaledWidth(String text, float scale) {
		TextRenderer renderer = this.textRenderer;
		return Math.round(renderer.getWidth(text) * scale);
	}

	private String fit(String text, int maxWidth, float scale) {
		TextRenderer renderer = this.textRenderer;
		if (renderer.getWidth(text) * scale <= maxWidth) {
			return text;
		}
		String ellipsis = "…";
		int limit = Math.round(maxWidth / scale) - renderer.getWidth(ellipsis);
		String cut = text;
		while (!cut.isEmpty() && renderer.getWidth(cut) > limit) {
			cut = cut.substring(0, cut.length() - 1);
		}
		return cut + ellipsis;
	}

	private static float easeOutCubic(float t) {
		float inverse = 1.0F - t;
		return 1.0F - inverse * inverse * inverse;
	}

	private int bg(int color) {
		return withAlpha(color, this.windowAlpha * ProfileConfig.get().opacity());
	}

	private static int withAlpha(int color, float alpha) {
		int value = MathHelper.clamp((int) (((color >>> 24) & 0xFF) * alpha), 0, 255);
		return (value << 24) | (color & 0x00FFFFFF);
	}

	@Override
	public void close() {
		CherryProfileClient.LOGGER.info("Сравнение {} и {}: окно закрыто", this.firstName, this.secondName);
		ProfileStats.releaseScreen(this);
		super.close();
	}
}
