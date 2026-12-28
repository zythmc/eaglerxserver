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

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.SocketAddress;
import java.util.Collection;
import java.util.OptionalInt;

import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerAdapter;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.ServerChannel;
import net.lax1dude.eaglercraft.backend.server.util.Util;

/**
 * Internals of modern (Mojang-mapped) Paper servers, where logging in is split
 * into a login phase and a configuration phase. None of this is used on servers
 * where {@link #isSupported()} is false.
 */
class PaperModernUnsafe {

	private static final boolean SUPPORTED;

	private static final Method method_PreLoginEvent_getConnection;
	private static final Field field_CookieConnection_connection;
	private static final Field field_Connection_channel;
	private static final Field field_Connection_address;
	private static final Field field_Connection_protocolVersion;
	private static final Field field_Connection_savedPlayer;
	private static final Method method_Connection_getPacketListener;
	private static final Field field_LoginPacketListener_requestedCompressionThreshold;
	private static final Method method_ServerPlayer_getBukkitEntity;
	private static final Method method_ConfigurationConnection_channels;
	private static final Method method_EventLoopGroupHolder_remote;
	private static final Method method_EventLoopGroupHolder_eventLoopGroup;
	private static final Method method_EventLoopGroupHolder_channelCls;
	private static final Method method_EventLoopGroupHolder_serverChannelCls;

	static {
		if (Util.classExists("io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent")
				&& Util.classExists("net.minecraft.server.network.EventLoopGroupHolder")) {
			try {
				method_PreLoginEvent_getConnection = AsyncPlayerPreLoginEvent.class.getMethod("getConnection");
				field_CookieConnection_connection = Class
						.forName("io.papermc.paper.connection.ReadablePlayerCookieConnectionImpl")
						.getDeclaredField("connection");
				field_CookieConnection_connection.setAccessible(true);
				Class<?> connection = Class.forName("net.minecraft.network.Connection");
				field_Connection_channel = connection.getField("channel");
				field_Connection_address = connection.getField("address");
				field_Connection_protocolVersion = connection.getField("protocolVersion");
				field_Connection_savedPlayer = connection.getField("savedPlayerForLegacyEvents");
				method_Connection_getPacketListener = connection.getMethod("getPacketListener");
				Field threshold;
				try {
					threshold = Class.forName("net.minecraft.server.network.ServerLoginPacketListenerImpl")
							.getDeclaredField("requestedCompressionThreshold");
					threshold.setAccessible(true);
				} catch (NoSuchFieldException ex) {
					// Older than 26.4
					threshold = null;
				}
				field_LoginPacketListener_requestedCompressionThreshold = threshold;
				method_ServerPlayer_getBukkitEntity = Class.forName("net.minecraft.world.entity.Entity")
						.getMethod("getBukkitEntity");
				method_ConfigurationConnection_channels = Class
						.forName("io.papermc.paper.connection.PaperPlayerConfigurationConnection")
						.getMethod("channels");
				Class<?> holder = Class.forName("net.minecraft.server.network.EventLoopGroupHolder");
				method_EventLoopGroupHolder_remote = holder.getMethod("remote", SocketAddress.class, boolean.class);
				method_EventLoopGroupHolder_eventLoopGroup = holder.getMethod("eventLoopGroup");
				method_EventLoopGroupHolder_channelCls = holder.getMethod("channelCls");
				method_EventLoopGroupHolder_serverChannelCls = holder.getMethod("serverChannelCls");
			} catch (ReflectiveOperationException ex) {
				throw new ExceptionInInitializerError(ex);
			}
			SUPPORTED = true;
		} else {
			method_PreLoginEvent_getConnection = null;
			field_CookieConnection_connection = null;
			field_Connection_channel = null;
			field_Connection_address = null;
			field_Connection_protocolVersion = null;
			field_Connection_savedPlayer = null;
			method_Connection_getPacketListener = null;
			field_LoginPacketListener_requestedCompressionThreshold = null;
			method_ServerPlayer_getBukkitEntity = null;
			method_ConfigurationConnection_channels = null;
			method_EventLoopGroupHolder_remote = null;
			method_EventLoopGroupHolder_eventLoopGroup = null;
			method_EventLoopGroupHolder_channelCls = null;
			method_EventLoopGroupHolder_serverChannelCls = null;
			SUPPORTED = false;
		}
	}

	static boolean isSupported() {
		return SUPPORTED;
	}

	static class Transport {

		final EventLoopGroup eventLoopGroup;
		final Class<? extends Channel> channelClass;
		final Class<? extends ServerChannel> serverChannelClass;

