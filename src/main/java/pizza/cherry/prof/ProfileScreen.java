package pizza.cherry.prof;

import java.io.ByteArrayInputStream;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

/**
 * Окно профиля в виде карточки игрока, как на HLTV: фото и PRIME слева,
 * дуга с K/D, крупные цифры справа, клан и страна — нижней строкой.
 */
public class ProfileScreen extends Screen {
	private static final int PANEL_WIDTH = 520;
	private static final int PANEL_HEIGHT = 200;
	private static final int LEFT_WIDTH = 140;
	private static final int PADDING = 16;

	// Левая колонка: фото, плашка PRIME и имена.
	private static final int AVATAR_SIZE = 110;
	private static final int AVATAR_X = 15;
	private static final int AVATAR_Y = 12;
	private static final int PRIME_Y = 126;
	private static final int TOP_NAME_Y = 143;
	private static final int BOTTOM_NAME_Y = 163;
	private static final int REGISTERED_Y = 176;

	// Нижняя строка правой колонки: клан и страна.
	private static final int EXTRA_Y = 168;

	// Правая колонка: дуга и сетка цифр.
	private static final int CONTENT_LEFT = LEFT_WIDTH + 12;
	private static final int CONTENT_RIGHT = PANEL_WIDTH - PADDING;
	private static final int ARC_CENTER_X = (CONTENT_LEFT + CONTENT_RIGHT) / 2;
	private static final int ARC_CENTER_Y = 74;
	private static final int ARC_RADIUS = 38;
	private static final int ARC_THICKNESS = 7;
	private static final int KD_Y = 64;
	private static final int KD_LABEL_Y = 88;
	private static final int GRID_TOP = 124;
	private static final int CELL_GAP = 121;
	private static final int CELL_WIDTH = 103;

	private static final int BG_LEFT = 0xFF0B1015;
	private static final int BG_RIGHT = 0xFF0E151A;
	private static final int BORDER = 0xFF22303A;
	private static final int DIVIDER = 0xFF1C2830;
	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int LABEL_COLOR = 0xFF8C99A5;
	private static final int KILL_COLOR = 0xFFE3B341;
	private static final int DEATH_COLOR = 0xFF5AA9E6;
	private static final int GOOD_COLOR = 0xFF3FCB7E;
	private static final int TRACK_COLOR = 0xFF1C2830;
	private static final int WARN_COLOR = 0xFFFF6B6B;
	private static final int HINT_COLOR = 0xFF55606B;

	// Анимация: окно проявляется и чуть выезжает, строки появляются по очереди,
	// цифры плавно досчитываются от нуля.
	private static final long WINDOW_FADE_MS = 380L;
	private static final long CONTENT_FADE_MS = 320L;
	private static final long COUNT_MS = 850L;
	private static final long STAGGER_MS = 70L;

	private static final AtomicInteger TEXTURE_COUNTER = new AtomicInteger();

	private final String requestedName;
	private final long openTimeMs = System.currentTimeMillis();
	private long readyTimeMs = -1L;
	private float windowAlpha = 1.0F;

	private State state = State.LOADING;
	private boolean startedLoading;
	private boolean avatarRequested;

	private ProfileData data;
	private PlayerExtra extra;
	private String errorMessage = "";

	private Identifier avatarId;
	private int avatarWidth;
	private int avatarHeight;

	private enum State {
		LOADING,
		READY,
		ERROR
	}

	public ProfileScreen(String nickname) {
		super(Text.literal("Профиль " + nickname));
		this.requestedName = nickname;
	}

	@Override
	protected void init() {
		CherryProfileClient.LOGGER.info("Профиль {}: окно создано ({}x{})", this.requestedName, this.width, this.height);
		if (!this.startedLoading) {
			this.startedLoading = true;
			startLoading();
		}
	}

