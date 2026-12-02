JCM Yanyang **2.3.0-1.0.2**：首个同时覆盖 MTR 4.0.x 与 4.1.x 的版本，两个系列的全部 jar 发布在同一个 Release 中，文件名已注明对应的 MTR 系列。

## 更新内容

- 新增 MTR 4.1.x 支持（MC 1.21.1 / 1.21.4，Fabric / NeoForge），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20
- 修复车辆脚本内容渲染到列车下方且倒置的问题（4.1.x）
- 修复进入世界首帧 "Pose stack not empty" 崩溃（4.1.x）
- 修复进入世界或远距离传送后脚本仅能获取有限停站数据的问题（两个系列）
- MTR 4.0.x 新增：天气 API、脚本数据存储、快车/隐藏线路/信号 API、自定义开关门动画（door_animation_time）、模型着色、脚本热重载等
- 多项网络包与脚本引擎稳定性加固

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4）

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
