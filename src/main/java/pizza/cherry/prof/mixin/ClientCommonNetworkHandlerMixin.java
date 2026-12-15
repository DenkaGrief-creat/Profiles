package pizza.cherry.prof.mixin;

import net.minecraft.network.packet.s2c.common.ShowDialogS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pizza.cherry.prof.ProfileStats;

/**
 * Сервер отвечает на {@code /stats} диалогом («Статистика / Загружаем данные…»).
 * Пакет перехватывается до открытия окна: мод читает текст и не показывает диалог игроку.
 */
@Mixin(net.minecraft.client.network.ClientCommonNetworkHandler.class)
public abstract class ClientCommonNetworkHandlerMixin {
	@Inject(method = "onShowDialog", at = @At("HEAD"), cancellable = true)
	private void cherryprof$hideStatsDialog(ShowDialogS2CPacket packet, CallbackInfo ci) {
		if (packet.dialog() != null && ProfileStats.hideServerDialog(packet.dialog().value())) {
			ci.cancel();
		}
	}
}
