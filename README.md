<div align="center">

# Mayak

[English](README.md) · [Русский](README.ru.md)

**Paper survival toolkit with player menus, land claims, teleportation, trading, clans and moderation.**

[![Build](https://github.com/twiks228/Mayak/actions/workflows/build.yml/badge.svg)](https://github.com/twiks228/Mayak/actions/workflows/build.yml)
![Java](https://img.shields.io/badge/JDK-21-187F86)
![Paper](https://img.shields.io/badge/Paper-1.21.4_API-3959A3)
![Version](https://img.shields.io/badge/version-0.9.1-7953BD)

[Download Mayak-0.9.1.jar](https://github.com/twiks228/Mayak/releases/download/v0.9.1/Mayak-0.9.1.jar) · [Releases](https://github.com/twiks228/Mayak/releases) · [YAML](src/main/resources) · [Issues](https://github.com/twiks228/Mayak/issues)

</div>

**Compatibility.** Targets Java 21. Startup verified on RiftCore 26.4.1 (Paper, Java 25). This smoke test does not cover all in-game behavior.

## What changed

Use `/help` for commands available to you. Click a line to fill chat. `/help 2` changes pages and `/help home` finds a command. Edit [guide.yml](src/main/resources/guide.yml) to customize hints. Use `/lang ru`, `/lang en` or `/lang auto`. With language: auto in config.yml the server follows client locale. Open NexItems through `/settings`. AntiKiller staff can use `/ak` and `/antikiller`.

Button translations are in [labels.properties](src/main/resources/labels.properties). Some dynamic messages remain in Russian. Windows users can run build.cmd.



Players can manage homes, trade items, protect land and run clans from `/menu`. Staff can review reports and adjust server settings in `/admin`.

## Compatibility

**Target:** Paper for Minecraft Java Edition 1.21.4. The plugin declares API 1.21.4 and requires Java 21 or later. Use the Java version required by your server (Java 21 for Paper 1.21.4, Java 25 for Paper 26.1+).

| Server | Support |
| --- | --- |
| Paper 1.21.4 | Build target. No in-game validation for this release |
| Later Paper, Purpur and RiftCore | Candidates for testing on a staging server. No verified upper version limit |
| Older than 1.21.4 | Below the declared API version |
| Spigot / CraftBukkit | Paper AsyncChatEvent required |
| Folia, Fabric, Forge, Velocity, BungeeCord | Unsupported. Install on the Paper backend behind a proxy |

The language links above switch documentation only. For player messages set `language: en` or `language: ru` in `plugins/Mayak/config.yml` and run `/mayak reload`. The shipped default is Russian. Some menus have fixed labels.

## Install

1. Build the JAR below. GitHub’s source archives are for developers.
2. Stop the server and back up existing plugin data and databases.
3. Put one copy of `Mayak-0.9.1.jar` in `plugins/` and remove older copies of the same plugin.
4. Start Paper and check the log. Try `/menu` and, as an administrator, `/mayak debug`.

Edit the generated files in `plugins/Mayak/`. The [bundled templates](src/main/resources) are defaults for new installations. Merge example keys into existing YAML sections and use spaces for indentation.

## Player guide

| Area | Commands | Example |
| --- | --- | --- |
| Profile | `/menu`, `/settings`, `/notifications` | Read alerts and change personal settings |
| Travel | `/sethome base`, `/home base`, `/back` | Save a base and return to it |
| Land | `/region`, `/region market` | Manage access, sell or rent a plot |
| Economy | `/bal`, `/pay`, `/baltop` | Check balances and transfer coins |
| Trading | `/ah`, `/shop`, `/sell`, `/orders` | Browse auctions, manage shops or request materials |
| Clans | `/clan`, `/clan top` | Manage roles, treasury, base and upgrades |
| Rewards | `/kits`, `/daily`, `/events` | Claim rewards and join events |
| Moderation | `/report`, `/reports` | Submit a report or review the staff queue |

[All 107 commands and permissions](docs/COMMANDS.md)

**Invite a builder.** Stand inside your claim and run `/region invite Steve`. This immediately grants build access. Use `/region invite Steve list` to choose another plot or `/region remove Steve` to revoke access.

**Rent a house.** Right-click the core and select rental. Enter `1000 7` for a total of 1,000 coins over seven days. The tenant pays through `/region market`. The owner retains access and the core is locked for the rental period.

**Order diamonds.** Create an order in `/orders` and enter `DIAMOND 8 500`. Confirmation reserves 500 coins for all eight diamonds. A supplier delivers them from their main hand. Collect them in the orders menu.

## Configuration

| File | Settings |
| --- | --- |
| [config.yml](src/main/resources/config.yml) | Language, SQLite/MySQL, starting balance, homes, delays and kits |
| [protection.yml](src/main/resources/protection.yml) | Claim cores, TNT, flags and inactive claims |
| [regions.yml](src/main/resources/regions.yml) | Display areas. Use claim cores for protection |
| [rift.yml](src/main/resources/rift.yml) | Trading, clan upgrades, Discord and button overrides |
| [display.yml](src/main/resources/display.yml) | Chat, TAB and tags |
| [menus.yml](src/main/resources/menus.yml) and [interface.yml](src/main/resources/interface.yml) | Layout and icons |
| [community.yml](src/main/resources/community.yml) and [admin.yml](src/main/resources/admin.yml) | Gameplay and staff settings |
| [en.yml](src/main/resources/en.yml) and [ru.yml](src/main/resources/ru.yml) | Messages |

Example for new accounts in config.yml

```yaml
language: en
storage: sqlite
max-homes: 3
starting-balance: 250
delay: 5
```

Set a 48-hour auction window and a fixed iron buyback price in rift.yml

```yaml
market:
  hours: 48
  lots: 10
  orders: 5
  expand: 5000
  dynamic: false
buyback:
  IRON_INGOT: 30
```

Dynamic buyback ranges from 50% to 200% of the base price. Sellers set their own listing prices. Expired listings count toward the limit until reclaimed.

> [!WARNING]
> Inactive claim cleanup defaults to 11 months plus 14 days of warning. For permanent claims set `cleanup.enabled` to false in protection.yml before deployment.

### Administration

- Grant `mayak.use` for basic commands and `mayak.claim` for claims. Example quotas include `mayak.homes.10`, `mayak.claims.4`, `mayak.lots.20` and `mayak.orders.10`.
- Reserve `mayak.admin` and `mayak.claim.bypass` for trusted staff. Group management requires `j2k.admin`.
- In `/admin` select button editing, open the target menu within one minute and Shift + right-click a static button. Separate description lines with `|`. Overrides are stored under `buttons` in rift.yml.
- Apply changes with `/mayak reload`. Back up data and plan migration separately when changing storage. Discord is disabled by default. Configure the webhook only on the server.

Paper supplies Adventure and downloads Jedis 5.2.0 from Maven Central on first startup. SQLite works without Redis or MySQL. Install Vault, PlaceholderAPI or [J2KPerms](https://github.com/twiks228/J2KPerms) for their respective integrations.

## Build

Install a JDK 21 or newer. Check both `java -version` and `javac -version`. The wrapper downloads Maven 3.9.11 and dependencies on the first run. Each project builds independently.

```sh
git clone https://github.com/twiks228/Mayak.git
cd Mayak
```

| Platform | Command from the directory containing pom.xml |
| --- | --- |
| Windows PowerShell | `.\mvnw.cmd clean package` |
| macOS / Linux | `sh ./mvnw clean package` |
| System Maven | `mvn clean package` |

Output: **`target/Mayak-0.9.1.jar`**. The project compiles against Spigot API 1.21.4 with Java release 21. [GitHub Actions](https://github.com/twiks228/Mayak/actions) also produces build artifacts.

## Troubleshooting

- If Maven reports an unsupported release, check the JDK used by the wrapper with the `-v` option and correct JAVA_HOME.
- For dependency errors check Maven Central, Spigot, JitPack and ExtendedClip connectivity, then retry with `-U`.
- For startup errors check the first exception in `logs/latest.log`. Include the server build, plugin version, Java version and reproduction steps in your issue. Remove passwords, webhook URLs and player data before sharing logs.
