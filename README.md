# ShivajiFFA

A Paper FFA plugin with public lobby menus, configurable arenas and kits, protected arena joins, streamed arena regeneration, player preferences, and persistent combat statistics.

## Requirements and build

- Paper 1.21.4 (or a compatible Paper 1.21.x server) and Java 21.
- Maven 3.9 or newer.

Build from this directory:

```sh
mvn clean package
```

Copy `target/ShivajiFFA-1.4.9.jar` into the server's `plugins/` folder and restart. FFA arena, kit, and regeneration administration requires `ffa.admin` (operators by default); duel template, spawn, and kit administration requires `duel.admin` (operators by default). The lobby, settings, practice, stats, spawn, duel, and party entry points are public by default.

## First-time setup

1. Stand at the desired lobby location and run `/ffa setspawn`.
2. Stand at each arena's player spawn and run `/ffa setarena <name>`.
3. Optionally create kits: hold the desired items, armor, and offhand item, then run `/ffa kitcreate <kitname>`. Assign one with `/ffa setkit <kitname> <arena>`.
4. Optionally set an arena icon with `/ffa iconarena <arena> <item>`.
5. Edit `plugins/ShivajiFFA/config.yml` to set `server-name`, `server-address`, `scoreboard.title`, `scoreboard.lines`, `tab.header`, and `tab.footer`. The default sidebar and tab use a cyan/green/white style with colored accents. Scoreboard and tab templates support MiniMessage, including gradients, rainbow, and transitions; legacy `&`/`§` colors and `&#RRGGBB` hex colors are also accepted, including alongside MiniMessage tags. Placeholders are listed below.

## Public commands

| Command | Purpose |
|---|---|
| `/ffa` | Open the arena selector. |
| `/totempractice` | Open the random-slot Totem Practice reaction game. |
| `/settings` | Toggle your sidebar and player visibility preferences. |
| `/stats` | Open your stats profile, including your own player-skin head. |
| `/spawn` | Return to the configured lobby, including from an arena. |
| `/ffareload` | Reload ShivajiFFA and its configuration (operators by default); live queues and party invitations reset. |
| `/kiteditor` | At spawn, open the personal FFA/duel kit editor. |
| `/ffa spawnmanager` | Configure spawn protection (admin). |
| `/duel menu` | Open the separate duel mode and kit queue GUI. |
| `/duel queue [kit]` | Join the solo 1v1 queue using a duel kit. |
| `/duel leave` | Leave the queue or forfeit an active duel. |
| `/duel help` | Show duel command usage. |
| `/party menu` / `/party create` | Open the party GUI or create a party. The lobby Party item opens the GUI; its center item creates a party. |
| `/party invite <player>` / `/party accept` | Send an invitation or accept the newest one. Invitations last 60 seconds; use the Party Invites hand item to see each inviter and accept by clicking. |
| `/party queue [kit]` | Start an everyone-for-themselves duel using all online party members (2–20). Only the leader can start it; no opposing party is needed. |
| `/party leave` | Leave your party or disband it if you are the leader. |

## Admin commands

| Command | Purpose |
|---|---|
| `/ffa setspawn` | Set lobby location to your current position. |
| `/ffa setarena <name>` | Create/update an arena at your current position. |
| `/ffa setkit <kit> <arena>` | Assign a saved kit to an arena. |
| `/ffa delarena <name>` | Delete an arena definition. |
| `/ffa iconarena <arena> <item>` | Change the arena selector's icon using a Bukkit material name. |
| `/ffa wand` | Get an FFA-only marked gold axe for regeneration region selection. |
| `/ffa regencreate <arena>` | Start a streamed snapshot of the selected region; snapshot data is stored in `regensave.yml` and capture progress is announced in 10% milestones. |
| `/ffa regenarena <arena> <time>` | Schedule resets; bare numbers mean minutes (`5` = 5 minutes). Suffixes: `5s`, `5m`, `1h`, `2d` (maximum 7 days). |
| `/ffa regenarena reset <arena>` | Start a manual restore; progress and completion are announced. |
| `/ffa delregen <arena>` | Remove the reset snapshot and timer. |
| `/ffa kitcreate <name>` | Save an FFA-only kit in `kits.yml`. |
| `/ffa kitedit <name>` | Edit a kit globally; edits save when the menu closes. Slots 0–35 are inventory, 36–39 armor, and 40 offhand. |
| `/ffa kitdelete <name>` | Delete an FFA kit. |
| `/dueladmin wand` | Get a separate duel selection wand; left-click pos1 and right-click pos2. |
| `/dueladmin create <name>` | Capture the selected region as an independent duel template. |
| `/dueladmin spawn <name> <1|2>` | Save a team spawn inside the duel template. |
| `/dueladmin waitspawn` | Set the temporary waiting location used while a duel arena is generated. |
| `/dueladmin clearwaitspawn` | Remove the temporary waiting location and use the main spawn instead. |
| `/dueladmin delete <name>` | Delete the duel template and its spawn configuration. |
| `/dueladmin kitcreate <name>` / `/dueladmin kitdelete <name>` | Save or delete a duel-only kit in `duelkits.yml`. |
| `/dueladmin list` | List duel templates and duel kits. |
| `/dueladmin reload` | Reload ShivajiFFA; requires `shivajiffa.reload`. |
| `/duelsadmin kitbinder` | Open the kit-first, arena-second GUI to bind each duel kit to one arena. |
| `/duelsadmin managearena` | Open arena management: toggle block break/place/drops, player item drops, explosions, PvP, hunger; edit title, subtitle and arena lore. These properties are saved in `duel-arena-properties.yml` against the captured arena template and applied to every copy. Text prompts accept a title, subtitle (`%kit%` placeholder supported), and lore/description; type `cancel` to abort an edit. |

