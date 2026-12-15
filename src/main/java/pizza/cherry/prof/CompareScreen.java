package pizza.cherry.prof;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/**
 * Сравнение двух профилей: две колонки, лучшее значение и разница подсвечены
 * цветом интерфейса. Данные берутся из памяти или с cherry.pizza, рейтинг и
 * звание — из ответа сервера на /stats, как в карточке профиля.
 */
public class CompareScreen extends Screen {
	private static final int PANEL_WIDTH = 520;
	private static final int PANEL_HEIGHT = 250;
	private static final int PADDING = 16;
	private static final int LEFT_COLUMN = 150;
	private static final int RIGHT_COLUMN = PANEL_WIDTH - 150;
	private static final int ROW_START_Y = 60;
	private static final int ROW_STEP = 13;
	private static final int DIVIDER_Y = 202;
	private static final int RETRY_WIDTH = 92;
	private static final int RETRY_HEIGHT = 16;
	private static final int RETRY_Y = 208;
	private static final int RANK_ICON_SIZE = 11;
	private static final int RANK_ICON_TEXTURE_SIZE = 16;

	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int LABEL_COLOR = 0xFF8C99A5;
	private static final int WARN_COLOR = 0xFFFF6B6B;
	private static final int HINT_COLOR = 0xFF55606B;

	private static final long WINDOW_FADE_MS = 380L;

	private final String firstName;
	private final String secondName;
	private final long openTimeMs = System.currentTimeMillis();
	private float windowAlpha = 1.0F;
	private float panelX;
	private float panelY;
	private float panelScale = 1.0F;

	private ProfileData left;
	private ProfileData right;
	private PlayerExtra leftExtra;
	private PlayerExtra rightExtra;
	private boolean leftExtraLoaded;
	private boolean rightExtraLoaded;
	private String leftError = "";
	private String rightError = "";
	private boolean secondRequested;
	private boolean secondForce;

	public CompareScreen(String firstName, String secondName) {
		super(Text.literal(Lang.get("cherryprof.compare.title")));
		this.firstName = firstName;
		this.secondName = secondName;
	}

	@Override
	protected void init() {
		CherryProfileClient.LOGGER.info("Сравнение {} и {}: окно создано", this.firstName, this.secondName);
		// Рейтинг и звание приходят только из ответа сервера на /stats.
		// Сервер отвечает по одной команде за раз, поэтому второй запрос идёт после первого.
		this.secondRequested = false;
		this.secondForce = false;
		ProfileStats.request(this.firstName);
		load(0);
		load(1);
		loadExtra(0);
		loadExtra(1);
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

	private void loadExtra(int side) {
		String nickname = side == 0 ? this.firstName : this.secondName;
		Optional<PlayerExtra> cached = ProfileCache.extra(nickname);
		if (cached != null) {
			assignExtra(side, cached.orElse(null));
			return;
		}
		Cm2Api.load(nickname,
				value -> MinecraftClient.getInstance().execute(() -> {
					ProfileCache.putExtra(nickname, value);
					if (MinecraftClient.getInstance().currentScreen != this) {
						return;
					}
					assignExtra(side, value);
				}),
				error -> CherryProfileClient.LOGGER.warn("Сравнение: cm2news не ответил для {} — {}",
						nickname, error));
	}

	private void assign(int side, ProfileData profile) {
		if (side == 0) {
			this.left = profile;
		} else {
			this.right = profile;
		}
	}

	private void assignExtra(int side, PlayerExtra extra) {
		if (side == 0) {
			this.leftExtra = extra;
			this.leftExtraLoaded = true;
		} else {
			this.rightExtra = extra;
			this.rightExtraLoaded = true;
		}
	}

	/** Повторная загрузка обеих колонок в обход памяти. */
	private void retry() {
		this.leftError = "";
		this.rightError = "";
		this.left = null;
		this.right = null;
		this.leftExtra = null;
		this.rightExtra = null;
		this.leftExtraLoaded = false;
		this.rightExtraLoaded = false;
		String first = this.firstName;
		String second = this.secondName;
		// Загружаем заново: те же методы, но без кэша профиля.
		ProfileStats.request(first, true);
		this.secondRequested = false;
		this.secondForce = true;
		loadFresh(0, first);
		loadFresh(1, second);
		loadExtra(0);
		loadExtra(1);
	}

	private void loadFresh(int side, String nickname) {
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

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		if (!this.secondRequested && !ProfileStats.isPending(this.firstName)) {
			this.secondRequested = true;
			ProfileStats.request(this.secondName, this.secondForce);
		}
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
		this.panelX = x;
		this.panelY = y;
		this.panelScale = scale;

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);

		renderCard(context, mouseX, mouseY, x, y, scale);

		String hint = Lang.get("cherryprof.common.close");
		text(context, hint, PANEL_WIDTH - PADDING - scaledWidth(hint, 1.0F), PANEL_HEIGHT - 16, 1.0F, HINT_COLOR);

		context.getMatrices().popMatrix();
	}

