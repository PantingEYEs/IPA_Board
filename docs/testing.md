# 测试流程与维护规则

此流程取代 README、引擎文档中的直接设备测试命令。所有贡献者及自动化代理遵守仓库根目录的 [AGENTS.md](../AGENTS.md)。历史测试报告只说明当时的结果，不作为当前版本通过的依据。

## 必须保护测试机

**回归测试开始前需要备份测试机的软件状态与配置；回归测试完成后应该将测试机上的软件状态回滚至回归测试开始前，并删除备份。**

设备测试唯一入口是 `tools/regression.py`。Gradle 的 connected/managed-device 测试任务会拒绝直接执行，设备测试 runner 也拒绝缺少快照标识的调用。标识用于防止误操作，不是对恶意调用的安全认证；不得自行构造标识绕过备份。

```mermaid
flowchart TD
    A[主机检查与设备预检] --> B[备份 IPA Board 软件与私有数据]
    B --> C[校验备份完整，写入恢复日志]
    C --> D[安装测试版本并执行套件]
    D -->|通过、断言失败、超时或普通中断| E[恢复原软件与私有数据]
    E --> F{恢复校验通过?}
    F -->|是| G[清理临时环境并删除备份]
    F -->|否| H[保留备份，报告恢复入口]
    H --> E
```

用户已明确范围：**仅对 IPA Board 软件和软件产生的用户数据快照，不包含其他应用或系统设置。** 测试包是本工具的附属组件，原有安装也会复原。磁盘快照内容如下：

| 对象 | 备份及验证内容 |
| --- | --- |
| `com.example.ipa_board`、`.test` | 原有安装状态、全部 APK/split APK 及 SHA-256；原来没有安装的包在结束时移除。不会为解决签名不匹配而卸载原有应用。 |
| 应用数据 | CE/DE 私有目录，包括布局、设置、数据库、剪贴板历史、颜文字、已下载 Emoji、引擎部署资源、`no_backup`、缓存；验证路径类型、UID/GID、权限模式、时间戳及文件内容。APK 安装器管理的 `lib` 链接由原 APK 恢复；缓存目录的系统组及 setgid 属性也必须保留。 |

系统输入法配置、系统权限、app-op 及包启停等不写入快照。流程为了停止受测进程、暂时隔离 IPA 输入法而读取的环境状态只在内存中保留，在正常完成、断言失败、超时及普通中断后的清理中复原。突然断电或 SIGKILL 后，这些内存状态无法恢复；手动恢复仅承诺原 APK 与私有数据，不承诺回到原系统配置。

app-op 校验区分模式配置与使用记录：向当前设备上的不存在 UID 只读查询系统默认模式，比较包级和 UID 级的非默认配置。振动、读取剪贴板等操作留下的默认模式使用条目及时间戳不代表配置变化；所有非默认设置仍须恢复并严格匹配。无法识别默认模式输出时停止，不使用硬编码默认值或跳过验证。默认模式和原临时环境都仅保留在内存中。

需要解锁的 owner user 0、可通过 `run-as` 读取的 debuggable 安装，以及支持恢复 stopped 状态的 Android 系统。不支持读取既有 release 私有数据时，改用专用模拟器；禁止卸载或清数据后继续。另一用户/工作资料中有同包安装时也停止。备份存放在主机临时目录的 `ipa-board-regression-<uid>/snapshot-*`，目录为 0700，不进入 Git；恢复日志按阶段原子保存，防止中途退出后丢失恢复入口。

这是上述持久化范围的恢复，不是整个操作系统的快照。既有进程的运行现场、用户原有编辑器文字、系统剪贴板、账户、密钥库、系统任务和其他应用数据不在此范围，自动套件不得修改其他应用的进程或用户文本。受测进程可以停止/重启，测试编辑器只用合成文字；不恢复此前进程的运行现场。需要扩大快照范围时先询问用户。专用只读模拟器还应关闭快照保存，避免退出时持久化测试修改。

## 执行步骤

先在主机完成确定性检查；不必连接设备：

```sh
python3 -m unittest discover -s tools -p 'test_*.py'
python3 tools/regression.py validate
python3 tools/verify_engine_assets.py
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --offline --console=plain
```

使用项目要求的 JDK 和已配置的 Android SDK。依赖未缓存时先解决构建环境，不要将设备数据清理当作构建排错步骤。

