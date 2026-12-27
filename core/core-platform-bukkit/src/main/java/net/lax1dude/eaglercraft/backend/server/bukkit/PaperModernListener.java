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

import java.util.concurrent.CompletableFuture;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;

import io.netty.channel.Channel;
import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.lax1dude.eaglercraft.backend.server.adapter.IPipelineData;
import net.lax1dude.eaglercraft.backend.server.adapter.PipelineAttributes;
import net.lax1dude.eaglercraft.backend.server.bukkit.async.PlayerPostLoginInjector;
import net.md_5.bungee.api.chat.BaseComponent;

/**
 * Replaces {@link PlayerPostLoginInjector} on servers that have a configuration
 * phase, which can be delayed without having to replace any server internals.
 */
class PaperModernListener implements Listener {

	private final PlatformPluginBukkit plugin;

	PaperModernListener(PlatformPluginBukkit plugin) {
		this.plugin = plugin;
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onAsyncPlayerPreLoginEvent(AsyncPlayerPreLoginEvent evt) {
		Channel channel = PaperModernUnsafe.getChannel(PaperModernUnsafe.getConnection(evt));
		PlayerPostLoginInjector.fireEventLoginInit(plugin, channel);
		BukkitLoginData loginData = new BukkitLoginData(
				channel.attr(PipelineAttributes.<IPipelineData>pipelineData()).get());
		plugin.loginInitializer.initializeLogin(loginData);
		if (loginData.eaglerPlayerProperty != (byte) 0 || loginData.texturesPropertyValue != null) {
			PlayerProfile profile = evt.getPlayerProfile();
			if (loginData.texturesPropertyValue != null) {
				profile.setProperty(new ProfileProperty("textures", loginData.texturesPropertyValue,
						loginData.texturesPropertySignature));
			}
			if (loginData.eaglerPlayerProperty != (byte) 0) {
				profile.setProperty(new ProfileProperty("isEaglerPlayer",
						loginData.eaglerPlayerProperty == (byte) 2 ? "true" : "false"));
			}
			evt.setPlayerProfile(profile);
		}
	}

	@EventHandler(priority = EventPriority.LOWEST)
	public void onAsyncPlayerConfigureEvent(AsyncPlayerConnectionConfigureEvent evt) {
		PlayerConfigurationConnection conn = evt.getConnection();
		Object connection = PaperModernUnsafe.getConnection(conn);
		Channel channel = PaperModernUnsafe.getChannel(connection);
		Player player = PaperModernUnsafe.getEarlyPlayer(connection);
		if (player == null) {
			plugin.logger().error("Player object is missing in the configuration phase, disconnecting "
					+ channel.remoteAddress());
			disconnect(conn, null);
			return;
		}
		plugin.forEachChannel(PaperModernUnsafe.getPluginChannels(conn)::add);
		BukkitPlayer.PreJoinState preJoin = new BukkitPlayer.PreJoinState((msg) -> disconnect(conn, msg),
				conn.getClientAddress(), PaperModernUnsafe.getProtocolVersion(connection));
		// The configuration phase won't continue until this handler returns
		CompletableFuture<Void> future = new CompletableFuture<>();
		channel.closeFuture().addListener((f) -> future.complete(null));
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			try {
				PlayerPostLoginInjector.fireEventLoginPost(plugin, player, channel, preJoin, (res) -> {
					try {
						if (res.isCancelled()) {
							disconnect(conn, res.getMessage());
						}
					} finally {
						future.complete(null);
					}
				});
			} catch (Throwable t) {
				future.completeExceptionally(t);
			}
		});
		try {
			future.join();
		} catch (RuntimeException ex) {
			disconnect(conn, null);
			throw ex;
		}
	}

	private static void disconnect(PlayerConfigurationConnection conn, BaseComponent message) {
		conn.disconnect(LegacyComponentSerializer.legacySection()
				.deserialize(message != null ? message.toLegacyText() : "Connection Closed"));
	}

}