	private void startLoading() {
		CherryProfileClient.LOGGER.info("Профиль {}: начинаю загрузку с cherry.pizza", this.requestedName);
		ProfileApi.load(this.requestedName,
				profile -> MinecraftClient.getInstance().execute(() -> {
					if (MinecraftClient.getInstance().currentScreen != this) {
						CherryProfileClient.LOGGER.info("Профиль {}: окно уже закрыто, данные отброшены",
								this.requestedName);
						return;
					}
					this.data = profile;
					this.state = State.READY;
					this.readyTimeMs = System.currentTimeMillis();
					CherryProfileClient.LOGGER.info(
							"Профиль {}: загружен — верхний ник '{}', нижний ник '{}', kill {}, death {}, playtime {} мин, регистрация {}, аватар {}",
							this.requestedName, profile.topName(), profile.bottomName(), profile.kills(),
							profile.deaths(), profile.playtimeMinutes(), profile.registeredDateText(),
							profile.avatarUrl() == null ? "нет" : profile.avatarUrl());
					requestAvatar(profile.avatarUrl());
					loadExtra();
				}),
				error -> MinecraftClient.getInstance().execute(() -> {
					CherryProfileClient.LOGGER.warn("Профиль {}: ошибка загрузки — {}", this.requestedName, error);
					if (MinecraftClient.getInstance().currentScreen != this) {
						return;
					}
					this.errorMessage = error;
					this.state = State.ERROR;
				}));
	}

	/** Клан и страна приходят с другого сайта — грузим их отдельно, чтобы не тормозить окно. */
	private void loadExtra() {
		Cm2Api.load(this.requestedName,
				value -> MinecraftClient.getInstance().execute(() -> {
					if (MinecraftClient.getInstance().currentScreen != this) {
						return;
					}
					this.extra = value;
					if (value == null) {
						CherryProfileClient.LOGGER.info("Профиль {}: на cm2news профиля нет, клан и страна не показаны",
								this.requestedName);
					} else {
						CherryProfileClient.LOGGER.info("Профиль {}: cm2news — клан '{}', роль в клане '{}', страна '{}', роль '{}'",
								this.requestedName, value.clanName(), value.clanRole(), value.country(), value.role());
					}
				}),
				error -> CherryProfileClient.LOGGER.warn("Профиль {}: cm2news не ответил — {}",
						this.requestedName, error));
	}

	private void requestAvatar(String url) {
		if (this.avatarRequested) {
			return;
		}
		this.avatarRequested = true;

		if (url == null) {
			CherryProfileClient.LOGGER.warn("Профиль {}: у аккаунта нет mailSha256, аватар не загружаю",
					this.requestedName);
			return;
		}

		ProfileApi.loadImage(url,
				bytes -> MinecraftClient.getInstance().execute(() -> applyAvatar(bytes)),
				error -> CherryProfileClient.LOGGER.warn("Профиль {}: аватар не загружен — {}",
						this.requestedName, error));
	}

