JCM Yanyang **2.3.0-1.0.8**（mtr4.0.x 线）：版本号对齐版本。1.0.8 修复的 PIDS 放置崩溃与 PIDS 1A 不发光只影响 mtr4.1.x 系列，本线无代码变更。

## 更新内容（本线）

- 本系列（MTR 4.0.5 / MC 1.17.1–1.20.4）**无代码变更**，仅为与 mtr4.1.x 系列保持同一 Release 与同一版本号而重新构建
- 本线的 `Horizontal2MirroredBlock` 使用 `ctx.getPlayerFacing()`（水平四向），不会把 `UP`/`DOWN` 写进 `HORIZONTAL_FACING`；PIDS 1A 使用带光照等级 5 的无参构造器，因此不受 1.0.8 的两个 PIDS 修复影响
- 1.0.8 的原生 C++ 编译器优化位于 `port/mtr-4.1.0` 分支的 `native/` 目录；本线 `native/` 独立维护，本次只做版本号对齐
- 验证：本线仅版本号对齐，未改代码；编译结果以 Release 工作流为准

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
