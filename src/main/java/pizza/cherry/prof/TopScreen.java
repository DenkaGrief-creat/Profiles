package pizza.cherry.prof;

import java.util.List;
import java.util.Locale;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

/**
 * Окно таблицы лидеров cherry.pizza: убийства, смерти, время в игре и K/D.
 * Открывается командой {@code /top}.
 */
public class TopScreen extends Screen {
	private static final int PANEL_WIDTH = 340;
	private static final int PANEL_HEIGHT = 286;
	private static final int PADDING = 16;
	private static final int HEADER_HEIGHT = 28;
	private static final int TAB_Y = 34;
	private static final int TAB_HEIGHT = 16;
	private static final int TAB_GAP = 4;
	private static final int ROW_HEADER_Y = 58;
	private static final int ROW_START_Y = 68;
	private static final int ROW_STEP = 18;
	private static final int TOTAL_LIMIT = 1000;
	private static final int PAGE_SIZE = 10;

	private static final int RETRY_WIDTH = 92;
	private static final int RETRY_HEIGHT = 18;

	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int LABEL_COLOR = 0xFF8C99A5;
	private static final int WARN_COLOR = 0xFFFF6B6B;
	private static final int HINT_COLOR = 0xFF55606B;

	private static final long WINDOW_FADE_MS = 380L;

	private final long openTimeMs = System.currentTimeMillis();
	private float windowAlpha = 1.0F;

	private float panelX;
	private float panelY;
	private float panelScale = 1.0F;

	private TopApi.Category category;
	private List<TopApi.Entry> entries;
	private String errorMessage = "";
	private int pageIndex = 0;
	private int requestId = 0;

	public TopScreen() {
		this(TopApi.Category.KILLS);
	}

	public TopScreen(TopApi.Category category) {
		super(Text.literal(Lang.get(category.titleKey())));
		this.category = category;
	}

	@Override
	protected void init() {
		CherryProfileClient.LOGGER.info("Таблица лидеров: окно создано ({})", this.category.id());
		load();
	}

	private void load() {
		int currentRequest = ++this.requestId;
		this.entries = null;
		this.errorMessage = "";
		TopApi.Category requestedCategory = this.category;
		TopApi.load(requestedCategory, TOTAL_LIMIT,
				value -> MinecraftClient.getInstance().execute(() -> {
					if (MinecraftClient.getInstance().currentScreen != this || currentRequest != this.requestId) {
						return;
					}
					this.entries = value;
					this.pageIndex = 0;
					CherryProfileClient.LOGGER.info("Таблица лидеров загружена ({}), строк {}",
							requestedCategory.id(), value.size());
				}),
				error -> MinecraftClient.getInstance().execute(() -> {
					if (MinecraftClient.getInstance().currentScreen != this || currentRequest != this.requestId) {
						return;
					}
					this.errorMessage = error;
					CherryProfileClient.LOGGER.warn("Таблица лидеров не загружена ({}): {}",
							requestedCategory.id(), error);
				}));
	}

	private float uiScale() {
		float fit = Math.min(1.0F, Math.min((this.height - 20) / (float) PANEL_HEIGHT,
				(this.width - 20) / (float) PANEL_WIDTH));
		return Math.max(0.4F, fit);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		long now = System.currentTimeMillis();
		float fade = easeOutCubic(MathHelper.clamp((now - this.openTimeMs) / (float) WINDOW_FADE_MS, 0.0F, 1.0F));
		this.windowAlpha = fade;

		context.fill(0, 0, this.width, this.height, withAlpha(0x99000000, fade));

		float scale = uiScale();
		this.panelScale = scale;
		this.panelX = (this.width - PANEL_WIDTH * scale) / 2.0F;
		this.panelY = (this.height - PANEL_HEIGHT * scale) / 2.0F + Math.round((1.0F - fade) * 10.0F);

		context.getMatrices().pushMatrix();
		context.getMatrices().translate(this.panelX, this.panelY);
		context.getMatrices().scale(scale, scale);

		int x = 0;
		int y = 0;
		context.fill(x + 2, y + 2, x + PANEL_WIDTH + 2, y + PANEL_HEIGHT + 2, bg(0x66000000));
		context.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, bg(ProfileConfig.get().shade(0.45F, 0.11F)));
		context.fill(x, y, x + PANEL_WIDTH, y + HEADER_HEIGHT, bg(ProfileConfig.get().shade(0.55F, 0.075F)));
		border(context, x, y, PANEL_WIDTH, PANEL_HEIGHT, bg(ProfileConfig.get().shade(0.35F, 0.18F)));

		text(context, Lang.get(this.category.titleKey()), x + PADDING, y + 11, 1.0F, LABEL_COLOR);
		String brand = Lang.get("cherryprof.profile.brand");
		text(context, brand, x + PANEL_WIDTH - PADDING - scaledWidth(brand, 1.0F), y + 11, 1.0F, accent());
		context.fill(x + PADDING, y + HEADER_HEIGHT, x + PANEL_WIDTH - PADDING, y + HEADER_HEIGHT + 1,
				bg(ProfileConfig.get().shade(0.40F, 0.11F)));

