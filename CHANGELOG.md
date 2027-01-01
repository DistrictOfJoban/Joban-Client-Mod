# JCM v2.3.3 for MTR 4.0.5 has been released!

Happy New Year!  
This release focuses on more bug fixes and minor QOL.  
Players using v2.3.2 are advised to update immediately, as it contains a crash fix.

## General
- **Important: Fix JSON PIDS Preset potentially crashing the game. (Since v2.3.2)**
- Dashboard tooltip now shows siding acceleration/deceleration.

## Scripting
- Directory traversal at the beginning of a resource path (`../`) is now interpreted as a relative path instead of absolute, reducing the need for an explicit `Resources.idr()`.
- Allow passing a parameter set of `x: float, y: float, z: float` to `QuadDrawCall.cornerX` methods, instead of always needing to wrap in a Vector3f.

## Translations
Thanks to the following people who have contributed translations for this release! (No particular order):
- ianoh038-ops (ja_jp)

Translations for JCM is now hosted on [ZiYue's Weblate](https://weblate.ziyuesinicization.site/projects/joban-client-mod/)

**Download:**  
You can download this release on [Modrinth](https://modrinth.com/mod/jcm), [CurseForge](https://curseforge.com/minecraft/mc-mods/jcm) or [GitHub](https://github.com/DistrictOfJoban/Joban-Client-Mod/releases)