`app/lint-baseline.xml` 仅登记维护者接受的既有 136 项 `NewApi` 错误（最低安装声明 26，最低适配 API 仍为 35）。这些匹配项不再阻断 Gradle Lint；其他警告及新增 `NewApi` 继续报告，新增错误仍使检查失败。基线不代表低版本兼容问题已经修复。更新基线必须单独审阅差异，不要将 `updateLintBaseline` 生成的全部警告自动纳入。此机制适用于 Gradle Lint 与 IDE 批量检查；Android Studio 编辑器内的实时检查仍可能标注既有问题，见 [Android 官方说明](https://developer.android.com/studio/write/lint#snapshot)。

当前脚本自动运行 debug 变体。签名 release 的安装/运行验证须先提供符合上述应用快照范围的入口；本流程不会把 debug 结果当作 release 验证，也不允许为检查 release 绕过保护直接安装。

随后指定设备序列号（不要自动选择第一台设备）：

```sh
python3 tools/regression.py pending
python3 tools/regression.py run --suite smoke --serial DEVICE_SERIAL --no-build
python3 tools/regression.py run --suite full --serial DEVICE_SERIAL --no-build
```

排查完整套件时可加 `--keep-going` 收集所有普通 JUnit 断言失败/跳过，而不反复执行前缀。最终结果仍为失败并回滚；进程崩溃、没有完整结果、超时、中断或环境错误立即停止。报告列出实际执行/通过/失败/跳过数量，未执行的类不能算作通过。

维护回归脚本、修改备份逻辑或首次启用新测试机时，增加 `--verify-roundtrip`：在外层原状态备份保护下创建合成 CE/DE 文件、应用配置与缓存，取得内层已安装应用备份，再扰动这些私有数据，验证实际 APK/数据恢复后继续测试。内层失败会保留两层备份；外层恢复入口先处理内层，再恢复测试机原软件状态。此验证不使用用户输入或配置作为测试样例，也不扰动系统设置来验证快照。

`--no-build` 使用上一步构建的 APK，脚本仍核对包名、debuggable 和专用 runner。不提供时先离线构建两个 APK。流程如下：只读预检 → 在内存中保留临时环境并停止受测进程 → 复制/校验原 APK 和私有数据 → 写入已完成备份的日志 → 安装测试版本并隔离测试数据 → 按类执行所选套件 → 停止测试进程 → 恢复原 APK/数据 → 校验 → 清理临时环境 → 删除备份。恢复期间先临时隔离 IPA 输入法，避免它写入正在恢复的数据。

测试断言失败、超时、Ctrl-C、SIGTERM/SIGHUP 都进入恢复。恢复期间普通中断被延后；不要拔线或关闭测试机。SIGKILL、主机断电、设备掉线不能保证当场恢复，日志保留；下一次 run 遇到未完成备份会拒绝继续。

恢复失败时**保留备份**，不能把测试报告标为完成或手动删除唯一备份。重新连接原设备、解锁原用户后，使用脚本打印的路径：

```sh
python3 tools/regression.py pending
python3 tools/regression.py restore /PRIVATE/PATH/snapshot-XXXX --serial DEVICE_SERIAL
```

恢复入口校验原设备/系统构建和备份完整性，不会用不完整或损坏的 tar 覆盖原数据。备份只完成一部分、尚未开始安装/清数据时，不用不完整备份覆盖应用；跨进程恢复不读取不存在的历史系统设置。校验失败继续保留备份并报告原因；需要人工处理时先说明受影响对象和可恢复证据。正常回滚后备份目录删除，测试报告留在 `app/build/reports/regression/<id>/`。这些报告包含测试输出，亦不提交私人设备信息或配置。

## 候选流水线专项计时

针对候选到达时间差的调查，使用独立入口：

```sh
python3 tools/regression.py run --suite candidate-timing --serial DEVICE_SERIAL --no-build
```

先完成上面的主机检查。此入口同样执行完整的软件/私有数据备份、恢复校验和备份删除；不直接使用 instrumentation、logcat 或读取私人输入。测试使用固定合成输入、真实 Rime/Mozc/LatinIME 服务、真实 `CompositionController` 与 `ImeChromeView`，不操作其他应用、系统剪贴板或真实编辑器。ARM64 另测内置 IPA 引擎；其他 ABI 不宣称 IPA 已验证。E5、计算器和短信功能在本套件关闭，E5 的 debounce/推理性能仍由单独的语义测试调查。

套件涵盖首次观察到的查询、`yes` / `shide` / `soudesu` 各五轮热查询、40ms 字符间隔的快速连续输入、零间隔突发查询、空结果、全引擎关闭，以及 ARM64 上的 IPA 查询。首次查询不保证磁盘/系统缓存冷启动，是否真正加载引擎需看 `initialize` 阶段。测试不以固定毫秒阈值判定成功；180 秒仅为故障退出上限。还验证关闭探针时不返回时间戳、开启后候选内容不变、release 服务忽略探针，以及观察器异常不影响调用。

| 阶段 | 计时边界 |
| --- | --- |
| `compose_to_query` | 合成文本写入至调用协调器查询前；不包含真实应用的 InputConnection IPC |
| `dispatch_wait` | 协调器开始查询至发往引擎，包含尚未完成的服务绑定等待 |
| `outbound_ipc` | 发出请求至服务收到请求，含主线程调度与接收处理开销 |
| `worker_queue` | 服务收到请求至串行 worker 开始工作 |
| `initialize` | 本次查询的引擎初始化/资源加载检查，热查询通常很短 |
| `engine_query` | 配置引擎并查询，包括拆分、候选遍历与简繁转换等接入层工作 |
| `serialize` | 将候选装入回复 Bundle |
| `inbound_ipc` | 准备发出回复至协调器收到回复，含主线程排队 |
| `decode` | 校验并重建候选对象 |
| `merge` | 汇集已到达候选并执行混排 |
| `publish_callback` | 同步发布回调，包括接收候选及视图更新；与 `render` 有包含关系 |
| `render` | 生产候选栏视图的更新/按钮重建调用；重复内容可能直接返回 |
| `layout` / `software_draw` | 每个已完成样本另行测量测试视图布局及软件绘制，固定视口宽度 1080px，不处于引擎响应的计时回调内 |
| `reply` | 回复在协调器的处理，另标 `ok` / `empty` / `stale` / `error` / `invalid` |

各进程使用统一的 `elapsedRealtimeNanos` 单调时钟，输出单位为毫秒。阶段存在包含和未覆盖的间隙，**不能直接求和作为端到端耗时**。视图未附着真实 IME 窗口，软件绘制不等于屏幕合成/显示时延；需要录屏或系统帧工具才能验证肉眼观感。

报告位于当前回归目录 `app/build/reports/regression/<id>/`：

- `candidate-timing.jsonl`：逐次事件，含请求/预输入版本号、阶段、起止时间、数量及结果状态；无候选正文、编辑器上下文或私人输入。
- `candidate-timing.csv`：同一明细及 `duration_ms`，便于表格比较。
- `candidate-timing-summary.json`：按场景/引擎/阶段汇总样本量、最小值、中位数、p95（nearest rank）及最大值；逐请求给出首批非空发布耗时、所有预期引擎回复耗时、到达差距、到达顺序与非空发布次数。
- 原始 instrumentation 输出及 `summary.json`：保留断言、环境与恢复结果。终端也输出主要阶段的中位数/p95/最大值。

快速输入时尚未执行的旧任务会被合并，旧查询可以没有完整回复；报告将其标为 `incomplete`，不会填入虚构的完成耗时。已执行旧任务的迟到回复标为 `stale`，按原请求归属记录，不能算作新请求完成。正常空结果算作成功回复，失败不算完成；全引擎关闭不生成虚构的引擎耗时。少量热样本的 p95 仅供诊断，不能当作稳定性能承诺。

时间戳通过显式的 debug 测试请求启用，与应用日志开关独立；普通应用查询不发送计时字段、不创建计时日志。可移除的代码集中在 `ime/CandidateTiming.kt`，接入点以 `TIMING PROBE` 注释标记。JUnit 失败时尽量保留已完成测量；崩溃/超时可能没有尚在设备内存中的明细，仍必须执行外层恢复。报告导出失败也必须恢复，不得因此跳过回滚。

## Shortcut 替代文字专项

主机检查后运行 `python3 tools/regression.py run --suite replacement-text --serial DEVICE_SERIAL --no-build`，同样经过完整软件／私有数据备份恢复。包含版本化规则往返、设置页编辑与重排、重复项目独立显示／选择、分段与联想／计算器行为、真实注音触发及输入期间规则变更，并复用组合控制器、分段和真实 IME 用例。规则、编辑器文字和键盘页均为测试自有合成数据；不读取私人规则、系统剪贴板或其他应用文本。

规则完整匹配、非递归、按表顺序重复追加、刷新不累积及完整输入优先级另有确定性 JVM 测试。`replacementText` 类别的无损读写与完整 Shortcut 文件导出分别验证；后者使用 `shortcut-export` 专项，实际执行结果见下方对应记录。

## IPA Release 更新专项

先完成主机检查，再运行 `python3 tools/regression.py run --suite ipa-release-update --serial DEVICE_SERIAL --no-build`。此入口同样备份／恢复软件与私有数据。常规更新事务测试以离线 GitHub Release API／附件响应代替公网，覆盖正式／预发布筛选、分页、版本比较、来源／大小／哈希校验和失败保持原资源。

`IpaReleaseRuntimeTest` 使用 AndroidTest 专属的正式版 `v0.0.4` DEX／SO 与捕获清单，在应用自有临时资源目录中执行真实资源管理事务、`:ipa_check` 隔离验证和原生查询，继续使用旧内置词典。这些固定测试资源不进入生产 APK，也不替换内置默认引擎；来源和哈希见 `app/src/androidTest/assets/ipa/v004/README.md`。测试不依赖公网可用性，不能把其成功当作手机联网下载成功的证据。

## IPA 词汇反查专项

主机检查后，运行 `python3 tools/regression.py run --suite ipa-reverse --serial DEVICE_SERIAL --no-build`。套件包括真实内置词典反查、IPA Engine 资源页界面与既有资源更新合同；同样完整备份／恢复软件和私有数据。界面测试注入本地资源与读取器，不依赖公网；真实词典测试仅复制 APK 内的词典到测试自有缓存，查询固定公开示例词条，不加载原生引擎，也不读取用户查询记录。

JVM 使用两份独立构造的小型 v2／v3 格式样本，说明见 `app/src/test/resources/ipa/README.md`。覆盖多读音／地区／派生标志、NFC 与 IPA 组合符号、Unicode 码点排序、精确匹配、上限标记、损坏／未知格式和取消。实际词典耗时通过 instrumentation 的 `ipa_reverse_timing` 输出，单位毫秒，不用固定时延作为通过条件。

## 分段选词专项

完成主机检查后，运行 `python3 tools/regression.py run --suite segmented-composition --serial DEVICE_SERIAL --no-build`。该套件经过同样的备份／恢复流程，覆盖真实 Rime 拼音／注音与 Mozc 首段范围、完整候选、预输入光标与退格、拒绝编辑接口的回退、过期结果，以及真实 IME 候选 IPC 和前缀删除。全部编辑器文本均为测试拥有的合成数据。

`ImeTestDriver.select` 默认继续要求整段上屏；分段用例必须明确传入 `expectedComposingStart`，断言仅剩余后缀待输入。旧的“任何移动光标都结束预输入”断言已改为 #38 的保留与编辑合同。Rime 完整与分段候选分别验证精确覆盖范围；当前不再运行旧重放路径对照。

## 官方源码 Rime／OpenCC 专项

先运行 `python3 tools/verify_rime.py`、相关 JVM／工具测试、套件校验、debug／AndroidTest 构建与 lint。正常应用构建直接使用锁定的双 ABI AAR，不再需要编译独立候选桥接或安装旧 NDK／CMake。源码、构建身份和资源来源见 [Rime 接入说明](rime-upstream.md)。

```sh
python3 tools/regression.py run --suite rime-upstream --serial DEVICE_SERIAL --no-build
```

仅定位资源升级与旧配置保护时，可选择 `rime-migration` 的 3 项迁移检查。改动回归工具后仍按执行步骤加 `--verify-roundtrip` 验证备份恢复，不必重跑整个引擎专项。

专项使用实际新 JNI 和现有候选流水线，覆盖朙月／地球拼音、地球声调、注音、简繁转换、完整与部分消费、已有前缀、查询后状态释放、无学习、旧配置与方案迁移、缺失资源隔离及多语言混排。精确输入范围由同一源码构建的原生候选一次读取；不再保留旧指针函数表或逐候选重放作为可执行参考，也不以固定候选排名代替语言能力断言。

`rime-batch` 仍可单独检查批量候选行为；完整流水线性能继续使用 `candidate-timing`。旧 JNA／批量桥接 A/B 报告解析器仅归档在 `tools/archive/rime_legacy_timing.py`，不再被当前回归入口调用。下文历史报告只说明对应旧版本，不代表新构建提速比例。

本轮以专用 API 36／x86_64 的真实 16KB 页环境验收，禁用页大小兼容模式并核对实际进程页大小；同时静态验证 arm64-v8a 与 x86_64 ELF、配套 JNI／构建身份、词典和许可哈希、APK ZIP 对齐。静态 ARM64 校验不能写成真机运行通过。所有设备操作仍执行外部备份、恢复校验和删除备份，不在日用手机运行自动回归。

## 全半角三态专项

完成主机检查后，通过同一备份恢复入口执行：

```sh
python3 tools/regression.py run --suite width-swap --serial DEVICE_SERIAL --no-build
```

`WidthSwapControllerTest` 在 JVM 层验证关闭／单次／锁定、输入快照、失败不消费、旧快照隔离和完整 Unicode 字符边界。`WidthSwapCompositionTest` 使用独立编辑器检查实际输入、已有文字保持、候选原样、分段后缀、选区与变长字符，以及拒绝提交、无法回滚和无法结束 composing 时的写入保护。`WidthSwapImeTest` 检查真实按键、多字键、三态显示、长按绑定、内联／非内联、选区转换和锁定跨上屏／光标／输入框保持。

套件同时覆盖现有组合控制器、直接输入、键盘绑定、多功能栏、计算器与地球拼音相关行为，不运行完整设备回归。测试编辑器、页面和配置均为合成数据；恢复规则与其他套件相同。

仅验证空格确认及单次宽度消费时，可使用 `space-confirmation` 专项。`SpaceConfirmationTest` 在两种预编辑模式下核对操作回执与实际文字，覆盖原样确认、完整／分段候选、精确英文语言标记、计算器、拒绝写入、空原文，以及半角／全角／空后缀；并运行既有组合、非内联、分段控制器和真实宽度按键用例。回执由实际执行分支产生，服务层不再独立判断候选是否会追加空格。

Android 的远程输入接口返回值有边界：`commitText` 等返回成功表示调用没有发生远程异常，未承诺宿主实际应用了编辑操作；见 [Android 框架实现](https://android.googlesource.com/platform/frameworks/base/+/a38d32bb09756370c5c28d210a051415e85e0be2/core/java/android/inputmethodservice/IRemoteInputConnectionInvoker.java)。可观察到的拒绝由控制器测试验证；不额外读取密码等编辑器内容来猜测宿主是否接受。真实接口测试必须区分请求递送与宿主落字，不能将单进程测试的返回值传播假设套到跨进程环境。

## 地球拼音专项

完成主机检查后，通过保护入口执行：

```sh
python3 tools/regression.py run --suite terra-pinyin --serial DEVICE_SERIAL --no-build
```

产品合同见[地球拼音说明](terra-pinyin.md)。`RimePinyinInputTest` 在 JVM 层检查所选方案的输入语法、五声与省略声调、ASCII 标点保留、按页筛选资格、非法声调位置、大小写及混输边界。`CandidateFiltersTest` 使用随包字表检查首个汉字、补充平面、多笔顺、跨语言切换、分段范围和声调交集。设备专项按以下层次组织：

- `PinyinSettingsTest`、`PinyinSettingsUiTest`：旧配置默认、损坏值只读回退、设置持久化与失败回滚、Bundle 策略传递、关闭中文转换仍保留选择、Remote 模式不覆盖方案、忽略旧替代键、实际设置控件和重建。
- `PinyinPolicySwitchTest`：独立 Preferences 与模拟 IPC，验证原文／光标／composing spans 不变、无编辑器写入、同时更新两项设置只重查一次、旧请求回复与等值旧候选按钮均拒绝。声调菜单覆盖延迟连接、断线重连、光标移动及关闭时取消等待。
- `TerraPinyinEngineTest`、`TerraPinyinFailureTest`：真实 Rime 在缺少 Luna 资源和会话时的 Terra、注音与共享预测；五声相容性、完整末段筛选、简繁、网址及路径混输、批量读取和带调分段范围；所选方案故障不静默改用 Luna，也不使其他可用方案失效。断言候选的语言和声调兼容性，不固定首选排名。
- `TerraPinyinImeTest`：测试自有键盘和编辑器中的短按、长按、退格、内联／非内联预编辑、切换方案、临时筛选、已有声调改写、笔顺与声调叠加、日文假名与英文补全选词。所有更改在 `finally` 中恢复，仍由外层工具完整备份与校验回滚。

方案故障另通过真实 `EngineService` Messenger 边界验证：诊断包装保留错误类别，某方案不可用后同一服务中的其他方案与中文续写仍可查询；通用后端故障继续熔断。关闭混输分段时的空输入续写也由此覆盖。包装后的内存／原生链接错误以合成异常注入，验证继续向共享后端传播，不制造真实内存耗尽。

套件复用现有多语言、注音、Rime 批量接口、分段选词、替代文字、引擎开关与 Remote 策略检查。原生测试使用独立部署目录及可注入的资源读取器制造缺失资源，不删除用户引擎文件。注册用例与列出覆盖目标不代表验证通过；实际执行结果按日期另行记录，未经运行的 ABI、API 和编辑器不宣称兼容。

## 状态菜单开关专项

```sh
python3 tools/regression.py run --suite status-menus --serial DEVICE_SERIAL --no-build
```

`StatusMenuToggleImeTest` 登记于 `e2e`、`full` 和 `status-menus`，覆盖 Emoji、颜文字和 Keyboard Pages 的打开／关闭／重开、正常选择、Back 与切换功能。标题使用系统注入的单次真实触摸，覆盖弹窗先收到 `ACTION_OUTSIDE` 的分发路径；颜文字另验证自定义标题与共享回调一致，旁边的排序按钮仍正常关闭菜单并只翻转一次排序。断言保留分类／过滤／页组、面板实例与滚动、预编辑范围、光标、焦点和输入会话。

测试只操作自有编辑器及合成页组、颜文字，窗口定位限于本进程；仍须通过备份恢复入口。菜单局部改动优先运行此专项，按影响范围补充验证，不要求每一步重复全量设备回归。

## ONNX Runtime Extensions 专项

先完成相关 JVM、工具测试、引擎资源校验、debug／AndroidTest 构建与 lint，再选择专用的真实 16KB 页模拟器，通过保护入口执行：

```sh
python3 tools/regression.py run --suite onnx-extensions --serial DEVICE_SERIAL --no-build
```

#51 仅以 16KB 页环境作为本轮验收目标，不默认追加 4KB 或全量回归。记录实际测试进程的页大小、架构和 API；严格验收还需核对编译后清单禁用页大小兼容模式、两份 APK 的 ZIP 对齐，以及实际打包 ELF 的 LOAD／RELRO。静态检查通过或模拟器镜像名称不能代替进程报告 `16384`。不得为通过此专项排除 Extensions 或其他原生库。固定构建与不变模型资源见 [Extensions 接入说明](onnx-extensions-upstream.md)。

`OnnxExtensionsCompatibilityTest` 是本仓库永久登记于 `semantic`／`full` 的八项设备用例，覆盖以下合同：

- 真实 JNI 注册入口、模型／分词资源身份和进程信息；缺少自定义算子注册时，真实分词图应明确失败。
- 17 组多语言、Unicode、空白和长输入的分词结果与固定旧包基线逐 token 一致；真实 E5 的中英日及后文查询对照 22 个已捕获分数，绝对误差不超过 `0.0001`。
- 立即／中途取消不返回部分结果，后续正常查询仍可用；空上下文保持中性，长前文不挤掉后文影响。
- 语义服务绑定失败保留完整普通候选；使用测试自有目录制造部署阻塞和损坏模型，检查明确失败阶段及恢复后的正常推理。

`semantic` 同时保留四项既有 `SemanticContextIntegrationTest`，检查默认关闭、真实服务与中英日候选保留、实时关闭及过期结果拒绝、两侧编辑器快照。`onnx-extensions` 再复用 `MultilingualEngineTest`、`EngineManagementTest`、`EngineVersionLookupContractTest`、`EngineSettingsContractTest`，覆盖原生混排与管理配置；当前为六类 38 项，具体登记以套件清单为准。x86 测试夹具仅按实际进程架构关闭不受支持的 ARM64-only IPA 后端，仍执行 Rime、Mozc、LatinIME 和 E5，不改变应用打包内容。

固定旧包基线只包含合成输入，来自独立 `ranking` 构建的兼容验证；不得采集用户输入作为测试基线。独立构建曾执行的 12 项与本仓库本轮 38 项分开记账，不因共用基线就沿用旧通过结论。所有临时状态仍在测试内恢复，并由外层工具完成软件与私有数据备份、回滚校验及备份删除。

## 套件及选择依据

清单由 [regression-suites.json](../tools/regression-suites.json) 管理。所有包含测试的设备类必须登记；`full` 是各主套件的并集，`smoke` 是其中的快速子集。校验禁止遗漏、重复归属和不存在的类。增加类时同步更新清单，不用手工维护总用例数。

| 层/套件 | 目的 | 触发时机 |
| --- | --- | --- |
| JVM + 工具主机测试 | Unicode/长按编码、候选拆分与排名、输入状态、配置编解码、版本解析；备份日志/校验/异常/中断/恢复失败路径 | 每次代码变更，提交前 |
| `smoke` | 组合输入、布局导入事务、引擎设置、快捷粘贴、主要控件可用性 | 每次影响运行行为的变更后 |
| `platform` | Android 真实文件/Preferences/InputConnection 合同、旧配置、组/页面存储、Emoji 缓存及版本查询生命周期 | 配置、数据、编辑器、异步逻辑变更 |
| `engines` | 实际 Rime/LatinIME/Mozc/注音：转换、简繁、纠错、混输、上下文预测、启停与回退 | 引擎适配、词库、native 依赖或候选逻辑变更 |
| `ui` | 设置/管理页、编辑器、清空撤销、长按滑动、候选尺寸/展开、灰色控件、窗口及页面分组 | 界面/资源/触摸逻辑变更 |
| `e2e` | 系统 IME 窗口中用真实按键输入、选择候选、切页/展开/返回、Emoji 提交 | IME/组合输入/页面导航变更及发布前 |
| `semantic` | 真实 Extensions 分词／JNI、E5 模型加载与固定输出对照、光标前后文、失效结果拒绝、实时关闭/降级 | 分词运行库、语义模型、排序、协调器生命周期变更 |
| `onnx-extensions` | 复用 semantic 与原生多语言、管理页、版本及设置合同，验证源码构建 Extensions 的应用接入 | Extensions AAR、来源信息或相关资源／加载接口变更 |
| `full` | 以上所有设备主套件 | 集成前、升级引擎/词库后、发布前 |

IPA 接入增加 `ipa` 套件，覆盖离线下载事务、哈希/路径拒绝、引擎与词典独立切换、失败保留旧资源、真实 DEX/JNI 多语言候选及管理页异步生命周期。三个类分别登记于 platform、engines、ui，并纳入 full；真实引擎用例仅支持当前 ARM64 包，其他 ABI 的跳过必须单独报告。

`dashboard` 套件覆盖 #8 的只读状态订阅、共享后端/关闭项、滚动与主设置入口，以及真实绑定键打开/返回时保留预输入。状态仓库的旧连接、旧实例及乱序拒绝放在 JVM 测试；新增设备类 `EngineDashboardTest` 纳入 ui/full，`EngineDashboardImeTest` 纳入 e2e/full，配置兼容与默认布局无入口纳入 KeyboardConfigurationTest。仪表盘不依赖日志开关，不通过发候选查询来验证运行状态。首次验证结果见 [仪表盘验证记录](engine-dashboard.md#验证记录)，后续完整回归见本页的 2026-10-20 记录。

`remote-keyboard` 专项覆盖 #4 Phase 1：`RemoteKeyboardModeTest` 验证独立 Preferences 的原子快照、精确恢复、原始缺失键、四种状态组合、重复周期、控制器重建、连续写入失败及损坏快照；`RemoteKeyboardEnginePolicyTest` 使用离线 IPC 验证批量配置只应用一次、关闭后解绑与旧回复拒绝、手动重开引擎及原文提交。这两类登记于 platform/full。`RemoteKeyboardModeImeTest` 登记于 e2e/full，使用测试自有编辑器验证绑定键、独立短按/长按、左右滑动、Shift/Ctrl 快捷键、模式指示、重开输入会话及预输入不丢失；复用配置、引擎开关和控制器用例。控制器重建与输入会话重开不等同于实机强制终止验证，第三方远程应用和实际网络连接也不在自动测试范围。

`bluetooth-remote` 覆盖 #35 App 内蓝牙键盘：`BluetoothRemoteEngineModeTest` 验证自有编辑器只进入一次既有引擎模式、原始缺失键恢复、手动重开与快照隔离；`BluetoothRemoteInputTest` 验证真实输入连接的预编辑、手动/即时提交、异步发送锁、失败及重建草稿、旧连接与迟到结果拒绝；`BluetoothKeyboardUiTest` 用模拟传输验证真实 Activity 的连接回执、模式、修饰键、取消、后台和重建。复用原 Remote 的快照和引擎策略用例。新增三类均登记 full，策略类归 platform，编辑器与页面类归 ui。界面夹具禁止真实 IME 焦点，不申请蓝牙权限、不扫描配对、不向接收端输入；不能据此声称真实 HID 或第三方输入法互通通过。真实蓝牙配对及目标设备输入须按 #35 单独确认范围后验证。

#76 的主机测试解析复合 HID 描述符，核对键盘、LED、鼠标按键与有符号相对位移，并验证断线重连和协议切换。蓝牙专项中的 `BluetoothKeyboardUiTest` 将自有编辑器的 EditorInfo 接到 Split 视图，核对即时和草稿模式的四种手势、超时与取消、切换到网页和停止分派。鼠标设置用例验证滑块和反向滚动开关在页面重建后仍有效、恢复默认值从下一次手势生效，以及移动报告在抬指前按帧合并发送。测试使用模拟蓝牙传输，实机还需验证配对后的指针、左右键、纵向滚动及原键盘输入。

`wide-screen-split` 专项验证 #34 的页级设置、横屏编辑、普通键盘与 Split 切换、点按命中和页组文件往返。`SplitKeyboardRenderingTest` 通过真实视图树分发多指事件，验证 #74 中留白起手与按键起手的区别、两种抬指顺序、双键同时输入、三指交错、系统取消与窗口中断。Pointer Location 的准星和轨迹独立断言。主机的 `SplitLayoutGeometryTest` 单独检查每个露出片段的 1/3 边界、同侧回填与键盘外吸附。

`page-engines` 专项覆盖 #22：JVM 验证页面进入与 Remote 退出触发条件；`PageEngineBindingContractTest` 登记于 platform/full，验证完整开关、未绑定/空选择、手动覆盖、Remote 快照保护、失败回退与布局兼容；`PageEngineBindingUiTest` 登记于 ui/full，验证 Choose Engines 的名称、保存/取消/清除、页面重建及重命名/跨组/导入；`PageEngineBindingImeTest` 登记于 e2e/full，使用自有编辑器验证真实切页、重绘、全关闭字面提交与 Remote 退出的当前页应用。复用 Remote、离线 IPC 和页组测试，旧请求回退不依赖真实引擎或网络。

`popup` 专项覆盖 #20：JVM 保护 even-odd 几何、面积重心/零面积、重叠过滤和共享长按状态；`PopupConfigurationPersistenceTest` 登记于 platform/full，保护旧配置与双模式配置序列化；`PopupActionEditorTest`、`PopupKeySettingsTest`、`PopupGestureEquivalenceTest` 登记于 ui/full，覆盖图形编辑、四种变形、对象选择、图层、缩放、历史与操作 Undo、模式切换后的草稿保留、八种手势等价以及屏幕裁剪。`PopupActionsImeTest` 登记于 e2e/full，以系统注入的原始触摸流跨越真实键盘与浮窗，验证 Unicode/功能输入、编辑器焦点和离窗取消后的回返；复用旧按键编辑、经典预览和配置测试。截图/绘制检查仅针对测试自有视图，不读取其他应用窗口。

`popup-ime` 仅选择 `PopupActionsImeTest`，用于快速定位真实窗口坐标、原始触摸流和 Classic 对照；提交前仍按影响范围运行 `popup` 或 `full`。

`emoji` 专项复用 ui/full 中的 `EmojiFeatureTest` 和 e2e/full 中的 `ImeEndToEndTest`，覆盖常用与官方分类的连续分区、空常用提示、菜单跳转不筛选列表、普通滚动同步 status 和菜单选中项、短尾分类定位及常用区更新后的可视位置保持；同时保留两种键盘宽度下最右列边缘点击、同一区域纵向拖动及取消不插入、滚动后点击当前条目只计数一次，以及真实 IME 中的完整 Unicode 提交、连续输入和返回。触摸通过测试自有 RecyclerView 分发，不直接调用条目回调来代替点击；使用独立使用记录目录，结束后删除。JVM 单独验证连续分区模型的分类顺序、完整 Unicode 保留及空目录合同。

普通回归不访问公网。Engine Management 的最新版本展示由测试 runner 注入固定元数据，异步查询另用注入的 transport、时钟及独立 cache 验证成功缓存、失败重试、关闭页面和并发取消。真实上游服务可达性属于单独的人工检查，失败不能与产品离线可用性混为一谈。

`continuous-cursor` 专项复用 platform/ui/e2e 中已登记的八个类，覆盖 #10：方向键事件和修饰键、配置导入导出及独立短按/长按、编辑器保存重开、持续操作的触发与停止、Classic/Popup 八种等价手势、多功能栏取消/重绑/移除，以及真实 IME 的四方向移动、边界与 Unicode 预输入仅提交一次。JVM 覆盖主功能的长按推导与显式配置优先，不引入默认按键或改变退格。实际结果按后续运行记录解释，注册套件不代表已通过。

`clipboard-management` 专项复用剪贴板启动、快捷粘贴和面板合同，并新增 ui/full 中的 `ClipboardManagementTest`，覆盖卡片编辑/取消/重开、元数据保留、多选与重建、选择项 JSON 完整导出、输出流故障及共用颜文字菜单的返回操作。测试仅使用应用私有合成历史和内存输出流，不写系统剪贴板或打开外部文档选择器。JVM 验证多仓库刷新、编辑冲突/空白/重复拒绝及选择导出；系统文件选择器集成保留人工验证。

`clipboard-startup` 专项覆盖 #15 的启动补读路径：`ClipboardStartupSyncTest` 登记于 ui/full，验证旧配置默认开启、独立于 Quick Paste、保存重开/未保存返回、每次启动入口补读、关闭不读取、重复内容及已删除条目不复活、空值/权限拒绝回退、日志关闭时仍同步、逐次耗时和无文本日志。复用快捷粘贴、面板顺序/撤销及诊断合同。测试通过注入合成 ClipData 调用服务的生产启动同步入口，不读取或修改系统剪贴板，不将其当作 One UI 实机故障已复现或已修复。JVM 用可控时钟验证耗时、关闭、失败控制流和日志 sink 故障。 同步开启时，监听延长至服务生命周期（包括首次键盘打开前与隐藏后），保存关闭时停止隐藏期间监听，但保留可见期间监听，服务销毁后忽略排队回调。新增 JVM 生命周期合同与合成复制事件测试，设备专项通过同一生产回调入口验证隐藏期间 A/B 均保留、打开时不重复、开关即时生效与销毁后停止读取；不宣称已验证 One UI 的真实后台投递、极短间隔复制或服务未运行期间历史恢复。

`classic-queue` 专项复用八个已登记设备类：配置序列化和旧格式兼容、混合功能队列与默认项编辑、内外层保存/取消、模式切换草稿保留、完整队列预览、两端截断/返回边界、仅相对激活触点的 32dp 下滑取消，以及 Classic/Popup 共用持续生命周期、Pointer Location、屏幕裁剪和真实 IME 文本/功能派发。JVM 单独保护生成几何、旧配置默认项、显式空队列与超长标签的显示/绑定分离；替换过时的循环选取断言。`classic-preview` 单独选择按键预览测试类，便于定位横向选择和下滑取消。专项登记不代表已经通过，实际结果见后续验证记录。

`keyboard-configuration` 单独运行 `KeyboardConfigurationTest`，用于配置格式、内置预置和程序回退模板的合同检查。维护者提供的初始化 JSON 可按实际需要绑定功能；测试验证往返保留，不以过时的默认绑定限制覆盖用户的新预置。

`calculator` 专项复用 `CompositionControllerTest`、`ImeChromeTest`，`CalculatorImeTest` 登记于 e2e/full：真实 IME 内验证小数/根式双候选、相同结果保留两项、无数字常数、φ 三候选、括号内虚部与 i 结尾、`^`/`pow()` 幂候选、点击后替换预输入、继续运算及字面提交、关闭计算模式和无效算式回退。控制器另验证清除实部/虚部的计算近似省略号，不修改普通语言候选中的省略号。纯语法、根式化简、分母有理化、嵌套降阶、常数与复数四则、主值开方/幂、割线边界及计算容量限制放在 JVM 层，避免以界面测试重复覆盖所有代数规则。

## 测试清理与覆盖维护

建立现行流程时已删除 `ExampleUnitTest`（2+2）、`ExampleInstrumentedTest`（包名）以及 `ClipboardQuickPasteTest`、`EmojiUpdateTest`。后两者主要比较硬编码常量或测试内复制的实现，不能证明生产快捷粘贴和更新流程正确。对应目的由真实生产入口的用例接替，并持续维护以下合同：

| 合同 | 新增/修订的覆盖 |
| --- | --- |
| 快捷粘贴 | 实际 service 状态、次数用尽、超时及关闭后旧回调不能粘贴/消耗次数，重新开启不能复活旧内容。保留发现缺陷的回归断言。 |
| 布局导入 | 无效/过大/读取中断不得改变文件、选择、页组、外观或 revision；成功导入长按半角逗号与功能映射，旧版本默认行为。 |
| 引擎开关 | 独立持久化、snapshot/Bundle 传递、全部原生功能关闭的行为、未知未来设置不被误删。 |
| Emoji | 实际安装目录的缺失/空/损坏/非法内容回退、有效目录与缓存失效；目录升级不依赖固定版本或总数量。 |
| 版本查询 | 成功缓存 5 分钟、失败缓存 30 秒及边界重试；关闭时不阻塞 UI、不发送旧页面回调、关闭后查询不抛异常。 |
| 错误诊断 | JVM 验证默认静默、即时关闭、嵌套加载阶段、固定词汇脱敏、失败输出隔离、限频及成功恢复。platform 验证独立偏好与进程快照、绑定拒绝/权限异常/失效回退、晚到回调及真实 E5 部署目录障碍；ui 验证调试开关操作和重建持久化。正常无候选、缺少可选目录、禁用引擎和过期结果不当作报错。Emoji 离线安装合同覆盖合法替换、无效文本与发布失败时原数据保留。规则及剔除入口见 [错误诊断说明](diagnostics.md)。 |
| 界面 | 候选最小尺寸随键盘几何变化、颜文字动作按键重复排序/管理切换后保持灰色；页面清空支持撤销。按键编辑器切换类型后仍能保存和取消，编辑区域限制高度并可滚动，避免动作按钮被裁切。剪贴板两列卡片跨行等大、列距缩小，超长预览出现省略号；长文和敏感条目的点击回调及测试编辑器仍收到完整 Unicode 原文。剪贴板倒序入口参照颜文字，验证完整序列翻转、按钮状态、刷新保留方向、正常顺序恢复和存储不变；左滑后排序/刷新不会重现等待撤销的条目，撤销和最终删除符合当前顺序；新增记录达到容量上限时，自动淘汰项不再显示无效撤销入口且不误删其余记录。复用状态栏时快捷粘贴与返回键盘后的原状态控件继续可用。 |
| 手势与快捷键 | 长按时间滑块由真实用户操作保存，重建页面和切换页组后保持全局时长；未配置或无效配置回退系统默认，越界配置限制在支持范围内。长按/滑动 fixture 与实际 IME 一样设置普通点击入口，验证同一按键的下一次触摸读取新时长、触发前仍为短按、松手仅提交长按项、取消后无残留计时任务。按用户确定的合同，Ctrl+Backspace、连续退格和配置绑定仍执行普通 Unicode 退格，消耗 Ctrl 状态，不发送按词删除事件。 |
| 英文上下文 | 不跨越其他文字/标点错误取词、系统 locale 不改变引擎输入、长词边界。 |
| 全半角转换 | JVM 覆盖互换映射、三态、单次完整字符及失败／旧快照；Android 验证输入时转换一次、已有预编辑与候选不重新转换、实际文字交给引擎、选区范围和回滚保护。真实 IME 检查单次／锁定、普通键与长按、多字键、内联／非内联及锁定持续；保留 Shift、Ctrl 与原文粘贴合同。通过 `width-swap` 专项验证，历史全段重绘断言按新合同更新。 |

保留配置编解码、文件事务、管理界面和实际 IME 分别覆盖同一功能的用例，因为它们验证不同边界。修正 Spinner 的显示名/文件名混淆、默认空格键及滑动映射、Emoji 当前分类/实际目录数量、旧 UI 标签和目标窗口定位。删除全屏截图；设备树定位限于受测包。恢复测试 fixture 时保留原 preference 的“缺失”状态，不把缺失擅自变为默认值。

端到端测试共用 `ImeTestDriver`：输入法切换后仅对测试自有编辑器请求显示，沿用原有总等待上限；候选在屏外时滚动到可见位置，异步重绘使点击返回 false 时重新取节点。点击一旦返回 true 就停止重试，并核对完整提交文本与 composing 已结束，防止重试造成重复提交或仅看到预输入原文便误判成功。E5 实时关闭测试等待各原生引擎重新查询后完整基础顺序恢复，不能把首个局部回复当作最终候选。

管理页用例通过实际 Group Settings / Page Settings 分页访问控件，固定预览区直接点击，不对没有 ScrollView 祖先的控件调用 scrollTo。IME 分类/页组菜单用例验证选择后面板和预输入仍在，返回键优先关闭菜单，再返回键盘。`ImeLifecycleTrace` 仅在测试内开启固定生命周期事件，失败时附上该用例的事件；结束后还原原诊断开关和日志文件，不输出输入文本或完整设备日志。

Shift / Caps Lock 指示由 `KeyboardWindowTest`（ui/full）验证真实控制器三态、标签与加粗、自定义符号色和格线开关、临时状态消耗、连续大写与重置；`ImeEndToEndTest`（e2e/full）验证实际输入法中的开启、锁定、连续输入、原文提交及关闭后的状态和大小写。既有控制器与按键预览用例继续保留。

## 后续变更规则

1. 先写清输入/输出及失败/关闭时行为，再选择最小有效测试层；纯规则放 JVM，Android 存储放 platform，native 行为放 engines，实际窗口放 e2e。不要为每个常量或 getter 加测试。
2. 修复缺陷保留能复现错误的用例；旧测试失败先分类：合同过时、fixture/定位错误、环境不支持、产品缺陷。产品意图不清楚时列出原行为、当前界面/文档及两种选择，询问用户；不能删除测试掩盖问题。
3. 输入相关至少考虑 Unicode 码点、组合/直接输入切换、删除与重输、候选过期、全引擎关闭、跨语言及符号/数字边界。新增引擎验证缺失资源/启动失败时仍可原文提交。
4. 配置变更保留旧版本样例，并验证导入失败无副作用、升级/降级的数据保留和未知字段策略。恢复所依赖的私有数据结构变化要重跑工作流主机故障测试与实际回滚验证。
5. 异步测试用明确 latch/事件和可控时钟，避免 sleep、无限等待或为了通过而增加超时。引擎候选验证明确示例和保留性；不要宣称单例排名等同广泛语言质量。
6. 每个设备 fixture 用测试自有目录/配置，在 finally 中清理；不会替代外部快照。新增外部存储、账户、剪贴板写入、持久系统设置或其他应用交互前，先询问用户是否扩大范围，再增加恢复检查及故障用例，不能擅自把系统设置加入快照。
7. 报告记录源码 revision/工作树状态、构建变体、设备 API/ABI、套件与每类结果、测试失败/环境错误及回滚结果。只有测试通过且状态恢复验证通过才可报完成；零用例、崩溃、超时、跳过不能当作通过。

## 发布与人工验证

完整自动回归之外，发布时使用专用设备/模拟器检查以下边界，记录具体环境与结果：

| 场景 | 关注行为 |
| --- | --- |
| 普通文本、多行、密码、数字及无 composing 的编辑器 | 正确上屏/删除/光标；密码等受限框不读取上下文、不显示旧候选。使用测试编辑器及合成文字。 |
| API 35 与目标 API 36；ARM64 与 x86_64 | 真实引擎/模型加载及窗口行为。未执行的平台单独标为待验。 |
| 16KB 页设备 | native 依赖真实加载验证；资源哈希、ELF／ZIP 对齐检查不等于运行通过。[Mozc](mozc-upstream.md#16kb-与验证边界)与 [Extensions](onnx-extensions-upstream.md#16kb-与验证边界)分别记录构建和应用接入边界，未执行的平台不能互相替代。 |
| 更新安装及旧配置 | 新旧 APK 升级、原布局/长按/页组/开关/颜文字及 Emoji 目录保留；回滚后原 APK 与数据恢复。正式签名 release 单独验证，debug 通过不代表 release 通过。 |
| 短信本地检测/Android autofill、系统剪贴板与网络 Emoji 更新 | 合成来源、权限拒绝、误匹配、敏感内容、离线/损坏下载；SMS OTP 引擎与自动复制双开关、本地与 autofill 模式互斥、拒绝权限不重复复制。执行前需确认范围并补对应隔离/恢复能力，不使用真实短信和私人剪贴板。 |

已知未解决边界：OTP 关键词子串可能误匹配，例如 `Your postcode is 1234` 或 `PINK shoes cost 1234`。这属于生产解析问题，不能通过断言错误行为或移除测试解决；保留为后续缺陷，新增反例并修正识别规则后验收。真实短信/系统剪贴板集成及广泛编辑器兼容性仍未标为通过。

## 2026-10-03 验证记录

本次验证针对 `0.0.2-dev` 的开发工作树（基准提交 `64fc0fe`，包含未提交变更），不是已提交或发布版本。完整报告记录 debug APK 的 SHA-256，便于区分后续构建。

- JVM 单元测试 85 项、流程/套件校验主机测试 47 项全部通过；debug 应用和测试 APK 编译通过，lint 0 Error、255 Warning。
- 资源校验通过：87 项引擎文件哈希及 118,346,824 字节的 E5 模型重组校验。ELF 对齐检查不作为 16KB 页设备运行证明。
- 专用只读模拟器，Android 15 / API 35、`arm64-v8a`：`full` 的 28 类共 141 项全部通过，0 失败、0 跳过。报告为 `app/build/reports/regression/a2f31874-d701-4e67-9f89-a00f5433a39b/summary.json`，其中 `success=true`、`restored=true`。修订后的端到端套件也单独通过。
- 流程实际验证过已安装 APK 与合成 CE/DE 配置、文件、`no_backup` 和缓存数据的往返恢复，包括目录 UID/GID、setgid 属性、权限、时间戳及内容校验；恢复失败保留备份的路径也已恢复完成。最终完整回归已恢复原安装状态并删除备份。
- 本次未执行实体测试机、API 36、x86_64、16KB 页设备、签名 release、真实短信/剪贴板和广泛编辑器矩阵；这些仍按上方发布流程单独验收。

## 2026-10-08 错误诊断验证

先将此前功能进度提交为 `6dc3e14`；本次诊断验证针对其上的开发工作树。完整报告记录实际 debug APK 和测试 APK 的 SHA-256。

- JVM 单元测试 105 项、流程工具主机测试 47 项全部通过；debug 应用和测试 APK 编译通过，lint 0 Error、255 Warning，未新增 lint 警告。套件清单校验通过。
- 87 项引擎文件哈希及 118,346,824 字节 E5 模型重组校验通过，仍不作为 16KB 页设备运行证明。
- 专用只读模拟器，Android 15 / API 35、`arm64-v8a`：最终 `full` 的 29 类共 169 项全部通过，0 失败、0 跳过。报告为 `app/build/reports/regression/2d65ac9a-363a-4f32-bff5-c7079a8c70c6/summary.json`，其中 `success=true`、`restored=true`。覆盖实际 Rime/Mozc/LatinIME/E5、诊断故障与通信、开关 UI 及 Emoji 离线发布故障。
- 首轮报告 `app/build/reports/regression/d92a29b7-eb99-435e-aca2-10153c27ef6f/summary.json` 中，新增 UI 用例误将 `performClick()` 返回值当作开关生效条件，已改为验证实际选中状态和保存值；另有既有端到端用例在首次获取 IME 窗口时超时，原因尚未确定，完整重跑未再出现。没有删除用例、扩大等待上限或修改生产逻辑来掩盖失败；保留两轮报告区分首次失败和最终通过。
- 两轮均经保护工具备份、回滚和校验成功后删除备份；最终 `pending` 为空，专用模拟器已关闭。未执行实体机、API 36、x86_64、16KB 页设备、签名 release 或真实短信/剪贴板/公网更新检查。

## 2026-10-08 剪贴板倒序验证

- 新增 5 项设备回归，覆盖完整显示序列倒序及恢复、与颜文字一致的按钮样式、刷新保留方向、Unicode/敏感内容完整粘贴、快捷粘贴状态控件重新挂载、真实左滑撤销与提交删除，以及容量淘汰后无效 Undo 关闭。滑动用例登记在 `ui` 和 `full`，仅使用测试自有数据和视图。
- 最终 debug 应用与测试 APK 编译通过，JVM 单元测试 105 项、流程工具主机测试 47 项全部通过，lint 0 Error、255 Warning，未新增 lint 警告。引擎资源校验及套件清单校验通过。
- Android 15 / API 35、`arm64-v8a` 专用只读模拟器：最终 `full` 的 30 类共 174 项全部通过，0 失败、0 跳过；报告 `app/build/reports/regression/1bcf834e-714f-4de9-a35d-46ef57a2d649/summary.json` 中 `success=true`、`restored=true`。容量边界修复前的首轮 173 项也全部通过，保留报告 `app/build/reports/regression/a459adba-4973-445c-9072-1b8f1c5f9d70/summary.json` 区分构建版本。
- 两轮均已恢复并校验原软件安装状态与私有数据，之后删除备份；最终 `pending` 为空，模拟器已关闭。未执行实体机、其他 API/ABI 或真实系统剪贴板操作。

## 2026-10-08 0.0.2 发布准备验证

- `versionName` 已改为 `0.0.2`，`versionCode` 保持 2；开发分支仍为 `0.0.2-dev`。README、更新日志与开发计划当前状态同步更新。
- 离线 `testDebugUnitTest assembleRelease lintRelease` 通过；单元测试任务复用此前 105 项通过结果，release lint 为 0 Error、253 Warning。未改动输入行为，未重新运行设备回归；前述 174 项设备结果对应版本号调整前的 debug 构建。
- 核对生成 APK 的实际 manifest：包名 `com.example.ipa_board`、版本 `0.0.2`、代码 2、最低 API 35、目标 API 36。产物为 `app/build/outputs/apk/release/app-release-unsigned.apk`，`apksigner verify` 确认缺少签名；这是未签名构建检查，不是正式发布包验收。
- 本次未合并、打标签或发布。正式签名 release 的设备/升级验证仍须符合本页状态保护规则，不得直接安装绕过备份。文档本地链接与 30 类设备套件登记校验通过。

## 2026-10-08 v0.0.2 签名包核对

- 用户已手动构建签名包 `app/build/outputs/apk/release/IPA_Board_v0.0.2.apk`，实际 manifest 的版本名为 `0.0.2`、版本码为 2、最低 API 35、目标 API 36。`apksigner verify` 通过，使用 APK Signature Scheme v2；签名证书与旧 `0.0.1` 包一致。
- APK SHA-256 为 `63b1f783b8b307854a9873f4773d42ac13e477a6b85431c6d74556cf42a2326b`。`app/release/app-release.apk` 是相同新包的副本；旧 `0.0.1` 归档 APK 已按用户要求删除。
- 正式版本文档采用 `v0.0.2` 标签命名，README 移除发布步骤。此次仅核对主机上的包和签名，未安装、运行或进行升级测试；不得将上述签名检查及既有 debug 回归视为签名 release 设备验证通过。

## 2026-10-09 IPA 接入验证

- 开发工作树基于 `bed596b`（0.0.3-dev）；debug 编译、设备测试 APK 编译和 lint 通过，JVM 110 项、流程工具主机测试 47 项通过。lint 为 0 Error、257 Warning；93 项引擎资源哈希与 E5 重组校验通过。
- Android 15 / API 35、ARM64 专用只读模拟器：最终 full 的 33 类、184 项通过，0 失败、0 跳过；报告为 `app/build/reports/regression/7ab052f2-97a0-4f23-bb68-d9d5b257ce4d/summary.json`，success=true、restored=true。验证真实 IPA 中英日候选、Unicode 混输、旧引擎打开新二进制词典、旧 mmap 继续可查询，以及独立资源更新、损坏/不兼容/断网回退和管理页生命周期。
- 首轮 ipa 的 10 项中 6 项通过、4 项失败；事务测试发现 `/data/user/0` 与 `/data/data` 的路径身份差异。统一资源根目录为 canonical path 后完整回归通过，保留首轮报告 `21ce8bbb-6aa3-497e-82d0-5ee9bc201f83`，未删断言或增加等待时间。两轮均经保护工具恢复原 APK 与私有数据，校验后删除备份；pending 为空。
- 未执行实体机、其他 API、x86_64 IPA 包、16KB 页设备或签名 release 运行；常规回归使用注入网络，真实上游更新可达性单独检查。

- 完整回归后，真实联网检查发现公共 GitHub API 限流，版本检查改为直接读取仓库 board-update.json，并按 artifactCommit 固定下载产物；兼容性探测增加实际非空 JNI 查询。重新编译、110 项 JVM 与 lint 通过，最后 ipa 套件 10 项通过、0 失败/跳过，报告 `96f325f6-592f-4c69-8b20-8f56530dfc9c` 的 success/restored 均为 true，备份已删除。前一轮清单调整复测也通过，报告 `77e51354-0cfb-40cc-9e4d-9e25ef8cf523`；184 项完整结果对应这两项最终调整前的构建。
- 上游开发分支已发布产物提交 `af73155` 与清单提交 `b46a1b9`。通过电脑已有代理只读验证真实远程清单及 DEX、JNI、词典的长度和 SHA-256，三者均匹配；这是主机联网验证，不是手机公网更新测试。

## 2026-10-20 回归失败修复

本次针对 `38be5b9` 上的未提交工作树，继续处理 #8 首次验收中暂缓的失败，保留全部旧用例与失败报告。

- 管理界面用例改为实际选择 Group Settings / Page Settings 分页；固定预览区直接点击，弹窗的 Delete 操作用按钮 ID 消除标题歧义。清空/撤销、取消、重建与配置持久化断言继续保留。
- 修复显式生命周期 trace 被自动阶段开关过滤，以及 IME 未初始化本地日志上下文的问题。JVM 验证每个显式事件只输出一次、自动静默阶段不受影响及关闭后立即停止；设备验证确切固定事件序列，日志 fixture 使用独立目录。
- 真实 IME 失败追踪证实：可获取输入焦点的分类/页组 PopupWindow 会结束并重建编辑器输入会话，关闭当前面板。菜单改为保留编辑器焦点，统一跟踪和清理浮窗；返回键先关闭菜单，再返回键盘。回归保留 Emoji 分类切换后的预输入、重复 Emoji 提交、页组切换、空组高度、全半角和真实触摸长按，新增菜单返回断言；等待的是退场动画实际完成，没有扩大旧等待上限。
- 回归工具过去将 Android 新增的默认模式使用记录当作 app-op 配置变化，导致收尾误报。现按本设备只读查询到的默认模式规范化包级/UID 级配置，非默认设置继续严格匹配；无法解析则停止并保留恢复入口，临时状态仍不写入快照。主机覆盖默认使用记录、真实非默认配置、未知输出拒绝和差异报告。
- 主机：debug 应用及测试 APK 编译通过，115 个 JVM 测试、49 个流程工具测试全部通过；lint 0 Error、269 Warning。93 项引擎资源哈希及 118,346,824 字节 E5 重组校验通过。
- 最终专用只读模拟器 Android 15 / API 35、`arm64-v8a`：`full` 的 35 类共 193 项全部通过，0 失败、0 跳过。报告 `app/build/reports/regression/af9d783d-ab24-43eb-a4eb-8f8f475ecd48/summary.json`，`success=true`、`restored=true`、`roundtrip_verified=true`。包含实际 APK 与合成 CE/DE 配置、文件和缓存往返恢复验证。
- 原软件及私有数据自动恢复并校验成功，备份已删除，`pending` 为空，模拟器已关闭。首轮保留的快照也已显式恢复验证并删除。未操作实体手机；未验证其他 API/ABI、16KB 页设备、签名 release 或真实短信/系统剪贴板。

## 2026-10-20 Emoji 最右列触摸修复（#3）

验证基于 `820d01e` 上的 #3 分支工作树，debug。Emoji 页改用与颜文字页一致的 GridView 普通纵向滚动和条目点击，不启用快速滚动的扩展触摸区域，也不让单元格单独消费点击；保留复用、类别、字号与普通滚动指示器。

- 新增触摸回归覆盖 280×168 dp 和 360×280 dp 两种键盘区域：最右列边缘按下不插入、抬起准确回调一次；同一区域纵向拖动不插入且确实移动列表；停止滚动后点击回收单元格对应当前条目；取消触摸不插入，使用记录总次数与回调次数一致。使用测试自有视图和独立使用记录目录。
- 旧实现报告 `app/build/reports/regression/5a4ec9c0-894b-4a09-8b9d-49bed04f61a4/` 在最右列边缘点击断言失败，验证用例能发现 #3，测试后恢复并删除备份。
- 首次修复报告 `app/build/reports/regression/31c171a1-3b6d-47c7-9b24-b007a10e0a4e/` 中初始边缘点击已通过，但新增手势 fixture 使用未来事件时间且未等待滚动停止，滚动后的点击失败；现改为真实时间推进并观察原生空闲状态。该轮既有真实长按用例还在初始 IME 显示前超时，未改动其断言或扩大等待，最终完整回归未复现。保留失败报告；该轮软件也已自动恢复并校验后删除备份。
- 主机编译与 115 个 JVM 测试、49 个流程工具测试通过；lint 0 Error、269 Warning。35 类设备套件登记通过，93 项引擎资源哈希与 E5 重组校验通过。
- 最终 Android 15 / API 35 / `arm64-v8a` 专用只读模拟器：`full` 的 35 类共 **194 项全部通过**，0 失败、0 跳过，包含真实 IME Emoji 类别、连续 Unicode 提交、返回及长按用例。报告 `app/build/reports/regression/b4886599-f20e-4392-8a1b-90f69e25988b/summary.json` 为 `success=true`、`restored=true`。
- 原软件与私有数据已恢复并校验成功，备份已删除，`pending` 为空，模拟器已关闭。未操作实体手机；Issue 中的 Samsung One UI 7.0 设备、其他 API/ABI、签名 release 尚未验证。

## 2026-10-20 Emoji 连续分区与分类导航

验证基于 `194012f` 上的 #3 分支工作树，debug。Emoji 使用连续回收网格，常用区在前，随后按目录原有官方分类排列并显示全宽标题；移除 All，菜单选择改为跳转，列表顶部所在分类同步 status 与菜单选中项。

- 新增 JVM 分区合同覆盖官方分类顺序、全部条目及完整 Unicode 保留、独立常用前缀与空目录。设备验证所有分类跳转不筛选条目、普通滚动触发分类同步、空常用提示、短尾分类顶部定位和点击更新常用后保持位置；保留两种键盘尺寸的最右列点击、拖动、取消及回收后点击合同。
- 真实 IME 验证普通滚动更新 status、打开菜单时选中最新分类、菜单跳转保留预输入、完整 Unicode 连续提交与两级返回。触摸 fixture 使用自有 RecyclerView 和独立使用记录，不读取私人输入或剪贴板。
- 主机 debug 应用及测试 APK 编译、117 项 JVM 测试、49 项流程工具测试通过；lint 0 Error、269 Warning，与修改前数量一致。35 类设备套件登记及 93 项引擎资源哈希、E5 重组校验通过。
- Android 15 / API 35 / `arm64-v8a` 专用只读模拟器：`emoji` 专项 9 项通过，报告 `app/build/reports/regression/e358fd82-3890-4f7e-b3c0-80a796bfcfe9/summary.json`；最终 `full` 的 35 类共 **195 项全部通过**，0 失败、0 跳过，报告 `app/build/reports/regression/1f9ff757-fce5-445d-87d6-4bd7f2a49bb9/summary.json`。两轮均为 `success=true`、`restored=true`。
- 两轮原软件与私有数据均已恢复并校验，备份已删除，`pending` 为空，专用模拟器已关闭。未操作实体手机；其他 API/ABI、Samsung One UI 7.0、签名 release 尚未验证。本轮未重复执行额外合成 CE/DE 往返自检。

## 2026-10-20 Caps Lock 状态指示（#11）

验证基于 `835f1db` 上的 #11 分支工作树，debug。渲染层使用控制器的完整 `ShiftState`：关闭为 `Shift`，临时启用为 `Shift •`，锁定为加粗的 `Caps Lock •`；按键预览和无障碍状态同步，沿用页组颜色。控制器切换、输入与序列化逻辑未改变。

- 新增 renderer 用例驱动真实控制器，覆盖临时 Shift 消耗、锁定连续输入、解锁及重置，并在白色/自定义符号色、有/无格线下核对标签、加粗、预览与状态。新增真实 IME 用例核对完整的临时/锁定/解锁状态与 `AABa` 输出及 composing 状态；原控制器、快捷键和触摸长按回归保留。
- 主机 debug 应用及测试 APK 编译、117 项 JVM 与 49 项流程工具测试通过；lint 0 Error、269 项既有 Warning。35 类套件登记、93 项引擎资源哈希与 E5 模型重组校验通过。
- 现有模拟器占用原 AVD，另建专用临时 AVD，使用相同 Android 15 / API 35 / `arm64-v8a` 系统镜像；未操作既有模拟器或实体手机。首轮启用 `--verify-roundtrip`，合成 APK/CE/DE 私有数据往返恢复通过。
- 首轮报告 `app/build/reports/regression/92725503-6504-4939-99d8-e243931acce0/summary.json` 执行 197 项，195 通过、2 失败：新增字体断言未考虑 Android 默认 Typeface 可为空，已修正为空即非加粗，保留锁定必须加粗的断言；旧 `actualTouchHoldCommitsOnlyOnRelease` 在首次显示 IME 节点时超时，尚未执行触摸。新增 Caps Lock 真实 IME 用例当轮已通过。保留失败报告，不修改旧断言或扩大等待上限；该轮恢复校验与合成往返验证成功，备份已删除。
- 最终完整复测报告 `app/build/reports/regression/cc1e2c72-0706-4ac5-a8d3-011b311ba09e/summary.json`：35 类共 **197 项全部通过**，0 失败、0 跳过，`success=true`、`restored=true`。新指示用例与旧长按用例均通过。
- 两轮原软件及私有数据均已恢复校验并删除备份，`pending` 为空；专用模拟器关闭并清理临时 AVD。未验证其他 API/ABI、实体设备或签名 release。本轮未在 GitHub 创建、审查或合并 PR。

## 2026-10-23 远程键盘模式 Phase 1（#4）

验证基于 `e4e6597` 上的 #4 分支工作树，debug。仅实现可绑定的模式切换和引擎状态管理，不包含内置远程传输、蓝牙或 Wi-Fi 连接。切换不提交或清空预输入，退出恢复原配置而非全部启用；记录和引擎覆盖值使用同一 Preferences 事务同步写入。

- 主机：117 项 JVM 与 49 项流程工具测试通过；debug 应用及测试 APK 编译、38 类套件清单和 93 项资源哈希、E5 模型重组校验通过。lint 0 Error、270 Warning，其中新增一项 `ApplySharedPref` 来自恢复快照刻意使用同步 `commit()`，其余 269 项为既有警告。首轮 lint 在新测试源码的 Kotlin FIR 分析中发生工具异常，完成文件写入后重新编译和 lint 通过，未禁用检查。
- 使用独立临时 Android 15 / API 35 / `arm64-v8a` 模拟器，未操作已连接的实体手机或既有模拟器。`remote-keyboard` 专项 6 类 **50 项全部通过**，报告 `app/build/reports/regression/bf25a3aa-d30a-4bbf-a217-c1dc84e1d1c8/summary.json`，`success=true`、`restored=true`、`roundtrip_verified=true`；额外验证了安装 APK 及合成 CE/DE 私有数据往返恢复。
- 最终 `full` 的 38 类 **216 项全部通过**，0 失败、0 跳过。报告 `app/build/reports/regression/8d86a504-9de8-4ecd-bfb2-66eedadf720e/summary.json`，`success=true`、`restored=true`。覆盖全部引擎开关、故障恢复、异步过期回复、实际键盘入口及既有引擎、界面和语义模型。
- 两轮原软件及私有数据均恢复并校验成功，备份已删除，`pending` 为空；专用模拟器已关闭并清理临时 AVD。未验证实体设备、其他 API/ABI、签名 release、真实强制终止恢复或第三方远程应用兼容性；控制器重建及输入会话重开已覆盖，不能将其等同于实机杀进程测试。

### ⌁ 默认入口调整

- 后续工作树将 Remote Keyboard Mode 的绑定键标志统一为 `⌁`，在多功能栏的 status 与全半角键之间加入默认入口；与绑定键共享持久化状态。入口复用既有工具栏按钮样式，打开面板或显示自定义 status 时切换不关闭面板、不替换 status。
- 更新旧的“工具栏无入口”合同，保留默认键盘布局不自动新增绑定的检查；真实 IME 验证通过工具栏开启、绑定键关闭及状态同步。`remote-keyboard` 专项纳入 `ImeChromeTest`，验证入口顺序、样式及开关状态。
- 本轮 debug 编译、117 项 JVM 测试及 lint 通过（0 Error、270 Warning）。专用 Android 15 / API 35 / ARM64 模拟器专项 **56 项通过**，0 失败、0 跳过，报告 `app/build/reports/regression/8f076812-d5d3-4076-aab0-0c9d1cd55e64/summary.json`，`success=true`、`restored=true`；原软件与私有数据恢复校验通过，备份删除，`pending` 为空。未重复运行完整回归，前述 216 项结果属于入口调整前的版本；其他未测范围不变。

## 2026-10-24 浮窗多功能操作（#20）

开发基于 `a06c10c`；配置与几何基础已提交为 `342a722`，编辑器、运行时及回归针对其上的开发工作树，debug。

- 主机：128 项 JVM、49 项流程工具测试通过；应用及测试 APK 编译、43 类套件登记、93 项资源哈希与 E5 模型重组校验通过。lint 0 Error、276 Warning；保留当前建议级警告，没有禁用 lint。浮窗运行时缓存不可变绘制数据，编辑器复用 Path，避免每次绘制造成不必要分配。
- 使用独立临时 Android 15 / API 35 / `arm64-v8a` 模拟器。首轮 `popup` 报告 `app/build/reports/regression/17e20660-8cd4-4e86-a09f-41baba053802/summary.json`：45 项执行，41 通过、4 失败、0 跳过；合成 APK/CE/DE 私有数据往返恢复通过。修正新增测试的浮点精确相等、提示条动画期间提前点击，以及正常 UP 后再断言孤立 CANCEL 的错误；未删除用例或扩大旧等待上限。
- 第二轮 `popup` 报告 `app/build/reports/regression/c6a79bec-8655-4b0a-9488-18cc2b22ecd1/summary.json`：45 项执行，44 通过、1 失败。实际跨窗口输入发现共用 `CompositionController.backspace()` 按 UTF-16 单元删除，会切断 Emoji 代理对。用户明确暂不修复，#20 只验证与 Classic 行为一致；保留完整 Unicode 输入检查，退格改用真实 Classic 物理按键作为文本及 composing 状态基准，不把缺陷输出写成正确预期。该问题仍见[已知缺陷](popup-multifunctional-actions.md#已知的共用功能缺陷)。
- 上述两轮均恢复并校验原软件与私有数据成功，之后删除备份。未操作实体手机或既有模拟器。
- 首轮 `full` 报告 `app/build/reports/regression/56285c83-ed8d-4af7-9ff0-b0fe928ac392/summary.json`：43 类、240 项执行，238 通过、2 失败、0 跳过。旧 `actualTouchHoldCommitsOnlyOnRelease` 在首次获取 IME 节点前超时，尚未执行触摸，历史有同类记录；新增 Popup 真实输入第一次滑动后为空。新 fixture 随后改为先等待本布局的第 3 个按键，并观察按键位置稳定后才注入，而非使用可能尚在移动的首次坐标；未调整文本断言或扩大等待上限。保留原断言及报告，该轮恢复校验成功并删除备份；这些失败不作为通过结果。
- 新增快速 `popup-ime` 验证后两项真实 IME 用例通过，报告 `app/build/reports/regression/41e91514-5c9c-43a6-97ed-f01d4d15942e/summary.json` 为 `success=true`、`restored=true`，备份已删除。验证完整 Unicode 原文输入、实际 Classic 对照、编辑器焦点、离窗立即取消及回返不触发；该结果不等于已修复共用 Unicode 退格缺陷。
- 最终 `full` 报告 `app/build/reports/regression/31aa174a-5d22-49c5-92cf-5fbec209c6d7/summary.json`：43 类 **240 项全部通过**，0 失败、0 跳过，`success=true`、`restored=true`。包含全部 23 项新增浮窗设备用例和原有引擎、配置、界面、端到端及语义模型回归；此前等待节点超时的旧长按用例本轮通过，未改动其断言或等待上限，偶发原因仍未确认。
- 最终已恢复并校验原软件及私有数据，删除备份，`pending` 为空；独立模拟器已关闭并删除临时 AVD。未验证实体手机、其他 API/ABI、16KB 页设备或签名 release；共用 Unicode 退格缺陷按用户决定保留，不作为 #20 已修复项。

### 浮窗拖移、Pointer Location 与无描边

验证基于 `beabc07` 上的后续工作树。编辑器选中浮窗后可直接平移四顶点，内部项目和基准点不随动；普通预览与 Popup 共用实时 Pointer Location 绘制层，沿用屏幕坐标转换、路径/坐标线/准星颜色和差值混合；两处圆形项目均去掉描边并保留反色反馈。

- 新增 4 项设备用例，复用既有测试类和套件：平移与 Undo/Redo/取消回滚、编辑器无描边与图标反色、真实 Chrome→按键→Popup 接线及坐标/颜色/差值/关闭后刷新、运行时无描边与激活反色。仅绘制测试自有视图，不截取其他应用。
- 主机：128 项 JVM、49 项流程工具测试通过；debug 应用/测试 APK 编译、套件登记和 93 项资源哈希/E5 重组校验通过。lint 0 Error、276 Warning。
- Android 15 / API 35 / ARM64 独立临时模拟器：`popup` 的 8 类 **49 项全部通过**，0 失败、0 跳过。报告 `app/build/reports/regression/8a5e6733-e315-47e3-aaa3-864fae80bf6b/summary.json` 为 `success=true`、`restored=true`、`roundtrip_verified=true`。包含实际 APK 及合成 CE/DE 私有数据往返恢复。
- 原软件及私有数据已回滚校验，备份删除，`pending` 为空；临时模拟器已关闭并清理 AVD，未操作既有模拟器或实体手机。本轮未重复完整回归；此前 240 项完整结果对应 `beabc07` 的实现。其他 API/ABI、签名 release 及实体设备仍未验证，共用 Unicode 退格缺陷保持原状。

## 2026-10-24 多功能栏共享预览与绑定（#9）

基于 `5f5595c` 上的 #9 开发工作树，debug。Shortcut Management 与 IME 共用 `MultifunctionBarView`，六个固定位置可独立绑定全部现有功能或文本；status 和候选栏保持专用。配置采用稳定位置/动作标识，与键盘页 JSON 分离；按位置回退损坏或未知动作，编辑时保留其他位置和未知字段。保存后仅刷新工具栏，执行复用服务的现有按键入口；Continuous Delete 在配置的长按时间后重复，离开、松手、取消、重绑定或卸载视图后停止。

- 主机：128 项 JVM、49 项流程工具测试通过；debug 应用/测试 APK 编译、45 类套件登记、93 项引擎资源哈希与 E5 重组校验通过。lint 为 0 Error、277 Warning；新增的可访问性提示来自平台 Button 普通点击经 `super.onTouchEvent` 分发，触摸及可访问点击均有实际用例，未禁用 lint。
- 新增 7 项设备用例，分别登记到 `ui`、`e2e` 及 `full`；专项 `multifunction-bar` 同时包含原有 Chrome 和输入控制器合同。覆盖配置回退/持久化/未知字段、保存取消与页面重建、共享几何、长标签省略与完整绑定、全动作分发、同一模式在多个入口的状态同步、Shift/Ctrl/Caps Lock、面板/status/候选快照保留，以及全引擎关闭时实际文本输入、模式切换和持续删除。
- 独立临时 Android 15 / API 35 / ARM64 模拟器，未操作已运行的模拟器或实体手机。首轮专项报告 `app/build/reports/regression/b2c5d683-1983-499c-bdcc-93b895cbd236/`：5 项执行，4 通过、1 失败，触摸 fixture 在平台 Button 排队的点击回调前读取计数。增加 UI 队列同步及布局就绪断言，未改变产品逻辑或放宽等待；该轮软件及合成 APK/CE/DE 私有数据往返恢复通过，备份已删除。
- 第二轮报告 `app/build/reports/regression/1b7ec4e4-ffbc-434a-b3a4-3a07272a0d7a/`：32 项执行，31 通过、1 失败，新断言误认为关闭全半角转换后预输入显示保持不变。现按既有 `refreshOutput()` 行为验证从原始编码重绘，同时保留重绑定本身不得改变预输入的断言；未修改全半角实现。修正后的专项报告 `app/build/reports/regression/588ff91c-11fc-4391-bc67-f9a1d36c20ae/` 为 **32 项全部通过**；上述各轮均 `restored=true`，备份删除。
- 首轮完整回归报告 `app/build/reports/regression/b2cb176f-ebd3-4111-9dfe-e6a775e9351d/`：45 类、251 项执行，250 通过、1 失败、0 跳过，新增用例全部通过。旧 `widthSwapPreservesNativePinyinEncodingAndCandidateCommit` 在 `awaitKeyboard` 等待 IME 窗口前置条件时超时，尚未执行输入断言；历史有类似窗口等待现象，原因未确认，不记作通过，也未修改旧测试的断言或等待时间。该轮恢复校验通过，备份已删除。
- 保持功能代码、断言和等待时间不变的第二轮完整报告 `app/build/reports/regression/9590e813-e4f8-4379-a42a-30620713c154/`：同为 45 类、251 项执行，250 通过、1 失败、0 跳过。前轮超时的用例本轮通过；`PopupActionsImeTest.originalPointerSelectsPopupTextAndFunctionWithoutLosingEditorFocus` 本轮在同一 `awaitKeyboard` 前置阶段超时，该用例前轮通过。新增 7 项在两轮均全部通过，但两轮完整结果都为失败，不能合并为一轮完整通过；窗口等待问题仍待调查。
- 两轮完整回归均 `restored=true`，原软件及私有数据校验成功后删除备份，`pending` 为空；临时模拟器已关闭并清理 AVD。窗口等待问题另行调查，本次不修改既有功能键逻辑。未验证实体设备、其他 API/ABI、16KB 页设备或签名 release；共用 Unicode 预输入退格缺陷保持原状。

## 2026-10-24 计算器括号分组（#18）

验证对象为 #18 功能分支的未提交工作树，基准提交 `4dd7cfc`。此次仅修改纯 Kotlin 求值器及文档，沿用词法分析 → 调度场算法 → 逆波兰求值流程；不改候选服务、计算模式开关或键盘布局。

- `CalculatorEvaluatorTest` 共 13 项通过，其中新增 7 项覆盖三种括号、全部内外层样式组合、嵌套优先级、分组前/内负号、原有小数格式与除零、空/错配/未闭合分组、禁止隐式乘法、末尾运算符预览及 2000 层嵌套。`1+2/3` 仍为 `1.6667…`，`(1+2)/3`、`[1+2]/3`、`{1+2}/3` 与 `{[1+2]*3}/9` 均为 `1`。
- 最终工作树离线主机检查：135 项 JVM 测试通过（0 失败、0 跳过）；49 项流程工具测试通过，45 个设备测试类的套件登记校验通过；93 项引擎资源哈希与 E5 重组校验通过。
- debug 应用与 instrumentation APK 编译通过；`lintDebug` 为 0 Error、277 Warning。`git diff --check` 通过。
- 本次按纯计算规则选择 JVM 回归层，未连接或修改测试机，未执行设备回归、实体设备或签名 release 验证。既有设备测试结果不作为此次运行证据。
- 未支持的非括号字符仍沿用旧有跳过行为；本次未修复所有未知语法的识别与回退。未新增科学函数、隐式乘法或括号专用默认按键。

## 2026-10-24 计算器二次根式与双候选

验证对象为 #18 功能分支的未提交工作树，基准提交 `ace1039`。追加用户确认的 `√` 与 `sqrt(...)` 两种语法、嵌套根式、小数在前/精确形式在后且始终保留两项的候选合同。普通无根式表达式沿用原 BigDecimal 求值路径。

- 最终 JVM 回归 146 项通过（0 失败、0 跳过），其中根式新增 11 项用例覆盖整数/分数平方因子、同类合并、乘除与分母有理化、嵌套保留/降阶、81 组不同因式分解顺序、精确结果重新输入、非法/非实数/容量限制及候选覆盖层的启停与旧结果清理。`√8+√2` 返回 `4.2426…` 与 `3√2`，`√4` 返回两项 `2`，`√(3+2√2)` 化为 `1+√2`，`√(2+√2)` 保留嵌套形式。
- 49 项流程工具测试、46 个设备测试类的套件登记、93 项引擎资源哈希与 E5 重组校验通过；debug 应用与 instrumentation APK 编译通过，lint 0 Error、277 Warning。最终结果长度保护及精确正负判断调整后，重新通过上述 JVM、编译、lint 与设备专项。
- Android 15 / API 35 / ARM64 独立临时只读模拟器运行 `calculator` 专项：3 类、21 项全部通过（0 失败、0 跳过），其中新增 `CalculatorImeTest` 3 项。初轮报告：`app/build/reports/regression/9ccf77c0-1d62-4b7f-a1ae-0ab2cf5d9dbf/`；最终构建复验报告：`app/build/reports/regression/32dae78e-9783-4a22-b930-2c97c4555fd5/`，均为 21/21 通过。初轮先验证 APK/CE/DE 合成数据往返恢复；各轮专项完成后恢复原软件与私有数据并校验，删除备份，待恢复列表为空，临时模拟器已关闭并清理。
- 精确计算使用表达式内的有理系数与实二次扩张，不以浮点近似判定代数相等或正负；小数以 192 位有效精度估值后显示最多四位小数。支持常见二项嵌套降阶和已有数域中的平方识别，其余保留嵌套根式；不同等价表达式不保证使用唯一的书写形式。
- 为限制 IME 线程工作量，含根式输入最多 4096 字符、最多 8 个独立二次扩张、256 个基项、50000 次内部工作计数；约分后系数分子/分母最多 512 bit，需分解的根式整数最多 128 bit，精确结果正文最多 1000 字符。超过容量、非实数或无效输入均撤下计算候选，保留字面输入及其他引擎候选，不回退为忽略根号的错误计算。
- 未执行此次完整设备套件、实体设备、其他 API/ABI 或签名 release 验证；未新增默认根号键，未支持幂、复数或三角函数。无根式路径仍跳过未知非括号字符的既有问题未修复。

## 2026-10-24 常数、黄金分割比与复数候选

验证对象为 #18 功能分支的未提交工作树，基准提交 `8913712`。本轮合同覆盖前一轮对非实数直接回退的限制：允许复数运算与主值开方，负数被开方数转换为正根式乘 i。按用户后续更正，所有虚部系数（包括 ±1）都置于括号内、i 放在末尾；近似省略号分别跟在对应系数后，虚部的省略号位于括号内。例如 `√(-2)` 返回 `(1.4142…)i` 与 `(√2)i`，`sqrt(i)` 返回 `0.7071…+(0.7071…)i` 与 `√2/2+(√2/2)i`。

- `e`、`π`、`φ`、`i` 可单独或混合参与四则及开方，不需要输入数字才能显示计算候选。根式/e/π/i 表达式提供“小数、精确符号式”两项；含 φ 时提供“完整小数、展开 φ 后的精确根式、保留 φ 的符号式”三项，相同结果仍保留各项。φ 的小数会完成整个分式的求值，精确项保留 `(1+√5)/2` 的根式语义；e、π 在精确式中保持符号。
- 最终 JVM 155 项通过（0 失败、0 跳过），新增 `ConstantComplexCalculatorTest` 9 项，覆盖常数合并/抵消、φ 展开及关系 φ²=φ+1、符号根式、复数四则与主值开方、负分母的正根号、精确结果重新求值、候选数与容量回退。上一版负数根号的错误断言改为本轮复数合同，保留原无效/未闭合语法回归，并为两种负嵌套被开方数补充新结果验证。
- 49 项流程工具测试、46 个设备测试类的套件校验、93 项资源哈希及 E5 重组校验通过。debug 应用与 instrumentation APK 编译通过；lint 0 Error、277 Warning。最后仅补充 JVM 负嵌套样例并重新通过 JVM，生产代码及设备 APK 未变。
- Android 15 / API 35 / ARM64 独立临时只读模拟器：`calculator` 专项 3 类、25 项全部通过（0 失败、0 跳过），包括 `CalculatorImeTest` 6 项、`CompositionControllerTest` 13 项、`ImeChromeTest` 6 项。报告：`app/build/reports/regression/9364d8d0-561c-4160-be65-8c607f1ee27d/`。通过 APK/CE/DE 合成数据往返恢复校验；结束后原软件与私有数据恢复并校验，删除备份，待恢复列表为空，临时模拟器关闭并删除。
- 精确实根式继续使用二次扩张与有理系数；复数按实部/虚部分离计算，符号表达式保留 e、π、φ，允许同类合并、因子抵消和平方根因子消去。e、π 离线计算并缓存约 204 位有效数字，求值采用 192 位有效数字后显示最多四位小数；含符号常数的大小比较使用高精度估值，未将其描述为任意精度的符号判号或完整计算机代数系统。
- 沿用有界容量与原文字面回退；符号层另限制 20000 次内部工作计数、128 个和式项、32 个乘法因子和 8 层符号根号。除已有 `sqrt(...)` 语法与四个常数外，其他字母按用户要求继续跳过，包括根式表达式；原先根式路径的严格未知字符拒绝不再作为当前合同。未新增幂、三角函数、常数专用默认键，也未执行完整设备套件、实体设备、其他 API/ABI 或签名 release 验证。

## 2026-10-24 次幂与 pow 函数

验证对象为 #18 功能分支的未提交工作树，基准提交 `63ddb3a`。按用户确认支持 `^` 与 `pow(底数,指数)`，不增加 `**` 别名。连续幂右结合，优先级高于负号、低于显式根号函数；例如 `2^3^2=512`、`-2^2=-4`、`(-2)^2=4`、`sqrt(-1)^2=-1`。pow 的逗号必须属于对应函数的两参数列表，嵌套函数、负指数与三种分组均纳入回归。

- 整数（含零/负整数）幂精确计算；可构造的分数幂优先使用已有根式、完美有理数根和可构造单位圆相位。一般无理数或复数指数采用 `z^w=exp(w Log(z))`，负实轴取上侧主值，幅角范围为 `(-π,π]`；参考 [NIST DLMF §4.2](https://dlmf.nist.gov/4.2)。不能化简的精确项保持可重新输入的幂式，不将高精度近似系数伪装为精确根式，也不对非整数外层幂作不安全的幂合并。
- 普通纯数字整数幂沿用单结果；非整数幂保留小数与精确式两项；输入含 φ 仍保留完整小数、展开 φ 后的精确式、保留 φ 的符号式三项。虚部继续使用 `(系数)i`，省略号位于系数内。`2^(1/2)` 化为 `√2`，`(-8)^(1/3)` 取主值 `1+(√3)i`，`e^(iπ)` 精确化为 `-1`，`i^i` 提供 `0.2079…` 与精确幂式。
- 最终 JVM 168 项通过（0 失败、0 跳过）：新增 `PowerCalculatorTest` 10 项，覆盖语法/优先级、函数参数、整数与分数幂、主值分支、φ 候选、幂式经过四则/开方后重新输入、未定义/超限回退；新增 `DecimalPowersTest` 3 项，用独立平台数学、固定 Python cmath 参考值与负实轴两侧输入检查高精度数值求值。首次专项发现 pow 逗号后的负号被误判为减号，已修复并保留用例。
- 49 项流程工具测试、46 个设备类的套件登记、93 项资源哈希及 E5 重组校验通过；debug 应用与 instrumentation APK 编译通过；lint 0 Error、277 Warning，`git diff --check` 通过。
- Android 15 / API 35 / ARM64 独立临时只读模拟器运行 `calculator` 专项：3 类、27 项全部通过（0 失败、0 跳过），含 `CalculatorImeTest` 8 项、`CompositionControllerTest` 13 项、`ImeChromeTest` 6 项。报告：`app/build/reports/regression/652b69d5-2475-4cf1-94ba-9dd3cb8770f0/`。先通过 APK/CE/DE 合成数据往返恢复；结束后原软件与私有数据恢复并校验，删除备份，待恢复列表为空，临时模拟器已关闭并清理。
- 数值辅助使用带保护位的 BigDecimal 对数、指数、幅角和三角级数，不引入 Double 求值或外部依赖；仅用于幂的内部计算，不开放 ln/sin/cos 等输入函数。沿用精确系数/根式/输入/输出容量限制，整数指数绝对值最多 10000（中间结果仍受系数容量约束）、保留幂式的运算树深度最多 16；数值部分限制结果量级、角度归约范围及级数迭代，超限保留原文与其他引擎候选。
- `0^0`、零底数非实指数视为未定义；零的正实数幂为零，负实数幂按除零回退。缺失指数不静默忽略幂符号，完整幂式末尾的普通运算符仍支持旧预览合同。未新增默认幂键，未运行完整设备套件、实体设备、其他 API/ABI 或签名 release 验证。

## 2026-10-24 百分号后缀运算

基准提交 `3c0794d`。`%` 将紧邻的数或已完成的括号表达式除以 100，不采用依赖左侧加减数的相对百分比规则。后缀优先于幂及未分组的前缀根号；分组根式或 pow 函数先完成调用，再应用百分号。

- JVM 共 172 项通过，0 失败、0 跳过；新增 `PercentCalculatorTest` 4 项，覆盖连续百分号、负数、四则与隐式乘法、幂/根式优先级、常数/复数及 φ 候选数量、无效输入与候选清理、计算模式关闭和除零回退。
- 首次测试发现 `sqrt(4)%` 错误地将百分号应用于被开方数；已修复，并保留该回归断言。
- `testDebugUnitTest assembleDebug lintDebug --offline` 全部通过；lint 0 错误、277 条既有警告。
- 本次变更集中在解析、求值与候选生成，未运行设备回归，未连接或修改测试机。

## 2026-10-24 排列、组合与阶乘

基准提交 `f8f3de8`。新增 `perm(n,r)`、`comb(n,r)` 与后缀阶乘 `!`，仅接受非负整数，排列/组合要求 `r≤n`；不将非整数近似值舍入为整数。二参数函数共用参数解析，保持 pow 的嵌套、逗号归属与负参数校验。阶乘和百分号采用后缀优先级，可与分组、幂、根式及常数组合。

- JVM 177 项通过，0 失败、0 跳过。新增 `CombinatoricsCalculatorTest` 5 项，覆盖零值/边界、嵌套函数、阶乘优先级及隐式乘法、精确大整数、符号参数与候选数量、非法输入与容量回退；用 0..12 的独立阶乘恒等式逐项核对排列和组合结果。
- `testDebugUnitTest assembleDebug lintDebug --offline` 通过；lint 0 错误、277 条既有警告。最终另调整错误提示及注释措辞，不改变行为。
- 本次仅修改主机可验证的计算逻辑与候选入口，未运行设备回归，未连接或修改测试机。

## 2026-10-24 双参数对数

基准提交 `9a3029e`。按用户确认仅提供 `log(x,b)`，不添加 ln 或单参数 log 对数语法。复数计算采用 `Log(x)/Log(b)`，与幂共用负实轴上侧主值约定，辐角范围 `(-π,π]`；定义参考 [NIST DLMF 4.2](https://dlmf.nist.gov/4.2)。真数为零、底数为零或一时回退为空候选。

- JVM 183 项通过，0 失败、0 跳过；新增 `LogarithmCalculatorTest` 6 项，覆盖必填底数、可证明的有理数化简、嵌套/混合运算、φ 三候选、虚部格式、精确候选重新输入、无效参数及旧候选清理。
- 数值层以平台 Math.log 比值检查 15 组正实数参数，以 Python cmath 固定参考值检查两个复数象限组合，并验证负实轴两侧的主值不连续；不根据近似相等来认定精确化简。
- 首轮新增用例中 `2*log(-1,e)` 的预期文本多写了乘号；实际结果遵循既有 `2π` 输出格式，已修正测试断言，未改变该格式。
- `testDebugUnitTest assembleDebug lintDebug --offline` 通过，lint 0 错误、277 条既有警告。`git diff --check` 通过。
- 本次修改解析/求值及候选生成，未运行设备回归，未连接或修改测试机。

## 2026-10-24 三角、反三角与角度候选

基准提交 `57cc9ea`。提供 `sin/cos/tan/asin/acos/atan`，普通三角参数默认弧度，`°` 后缀显式按角度解释数值。反三角结果携带角度单位；最终为一次角度时，依次显示角度、弧度、斜率各自的小数和精确式，共六项，相同文本保留，含 φ 也不再追加第七项。角度在 sin/cos 内或角度相除后消去，恢复普通数值候选；tan 产生斜率，仍须六项换算。单位不匹配的加减不计算。斜率为正切，正切极点显示两个不可替换预输入的 `Undefined` 占位项。

- 高精度三角计算复用已有正弦/余弦、反正切、指数及对数实现；复数反三角公式参考 [NIST DLMF 4.23](https://dlmf.nist.gov/4.23)，割线上采用实轴上侧/虚轴右侧连续极限。常见角度按代数相等化简，不以小数接近代替精确证明，不应用 `atan(tan(z))=z` 等越过主值范围的恒等式。
- JVM 194 项通过，0 失败、0 跳过；新增 `TrigonometryCalculatorTest` 6 项及 `AngleCalculatorTest` 5 项，覆盖精确角度、弧度默认值、角度消除/保留、函数参数数量、复数、极点、候选重复、φ、选中精确角度后继续运算、非法单位和容量回退。数值层与独立平台数学及 Python cmath 固定参考值比较，并检查反三角割线两侧。
- 补充回归时按最终六项合同更新早期双候选预期；`sqrt((30°)^2)` 沿用已有符号 π 幂的未化简根式，测试验证单位及数值，不承诺新增根式化简能力。
- 49 项 Python 工作流测试、46 个 instrumentation 类登记、93 项引擎资源哈希及 E5 重组校验通过。`testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --offline` 通过；lint 0 错误、277 条既有警告。`git diff --check` 通过。
- 独立临时 Android 15/API 35/arm64-v8a 模拟器通过保护工具执行 `calculator` 专项。首轮 `5d4e959a-f4e2-48f9-a7ff-5f5b3c752170`：IME 10 项中 9 项通过，Undefined 用例在 `awaitKeyboard` 等待窗口出现时超时，尚未执行功能断言；与既有等待问题症状相同，原因未确认，记录保留，未扩大等待时间。
- 最终报告 `605dd324-8c10-41c8-9a5f-5d7231065580`：三个类共 30 项通过，0 失败、0 跳过（`CalculatorImeTest` 10、`CompositionControllerTest` 14、`ImeChromeTest` 6）。新增真实 IME 用例覆盖六项显示、选中角度后继续运算、角度消去后的数值候选和 Undefined 保护；控制器新增占位点击保持原文/修订号不变的检查。
- 两轮原 APK、私有 CE/DE 数据均恢复并校验成功，备份已删除，`pending` 为空。首轮额外合成软件/私有数据往返校验通过；临时模拟器已关闭、AVD 已删除，未操作既有模拟器或实体手机。未运行完整设备套件，其他 API/ABI、签名 release 与实体设备未验证。

### tan 斜率结果换算修正

首版误将 tan 的输出当作普通标量，测试也错误地接受了两个数值候选；前述 194 项及设备通过记录不代表已覆盖此合同。按用户纠正，tan 的结果标记为斜率，最终输出同样为角度/弧度/斜率各两项。角度由主值 atan 换算，原始斜率的小数及精确式保留，例如 `tan(45°)` 与 `tan(225°)` 均输出 `45°、45°、0.7854…、π/4、1、1`。sin/cos 仍产生普通数值；斜率参与普通算术时保留其语义，由其他函数消费时按该函数的结果类型处理。若复数斜率为 ±i，反正切不存在有限值，角度/弧度四项显示 Undefined，保留原斜率两项。

- 最终 JVM 195 项通过，0 失败、0 跳过；新增专项覆盖 tan 六项顺序、主值周期、零/负斜率、算术传播、其他函数消费与复数未定义角度。编译、AndroidTest APK 与 lint 通过，lint 0 错误、277 条既有警告。
- 真实 IME 新增 `tangentSlopeRendersSixConvertedCandidatesAndSelectedDegreeRemainsEditable`，逐项检查六个候选卡片（含重复文本），选择换算后的角度继续计算；不再仅断言斜率数值。
- 独立 API 35/arm64-v8a 模拟器首轮报告 `26c21d2c-4c3c-48f8-9ddc-83e758a379a6`：31 项中 22 通过、9 项 IME 用例在 awaitKeyboard 阶段超时，均未执行功能断言。报告保留，未更改等待预算或测试断言。
- 复查报告 `ab59f444-3dd6-423f-8bb2-5603ddd2c9a3`：31 项中 30 通过、1 失败、0 跳过；新增 tan UI 用例通过，失败的既有 `nestedAndExactCandidatesRemainReusableAndInvalidInputKeepsLiteralText` 仍在 awaitKeyboard 阶段超时，原因未确认。不能将本次设备专项标为全通过；未继续重复整套测试。
- 两轮均已恢复并校验原 APK 和私有数据，备份删除，pending 为空；临时模拟器及 AVD 已清理，未操作既有模拟器或实体手机。其他 API/ABI、完整设备套件与签名 release 未验证。

## 2026-10-24 实数 rand 与稳定随机候选

基准提交 `ec20141`。`rand(a,b)` 接受顺序可变的两个可空实数参数：无参数或两项均空默认 `[0,1)`，只有一个非空参数时与零组成半开区间，相同端点直接返回该值。参数按无单位实数求值；复数参数或最终复数结果不显示计算候选。含 rand 的整个算式仅提供一个实数小数结果，不进行多形式候选的第二次求值或追加精确式。

- `CalculatorSession` 仅存当前预输入的随机样本，按调用位置独立缓存；编辑算式、关闭计算或结束输入会话时清空。不同编辑会话独立，无全局用户缓存、持久化或输入日志。默认按四位小数网格等概率采样，窄区间自动增加精度至多 128 位，避免显示舍入至区间外；抽样/拒绝循环与结果长度均有限制。
- JVM 201 项通过，0 失败、0 跳过。新增 `RandomCalculatorTest` 6 项，使用固定种子及可计数/固定随机源验证空参数、倒序/负数/相同端点、嵌套函数与逗号归属、窄区间、常数、实数限制、调用独立性、刷新不重抽、编辑/禁用/重置重抽、会话隔离、错误输入和旧候选清理；不依赖概率碰巧产生不同文本来判断重新抽取。
- `testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --offline` 通过；lint 0 错误、277 条既有警告。`git diff --check` 通过。
- 通过保护工具在独立临时 Android 15/API 35/arm64-v8a 模拟器执行 calculator 专项，报告 `5ab8456b-c4ab-4b3b-b345-939c6c46c5a4`：三个类共 32 项通过，0 失败、0 跳过（IME 12、控制器 14、界面组件 6）。新增真实 IME 用例通过全半角重绘触发同一原始预输入的再次查询，检查随机候选保持不变、选中后继续实数运算及复数参数按字面回退。
- 原 APK 与私有数据均已恢复并校验，备份删除，pending 为空；临时模拟器已关闭、AVD 已清理。未操作既有模拟器或实体手机，未执行完整设备套件、其他 API/ABI 或签名 release 验证。本轮未重复合成 CE/DE 往返自检。

## 2026-10-24 按页完整引擎状态绑定（#22）

验证对象为 #22 分支的未提交工作树，基准提交 `078d94f`。Page Settings 新增 Choose Engines，复用 Engine Management 的功能名称与独立开关粒度，Save 保存完整配置，Cancel 不保存；Clear Binding 返回未绑定状态，不更改当前引擎开关。可选绑定存于页面 JSON，旧页保持未绑定，显式空选择全部关闭；未知标识保留而不写入偏好，损坏的可选绑定不影响布局本身。

运行时在首次进入页面、页面切换或 Remote Keyboard 退出时应用；同页重绘和绑定编辑不反复执行，未绑定目标页不覆盖当前状态。Remote 期间暂停，不覆盖其恢复记录；退出先恢复原状态，再应用当前页绑定。完整开关通过一次 Preferences 提交传递给既有协调器，存储失败提示并尽力恢复之前的配置；同步 commit 的 lint 豁免仅限需要检查返回值的事务方法。

- JVM 204 项通过，0 失败、0 跳过：新增 `PageEngineEntryPolicyTest` 3 项覆盖进入/重绘、空组与 Remote 初始/退出状态。
- 49 项 Python 工作流测试通过；49 个 instrumentation 类登记校验、93 项引擎资源哈希及 E5 重组校验通过。`testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --offline` 通过；lint 0 错误、277 条既有警告。`git diff --check` 通过。
- 新设备合同用例 8 项验证完整配置可开启既有全局关闭项、未绑定和全关闭、同页手动状态、Remote 快照与未绑定退出、写入失败回滚、无效恢复记录、布局 JSON 与未知功能；界面 3 项验证名称/持久化/取消、空选择与清除、重命名/跨组/导入后独立编辑。
- 新真实 IME 用例 2 项验证实际绑定页/未绑定页/全关闭页转换、Shift/布局重绘保留手动引擎开关、Remote 中切页及当前绑定/未绑定页退出，并保持 Unicode 预输入与字面提交。既有 `RemoteKeyboardEnginePolicyTest` 增加 1 项离线 IPC 用例，证明页绑定关闭引擎后丢弃旧回复且保留原文。
- 独立临时 Android 15/API 35/arm64-v8a 模拟器首轮报告 `f800d801-17fa-487e-b966-8e256399af0a`：36 项中 35 通过、1 失败、0 跳过。界面用例在切换 Page Settings 后尝试滚动时目标尚不可见；测试改为无动画设置 ViewPager 目标页并等待主线程空闲，再执行原滚动/断言，未改产品行为或放宽等待时限。该失败记录保留。
- 最终报告 `482695cf-b763-4401-94a3-4b7592cc10fb`：七个类共 36/36 通过，0 失败、0 跳过，`success=true`、`restored=true`。包括绑定合同 8、管理界面 3、Remote 模式 12、IPC 策略 3、页组合同 7、页组界面 1、真实 IME 2。
- 两轮均恢复并校验原 APK 与私有 CE/DE 数据，备份删除，pending 为空；首轮额外的合成软件/私有数据往返校验通过。临时模拟器已关闭、AVD 已清理，未操作既有模拟器或实体手机。未执行本次 full 套件、其他 API/ABI、签名 release 或实体设备验证。

## 2026-10-25 0.0.3 发布准备

验证对象为基于 `15fdea7` 的发布准备工作树：`versionName` 从 `0.0.3-dev` 改为 `0.0.3`，`versionCode` 保持 3；安装声明为 `minSdk=26`、`targetSdk=36`，最低适配 API 仍为 35。文档更新不表示已发布或创建标签。

- `testDebugUnitTest assembleDebug assembleRelease --offline` 成功，包含 release 的 `lintVitalRelease`。JVM XML 记录 204 项、0 失败、0 跳过；本轮 Gradle 判定 JVM 测试任务为 `UP-TO-DATE`，复用了有效结果，未重新执行全部 204 项。
- 实际核对 debug 与 `app-release-unsigned.apk` 的 manifest：版本名均为 `0.0.3`、版本码 3、最低 API 26、目标 API 36。release 产物未签名，编译成功不代表签名安装包验收。
- 49 项 Python 工作流工具测试通过，49 个 instrumentation 类登记与初始化 JSON 解析通过；93 项引擎资源哈希及 E5 重组校验通过。文档相对链接与 `git diff --check` 通过。
- 完整 `lintRelease --offline` **未通过**：137 项错误均为 `NewApi`，另有 277 条警告。降低安装声明后，现有 API 27–33 的主题、窗口 Insets、无障碍、混合绘制、返回回调与 Java 数学接口被识别为低版本不兼容；未添加抑制或修改运行逻辑。原始报告位于 `app/build/reports/lint-results-release.xml` 与同目录 HTML；`lintVitalRelease` 成功不代表完整 lint 通过。
- 本轮仅执行主机检查，未连接或修改设备，未执行完整设备回归、API 26/鸿蒙实机测试或最终签名 release 的安装、运行和升级验证。开发期间的设备结果仍按各自源码、API/ABI 与失败记录解释。

### 签名候选包最终确认

2026-10-25，维护者确认其手动构建的签名候选发布包已验证通过。本条记录维护者的验收确认，不将其改写为自动化设备套件结果。

- 最终只读核对 `app/release/IPA_Board_v0.0.3.apk` 与 `app/build/outputs/apk/release/app-release.apk`：包名均为 `com.example.ipa_board`、版本名 `0.0.3`、版本码 3、最低 API 26、目标 API 36，签名校验通过。
- 两份 APK 的 SHA-256 均为 `ba5e57fae3488a205bc8407b734ce9683681dcbd68adbce44e0e6cf23093a2d6`。此前未签名的 release APK 已不存在。
- 本次最终确认未重新构建 APK、连接设备或执行安装、instrumentation；API 26 与鸿蒙兼容限制保持前述范围。

## 2026-10-25 连续光标控制（#10）

验证对象为基于 `44ec245` 的未提交工作树，`0.0.4-dev`。四方向持续操作将每次调用交给已有方向键逻辑，Classic/Popup 与多功能栏使用各自现有 Continuous Delete 计时及取消机制；未修改默认布局或预输入退格实现。

- JVM 共 206 项通过，0 失败、0 跳过；新增主功能长按推导、显式长按优先及编辑后短按/滑动保留合同。49 项工作流工具测试、49 个设备类登记、93 项引擎资源哈希与 E5 重组校验通过。
- debug 与 AndroidTest APK 编译通过。`lintDebug` 因最低安装声明 26 下的 137 项既有 `NewApi` 错误失败，另有 279 条警告；未屏蔽或扩大低版本适配承诺。本轮没有构建 release。
- 独立 Android 15/API 35/ARM64 临时模拟器，经保护入口运行 `continuous-cursor`。首轮报告 `65572060-d503-4a02-b189-d266c0f2b1a6`：8 类共 67 项，66 通过、1 失败、0 跳过；首次安装 APK/CE/DE 合成数据恢复往返通过，结束时 `restored=true`、备份删除。
- 新增真实 IME 验证在 Classic、Popup 与多功能栏重复移动四方向、松手停止、文本边界、单步与长按分别生效、完整 Unicode 预输入仅提交一次。补充事件层修饰键与失败返回，配置保存重开、全部五种持续功能的 Popup/Classic 等价，以及多功能栏松手/取消/移出/重绑/移除停止；相关测试均通过。
- 首轮唯一失败为 `KeyboardConfigurationTest` 中禁止所有预置包含 Dashboard 的旧断言；维护者在 0.0.3 更新的 QWERTY JSON 已包含该长按绑定。按维护者确认，改为验证所有预置往返保留，继续保护程序回退模板的默认范围，并同步当前功能说明；未改动初始化资源或删除配置测试。
- 更新测试后仅重编译测试 APK，并通过保护入口补跑 `keyboard-configuration`：报告 `ae65b86d-3e65-45ad-8cee-cf210d660654`，11/11 通过，0 失败、0 跳过，`success=true`、`restored=true`；未重复已通过的其他七类，不将首轮失败报告改写为通过。
- 两轮均恢复并校验原软件与私有数据，删除备份，最终待恢复列表为空；临时模拟器关闭并清理，未操作既有设备。未执行完整设备套件、其他 API/ABI、实体编辑器兼容或签名 release 验证。


## 2026-10-27 Classic 长按混合队列与共享预览

验证对象为基于 `83f4b8f` 的未提交工作树，版本 `0.0.4-dev`。新增混合队列、默认项和显式空队列配置；普通预览及 Classic 长按均由 Popup 几何/绘制生成，横向选取在两端截断，只保留相对长按激活触点的下滑取消。持续功能执行和原位屏幕裁剪保持既有合同。

- JVM 212 项、流程工具 49 项全部通过；49 个设备类登记、93 项引擎资源哈希和 E5 重组校验通过。debug 与 AndroidTest APK 编译通过，没有构建 release。
- `lintDebug` 仍因安装最低版本 26 下的 136 项 `NewApi` 错误失败，另有 282 条警告；未屏蔽 API 兼容错误或改变最低适配 API 35 的声明。警告包含新队列文案的三项 `PluralsCandidate` 提示，不将 lint 标为通过。
- 独立 Android 15 / API 35 / ARM64 临时模拟器经保护入口运行 `classic-queue`。首轮报告 `ae4ae775-e40e-46e8-b0a7-aa852686ef2e`：首次 APK 与合成 CE/DE 数据往返恢复通过；蓝牙系统错误弹窗抢占焦点造成四项编辑测试失败，另发现复用已测量但未附着的 TextView 在多标签测量时崩溃。关闭临时环境弹窗并改为逐标签独立测量；保留首轮失败记录。
- 第二轮报告 `d5d163ea-61c6-4558-a2ea-e82a33b079cf`：8 类共 54 项，52 通过、2 失败、0 跳过。混合队列编辑、内外层保存/取消、默认项删除回退、Classic/Popup 草稿保留、旧格式/JSON、有限横向选取、Popup 图形编辑、共用八种手势、持续动作、Pointer Location、裁剪和真实 IME 文本/功能对照均通过。
- 第二轮两项失败来自新增测试将按键置于屏幕顶部，生成浮窗被按产品规则完全裁剪。只将测试自有按键移至屏幕下方，不修改产品裁剪、不扩大等待；使用最终 debug/AndroidTest 包，经保护入口补跑 `classic-preview`。报告 `6a15398f-d3a7-4678-be2d-7dad1ec5a1df`：11/11 通过，`success=true`、`restored=true`，包括仅相对触点取消、超过旧按键底部边界仍保持、取消后返回不重启及初始持续动作生命周期保持。按类汇总，本次 54 项均已验证通过；不将第二轮整套报告改写为成功，也未重复已通过的其余七类。
- 三轮均恢复并校验原 APK 与私有数据，删除备份；待恢复列表为空。关闭并清理本次临时模拟器，未操作既有设备。未运行完整设备套件、其他 API/ABI、实体设备或签名 release 验证。


## 2026-10-27 剪贴板启动同步开关（#15 调查路径）

验证对象为基于 `ca0953d` 的未提交工作树，版本 `0.0.4-dev`。启动定义为每次键盘视图显示，即 `onStartInputView()`；开关默认开启并随 Clipboard Management 的 Save Settings 保存，独立于 Quick Paste。开启时初始化输入状态后立即调用已有剪贴板同步逻辑，关闭时跳过该启动入口，复制监听和面板补读保持原有行为。

- JVM 214 项、流程工具 49 项全部通过；50 个设备类登记、93 项引擎文件哈希与 E5 模型重组校验通过。debug / AndroidTest APK 编译通过，未构建 release。
- `lintDebug` 仍被最低安装声明 26 下的 136 项 `NewApi` 错误阻断，另有 284 条警告；未屏蔽兼容错误，最低适配 API 35 的声明不变。
- 独立 Android 15 / API 35 / ARM64 临时模拟器通过保护入口运行 `clipboard-startup`：报告 `96c019f5-6d72-4e99-a0f9-064cf5ca6504`，4 类共 20 项全部通过，0 失败、0 跳过，`success=true`、`restored=true`。包括四项新增合同、已有快捷粘贴三项、面板两项和诊断十一项；首次合成 APK / CE / DE 数据恢复往返亦通过。
- 新增合同使用合成 ClipData 调用服务生产启动同步入口，验证默认/关闭/重新开启、旧标记去重与已删条目保护、界面保存/重开/放弃、Quick Paste 独立、空值/访问拒绝回退，以及逐次耗时和日志隐私。日志关闭后仍能新增历史，关闭启动同步时不读取也不产生计时日志。JVM 另用可控单调时钟验证耗时数值、原异常及失败 sink 不改变业务结果。
- 原 APK 与私有数据已恢复并校验，备份已删除，待恢复列表为空；临时模拟器关闭并清理。未操作既有设备或真实系统剪贴板，未执行完整设备套件、其他 API/ABI、实体 One UI 或签名 release 验证。合同测试不等于复现完整输入法生命周期与系统剪贴板端到端故障；#15 的真实根因和该补读对实机故障的效果仍待维护者观察。


## 2026-10-27 Clipboard Management 卡片、编辑与多选导出

验证对象为基于 `3590d35` 的未提交工作树，版本 `0.0.4-dev`。管理页底部复用输入法 `ClipboardPanelView`，包括两列、卡片尺寸、预览和钉选显示；共用浮动菜单控制器接入颜文字与剪贴板管理页。编辑立即保存本地历史文本，保留元数据；导出为内部存储相同的 JSON 数组，仅含所选项。仓库读取共享 Preferences 的最新历史，管理页及输入法打开的面板随存储更新刷新。

- JVM 217 项、工具流程 49 项全部通过；51 个设备类登记、93 项引擎资源哈希和 E5 重组校验通过。debug / AndroidTest 编译通过，未构建 release。lint 仍有 136 项 `NewApi` 错误及 289 条警告，未修改 Lint 的 API 基准或屏蔽错误。
- 独立 Android 15 / API 35 / ARM64 临时模拟器，经保护入口运行 `clipboard-management`。首轮报告 `67525de4-9572-479b-8ab3-0d1f275a69ce`：4 类 12/12 通过，首次 APK 与合成 CE/DE 数据恢复往返通过。
- 增加包含 36 条钉选记录的嵌套滚动检查后，第二轮报告 `4d597de2-66e9-4a7b-96dc-910109d6a50d`：13 项中 12 通过、1 失败。网格已滚到最后条目，但测试未等待惯性滚动结束，编辑点击未打开弹窗。增加有界的网格空闲状态同步，保留原手势、断言和产品代码；未用重复点击或移除断言掩盖结果。
- 最终报告 `c13a0367-78c1-4d32-9f45-2efc2b48c225`：4 类 13/13 通过，0 失败、0 跳过，`success=true`、`restored=true`。覆盖完整 Unicode/空白/引号与换行编辑、取消与重开、元数据保留、旧仓库读写保留新编辑、多选与 Activity 重建、所选 JSON 回读、输出流失败无数据变更、空选择禁用、网格独立滚动及最后条目编辑、共用颜文字菜单返回，并复用启动同步、快捷粘贴及原剪贴板面板合同。
- 测试只使用应用私有合成历史和内存输出流；没有读写系统剪贴板、写外部导出文件或操作系统文件选择器。实际文档选择器的创建/取消/权限失败和实机保存仍留待人工确认。未运行完整设备套件、其他 API/ABI、实体 One UI 或签名 release 验证，也不将此变更视为 #15 间歇性读取故障已解决。
- 各轮恢复并校验原软件与私有数据，删除备份，待恢复列表为空；临时模拟器关闭并清理，未操作既有设备。失败报告保留，未改写为通过。


## 2026-10-27 候选流水线计时（#16 调查）

验证对象为基于 `39496ff` 的未提交工作树，版本 `0.0.4-dev`。新增显式开启的计时探针和 `candidate-timing` 流程，记录真实引擎 IPC/查询、混排与测试自有候选视图的耗时；候选发布与查询算法不变。普通查询不输出时间戳，release worker 拒绝计时请求。E5 和真实屏幕显示时延不在本次范围。

- JVM 217 项、工具流程 57 项全部通过；52 个设备类登记、93 项引擎资源哈希和 E5 重组校验通过；debug / AndroidTest APK 编译通过。没有构建 release。lint 仍为既有 136 项 `NewApi` 错误及 289 条警告，未屏蔽错误或修改最低适配声明。
- 独立 API 35 / Android 15 / ARM64 临时模拟器，通过保护入口首跑 `candidate-timing`，报告 `9ed33687-70c7-42af-b305-6ae60eb228dd`：3/3 通过，APK/合成 CE+DE 数据恢复往返通过，`success=true`、`restored=true`。首次观察到的 Rime 初始化约 4735ms，不能据此承诺每次冷启动耗时。
- 补充零间隔突发查询后，以最终 APK 运行 `engines`，报告 `d89c2152-f45f-4b9c-a6aa-b5110224ce85`：4 类共 25/25 通过，0 失败、0 跳过，`success=true`、`restored=true`。覆盖原有多语言、注音、IPA 合同及三项计时合同。突发输入保留了 6 条迟到回复的原请求归属，被合并/迟到的中间请求均未虚报完整结束，最终查询正常完成。
- 最终热查询各 15 次：Rime 查询中位数 8.9769ms，Mozc 1.1649ms，LatinIME 1.1591ms；三引擎回复到达差中位数 7.4813ms。这里测量包含各引擎接入层，并非只测原生算法。该结果支持优先调查中文查询路径，不等同于复现 One UI 实机视觉故障或证明具体哪段 Rime 操作占据差距。
- 两轮恢复并校验原软件与私有数据，删除备份，待恢复列表为空。临时模拟器已关闭并清理，未操作既有设备。未执行完整回归、其他 API/ABI、实体 One UI、真实编辑器或签名 release 验证。


## 2026-10-27 NewApi 开发基线

按维护者要求，`app/lint-baseline.xml` 仅纳入现有 136 项 `NewApi` 错误，已与生成前的 debug 报告按消息、文件及位置逐项比对。其他 289 条警告继续报告；未修改 minSdk、最低适配 API 35 的声明或运行逻辑。

- `lintDebug --offline` 通过：136 项既有错误被基线过滤，289 条警告保留。
- 在新的临时源码文件中加入一条 API 29 调用，Lint 如期报告新的 `NewApi` 错误并以失败退出，证明没有全局禁用检查。删除临时文件后再次运行 `lintDebug` 通过，基线仍只有原有 136 项。
- 本次只执行主机 Lint 验证，未操作测试设备、构建 release 或改写此前历史回归结果。


## 2026-10-27 Rime 原生批量候选与配对测速（#16）

验证对象为基于 `87024ed` 的未提交工作树，版本 `0.0.4-dev`。新增小型 C++ 桥接，复用已打包的 Rime 运行时，读取候选原生输入起止位置、已有分段及实际已产生的前缀输出。适配器每次查询仅输入一次，不再逐候选重放；不引入高亮或提交预览。保留原有 40 项扫描范围、来源顺序、简繁转换、注音声调与错误回退。原始 Rime 二进制哈希不变；NDK/CMake、上游 Rime/Boost 头文件及原库哈希独立锁定。

- JVM 222 项、工具流程 61 项通过，53 个设备类登记；引擎资源和原生桥接头文件/库哈希验证通过。两个 ABI 的 debug 桥接和 AndroidTest APK 编译通过；新增 arm64/x86_64 桥接库分别约 71KB/67KB，ELF load alignment 均为 16KB。Lint 通过：289 条警告，136 项既有错误由已批准基线过滤。没有构建 release。
- 独立 API 35 / Android 15 / ARM64 临时模拟器经保护入口首跑 `rime-batch`，报告 `82aebffa-f06c-4ceb-8409-31339841f0bb`：3 项中 2 通过、1 失败，APK/合成 CE+DE 数据恢复往返通过。失败发现前置拼音引号的已有输出未保留，故其他类未执行；备份已恢复校验并删除。
- 补齐组合分段读取后的第二轮报告 `2e1880b8-1a8e-42e1-9dcc-f7a10c0f1008`：26 项中 25 通过、1 失败，`--keep-going` 保留普通失败并完成其他类。仅 `'nihao` 与旧路径不一致：原路径逐候选重放反复改变引号方向。维护者确认改为单次真实输入生成的方向；随后补齐只读取得的实际已提交前缀输出，不消耗它，也不以预览代替覆盖判断。该轮恢复校验通过，备份已删除。
- 最终报告 `c157d584-4392-4329-874a-dfed1bf8910a`：4 类共 26/26 通过，0 失败、0 跳过，`success=true`、`restored=true`。包含 29 种拼音/注音/边界输入在两种简繁配置下的结果对照、原生读取前后输入/光标/高亮状态保持、真实部分候选过滤、非法 session 与编码不一致回退；引号按上述已确认合同单独验证。复用多语言、注音和候选流水线合同。
- 同一运行时、两路径预热并交替顺序，每个输入 20 对完整适配器查询：`yes` 中位数 4.5713→0.6521ms（7.01 倍），`shide` 6.9768→0.4908ms（14.22 倍），`soudesu` 9.5147→0.3396ms（28.02 倍）。每对样本均验证候选一致，不是仅减少候选数量后的测速。JSONL/CSV/汇总保留在同一报告目录。
- 最终流水线热查询中位数：Rime 1.2105ms、LatinIME 1.2035ms、Mozc 1.1865ms；回复到达差中位数 1.9533ms。它包含服务/混合输入接入开销，与直接 A/B 适配器计时不是同一指标。结果不能代表 One UI 实机、冷启动或屏幕实际显示时延，分批发布策略保持原状，未据此宣称 #16 已彻底解决。
- 各轮均恢复并校验原软件与私有数据，删除备份；保留失败报告。待恢复列表为空。未操作既有设备，未运行完整回归、x86_64 设备或其他 API、实体 One UI 和签名 release 验证。


### 2026-10-27 Sync clipboard 隐藏期间监听（#15，继续调查）

- Sync clipboard 沿用原设置键与默认开启状态：服务创建后监听，隐藏键盘不再注销；保存关闭后仅在键盘可见期间监听，保存开启立即恢复隐藏期间监听。销毁服务时停止监听并忽略已排队回调；打开键盘仍补读当前内容并保留可选耗时日志、去重与已删除条目不复活合同。
- 主机 226 项 JVM（新增 4 项生命周期合同）、61 项流程工具测试、debug / androidTest 编译、测试登记及 93 项引擎资源散列校验通过；Lint 0 新增 Error、289 Warning，136 项既有 NewApi 仍由基线过滤。
- 独立 Android 15 / API 35 / ARM64 临时模拟器通过保护入口运行 `clipboard-startup --verify-roundtrip`。报告 `2f949e82-5523-4046-b7eb-eb2ba9d5a3ac`，4 类 22/22 通过，0 失败、0 跳过，`success=true`、`restored=true`、`roundtrip_verified=true`。软件及私有 CE/DE 数据恢复往返与最终恢复校验成功，备份已删除。
- 新增设备用例通过生产剪贴板回调入口注入合成 ClipData，验证隐藏期间连续两条均保留、打开时不重复、关闭停止隐藏读取、重新开启立即记录、权限拒绝/空值回退与销毁后不读取；未读取或修改系统剪贴板。
- 本次不宣称恢复系统全部历史：标准接口只提供当前 clip。监听依赖服务存活及 Android 实际投递/读取权限，无法追回服务未运行期间被覆盖的内容，也不保证极短间隔复制零遗漏。未测试 One UI 实机后台投递、原始偶发故障、完整设备套件、其他 API/ABI 或签名 release；#15 保持开放。


## 2026-10-29 分段选词（#38）

验证对象为 #38 开发分支的未提交工作树，版本 `0.0.4-dev`。候选从剩余编码开头转换，同时保留整段与首段选项；光标只控制编辑位置，不提供手动分段调整。拒绝接口时按维护者确认不提示、不因方向键主动上屏。

- 主机 229 项 JVM（新增 3 项范围／去重／混输合同）、61 项 Python 工具测试通过；54 个设备类登记、93 项引擎资源哈希及模型重组检查通过。debug、AndroidTest 编译与 Lint 通过，289 条警告保留，原有 136 项 NewApi 仍由既有基线过滤。未构建 release。
- 独立 API 35 / ARM64 临时模拟器经保护入口运行 `segmented-composition`。首轮 `ef57287e-5d63-47ba-8d1d-46d8808be2f2` 完成 APK／合成 CE+DE 数据恢复往返；首两轮（另含 `20bd3c83-d7eb-489d-a94e-368dc95c7b9b`）的日文部分候选失败揭示尾部未完成的 `n` 在原生转换后读音变化。核对原生分段后，改为只用原生首段读音精确匹配已记录的原始输入前缀，不要求未选择尾段的读音显示不变。
- 第三轮 `3c3cba0b-77a0-448c-91dd-ca8f815c1e83` 的原生及控制器合同均通过，新增真实 IME 用例被旧驱动的“所有候选均结束预输入”断言阻断。驱动新增明确的剩余预输入起点参数；未放宽整段候选原有断言或等待时限。
- 最终报告 `9a960fd4-0656-41a2-a6d8-a9ad00e990cc`：6 类 49/49 通过、0 失败、0 跳过，`success=true`、`restored=true`。覆盖拼音／注音部分覆盖、日文原生分段及提交后保留原罗马字后缀、完整候选、范围身份去重、过期／非法范围拒绝、内部光标输入退格、删除已上屏前缀的范围重映射、编辑器拒绝接口时保留原始编码，以及真实 IME 的 `nihaoshijie` → `你好[shijie]` → 删除 `好` → `你[shijie]` → `你世界`。同时复用多语言、注音、Rime 批量及既有端到端合同。
- 最终 Rime 配对完整候选查询中位数：`yes` 4.628→0.7412ms、`shide` 6.8842→0.7541ms、`soudesu` 9.2149→0.8449ms；原生批量路径保持，数据只说明该模拟器的热查询，不代表实机或屏幕显示时延。
- 各轮均恢复并校验原软件与私有数据后删除备份；最终待恢复列表为空，临时模拟器关闭并清理。保留早期失败报告。未执行完整设备套件、其他 API／ABI、第三方宿主实机或签名发布包验证；拒绝接口的回退使用合成包装连接测试，不能当作任意宿主兼容保证。


## 2026-10-29 应用内词汇反查 IPA（#41）

验证对象为 #41 开发分支的未提交工作树，版本 `0.0.4-dev`。入口位于 IPA Engine 资源页底部，用户输入完整词条后主动 Lookup，按地区显示多条 IPA 与 Derived 标记；与 IPA 转换开关独立。查询与结果整理在后台，不建立磁盘索引或缓存。

- 234 项 JVM（新增 5 项格式／范围合同）、61 项 Python 工具测试通过；55 个设备类登记、93 项引擎资源哈希及 E5 重组检查通过。debug 与 AndroidTest 编译、Lint 通过：289 条既有警告及原有 136 项 NewApi 基线保留，未构建 release。
- API 35／ARM64 独立临时模拟器通过保护入口首跑 `ipa-reverse --verify-roundtrip --keep-going`，报告 `c9d896c1-c5cc-45eb-8830-37aebfc0f441`。软件／合成 CE+DE 数据恢复往返通过；UI 与资源更新合同通过，但真实词典断言错误地要求 `学校` 含台湾地区记录而失败。使用上游只读工具核对后，确认 `学校` 含大陆和日文记录，`學校` 才含台湾和日文记录；修正测试并增加精确繁体、派生标志及实际 IPA 集合验证，没有新增繁简自动转换或删减词典功能。
- 最终报告 `522378c1-fa52-47ed-b185-e9ae5997e0a3`：3 类 12/12 通过、0 失败／跳过，`success=true`、`restored=true`。真实内置词典返回 `hello` 8 条、`学校` 4 条、`學校` 2 条，未截断，读取耗时分别为 244、215、215ms。这些是该模拟器的单次读取测量，不代表冷启动基准、实机或界面端到端时延。
- UI 验证灰色入口、地区与 Derived 显示、IPA 转换关闭时仍可反查且不更改开关、不请求仓库、无词条与不支持格式的区别、编辑输入后拒绝忽略取消的旧任务，以及扫描期间 generation 改变后不展示旧结果、再次查询使用新资源。既有资源测试继续覆盖成功／失败更新及原资源保护。
- 两轮均恢复原 APK 与私有数据并校验通过，删除备份；最终待恢复列表为空。临时模拟器关闭并清理，保留首轮失败记录。未运行完整回归、其他 API／ABI、真实远程词典发布下载、实体设备或签名 release 验证；未把读取器的 v3 合成样本测试当作当前引擎支持安装 v3 词典的证据。


### 2026-10-29 查询页键盘遮挡修复

原反查功能先提交为 `22bef0c`；本条对应其后的未提交修复。IPA Engine 页明确使用 `adjustResize`，API 30+ 统一处理 edge-to-edge 系统栏、屏幕缺口与 IME Insets，底部使用系统占用和键盘占用的较大值，使原有 ScrollView 获得键盘上方的可用高度。

- 主机 234 项 JVM、61 项工具测试、debug／AndroidTest 编译、资源与套件校验通过。Lint 通过，289 条警告；基线文件未改动，实际过滤 129 项，另有 7 项既有记录因新增 API 版本保护已不再命中。未构建 release。
- 独立 API 35／ARM64 临时模拟器通过保护入口运行 `ipa-reverse --verify-roundtrip --keep-going`，报告 `63fd1375-e256-4ac9-9111-65c91532ad85`，3 类 14/14 通过、0 失败／跳过，`success=true`、`restored=true`、`roundtrip_verified=true`。
- 新增用例分别验证合成 IME 与系统栏边距取最大值、滚动视口收缩和隐藏时恢复，以及真实系统键盘显示期间搜索框与多行结果可经滚动到达；复用真实词典、异步结果隔离、IPA 开关独立和资源更新合同。没有通过延长等待时间或隐藏键盘来绕过遮挡断言。没有执行屏幕截图、其他应用文本输入或系统剪贴板操作。
- 原 APK 与私有数据恢复校验通过并删除备份，待恢复列表为空；本轮临时模拟器关闭、AVD 清理。未验证 One UI 实机、其他 API／ABI 或签名 release，仍需维护者确认原设备使用体验。


## 2026-10-29 Shortcut 替代文字（#39）

验证对象为 #39 开发分支的未提交工作树，版本 `0.0.4-dev`。按维护者确认，同文字多范围候选优先完整输入，无完整输入时取首个匹配项；计算器替代项仍写回预输入以继续运算。

- 主机 238 项 JVM（新增 4 项追加合同）、61 项工具测试、56 个设备类登记、93 项引擎资源哈希与模型重组校验通过；debug／AndroidTest 编译与 Lint 通过，保留 289 条警告及原有基线（实际过滤 129 项，7 项历史记录不再命中）。未构建 release。
- 独立 API 35／ARM64 临时模拟器经保护入口首跑 `replacement-text --verify-roundtrip --keep-going`，报告 `107a16bd-9f0c-4b52-b8e8-776eefc06d36`：4 类 31/31 通过，软件／合成 CE+DE 数据备份恢复往返通过。随后补充计算器继承及真实 IME 输入期间修改规则的断言，最终报告 `52757abf-c06d-4cde-8c85-e351e0233c86` 再次 31/31 通过、0 失败／跳过，`success=true`、`restored=true`。
- 覆盖规则添加、编辑、取消、删除、重排和 Activity 重建后保存；Unicode／换行／重复条目及类别版本往返；同文字重复项目独立点击、旧修订选择拒绝、部分选择后保留后缀、联想与计算器行为。真实 IME 使用测试键盘输入 `ㄥ`，由原生 `鞥` 触发唯一测试替代文字，输入中更新目标后旧项目消失，并在展开候选页选择新项目上屏；不用实际私人快捷词作为样本。
- JVM 另覆盖用户示例 `鞥 → 嗯`、完整匹配、非递归、一源多目标、保留原／新增重复项、重复刷新不累积、原候选消失和清空规则时移除追加项、原候选重排，以及完整输入优先的范围继承。没有要求引擎学习或修改其词典。
- 两轮均恢复并校验原软件与私有数据后删除备份；最终待恢复列表为空，临时模拟器关闭并清理。未运行全套设备回归、真实 E5 模型推理专项、其他 API／ABI、第三方宿主实机或签名 release；未实现或验证 #33 的用户导出操作。


## 光标完全离开预输入时原位上屏（0.0.4-dev）

基于 `f3fe3f2` 的未提交行为修订，直接在 `0.0.4-dev` 开发。光标保留预输入的范围改为显示文本起点至终点的闭区间：`[wenben*]`、`[we*nben]`、`[*wenben]` 均保持待输入；越过端点成为 `待输*入wenben` 时，调用 `finishComposingText()` 原位结束预输入，不重新插入文本、不二次全半角转换，也不把光标拉回句尾。普通方向键与已确认的外部光标位置采用同一判断，旧位置回调继续被忽略。

- 主机 238 项 JVM、61 项工具测试、资源及套件校验、debug／AndroidTest 编译、Lint 通过；289 条警告和原有基线保持，未构建 release。
- API 35／ARM64 独立临时模拟器通过保护入口运行 `replacement-text --verify-roundtrip --keep-going`，报告 `a7f9a55b-28b0-4a17-bd67-14f4c4fae971`：4 类 36/36 通过，0 失败／跳过，`success=true`、`restored=true`、`roundtrip_verified=true`。
- 新增 4 项控制器用例覆盖左右端点保留／越界结束、光标位置和文本不变、旧候选失效、外部光标与过期回调，以及半角假名转全角后按显示长度判断、不重复转换。新增真实 IME 用例验证 `待输入[wenben*]` 左移至起点仍待输入，再左移得到 `待输*入wenben` 并结束预输入，后续普通退格得到 `待*入wenben`。已有边界退格 `你好*[shijie]` → `你*[shijie]`、分段候选与替代文字合同同时通过。
- 原 APK 与私有数据恢复往返及最终恢复校验通过，备份已删除，最终待恢复列表为空；临时模拟器关闭并清理。未执行完整设备回归、其他 API／ABI、第三方宿主实机或签名 release 验证。宿主拒绝必要接口的既有回退仍保留，不承诺强制改变宿主自身的 composing 行为。


## IPA Engine Release 资源更新与预发布开关（0.0.4-dev）

基于 `f749c18` 的未提交变更，直接在 `0.0.4-dev` 开发。远程发现改用 GitHub Releases 与顶层 `client.json`，独立下载 DEX／SO 或词典；不依赖 AAR、旧分支 `board-update.json`。管理页新增默认关闭的 Allow Pre-release updates，关闭排除预发布，开启时两类版本共同参与 SemVer 比较；关闭及后续更新都不自动降级已安装组件。

- 主机 239 项 JVM（新增 SemVer 数字预发布排序、正式版优先与不降级合同）、61 项工具测试、57 个设备类登记、93 项生产引擎资源及模型校验通过。debug／AndroidTest 编译、Lint 通过，保留 289 条警告与原有基线；未构建 release。
- 独立 API 35／ARM64 临时模拟器经保护入口运行 `ipa-release-update --verify-roundtrip --keep-going`，报告 `73599af8-9c0c-4670-9b82-47b7f4d12927`：5 类 20/20 通过，0 失败／跳过，`success=true`、`restored=true`、`roundtrip_verified=true`。
- 离线更新事务覆盖默认屏蔽、主动允许预发布、空渠道、安装较新预发布后关闭不回退、旧正式版不下载覆盖、跨 100 项分页找到正式版、非列表首项的最新版本、非法路径／外部 URL／超大资源拒绝、网络／哈希／运行验证失败保留原资源，以及独立更新、DEX 只读和词典旧文件处理。UI 覆盖开关默认值、重建后保存、切换不触发安装或回退，继续复用反查与键盘遮挡合同。
- 使用公开正式版 `v0.0.4` 的真实 DEX／SO，经资源管理器升级内置引擎后通过隔离进程验证；实际 `həˈloʊ` 查询包含 `hello`，活动版本为 `v0.0.4`，旧词典路径保持，未请求 AAR、词典下载或旧清单。该用例使用离线附件传输，不依赖公网。测试夹具限 AndroidTest，生产内置包及资源锁不变。
- 原 APK／私有数据恢复往返和最终恢复校验均成功，备份删除，最终待恢复列表为空；临时模拟器关闭并清理。正式发布的清单和小型资源已从 GitHub 实际下载用于核对；未执行 Android 公网下载链路、完整设备回归、其他 API／ABI、实体设备或签名 release 验证。GitHub HTTPS 附件重定向的主机白名单及次数限制已实现，公网连接／限流失败仍保留原资源。


## 2026-11-10 当前分支基线与状态菜单开关（#46）

### 修复前基线

`misc/0.0.4-improvements` 基于 `0.0.4-dev` 的 `ca4f861f1326bb9acfedcc888fbeb1d02d99a713`。使用未修改源码的独立 Linux 副本建立基线，不沿用此前旧 main 的数量或通过结论。

- 239 项 JVM、61 项工具测试、57 个设备类登记、93 项资源哈希及 E5 模型重组校验通过。Linux debug／AndroidTest 构建成功，Lint 通过（295 条警告，既有基线过滤 129 项，另有 7 项旧条目不再匹配）。
- Windows 的 JVM 与 Lint 任务完成，但两个 ABI 的原生打包均遇到 `CXX1408`：AGP 将 `-l:librime_jni.so` 当作 Windows 路径处理。Linux 构建成功不代表此问题已修复；本次未更改原生构建配置。
- 专用 Android 15／API 35／x86_64 模拟器运行一次 `full --no-build --verify-roundtrip --keep-going`，报告 `8b4350f2-fb49-4184-9c44-f4f2a2d097e9`：57/57 类、329 项全部执行，316 通过、13 失败、0 跳过。没有因崩溃或类级超时提前停止，不能标为全量通过。

| 失败类 | 数量 | 实际观测及后续边界 |
| --- | --- | --- |
| `KeyPressPreviewTest` | 1 | `updatedTimeoutAppliesToTheNextTouchWithoutRecreatingTheKey` 的计时前置条件失败，实测 431ms；尚未执行后续长按行为断言，旧 main 同类失败重现。 |
| `ImeEndToEndTest` | 1 | CapsLock 用例等待键盘窗口超时，未进入功能断言。 |
| `MultifunctionBarImeTest` | 2 | 动态绑定与四向长按用例等待键盘窗口超时，未进入功能断言。 |
| `CalculatorImeTest` | 3 | 双候选、黄金比例、Undefined 斜率用例等待键盘窗口超时，未进入计算行为断言。 |
| `SemanticContextIntegrationTest` | 2 | 原生候选与协调器就绪等待超时；直接 E5 推理用例通过，不能据此认定模型整体不可用。 |
| `IpaEngineRuntimeTest` | 2 | 一项明确报 ARM64 库无法加载进 x86_64 进程；另一项运行校验失败，日志未展开底层原因。 |
| `CandidateTimingTest` | 1 | 第 40 次 IPA 请求返回 error；这是请求失败，不是时延超标。 |
| `IpaReleaseRuntimeTest` | 1 | 发布包更新的运行校验报 VALIDATION；尚未验证升级后查询。 |

旧 main 的默认布局／仪表盘断言冲突在当前基线不再出现，对应更新后的合同实际通过；旧 Emoji 插入和远程键盘等待失败本轮也未重现。不同 IME 用例仍有窗口等待失败，保留记录供后续排查，不把失败方法变化当成功能已修复。浮窗手势类扩展到 96 次场景调用，耗时 266.684 秒、7/7 通过。

基线 `restored=true`、`roundtrip_verified=true`，软件与私有数据恢复校验后删除备份，待恢复列表为空。日常手机未参与回归。后续 #46 按维护者要求仅运行直接相关专项，不重复全量，也不修改上述旧断言或等待预算。


### #46 专项验证

- 新增 `StatusMenuToggleImeTest`，登记于 `e2e`／`full`／`status-menus`，总登记为 58 类。先仅添加测试，在旧生产实现上运行专项，报告 `eb864d7c-2495-411b-98ef-258b43b80a82`：3/3 均在第二次真实标题点击后的“菜单应关闭”断言失败，确认用例能捕获原缺陷；恢复及往返校验通过。
- 修复让两个菜单构造入口先执行只关闭判断；非焦点弹窗只拦截真实标题可见范围内的 `ACTION_OUTSIDE`，把这次关闭留给同一手势的标题点击，避免先关闭又重开。颜文字标题与共享回调使用同一目标，排序按钮保持普通外部关闭行为，无时间去抖或新增控件。
- 首次修复验证报告 `0e616bc6-14fc-407c-b6f0-615b47825d06`：三项通过菜单开关／选择／状态检查后，在测试的 Back 事件注入接受断言失败。修正测试事件的时间戳和键盘来源，保留接受与 Back 行为断言。随后模拟器图形进程出现 ColorBuffer 错误并以 139 退出，最终恢复校验中断；备份保留，重启同一只读模拟器后使用 `restore` 校验原软件状态成功并删除备份，待恢复列表清空。图形故障与测试事件问题分别记录，不把此次中断报告改成通过。
- 最终专项报告 `7af4b46a-6b0e-4c89-b936-b55188c0aa38`：3/3 通过，0 失败／跳过，`success=true`、`restored=true`、`roundtrip_verified=true`。覆盖三个菜单真实开关、正常分类／过滤／页组选择、非初始滚动位置保持、颜文字双入口和排序、Back 与切换功能后无残留菜单，以及预编辑范围、光标、焦点和输入会话保持。
- 修复后的应用／AndroidTest 构建、239 项 JVM、61 项工具测试及套件登记通过；Lint 通过（290 条警告，129 项既有错误过滤、7 项旧条目不再匹配），未更新 Lint 基线。最终备份删除、待恢复列表为空，专用模拟器关闭。
- 按维护者要求，修复后仅运行上述直接相关专项，没有重复全量设备回归；13 项基线失败仍待后续处理。未验证其他 API／ABI、日常实体机、第三方宿主或签名 release。


## 2026-11-10 可绑定的内联／非内联预编辑模式（Refs #37）

在 `misc/0.0.4-improvements` 的 `44c10aa` 后开发。按维护者调整的范围，提供可选的非内联预编辑入口，不将尚未确认的 Gemini 重启机制作为已修复根因。默认内联，新增 `preedit_mode` 功能绑定与独立的持久化偏好；旧布局不迁移或覆盖。

- 非内联输入、左右移动、退格、宽度预览与计算器替换只修改键盘内的缓冲；明确候选／字面确认后提交。分段选择仅写已选前缀，余码继续留在键盘。切换模式先确认当前文字：已内联文字只结束 composing，不重复插入；非内联文字提交成功后才切换。原有 64 个 UTF-16 单元的溢出确认行为保留。
- 记录初始宿主位置、选区及可读上下文，提交前复核；检测到外部变化时取消缓冲，读取暂时失效时拒绝提交并保留重试。没有位置或上下文能力的宿主检测有限，不能据此保证任意编辑器兼容。结束输入会话不把缓冲写入其他字段；后续视图开始回调不重复清空仍活动的输入。
- 新增 18 项控制器、5 项绑定／预编辑行、3 项真实 IME 测试，以及 1 项 JVM 映射测试；设备类登记为 61 类。预编辑行覆盖 Unicode 光标、空／非空固定高度、候选存在时的字面确认和恢复内联布局。绑定覆盖短按、长按、左右滑动、Popup 与 Shift/Ctrl 序列化、工具栏保存与分发，以及旧布局兼容。
- Linux debug／AndroidTest 构建、240 项 JVM、61 项工具测试、套件登记、93 项资源哈希及 E5 重组校验通过。首轮 Lint 提示自定义文字控件应继承 AppCompatTextView，修正后通过；最终 291 条警告（包含新增偏好写入的 UseKtx 建议）、129 项既有错误过滤、7 项旧基线条目不再匹配，基线文件未改动。
- 专用 Android 15／API 35／x86_64 模拟器经保护入口执行 `preedit-mode --no-build --keep-going`，报告 `2f725fc4-276b-4ee1-a507-c7b7c106971e`：5 类 **49/49 通过**，0 失败／跳过。三项真实 IME 测试覆盖普通键、长按、Shift 与工具栏切换，在合成 13 字中文前输入 `ling` 而宿主文字／光标不变，明确选择真实 Rime `零` 候选，切回内联后的 composing、虚拟编辑、原样确认与外部移动取消。现有 CompositionControllerTest 14 项和 SegmentedCompositionTest 9 项同时通过。
- 报告 `success=true`、`restored=true`；原软件和私有数据验证恢复后删除备份，待恢复列表为空。沿用此前已验证的保护流程，本轮未重复可选的往返演练（`roundtrip_verified=false`）。按维护者要求没有再跑全量；此前 13 项基线失败仍未宣称修复，日常手机未参与自动化回归。
- 前置重启诊断草稿在旧生产代码上运行 5 项、3 通过、2 失败：一项等待 IME 窗口超时，另一项在合成种子文字未结束 composing 的前置断言失败，未确认 Gemini 根因。报告 `62a6d7e7-fd5c-4f82-aa91-50122672a5b9` 的恢复成功；草稿及尝试的恢复逻辑另行归档，未纳入本次提交。当前功能未验证真实 Gemini／One UI、其他 API／ABI 或签名 release，#37 仍保持开放。


## 2026-11-10 非内联预编辑浮动气泡

基于本地提交 `3a09c19`，按维护者反馈将固定预编辑行改为附着于 IME 的非焦点浮窗，显示在整个键盘（含多功能栏和候选栏）上方。气泡不加入键盘布局，不改变键区高度或 IME 占用区域，无需悬浮窗权限。短文本按内容扩宽，到可用宽度上限后横向滚动跟随虚拟光标；空预编辑不留占位。原样确认、候选与绑定语义不变。

- 在输入视图结束、窗口隐藏、输入会话结束、销毁和 detach 时主动撤销气泡与延迟滚动；晚到点击检查当前可见状态。API 29 起用屏幕坐标，较早版本使用窗口坐标；无有效 token 或没有上方空间时不显示浮窗。API 26–28 的坐标分支、分屏和旋转仍未实测。
- debug／AndroidTest 编译、240 项 JVM、61 项工具测试、套件及资源校验通过；Lint 通过（293 条警告、129 项既有错误过滤、7 项旧基线条目不再匹配），未更新基线。
- 新增 `preedit-popup` 套件，专用 Android 15／API 35／x86_64 模拟器运行 3 类、JUnit 实际 **14/14 通过**：绑定合同 5 项、真实 IME 3 项、既有 ImeChrome 6 项。报告 `63422ffe-2d2d-464d-95fe-7b2d08ed121c` 的 `success=true`、`restored=true`。首次截图输出误用了测试完成状态，汇总将 IME 通过数多计为 4，JUnit 正常结束仍明确为 3 项；已改为信息状态，不以多计数作为测试通过数量。
- 只重建测试 APK 并复核受影响的 `preedit-mode-ime`，报告 `1c71c0d2-cc50-433d-a693-c9537b8948ef`：**3/3 通过**，汇总计数与 JUnit 一致，`success=true`、`restored=true`。没有重跑全量或未改动的核心输入专项。
- 实际窗口验证气泡独立于 IME 布局树且位于整个键盘顶边之外；切换模式、输入、扩展长文本、确认过程中，编辑框、宿主窗口、IME 和键区的屏幕矩形保持不变；长文本达到宽度上限后不再扩宽，虚拟光标移到头尾均可见。真实触摸气泡确认、真实 Rime `零` 候选选择、切回内联、外部光标取消以及隐藏键盘无残留均通过。
- 仅将测试拥有的键盘与气泡渲染为组合 PNG，未截取设备屏幕或宿主内容；视觉检查确认气泡位于键盘上方，宽度包裹 `ling`。两轮均恢复并校验原 APK／私有数据，删除备份，待恢复列表为空；未重复可选往返演练。日常手机不参与自动回归，独立预览版用于维护者手动验证。


## 2026-11-10 预编辑浮窗配色与贴边样式

基于 `922cc2f`，按维护者反馈去掉浮窗的灰色背景、圆角、描边和阴影，使用当前页组的键盘背景色及文字色；底边直接贴齐整个键盘顶边，移除原来的 4dp 间隔。保留原有自适应宽度、滚动、字面确认和不增加键盘高度的行为。

- debug／AndroidTest 构建、240 项 JVM、61 项工具测试、资源和套件校验通过，Lint 通过（295 条警告，129 项既有错误过滤，7 项旧基线条目不再匹配），未修改基线。
- 仅运行既有 `preedit-mode-ime` 三项专项，专用 Android 15／API 35／x86_64 模拟器报告 `4f3c877d-33b9-4cbb-9f98-257bc6e68e02`：**3/3 通过**，0 失败／跳过，`success=true`、`restored=true`。没有重跑全量。
- 既有用例增加严格的浮窗底边等于键盘顶边检查；使用两组非默认配色，验证显示中的浮窗随页组配色立即更新。只绘制测试自有浮窗，检查四边及四角均为键盘背景色、文字使用配置颜色、无 elevation；自有键盘组合 PNG 的视觉检查同时确认直角、无描边和零间隔。
- 原 APK 和私有数据恢复校验后删除备份，待恢复列表为空；未重复可选的往返演练。日常手机仅保留数据更新独立预览版用于手动验证，不运行自动回归，不覆盖原版。


## 2026-11-10 预编辑浮窗左贴边与紧凑尺寸

基于 `2004b3a`，浮窗移除左右外间距并贴齐键盘左边界，文字从 14sp 调为 16sp，上下内边距各从 4dp 减至 1dp，移除固定最小高度，最小宽度设为 0。删除原本不显示却参与测量的提示文字，短文本按内容与内边距自然伸缩；仍保留键盘配色、直角、零垂直间隔和原有确认行为。

- 首轮报告 `eded5055-1549-404a-a476-07c91471d6c3` 为 **2/3 通过**；补充几何诊断后报告 `5aafcfe3-6dbd-446f-9d58-f0616bc8b99a` 重现相同断言失败：封顶长文本追加一个字母后，光标横坐标为 1082px，浮窗右边界为 1080px。文字行和浮窗位置正常，不能归为环境失败。滚动子视图原先沿用默认填满参数，文字更新后实际宽度未及时扩展；显式改为包裹内容，让滚动范围随文字增长。保留原断言和等待预算。
- 既有三项 IME 用例增加左边界相等、完整单行垂直可见检查，以及 `a → aa → a` 的浮窗宽度增长／收缩验证；失败信息仅记录测试拥有视图的几何数据。最终 `preedit-mode-ime` 报告 `c83c93d8-904a-4238-808a-80e1085b8051` 在专用 Android 15／API 35／x86_64 模拟器 **3/3 通过**，0 失败／跳过，`success=true`、`restored=true`。未重跑全量设备回归。
- debug／AndroidTest 构建、240 项 JVM、61 项工具测试、套件登记、93 项资源哈希及 E5 重组校验通过。最终 Lint 通过（295 条警告、129 项既有错误过滤、7 项旧基线条目不再匹配），未修改基线。仅渲染测试拥有的浮窗和键盘组合图，视觉确认左贴边、字号增大及紧凑高度。
- 三轮设备检查均验证恢复原 APK 和私有数据后删除备份，最终待恢复列表为空，专用模拟器已关闭；未重复可选往返演练。日常手机不参与自动回归，独立预览版仅用于维护者手动验证。其他 API／ABI、第三方编辑器和旋转／分屏未在本轮验证。


## 2026-11-10 内联预编辑尾部定位兼容性（Refs #17）

基于 `7dd4397`。维护者报告该版本的独立预览版在 Notion Android 中仍能复现 #17，非内联模式可以绕开；这是维护者实测反馈，本轮没有读取或操作其 Notion 文本。Notion 代码块最后一行、`1. `／`2. ` 后的原始内联故障尚未完成实际复测验收，Issue 保持开放。

- 确认控制器在每次 `setComposingText(text, 1)` 后重复设置绝对光标。[Android 接口合同](https://developer.android.com/reference/android/view/inputmethod/InputConnection#setComposingText(java.lang.CharSequence,%20int))已将光标置于编辑器实际插入文本之后。本次尾部输入直接保留该位置；预编辑中部仍使用显示文本偏移定位。不同时调整输入会话重启、跨字段取消、主动移出边界或非内联逻辑。
- 新增 `InlineEditorCompositionTest` 三项，使用测试拥有的 EditText 和一个“显式设置选区时结束 composing”的包装连接。这是受控兼容性模型，不是 Notion 的实现或根因证据。文本场景包括空末行、`1. `／`2. ` 后保留后文；逐字输入 `hao` 验证首尾 composing 范围、完整引擎查询和明确选词只提交一次。另覆盖中部增删／旧候选拒绝，以及半角假名合并导致显示长度变化和候选只转换一次。
- 旧生产代码先运行 `inline-editor-contract`，报告 `4426d8c4-cab9-43e3-b70f-2ffe02dd41a2`：**1/3 通过，2 项失败**。两个敏感宿主用例在首字符的 composing 起点断言失败，实际为 `-1`；普通宿主中部编辑通过。未放宽断言或等待预算。
- 修复后仅运行 `inline-editor` 五类专项，专用 Android 15／API 35／x86_64 模拟器报告 `2782e894-45b6-45ad-874a-62dbc8e9a1ec`：**47/47 通过**，0 失败／跳过，`success=true`、`restored=true`。包含新增 3 项、既有控制器 14 项、分段输入 9 项、非内联控制器 18 项和真实 IME 3 项；没有重跑全量回归。
- debug／AndroidTest 构建、240 项 JVM、61 项工具测试、62 类套件登记、93 项资源哈希及 E5 重组校验通过。Lint 通过（295 条警告、129 项既有错误过滤、7 项旧基线条目不再匹配），未修改基线。
- 两轮均通过保护入口备份、校验并恢复原 APK／私有数据后删除备份；最终待恢复列表为空，专用模拟器已关闭。未重复可选往返演练。日常手机仅供维护者使用独立预览版手动复测；本轮不能宣称 Notion、Notion Web、其他 API／ABI 或签名 release 已验证，也不将合成宿主的结果认定为 #17 根因已修复。


## 2026-11-10 已知现象：非内联长预编辑直接上屏（暂缓）

维护者报告：非内联模式下输入较长的预编辑文本时，预编辑文本可能未经主动确认而直接上屏。示例为连续 **57 个 `y` 加 4 个 `i`**，共 **61 个 ASCII 字符**：

```text
yyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyyiiii
```

该现象尚未独立复现，确切触发字符、当时缓冲内容及原因未确认。现有代码包含超过 64 个 UTF-16 单元时原样确认前一段的逻辑，但本例描述为 61 个 ASCII 字符，不能直接据此归因于该上限。

**处理决定：仅记录，暂不修改。** 维护者表示不影响正常输入，当前不作为开发阻塞项。本次只更新文档，没有修改输入行为、执行设备测试或安装应用；后续决定处理时再补充复现与原因验证。


## 2026-11-10 暂缓 Notion 内联与剪贴板调查

直接只读计算手机已安装独立预览 APK 的 SHA-256，结果 `50F188D463477C29E597E093FDFF22C9B1697E2845B0CC27614B9B967C8C0F86` 与 `facafa0` 构建产物完全一致，确认内联尾部定位改动已经安装。维护者复测 Notion 输入 `hao` 仍出现首字母提前上屏，说明该兼容性改动没有解决实际报告；不能用受控专项通过代替此结果。

按维护者决定，停止当前分支对 #17 的进一步修复，保留可选非内联绕行及已验证的通用兼容性改动，不宣称 #17 已解决。#15 剪贴板偶发漏读也暂缓，本轮仅查阅已有代码和报告，没有修改剪贴板行为或执行其设备测试。开发顺序转入 #33 Shortcut 配置导出；两个 Issue 均未在远端关闭。


## 2026-11-10 Shortcut 配置导出（Refs #33）

基于 `db9d88d`，在 Shortcut Management 增加 **Export configuration**。使用系统文档创建请求，导出目标确认时已保存的四类 Shortcut 配置，格式为 `ipa-board-shortcuts`／`schemaVersion: 1`。初始 Issue 之后已实现的替代文字类别一并纳入，按现有类别格式保留完整顺序、重复条目与 ID；具体结构见 [导出说明](shortcut-export.md)。本次没有增加导入功能。

- 序列化只读一次设置快照，包含 Shift／Ctrl 映射、六个多功能栏位置及替代文字；不导出其他设置。缺省配置可用，损坏类别不伪装为默认成功；保留未知动作和附加字段。完整文本经过 UTF-8 写出后仍保留 Unicode、换行、转义及孤立 UTF-16 代理项。
- 文件选择前验证可读性，确认目标时读取当前已保存配置，活动重建只保存等待状态。取消不打开输出流，重复结果忽略；读取、打开、写入、刷新和关闭成功后才显示成功，失败不改变已保存配置或执行绑定。
- 新增 `ShortcutExportTest` 八项，登记 `ui`／`full`／`shortcut-export`，总设备类数为 63。覆盖完整类别与六槽位、全部功能标识和文本输入行为、长 Unicode／空白／转义／孤立代理项、空配置、未知字段、损坏配置拒绝、替代规则顺序与重复、取消、重复回调、目标确认时最新配置、空 URI／空流／写入和关闭失败、页面重建及按钮接线。序列化使用独立私有合成配置；Activity 用例在 `finally` 恢复四类设置。输出只写内存，实际按钮触发的目标请求由 ActivityMonitor 拦截并返回取消，不打开真实文档界面或修改其他应用文件。
- 专用 Android 15／API 35／x86_64 模拟器通过保护入口运行 `shortcut-export --no-build --keep-going`，报告 `b5de8bac-9a33-4db4-912a-c9e583ff8705`：四类 **22/22 通过**，0 失败／跳过。包括新导出 8 项、多功能栏编辑与绑定 5 项、替代文字 4 项、预编辑功能绑定 5 项；未重复全量回归。
- debug／AndroidTest 构建、240 项 JVM、61 项工具测试、套件登记、93 项资源哈希及 E5 重组校验通过。Lint 通过（295 条警告、129 项既有错误过滤、7 项旧基线条目不再匹配），未修改基线。
- 报告 `success=true`、`restored=true`；原 APK／私有数据恢复校验后删除备份，待恢复列表为空，专用模拟器已关闭。未重复可选往返演练。实际系统文件选择器、不同文档提供方、其他 API／ABI 和签名 release 未在本轮自动化验证；日常手机只保留数据更新独立预览版，供维护者手动保存验证。

## 2026-11-10 Shortcut 导入、默认初始化及撤销／重做

基于 `94df467`，维护者追加确认整份 Shortcut 配置导入，导入前展示摘要并确认；随后要求内置 Ctrl+Z／X／C／V／A／Y 默认文件，以及可绑定的撤销和重做。不扩展 #33 的原始导出验收声明，不启动 #45。

- `Import configuration` 在后台读取并完整校验版本化文件，经确认一次写入所含类别；缺少类别保留，显式空集合清空对应类别。拒绝不支持的语义、错误类型、重复 JSON 字段、畸形 UTF-8、超过 4 MiB 或 32 层的结构及超出已有数据模型长度的内容。合法内容保持 Unicode、附加字段、替代规则 ID／顺序和重复内容。保存失败按确认时快照恢复受影响键的原类型及缺失状态，恢复失败独立报告，不执行绑定或改变其他设置。
- 选择、读取和确认阶段重建有明确行为；配置只在内存中保留，不写入 Bundle。保存时模态窗口阻止旧规则编辑，旋转保留已确认事务；丢失保存状态时提示检查结果，不宣称没有写入，也不自动重试。确认后同页视图刷新，恢复失败也按当前存储刷新。中断状态用测试拥有的 Activity／ViewModel 模拟，未进行真实操作系统进程终止实验。
- `initialization/shortcuts/default.json` 仅含六项 Ctrl 映射，复用同一个导入核心。新配置初始化一次，已有配置（含空值／损坏值）、旧初始化信息和业务文件不被覆盖；已删除默认不补回。失败保留首次初始化资格以便重试，运行时 ProfileInstaller 文件不冒充用户配置。设置主页、Shortcut 页面及键盘初始化入口均调用幂等初始化。
- `undo`／`redo` 功能复用宿主历史，优先请求宿主对应菜单操作，失败分别发送一次固定 Ctrl+Z／Ctrl+Y，不带 Shift，不再次退回原始快捷键；两个按键事件均释放。可配置到现有功能绑定，不创建输入历史或读取系统剪贴板。
- 主机 debug／AndroidTest 编译、**241 项 JVM**、**61 项工具测试**、66 类登记、93 项资源哈希及 E5 重组校验通过。Lint 通过：295 条警告、129 项既有错误过滤、7 项基线旧条目不再匹配；未改基线。
- 专用 Android 15／API 35／x86_64 模拟器通过保护入口执行 `shortcut-import --no-build --keep-going`，报告 `9e7c9a94-e861-46f8-a3e0-c7024e36e188`：**75/75 通过**，0 失败／跳过。默认初始化 9、导入核心 9、导入页面 11、导出 8、多功能栏 5、替代文字 4、预编辑功能绑定 5、按键控制器 24。包括真实确认按钮、保存时旧按钮坐标触摸／Back／旋转保护、源流读取及关闭失败、恢复故障、配置往返，以及测试拥有 EditText 的原生撤销／重做和拒绝接口回退。测试配置、内存流和编辑器均为合成数据，文档请求被拦截。
- `success=true`、`restored=true`；原 APK／私有数据恢复校验后删除备份，待恢复列表为空，模拟器已关闭。未重复可选备份往返演练，也未运行全量设备回归。真实文件提供方、第三方编辑器撤销／重做、其他 API／ABI 和签名 release 未在本轮验证；日常手机只供维护者使用独立预览版手动验证。

## 2026-11-10 页组文件夹导入／导出与最新初始化预设（#36）

基于 `1e5a5b0`，保留维护者整理的初始化目录结构，并按其授权只读取得非预览版的键盘页与页组配置。仅相应页面和组内外观／顺序／选中页进入预设，不导入其他应用配置、输入记录或剪贴板内容。当前预设为 Default 4 页、IPA 1 页、Uncommon 10 页；15 个页面与读取来源逐一校验字节哈希。

- `page-group-transfer` 登记 10 个测试类，新增 folder core 11 项、文档适配 14 项、管理流程 6 项。既有资源测试改为独立枚举组目录并核对元数据，明确要求非空，避免迁移目录后出现 0/0 假通过；保留旧单页导入、历史状态迁移、用户删除后不补回及 Shortcut 初始化合同。
- 覆盖完整键位／引擎绑定、Unicode 与孤立代理项、全外观、无元数据的来源顺序、重名副本和引用映射、保留文件名、缺失成员、大小／结构校验、写入和关闭失败、静默短写、提交失败与恢复失败。文档提供方使用内存假实现，检查取消、已有 URI、改名、部分列举与清理残留，不读取个人文件夹。
- 管理流程验证实际文件夹选择按钮、确认前不修改、取消、旋转保留、重复回调、导出快照与选中页刷新；丢失进程状态时不重放写入。既有清空键盘页的 Undo 保留在同一 Activity 重建状态中。
- 主机 debug／AndroidTest 编译、**241 项 JVM**、**61 项工具测试**、69 类登记、93 项资源哈希及 E5 重组校验通过。Lint 通过：297 条警告、129 项既有错误过滤、7 项基线旧条目不再匹配；未改基线。
- 首轮专用 Android 15／API 35／x86_64 模拟器通过保护入口执行 `page-group-transfer --no-build --keep-going`，报告 `f53f205d-5bbf-4d4a-87b0-3e8fee81e3d3`：85 项执行，84 通过、1 失败、0 跳过。唯一失败为旧 `LayoutManagementTest` 导入后点击页签尚未切换即寻找高度控件；失败层级显示仍选中 Page Settings，配置与高度值未构成失败证据。新功能的 31 项及其他类均通过，`restored=true`，备份已校验恢复并删除。
- 将该旧用例改为触发实际 TabView，立即断言页签与 ViewPager2 的选中状态，并等到翻页空闲后的布局绘制；保留全部数据、300dp 和滑块值断言，不增加固定睡眠或重试。仅重编译测试包并通过保护入口复验 `LayoutManagementTest`，报告 `dd0e8b17-c369-47d5-83f2-2ad0926f60f2`：**7/7 通过**，`success=true`、`restored=true`。结合首轮，85 项不同用例均已验证通过；生产代码未在两轮间更改。
- 两轮原 APK／私有数据均已恢复验证，备份删除，待恢复列表为空；模拟器关闭。未重复全量设备测试或可选往返演练。真实文件提供方、强制终止／断电恢复、其他 API／ABI 与签名 release 未在本轮验证。事务只处理进程存活期间的失败回滚；初始化资源无效或存储失败会明确失败，未引入跨文件与配置的崩溃恢复日志。

## 2026-11-10 地球拼音（#45）

基于 `f61db19` 的 `misc/0.0.4-improvements` 工作区，按维护者要求保留朙月拼音，完成专项后先等待实测；维护者随后确认功能正常并授权提交到本地仓库。地球拼音及注音独立于朙月资源；现阶段兼容默认仍为朙月。

- 主机 debug／AndroidTest 编译、**245 项 JVM**、**61 项工具测试**、76 类登记、95 项引擎资源哈希与 E5 重组校验通过。Lint 通过：298 条警告、129 项既有错误过滤、7 项基线旧条目不再匹配；未改基线。首轮 JVM 曾因中文引擎说明遗漏“纠错由方案定义、无独立开关”而失败，补回说明后通过，未削弱原断言。
- 专用 Android 15／API 35／x86_64 模拟器经保护入口运行 `terra-pinyin --no-build --keep-going`，报告 `f73ad110-3ddc-4f9d-8103-47aad917acbc`：16 类、76 项执行，**75 通过、1 失败、0 跳过**。新方案设置与界面、原文／光标／内联范围保留、迟到回复与旧候选拒绝、四声与替代调号、大小写和省略声调、完全无朙月资源的实际部署、注音／预测、资源缺失隔离、带调分段与替代文字、批量读取不改变会话、真实短按／长按／退格及两种预编辑模式均通过。服务用例另验证关闭分段后的中文续写、方案错误后同进程恢复和通用错误熔断。内存／原生链接错误采用合成异常，没有制造真实内存耗尽。
- 唯一失败为既有 `ReplacementTextTest` 在首次打开 Shortcut 页面前快照，因正常初始化新增 `shortcut_defaults_initialized_v1` 而不相等。测试改为先执行真实初始化并断言成功，再取得编辑前快照；保留“其他配置完全不变”的原断言，并在结束后恢复、校验全部原偏好。未修改生产行为，也未过滤该标记来放宽比较。
- 仅重编译测试包并复验 `ReplacementTextTest`，报告 `02ad5c55-1493-4085-bbca-6fff9f197bea`：**4/4 通过**，`success=true`、`restored=true`。结合首轮，76 项不同用例均已验证通过；没有重复运行整个专项或全量设备回归。
- 两轮原软件与私有数据恢复均验证成功、备份删除、待恢复列表为空，模拟器及其独立 ADB 服务已关闭。未重复可选备份往返演练；其他 API／ABI、第三方编辑器和签名 release 未验证。手机预览版供维护者手工验证，不在日用手机执行自动回归。

## 2026-11-10 全半角三态与输入时转换

基于已获维护者实测认可的 #45 提交 `5b6494b`，全半角改为“关闭→单次→锁定→关闭”。只在输入时转换实际文字；候选、原有预编辑和分段后缀不再次变宽。只有关闭→单次转换整个选区，保留方向；再次点击只锁定。锁定不会因上屏、选区移动或切换输入框取消，服务重新创建时默认关闭。完整合同见[全半角说明](character-width.md)。

- 主机 debug／AndroidTest 构建、**253 项 JVM**、**61 项工具测试**、78 类登记、95 项引擎资源哈希与 E5 重组校验通过。最终 Lint 通过：298 条警告、129 项既有错误过滤、7 项基线条目不再匹配；未修改基线。
- 首轮通过保护入口执行 `width-swap --no-build --keep-going`，报告 `3bc90baf-5870-4f4c-9d97-3d14ee064e39`：API 35／x86_64 专用模拟器 16 类、144 项，**134 通过、10 失败、0 跳过**。控制器、按键、三态显示、功能绑定、非内联及地球拼音相关类通过。失败集中于四个 IME 类：新测试错误期待未启用 Shift 的输入变大写、误将 Android 远程请求送达当作宿主操作返回值，以及输入法切换尚未确认完成便寻找键盘。一个新用例的原始失败被旧清理异常覆盖，不能据此断定其原始原因。
- 调整测试为正确的小写结果，远程拒绝用例验证实际回执边界；可观察的连接失败仍由控制器用例验证保留单次。四个受影响 IME 类共用测试辅助，在单次发送切换命令后等待实际启用／选中状态；恢复时先确认旧输入法已选中，再禁用测试输入法。所有清理步骤仍执行，清理异常附加到原始失败，保留功能断言及既有等待预算。
- 代码复查另发现内部选区替换／中部插入超出缓冲上限时，会先确认旧预编辑而丢失插入位置。修复为提交实际编辑结果并保留新输入后的光标，失败回滚原文字和选区；新增两项表驱动回归覆盖全选、反向与部分选区、中部插入，以及拒绝后单次保留与成功重试。普通尾部和此前暂缓的非内联长预编辑策略保持不变。
- 首轮测试结束后模拟器掉线，自动恢复未获验证，报告保留 `restored=false`，备份按规则保留。重启同一专用模拟器后经正式 `restore` 入口恢复；首次恢复仍遇到启动期临时输入法状态不一致，待设备就绪后再次恢复验证成功，备份已删除，待恢复列表为空。原始失败报告不改写为成功；这些是环境／恢复事件，不计为功能用例通过。
- 最终功能代码只复验五个受影响类，报告 `501faf5e-8d51-412a-b32a-21d1f29bf381`：**50/55 通过**，`restored=true`，备份删除、待恢复列表为空。新宽度控制器 24 项、真实 IME 6 项、键盘端到端 9 项全部通过。多功能栏 3/4、计算器 8/12；五项失败仍在进入测试主体前，其中一项实际默认输入法仍为 Gboard，其他首次寻找键盘超时。它们与首轮失败项并不完全相同，不能将状态等待辅助视为已根治偶发启动问题。仅为这两类补充测试自有编辑器焦点／输入连接与固定生命周期诊断，以及启用／切换命令返回信息，不记录编辑文本，不改变等待预算或功能断言。
- 最后一轮仅检查这两类，报告 `20a06a16-a9d4-434b-af10-b49122820f6f`：**14/16 通过**，多功能栏 3/4、计算器 11/12。多功能栏失败时，测试编辑器已恢复前台、具有窗口／编辑器焦点且输入连接活跃，测试输入法仍启用，但系统默认输入法已回到 Gboard；计算器另一用例的固定命令返回“已选中 IPA Board”，随后状态检查却仍为 Gboard。两者均未进入功能操作，生命周期只有结束事件，没有启动事件。确认存在测试启动阶段的输入法选择回退，但触发者及根因未确认；不修改生产代码、不重复整个专项，也不把这一轮标为全通过。
- 后两轮 `restored=true`，软件与私有数据均恢复校验并删除备份；最终待恢复列表为空，专用模拟器及其独立 ADB 服务已关闭。没有重跑全量设备回归或可选往返演练。其他 API／ABI、第三方编辑器和签名 release 未验证；手机仅保留数据更新独立预览版供手工实测。维护者随后授权将全半角及空格回执改动一并提交，并通过 PR 合入 `0.0.4-dev`。
- 独立预览包已安装到维护者手机，安装后直接核对 APK SHA-256 为 `12B446B325A665BE67D4D2854BD2E73F07DE50BB58E72B50911A318A6D9D5E32`，与本次产物一致；预览版应用身份、当前输入法及原版安装信息保持不变，没有清理应用数据。预览包内初始化与 Rime 的 74 个资源文件逐字节核对通过；完整源码／资源哈希和安装核对结果保留在被忽略的本机产物目录。

## 2026-11-10 空格确认结果收敛（行为保持）

在尚未提交的全半角三态工作区上，按维护者要求仅整理空格判断。`CompositionController.space()` 返回 `SpaceResult(handled, insertedSpace)`，由实际执行分支报告请求的非空空格后缀是否提交成功；候选选择共用内部执行路径，既有 `select()` 仍返回 Boolean。服务只根据回执消费单次模式，不再复述候选语言、分段范围或计算器条件。没有抽象通用修饰键框架，也没有调整字符转换、候选输出、初始化或用户设置。

- 仅运行相关 **16 项 JVM**（宽度状态与字符转换），0 失败／跳过；debug／AndroidTest 构建、79 类登记、95 项资源哈希与 E5 重组校验通过。Lint 通过：298 条警告、129 项既有错误过滤、7 项基线条目不再匹配；未修改基线。未重复全部 JVM 或设备测试。
- 新增 `SpaceConfirmationTest` 七项，登记 `platform`／`full`／`width-swap`／`space-confirmation`。使用两种预编辑模式的测试自有编辑器，检查实际文字、待处理内容和回执：无候选、整条 EN／混合语言／非 EN、分段 EN、计算器／Undefined、拒绝后重试、中文确认不消费单次、空原文及预测；包含半角／全角／空后缀。两个既有控制器用例补充回执断言。
- 新增真实 IME 空格用例，在关闭全部引擎的确定性配置中分别验证直接输入空格及已有预编辑后按空格，输出 U+3000、消费单次且不改旧文字。复用现有测试类，按仓库套件规则运行完整类，不绕过保护入口执行单方法。
- `space-confirmation --no-build --keep-going` 报告 `db4072c2-f1b4-43fc-a1ff-85009c80a4b0`：专用 API 35／x86_64 模拟器 **54/55 通过**。空格合同 7/7、组合控制器 14/14、非内联控制器 18/18、分段控制器 9/9、宽度真实 IME 6/7；新增空格按键用例通过。唯一失败为既有 `deferredInputUsesActualTextAndVirtualCaretDoesNotUnlockOrWriteToTheHost` 在首次等待键盘时超时，尚未进入测试主体。表现与已记录的启动问题一致，本轮未独立确认当时默认输入法是否回退，不能推断确切根因，也不把整组标为全通过。
- 报告 `restored=true`；原软件与私有数据恢复校验成功后删除备份，待恢复列表为空，专用模拟器及独立 ADB 服务已关闭。未重复可选往返演练；其他 API／ABI、第三方编辑器及签名 release 未验证。本轮验证完成时改动尚未提交；维护者随后授权提交并通过 PR 合入 `0.0.4-dev`。
- 已保留数据更新手机独立预览版；安装后直接核对 APK SHA-256 为 `4DD455A3229AD192AF74647C48D0B9C479D92A5F3F4A38B5460CF4201B6CA919`，与本次产物一致。预览版应用身份、当前输入法及原版安装信息均保持不变。初始化与 Rime 的 74 个资源文件逐字节校验通过；源码与资源哈希、安装核对结果保留在被忽略的本机产物目录。

## 2026-11-11 #35 App 内蓝牙键盘首版

从 `0.0.4-dev` 的 `1c091b8` 创建 Issue 自动命名分支，下述自动验证在提交前的工作区执行。使用系统当前输入法，提供手动/即时发送、标准 HID 键位与修饰键；后台取消发送并释放按键，不主动断开、保活或重连。使用 IPA Board 进入自有输入页时默认进入已有 `⌁` 引擎模式，连接管理不覆盖其恢复快照。具体边界见[蓝牙键盘说明](bluetooth-remote-keyboard.md)。

- 主机新增 **34 项 JVM**（报告编码 7、ASCII 键位 7、连接会话 20）通过，无失败或跳过；debug/AndroidTest 打包、82 类登记、95 项引擎资源哈希与 E5 重组校验通过。最终 Lint 通过：298 条既有警告、129 项既有错误过滤、7 项基线旧条目不再匹配，未修改基线。没有运行全量 JVM、工具或设备测试。
- 初次 Lint 指出自定义编辑器应继承 AppCompatEditText，已修正并处理其可空 Editable 类型；触摸检测仅拦截发送锁，其余委托父类完成点击和选区，局部注明 Lint 无法跟踪父类委托的原因。未用基线隐藏新增错误。
- 首轮 `bluetooth-remote` 报告 `57fb63d4-a73d-4f55-be5b-e115cd538528`：引擎模式 2/2、编辑器 16/17；界面夹具在布局完成前访问输入框而崩溃，后续类未执行。编辑器失败来自把本地退格键抬起必须返回 true 误作合同；改为与普通 AppCompat 编辑器比较返回值，并在按下/抬起后分别验证只删除一次且无远端发送。界面隔离窗口仍在创建时设置，访问输入框改到布局已完成的启动阶段，未允许真实 IME 介入测试。
- 第二轮报告 `82f4371b-1ade-4509-87bb-3fa5d71a0c80`：5 类 **38/40 通过、2 失败、0 跳过**。编辑器 17/17、自有引擎模式 2/2、原快照 12/12、原引擎策略 3/3 均通过；界面 4/6 的两处失败来自错误要求 SwitchCompat.performClick() 返回 true。修正为检查控件可用及实际切换状态、草稿和反馈，没有删除这些行为断言。
- 最后仅通过完整保护流程复验界面类，使用包含完整原登记表的临时单类套件 `bluetooth-ui`，报告 `be23625a-0d9e-4d6d-81a4-a32891aa2a3d`：**6/6 通过、0 跳过**，`success=true`、`restored=true`。同时确认未连接时输入框与显示键盘入口明确禁用。合计 **40 项独立设备用例已验证通过**，没有为此重复已通过的其他设备类。
- 三轮均在独立 Android 15/API 35/x86_64 模拟器执行；原软件与私有数据恢复校验成功、备份删除、待恢复列表为空，专用模拟器及独立 ADB 已关闭。未重复可选安装状态往返演练，不将 `roundtrip_verified=false` 记作通过。自动回归未操作日用手机或 iPad。
- 截至上述自动验证结束，真实 HID 注册、系统权限/配对对话框、第三方输入法、接收端按键/文字及后台互通尚未验证；模拟传输结果不代表这些兼容性通过。其他 API/ABI、签名 release 亦未验证。当时先保留本地改动，未提交或关闭 Issue。
- 专项结束后经维护者另行授权，对手机独立预览版作保留数据的持续更新，不在手机执行自动测试。安装前核对新旧签名一致，安装后读取实际 APK 的 SHA-256 为 `24F3FD2488BCB8D4EBA5BB719B1880A6FEF8E0442E324E8299140CB48ABCD98A`，与本次 `0.0.4-dev-issue35-preview` 产物相同；预览版 UID、原版安装元数据及默认输入法均保持不变。此次安装操作未启动应用、申请蓝牙权限、配对或发送接收端输入，其后由维护者手动实测。独立包配置仅用于被忽略的构建副本，未改动正式 applicationId。
- 2026-11-11，维护者反馈真机基本功能可用，但体验仍需改进，决定按 App 内蓝牙键盘首版范围收尾 #35，继续收集体验问题。该反馈不补写为逐项实测通过：接收端具体型号/系统、手机输入法、普通键与修饰组合键的实际测试集合、权限拒绝/连接故障、后台返回及进程重建均未逐项记录。此次收尾不改变上述自动验证边界，也不代表支持所有设备组合。输入法服务连接快捷入口、Wi-Fi 及 #4 剩余的完整文字/剪贴板传输要求继续延期，父 Issue #4 保持开放。

## 2026-11-11：#50 官方源码构建 Mozc 接入

- 在 GitHub 创建的 `50-maintenance-build-mozc-from-upstream-sources-with-16-kb-page-compatibility` 分支接入 IPA_Engine `japanese@76a6129` 的固定产物，基础提交为 `07a4fdb`。Google Mozc 源码为 `a4541df29db443b49f81cf54665873b68fde9efa`，配套 OSS 数据版本为 `24.11.oss`。构建、哈希、许可及旧来源归档见 [Mozc 接入说明](mozc-upstream.md)。本记录不把先前独立构建仓库的测试代替本次应用接入验证。
- 主机专项 **35 项 JVM 全部通过**：词典部署 7、混排分段 12、候选排序 4、查询策略 6、分段消费 3、协议编码 3。部署检查包括旧目录保留、已验证资源复用、等长损坏修复、错误哈希／截断／中断与缺失资源不发布、不覆盖旧条目。debug 与 AndroidTest 编译、**83 类**套件登记、**127 项**引擎资源哈希及 E5 重组校验通过。Lint 通过，保留 298 条警告、129 项既有基线错误过滤及 7 项不再匹配的旧基线条目，未修改基线；未重复全量 JVM、工具或设备回归。
- 使用固定构建仓库的 ELF 校验器重新检查实际接入的两个 ABI 文件：全部加载段为 16384 字节对齐，偏移／地址同余、所需 JNI 导出及仅依赖 Android 系统库均通过；词典大小与 SHA-256 与配套清单一致。静态结果与运行结果分开记录，不以资源哈希或 ELF 头替代实际运行。
- 普通 **Android 15／API 35／x86_64／4096 字节页**模拟器运行 `mozc-upstream`：报告 `8f56f9d3-2d6e-4b0f-8caa-8fe0da6a99a1` 共 **46/47 通过、1 失败、0 跳过**。新 Mozc 类 9/10；既有多语言 11/11、分段 9/9、引擎开关 3/3、管理页 4/4、版本查询 6/6、配置合同 4/4 均通过。
- 首轮失败来自新增测试以 `SUPPORTED_ABIS` 中出现 ARM64 判断当前进程能加载 ARM64 IPA 库；该 x86 模拟器也列出 ARM 转译能力。改为记录实际 `os.arch`，保留原有日文／中文／英文／Unicode 混排及分段断言，并在 x86 分支明确验证 IPA 不可用时其他三种引擎继续可用；只接受 IPA 的预期错误，其他失败仍使测试失败。随后仅运行 `mozc-runtime`，报告 `f0012047-5899-4c38-b438-99f8a403d90c` **10/10 通过**。因此 4KB 环境共 **47 项不同用例最终通过**，不将失败报告改写为单轮 47/47。
- 严格 **Android 16／API 36／x86_64／16384 字节页**模拟器运行当前接入后的 `mozc-runtime`，报告 `bad7b147-c18c-425a-9fd7-04b8592db73c` **10/10 通过**。编译后的清单确认 `pageSizeCompat=disabled`，测试进程报告实际页大小 `16384`、架构 `x86_64` 和实际数据版本 `24.11.oss`。此独立测试构建仅排除尚为 4KB 对齐的旧 `libonnxruntime_extensions4j_jni.so` 与 `libortextensions.so`，E5 在该套件关闭；其余输入引擎保留。两个 APK 均通过 `zipalign -c -P 16 4`，应用内 15 个及测试资产 1 个 ELF 的加载段和 RELRO 均通过检查。这不是完整正式 APK 的 16KB 认证，Extensions 的后续迁移仍有必要。
- 新增运行用例验证真实日文汉字／假名与大小写罗马字转换、零输入词典续写、原生首段消费及剩余输入、数字标点原文保留、实际 `GET_CONFIG` 中隐身与 `NO_HISTORY`、服务边界的独立转换／预测开关、真实协调器的多语言混排及消费信息、过期请求、全关闭原文回退和不可用 IPA 的隔离。没有按旧词典固定排名判断兼容。实际 ARM64 IPA 与 Mozc 共存分支未执行，不能用 x86 的不可用隔离结果替代。
- 三轮均通过 `tools/regression.py run` 完成软件与私有数据备份、恢复和校验，备份已删除，两个隔离环境待恢复列表均为空，专用模拟器已关闭。未重复可选备份往返演练，`roundtrip_verified=false` 保留原义；没有在日用手机上运行自动回归。
- 核对 **1180 项构建输入**与当前工作树一致。最终预览包恢复完整正常依赖，包含两个 ABI 的配套 Mozc 与词典、新许可，并保留正常 ONNX Extensions；未混入严格测试构建的排除设置。按维护者要求保留数据更新独立包 `com.example.ipa_board.preview`，版本 `0.0.4-dev-issue50-preview`。新旧签名一致，安装后 APK SHA-256 为 `3c7bc89e41502ddb8d91c6f3d7513ed23a34ac8553d540d231e5eaf834558694`；预览版 UID、原版安装元数据及默认输入法保持不变。没有卸载、清数据或主动启动输入法；ARM64 真机上的新引擎运行与体验留待维护者实测。改动尚未提交，未关闭 Issue。

后续同类验证入口为 `python3 tools/regression.py run --suite mozc-upstream --serial DEVICE_SERIAL --no-build`；仅复验运行合同时使用 `--suite mozc-runtime`。仍须先完成对应主机检查，不能直接安装或运行 instrumentation。严格 16KB 测试的依赖隔离属于本次专用构建说明，不应偷偷改变普通 APK 的功能范围。

## 2026-11-11：#51 官方源码构建 ONNX Runtime Extensions 接入

- 在 GitHub 创建的 `51-maintenance-build-onnx-runtime-extensions-with-16-kb-page-compatibility` 分支接入 IPA_Engine `ranking@dd6f7fb` 的固定 AAR，基础提交为 `a2e3bc8`。Extensions 官方源码固定为 v0.13.0／`9d5638b0b1f28ed2ca9ef589d5ec3ea86f859432`；只启用现有分词图所需的 SentencePiece 扩展，ONNX Runtime 1.23.2 主库、完整 E5 权重、分词图与校准向量保持不变。固定产物、许可及旧来源归档见 [Extensions 接入说明](onnx-extensions-upstream.md)。本记录是当前应用接入后的专项，不把独立构建仓库此前的 12 项通过结果当作本轮结果。
- 主机专项 **13 项工具测试、34 项 JVM 全部通过**。JVM 包括候选排序 4、查询策略 6、英文上下文边界 3、英文上下文 2、混排分段 12、分段消费 3、引擎运行状态 4，0 失败／错误／跳过。debug 与 AndroidTest 构建、套件登记、引擎资源哈希和 E5 重组校验通过。Lint 通过，保留 **296 条警告**、**129 项既有基线错误过滤**及 **7 项不再匹配的旧基线条目**，未修改基线。
- 两种 ABI 的四份 Extensions 原生库及 AAR 内容通过固定校验器检查，核对实际产物哈希、16KB LOAD／RELRO、JNI 导出及系统动态依赖。实际 debug APK 中 **19 个**原生条目、测试 APK 中 **1 个** ELF 全部通过 16KB 检查；两份 APK 均通过 `zipalign -c -P 16 4`。编译后清单确认 `pageSizeCompat=disabled`。本次保留所有正常原生依赖，没有沿用 #50 严格测试中排除旧 Extensions 的临时设置。
- 在专用 **Android 16／API 36／x86_64** 模拟器执行 `onnx-extensions`，报告 `8ad2add8-8cf5-458c-9c82-e3e458c1fd90`：六类 **38/38 通过、0 失败、0 跳过**，`success=true`、`restored=true`。测试进程报告真实页大小 **16384 字节**和实际架构 `x86_64`，不使用兼容模式运行作为通过依据。
- 本仓库新增的八项永久运行用例通过，包含真实 JNI 注册、分词与 E5 分数对照、取消与缓存恢复、空／长上下文、不可用服务的候选回退、受控部署与模型失败后的恢复。**17 组 token 全部与旧包基线一致**；**22 个 E5 分数**均在 `0.0001` 绝对误差阈值内，本轮采集的最大绝对差为 **`3.78955841706663e-09`**。既有语义集成、原生中英日混排、Engine Management 来源展示及版本／配置合同一并通过。
- 核对 **1227 项 app／tools／Gradle 构建输入**与当前工作树一致；隔离的严格测试副本只在应用清单增加 `pageSizeCompat=disabled`，没有修改正常依赖或语义产品逻辑。分词、分数与环境证据来自本轮固定合成输入，未采集用户输入或私人配置。
- 全程通过 `tools/regression.py run` 完成原软件与私有数据备份、恢复和校验；备份已删除，结束后的待恢复列表为空，专用模拟器及独立 ADB 已关闭。没有额外执行可选往返演练，`roundtrip_verified=false` 保留原义。自动回归未操作日用手机，也未运行 4KB、全量设备回归或 ARM64 真机专项；其他 API／ABI、正式签名 release 及广泛编辑器／语料仍未据此标为通过。
- 专项结束后，按维护者本次授权保留数据持续更新独立包 `com.example.ipa_board.preview`，版本为 `0.0.4-dev-issue51-preview`。安装前核对新旧证书相同，安装后 APK SHA-256 为 `29180a27e47830d97f1c46709241be77ea1f931e8102acc0cf274950fc66ec1b`，与本次产物一致；预览版 UID、原版安装元数据及默认输入法均保持不变。没有卸载、清数据、主动启动应用或切换输入法。预览包内 19 个原生条目逐项与严格测试包哈希一致，16KB ZIP 对齐通过，清单恢复正常配置；独立包名等预览配置仅存在于被忽略的构建副本。此项持久更新不替代上述受保护回归，ARM64 真机运行与体验留待维护者手工实测。改动尚未提交，未关闭 Issue。

## 2026-11-11 官方源码 Rime／OpenCC 接入（#49）

基于 `51072bf` 的 #49 未提交工作树，使用 IPA_Engine `chinese` 固定提交 `073aabe899fdcbdd195e2e9199fb25c43a574f47` 的 librime 1.17.0／OpenCC 1.4.2 AAR、24 份官方兼容资源及配套 notices。完整 native build ID 为 `08a2c62169dfdbea884ac4a3210ead026d1552a43149e5d196f8584e36ab7665`。移除 Trime 组合二进制、JNA、旧 Kotlin 函数表与独立 C++／Boost 候选桥接；原始构建说明与旧 A/B 报告解析入口归档。新部署代际保留旧私有目录，不初始化用户配置。

- 主机：Linux 上 **80 项工具测试**、**48 项相关 JVM 测试**通过；新增 Rime 验证覆盖真实 ELF 布局／导出检查、构建身份、配套 Java 接口、资源与通知、旧 JNA／库残留。审阅后增加 debug source set 残留反例，相关 6 项补跑通过。套件登记、144 项引擎资源哈希及语义模型重组通过；debug／AndroidTest 构建和 lint 成功。Lint 报告 296 项警告、129 项既有错误由原基线过滤，另 7 项原基线已不再匹配；本轮未改写基线。工具测试依赖 POSIX，最终结果以 Linux 执行为准。
- 严格 16KB：专用 API 36／x86_64 只读模拟器，运行时实际页大小 `16384`，native identity 与随包记录一致；严格测试副本的编译清单禁用页大小兼容模式。正式包全部 **15 个原生条目**及测试包 1 个原生测试资源完成 ELF LOAD／RELRO 检查，两包均通过 `zipalign -c -P 16 4`；未排除其他引擎以规避验证。
- 保护入口执行 `rime-upstream`，报告 `9723edc5-c886-43f5-8b56-fa7cfe7efb94`：**17 类 105/105 通过**，零失败、零跳过。包括 15 项真实 JNI／资源合同、3 项迁移与缓存修复、现有批量候选、朙月／地球拼音与声调、注音、简繁、部分消费和原文后缀、无学习、失效句柄、Unicode／参数错误、故障隔离、多语言混排、替代文字、配置／页面绑定及 Engine Management 版本展示和离线回退。
- 迁移样例仅使用测试自有旧目录及合成配置，核对拼音方案／替代声调、Shortcut、页面绑定、未知未来配置、旧引擎文件逐项不变。缺少方案仍保留原文、拒绝过期结果且其他方案可用；缺失／空 OpenCC 文件或损坏注册配置不能被旧 `.ready` 掩盖。没有读取真实用户输入、剪贴板或其他应用文本。
- `success=true`、`restored=true`；原 APK 与私有数据恢复并校验后删除备份，最终待恢复列表为空，专用模拟器及其独立 ADB 服务已关闭。由于旧计时报表入口归档涉及回归脚本，另通过 `rime-migration --verify-roundtrip` 补做往返演练：报告 `85a57564-8ae9-418b-9d1e-8495f0e9e914`，合成 APK／CE+DE 数据备份恢复往返验证成功，迁移 3/3 再次通过，`roundtrip_verified=true`、`restored=true`，内外层备份均删除。未重复完整引擎专项、全量设备回归或 Android 4KB 页验证。ARM64 完成静态双 ABI 检查，其真机运行和体验由维护者实测；其他 API、release/AAB 和完整编辑器矩阵未验证。
- 核对 **568 项有效构建输入**与工作树一致，仅严格测试清单有预期差异。按本次授权保留数据持续更新独立包 `com.example.ipa_board.preview`，版本 `0.0.4-dev-issue49-preview`。新旧签名一致，预览包 15 个原生条目逐项匹配已测包，24 份 Rime 资源逐字节匹配固定来源，旧库及旧专项通知不再打包；正常清单和 16KB ZIP 对齐通过。安装后 APK SHA-256 为 `824ce53f819b208863b4937f93df3e781f01e7a389ad2f237ad79c60dd196401`，预览版 UID、原版安装元数据及默认输入法保持不变。未卸载、清数据、主动启动应用或切换输入法。以上为实测前的预览交付记录；维护者确认与合并结果见下一条。

- 收尾验收：维护者对 `0.0.4-dev-issue49-preview` 实测后报告“使用上没有任何问题”，授权完成 #49 并合并。该反馈作为真实设备人工使用结果记录，不外推为其他 ABI/API、编辑器或 release/AAB 的完整验证矩阵。收尾复核 568 项构建输入与已通过专项的副本逐字节一致，仅补充文档；未重复全量测试。

- 合并结果：实现提交 `c30734e` 经 [PR #60](https://github.com/PantingEYEs/IPA_Board/pull/60) 合入 `0.0.4-dev`，merge commit `7e699e2`。六项验收已核对，维护者实测通过；[Issue #49](https://github.com/PantingEYEs/IPA_Board/issues/49) 已补充完成说明并关闭，开发分支已清理。提交、PR、合并及 Issue 操作均使用 PantingEYEs 身份。

## 2026-11-16 LatinIME 源码构建接入（#52）

基线 `71b19ee`，在 #52 分支将旧 APK 提取库及五个 Java 注册／签名类整体替换为
`IPA_Engine/english@ad79fe388ced2d9944d81a159f72b5ef6a972fce` 的双 ABI AAR。
保留现有 `main_en-US.dict` 的 SHA-256 和字节；完整来源与接口见 [LatinIME 接入说明](latinime-upstream.md)。
新构建的既有独立验证只作为来源记录，本节报告当前 IPA Board 工作区的执行结果。

主机：303 项 JVM、86 项工具测试通过；debug／AndroidTest 编译、套件登记、157 项资源哈希、
完整模型重组、LatinIME 构建身份／源码清单／接口／许可校验通过。独立构建工程的 21 项产物测试也通过。
Lint 通过，296 条警告与既有基线保留，129 项被基线过滤、7 项旧基线不再命中，未更新基线。
新增的一条 `UnusedAttribute` 警告来自 debug-only `pageSizeCompat`：API 36 以下不使用该属性。
原系统 Python 3.9 运行工具测试时因已有归档模块的联合类型注解无法加载；换用 Python 3.12.14 后 86 项通过，
没有改动旧测试或扩大等待时间来处理该环境问题。

两份受测 APK 的全部原生文件（包括 assets 内的 IPA 资源）共 **15+1** 个，全部通过 ELF LOAD／RELRO／
16KB 段布局检查；两份 APK 均通过 `zipalign -c -P 16 -v 4`。LatinIME 双 ABI 的依赖、精确六个 JNI 导出、
Java 字节码与 AAR build ID 另由固定构建验证器核验。debug 变体关闭页大小兼容模式，release 配置未因此改变。
静态双 ABI 结果不外推为两 ABI 的运行验证。

专用只读模拟器使用官方 API 36／ARM64／16KB 镜像；instrumentation 实际记录
`aarch64`、页大小 **16384**，且身份与固定构建匹配。
通过 `tools/regression.py run --suite latinime-upstream --serial emulator-5582 --no-build --verify-roundtrip --keep-going`
执行，报告 `1930bb83-9a4d-4a4a-b597-9174c633139f`：**72 项执行、70 通过、2 失败、0 跳过**。
原生包装 12 项、混输引擎 11 项、开关 3 项、配置 4 项、诊断降级／过期结果 11 项、组合控制器 14 项、
Engine Management 7 项和版本查询 8 项通过。覆盖真实补全／纠错／预测、大小写与撇号、字面混输、独立开关、
只读与无学习、损坏缓存修复、资源失败、UTF-8 补充字符路径、输入／结果边界、owner 上限、关闭及并发，
以及当前打包身份与最新来源的分开展示。预安装备份校验、合成状态恢复往返和最终恢复全部通过，备份已删除。

`EnglishImeIntegrationTest` 的两个用例在任何键盘输入／候选点击前等待受测键盘超时；
生命周期仅记录到 `START_INPUT`／`FINISH_INPUT`，没有确认键盘显示。已有混输用例保留全部输入断言，
设置同步改为共用 `ImeTestImeState`，定位器改用实际按键；新增纯英文用例复用现有隔离键盘夹具，仍有同类失败。
关闭临时 AVD 的模拟硬件键盘、重新启动后仅补跑 `english-ime`：报告
`9ec524fe-1c15-4397-9bae-722b75d55ffb`，**2 项执行、0 通过、2 失败**，仍为显示前超时。
该轮同样恢复并校验原 APK／私有数据，备份已删除；没有重跑已通过的 70 项。
**两轮均不能标记整套通过，也不能将该现象归因于引擎或已确认的环境原因。**
维护者决定保留失败记录，本次完成引擎接入，键盘显示问题另行调查；实际 IME 点击链路保留为验收缺口。

未执行 x86_64／4KB 运行、其他 API、广泛宿主编辑器、正式签名 release／AAB 或日用手机回归；
未声称性能提升、原始窗口问题已修复或整体许可迁移完成。最终检查无待恢复备份，停止并清理本次临时 AVD 和镜像。

- 收尾验收：维护者于 2026-11-16 报告“使用中未发现异常”，授权提交、PR 合并及分支清理。该反馈作为人工使用验收记录，不代替两项仍失败的自动键盘显示用例，也不外推为其他 API／ABI、编辑器或正式 release／AAB 已验证。收尾只补充文档并复核固定资源与无待恢复备份，未重复已通过的设备专项。

- 合并结果：实现提交 `4ca12b7` 经 [PR #61](https://github.com/PantingEYEs/IPA_Board/pull/61) 合入 `0.0.4-dev`，merge commit `192f0bd`。#52 已关闭，远程及本地开发分支已清理；操作使用 PantingEYEs 身份。合并后仅补充 Changelog 与交付状态，未重跑或改写上述自动化结果。