	private void renderCard(DrawContext context, int mouseX, int mouseY, float panelX, float panelY, float scale) {
		context.fill(2, 2, PANEL_WIDTH + 2, PANEL_HEIGHT + 2, bg(0x66000000));
		context.fill(0, 0, PANEL_WIDTH, PANEL_HEIGHT, bg(ProfileConfig.get().shade(0.45F, 0.11F)));
		context.fill(0, 0, PANEL_WIDTH, 28, bg(ProfileConfig.get().shade(0.55F, 0.075F)));
		border(context, 0, 0, PANEL_WIDTH, PANEL_HEIGHT, bg(ProfileConfig.get().shade(0.35F, 0.18F)));

		text(context, Lang.get("cherryprof.compare.title"), PADDING, 11, 1.0F, LABEL_COLOR);
		String brand = Lang.get("cherryprof.profile.brand");
		text(context, brand, PANEL_WIDTH - PADDING - scaledWidth(brand, 1.0F), 11, 1.0F, accent());
		context.fill(PADDING, 28, PANEL_WIDTH - PADDING, 29, bg(ProfileConfig.get().shade(0.40F, 0.11F)));

		// Имена игроков по колонкам со значком звания.
		renderName(context, this.firstName, this.firstName, true, 36);
		renderName(context, this.secondName, this.secondName, false, 36);

		List<Row> rows = rows();
		int rowY = ROW_START_Y;
		for (Row row : rows) {
			text(context, Lang.get(row.key()), PANEL_WIDTH / 2 - scaledWidth(Lang.get(row.key()), 1.0F) / 2,
					rowY, 1.0F, LABEL_COLOR);

			int leftColor = color(row, true);
			int rightColor = color(row, false);

			String leftText = fit(row.leftText(), LEFT_COLUMN - PADDING, 1.0F);
			String rightText = fit(row.rightText(), PANEL_WIDTH - PADDING - RIGHT_COLUMN, 1.0F);
			text(context, leftText, LEFT_COLUMN - scaledWidth(leftText, 1.0F), rowY, 1.0F, leftColor);
			text(context, rightText, RIGHT_COLUMN, rowY, 1.0F, rightColor);
			rowY += ROW_STEP;
		}

		context.fill(PADDING, DIVIDER_Y, PANEL_WIDTH - PADDING, DIVIDER_Y + 1,
				bg(ProfileConfig.get().shade(0.40F, 0.11F)));

		boolean failed = (this.left == null && !this.leftError.isEmpty())
				|| (this.right == null && !this.rightError.isEmpty());
		if (failed) {
			int bx = PANEL_WIDTH / 2 - RETRY_WIDTH / 2;
			boolean hovered = inside((mouseX - panelX) / scale, (mouseY - panelY) / scale,
					bx, RETRY_Y, RETRY_WIDTH, RETRY_HEIGHT);
			context.fill(bx, RETRY_Y, bx + RETRY_WIDTH, RETRY_Y + RETRY_HEIGHT,
					bg(ProfileConfig.get().shade(0.40F, 0.16F)));
			border(context, bx, RETRY_Y, RETRY_WIDTH, RETRY_HEIGHT, bg(hovered ? accent() : borderColor()));
			text(context, Lang.get("cherryprof.profile.retry"),
					bx + (RETRY_WIDTH - scaledWidth(Lang.get("cherryprof.profile.retry"), 1.0F)) / 2,
					RETRY_Y + 4, 1.0F, hovered ? accent() : TEXT_COLOR);

			String error = !this.leftError.isEmpty() ? this.leftError : this.rightError;
			centeredText(context, error, PANEL_WIDTH / 2, 230, 1.0F, WARN_COLOR);
		}
	}

