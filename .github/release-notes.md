JCM Yanyang **2.3.0-1.0.5**（mtr4.0.x 线）：修复 1.0.4 的 eyecandy 缓存类被 Mixin 拒绝、导致资源重载回滚并卡在红色 Mojang 界面的问题。两个系列版本号对齐，发布于同一 Release。

## 更新内容（本线）

- **eyecandy 变换缓存从 mixin 包移出**：`RenderEyeCandyMixin` 的嵌套类 `TransformCache` 位于 `com.lx862.jcm.mixin` 下，Mixin 禁止该包内类被普通加载；资源重载解析 eyecandy 渲染器时抛 `IllegalClassLoadError`，导致重载失败与回滚。现提取为 `com.lx862.jcm.mod.render.EyeCandyTransformCache`
- fabric / forge 两个模块同步修复（同一嵌套类结构）
- 日志中的 `Skipped TianjinRenderRouteBaseMixin` 是正常跳过；`Iris ... BIOME_PALE_GARDEN` 是光影包兼容 WARN，均与本次无关
- 验证：6 个 MC 版本 × fabric / forge 全部编译通过

## 下载与兼容

- `*-mtr4.0.x+<MC 版本>.jar`：MTR 4.0.x（Fabric / Forge，MC 1.17.1–1.20.4）
- `*-mtr4.1.x+<MC 版本>.jar`：MTR 4.1.x（Fabric / NeoForge，MC 1.21.1 / 1.21.4），依赖 MTR-Yanyang 4.1.0-beta-2.yanyang.20+

与原版 JCM 共用 `jsblock`，**只能安装其中一个**；Fabric 版另需 Fabric API。

[开发文档](https://bugquantumcore.github.io/Joban-Client-Mod-Yanyang/) · [完整更新日志](https://github.com/BugQuantumCore/Joban-Client-Mod-Yanyang/blob/main/CHANGELOG.md)
