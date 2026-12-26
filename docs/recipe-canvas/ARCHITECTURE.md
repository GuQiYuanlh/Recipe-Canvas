# 配方画布的模块边界

## 从入口到写入

| 位置 | 职责 | 不变量 |
| --- | --- | --- |
| `RecipeCanvasMod`、`WorkbenchCommands`、`WorkbenchMenu` | 注册、权限和可选联动 | 未安装的工作区不注册入口。可选类型的调用须在安装检查之后 |
| `RecipeEditor`、`RecipeEditorSession`、`RecipeCatalogSubscription` | 分区、当前脚本和异步目录 | 切页提交输入。连接、文件、草稿或版本变化时放弃等待中的导航 |
| `RecipeProject`、`RecipeEditHistory` | 草稿序列化与撤销 | 连续编辑同一个输入框可合并。每次独立槽位提交各占一步，历史最多 32 步 |
| 通用 `MaterialPicker` 与 `JeiPickerBridge` | 材料选择界面与可选浏览器数据 | 安装 JEI 时工具内材料选择和原生侧栏共用筛选。无 JEI 时查本地注册表。搜索完成前暂停旧结果的选取 |
| `RecipeEditorTypes`、`RecipeTemplates`、`RecipeImporter` | 选择适配器、原生类型和新建数据 | 从副本建立草稿。原生模板先试编译，取样时排除已识别的固定算法、独立交易 ID 和不可逆定义 |
| `RecipeModel`、`MachineRecipeFields`、`StationCanvas` | 共享字段角色和单位，适配所需控件 | 槽位方向取自字段描述，保留列表顺序和已有组件。布局由对应画布声明 |
| `RecipeProjectType`、`RecipeDocuments`、`RecipeSourcePatch` | 生成变更计划并回读校验 | 单条编辑受索引、源哈希和语句范围约束。预览与提交使用同一份文件变更 |
| `RecipeScriptDocument`、`RecipeSchemaCalls` | 解析静态脚本和验证简写 | 保留未编辑的上下文。新脚本优先使用可验证的简写，无法等价回读时改用原生定义 |
| `RecipeReferences`、`RecipeResearchChecks` | 扫描已知的脚本筛选和研究关系，检查改名与删除影响 | 仅提示关联文件和动态风险。提交前复核，不执行用户脚本，不自动改写关联定义 |
| `MachineDraft`、`StructureLayoutPlan`、`PoolRecipeWriter` | 组装机器属性与结构变更，分阶段生成配方池补丁 | 静态阶段以 Z 层、Y 行、X 列映射。现有控制器标记、空气位与部件声明随原始数据保留 |
| `FileTransactions` | 文件冲突检查、提交和恢复 | 写入前核对所有受影响文件的哈希。拒绝越界路径和已变化的文件 |

## 生命周期

工作区使用连接内缓存。加载新配方或离开世界时清空模板缓存，下一次按当前世界的序列化器重建。新建时只复制起始材料和参数，使用当前草稿的目标 ID 和操作。来源文档、草稿及持久化的原生配方分别管理。

`src/main` 提供运行时代码。适配器按功能模块组织。编译锁里的第三方 Mod 提供接口，发行 JAR 不内嵌这些依赖。适配器专用样例归入功能测试，不为它们创建独立的产品入口。
