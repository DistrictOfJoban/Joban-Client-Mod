JCM Yanyang **2.3.0-1.0.2-hotfix.1**：修复 NeoForge 1.21.1 下与 MTR-Yanyang 同时安装时启动即崩溃的问题。两个系列版本号对齐，发布于同一 Release。

## 更新内容

- **mtr4.1.x**：修复 NeoForge 1.21.1 启动崩溃（`Duplicate registration pids_4`）——JCM 的 PIDS_1A 方块实体与 MTR 自带的竖排 PIDS 争用同一注册名，现改用 `pids_1a`。Fabric 侧该冲突此前会让已放置的 PIDS_1A 在重进世界后变成 MTR 的竖排 PIDS，一并修复；若受影响，重新放置 PIDS_1A 即可
- **mtr4.0.x**：无代码变更，仅为与 mtr4.1.x 系列保持同一版本号而重新构建

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/port/mtr-4.1.0/CHANGELOG.md)
