# 构建配方画布

配方画布面向 Minecraft 1.21.1 / NeoForge，采用 Java 21 和 Gradle 9.0.0。Wrapper 会取得 Gradle 和构建依赖。单独下载的编译用 Mod JAR 按下文清单准备。

1. 查看 `gradle/workbench-dependencies.json`。优先用其中的 `download` 取得对应版本，核对文件名和 SHA-256，放入同一个目录。`source` 记录上游项目页。文件名开头的整合包显示标签，例如 `[JEI物品管理器] `，会在查找时忽略。LDLib2、JEI、KubeJS、Rhino 和 MMCR 也在这份清单中。源码包分发的是构建脚本与本项目源码，外部 Mod 由各自上游提供。
2. 让 `JAVA_HOME` 指向 JDK 21。从仓库根目录执行以下命令。

   ```powershell
   .\gradlew.bat '-Pworkbench.dependenciesDir=C:\path\to\workbench-dependencies' buildMod
   ```

3. `buildMod` 运行编译、资源处理并复制发布 JAR。输出路径为 `output/dev-mods/recipe-canvas/recipe-canvas-0.6.0.jar`。运行时必装 LDLib2、KubeJS 及其前置。JEI、万象构序和 MMCR 都是可选联动。

50 项编译输入均在锁定清单中列出下载地址和 SHA-256。工作台编译使用 JDTE 1.0.0.0、JEI 19.76.1.484、LDLib2 2.2.52 和万象构序 21.3.1.3。JDTE 仅在使用对应工作站时需要安装。 [JDTE 编译件](https://www.curseforge.com/minecraft/mc-mods/jdte/files/10506564)


## 核对单模块构建

源码仓库只含模块 `modules/recipe-canvas`。在工作台 JAR 中检查 `META-INF/neoforge.mods.toml`，业务必装项应为 `ldlib2`、`kubejs`，可选项为 `jei`、`mmcr`、`molecularmanipulator`。构建时读取的适配 API 使用 `compileOnly`。核对压缩包条目时，嵌套 JAR 数应为 0。

LDLib2、JEI 和 AE2 在本地缺失时可使用清单中锁定的 Modrinth Maven 坐标。也可将版本和 SHA-256 与清单一致的文件放入本地 `build-support/workbench-mods/`。MMCR 编译使用官方 NeoForge 1.21.1 的 `0.2.8`。 [MMCR 编译件](https://modrinth.com/mod/modular-machinery-community-refoxed/version/nnnHDUdK)

## 源码布局

`src/main` 是运行时代码和资源。源码仓库仅收录 `src/main`，正式 JAR 只打包主源码集的编译结果和资源。

## 发布构建

从干净的发布提交构建时，在上面的 Gradle 命令中追加 `-PsourceRevision=<完整提交哈希>`。构建后检查 `META-INF/LICENSE`、`META-INF/NOTICE` 和清单中的 `Implementation-URL`。分发 JAR 时，在同一下载页提供对应提交的完整源码链接或源码包。