	private void applyAvatar(byte[] bytes) {
		try {
			NativeImage image = NativeImage.read(new ByteArrayInputStream(bytes));
			if (image == null) {
				CherryProfileClient.LOGGER.warn("Профиль {}: сайт вернул файл, который не читается как PNG",
						this.requestedName);
				return;
			}

			int imageWidth = image.getWidth();
			int imageHeight = image.getHeight();
			if (imageWidth <= 0 || imageHeight <= 0) {
				CherryProfileClient.LOGGER.warn("Профиль {}: пустое изображение ({}x{})",
						this.requestedName, imageWidth, imageHeight);
				image.close();
				return;
			}

			if (this.avatarId != null) {
				MinecraftClient.getInstance().getTextureManager().destroyTexture(this.avatarId);
				this.avatarId = null;
			}

			Identifier id = Identifier.of(CherryProfileClient.MOD_ID, "avatar/" + TEXTURE_COUNTER.incrementAndGet());
			MinecraftClient.getInstance().getTextureManager()
					.registerTexture(id, new NativeImageBackedTexture(() -> "cherryprof-avatar", image));

			this.avatarWidth = imageWidth;
			this.avatarHeight = imageHeight;
			this.avatarId = id;
			CherryProfileClient.LOGGER.info("Профиль {}: аватар готов ({}x{}, {} байт)",
					this.requestedName, imageWidth, imageHeight, bytes.length);
		} catch (Exception e) {
			CherryProfileClient.LOGGER.warn("Не удалось подготовить аватар профиля", e);
		}
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		long now = System.currentTimeMillis();

		// Плавное появление: затемнение и карточка проявляются, карточка чуть выезжает снизу.
		float fade = easeOutCubic(MathHelper.clamp(
				(now - this.openTimeMs) / (float) WINDOW_FADE_MS, 0.0F, 1.0F));
		this.windowAlpha = fade;

		context.fill(0, 0, this.width, this.height, withAlpha(0x99000000, fade));

		int slide = Math.round((1.0F - fade) * 10.0F);
		int x = (this.width - PANEL_WIDTH) / 2;
		int y = (this.height - PANEL_HEIGHT) / 2 + slide;

		renderCard(context, x, y);

		switch (this.state) {
			case LOADING -> renderLoading(context, x, y);
			case ERROR -> renderError(context, x, y);
			case READY -> renderProfile(context, x, y, now);
		}

		String hint = "Esc — закрыть";
		text(context, hint, x + CONTENT_RIGHT - scaledWidth(hint, 1.0F), y + 184, 1.0F, HINT_COLOR);
	}

	private void renderCard(DrawContext context, int x, int y) {
		// Тень, фон и рамка карточки.
		context.fill(x + 2, y + 2, x + PANEL_WIDTH + 2, y + PANEL_HEIGHT + 2, a(0x66000000));
		context.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, a(BG_RIGHT));
		context.fill(x, y, x + LEFT_WIDTH, y + PANEL_HEIGHT, a(BG_LEFT));

		context.fill(x, y, x + PANEL_WIDTH, y + 1, a(BORDER));
		context.fill(x, y + PANEL_HEIGHT - 1, x + PANEL_WIDTH, y + PANEL_HEIGHT, a(BORDER));
		context.fill(x, y, x + 1, y + PANEL_HEIGHT, a(BORDER));
		context.fill(x + PANEL_WIDTH - 1, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, a(BORDER));
		context.fill(x + LEFT_WIDTH, y, x + LEFT_WIDTH + 1, y + PANEL_HEIGHT, a(DIVIDER));