	/** Ник игрока и его значок звания. */
	private void renderName(DrawContext context, String nickname, String requested, boolean leftSide, int y) {
		String name = fit(nickname, 170, 1.5F);
		int nameWidth = scaledWidth(name, 1.5F);
		Identifier icon = RankIcons.icon(ProfileStats.rank(requested));
		if (leftSide) {
			int iconX = LEFT_COLUMN - nameWidth - RANK_ICON_SIZE - 3;
			context.drawTexture(RenderPipelines.GUI_TEXTURED, icon, iconX, y - 1, 0.0F, 0.0F,
					RANK_ICON_SIZE, RANK_ICON_SIZE, RANK_ICON_TEXTURE_SIZE, RANK_ICON_TEXTURE_SIZE,
					RANK_ICON_TEXTURE_SIZE, RANK_ICON_TEXTURE_SIZE, withAlpha(0xFFFFFFFF, this.windowAlpha));
			text(context, name, LEFT_COLUMN - nameWidth, y, 1.5F, accent());
		} else {
			context.drawTexture(RenderPipelines.GUI_TEXTURED, icon, RIGHT_COLUMN, y - 1, 0.0F, 0.0F,
					RANK_ICON_SIZE, RANK_ICON_SIZE, RANK_ICON_TEXTURE_SIZE, RANK_ICON_TEXTURE_SIZE,
					RANK_ICON_TEXTURE_SIZE, RANK_ICON_TEXTURE_SIZE, withAlpha(0xFFFFFFFF, this.windowAlpha));
			text(context, name, RIGHT_COLUMN + RANK_ICON_SIZE + 3, y, 1.5F, accent());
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
					row("cherryprof.compare.kd", false, loading, loading),
					row("cherryprof.compare.mmr", false, loading, loading),
					row("cherryprof.compare.rank", false, loading, loading),
					row("cherryprof.compare.accuracy", false, loading, loading),
					row("cherryprof.compare.kills", false, loading, loading),
					row("cherryprof.compare.deaths", true, loading, loading),
					row("cherryprof.compare.matches", false, loading, loading),
					row("cherryprof.compare.playtime", false, loading, loading),
					row("cherryprof.compare.damage", false, loading, loading),
					row("cherryprof.compare.clan", false, loading, loading),
					row("cherryprof.compare.country", false, loading, loading));
		}

		ProfileData l = this.left;
		ProfileData r = this.right;
		long leftRating = ratingValue(this.firstName, l);
		long rightRating = ratingValue(this.secondName, r);
		Long leftMatches = ProfileStats.matches(this.firstName);
		Long rightMatches = ProfileStats.matches(this.secondName);

		String[] kd = withDelta(l.kd(), r.kd(), false, kd(l), kd(r), "+%.2f");
		String[] mmr = withDelta(leftRating, rightRating, false,
				ProfileStats.displayRating(this.firstName, l.mmr()),
				ProfileStats.displayRating(this.secondName, r.mmr()), "+%,d");
		String[] accuracy = withDelta(l.accuracyPercent(), r.accuracyPercent(), false,
				percent(l), percent(r), "+%.1f %%");
		String[] kills = withDelta(l.kills(), r.kills(), false,
				formatCount(l.kills()), formatCount(r.kills()), "+%,d");
		String[] deaths = withDelta(l.deaths(), r.deaths(), true,
				formatCount(l.deaths()), formatCount(r.deaths()), "+%,d");
		String[] playtime = withDelta(l.playtimeMinutes(), r.playtimeMinutes(), false,
				playtime(l), playtime(r), "+%,d");
		String[] damage = withDelta(l.damage(), r.damage(), false,
				formatCount(l.damage()), formatCount(r.damage()), "+%,d");

		long leftMatchValue = leftMatches == null ? -1L : leftMatches;
		long rightMatchValue = rightMatches == null ? -1L : rightMatches;
		String leftMatchText = leftMatches == null ? "—" : formatCount(leftMatches);
		String rightMatchText = rightMatches == null ? "—" : formatCount(rightMatches);
		String[] matches = leftMatchValue < 0 || rightMatchValue < 0
				? new String[] {leftMatchText, rightMatchText}
				: withDelta(leftMatchValue, rightMatchValue, false, leftMatchText, rightMatchText, "+%,d");

