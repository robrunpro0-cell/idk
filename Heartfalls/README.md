# HEARTFALL
*Every death costs everyone.*

One plugin: shared heart pool, lobby hub, tab list, sidebar scoreboard.

## Get the .jar (pick one)
**A. No installs (GitHub):** make a free GitHub repo, upload this folder, open the
**Actions** tab, run "Build Heartfall", download `Heartfall-jar` when it finishes.

**B. Locally:** install a JDK + Maven, edit the two versions in `pom.xml`
(`java.version`, `paper.version`) to match your Paper server, then `mvn package`.
The jar is `target/Heartfall.jar`.

## Install
1. Put `Heartfall.jar` in your server's `plugins/` folder, start the server once.
2. Edit `plugins/Heartfall/config.yml` (`server-name`, `server-ip`, `play-world`).
3. In-game as an OP: `/heartfall createhub` builds the lobby and sends you to it.
4. Players join in the hub, right-click the compass to enter the world.

## Commands
/hub, /play, /hearts, /hearts blame, /hearts add|remove|set <n>, /hearts newseason,
/heartfall createhub|sethub|reload
Permissions: `heartfall.admin`, `heartfall.build` (both default to OP)

## Bots
`/bots spawn [n]`, `/bots clear`, `/bots list` (needs `heartfall.admin`).
`bots.auto-spawn` in config.yml sets how many exist at startup (default 6).
Bots join/leave and chat in the server chat with a random rank. They don't have
bodies in the world, don't affect the heart pool, and are labelled [BOT] by default
(`bots.tag`). The tab/sidebar show them separately: "Online: 3 (+6 bots)".
