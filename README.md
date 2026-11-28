# Soulbound  (formerly Sternritter / Schrift)

26 awakened powers (A–Z). Every power has a **normal** ability and an **ultimate**.
Paper 1.21.4+, Java 21. Needs the resource pack (`Soulbound-ResourcePack.zip`) for the custom items, HUD icons and VFX.

## How the server owner starts it
1. Install the plugin + resource pack, grind your SMP for as many days as you like. **Nothing awakens on join.**
2. When you are ready type **`/awaken`** (operators only). Everyone online without a power gets the countdown
   (`awaken-delay-seconds`, default 60 s) and later joiners get it on join. `/awaken off` stops it again.
3. Each player picks a mystery card in the Awakening GUI → receives their **Soul Relic**.
4. Put the Soul Relic on a Netherite Sword in the inventory (or hold the sword and `/powers bind`) → **Soulbound Blade**, unlocks the ultimate.

## Commands
| Command | Who | What |
|---|---|---|
| `/awaken [off]` | op | start / stop the server-wide Awakening |
| `/soulbound list blades` | **everyone** | read-only GUI with all 26 blades + descriptions (nothing can be taken) |
| `/soulbound keybind` | **everyone** | show your keys |
| `/soulbound keybind normal <1\|2\|3>` | **everyone** | normal-ability key |
| `/soulbound keybind ultimate <1\|2\|3>` | **everyone** | ultimate key (can never equal the normal key) |
| `/powers`, `/powers bind` | everyone | your power / forge your blade |
| `/soulbound give <player> <relic\|blade\|fragment> [A-Z]` | op | e.g. `/soulbound give notvoid_ blade A` |
| `/soulbound set / remove / reroll / awaken / souls / cd / nocd / stopult / status / list / reload` | op | admin tools |

Keybinds (hold your relic/blade in the main hand): **1 = Shift + F**, **2 = Shift + Right-Click**, **3 = Shift + R**.
Defaults: normal = 2, ultimate = 1.
*Minecraft has no "R" key event the server can see* – option 3 listens for **Shift + the Drop key** (Q by default).
Rebind "Drop Selected Item" to **R** in Minecraft's Controls and it is exactly Shift + R. Soulbound items can never actually be dropped.

Two ultimates use plain **right-click with the blade** (not sneaking): Cataclysm (Q – throw a boulder) and World Warp (W – blink).
Colossus (T) only punches foes **you** hit, and randomly makes the foe you hit grow for 2 seconds.

## Soul tiers
Souls are ½-soul steps from 1 to 3. Tier I = 1–1.5, Tier II = 2–2.5, Tier III = 3. Higher tier = more damage / range / duration and a milder cooldown
(`tier-cooldown-multipliers`, default 1.0 / 0.9 / 0.8). A small badge in front of the ability icons shows your tier and souls (`✦ TIER III ◆◆◈`).

## HUD
Action bar: `[normal icon] READY      [ultimate icon] READY` – 52 pixel icons (26 normal + 26 ultimate).
Icons dim while on cooldown and show the timer; the ultimate shows `LOCKED`, the remaining time while active.

## Cooldowns & durations
Normal abilities 45 s – 1:30 (mobility/warp = 60 s, light = 45 s, heavy = 75–90 s). Ultimates 15–20 min base.
Ultimate duration is 60 s – 2 min base and always clamped to 60–300 s after tier scaling. Full table: **POWERS.md**.

## Build
`./build.sh` (Maven, Java 21) → `target/Soulbound.jar`, or push to GitHub – the included Action builds it.
Regenerate the resource pack with `python3 tools/gen_assets.py` (needs Pillow) and zip the `resourcepack/` folder contents.

## Data
Player data lives in `plugins/Soulbound/data.yml`. If `plugins/Sternritter/data.yml` exists and Soulbound has no data yet, it is imported automatically.
