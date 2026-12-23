package pizza.cherry.prof;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CherryProfileClient implements ClientModInitializer {
	public static final String MOD_ID = "cherryprof";
	public static final Logger LOGGER = LoggerFactory.getLogger("CherryProfile");

	@Override
	public void onInitializeClient() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(profileCommand("profile"));
			dispatcher.register(profileCommand("p"));
			dispatcher.register(compareCommand());
			dispatcher.register(topCommand());
		});

		// Ответ на /stats <ник> приходит обычным сообщением сервера. Собираем его здесь,
		// а завершаем запрос в тике, когда сервер перестал присылать строки.
		ClientReceiveMessageEvents.GAME.register((message, overlay) -> ProfileStats.onMessage(message));
		ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, timestamp) ->
				ProfileStats.onMessage(message));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ProfileStats.tick();
			NicknameSuggestions.attachToCommandTree(client);
			UpdateCheck.tick(client);
		});
	}

	/**
	 * /profile и короткий /p делают одно и то же, включая подсказки ников.
	 * Без ника открывается профиль самого игрока.
	 */
	private static LiteralArgumentBuilder<FabricClientCommandSource> profileCommand(String name) {
		return ClientCommands.literal(name)
				.executes(context -> openProfile(context.getSource(), name, ownNickname()))
				.then(ClientCommands.argument("nickname", StringArgumentType.word())
						.suggests(NicknameSuggestions.INSTANCE)
						.executes(context -> openProfile(context.getSource(), name,
								StringArgumentType.getString(context, "nickname"))));
	}

	/** /compare <ник> <ник> — сравнение двух профилей. */
	private static LiteralArgumentBuilder<FabricClientCommandSource> compareCommand() {
		return ClientCommands.literal("compare")
				.then(ClientCommands.argument("first", StringArgumentType.word())
						.suggests(NicknameSuggestions.INSTANCE)
						.then(ClientCommands.argument("second", StringArgumentType.word())
								.suggests(NicknameSuggestions.INSTANCE)
								.executes(context -> {
									String first = StringArgumentType.getString(context, "first");
									String second = StringArgumentType.getString(context, "second");
									LOGGER.info("Команда /compare {} {}: получена", first, second);
									Minecraft client = Minecraft.getInstance();
									client.execute(() -> client.gui.setScreen(new CompareScreen(first, second)));
									return 1;
								})));
	}

	/** /top [kills|deaths|playtime] — таблица лидеров cherry.pizza. */
	private static LiteralArgumentBuilder<FabricClientCommandSource> topCommand() {
		return ClientCommands.literal("top")
				.executes(context -> openTop(TopApi.Category.KILLS))
				.then(ClientCommands.argument("category", StringArgumentType.word())
						.suggests((context, builder) -> {
							for (TopApi.Category category : TopApi.Category.values()) {
								builder.suggest(category.id());
							}
							return builder.buildFuture();
						})
						.executes(context -> {
							String raw = StringArgumentType.getString(context, "category");
							TopApi.Category category = TopApi.Category.byId(raw);
							if (category == null) {
								context.getSource().sendFeedback(Component.literal(Lang.get("cherryprof.command.topInvalid")));
								return 0;
							}
							return openTop(category);
						}));
	}

	private static int openTop(TopApi.Category category) {
		Minecraft client = Minecraft.getInstance();
		LOGGER.info("Команда /top {}: получена", category.id());
		client.execute(() -> client.gui.setScreen(new TopScreen(category)));
		return 1;
	}

	private static int openProfile(FabricClientCommandSource source, String name, String nickname) {
		if (nickname == null || nickname.isBlank()) {
			source.sendFeedback(Component.literal(Lang.get("cherryprof.command.noPlayer")));
			return 0;
		}

		Minecraft client = Minecraft.getInstance();
		LOGGER.info("Команда /{} {}: получена", name, nickname);

		// The command runs while the chat screen is still open, and the chat
		// closes itself right after. Queue the screen so it is not replaced.
		client.execute(() -> {
			LOGGER.info("Команда /{} {}: открываю окно профиля", name, nickname);
			client.gui.setScreen(new ProfileScreen(nickname));
			LOGGER.info("Команда /{} {}: текущее окно — {}", name, nickname, client.gui.screen());
		});
		return 1;
	}

	/** Ник самого игрока или null в меню. */
	private static String ownNickname() {
		Minecraft client = Minecraft.getInstance();
		return client.player == null ? null : client.player.getGameProfile().name();
	}
}
