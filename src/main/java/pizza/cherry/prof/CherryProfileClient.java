package pizza.cherry.prof;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CherryProfileClient implements ClientModInitializer {
	public static final String MOD_ID = "cherryprof";
	public static final Logger LOGGER = LoggerFactory.getLogger("CherryProfile");

	@Override
	public void onInitializeClient() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommandManager.literal("profile")
						.then(ClientCommandManager.argument("nickname", StringArgumentType.word())
								.executes(context -> {
									String nickname = StringArgumentType.getString(context, "nickname");
									MinecraftClient client = MinecraftClient.getInstance();

									context.getSource().sendFeedback(Text.literal(
											"Загружаю профиль " + nickname + " с cherry.pizza…"));

									LOGGER.info("Команда /profile {}: получена", nickname);

									// The command runs while the chat screen is still open, and the chat
									// closes itself right after. Queue the screen so it is not replaced.
									client.execute(() -> {
										LOGGER.info("Команда /profile {}: открываю окно профиля", nickname);
										client.setScreen(new ProfileScreen(nickname));
										LOGGER.info("Команда /profile {}: текущее окно — {}", nickname, client.currentScreen);
									});
									return 1;
								}))));
	}
}
