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

package net.lax1dude.eaglercraft.backend.server.base.message;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.EventLoop;
import net.lax1dude.eaglercraft.backend.server.base.pipeline.BufferUtils;
import net.lax1dude.eaglercraft.v1_8.socket.protocol.GamePluginMessageProtocol;

/**
 * For 1.8 to 1.12.2 clients on a 1.13+ server, which doesn't accept the channel
 * names those clients use. Reads and writes the plugin message packets before
 * they can reach the server or ViaVersion.
 */
public class InjectedLegacyMessageController extends LegacyMessageController {

	private final Channel channel;
	private final int clientPacketId;
	private final int serverPacketId;
	private volatile ChannelHandlerContext context;

	private InjectedLegacyMessageController(GamePluginMessageProtocol protocol, ServerMessageHandler handler,
			Channel channel, int minecraftProtocol, EventLoop eventLoop, int defragSendDelay, int maxPackets) {
		super(protocol, handler, eventLoop, defragSendDelay, maxPackets, false);
		this.channel = channel;
		if (minecraftProtocol < 107) {
			// 1.8
			this.clientPacketId = 0x17;
			this.serverPacketId = 0x3F;
		} else {
			// 1.9 - 1.12.2
			this.clientPacketId = minecraftProtocol == 335 ? 0x0A : 0x09;
			this.serverPacketId = 0x18;
		}
	}

	public static boolean isSupported(int minecraftProtocol) {
		return minecraftProtocol >= 47 && minecraftProtocol <= 340;
	}

	static InjectedLegacyMessageController inject(GamePluginMessageProtocol protocol, ServerMessageHandler handler,
			Channel channel, int minecraftProtocol, int defragSendDelay, int maxPackets) {
		InjectedLegacyMessageController controller = new InjectedLegacyMessageController(protocol, handler, channel,
				minecraftProtocol, defragSendDelay > 0 ? channel.eventLoop() : null, defragSendDelay, maxPackets);
		InjectedMessageController.injectHandler(channel, controller.new Handler());
		return controller;
	}

	@Override
	protected void sendData(String channelName, byte[] data) {
		ChannelHandlerContext ctx = context;
		if (ctx != null && channel.isActive()) {
			ByteBuf buf = channel.alloc().buffer(data.length + 32);
			BufferUtils.writeVarInt(buf, serverPacketId);
			BufferUtils.writeMCString(buf, channelName, 20);
			buf.writeBytes(data);
			ctx.writeAndFlush(buf, ctx.voidPromise());
		}
	}

	private class Handler extends ChannelInboundHandlerAdapter {

		@Override
		public void handlerAdded(ChannelHandlerContext ctx) {
			context = ctx;
		}

		@Override
		public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
			if (msg instanceof ByteBuf buf && handleMessage(buf)) {
				buf.release();
				return;
			}
			ctx.fireChannelRead(msg);
		}

	}

	private boolean handleMessage(ByteBuf buf) {
		int start = buf.readerIndex();
		if (!buf.isReadable() || buf.getByte(start) != clientPacketId) {
			return false;
		}
		try {
			buf.skipBytes(1);
			String channelName = BufferUtils.readMCString(buf, 20);
			if (PlayerChannelHelper.isEaglerChannel(channelName)) {
				byte[] data = new byte[buf.readableBytes()];
				buf.readBytes(data);
				readPacket(channelName, data);
				return true;
			}
		} catch (IndexOutOfBoundsException ex) {
			// Let the server deal with it
		}
		buf.readerIndex(start);
		return false;
	}

}
