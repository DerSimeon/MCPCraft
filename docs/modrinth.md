![MCPCraft: a copper robot building a house while two players watch](https://cdn.modrinth.com/data/wX7VM0Xi/images/70d712a5b1d1d450c851fce5b45ec95233d515fb.webp)

MCPCraft puts an [MCP](https://modelcontextprotocol.io) server inside Minecraft. Connect Claude or any other MCP client to your running game and it can look around, walk, mine, craft, build, run commands and tell you why your server lags.

It is one jar. You don't need Fabric API, a Kotlin mod or a separate program.

## What you can ask for

![A player asks for 16 oak logs and the robot collects them](https://cdn.modrinth.com/data/wX7VM0Xi/images/5690926c9026ce67c7328a395f2740c4c09753b7.webp)

- **"Get me 16 oak logs."** The AI finds them, mines them and picks them up. When it crafts, it makes the missing parts first, down to the crafting table.
- **"Build a small hut next to me."** It writes a plan, checks the size and the materials, then builds block by block and repairs mistakes. Sponge schematics work too.
- **"Why is this so slow?"** `getdiagnostic` returns FPS, frame times, TPS, tick times and entity counts, with a warning when something is off.
- **"Where was my base?"** Places, goals and a map are saved per world.

There are about 120 tools in total.

![The robot next to a half-built house with outlines of the missing blocks](https://cdn.modrinth.com/data/wX7VM0Xi/images/ab5b244efc18bff46db85f7418ec740e4f45000a.webp)

![The robot in a crowded pig pen, next to the output of getdiagnostic](https://cdn.modrinth.com/data/wX7VM0Xi/images/805a104b3c782b845d7aa1c7b8bbee42c7ab4051.webp)

## Setup

1. Put the jar into `mods` and start the game.
2. Copy the token from `config/mcpcraft.json`. The mod creates it on the first start.
3. Add the server to your MCP client. In Claude Code:

```sh
claude mcp add --transport http mcpcraft http://127.0.0.1:25599/mcp --header "Authorization: Bearer TOKEN"
```

If your client only speaks stdio, let it run `java -jar` with the same jar. It finds the running game and the token on its own.

Minecraft 1.21.11 needs Java 21, and 26.1 and newer need Java 25.

## You stay in charge

![A player holds up a hand to stop the robot](https://cdn.modrinth.com/data/wX7VM0Xi/images/a05c2212e38580fb797f1cb32480a71d22f1a3bc.webp)

- `/mcpcraft pause` stops the AI from acting, `/mcpcraft resume` lets it continue and `/mcpcraft stop` ends what it is doing.
- The mod listens on your own computer only and wants the token for every request. It sends nothing anywhere by itself. What the AI reads from your game goes to the MCP client you connect.
- Every group of tools has a switch in `config/mcpcraft.json`. Clicking through menus and the developer tools are off by default.

**Server owners:** `run_command` is on by default and has operator rights. Switch off what the AI doesn't need before you use it on a server.

**On a server that isn't yours, ask first.** The AI acts on its own, which many servers count as cheating.

**No X-ray and no PvP without the server's permission.** On someone else's server the AI only learns about blocks, mobs and players you could see from where you stand, and it can't fight or aim at players. A server can allow each of these with a data pack. It doesn't need the mod for that. The files go into `data/mcpcraft/tags/block` and each contains `{"values": ["minecraft:stone"]}`:

- `allow_hidden_blocks.json`
- `allow_hidden_entities.json`
- `allow_pvp.json`

## Where it runs

It works in singleplayer and on dedicated servers. On a dedicated server you get the server's tools only. On someone else's server you get the client's tools only.

## Credits and use of AI

The tool names, path planner and parts of the bot come from [mcpfabric](https://github.com/denfry/mcpfabric) by denfry (MIT).

MCPCraft is made to be used with an AI, and its code, this page, the icon and the pictures were largely made with one.