		renderTabs(context, x, y);

		if (this.entries == null && this.errorMessage.isEmpty()) {
			centeredText(context, Lang.get("cherryprof.compare.loading"), x + PANEL_WIDTH / 2,
					y + PANEL_HEIGHT / 2 - 4, 1.0F, LABEL_COLOR);
		} else if (this.entries == null) {
			centeredText(context, Lang.get("cherryprof.profile.error.title"), x + PANEL_WIDTH / 2, y + 112,
					1.0F, WARN_COLOR);
			centeredText(context, this.errorMessage, x + PANEL_WIDTH / 2, y + 128, 1.0F, LABEL_COLOR);
			int bx = x + PANEL_WIDTH / 2 - RETRY_WIDTH / 2;
			int by = y + 146;
			context.fill(bx, by, bx + RETRY_WIDTH, by + RETRY_HEIGHT, bg(ProfileConfig.get().shade(0.40F, 0.16F)));
			border(context, bx, by, RETRY_WIDTH, RETRY_HEIGHT, bg(accent()));
			centeredText(context, Lang.get("cherryprof.profile.retry"), x + PANEL_WIDTH / 2, by + 5, 1.0F, accent());
		} else if (this.entries.isEmpty()) {
			centeredText(context, Lang.get("cherryprof.top.empty"), x + PANEL_WIDTH / 2,
					y + PANEL_HEIGHT / 2 - 4, 1.0F, LABEL_COLOR);
		} else {
			renderRows(context, x, y);
		}

