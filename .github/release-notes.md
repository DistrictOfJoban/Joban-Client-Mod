JCM Yanyang **2.3.0-1.0.4**（mtr4.0.x 线）：双产品线完整交叉审查与修复基线对齐。两个系列版本号对齐，发布于同一 Release。

## 更新内容（本线）

- 回移此前只落在 mtr4.1.x 的原生桥加固：未知/重复模块句柄的 UAF 与二次释放、并发 close 与渲染竞态、FFM host 表撕裂读、不可信长度上限、Reclaimer 静态析构 UAF、ABI 范围门（保留本线 ABI 16/17 的 `MTR_MODEL_RECORD_MIN` 兼容分支）
- 补回空站台列表守卫（渲染线程 `IndexOutOfBoundsException` 崩溃）、Rhino 10 秒看门狗（脚本顶层死循环永久挂住重载线程）、tint/translucent 缓存键碰撞与每帧 GPU 缓冲重建、交易记录原子写与损坏文件保留、`sound_category` 越界导致的服务器 tick 崩溃与零音量除零
- `psd_glass` SDK 示例的 `snprintf` 栈溢出修复并纳入 CI 编译；native Release 优化级别 `-O2` → `-O3`，维持 C++17
- CurseForge / Modrinth 发布链的 jar 命名与硬编码版本同步到本版

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
