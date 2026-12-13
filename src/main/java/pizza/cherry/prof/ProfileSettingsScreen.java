package pizza.cherry.prof;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

/**
 * Окно настроек: цвет интерфейса ползунком оттенка и вид шкалы K/D —
 * дуга или полоса. Изменения применяются сразу и сохраняются на диск.
 */
public class ProfileSettingsScreen extends Screen {
	private static final int PANEL_WIDTH = 340;
	private static final int PANEL_HEIGHT = 184;
	private static final int PADDING = 16;
	private static final int HEADER_HEIGHT = 28;

	private static final int SLIDER_Y = 52;
	private static final int SLIDER_HEIGHT = 14;
	private static final int SLIDER_WIDTH = PANEL_WIDTH - PADDING * 2;

	private static final int STYLE_Y = 112;
	private static final int STYLE_WIDTH = 148;
	private static final int STYLE_HEIGHT = 24;
	private static final int STYLE_GAP = 12;

	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int LABEL_COLOR = 0xFF8C99A5;
	private static final int HINT_COLOR = 0xFF55606B;

	private final Screen parent;
	private boolean draggingHue;

	public ProfileSettingsScreen(Screen parent) {
		super(Text.literal("Настройки"));
		this.parent = parent;
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float deltaTicks) {
		int x = (this.width - PANEL_WIDTH) / 2;
		int y = (this.height - PANEL_HEIGHT) / 2;

		context.fill(0, 0, this.width, this.height, 0x99000000);

		context.fill(x + 2, y + 2, x + PANEL_WIDTH + 2, y + PANEL_HEIGHT + 2, 0x66000000);
		context.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, panelBg());
		context.fill(x, y, x + PANEL_WIDTH, y + HEADER_HEIGHT, headerBg());
		border(context, x, y, PANEL_WIDTH, PANEL_HEIGHT, borderColor());

		text(context, "НАСТРОЙКИ", x + PADDING, y + 11, 1.0F, LABEL_COLOR);
		String brand = "CHERRY.PIZZA";
		text(context, brand, x + PANEL_WIDTH - PADDING - scaledWidth(brand, 1.0F), y + 11, 1.0F,
				ProfileConfig.get().accent());
		context.fill(x + PADDING, y + HEADER_HEIGHT, x + PANEL_WIDTH - PADDING, y + HEADER_HEIGHT + 1, dividerColor());

		renderHueSlider(context, x, y);

