package pizza.cherry.prof.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import pizza.cherry.prof.LocalMatchStats;
import pizza.cherry.prof.ProfileStats;

import java.util.UUID;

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

	@Inject(method = "handleLogin", at = @At("HEAD"))
	private void cherryprof$startMatchWatch(ClientboundLoginPacket packet, CallbackInfo ci) {
		LocalMatchStats.resetPending();
	}

	@Inject(method = "handleTabListCustomisation", at = @At("TAIL"))
	private void cherryprof$watchTabList(ClientboundTabListPacket packet, CallbackInfo ci) {
		Component header = packet.header();
		Component footer = packet.footer();
		LocalMatchStats.observeTab(header != null ? header.getString() : "",
				footer != null ? footer.getString() : "");
	}

	@Inject(method = "handlePlayerInfoUpdate", at = @At("TAIL"))
	private void cherryprof$watchTabRows(ClientboundPlayerInfoUpdatePacket packet, CallbackInfo ci) {
		Minecraft client = Minecraft.getInstance();
		if (client == null) {
			return;
		}
		GameProfile self = client.getGameProfile();
		if (self == null) {
			return;
		}
		UUID selfId = self.id();
		String selfName = self.name();
		for (ClientboundPlayerInfoUpdatePacket.Entry entry : packet.entries()) {
			if (entry == null) {
				continue;
			}
			boolean local = selfId != null && selfId.equals(entry.profileId());
			GameProfile profile = entry.profile();
			if (!local && selfName != null && profile != null) {
				local = selfName.equalsIgnoreCase(profile.name());
			}
			if (!local) {
				continue;
			}
			Component display = entry.displayName();
			if (display == null) {
				continue;
			}
			String nickname = profile != null && profile.name() != null ? profile.name() : selfName;
			LocalMatchStats.observeRow(nickname, display.getString());
		}
	}
}
