<div align="center">

# HucznyEnderChest

### An enderchest plugin that you can set however you want!

<img src="https://img.shields.io/badge/VERSION-1.6.0-blue?style=for-the-badge" alt="Version" /> <img src="https://img.shields.io/badge/MINECRAFT-1.16%20--%2026.4.1-yellow?style=for-the-badge" alt="Minecraft" /> <img src="https://img.shields.io/badge/CUSTOMIZATION-FULL-brightgreen?style=for-the-badge" alt="Full Customization" /> <a href="https://discord.gg/JpbpRBqSjV"><img src="https://img.shields.io/badge/DISCORD-JOIN%20SERVER-5865F2?style=for-the-badge&logo=discord&logoColor=white" alt="Discord" /></a>

---

</div>

<div align="center">

# Install

</div>

1. **Download** the jar from the Download tab.
2. **Drop** it into the server's `plugins/` folder.
3. **Restart** the server (do not use `/reload` in production).

<div align="center">

# Main important things

</div>

- Edit how **everything** looks
- **Who** have access to **what**
- Create **infinite amount** of **enderchests** which you can fully configure
- **Blacklist** some items (if you want to)
- Configure on-action **sounds**

<div align="center">

# Compatibility

</div>

- This plugin is a **standalone** which means __NO OTHER PLUGINS REQUIRED__ (i would recommend permission plugin tho)
- It was built on **Java 21**, mostly tested on **Java 21**, **1.21.4** and **Java 25**, **26.3** (also Java 21 is **required** at least)
- Since **1.6** version it also comes with `legacy` version which works even with **Java 8** & **1.16**
- You can view our [bStats](https://bstats.org/plugin/bukkit/HucznyEnderChest/35737) to see who and where actually uses our plugin!

<div align="center">

# Some additional features

</div>

- **Admin view** for other enderchests (it has to be there)
- **Admin-bypass view** (where you can access other player's enderchests even if they dont have access to those)
- Use **different databases** (H2, SQLite, MySQL) — the JDBC drivers are **bundled**, nothing else to install
- **Automatic configuration validation** — broken materials, out-of-range slots, overlapping slots or selector entries pointing to unknown enderchest ids are reported in the console (and after `/aec reload` on the command output)
- Easily **migrate** between **databases** (you can use H2 and when you need to switch just configure MySQL in the config and migrate from H2 to MySQL whenever you want)
- Migrate from **Vanilla** (example: `/aec migrate Vanilla H2`)
- Easily **reload whole configuration** (literally everything you can edit it will be reloaded with one command, no restart required)
- bStats is working but you can always disable it in the config (`settings.metrics: false`)
- Update Checker is only at the server start which you can also disable in the config
- Some limitations for players (you can't use commands/chat/walk while having an enderchest opened) you can disable it in config
- Disable enderchest when being in Creative
- Cooldowns on opening enderchest and switching pages
- Folia supported (from 1.5 release) for someone maybe "main" not "additional" feature but it is what it is!

<div align="center">

# Commands

</div>

| Command | Description |
| --- | --- |
| `/enderchest` | Fast access to the Enderchests Menu |
| `/enderchest [player]` | Admin access to view other players' enderchests |
| `/enderchest [player] -unlock` | Also bypasses all player's permission |
| `/aenderchest clear` | Clears player's (or all players') enderchests |
| `/aenderchest clear [player]` | Clears player's all enderchests |
| `/aenderchest clear *` | Clears all players' all enderchests |
| `/aenderchest search` | Search between every enderchest based on item in hand |
| `/aenderchest search (item name)` | Search between every enderchest based on typed item |
| `/aenderchest search -strict` | Search between every enderchest based on item in hand's full NBT |
| `/aenderchest search -seeinsideshulker` | Search between every enderchest based on item in hand but also sees what's inside shulker boxes |
| `/aenderchest migration [old format] [new format]` | Easily migrate between different storage formats |
| `/aenderchest reload` | Reload plugin's configuration |

You can edit sub-commands in language config  
Aliases: `/ec`, `/hucznyec`, `/hucznyenderchest` & `/aec`, `/ahucznyec`, `/ahucznyenderchest`

<div align="center">

# Permisisions

</div>

| Permission | Description |
| --- | --- |
| `hucznyenderchest.command` | Access to `/enderchest` command |
| `hucznyenderchest.<rank>` | Access to enderchest pages |
| `hucznyenderchest.others` | View other players' enderchests |
| `hucznyenderchest.others.modify` | Modify other players' enderchests |
| `hucznyenderchest.others.unlock` | Access to `-unlock` flag |
| `hucznyenderchest.others.exempt` | Bypass players from having other admins to view their enderchests |
| `hucznyenderchest.others.exempt.modify` | Bypass players from having other admins to modify their enderchests |
| `hucznyenderchest.admin` | Access to `/aenderchest` and all sub-commands + Update Info |

<div align="center">

# Build from source

</div>

1. **Requirements:** JDK 21+ and Maven 3.9+.
2. `mvn clean package` — runs the unit tests and produces `target/HucznyEnderChest-<version>.jar`.
3. `mvn test` alone runs only the unit tests (no server required).