## Duels setup

Duels have independent templates, spawns, and kits. They do not read or modify FFA arena, kit, or regeneration files. Build the arena physically in any loaded world where you can edit blocks (a dedicated build/creative world is recommended); it is **not** built in the generated duel instance world. Grant `duel.admin` (operators by default), stand in that same world, get the duel-only selection axe with `/dueladmin wand`, left-click one corner and right-click the opposite corner around the entire arena footprint, then run `/dueladmin create <name>`. Include the floor, walls, ceiling if needed, and the whole playable space; captured air is copied too. Wait for the capture-complete message. Then stand at each arena start **inside the captured bounds** and run `/dueladmin spawn <name> 1` and `/dueladmin spawn <name> 2`. Solo matches start after a 5-second countdown; party free-for-all matches start after a 10-second countdown. Party participants are split as evenly as possible between spawn 1 and spawn 2. Re-capturing a template clears its old spawns, so set both again afterward. Save at least one duel kit with `/dueladmin kitcreate <kit>` while holding the intended inventory, armor, and offhand. Use `/dueladmin list`, `/dueladmin kitdelete <name>`, or `/dueladmin delete <name>` to manage them. Duel template metadata/spawns/settings are stored in `duels.yml`, duel kits in `duelkits.yml`, kit-to-arena bindings in `duel-kit-bindings.yml`, arena rules/title/subtitle/lore in `duel-arena-properties.yml`, and captured maps in `duel-templates/`; legacy bindings and properties in `duels.yml` are migrated automatically. FFA regeneration remains in `regensave.yml`, FFA kits in `kits.yml`, and FFA arenas in `arenas.yml`. The lobby Duels sword opens only the 1v1 queue. The Party name tag opens the 27-slot party GUI; create a party in its center, then use the Party Invites hotbar item to accept invitations by clicking the inviter. Once in a party, the hotbar changes to Party Queue, Invite Player, leader-only Kick Player, and Party Settings. Selecting a kit from Party Queue starts a separate party-only free-for-all match immediately; every party member is an opponent of every other member. No other party is matched against them, and FFA kits/queues remain separate.

When a match starts generating, all participants are moved to the configured duel waiting spawn (`/dueladmin waitspawn`); after generation they are teleported into the copied arena. When the match ends, players are restored and sent to the main `/ffa setspawn` location. Matches copy the saved compressed block snapshot into a reserved, non-overlapping grid cell in the dedicated flat `ShivajiFFA_Duels` world (the name can be changed at `settings.instance-world` in `duels.yml`), in small tick batches. When a match ends, the isolated arena cell is asynchronously restored from the captured template (including air and broken/placed blocks) before the cell is eligible for reuse. Blocks can be edited during an active match; broken blocks do not drop items, and placements are removed by the end-of-match restore. If restore fails, that cell is held out of the reuse pool to avoid exposing a dirty arena. No FAWE/WorldEdit dependency is required. Spawn positions shift with their copy. The solo queue is strictly 1v1. Party Queue immediately starts a standalone free-for-all duel with all online members of that party: each player can fight every other player, and the match ends when one player remains. Kit/arena bindings are saved under `kit-arenas` in `duels.yml`; a bound kit can only use its assigned arena, while unbound kits can only use arenas not assigned to any kit. The copy-on-demand instance allocator remains per match, reusing completed arena cells. Parties must have at least 2 and can have at most 20 members. `settings.party-max-size` in `duels.yml` may be set between 2 and 20 to choose a lower server-wide cap; default `20` is the maximum, and `0` also resolves to 20. A leader can also receive a stricter `duel.party.limit.<n>` permission from `.2` through `.20`; the lower applicable cap is used. Duel deaths automatically respawn players directly at the configured lobby without waiting at the death screen. Eliminated players leave the party match on respawn. Duel scoreboards are separate from the FFA sidebar and honor the player's scoreboard preference. Duel arena blocks may be broken or placed during active matches; breaking blocks produces no drops, and the copy is restored from the saved template once the match ends. Players' inventories, armor, offhand, location, game mode, health, food, level, effects, and flight settings are restored when the match ends.

