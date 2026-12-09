package pizza.cherry.prof;

import java.io.ByteArrayInputStream;
import java.util.concurrent.atomic.AtomicInteger;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Окно профиля: аватар игрока с сайта, K/D, время в игре в часах,
 * верхний и нижний никнейм, дата регистрации.
 */
public class ProfileScreen extends Screen {
	private static final int PANEL_WIDTH = 400;
	private static final int PANEL_HEIGHT = 210;
	private static final int HEADER_HEIGHT = 24;
	private static final int AVATAR_SIZE = 150;

	private static final int ACCENT = 0xFFE8466B;
	private static final int PANEL_BG = 0xF0171216;
	private static final int PANEL_EDGE = 0xFF2A1B22;
	private static final int LABEL_COLOR = 0xFF9AA3AD;
	private static final int VALUE_COLOR = 0xFFFFFFFF;
	private static final int WARN_COLOR = 0xFFFF6B6B;

	private static final AtomicInteger TEXTURE_COUNTER = new AtomicInteger();

	private final String requestedName;

	private State state = State.LOADING;
	private boolean startedLoading;
	private boolean avatarRequested;

	private ProfileData data;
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
					CherryProfileClient.LOGGER.info(
							"Профиль {}: загружен — верхний ник '{}', нижний ник '{}', kill {}, death {}, playtime {} мин, регистрация {}, аватар {}",
							this.requestedName, profile.topName(), profile.bottomName(), profile.kills(),
							profile.deaths(), profile.playtimeMinutes(), profile.registeredDateText(),
							profile.avatarUrl() == null ? "нет" : profile.avatarUrl());
					requestAvatar(profile.avatarUrl());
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
		context.fill(0, 0, this.width, this.height, 0x99000000);

		int x = (this.width - PANEL_WIDTH) / 2;
		int y = (this.height - PANEL_HEIGHT) / 2;

		// Панель
		context.fill(x, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, PANEL_BG);
		context.fill(x, y, x + PANEL_WIDTH, y + HEADER_HEIGHT, PANEL_EDGE);
		context.fill(x, y + HEADER_HEIGHT - 2, x + PANEL_WIDTH, y + HEADER_HEIGHT, ACCENT);
		context.fill(x, y + PANEL_HEIGHT - 1, x + PANEL_WIDTH, y + PANEL_HEIGHT, ACCENT);
		context.fill(x, y, x + 1, y + PANEL_HEIGHT, ACCENT);
		context.fill(x + PANEL_WIDTH - 1, y, x + PANEL_WIDTH, y + PANEL_HEIGHT, ACCENT);

		// Шапка
		context.drawTextWithShadow(this.textRenderer, "CHERRY.PIZZA", x + 12, y + 8, ACCENT);
		int brandWidth = this.textRenderer.getWidth("CHERRY.PIZZA");
		context.drawTextWithShadow(this.textRenderer, "профиль игрока", x + 12 + brandWidth + 10, y + 8, LABEL_COLOR);

		switch (this.state) {
			case LOADING -> renderLoading(context, x, y);
			case ERROR -> renderError(context, x, y);
			case READY -> renderProfile(context, x, y);
		}

		String hint = "Esc — закрыть";
		int hintWidth = this.textRenderer.getWidth(hint);
		context.drawTextWithShadow(this.textRenderer, hint,
				x + PANEL_WIDTH - hintWidth - 12, y + PANEL_HEIGHT - 14, 0xFF5C646E);
	}

	private void renderLoading(DrawContext context, int x, int y) {
		String line = "Загрузка профиля " + this.requestedName + "…";
		context.drawTextWithShadow(this.textRenderer, line,
				x + (PANEL_WIDTH - this.textRenderer.getWidth(line)) / 2, y + PANEL_HEIGHT / 2 - 4, LABEL_COLOR);
	}

	private void renderError(DrawContext context, int x, int y) {
		String title = "Не удалось открыть профиль";
		context.drawTextWithShadow(this.textRenderer, title,
				x + (PANEL_WIDTH - this.textRenderer.getWidth(title)) / 2, y + PANEL_HEIGHT / 2 - 16, WARN_COLOR);
		context.drawTextWithShadow(this.textRenderer, this.errorMessage,
				x + (PANEL_WIDTH - this.textRenderer.getWidth(this.errorMessage)) / 2, y + PANEL_HEIGHT / 2, LABEL_COLOR);
		String hint = "/profile <nickname>";
		context.drawTextWithShadow(this.textRenderer, hint,
				x + (PANEL_WIDTH - this.textRenderer.getWidth(hint)) / 2, y + PANEL_HEIGHT / 2 + 18, 0xFF5C646E);
	}

	private void renderProfile(DrawContext context, int x, int y) {
		int boxX = x + 16;
		int boxY = y + HEADER_HEIGHT + 12;

		// Квадрат под аватар
		context.fill(boxX - 1, boxY - 1, boxX + AVATAR_SIZE + 1, boxY + AVATAR_SIZE + 1, PANEL_EDGE);

		if (this.avatarId != null && this.avatarWidth > 0 && this.avatarHeight > 0) {
			// Кроп по центру, чтобы аватар остался квадратным.
			int sourceSize = Math.min(this.avatarWidth, this.avatarHeight);
			float sourceU = (this.avatarWidth - sourceSize) / 2.0F;
			float sourceV = (this.avatarHeight - sourceSize) / 2.0F;

			context.drawTexture(RenderPipelines.GUI_TEXTURED, this.avatarId, boxX, boxY, sourceU, sourceV,
					AVATAR_SIZE, AVATAR_SIZE, sourceSize, sourceSize,
					this.avatarWidth, this.avatarHeight, 0xFFFFFFFF);
		} else {
			String placeholder = "аватар…";
			context.drawTextWithShadow(this.textRenderer, placeholder,
					boxX + (AVATAR_SIZE - this.textRenderer.getWidth(placeholder)) / 2,
					boxY + AVATAR_SIZE / 2 - 4, 0xFF5C646E);
		}

		int columnX = boxX + AVATAR_SIZE + 16;
		int columnY = boxY;

		columnY = field(context, columnX, columnY, "Никнейм (верхний)", this.data.topName(), VALUE_COLOR);
		columnY = field(context, columnX, columnY, "Никнейм (нижний)", this.data.bottomName(), 0xFFFFC857);
		columnY = field(context, columnX, columnY,
				"K/D  ·  " + this.data.kills() + " убийств / " + this.data.deaths() + " смертей",
				this.data.kdText(), 0xFF7CE38B);
		columnY = field(context, columnX, columnY,
				"Наиграно  ·  " + this.data.playtimeMinutes() + " мин на сайте",
				this.data.playtimeHoursText(), VALUE_COLOR);
		field(context, columnX, columnY, "Дата регистрации", this.data.registeredDateText(), 0xFF8FD3FF);
	}

	private int field(DrawContext context, int x, int y, String label, String value, int valueColor) {
		context.drawTextWithShadow(this.textRenderer, label, x, y, LABEL_COLOR);
		context.drawTextWithShadow(this.textRenderer, value, x + 2, y + 11, valueColor);
		return y + 30;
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
