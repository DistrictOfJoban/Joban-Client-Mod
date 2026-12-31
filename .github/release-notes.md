JCM Yanyang **2.3.2-1.0.16**：同步上游 JCM **v2.3.2**（PIDS 预设 `update`/`draw` 管线、PIDS 组件 API、PIDS 可用的 `GlobalRegister`、坐姿高度/数值输入/轨道剔除等修复），并保留本分支的 JS/C++ 混合脚本、原生桥与 PSD 等本地改动。

## 本次更新（简略）

- **上游 2.3.2**：PIDS 预设 `PIDSPresetBase.update/draw` 两阶段接口与 `PIDSDrawContext`；PIDS 组件移除 `GuiDrawing` 2D 分支；`GlobalRegister` 迁移到核心脚本工具并对 PIDS 开放，重载时重置
- **修复**：数值输入框退格后值不刷新；离开载具后坐姿视高不恢复（`isSitting` 重置 + `EntityMixin`，仅本地玩家生效）；轨道剔除边界增加 3m 余量
- **脚本**：`getConnectedRails` front/back 端点取真实轨道端点；PIDS 文本复用已格式化文本
- **JCM Yanyang 4.0 线**：继续支持 MC 1.17.1–1.20.4 × Fabric / Forge（MTR 4.0.5），本地 PSD/原生脚本等改动全部保留

详细改动见 [CHANGELOG](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)。

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.28+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