		// Верхняя строка правой колонки.
		text(context, "ПРОФИЛЬ ИГРОКА", x + CONTENT_LEFT, y + 12, 1.0F, LABEL_COLOR);
		String brand = "CHERRY.PIZZA";
		text(context, brand, x + CONTENT_RIGHT - scaledWidth(brand, 1.0F), y + 12, 1.0F, KILL_COLOR);
		context.fill(x + CONTENT_LEFT, y + 26, x + CONTENT_RIGHT, y + 27, a(DIVIDER));
	}

	private void renderLoading(DrawContext context, int x, int y) {
		String line = "Загрузка профиля " + this.requestedName + "…";
		centeredText(context, line, x + PANEL_WIDTH / 2, y + PANEL_HEIGHT / 2 - 4, 1.0F, LABEL_COLOR);
	}

	private void renderError(DrawContext context, int x, int y) {
		String title = "Не удалось открыть профиль";
		centeredText(context, title, x + PANEL_WIDTH / 2, y + PANEL_HEIGHT / 2 - 24, 1.0F, WARN_COLOR);
		centeredText(context, this.errorMessage, x + PANEL_WIDTH / 2, y + PANEL_HEIGHT / 2 - 4, 1.0F, LABEL_COLOR);
		centeredText(context, "/profile <nickname>", x + PANEL_WIDTH / 2, y + PANEL_HEIGHT / 2 + 18, 1.0F, HINT_COLOR);
	}

	private void renderProfile(DrawContext context, int x, int y, long now) {
		renderAvatar(context, x, y, contentAlpha(now, 0));
		renderNames(context, x, y, now);
		renderRating(context, x, y, now);
		renderStats(context, x, y, now);
		renderExtra(context, x, y, contentAlpha(now, 4));
	}

	private void renderAvatar(DrawContext context, int x, int y, float alpha) {
		int boxX = x + AVATAR_X;
		int boxY = y + AVATAR_Y;

		context.fill(boxX - 1, boxY - 1, boxX + AVATAR_SIZE + 1, boxY + AVATAR_SIZE + 1, withAlpha(DIVIDER, alpha));

		if (this.avatarId != null && this.avatarWidth > 0 && this.avatarHeight > 0) {
			// Кроп по центру, чтобы фото осталось квадратным.
			int sourceSize = Math.min(this.avatarWidth, this.avatarHeight);
			float sourceU = (this.avatarWidth - sourceSize) / 2.0F;
			float sourceV = (this.avatarHeight - sourceSize) / 2.0F;

			context.drawTexture(RenderPipelines.GUI_TEXTURED, this.avatarId, boxX, boxY, sourceU, sourceV,
					AVATAR_SIZE, AVATAR_SIZE, sourceSize, sourceSize,
					this.avatarWidth, this.avatarHeight, withAlpha(0xFFFFFFFF, alpha));
		} else {
			centeredText(context, "фото…", boxX + AVATAR_SIZE / 2, boxY + AVATAR_SIZE / 2 - 4, 1.0F, HINT_COLOR, alpha);
		}
	}

	private void renderNames(DrawContext context, int x, int y, long now) {
		int centerX = x + LEFT_WIDTH / 2;
		float alpha = contentAlpha(now, 1);

		// Плашка PRIME прямо под фотографией.
		if (this.data.prime()) {
			String label = "PRIME";
			int chipWidth = this.textRenderer.getWidth(label) + 10;
			int chipX = centerX - chipWidth / 2;
			context.fill(chipX, y + PRIME_Y, chipX + chipWidth, y + PRIME_Y + 13, withAlpha(0xFF2B2210, alpha));
			context.fill(chipX, y + PRIME_Y + 12, chipX + chipWidth, y + PRIME_Y + 13, withAlpha(KILL_COLOR, alpha));
			centeredText(context, label, centerX, y + PRIME_Y + 3, 1.0F, KILL_COLOR, alpha);
		}

		String top = fit(this.data.topName(), LEFT_WIDTH - 14, 2.0F);
		centeredText(context, top, centerX, y + TOP_NAME_Y, 2.0F, TEXT_COLOR, alpha);

		String bottom = fit(this.data.bottomName(), LEFT_WIDTH - 14, 1.0F);
		centeredText(context, bottom, centerX, y + BOTTOM_NAME_Y, 1.0F, LABEL_COLOR, alpha);

		centeredText(context, "с " + this.data.registeredDateText(), centerX, y + REGISTERED_Y, 1.0F, LABEL_COLOR, alpha);
	}

	/** Клан и страна — отдельная строка внизу правой колонки, не под ником. */
	private void renderExtra(DrawContext context, int x, int y, float alpha) {
		int rowY = y + EXTRA_Y;

		if (this.extra == null) {
			text(context, "клан и страна не найдены", x + CONTENT_LEFT, rowY, 1.0F, HINT_COLOR, alpha);
			return;
		}

		int cursor = x + CONTENT_LEFT;
		String country = this.extra.countryCode();
		if (country != null) {
			int chipWidth = this.textRenderer.getWidth(country) + 7;
			context.fill(cursor, rowY - 2, cursor + chipWidth, rowY + 11, withAlpha(0xFF1B2733, alpha));
			text(context, country, cursor + 3, rowY, 1.0F, 0xFFB9C6D2, alpha);
			cursor += chipWidth + 6;
		}

		String clan = fit(this.extra.clanText(), Math.max(24, x + CONTENT_RIGHT - cursor), 1.0F);
		text(context, clan, cursor, rowY, 1.0F, this.extra.hasClan() ? KILL_COLOR : HINT_COLOR, alpha);
	}

	private void renderRating(DrawContext context, int x, int y, long now) {
		int centerX = x + ARC_CENTER_X;
		int centerY = y + ARC_CENTER_Y;
		float alpha = contentAlpha(now, 2);
		float count = countProgress(now);

		// Полная дуга — фон, зелёная часть — доля K/D от 2.0. Дуга тоже заполняется плавно.
		arc(context, centerX, centerY, ARC_RADIUS, ARC_THICKNESS, 360.0F, TRACK_COLOR, alpha);
		float fraction = (float) Math.max(0.04, Math.min(1.0, this.data.kd() * count / 2.0));
		arc(context, centerX, centerY, ARC_RADIUS, ARC_THICKNESS, 180.0F + 180.0F * fraction, GOOD_COLOR, alpha);

		String kd = String.format(Locale.ROOT, "%.2f", this.data.kd() * count);
		centeredText(context, kd, centerX, y + KD_Y, 2.5F, TEXT_COLOR, alpha);
		centeredText(context, "K/D", centerX, y + KD_LABEL_Y, 1.0F, LABEL_COLOR, alpha);

		// По краям дуги — убийства и смерти.
		String kills = Long.toString(Math.round(this.data.kills() * count));
		text(context, kills, x + CONTENT_LEFT, y + 50, 1.5F, KILL_COLOR, alpha);
		text(context, "УБИЙСТВА", x + CONTENT_LEFT, y + 70, 1.0F, LABEL_COLOR, alpha);

		String deaths = Long.toString(Math.round(this.data.deaths() * count));
		text(context, deaths, x + CONTENT_RIGHT - scaledWidth(deaths, 1.5F), y + 50, 1.5F, DEATH_COLOR, alpha);
		text(context, "СМЕРТИ", x + CONTENT_RIGHT - scaledWidth("СМЕРТИ", 1.0F), y + 70, 1.0F, LABEL_COLOR, alpha);

		context.fill(x + CONTENT_LEFT, y + 112, x + CONTENT_RIGHT, y + 113, withAlpha(DIVIDER, alpha));
	}

	private void renderStats(DrawContext context, int x, int y, long now) {
		float alpha = contentAlpha(now, 3);
		float count = countProgress(now);

		cell(context, x + CONTENT_LEFT, y + GRID_TOP,
				Long.toString(Math.round(this.data.shots() * count)), "ВЫСТРЕЛЫ", KILL_COLOR, alpha);
		cell(context, x + CONTENT_LEFT + CELL_GAP, y + GRID_TOP,
				Long.toString(Math.round(this.data.damage() * count)), "УРОН", DEATH_COLOR, alpha);
		cell(context, x + CONTENT_LEFT + CELL_GAP * 2, y + GRID_TOP,
				String.format(Locale.ROOT, "%.1f ч", this.data.playtimeHours() * count), "ЧАСЫ В ИГРЕ", GOOD_COLOR, alpha);
	}

	private void cell(DrawContext context, int x, int y, String value, String label, int color, float alpha) {
		text(context, value, x, y, 2.0F, TEXT_COLOR, alpha);
		text(context, label, x, y + 22, 1.0F, color, alpha);
		context.fill(x, y + 34, x + CELL_WIDTH, y + 36, withAlpha(color & 0x66FFFFFF, alpha));
	}

	/**
	 * Дуга в верхней половине круга: от 180° слева до toDegrees по часовой стрелке.
	 * Рисуется сплошными полосами по строкам, поэтому нет дырок и «лесенки» на краях.
	 */
	private void arc(DrawContext context, int centerX, int centerY, int radius, int thickness,
			float toDegrees, int color, float alpha) {
		int innerRadius = Math.max(0, radius - thickness);
		boolean full = toDegrees >= 359.5F;
		double tanEnd = full ? 0.0 : Math.tan(Math.toRadians(toDegrees));
		int fillColor = withAlpha(color, alpha);

		for (int offsetY = -radius; offsetY <= 0; offsetY++) {
			double rowOffset = offsetY;
			double outerSquared = (double) radius * radius - rowOffset * rowOffset;
			int outerHalf = (int) Math.floor(Math.sqrt(Math.max(0.0, outerSquared))) + 1;
			int left = centerX - outerHalf;
			int right = centerX + outerHalf;

			if (!full) {
				// Точка, где луч под toDegrees пересекает эту строку.
				right = Math.min(right, centerX + (int) Math.floor(rowOffset / tanEnd));
			}
			if (left > right) {
				continue;
			}

			int rowY = centerY + offsetY;
			if (innerRadius > 0 && Math.abs(rowOffset) < innerRadius) {
				double innerSquared = (double) innerRadius * innerRadius - rowOffset * rowOffset;
				int innerHalf = (int) Math.floor(Math.sqrt(Math.max(0.0, innerSquared)));
				int leftEnd = Math.min(right, centerX - innerHalf);
				if (left <= leftEnd) {
					context.fill(left, rowY, leftEnd, rowY + 1, fillColor);
				}
				int rightStart = Math.max(left, centerX + innerHalf);
				if (rightStart <= right) {
					context.fill(rightStart, rowY, right, rowY + 1, fillColor);
				}
			} else {
				context.fill(left, rowY, right, rowY + 1, fillColor);
			}
		}
	}

	private void text(DrawContext context, String text, int x, int y, float scale, int color) {
		text(context, text, x, y, scale, color, this.windowAlpha);
	}

	private void text(DrawContext context, String text, int x, int y, float scale, int color, float alpha) {
		context.getMatrices().pushMatrix();
		context.getMatrices().translate(x, y);
		context.getMatrices().scale(scale, scale);
		context.drawTextWithShadow(this.textRenderer, text, 0, 0, withAlpha(color, alpha));
		context.getMatrices().popMatrix();
	}

	private void centeredText(DrawContext context, String text, int centerX, int y, float scale, int color) {
		centeredText(context, text, centerX, y, scale, color, this.windowAlpha);
	}

	private void centeredText(DrawContext context, String text, int centerX, int y, float scale, int color,
			float alpha) {
		text(context, text, centerX - scaledWidth(text, scale) / 2, y, scale, color, alpha);
	}

	private int scaledWidth(String text, float scale) {
		return Math.round(this.textRenderer.getWidth(text) * scale);
	}

	/** Обрезает текст, чтобы он влез в колонку. */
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

	/** Прогресс досчёта цифр после загрузки данных. */
	private float countProgress(long now) {
		if (this.readyTimeMs < 0L) {
			return 0.0F;
		}
		return easeOutCubic(MathHelper.clamp(
				(now - this.readyTimeMs) / (float) COUNT_MS, 0.0F, 1.0F));
	}

	/** Появление отдельных строк с небольшой задержкой друг за другом. */
	private float contentAlpha(long now, int index) {
		if (this.readyTimeMs < 0L) {
			return 0.0F;
		}
		float progress = MathHelper.clamp(
				(now - this.readyTimeMs - index * STAGGER_MS) / (float) CONTENT_FADE_MS, 0.0F, 1.0F);
		return easeOutCubic(progress);
	}

	private static float easeOutCubic(float t) {
		float inverse = 1.0F - t;
		return 1.0F - inverse * inverse * inverse;
	}

	private int a(int color) {
		return withAlpha(color, this.windowAlpha);
	}

	private static int withAlpha(int color, float alpha) {
		int value = MathHelper.clamp((int) (((color >>> 24) & 0xFF) * alpha), 0, 255);
		return (value << 24) | (color & 0x00FFFFFF);
	}

	@Override
	public void close() {
		CherryProfileClient.LOGGER.info("Профиль {}: окно закрыто", this.requestedName);
		if (this.avatarId != null) {
			MinecraftClient.getInstance().getTextureManager().destroyTexture(this.avatarId);
			this.avatarId = null;
		}
		super.close();
	}
}
