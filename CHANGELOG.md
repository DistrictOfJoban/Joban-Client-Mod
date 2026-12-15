# JCM v2.3.1 for MTR 4.0.5 has been released!

This release focuses on bug fixes and various scripting enhancements.

## General
- Add "Hide other players in vehicles" options in JCM Settings. (Fabric-only)
- JCM's "Vanilla Text" toggle is now moved to its individual settings instead of respecting MTR's "Use MTR Font" options.
  - It is enabled by default to ensure scripted content is displayed as intended by the author. You may turn it off as an alternative stylistic choice.
- Fix PIDS Projector clearing selected platforms in preview and on discard.
- Fix typing an alphabet into a numeric GUI text field could crash the client
- Fix inappropriately configured Sound Looper could repeatedly crash the server
- Fix Fare Saver's "Prefix"/"Currency" feature not working.
- Fix inconsistent behavior and bugs on Forge version, as compared to Fabric.
- Misc performance improvements

## Technical

### Scripting
- Add `QuadDrawCall.light()` for rendering the quad with a custom light value.
- Add `Text.alpha()`, `Texture.alpha()` and `QuadDrawCall.alpha()` to specify the alpha color component.
  - Overlapping translucent elements may cause depth sorting issue/render-order dependent, please use with care.
  - If a custom `renderType` is specified, ensure the `_TRANSLUCENT` variant is used.
- Add `EntityWrapper.isNoClip()`, `EntityWrapper.isDead()`, `EntityWrapper.ridingEntity()`, `PlayerEntityWrapper.health()` and `PlayerEntityWrapper.maxHealth()`
- Hot-reload will now clear ModelManager cache, allowing model to be reloaded without trigger a full resource pack reload.
- Revise Scripting Restriction list, most scripts should be unaffected.
- Change `ctx.setDebugInfo` to capture the string representation on invocation, so a mutable variable (Like `Vector3f`) would reflect the state when it is invoked.

- **Vehicle Scripting:**
  - Fix `isRendered()` and `isCarRendered()` sometimes returning false when onboard a train, even though it is rendered.
- **PIDS Scripting:**
  - Fix `Text.shadowed()` having the shadow rendered in-front of the text instead of behind.
  - For boolean-type option like `Text.italic()`, `Text.bold()`, `Texture.naturalLight()` etc, you may now pass in an actual boolean as the first parameter. This allows you to insert a variable, without needing some conditional method execution.
- **Lift Scripting**
  - Add `LiftWrapper.getCurrentFloor()` instead of requiring you to iterate the floor list. 

## Translations
Thanks to the following people who have contributed translations for this release! (No particular order):
- vernacular7 (ko_kr)
- DelphoxOTS (ja_jp)

Translations for JCM is now hosted on [ZiYue's Weblate](https://weblate.ziyuesinicization.site/projects/joban-client-mod/)

**Download:**  
You can download this release on [Modrinth](https://modrinth.com/mod/jcm), [CurseForge](https://curseforge.com/minecraft/mc-mods/jcm) or [GitHub](https://github.com/DistrictOfJoban/Joban-Client-Mod/releases)