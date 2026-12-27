/*
 * Copyright (c) 2025 lax1dude. All Rights Reserved.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 * IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 * INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT
 * NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * 
 */

package net.lax1dude.eaglercraft.backend.server.bukkit;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import io.netty.channel.Channel;
import net.lax1dude.eaglercraft.backend.server.adapter.IPlatformPlayer;
import net.lax1dude.eaglercraft.backend.server.adapter.IPlatformServer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;

class BukkitPlayer implements IPlatformPlayer<Player> {

	private static final VarHandle CONFIRM_TASK_HANDLE;

	private static final boolean PAPER_VIEW_DISTANCE_SUPPORT;
	private static final Method PAPER_SET_VIEW_DISTANCE_SEND;
	private static final Method PAPER_SET_VIEW_DISTANCE;
	private static final Method PAPER_GET_CLIENT_BRAND;
	private static final Method PAPER_GET_PROTOCOL_VERSION;

	static {
		try {
			MethodHandles.Lookup l = MethodHandles.lookup();
			CONFIRM_TASK_HANDLE = l.findVarHandle(BukkitPlayer.class, "confirmTask", BukkitTask.class);
		} catch (ReflectiveOperationException e) {
			throw new ExceptionInInitializerError(e);
		}
		boolean support;
		Method viewDistance;
		Method viewDistanceSend;
		try {
			viewDistanceSend = Player.class.getMethod("setSendViewDistance", int.class);
			viewDistance = null;
			support = true;
		} catch (NoSuchMethodException ex) {
			viewDistanceSend = null;
			try {
				viewDistance = Player.class.getMethod("setViewDistance", int.class);
				support = true;
			} catch (NoSuchMethodException exx) {
				viewDistance = null;
				support = false;
			}
		}
		PAPER_VIEW_DISTANCE_SUPPORT = support;
		PAPER_SET_VIEW_DISTANCE_SEND = viewDistanceSend;
		PAPER_SET_VIEW_DISTANCE = viewDistance;
		Method clientBrand;
		try {
			clientBrand = Player.class.getMethod("getClientBrandName");
		} catch (NoSuchMethodException ex) {
			clientBrand = null;
		}
		PAPER_GET_CLIENT_BRAND = clientBrand;
		Method protocolVersion;
		try {
			protocolVersion = Player.class.getMethod("getProtocolVersion");
		} catch (NoSuchMethodException ex) {
			protocolVersion = null;
		}
		PAPER_GET_PROTOCOL_VERSION = protocolVersion;
	}

	private final PlatformPluginBukkit plugin;
	private final Player player;
	private final Channel channel;
	volatile BukkitTask confirmTask;
	Object attachment;
	private String brandString;
	private final Object pendingDataLock = new Object();
	Consumer<Object> closeRedirector;
	boolean closePending;
	volatile boolean confirmed;
	private int pendingViewDistance = -1;
	private List<PendingData> pendingData = new ArrayList<>();
	private final PreJoinState preJoin;

	private record PendingData(String channel, byte[] message) {
	}

	/**
	 * Handles what the player object can't do until the player has spawned, only used
	 * on servers with a configuration phase
	 */
	static class PreJoinState {

		final Consumer<BaseComponent> disconnect;
		final SocketAddress address;
		final int protocolVersion;

		PreJoinState(Consumer<BaseComponent> disconnect, SocketAddress address, int protocolVersion) {
			this.disconnect = disconnect;
			this.address = address;
			this.protocolVersion = protocolVersion;
		}

	}

	BukkitPlayer(PlatformPluginBukkit plugin, Player player, Channel channel, PreJoinState preJoin) {
		this.plugin = plugin;
		this.player = player;
		this.channel = channel;
		this.brandString = null;
		this.preJoin = preJoin;
	}

	BukkitTask xchgConfirmTask() {
		return (BukkitTask) CONFIRM_TASK_HANDLE.getAndSetAcquire(this, null);
	}

	void confirm() {
		confirmed = true;
		if (pendingViewDistance != -1) {
			setViewDistancePaper(pendingViewDistance);
		}
		synchronized (pendingDataLock) {
			for (PendingData data : pendingData) {
				player.sendPluginMessage(plugin, data.channel, data.message);
			}
			pendingData = null;
		}
	}

	@Override
	public Player getPlayerObject() {
		return player;
	}

	@Override
	public Channel getChannel() {
		return channel;
	}

	@Override
	public IPlatformServer<Player> getServer() {
		World world = player.getWorld();
		return world != null ? new BukkitWorld(plugin, world) : null;
	}

	@Override
	public String getUsername() {
		return player.getName();
	}