		String hint = "Esc — назад";
		text(context, hint, x + PANEL_WIDTH - PADDING - scaledWidth(hint, 1.0F), y + PANEL_HEIGHT - 18, 1.0F,
				HINT_COLOR);
	}

	private void renderHueSlider(DrawContext context, int x, int y) {
		ProfileConfig config = ProfileConfig.get();
		text(context, "ЦВЕТ ИНТЕРФЕЙСА", x + PADDING, y + 38, 1.0F, LABEL_COLOR);

		int sliderX = x + PADDING;
		int sliderY = y + SLIDER_Y;

		// Градиент всех оттенков — по две колонки на шаг, чтобы не тратить кадры.
		for (int i = 0; i < SLIDER_WIDTH; i += 2) {
			int hue = Math.round(i / (float) (SLIDER_WIDTH - 1) * 359.0F);
			context.fill(sliderX + i, sliderY, Math.min(sliderX + i + 2, sliderX + SLIDER_WIDTH),
					sliderY + SLIDER_HEIGHT, ProfileConfig.colorForHue(hue));
		}
		border(context, sliderX, sliderY, SLIDER_WIDTH, SLIDER_HEIGHT, dividerColor());

		// Ручка на выбранном оттенке.
		int handleX = Math.round(sliderX + config.hue() / 359.0F * (SLIDER_WIDTH - 1));
		context.fill(handleX - 2, sliderY - 3, handleX + 2, sliderY + SLIDER_HEIGHT + 3, 0xFFFFFFFF);
		context.fill(handleX - 1, sliderY - 2, handleX + 1, sliderY + SLIDER_HEIGHT + 2, headerBg());

		// Текущий цвет: образец и код.
		int previewY = y + SLIDER_Y + SLIDER_HEIGHT + 8;
		context.fill(x + PADDING, previewY, x + PADDING + 10, previewY + 10, config.accent());
		border(context, x + PADDING, previewY, 10, 10, dividerColor());
		text(context, String.format("#%06X", config.accent() & 0xFFFFFF), x + PADDING + 14, previewY + 1, 1.0F,
				TEXT_COLOR);

		String degrees = config.hue() + "°";
		text(context, "ОТТЕНОК " + degrees + "  (перетащи ползунок)",
				x + PANEL_WIDTH - PADDING - scaledWidth("ОТТЕНОК " + degrees + "  (перетащи ползунок)", 1.0F),
				previewY + 1, 1.0F, HINT_COLOR);

		text(context, "ШКАЛА K/D", x + PADDING, y + 96, 1.0F, LABEL_COLOR);
		styleButton(context, x + PADDING, y + STYLE_Y, "ДУГА", ProfileConfig.KdStyle.ARC);
		styleButton(context, x + PADDING + STYLE_WIDTH + STYLE_GAP, y + STYLE_Y, "ПОЛОСА",
				ProfileConfig.KdStyle.BAR);
	}

	private void styleButton(DrawContext context, int x, int y, String label, ProfileConfig.KdStyle style) {
		boolean selected = ProfileConfig.get().kdStyle() == style;
		int accent = ProfileConfig.get().accent();

		context.fill(x, y, x + STYLE_WIDTH, y + STYLE_HEIGHT,
				selected ? (accent & 0x00FFFFFF) | 0x33000000 : buttonBg());
		border(context, x, y, STYLE_WIDTH, STYLE_HEIGHT, selected ? accent : borderColor());

		int textColor = selected ? accent : TEXT_COLOR;
		text(context, label, x + (STYLE_WIDTH - scaledWidth(label, 1.0F)) / 2, y + 8, 1.0F, textColor);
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
		context.drawTextWithShadow(this.textRenderer, text, 0, 0, color);
		context.getMatrices().popMatrix();
	}

	private int scaledWidth(String text, float scale) {
		TextRenderer renderer = this.textRenderer;
		return Math.round(renderer.getWidth(text) * scale);
	}

	/** Фон окна настроек — тёмный вариант выбранного оттенка. */
	private int panelBg() {
		return ProfileConfig.get().shade(0.45F, 0.11F);
	}

	/** Верхняя полоса окна настроек. */
	private int headerBg() {
		return ProfileConfig.get().shade(0.55F, 0.075F);
	}

	/** Рамка окна настроек. */
	private int borderColor() {
		return ProfileConfig.get().shade(0.35F, 0.18F);
	}

	/** Разделители окна настроек. */
	private int dividerColor() {
		return ProfileConfig.get().shade(0.40F, 0.11F);
	}

	/** Фон невыбранной кнопки со шкалой. */
	private int buttonBg() {
		return ProfileConfig.get().shade(0.45F, 0.13F);
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (click.button() != 0) {
			return super.mouseClicked(click, doubled);
		}

		int x = panelX();
		int y = panelY();

		if (insideSlider(click.x(), click.y(), x, y)) {
			this.draggingHue = true;
			applyHue(click.x() - (x + PADDING));
			return true;
		}

		if (inside(click.x(), click.y(), x + PADDING, y + STYLE_Y, STYLE_WIDTH, STYLE_HEIGHT)) {
			chooseStyle(ProfileConfig.KdStyle.ARC);
			return true;
		}
		if (inside(click.x(), click.y(), x + PADDING + STYLE_WIDTH + STYLE_GAP, y + STYLE_Y, STYLE_WIDTH,
				STYLE_HEIGHT)) {
			chooseStyle(ProfileConfig.KdStyle.BAR);
			return true;
		}

		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (this.draggingHue) {
			applyHue(click.x() - (panelX() + PADDING));
			return true;
		}
		return super.mouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		if (this.draggingHue) {
			this.draggingHue = false;
			ProfileConfig.get().save();
			return true;
		}
		return super.mouseReleased(click);
	}

	private boolean insideSlider(double mouseX, double mouseY, int x, int y) {
		// Немного шире ползунка, чтобы ручку было легко схватить.
		return inside(mouseX, mouseY, x + PADDING, y + SLIDER_Y - 4, SLIDER_WIDTH, SLIDER_HEIGHT + 8);
	}

	private void applyHue(double offset) {
		float fraction = MathHelper.clamp((float) (offset / (SLIDER_WIDTH - 1)), 0.0F, 1.0F);
		ProfileConfig.get().hue(Math.round(fraction * 359.0F));
	}

	private void chooseStyle(ProfileConfig.KdStyle style) {
		ProfileConfig config = ProfileConfig.get();
		config.kdStyle(style);
		config.save();
		CherryProfileClient.LOGGER.info("Профиль: шкала K/D — {}", style);
	}

	private int panelX() {
		return (this.width - PANEL_WIDTH) / 2;
	}

	private int panelY() {
		return (this.height - PANEL_HEIGHT) / 2;
	}

	private static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
		return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
	}

	@Override
	public void close() {
		this.client.setScreen(this.parent);
	}
}