		String hint = Lang.get("cherryprof.common.close");
		if (this.entries != null && !this.entries.isEmpty()) {
			int navY = y + PANEL_HEIGHT - 32;
			int arrowW = 18;
			int closeX = x + PANEL_WIDTH - PADDING - scaledWidth(hint, 1.0F);
			int rightX = closeX - arrowW - 8;
			int leftX = x + PADDING;
			int pageCount = Math.max(1, (this.entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
			if (this.pageIndex >= pageCount) {
				this.pageIndex = pageCount - 1;
			}
			if (this.pageIndex < 0) {
				this.pageIndex = 0;
			}
			text(context, "<", leftX + 4, navY + 3, 1.0F, this.pageIndex > 0 ? accent() : HINT_COLOR);
			String page = (this.pageIndex + 1) + "/" + pageCount;
			text(context, page, x + PANEL_WIDTH / 2 - scaledWidth(page, 1.0F) / 2, navY + 3, 1.0F, LABEL_COLOR);
			text(context, ">", rightX + 4, navY + 3, 1.0F, this.pageIndex < pageCount - 1 ? accent() : HINT_COLOR);
		}
		text(context, hint, x + PANEL_WIDTH - PADDING - scaledWidth(hint, 1.0F), y + PANEL_HEIGHT - 16, 1.0F,
				HINT_COLOR);

		context.getMatrices().popMatrix();
	}

	private void renderTabs(DrawContext context, int x, int y) {
		TopApi.Category[] categories = TopApi.Category.values();
		int tabWidth = (PANEL_WIDTH - PADDING * 2 - TAB_GAP * (categories.length - 1)) / categories.length;
		for (int i = 0; i < categories.length; i++) {
			TopApi.Category item = categories[i];
			int tx = x + PADDING + i * (tabWidth + TAB_GAP);
			int ty = y + TAB_Y;
			boolean active = item == this.category;
			context.fill(tx, ty, tx + tabWidth, ty + TAB_HEIGHT,
					bg(ProfileConfig.get().shade(active ? 0.42F : 0.32F, active ? 0.18F : 0.14F)));
			border(context, tx, ty, tabWidth, TAB_HEIGHT, bg(active ? accent() : ProfileConfig.get().shade(0.35F, 0.16F)));
			String label = fit(Lang.get(item.tabKey()), tabWidth - 8, 1.0F);
			centeredText(context, label, tx + tabWidth / 2, ty + 4, 1.0F, active ? accent() : LABEL_COLOR);
		}
	}

	private void renderRows(DrawContext context, int x, int y) {
		int placeX = x + PADDING;
		int nameX = x + PADDING + 22;
		int primaryRight = x + PANEL_WIDTH - PADDING;
		int secondaryRight = primaryRight - 92;

		String primaryLabel = Lang.get(this.category.primaryLabelKey());
		String secondaryLabel = Lang.get(this.category.secondaryLabelKey());
		text(context, Lang.get("cherryprof.top.place"), placeX, y + ROW_HEADER_Y, 1.0F, HINT_COLOR);
		text(context, Lang.get("cherryprof.top.player"), nameX, y + ROW_HEADER_Y, 1.0F, HINT_COLOR);
		text(context, secondaryLabel, secondaryRight - scaledWidth(secondaryLabel, 1.0F),
				y + ROW_HEADER_Y, 1.0F, HINT_COLOR);
		text(context, primaryLabel, primaryRight - scaledWidth(primaryLabel, 1.0F),
				y + ROW_HEADER_Y, 1.0F, HINT_COLOR);

		int startIndex = this.pageIndex * PAGE_SIZE;
		int rowY = y + ROW_START_Y;
		for (int slot = 0; slot < PAGE_SIZE; slot++) {
			int index = startIndex + slot;
			if (index >= this.entries.size()) {
				break;
			}
			TopApi.Entry entry = this.entries.get(index);
			int placeColor = index < 3 ? accent() : LABEL_COLOR;
			text(context, "#" + (index + 1), placeX, rowY, 1.0F, placeColor);
			text(context, fit(entry.nickname(), 110, 1.0F), nameX, rowY, 1.0F, TEXT_COLOR);
			String secondary = secondaryText(entry);
			text(context, secondary, secondaryRight - scaledWidth(secondary, 1.0F), rowY, 1.0F, LABEL_COLOR);
			String primary = primaryText(entry);
			text(context, primary, primaryRight - scaledWidth(primary, 1.0F), rowY, 1.0F, accent());
			rowY += ROW_STEP;
		}
	}

	private String primaryText(TopApi.Entry entry) {
		return switch (this.category) {
			case KILLS -> formatCount(entry.kills());
			case DEATHS -> formatCount(entry.deaths());
			case PLAYTIME -> formatPlaytime(entry.playtimeMinutes());
			case KD -> formatKd(entry.kd());
		};
	}

	private String secondaryText(TopApi.Entry entry) {
		return switch (this.category) {
			case KILLS -> formatPlaytime(entry.playtimeMinutes());
			case DEATHS -> formatKd(entry.kd());
			case PLAYTIME, KD -> formatCount(entry.kills());
		};
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		double mouseX = (click.x() - this.panelX) / this.panelScale;
		double mouseY = (click.y() - this.panelY) / this.panelScale;

		if (click.button() == 0) {
			TopApi.Category[] categories = TopApi.Category.values();
			int tabWidth = (PANEL_WIDTH - PADDING * 2 - TAB_GAP * (categories.length - 1)) / categories.length;
			for (int i = 0; i < categories.length; i++) {
				int tx = PADDING + i * (tabWidth + TAB_GAP);
				if (inside(mouseX, mouseY, tx, TAB_Y, tabWidth, TAB_HEIGHT)) {
					selectCategory(categories[i]);
					return true;
				}
			}
		}

		if (click.button() == 0 && this.entries == null && !this.errorMessage.isEmpty()
				&& inside(mouseX, mouseY, PANEL_WIDTH / 2 - RETRY_WIDTH / 2, 146, RETRY_WIDTH, RETRY_HEIGHT)) {
			playClick();
			CherryProfileClient.LOGGER.info("Таблица лидеров: повторная загрузка");
			load();
			return true;
		}
		if (click.button() == 0 && this.entries != null && !this.entries.isEmpty()) {
			int navY = PANEL_HEIGHT - 32;
			int arrowW = 18;
			String hint = Lang.get("cherryprof.common.close");
			int closeX = PANEL_WIDTH - PADDING - scaledWidth(hint, 1.0F);
			int rightX = closeX - arrowW - 8;
			int leftX = PADDING;
			int pageCount = Math.max(1, (this.entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
			if (this.pageIndex > 0 && inside(mouseX, mouseY, leftX, navY, arrowW, 16)) {
				playClick();
				this.pageIndex--;
				return true;
			}
			if (this.pageIndex < pageCount - 1 && inside(mouseX, mouseY, rightX, navY, arrowW, 16)) {
				playClick();
				this.pageIndex++;
				return true;
			}
		}
		return super.mouseClicked(click, doubled);
	}

	private void selectCategory(TopApi.Category next) {
		if (next == this.category) {
			return;
		}
		playClick();
		this.category = next;
		CherryProfileClient.LOGGER.info("Таблица лидеров: выбран топ {}", next.id());
		load();
	}

	private void playClick() {
		if (!ProfileConfig.get().sound()) {
			return;
		}
		MinecraftClient.getInstance().getSoundManager()
				.play(PositionedSoundInstance.ui(SoundEvents.UI_BUTTON_CLICK.value(), 1.0F));
	}

	private static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	private static String formatCount(long value) {
		return String.format(Locale.ROOT, "%,d", value).replace(',', ' ');
	}

	private static String formatPlaytime(long minutes) {
		return String.format(Locale.ROOT, "%.1f ч", minutes / 60.0);
	}

	private static String formatKd(double kd) {
		return String.format(Locale.ROOT, "%.2f", kd);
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

	@Override
	public void close() {
		CherryProfileClient.LOGGER.info("Таблица лидеров: окно закрыто");
		super.close();
	}
}