		return List.of(
				new Row("cherryprof.compare.kd", l.kd(), r.kd(), false, kd[0], kd[1]),
				new Row("cherryprof.compare.mmr", leftRating, rightRating, false, mmr[0], mmr[1]),
				new Row("cherryprof.compare.rank", 0, 0, false,
						rankText(this.firstName), rankText(this.secondName)),
				new Row("cherryprof.compare.accuracy", l.accuracyPercent(), r.accuracyPercent(),
						false, accuracy[0], accuracy[1]),
				new Row("cherryprof.compare.kills", l.kills(), r.kills(), false, kills[0], kills[1]),
				new Row("cherryprof.compare.deaths", l.deaths(), r.deaths(), true, deaths[0], deaths[1]),
				new Row("cherryprof.compare.matches", leftMatchValue, rightMatchValue, false,
						matches[0], matches[1]),
				new Row("cherryprof.compare.playtime", l.playtimeMinutes(), r.playtimeMinutes(),
						false, playtime[0], playtime[1]),
				new Row("cherryprof.compare.damage", l.damage(), r.damage(), false, damage[0], damage[1]),
				new Row("cherryprof.compare.clan", 0, 0, false,
						clanText(this.leftExtra), clanText(this.rightExtra)),
				new Row("cherryprof.compare.country", 0, 0, false,
						countryText(this.leftExtra), countryText(this.rightExtra)));
	}

	private static Row row(String key, boolean lowerIsBetter, String leftText, String rightText) {
		return new Row(key, 0, 0, lowerIsBetter, leftText, rightText);
	}

	/** Рейтинг для сравнения: серверный из /stats, иначе сайтовый. */
	private static long ratingValue(String nickname, ProfileData data) {
		Long points = ProfileStats.points(nickname);
		return points == null ? data.mmr() : points;
	}

	private static String rankText(String nickname) {
		String rank = ProfileStats.rank(nickname);
		return rank == null ? "—" : rank;
	}

	private static String clanText(PlayerExtra extra) {
		if (extra == null) {
			return "—";
		}
		return extra.hasClan() ? extra.clanText() : Lang.get("cherryprof.profile.noClan");
	}

	private static String countryText(PlayerExtra extra) {
		if (extra == null) {
			return "—";
		}
		return extra.countryCode() == null ? "—" : extra.countryCode();
	}

	/** Добавляет разницу к лучшему значению: «1.23 (+0.35)». */
	private static String[] withDelta(double left, double right, boolean lowerIsBetter,
			String leftText, String rightText, String format) {
		if (left == right) {
			return new String[] {leftText, rightText};
		}
		boolean leftBetter = lowerIsBetter ? left < right : left > right;
		double delta = Math.abs(left - right);
		String text;
		if (format.indexOf('d') >= 0) {
			text = String.format(Locale.ROOT, format, (long) delta).replace(',', ' ');
		} else {
			text = String.format(Locale.ROOT, format, delta).replace(',', ' ');
		}
		return leftBetter ? new String[] {leftText + " (" + text + ")", rightText}
				: new String[] {leftText, rightText + " (" + text + ")"};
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

	private int borderColor() {
		return ProfileConfig.get().shade(0.35F, 0.18F);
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

	private void centeredText(DrawContext context, String text, int centerX, int y, float scale, int color) {
		text(context, text, centerX - scaledWidth(text, scale) / 2, y, scale, color);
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

	private static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		double mouseX = (click.x() - this.panelX) / this.panelScale;
		double mouseY = (click.y() - this.panelY) / this.panelScale;
		boolean failed = (this.left == null && !this.leftError.isEmpty())
				|| (this.right == null && !this.rightError.isEmpty());
		if (click.button() == 0 && failed
				&& inside(mouseX, mouseY, PANEL_WIDTH / 2 - RETRY_WIDTH / 2, RETRY_Y, RETRY_WIDTH, RETRY_HEIGHT)) {
			playClick();
			CherryProfileClient.LOGGER.info("Сравнение {} и {}: повторная загрузка", this.firstName, this.secondName);
			retry();
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	private void playClick() {
		if (!ProfileConfig.get().sound()) {
			return;
		}
		MinecraftClient.getInstance().getSoundManager()
				.play(PositionedSoundInstance.ui(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
	}

	@Override
	public void close() {
		CherryProfileClient.LOGGER.info("Сравнение {} и {}: окно закрыто", this.firstName, this.secondName);
		ProfileStats.releaseScreen(this);
		super.close();
	}
}
