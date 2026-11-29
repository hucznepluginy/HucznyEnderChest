A fully customizable plugin that allows you to manage enderchests on your server!

# Install:

1. **Download** the jar from the Download tab.
2. **Drop** it into the server's `plugins/` folder.
3. **Restart** the server (do not use `/reload` in production).

# Main important things:

- Edit how **everything** looks
- **Who** have access to **what**
- Create **infinite amount** of **enderchests** which you can fully configure
- **Blacklist** some items (if you want to)
- Configure on-action **sounds**

# Compatibility:

- This plugin is a **standalone** which means __NO OTHER PLUGINS REQUIRED__ (i would recommend permission plugin tho)
- It was built on **Java 21**, mostly tested on **Java 21**, **1.21.4** and **Java 25**, **26.3** (also Java 21 is **required** at least)

# Some additional features:

- **Admin view** for other enderchests (it has to be there)
- **Admin-bypass view** (where you can access other player's enderchests even if they dont have access to those)
- Use **different databases** (H2, SQLite, MySQL)
- Easily **migrate** between **databases** (you can use H2 and when you need to switch just configure MySQL in the config and migrate from H2 to MySQL whenever you want)
- Easily **reload whole configuration** (literally everything you can edit it will be reloaded with one command, no restart required)
- bStats is working but you can always disable it in the config
- Update Checker is only at the server start which you can also disable in the config

# Commands:

| Command | Description |
| --- | --- |
| `/enderchest` | Fast access to the Enderchests Menu |
| `/enderchest [player]` | Admin access to view other players' enderchests |
| `/enderchest [player] -unlock` | Also bypasses all player's permission |
| `/aenderchest migration [old format] [new format]` | Easily migrate between different storage formats |
| `/aenderchest reload` | Reload plugin's configuration |

You can edit sub-commands in language config  
Aliases: `/ec`, `/hucznyec`, `/hucznyenderchest` & `/aec`, `/ahucznyec`, `/ahucznyenderchest`

# Permisisions:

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
