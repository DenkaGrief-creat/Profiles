package pizza.cherry.prof;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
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
		});
	}

	/** /profile и короткий /p делают одно и то же, включая подсказки ников. */
	private static LiteralArgumentBuilder<FabricClientCommandSource> profileCommand(String name) {
		return ClientCommandManager.literal(name)
				.then(ClientCommandManager.argument("nickname", StringArgumentType.word())
						.suggests(NicknameSuggestions.INSTANCE)
						.executes(context -> {
							String nickname = StringArgumentType.getString(context, "nickname");
							MinecraftClient client = MinecraftClient.getInstance();

							context.getSource().sendFeedback(Text.literal(
									"Загружаю профиль " + nickname + " с cherry.pizza…"));

							LOGGER.info("Команда /{} {}: получена", name, nickname);

							// The command runs while the chat screen is still open, and the chat
							// closes itself right after. Queue the screen so it is not replaced.
							client.execute(() -> {
								LOGGER.info("Команда /{} {}: открываю окно профиля", name, nickname);
								client.setScreen(new ProfileScreen(nickname));
								LOGGER.info("Команда /{} {}: текущее окно — {}", name, nickname, client.currentScreen);
							});
							return 1;
						}));
	}
}
