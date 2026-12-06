JCM Yanyang **2.3.0-1.0.6**（mtr4.0.x 线）：版本号对齐版本。1.0.6 的三项修复（旺角车站牌放置崩溃、Connector 下脚本不绘制、DRL APG 纹理缺失）均只影响 mtr4.1.x 系列，本线无代码变更。

## 更新内容（本线）

- 本系列（MTR 4.0.5 / MC 1.17.1–1.20.4）**无代码变更**，仅为与 mtr4.1.x 系列保持同一 Release 与同一版本号而重新构建
- 1.0.6 修复只存在于 mtr4.1.x：天花板朝向折叠、Connector 下的重载触发、APG 纹理路径、mixin `JAVA_21`；4.0.x 的对应实现本就正确
- 验证：6 个 MC 版本 × fabric / forge 编译通过

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