The captured duel template remains the source; configure both duel spawns inside the captured region. Template copies use an 8,192-block grid spacing and templates wider or deeper than 7,936 blocks are rejected to prevent overlap. The grid is bounded by world-coordinate/world-border limits, so “unlimited” means copies are created on demand and reused rather than a literal infinite world. Snapshot capture copies block states only, not tile-entity contents or entities.

## Scoreboard and tab customization

Defaults are written to `config.yml` on first startup. Stock 1.0.6 template values are migrated automatically to the new color style; customized values are left unchanged. Edit the templates and restart or reload the plugin to apply changes. Supported placeholders include `%server_name%`, `%server_address%`, `%player%`, `%online%`, `%mode%`, `%rank%`, `%elo%`, `%kills%`, `%deaths%`, `%kd%`, `%streak%`, `%best_streak%`, and `%emoji_player%`, `%emoji_players%`, `%emoji_rank%`, `%emoji_elo%`, `%emoji_kills%`, `%emoji_deaths%`, `%emoji_kd%`, `%emoji_streak%`, `%emoji_best_streak%`, `%emoji_network%`. Emoji assignments shuffle once when the plugin enables, then remain stable until restart.

Example title and line list:

```yaml
scoreboard:
  title: '<#62e4fe><bold>%server_name%</bold></#62e4fe>'
  lines:
    - '<#62e4fe><bold>%emoji_elo%</bold></#62e4fe> <white>Elo</white> <#62e4fe>%elo%</#62e4fe>'
    - '<#ff6b6b><bold>%emoji_kills%</bold></#ff6b6b> <white>Kills</white> <#ff6b6b>%kills%</#ff6b6b>'
```

The sidebar and `/stats` profile show rank, Elo, kills, deaths, K/D, current kill streak, and best kill streak. Statistics persist in `players.yml`. Arena kills award 10 Elo; deaths to another arena player remove 10 Elo (to a minimum of zero). Deaths increment the death count and reset the victim's current streak. Wins and losses are not displayed or updated by this release. The tab list uses each player's normal Minecraft skin head.

## Behavior and caveats

- The lobby hotbar keeps FFA and duel flows separate: party members see only Party Queue, Invite Player, Party Info, and a leader-only Kick Player or member-only Leave Party; FFA hand items are restored after the party ends. Party members cannot join FFA or claim FFA kits. These lobby items are inactive during FFA and duels. the FFA sword opens FFA selection and the Duels sword opens the 1v1 queue. Party hotbar items adapt to membership: Party and Party Invites before joining, then Party Queue, Invite Player, leader-only Kick Player, and Party Settings after joining. Party Settings offers party information and leader disband; invitation, online-player, and kick lists have pagination where needed.
- Duel kit menus close after selecting a kit; queued players see a queued title, and matched players see a joining title while the arena copy is prepared followed by the duel countdown. Duel kit menus show per-kit queued and playing player totals. Clicking a queued 1v1 kit again cancels that queue entry. The Party FFA kit selector starts its party match immediately rather than waiting for another party. Party member changes are blocked while any member is queued or in a match; party membership is capped at 20.
- The FFA arena selector and Totem Practice game use 27-slot menus. Totem targets can appear in any slot; a hit moves it to a different random slot and leaves gray glass in its previous slot.
- Arena joins clear the player's items before the assigned kit is applied. PvP/invulnerability protection lasts for five seconds, with a title countdown.
- Arena deaths clear drops and experience, and the player returns to the lobby on respawn.
- Arena snapshots restore block data. They do **not** capture tile-entity NBT such as chest contents, banners, signs, or spawner configuration. Review the region before enabling scheduled regeneration.
- Snapshot payloads are stored as compressed, Base64-encoded data in `plugins/ShivajiFFA/regensave.yml`. Existing `regens/<arena>.dat.gz` snapshots are imported automatically. A scheduled timer without a saved snapshot is skipped on startup; create one with `/ffa wand`, select the region, then run `/ffa regencreate <arena>`.
- There is no plugin-defined block-count cap. Capture and restore use compressed, run-length encoded streaming snapshots and adaptive batches (up to 32,768 blocks, with an approximately 8 ms per-tick work budget) rather than loading the entire region into memory. Practically, the region is still limited by world coordinates/build height, disk space, and processing time.
- On first startup after upgrading from an older version, saved intervals below 60 seconds are migrated to minutes once; use an explicit `s` suffix for short intervals, for example `/ffa regenarena arena 5s`.
- A restart restarts each configured regeneration interval from its full duration.
- This is a starter implementation rather than a full combat network stack: it does not provide world-boundary protection, multi-server synchronization, or ranked queues.


Players can edit a personal copy of any FFA or duel kit at spawn with `/kiteditor`. The green Save button stores the personal inventory, armor, and offhand for both FFA and duels; red Close discards unsaved changes; yellow Reset restores the global kit. Spawn protection blocks PvP, block changes, buckets, and explosions inside the configured radius and is managed with `/ffa spawnmanager`.
