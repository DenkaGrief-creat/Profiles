package pizza.cherry.prof.mixin;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pizza.cherry.prof.ProfileStats;

/**
 * Окно статистики, которое сервер открывает вместо чата, скрывается сразу после открытия,
 * а его содержимое читается из пакетов — игрок окна не видит. Клик по нику в чате
 * может открыть профиль мода вместо серверной команды.
 */
@Mixin(net.minecraft.client.multiplayer.ClientPacketListener.class)
public abstract class ClientPlayNetworkHandlerMixin {
	@Inject(method = "sendUnattendedCommand", at = @At("HEAD"), cancellable = true)
	private void cherryprof$profileFromChatClick(String command, Screen screen, CallbackInfo ci) {
		if (ProfileStats.openProfileFromChatClick(command)) {
			ci.cancel();
		}
	}

	@Inject(method = "handleOpenScreen", at = @At("TAIL"))
	private void cherryprof$hideStatsWindow(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
		ProfileStats.hideServerWindow(packet.getContainerId(), packet.getTitle().getString());
	}

	@Inject(method = "handleContainerContent", at = @At("HEAD"))
	private void cherryprof$readStatsItems(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
		ProfileStats.onServerWindowItems(packet.containerId(), packet.items());
	}

	@Inject(method = "handleContainerSetSlot", at = @At("HEAD"))
	private void cherryprof$readStatsSlot(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
		ProfileStats.onServerWindowSlot(packet.getContainerId(), packet.getSlot(), packet.getItem());
	}
}
