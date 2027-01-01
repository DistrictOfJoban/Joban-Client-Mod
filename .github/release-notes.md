JCM Yanyang **2.3.3-1.0.17**：同步上游 JCM **v2.3.3**，重点修复 2.3.2 引入的 JSON PIDS 预设崩溃（越界读取 `rowHidden`），并合入电梯乘坐剔除跳过、侧线加减速提示、`QuadDrawCall` 坐标重载、`../` 相对路径资源与 `ja_jp` 翻译更新。

## 本次更新（简略）

- **重要修复**：JSON PIDS 预设渲染改用 `context.rowHidden()` 并全面补充数组边界保护，修复 `ArrayIndexOutOfBoundsException` 崩溃
- **体验**：乘坐电梯时跳过电梯剔除，避免视角移开时卡住；Dashboard 侧线提示显示加速度/减速度
- **脚本 API**：`QuadDrawCall.corner1/2/3/4(x, y, z)` 新增浮点坐标重载；`JSUtil.parseId` 支持 `../` 相对路径（并修正 `./` 末尾截断）
- **ABI / API 审查**：原生 ABI 版本与布局不变；`PIDSWrapper` 越界索引行为与 C++ ABI 对齐
- **本地特性**：JS/C++ 混合脚本、PSD、原生桥与 MTR 4.1 移植改动全部保留

详细改动见 [CHANGELOG](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)。

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4，MTR 4.0.5）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.28+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
