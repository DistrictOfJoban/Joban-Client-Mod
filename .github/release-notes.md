JCM Yanyang **2.3.1-1.0.8**（mtr4.0.x 线）：同步上游 JCM v2.3.1（MTR 4.0.5）的全部源码变更，并完成原生 C++ O3 优化。两个系列版本号对齐，发布于同一 Release。

## 更新内容

- **脚本 API（上游 2.3.1）**：`QuadDrawCall.light(int)` / `alpha(float)`，`Text.alpha(float)`、`Texture.alpha(float)`；`Text`/`Texture` 的 `italic`、`bold`、`shadowed`、`naturalLight` 支持布尔参数；修复 `Text.shadowed()` 阴影绘制在文字前面；`EntityWrapper.isNoClip()`、`isDead()`、`ridingEntity()` 与 `PlayerEntityWrapper.health()`、`maxHealth()`、`isInLava()`；`LiftWrapper.getCurrentFloor()`；车辆脚本 `isRendered()`/`isCarRendered()` 乘坐本车时返回 true；`ctx.setDebugInfo` 捕获调用时的字符串；脚本类黑白名单收紧。
- **通用（上游 2.3.1）**：新增“隐藏正在乘坐车辆的玩家”（Fabric 限定）；JCM 的 Vanilla 字体开关独立化（默认开启）；修复 PIDS Projector 预览/放弃时清空已选平台；修复数字输入框输入字母崩溃；修复畸形 Sound Looper 反复崩服；修复 Fare Saver 的 Prefix/Currency；修复 Forge 版若干行为不一致；Misc 性能改进。
- **原生 C++**：未指定构建类型时默认 `Release`，所有非 Debug 配置启用 `-O3`（GCC/Clang）/`/O2`（MSVC，无 `/O3`）+ `-DNDEBUG`；新增 `-fno-semantic-interposition`、`-fno-math-errno` 与 MSVC `/Gy /Gw`。
- **说明**：本线未包含 1.0.8 的 PIDS 放置/光照修复——那两个问题只存在于 mtr4.1.x 线。
- **验证**：`build` 的 6 个 MC 版本 × fabric/forge 全部 success；原生 `natives` 在 `-O3 -DNDEBUG` 下通过。本机无法实机启动游戏，脚本 API 行为以编译 + 上游 2.3.1 源码对照为准。

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