		private Transport(EventLoopGroup eventLoopGroup, Class<? extends Channel> channelClass,
				Class<? extends ServerChannel> serverChannelClass) {
			this.eventLoopGroup = eventLoopGroup;
			this.channelClass = channelClass;
			this.serverChannelClass = serverChannelClass;
		}

	}

	@SuppressWarnings("unchecked")
	static Transport getTransport(Server server) {
		try {
			Object playerList = server.getClass().getMethod("getHandle").invoke(server);
			Object minecraftServer = playerList.getClass().getMethod("getServer").invoke(playerList);
			Object nativeTransport = minecraftServer.getClass().getMethod("useNativeTransport").invoke(minecraftServer);
			Object holder = method_EventLoopGroupHolder_remote.invoke(null, null, nativeTransport);
			return new Transport((EventLoopGroup) method_EventLoopGroupHolder_eventLoopGroup.invoke(holder),
					(Class<? extends Channel>) method_EventLoopGroupHolder_channelCls.invoke(holder),
					(Class<? extends ServerChannel>) method_EventLoopGroupHolder_serverChannelCls.invoke(holder));
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	/** Gets the net.minecraft.network.Connection of a player in the login phase */
	static Object getConnection(AsyncPlayerPreLoginEvent evt) {
		try {
			return getConnection(method_PreLoginEvent_getConnection.invoke(evt));
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	/** Gets the net.minecraft.network.Connection of a Paper PlayerConnection */
	static Object getConnection(Object paperConnection) {
		try {
			return field_CookieConnection_connection.get(paperConnection);
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	static Channel getChannel(Object connection) {
		try {
			return (Channel) field_Connection_channel.get(connection);
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	static int getProtocolVersion(Object connection) {
		try {
			return field_Connection_protocolVersion.getInt(connection);
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	static void setRealAddress(Object connection, SocketAddress address) {
		try {
			field_Connection_address.set(connection, address);
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	/**
	 * Paper creates the player ahead of time if any plugin is listening for
	 * PlayerLoginEvent, and then spawns that same object after the configuration
	 * phase is done. Returns null if that did not happen.
	 */
	static Player getEarlyPlayer(Object connection) {
		try {
			Object serverPlayer = field_Connection_savedPlayer.get(connection);
			return serverPlayer != null ? (Player) method_ServerPlayer_getBukkitEntity.invoke(serverPlayer) : null;
		} catch (ReflectiveOperationException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	/**
	 * The channel list of the configuration phase is passed on to the player when it
	 * spawns, channels can't be added to the player itself before then.
	 */
	@SuppressWarnings("unchecked")
	static Collection<String> getPluginChannels(Object configurationConnection) {
		try {
			return (Collection<String>) method_ConfigurationConnection_channels.invoke(configurationConnection);
		} catch (InvocationTargetException | IllegalAccessException ex) {
			throw Util.propagateReflectThrowable(ex);
		}
	}

	/**
	 * WebSocket connections have their own compression, so keep the server from
	 * installing the vanilla one. Must be called before the login is accepted.
	 */
	static void injectCompressionDisable(Channel channel) {
		ChannelPipeline pipeline = channel.pipeline();
		if (field_LoginPacketListener_requestedCompressionThreshold != null) {
			// Since 26.4 the client is told what to enable by the login finished packet,
			// ViaBackwards acts on that by itself for older clients
			try {
				field_LoginPacketListener_requestedCompressionThreshold.set(
						method_Connection_getPacketListener.invoke(pipeline.get("packet_handler")),
						OptionalInt.empty());
			} catch (ReflectiveOperationException ex) {
				throw Util.propagateReflectThrowable(ex);
			}
			return;
		}
		// The server looks up the vanilla frame codecs by name to install compression, but
		// they are not in the pipeline of an Eaglercraft player
		if (pipeline.get("splitter") == null && pipeline.get("prepender") == null) {
			pipeline.addFirst("prepender", new ChannelHandlerAdapter() {
			});
			pipeline.addFirst("splitter", new CompressionRemover());
		}
	}

	private static class CompressionRemover extends ChannelInboundHandlerAdapter {

		@Override
		public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
			// Fired immediately after the handlers were added, so they never see any data
			if (evt instanceof Enum<?> e && "COMPRESSION_THRESHOLD_SET".equals(e.name())) {
				ChannelPipeline pipeline = ctx.pipeline();
				for (String name : new String[] { "decompress", "compress", "prepender", "splitter" }) {
					if (pipeline.get(name) != null) {
						pipeline.remove(name);
					}
				}
				return;
			}
			super.userEventTriggered(ctx, evt);
		}

	}

}
