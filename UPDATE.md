# EaglercraftXServer 1.1.2: Minecraft 26.x update

This update makes EaglercraftXServer and all of its plugins work with Minecraft 26.2, 26.4 and 26.4.1. It also fixes a number of older bugs, many of which affected 1.12.2 as well.

## Updating

1. Compile the JARs with `build_all.sh` (or `build_all.bat` on Windows).
2. Stop the server, and replace **all** of the Eaglercraft plugins you use, on the proxy and on the backend servers. Some of the BackendRPC fixes change what is sent between them, so don't mix old and new JARs.
3. If you use EaglerXBackendRPC with backend servers on 1.13 or newer, set `use_modernized_channel_names` to `true` in `settings.cfg` on the proxy.
4. Start the server. No other config changes are needed.

## Supported versions

| Platform | Versions |
| --- | --- |
| Paper | 26.2 and newer (tested on 26.2, 26.4 and 26.4.1), and 1.12.2 and older as before |
| Velocity, BungeeCord | Tested with 26.4.1 servers behind them, and 26.4.1, 26.4, 26.2, 1.12.2 and 1.8.8 clients |
| Eaglercraft clients | 26.4, 26.2, 1.12.2, 1.8 and 1.5.2. Clients older than the server need ViaVersion and ViaBackwards, plus ViaRewind for 1.8, and EaglerXRewind as well for 1.5.2 |

Server versions between 1.13 and 26.1 are still not recommended when the plugin is installed directly on the server.

## What's new

- Support for Paper 26.2 and newer, older servers still use the existing code
- Eaglercraft clients on 1.20.2 and newer can join through BungeeCord
- Compression works on proxies with 26.4 and newer clients
- The plugins no longer load as legacy plugins on modern servers
- The startup log no longer recommends downgrading to 1.12.2 on supported Paper versions

## Bug fixes

### Joining and leaving

- Fixed clients using ViaVersion being unable to join Paper 26.4 and newer
- Fixed ghost players after a connection is lost during login
- Fixed kick messages at the end of the login being lost on 1.20.2 and newer
- Fixed the Minecraft protocol version of Java players always being reported as 47 (1.8) on Paper

### Voice chat

- Fixed voice not connecting when two players join or call at the same time
- Fixed voice stopping when entering the Nether or respawning in another world
- Fixed voice and BackendRPC stopping on Velocity after a failed `/server`

### Skins, web views, cookies and messages

- Fixed messages sent to V3 and V4 clients while they log in being lost on Bukkit
- Fixed messages to and from V3 and V4 clients on 1.13+ servers
- Fixed players being kicked for using a web view that a plugin displayed
- Fixed texture requests from V5 clients for unknown players not getting a response
- Fixed `clearCookieData` always throwing a NullPointerException
- Fixed registering or releasing a list of notification icons always failing

### EaglerXBackendRPC

- Fixed players on 1.13+ clients being kicked because of legacy channel names
- Fixed problems when a player who is already online logs in again
- Fixed custom pause menus without custom icons
- Fixed empty voice player lists
- Fixed close listeners not being called when a player leaves
- Fixed bugs when converting chat components

### MOTD

- Fixed MOTD requests using the query rate limit instead of their own
- EaglerMOTD: Fixed `max_sockets_per_ip` not being enforced
- EaglerMOTD: Fixed the default player list not being restored

## Known issues

- After switching servers with `/server`, voice stops on the 26.4 client. Press the voice button until voice is off and then on again to fix it.
- Eaglercraft clients cannot join servers that are in online mode, this is intentional.

## Testing

Tested with automated clients on Paper 1.12.2, 26.2, 26.4 and 26.4.1, through Velocity and BungeeCord, and with every plugin installed. The real 1.12.2, 26.2 and 26.4 browser clients were tested as well, including voice between two 26.4 clients.

Not tested yet:

- Logging in to an online mode server with a real Minecraft account, only a local replacement for Mojang's login server was used
- Voice between players on different networks
- Voice on a real client after `/server` with `voice_backend_relayed_mode` enabled