	@Override
	public UUID getUniqueId() {
		return player.getUniqueId();
	}

	@Override
	public boolean isConnected() {
		if (closePending) {
			return false;
		}
		return channel.isActive();
	}

	@Override
	public SocketAddress getSocketAddress() {
		SocketAddress address = player.getAddress();
		return address == null && preJoin != null ? preJoin.address : address;
	}

	@Override
	public int getMinecraftProtocol() {
		if (PAPER_GET_PROTOCOL_VERSION != null) {
			try {
				int protocol = (Integer) PAPER_GET_PROTOCOL_VERSION.invoke(player);
				if (protocol > 0) {
					return protocol;
				}
			} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
				throw new RuntimeException("Reflection failed!");
			}
		}
		return preJoin != null ? preJoin.protocolVersion : 47; // TODO: how to get protocol on Spigot?
	}

	@Override
	public boolean isOnlineMode() {
		return plugin.getServer().getOnlineMode();
	}

	@Override
	public String getMinecraftBrand() {
		if (brandString == null && PAPER_GET_CLIENT_BRAND != null) {
			// Usually sent in the configuration phase, where plugin channel listeners don't work
			try {
				return (String) PAPER_GET_CLIENT_BRAND.invoke(player);
			} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
				throw new RuntimeException("Reflection failed!");
			}
		}
		return brandString;
	}

	@Override
	public void sendDataClient(String channel, byte[] message) {
		synchronized (pendingDataLock) {
			if (pendingData != null) {
				// Bukkit silently drops plugin messages if the player has not joined yet
				pendingData.add(new PendingData(channel, message));
				return;
			}
		}
		player.sendPluginMessage(plugin, channel, message);
	}

	@Override
	public void sendDataBackend(String channel, byte[] message) {
		throw new UnsupportedOperationException();
	}

	@Override
	public boolean isSetViewDistanceSupportedPaper() {
		return PAPER_VIEW_DISTANCE_SUPPORT;
	}

	@Override
	public void setViewDistancePaper(int distance) {
		if (preJoin != null && !confirmed) {
			pendingViewDistance = distance;
			return;
		}
		if (PAPER_SET_VIEW_DISTANCE_SEND != null) {
			try {
				PAPER_SET_VIEW_DISTANCE_SEND.invoke(player, distance);
			} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
				throw new RuntimeException("Reflection failed!");
			}
		} else if (PAPER_SET_VIEW_DISTANCE != null) {
			try {
				PAPER_SET_VIEW_DISTANCE.invoke(player, distance);
			} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
				throw new RuntimeException("Reflection failed!");
			}
		}
	}

	@Override
	public String getTexturesProperty() {
		return BukkitUnsafe.getTexturesProperty(player);
	}

	@Override
	public void sendMessage(String message) {
		player.sendMessage(new TextComponent(message));
	}

	@Override
	public <ComponentObject> void sendMessage(ComponentObject component) {
		player.sendMessage((BaseComponent) component);
	}

	@Override
	public void disconnect() {
		disconnect("Connection Closed");
	}

	@Override
	public void disconnect(String kickMessage) {
		closePending = true;
		synchronized (this) {
			if (closeRedirector != null) {
				closeRedirector.accept(new TextComponent(kickMessage));
				return;
			}
		}
		kick(kickMessage);
	}

	@Override
	public <ComponentObject> void disconnect(ComponentObject kickMessage) {
		closePending = true;
		synchronized (this) {
			if (closeRedirector != null) {
				closeRedirector.accept(kickMessage);
				return;
			}
		}
		kick(((BaseComponent) kickMessage).toLegacyText());
	}

	private void kick(String kickMessage) {
		plugin.getScheduler().execute(() -> {
			if (preJoin != null && !confirmed) {
				preJoin.disconnect.accept(new TextComponent(kickMessage));
			} else {
				player.kickPlayer(kickMessage);
			}
		});
	}

	@Override
	@SuppressWarnings("unchecked")
	public <T> T getPlayerAttachment() {
		return (T) attachment;
	}

	@Override
	public boolean checkPermission(String permission) {
		return player.hasPermission(permission);
	}

	@Override
	public boolean isPlayer() {
		return true;
	}

	@Override
	public IPlatformPlayer<Player> asPlayer() {
		return this;
	}

	void handleMCBrandMessage(byte[] data) {
		if (data.length > 0) {
			int len = (int) data[0] & 0xFF;
			// Brand over 127 chars is probably garbage anyway...
			if (len < 128 && len == data.length - 1) {
				brandString = new String(data, 1, len, StandardCharsets.UTF_8);
			}
		}
	}

}
