# 配方画布 · Recipe Canvas

配方画布是 Minecraft 1.21.1 / NeoForge 的整合包制作工具。可视化编辑配方，预览变更，并将改动写回 KubeJS 脚本或数据包。进入本地单人世界后，使用 `/recipecanvas` 或配方画布终端（`recipe_canvas:terminal`）打开。

- **必装** LDLib2、KubeJS 及其前置依赖。需要 Java 21 和 NeoForge 21.1.251 或更新的 21.1.x 版本。
- **JEI** 同步物品侧栏和材料搜索。未安装时使用本地材料目录。
- **MMCR 0.2.8** 解锁机器结构、配方池、智能接口和升级物品。
- **万象构序** 解锁对应的研究工作区。

## 源码构建

依赖版本与下载来源见 [编译依赖清单](gradle/workbench-dependencies.json)。准备 JDK 21 和清单中的 Mod JAR 后，按[构建说明](docs/recipe-canvas/BUILD.md)运行 `buildMod`。

[0.6.0 说明](docs/recipe-canvas/RELEASE-NOTES.md) · [模块边界](docs/recipe-canvas/ARCHITECTURE.md) · [MMCR 可视化方案](docs/recipe-canvas/MMCR-VISUAL-EDITING.md)

配方画布按 [GPL-3.0-only](LICENSE) 分发。JAR 的 `META-INF/` 目录包含许可证正文和项目声明。发布构建的清单中，`Implementation-URL` 指向对应的源码提交。Gradle Wrapper 采用 Apache-2.0，许可正文随 Wrapper JAR 提供。
