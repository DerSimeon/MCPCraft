![MCPCraft: a copper robot building a house while two players watch](docs/images/banner.webp)

# MCPCraft

MCPCraft puts an [MCP](https://modelcontextprotocol.io) server inside Minecraft. Connect Claude or any other MCP client
to your running game and it can look around, walk, mine, craft, build, run commands and tell you why your server lags.

It is one jar. You don't need Node, Fabric API or a Kotlin mod.

| Minecraft | Loaders | Java |
|---|---|---|
| 1.21.11 | Fabric, NeoForge | 21 |
| 26.1 to 26.1.2, 26.2, 26.3, 26.4, 26.4.1 | Fabric, NeoForge | 25 |

NeoForge for 26.4 and 26.4.1 is still in beta.

## Getting started

1. Put the jar for your Minecraft version and loader into `mods` and start the game.
2. Open `config/mcpcraft.json` and copy the token. The mod creates one on the first start.
3. Add the server to your client. In Claude Code:

   ```sh
   claude mcp add --transport http mcpcraft http://127.0.0.1:25599/mcp --header "Authorization: Bearer TOKEN"
   ```

4. Join a world and ask for something: "get me 16 oak logs", "build a small hut next to me", "why is this so slow?"

If your client only speaks stdio, let it start the same jar. It finds the running game and the token on its own:

```json
{ "mcpServers": { "mcpcraft": { "command": "java", "args": ["-jar", "/path/to/mcpcraft-fabric-0.1.0+26.4.1.jar"] } } }
```

When port 25599 is taken, the mod tries the next nine, so you can run two games at once. Stdio connects to the one you
started last.

## What it can do

![The robot waving from a crowded pig pen, next to the output of getdiagnostic](docs/images/lag.webp)

There are about 120 tools, listed in [docs/tools.md](docs/tools.md). The ones you will notice most:

- **Fetch and craft.** `collect_blocks` finds, mines and picks up blocks. `craft_item` also makes everything the recipe
  needs first, down to the crafting table.
- **Build.** The AI writes a plan, checks size and materials, then builds it block by block and repairs mistakes.
  Sponge schematics can be imported and exported.
- **Diagnose.** `getdiagnostic` returns FPS, frame times, TPS, tick times and entity counts, with a warning when
  something is off. The numbers in the picture come from a test world with about 2,000 pigs.
- **Remember.** Places, goals and a map are saved per world, so the next chat knows where your base is.
- **Script.** Long jobs can run as a small JavaScript program inside the game instead of hundreds of single calls.

## Keeping it on a leash

![Alex holding up a hand to stop the robot](docs/images/pause.webp)

`/mcpcraft pause` stops the AI from acting. It can still look and talk. `/mcpcraft resume` lets it continue, and
`/mcpcraft stop` ends what it is doing.

The server only listens on your own computer and wants the token for every request. Clicking through menus, the
developer tools and supervised actions are off until you turn them on.

**`run_command` is on by default and has operator rights.** On a dedicated server, switch off what the AI doesn't need
in `config/mcpcraft.json` first. All switches are in [docs/tools.md](docs/tools.md#settings).

On a server that isn't yours, ask before you connect an AI. It acts on its own, which many servers count as cheating.
There the AI only learns about blocks, mobs and players you could see from where you stand, and it can't fight players.
A server can [allow more](docs/tools.md#on-someone-elses-server) with a small data pack.

## Building it yourself

You need JDK 25.

```sh
./gradlew buildAll                    # all twelve jars into build/libs, plus tests and detekt
./gradlew :fabric-26.4.1:runClient    # development client
./gradlew :fabric-26.4.1:runRelease   # client with the finished jar, the way players run it
./gradlew :core:koverHtmlReport       # test coverage of core
```

| Folder | Contents |
|---|---|
| `core` | Protocol, path planning, memory, crafting, building and scripts. No Minecraft classes. |
| `mod/src/main` | The tools, compiled once for every version and loader |
| `mod/src/compat` | What differs between Minecraft versions: `until-26.2` before that release, `since-26.2` from it on |

Test clients start with the music off and the volume at half.

## Credits

The tool names, path planner and parts of the bot come from [mcpfabric](https://github.com/denfry/mcpfabric) by denfry.
See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

MCPCraft is under the [MIT license](LICENSE). It is not an official Minecraft product and is not approved by or
associated with Mojang or Microsoft.
