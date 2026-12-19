JCM Yanyang **2.3.1-1.0.8**：同步上游 JCM v2.3.1 的脚本 API 与修复，并完成原生 C++ O3 优化。一个 Release 同时覆盖两条 MTR 产品线。

## mtr4.1.x 线（MTR-Yanyang 4.1.x / MC 1.21.1、1.21.4 / Fabric、NeoForge）

- **脚本 API（上游 2.3.1）**：`QuadDrawCall.light(int)` / `alpha(float)`、`Text.alpha(float)`、`Texture.alpha(float)`；`Text`/`Texture` 的 `italic`、`bold`、`shadowed`、`naturalLight` 支持布尔参数；修复 `Text.shadowed()` 阴影绘制在文字前面的问题；`EntityWrapper.isNoClip()`、`isDead()`、`ridingEntity()` 与 `PlayerEntityWrapper.health()`、`maxHealth()`、`isInLava()`；`LiftWrapper.getCurrentFloor()`；车辆脚本 `isRendered()`/`isCarRendered()` 在乘坐本车时返回 true；`ctx.setDebugInfo` 捕获调用时的字符串；脚本类黑白名单收紧。
- **方块修复**：PIDS Projector 预览/放弃时不再清空已选平台；`IntegerTextField` 数字输入崩溃、`SoundLooper` 畸形配置、`FareSaver` 前缀/货币读取已先行修复。
- **1.0.8 保留项**：双块 PIDS 放置崩溃修复（低头/抬头放置时 `HORIZONTAL_FACING` 被写成 `UP`/`DOWN`）、PIDS 1A 光照等级 5 恢复、朝向审查、脚本实例空指针加固。
- **验证**：`MTR 4.1 Port Build` 的 `natives` + 1.21.1/1.21.4 × fabric/neoforge 全部 success。

## mtr4.0.x 线（MTR 4.0.5 / MC 1.17.1–1.20.4 / Fabric、Forge）

- **上游 2.3.1 全量同步**：脚本 API（同上）+ “隐藏正在乘坐车辆的玩家”（Fabric 限定）+ JCM Vanilla 字体开关独立化（默认开启）+ PIDS Projector 平台清空修复 + 数字输入崩溃修复 + Sound Looper 畸形配置修复 + Fare Saver 前缀/货币修复 + Forge 行为一致性修复 + Misc 性能改进。
- **说明**：本线未包含 1.0.8 的 PIDS 放置/光照修复——那两个问题只存在于 mtr4.1.x 线。
- **验证**：`build` 的 6 个 MC 版本 × fabric/forge 全部 success；原生 `natives` 在 `-O3 -DNDEBUG` 下通过。

## 原生 C++ 优化

两条线共用的 `native/CMakeLists.txt` 现在在未指定构建类型时默认 `Release`，所有非 Debug 配置启用 `-O3`（GCC/Clang）/`/O2`（MSVC，无 `/O3`）+ `-DNDEBUG`，新增 `-fno-semantic-interposition`、`-fno-math-errno` 与 MSVC `/Gy /Gw`。发布构建使用 `-DCMAKE_BUILD_TYPE=Release`，因此所有 C++ 编译步骤均以 O3（MSVC 为其最高档 /O2）优化。

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
