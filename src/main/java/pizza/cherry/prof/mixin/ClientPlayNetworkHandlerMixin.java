package pizza.cherry.prof.mixin;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.packet.s2c.play.InventoryS2CPacket;
import net.minecraft.network.packet.s2c.play.OpenScreenS2CPacket;
import net.minecraft.network.packet.s2c.play.ScreenHandlerSlotUpdateS2CPacket;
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
@Mixin(net.minecraft.client.network.ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
	@Inject(method = "runClickEventCommand", at = @At("HEAD"), cancellable = true)
	private void cherryprof$profileFromChatClick(String command, Screen screen, CallbackInfo ci) {
		if (ProfileStats.openProfileFromChatClick(command)) {
			ci.cancel();
		}
	}

	@Inject(method = "onOpenScreen", at = @At("TAIL"))
	private void cherryprof$hideStatsWindow(OpenScreenS2CPacket packet, CallbackInfo ci) {
		ProfileStats.hideServerWindow(packet.getSyncId(), packet.getName().getString());
	}

	@Inject(method = "onInventory", at = @At("HEAD"))
	private void cherryprof$readStatsItems(InventoryS2CPacket packet, CallbackInfo ci) {
		ProfileStats.onServerWindowItems(packet.syncId(), packet.contents());
	}

	@Inject(method = "onScreenHandlerSlotUpdate", at = @At("HEAD"))
	private void cherryprof$readStatsSlot(ScreenHandlerSlotUpdateS2CPacket packet, CallbackInfo ci) {
		ProfileStats.onServerWindowSlot(packet.getSyncId(), packet.getSlot(), packet.getStack());
	}
}
