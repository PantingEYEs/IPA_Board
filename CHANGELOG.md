# 更新日志

## 0.0.4（开发中，未发布）

Android `versionName = 0.0.4-dev`、`versionCode = 4`；范围见 [开发计划](docs/0.0.4-development-plan.md)。

- [PR #93](https://github.com/PantingEYEs/IPA_Board/pull/93) 将蓝牙触控板合入 [#74](https://github.com/PantingEYEs/IPA_Board/issues/74) 开发分支（`5809477`），关闭 [#76](https://github.com/PantingEYEs/IPA_Board/issues/76)。本次 `0.0.4-dev` 仅记录进度，触控板随 #74 后续合入。
- 在 **Remote** 选中蓝牙设备并开启 Split 留白手势后，可从键盘中央或两侧留白单指移动、轻点左击，双指轻点右击、上下滑动滚动。支持长按或双击后拖拽，抬手松开。**Bluetooth Mouse** 可调节指针速度、滚轮步长（默认 12 dp）和滚动方向。触控板独立于 **Send immediately**。

- [PR #88](https://github.com/PantingEYEs/IPA_Board/pull/88) 修复地球拼音在混合输入中因斜杠丢失中文候选的问题。ASCII 标点不再指定声调，单引号仍可分隔音节。可直接输入 `ˉˊˇˋ˙`，或在展开候选页的 **Filters** 中选择末音节声调。Rime 连接完成后，已打开的菜单会自动更新。
- **Filters** 按当前键盘页明确绑定并启用的功能显示。中文可叠加简繁、首个汉字的笔顺、部首、总笔画和声调筛选，日文可筛平假名、片假名及含汉字候选，英文可筛精确匹配、补全及纠错。替代文字随原候选追加。API 35 ARM64 模拟器专项 63/63 通过，[#70](https://github.com/PantingEYEs/IPA_Board/issues/70) 保持开放，继续实机试用。

- [PR #87](https://github.com/PantingEYEs/IPA_Board/pull/87) 修复一次性 Shift 使回车跳过输入框指定动作并保持大写的问题。现在普通回车按输入框要求执行前往、搜索或换行，成功后解除一次性 Shift。大写锁定和显式快捷键保持原有行为。API 35 ARM64 模拟器专项 48/48 通过，已关闭 [#68](https://github.com/PantingEYEs/IPA_Board/issues/68)。

- [PR #86](https://github.com/PantingEYEs/IPA_Board/pull/86) 在设置首页新增 **About**。可查看已安装的应用版本，对照 IPA Engine 和词典的内置版本与已安装版本，按项目离线查阅来源及许可声明。**PantingEYEs** 打开作者主页，**Feedback** 打开发布页。API 35 ARM64 模拟器专项 4/4 通过。[#55](https://github.com/PantingEYEs/IPA_Board/issues/55) 保持开放，待其他开发工作完成后，在发布前复核许可文案、随包资源及外部链接。

- [PR #85](https://github.com/PantingEYEs/IPA_Board/pull/85) 在设置首页增加 Android 后台限制提示和系统应用详情入口。检测到三星国行智能管理器时，提示在开启“限制应用程序和主屏幕”的情况下尝试将 IPA Board 添加到省电主屏幕，再重新选择默认输入法。国行测试机在此操作后已跨过熄屏和后续省电策略检查，持续观察超过两小时。[#78](https://github.com/PantingEYEs/IPA_Board/issues/78) 继续跟踪重启和长期效果，详见[调查记录](docs/diagnostics.md)。
- 回归工具现在能识别清单缺失或损坏的快照目录，阻止在同一备份目录中启动新回归。API 35 ARM64 模拟器设置页专项 9/9 通过，已校验恢复并删除模拟器备份。

- [PR #84](https://github.com/PantingEYEs/IPA_Board/pull/84) 新增状态区双击拖拽，临时调整本次会话的键盘高度（合并提交 `846a212`）。第二次按住时上拖增高、下拖降低。双击后松手或关闭键盘再打开可恢复设置高度。单击仍执行原有操作，等系统确认单击后触发。320 项 JVM 测试、88 项工具测试和 Lint 通过。API 35 ARM64 模拟器专项 5/5 通过，应用状态已恢复并删除备份。[#71](https://github.com/PantingEYEs/IPA_Board/issues/71) 已关闭。

- [PR #83](https://github.com/PantingEYEs/IPA_Board/pull/83) 将浏览器配置与蓝牙键盘整合到 **Remote**（合并提交 `358b15b`）。Wi-Fi 共享提供地址复制，优先使用端口 54753，浏览器可在同一私有 Wi-Fi 内直接连接。只有一个目标时默认开启 **Send immediately**，多个目标时从列表选择接收端并按回车发送草稿。修复蓝牙首次连接时即时输入未生效的问题。
- Wi-Fi 将 Unicode 文本直接送入网页中鼠标选中的字段，退格、删除及光标键与蓝牙共用按键编码。切换字段时丢弃前一字段尚未处理的输入，移除独立的 8 秒发送限制。320 项 JVM 测试、离线构建、Lint、Chrome 回环和 44 项受保护的 API 35 ARM64 模拟器专项通过，应用状态已恢复并删除备份。最终实机 Wi-Fi 复验及系统级 Wi-Fi 输入仍由 [#75](https://github.com/PantingEYEs/IPA_Board/issues/75) 跟进，整体进度见 [#4](https://github.com/PantingEYEs/IPA_Board/issues/4)。

- [PR #81](https://github.com/PantingEYEs/IPA_Board/pull/81) 修复 Mozc 长音输入（合并提交 `d3abf54`）。混合分段开启或关闭时，均可用现有 ASCII 连字符输入 `ko-hi-` 并选词上屏 `コーヒー`。53 项 API 35 ARM64 模拟器专项通过，维护者验收通过，[#66](https://github.com/PantingEYEs/IPA_Board/issues/66) 已关闭。

- [PR #80](https://github.com/PantingEYEs/IPA_Board/pull/80) 新增 **LAN Layout Editor** 原型（合并提交 `d279e5a`）。在 IPA Board 设置中开启临时共享后，电脑或 iPad 可在同一受信任的私有 Wi-Fi 内使用浏览器编辑 Popup item 的坐标、尺寸与对齐，保存到对应键盘页。会话使用配对码和未加密的 HTTP。
- Debug 构建、lint 和 316 项 JVM 测试通过。已用 Chrome 经本机回环验证配对、编辑和保存请求。手机到电脑或 iPad 的实机联网及配置写回仍待验证，Wi-Fi 远程按键传输延后处理，[#75](https://github.com/PantingEYEs/IPA_Board/issues/75) 保持开放。

- [PR #79](https://github.com/PantingEYEs/IPA_Board/pull/79) 新增默认输入法切换诊断（合并提交 `05cb96b`）。开启 **Debug diagnostics** 后记录输入法生命周期、系统选中的输入法类别、IPA Board 启用状态和时间。电脑可通过只读 ADB 采样状态变化，断线重连后继续记录。只读模式无需安装诊断包或占用回归备份锁，详见[诊断说明](docs/diagnostics.md#默认输入法切换调查78)。
- 314 项 JVM 测试、88 项工具测试和 lint 通过。国行三星实机已验证应用日志和独立采样。当前观察中出现过 IPA Board 进程退出和重启，系统仍选中 IPA Board。三星键盘重新接管的触发条件尚待捕捉，[#78](https://github.com/PantingEYEs/IPA_Board/issues/78) 保持开放。

- [PR #77](https://github.com/PantingEYEs/IPA_Board/pull/77) 为键盘页的 **Split** 设置加入默认关闭的 **Allow gestures in blank areas**（合并提交 `376c29a`）。Split 生效后，开启此项可将从中央间隙、裁切空位或 Background 0 两侧开始的手势交给已接入的功能。Pointer Location 仍由自身开关控制，从留白滑进按键不会误触。此版本提供手势入口，远程鼠标操作由 [#76](https://github.com/PantingEYEs/IPA_Board/issues/76) 跟进。
- API 35 ARM64 模拟器的 Split 专项 47/47 通过，包含设置保存、两侧留白、触摸轨迹及正常按键。测试机的软件与私有数据已恢复并校验，备份已删除。此改动待实机验证，[#34](https://github.com/PantingEYEs/IPA_Board/issues/34) 与 [#74](https://github.com/PantingEYEs/IPA_Board/issues/74) 保持开放。

- 宽屏 **Split** 键盘经 [PR #73](https://github.com/PantingEYEs/IPA_Board/pull/73) 合入 `0.0.4-dev`（2026-12-14，合并提交 `5862355`）。可在 **Keyboard Management → Page Settings → Split** 按页配置，默认关闭，启用阈值默认 600dp。横屏编辑器支持调整背景及最多两个键盘层的对齐、宽度和裁切，键盘层可排序。每个露出的片段独立按原键宽的 1/3 判断，隐藏后的空位由同侧剩余键分摊。配置随键盘页和页组导入导出。
- 修复 Split 留白处起手时 **Pointer Location** 停在起点的问题。现在从留白滑进键区会绘制完整轨迹，抬手后十字线消失，途中经过的键不会误触。维护者已确认初版 Split 实机测试通过。修复后的 API 35 ARM64 模拟器专项 46/46 通过，软件与私有数据已恢复并校验，备份已删除。Pointer Location 修复待实机复验，[Issue #34](https://github.com/PantingEYEs/IPA_Board/issues/34) 保持开放。

- LatinIME 源码构建接入已通过 [PR #61](https://github.com/PantingEYEs/IPA_Board/pull/61) 合入 `0.0.4-dev`（2026-11-16，merge commit `192f0bd`），实现提交 `4ca12b7`；维护者实测报告使用中未发现异常，已关闭 [#52](https://github.com/PantingEYEs/IPA_Board/issues/52) 并清理开发分支。双 ABI 使用 `IPA_Engine/english@ad79fe3` 的固定源码构建 AAR，HeliBoard 4.1 修订为 `9f5bb635c2e8`；移除两份旧 APK 提取库和五个旧 Java 注册／签名类。

- 新 JNI 只提供身份、只读打开、查询、概率与关闭接口；初始化核对完整 build ID，词典打开前校验完整哈希，损坏缓存从随包原始字节修复后原子发布。严格解码自有 LATN v1 结果包，保留补全／纠错／预测独立开关、排序、上下文、混输、过期结果拒绝、原文回退和无学习行为。现成 `main_en-US.dict` 不重新编译、不更换；Engine Management 区分实际打包身份与最新来源元数据，详见 [LatinIME 接入说明](docs/latinime-upstream.md)。

- 验证：303 项 JVM、86 项工具测试及独立构建的 21 项产物测试通过；debug／AndroidTest 编译、157 项资源哈希、模型重组、套件校验及 Lint 通过（296 条警告，既有基线未改）。应用及测试 APK 的 **15+1** 个原生文件通过 ELF LOAD／RELRO／16KB 检查，两包 ZIP 对齐通过。API 36／ARM64／真实 16KB 专项 **72 项执行、70 通过、2 失败、0 跳过**；两项真实 IME 用例均在键盘显示前超时，关闭模拟硬件键盘后仅补跑该类仍为 **0/2**。按维护者决定保留失败并另行调查，不宣称整套通过；两轮软件／私有数据恢复均校验成功并删除备份，首轮恢复往返通过，临时 AVD 与镜像已清理。详情见 [测试记录](docs/testing.md#2026-11-16-latinime-源码构建接入52)。

- 指定的 Rime/OpenCC、Mozc、Extensions 与 LatinIME 源码构建接入现均已完成，继续随包发布；ONNX Runtime 主库仍使用官方 AAR。源码选择、构建输入、原始通知及词典来源独立保留；英文词典许可和项目新协议继续由 #54 核验，不因 #52 完成宣称整体协议迁移。未重跑全量回归、x86_64／4KB 运行、其他 API、广泛宿主或签名 release／AAB，未声称性能提升。

- 更新 [0.0.4 开发计划](docs/0.0.4-development-plan.md)、README 与文档索引，合并当前功能与源码构建接入进度；取消第三方引擎及配套资源移出 APK、下载后使用的安排，改为自主源码构建后继续随包发布。Rime/OpenCC、Mozc 与 Extensions 已完成接入，LatinIME 构建及整体许可核验仍待完成；ONNX Runtime 主库维持官方 AAR，现成英文词表、E5 模型及 IPA 内置／独立更新保留。此调整取代较早的资源下载拆分计划。

- 官方源码构建 Rime／OpenCC 已通过 [PR #60](https://github.com/PantingEYEs/IPA_Board/pull/60) 合入 `0.0.4-dev`（2026-11-11，merge commit `7e699e2`），[#49](https://github.com/PantingEYEs/IPA_Board/issues/49) 六项验收完成并关闭。使用 `IPA_Engine/chinese@073aabe` 的 librime 1.17.0／OpenCC 1.4.2 和 24 份官方兼容资源；维护者实测预览版后报告使用无问题。

- 移除 Trime 组合二进制、JNA、旧函数表及独立 C++／Boost 候选桥接，以同一构建内的 JNI 保留批量候选、精确前缀消费、朙月／地球拼音、声调、注音、简繁、替代文字、无学习和多语言混排行为。运行时核对 ABI、候选包和完整构建身份；按构建身份部署新资源，保留旧私有目录和用户配置。Engine Management 区分官方运行库、兼容数据与集成构建；旧来源说明和计时报表入口归档。第三方原始许可继续保留，#52、#53、#54 及整体协议迁移仍待完成，详见 [Rime/OpenCC 接入说明](docs/rime-upstream.md)。

- 验证：80 项工具、48 项相关 JVM、编译、既有基线下的 lint、资源校验通过；严格 API 36／x86_64／16KB 设备专项 **105/105** 通过，另补做迁移 **3/3** 与软件／私有数据备份恢复往返验证。应用及测试包共 **15+1 个原生条目**、两份 APK 的 16KB ELF／ZIP 检查通过，原状态恢复校验后删除备份。预览版保留数据更新并经维护者验收。未重跑全量或 4KB；人工反馈不作为自动 ARM64、其他 API、完整编辑器矩阵或 release／AAB 验证，详见[测试记录](docs/testing.md#2026-11-11-官方源码-rimeopencc-接入49)。

- 官方源码构建 ONNX Runtime Extensions 已通过 [PR #59](https://github.com/PantingEYEs/IPA_Board/pull/59) 合入 `0.0.4-dev`（2026-11-11，merge commit `de4d167`），[#51](https://github.com/PantingEYEs/IPA_Board/issues/51) 已核对六项验收并关闭。按维护者决定，运行验收范围调整为严格 16KB，原普通页／4KB 验收条款已明确移除，不记作本轮验证通过。

- 两种 ABI 的旧 Maven Extensions AAR 替换为 `IPA_Engine/ranking@dd6f7fb` 的固定产物，基于官方 v0.13.0／`9d5638b0b1f2` 源码构建现有分词图所需的 SentencePiece 扩展。ONNX Runtime 1.23.2、E5 模型、分词图和校准数据保持不变；E5 仍默认关闭，保留取消、过期结果拒绝与普通候选回退，没有增加排序算法或宣称效果提升。Engine Management 显示实际 Extensions 构建信息；来源锁、许可及离线校验同步更新，旧 AAR 移除、旧来源资料归档。详见 [Extensions 接入说明](docs/onnx-extensions-upstream.md)。

- 验证：13 项工具测试、34 项专项 JVM、debug／AndroidTest 编译、144 项资源哈希及模型重组检查通过；Lint 在未修改的既有基线下通过。API 36／x86_64／真实 16384 字节页、关闭兼容模式的专项 **38/38 通过**，覆盖实际分词、E5、多语言混排、失败回退及引擎管理；17 组 token 与旧基线一致，22 个语义分数在规定误差内。软件与私有数据恢复校验完成，备份已删除。完整 debug APK 的 19 个原生条目及测试包 1 个 ELF 全部通过 16KB LOAD／RELRO 检查，两份 APK 打包检查通过，未排除任何原生依赖；当前产物的已知 ELF 段对齐问题已清除。预览包的原生内容与受测包一致，已保留数据更新。未重跑全量或 4KB 回归，ARM64 实际运行、其他 API 与正式 release／AAB 仍未独立验证，详见[测试记录](docs/testing.md#2026-11-1151-官方源码构建-onnx-runtime-extensions-接入)。

- 官方源码构建 Mozc 已通过 [PR #58](https://github.com/PantingEYEs/IPA_Board/pull/58) 合入 `0.0.4-dev`（2026-11-11，merge commit `cc025d4`），[#50](https://github.com/PantingEYEs/IPA_Board/issues/50) 六项验收标准已核对完成并关闭。两种 ABI 的旧 APK 提取库与词典替换为 `IPA_Engine/japanese@76a6129` 的配套产物，Google Mozc 固定源码为 `a4541df29db44`、OSS 数据版本为 `24.11.oss`；Engine Management 同步显示实际打包来源，并查询官方源码修订。

- Mozc 词典按 SHA-256 分代部署，验证大小与哈希后原子发布，加载时核对实际数据版本；旧私有目录不再使用，但保留用于回退。新版零输入联想补充临时请求参数，继续保持无学习会话、分段消费、混排与原文回退。当前许可和资源锁已替换，旧来源归档；详见 [Mozc 接入说明](docs/mozc-upstream.md)。

- 验证：35 项专项 JVM 测试通过；API 35／x86_64／4KB 环境共 47 项不同设备用例最终通过（首轮 46/47，修正测试环境判断后受影响类 10/10），API 36／x86_64／严格 16KB 专项 10/10 通过。三轮均完成软件与私有数据恢复校验并删除备份，未重复全量测试。双 ABI 的 ELF 对齐及系统依赖检查通过；严格 16KB 测试临时排除独立任务中的旧 ONNX Extensions，不能据此宣称完整 APK 支持 16KB 或 ARM64 运行已独立验证。正常预览版保留完整依赖并已保留数据更新，详见[测试记录](docs/testing.md#2026-11-1150-官方源码构建-mozc-接入)。

- App 内蓝牙远程键盘首版已通过 [PR #57](https://github.com/PantingEYEs/IPA_Board/pull/57) 合入 `0.0.4-dev`（2026-11-11，merge commit `3beee76`）。设置页新增蓝牙键盘入口，支持选择接收端、查看实际连接状态和手动断开，调用当前系统输入法编辑草稿，可选择点击发送或确认后立即发送；不强制使用 IPA Board 输入法。

- 首版按美国英语物理键位发送 ASCII 文字、控制键和一次性修饰键；不支持的文字整批拒绝并保留草稿。后台、中断或失败时取消未完成发送并尝试释放按键，不自动重发或重连。引擎快照与连接状态独立，IPA Board 在本应用远程输入区域默认进入已有的 `⌁` 模式，不替换已有快照或反复覆盖手动选择。详见[操作与限制说明](docs/bluetooth-remote-keyboard.md)。

- 维护者实测反馈基本功能可用，但体验仍待继续收集和改进，并决定关闭 [#35](https://github.com/PantingEYEs/IPA_Board/issues/35) 的首版任务。[#4](https://github.com/PantingEYEs/IPA_Board/issues/4) 保持开放，继续跟踪服务内连接入口、Wi-Fi、完整字符／剪贴板传输及后续体验问题；不将首版关闭等同于所有接收端键集、异常与生命周期场景均已验证。本次未接入自行编译的 Mozc，现有引擎库与数据保持不变。

- 蓝牙专项验证：34 项新增 JVM 测试通过；API 35／x86_64 模拟器共 40 项不同用例在主轮和专项复验后通过，保留此前失败记录，不合计为单轮 40/40。三轮受保护测试均恢复并校验软件与私有数据，备份已删除；模拟传输不作为真实蓝牙互通证明。编译、套件登记、资源校验及既有基线下的 Lint 通过；收尾只改文档，未重复全量测试，详见[测试记录](docs/testing.md#2026-11-11-35-app-内蓝牙键盘首版)。

- Shortcut 配置导入、默认编辑快捷键及撤销／重做、页组文件夹导入／导出与初始化预设、地球拼音、三态全半角互换及空格确认整理已通过 [PR #48](https://github.com/PantingEYEs/IPA_Board/pull/48) 合入 `0.0.4-dev`（2026-11-10，merge commit `6141c69`）。[#45](https://github.com/PantingEYEs/IPA_Board/issues/45)、[#36](https://github.com/PantingEYEs/IPA_Board/issues/36)、[#33](https://github.com/PantingEYEs/IPA_Board/issues/33) 已补充完成说明并关闭；#33 的配置导出已在 PR #47 实现，本次另行补充配置导入。各阶段验证结果及限制保留于下文，不合计为全量通过。

- 重写全半角互换：改为“关闭→单次→锁定→关闭”，单次仅作用于下一个完整字符，锁定不因上屏或移动光标取消。文字在输入时转换一次，已有预编辑、候选及分段后缀不被后续开关重新转换；关闭→单次时可转换整个选区，第二次只锁定。保留键盘原字形、已有功能绑定和原文粘贴；详见[操作说明](docs/character-width.md)。

- 整理空格确认的内部回执：由实际提交分支报告是否插入空格，消除服务层重复候选判断，保持已有输入行为。新增空格合同与真实按键验证通过；专项 54/55，唯一旧用例在键盘启动阶段超时，恢复校验成功，详见[测试记录](docs/testing.md#2026-11-10-空格确认结果收敛行为保持)。

- 全半角验证：253 项 JVM、61 项工具测试、编译、Lint 与资源校验通过；API 35／x86_64 新增 30 项宽度用例及 9 项键盘端到端用例通过。相关旧界面专项仍有输入法选中状态回退到 Gboard 的偶发启动失败，保留诊断和原断言，不宣称全套通过；备份最终均已恢复验证并删除。未重复全量回归，详见[测试记录](docs/testing.md#2026-11-10-全半角三态与输入时转换)。

- 新增 [#45](https://github.com/PantingEYEs/IPA_Board/issues/45) 地球拼音：Engine Management 的中文转换项可选择朙月／地球拼音并保存，已有默认仍为朙月。地球支持 `- / < \` 四声、可省略声调及单引号分音；`; , .` 替代调号单独启用，默认关闭。切换时保留预编辑原文与光标，拒绝旧查询和旧候选点击。地球与注音共用带调词典，独立于朙月资源与会话；单方案故障不自动切回朙月，不阻断其他方案。操作与边界见[地球拼音说明](docs/terra-pinyin.md)。

- #45 验证：245 项 JVM、61 项工具测试、编译、Lint、95 项资源哈希及 E5 重组校验通过。API 35／x86_64 模拟器专项首轮 75/76 通过；修正旧替代文字用例的初始化前提后，仅复验该类 4/4 通过，76 项不同用例均已验证。两轮软件与私有数据恢复校验成功并删除备份；维护者确认预览版实测功能正常。未重复全量设备测试，其他 API／ABI 的自动回归与签名 release 未验证，详见[测试记录](docs/testing.md#2026-11-10-地球拼音45)。

- 新增 [#36](https://github.com/PantingEYEs/IPA_Board/issues/36) 页组文件夹导入／导出：Group Settings 可保存整组页面、外观、顺序和选中页，导入前确认并在重名时创建独立副本。初始化复用相同格式和导入逻辑，预设更新为维护者提供的 Default、IPA、Uncommon 三组共 15 页；升级不覆盖已有配置，已删除的预设不补回。详见[文件夹格式](docs/page-group-transfer.md)。

- 新增 **Shortcut Management → Import configuration**：读取版本化 Shortcut 导出文件并显示类别与数量，确认后整份替换文件包含的 Shift／Ctrl 映射、多功能栏绑定和替代文字规则，缺少类别及其他设置保持不变。严格校验版本、功能标识、数据结构和长度；取消不导入，保存失败尝试恢复原值并区分恢复失败。保留完整文本、规则顺序与重复内容，不执行绑定；详见[导入与导出说明](docs/shortcut-export.md)。

- 内置 [Shortcut 初始化文件](app/src/main/assets/initialization/shortcuts/default.json)，仅设置 Ctrl+Z／Y／X／C／V／A 对应撤销、重做、剪切、复制、粘贴和全选。新安装通过同一导入逻辑应用一次，已有配置及主动删除的默认项不会被重新补回；新增可绑定的撤销与重做动作，宿主不支持时分别回退为 Ctrl+Z／Ctrl+Y，不生成应用内撤销历史。

- 状态菜单开关、可绑定非内联预编辑及 Shortcut 配置导出已通过 [PR #47](https://github.com/PantingEYEs/IPA_Board/pull/47) 合入 `0.0.4-dev`（2026-11-10，merge commit `1d7570a`）。[#46](https://github.com/PantingEYEs/IPA_Board/issues/46) 已修复并关闭；[#37](https://github.com/PantingEYEs/IPA_Board/issues/37) 与 [#17](https://github.com/PantingEYEs/IPA_Board/issues/17) 按维护者决定接受非内联绕行后关闭，不表示原始内联兼容性问题已根治，进一步调查暂缓。

- 新增 [#33](https://github.com/PantingEYEs/IPA_Board/issues/33) Shortcut 配置导出：同页选择 **Export configuration**，将已保存的 Shift／Ctrl 映射、六个多功能栏绑定和替代文字规则保存为一个版本化 JSON 文件，完整保留文字、输入行为、规则顺序及重复项。明确区分成功、取消和失败，导出不改变配置或执行绑定；此条记录 PR #47 的导出阶段，配置导入在后续 PR #48 中加入。见 [格式说明](docs/shortcut-export.md)。

- 内联预编辑在尾部输入时不再重复设置编辑器光标，避免对显式光标设置敏感的宿主提前结束预编辑；中部移动、插入和退格仍保留必要定位。受控编辑器验证覆盖完整拼音、选词和变长字符转换。维护者复测 [#17](https://github.com/PantingEYEs/IPA_Board/issues/17) 的 Notion 问题仍可复现，按其决定暂缓继续修复，保留非内联绕行。

- 新增可自行绑定的 **预编辑模式**：支持按键、长按、滑动、Popup、Shift/Ctrl 快捷键及多功能栏，默认内联且保留已有绑定。非内联时原文与虚拟光标显示在紧贴键盘左侧和上沿、跟随键盘配色的紧凑直角浮窗内，无描边、阴影或间隔，不增加键盘高度；长文本横向滚动，清空或收起键盘时浮窗消失。候选、字面确认及分段选词只提交已确认部分。模式切换先原样确认当前文字，选择在重启后保留。提供 [#37](https://github.com/PantingEYEs/IPA_Board/issues/37) 的可选绕行入口，未宣称 Gemini／One UI 根因已修复，操作与取消边界见 [README](README.md)。

- 修复 [#46](https://github.com/PantingEYEs/IPA_Board/issues/46)：Emoji 分类、颜文字过滤和 Keyboard Pages 页组菜单支持点击状态入口打开、再次点击关闭、随后正常重开。处理真实触摸先触发弹窗外部关闭的分发顺序，避免同一次点击立即重开；保留选择、排序、滚动、Back、功能切换及编辑器预输入状态。新增真实触摸专项，验证范围与当前分支基线见[测试记录](docs/testing.md#2026-11-10-当前分支基线与状态菜单开关46)。

- PR #47 验证：Linux debug／AndroidTest 构建、240 项 JVM、61 项工具测试、资源与套件校验通过；Lint 通过，保留 295 条警告及既有基线。API 35／x86_64 专用模拟器各阶段专项分别通过：菜单 3/3、非内联预编辑 49/49、最终浮窗 3/3、内联兼容性 47/47、Shortcut 导出 22/22；套件存在重叠，不合计为全量通过。软件与私有数据恢复校验成功后删除备份。未重跑全量，原有 13 项基线失败未宣称全部解决；真实文件选择器、其他 API／ABI 及签名 release 未验证，详见[测试记录](docs/testing.md)。

- Shortcut 替代文字（[Issue #39](https://github.com/PantingEYEs/IPA_Board/issues/39)）已通过 [PR #44](https://github.com/PantingEYEs/IPA_Board/pull/44) 合入 `0.0.4-dev`（2026-10-29，merge commit `293d537`）：Shortcut Management 底部新增 **Replacement Text**，可添加、编辑、删除及调整规则顺序，支持同一源文字绑定多个替代文字并保存重复项。例如原候选存在完整 `鞥` 时，按规则在所有原候选后追加 `嗯`，不改写或移除原词，不要求引擎学习。
- 替代规则仅匹配追加前的完整候选，不匹配子串、不递归触发；每条规则按表顺序追加一次，即使原候选或其他追加项已有相同文字仍保留。引擎／语义结果、计算器覆盖与规则变化后重新生成追加项，不累积旧项；配置修改即时刷新正在显示的候选。
- 同文字多范围候选优先继承完整输入候选，无完整输入时继承首个匹配项；保留原生输入消耗范围，分段替代后剩余编码仍待输入。联想沿用插入行为，计算器替代项仍写回预输入继续计算。追加项使用独立身份，重复文字可分别显示和选择。
- 新增版本化 `replacementText` 类别及无损读写接口，为 #33 后续导出保留源／目标全文、顺序和重复条目；本次未增加用户导出／导入入口，也不更改已有 Shift／Ctrl 与多功能栏配置。详见 [Shortcut 替代文字说明](docs/shortcut-replacements.md)。
- 替代文字验证：238 项 JVM、61 项工具测试、debug／AndroidTest 编译、资源及套件校验、Lint 通过（保留 289 条警告及既有 NewApi 基线）。API 35／ARM64 独立模拟器专项 4 类 31/31 通过，覆盖规则编辑与持久化、完整匹配与非递归、重复项独立选择、过期选择拒绝、分段／联想／计算器行为，以及真实注音输入触发与实时修改规则。软件与私有数据恢复校验通过并删除备份，维护者确认实测通过；未运行完整回归、真实 E5 推理专项、其他 API／ABI 或签名 release，详见[测试记录](docs/testing.md)。
- 应用内词汇反查 IPA（[Issue #41](https://github.com/PantingEYEs/IPA_Board/issues/41)）已通过 [PR #43](https://github.com/PantingEYEs/IPA_Board/pull/43) 合入 `0.0.4-dev`（2026-10-29，merge commit `d588c15`）：Engine Management → Manage IPA engine and dictionary → IPA Engine 页面底部新增 **Word to IPA**，输入完整词条后点击 **Lookup**，离线显示活动词典中的多条 IPA，按地区分组并保留 **Derived** 标记，结果可选中复制。
- 反查独立于输入法 IPA 开关，不开启引擎、不访问网络，也不加载引擎 DEX／JNI。只对完整词条做 NFC 精确匹配，不自动转换大小写或繁简、不猜测读音；`学校` 与 `學校` 分别查询。后台读取编译词典，不需要源数据库、客户端编译或磁盘索引；成功切换词典后拒绝旧 generation 结果，失败更新保留原资源，最多显示 500 条并明确标注截断。
- 修复查询页键盘遮挡：明确窗口调整模式并结合系统栏与 IME Insets 缩小滚动视口，键盘弹出时搜索框和结果仍可滚动查看，收起时恢复可用空间。
- 反查及遮挡修复验证：234 项 JVM、61 项工具测试、debug／AndroidTest 编译、资源与套件校验、Lint 通过；289 条警告保留，基线文件未改动，7 项既有记录因 API 保护不再命中。API 35／ARM64 独立模拟器最终专项 3 类 14/14 通过，包含真实键盘可见时的滚动、旧结果隔离、开关独立、真实词典与资源更新合同；软件与私有数据备份恢复往返及最终恢复校验通过，备份已删除。维护者确认功能与遮挡修复实测通过；未执行完整回归、其他 API／ABI、真实远程发布下载或签名 release 验证，详见[测试记录](docs/testing.md)。
- 中日文分段选词（[Issue #38](https://github.com/PantingEYEs/IPA_Board/issues/38)）已通过 [PR #42](https://github.com/PantingEYEs/IPA_Board/pull/42) 合入 `0.0.4-dev`（2026-10-29，merge commit `6724033`）：拼音、注音（简繁）与日文支持选择前缀候选后立即上屏已选段，剩余原始编码继续待输入，同时保留整段候选。候选始终从剩余编码开头转换，暂不提供手动分段边界调整。
- 预输入支持左右光标移动、光标处输入与退格；移到已上屏前缀处退格时保留待输入后缀并重映射范围。宿主拒绝相关编辑接口时不提示、不因方向键主动上屏；仍需实机确认第三方编辑器兼容性。原有 UTF-16 单元退格行为不变。
- Rime 继续使用一次输入的原生批量桥接，将前缀覆盖精确映射至拼音／注音编码；Mozc 使用原生首段读音与输入前缀对应，不按候选文字长度推算消耗范围。范围、来源和选择标识随候选跨进程传递并参与去重，过期／非法选择被拒绝；英文、IPA 和含符号混输本期仍采用整段转换。
- 分段验证：229 项 JVM、61 项工具测试、debug／AndroidTest 编译、资源及套件校验、Lint 通过（289 条警告与既有 NewApi 基线保留）。API 35／ARM64 独立模拟器专项 6 类 49/49 通过，覆盖真实 IME 候选 IPC、前缀删除、范围保留及拒绝接口回退；各轮软件与私有数据恢复校验通过，备份已删除。维护者确认功能试用通过；未执行完整设备回归、其他 API／ABI 或签名 release 验证，详见[测试记录](docs/testing.md)。
- 新增[自适应按键区域开发计划](docs/adaptive-key-regions-development-plan.md)，整理加权广义 Voronoi 区域、按页学习与经验值、共享绘制／命中几何状态、前置依赖和待定边界；仅为后续规划，尚未实装。
- 更新 0.0.4 开发计划、README 与文档索引：明确 Rime/OpenCC、Mozc、ONNX Runtime Extensions 的官方源码构建、HeliBoard 中 LatinIME 授权子集的独立构建、现成 OpenBoard 英文词表与应用内资源下载方案，以及待许可核验后敲定后续协议的发布目标。该次文档更新时尚未完成构建链替换、拆包或许可证迁移；后续进展见本版本较新的记录。
- 剪贴板隐藏期间监听已通过 [PR #32](https://github.com/PantingEYEs/IPA_Board/pull/32) 合入 `0.0.4-dev`（2026-10-27，merge commit `148431e`）。默认开启的开关更名为 **Sync clipboard**，沿用原设置键；服务创建后即监听，隐藏键盘不再注销。保存开关立即生效，关闭后保留键盘可见期间的监听和面板读取；服务销毁时停止监听并忽略排队回调，打开键盘时仍补读当前内容并保留可选耗时日志。
- 此变更通过持续记录减少隐藏键盘期间复制内容遗漏，不会从系统补齐全部历史；无法追回服务未运行期间已被覆盖的内容，也不保证极短间隔复制零遗漏。Samsung Keyboard 的具体记录机制尚未核实，原始“最新内容也缺失”的偶发故障仍待实机调查；[Issue #15](https://github.com/PantingEYEs/IPA_Board/issues/15) 保持开启。
- 本次验证：226 项 JVM、61 项工具测试、debug/测试包编译、测试登记及引擎资源校验通过；Lint 无新增错误，保留 289 条警告及既有 NewApi 基线。API 35/ARM64 独立模拟器剪贴板专项 22/22 通过，软件与私有数据恢复往返及最终恢复校验成功，备份已删除。合成事件覆盖隐藏期间连续两条均保存、打开不重复、开关及销毁后停止读取；未测试 One UI 实际后台投递、原始偶发故障、其他 API/ABI 或签名 release，详见[验证记录](docs/testing.md)。
- Rime 中文候选查询优化已通过 [PR #31](https://github.com/PantingEYEs/IPA_Board/pull/31) 合入 `0.0.4-dev`（2026-10-27，merge commit `e1285e7`）；维护者试用反馈输入更快，并确认关闭 Issue #16。候选仍按各引擎回复分批发布，尚未以受控录屏证明所有场景的突变都已消除。
- 新增原生候选批量桥接，复用现有 Rime 运行时，在每次只输入一遍编码后读取候选文本与输入起止位置，移除逐候选清空、重放和实际选词。保留前序分段和已经产生的前缀输出、完整输入覆盖校验、原始顺序、40 项扫描范围、简繁转换及非法注音声调回退；不引入高亮或提交预览。前置拼音引号按维护者确认，统一使用单次真实输入生成的方向。
- 同一 API 35/ARM64 模拟器运行时、每个输入 20 对预热并交替顺序的完整适配器查询，中位数：`yes` 4.5713→0.6521ms（7.01 倍）、`shide` 6.9768→0.4908ms（14.22 倍）、`soudesu` 9.5147→0.3396ms（28.02 倍）；每对样本验证候选一致。这些结果仅代表所测热查询，不能等同于冷启动、实体设备或屏幕显示提速。
- 新增 `candidate-timing` 与 `rime-batch` 保护套件，输出各阶段、各请求的 CSV/JSONL 和耗时统计，覆盖排队、初始化、引擎查询、IPC、混排与视图处理，并保留测试侧旧重放路径作性能和结果对照。普通应用查询默认不启用计时，不记录私人输入。构建新增 NDK `28.0.13004108`、CMake `3.22.1` 及锁定的 Rime/Boost 头文件；原 Rime 二进制不变，新增桥接支持两个 ABI，ELF load alignment 为 16KB。详见[当时的桥接说明（归档）](docs/archive/rime-trime-integration.md)。
- 按维护者确认，将既有 136 项 `NewApi` 错误登记为 Lint 开发基线。`lintDebug` 通过，289 条其他警告保留；新增 API 越级调用仍会报错并阻断检查。最低安装声明 26、最低适配 API 35 及实际兼容性范围不变。
- 本次验证：222 项 JVM、61 项工具测试、原生依赖哈希和测试登记校验通过；两个 ABI 的 debug 与测试包编译通过，API 35/ARM64 最终专项 26/26 通过。各轮恢复并校验原软件与私有数据后删除备份；前缀处理的早期失败记录保留。维护者已反馈主观体验改善，受控 One UI 录屏、x86_64 设备运行、其他 API 和签名 release 仍未验证。详见[Rime 批量接口验证记录](docs/testing.md#2026-10-27-rime-原生批量候选与配对测速16)。
- Clipboard Management 的 Save Settings 按钮改用与管理页一致的灰色样式。
- 剪贴板启动补读、耗时日志及历史编辑/多选导出已通过 [PR #30](https://github.com/PantingEYEs/IPA_Board/pull/30) 合入 `0.0.4-dev`（2026-10-27，merge commit `65056ae`）。本次使用 `Refs #15` 关联调查；间歇性失灵的真实根因及实机效果仍待观察，Issue #15 保持开放。
- Clipboard Management 底部新增历史卡片区，与输入法共用两列卡片、等高预览和钉选样式。点击可编辑完整文本，保留原时间与标记；右下角菜单复用颜文字管理页的展开/收起逻辑，提供多选、全选和 JSON 导出。导出沿用内部存储格式并保留所选项的完整文本及元数据；管理页和输入法仓库刷新共享历史，避免编辑被旧缓存覆盖。
- Clipboard Management 新增默认开启的 **Sync clipboard when keyboard opens**，每次键盘显示主动补读当前系统剪贴板，不再仅等待复制事件或打开面板；开关独立于 Quick Paste，关闭后保留原有同步路径。Debug diagnostics 开启时记录每次启动同步的单调时钟耗时，不记录剪贴板内容。此变更优先处理 #15 的启动补读假设，不代表其间歇性故障根因已确认。
- 剪贴板变更验证：最终 217 项 JVM、49 项工具测试通过，debug/测试包编译及资源校验通过；API 35/ARM64 启动同步专项 20/20、最终历史管理专项 13/13 通过，各轮软件与私有数据恢复校验成功并删除备份。保留长列表测试因未等待惯性滚动结束而失败的记录，修正测试同步后通过；导出使用内存流验证，系统文档选择器保存及实体 One UI 故障仍待人工确认。该次 lint 有 136 项 `NewApi` 错误及 289 条警告，当时检查基准未改变。详见[启动同步记录](docs/testing.md#2026-10-27-剪贴板启动同步开关15-调查路径)及[管理页记录](docs/testing.md#2026-10-27-clipboard-management-卡片编辑与多选导出)。
- 连续光标控制（#10）及 Classic 长按队列扩展已通过 [PR #29](https://github.com/PantingEYEs/IPA_Board/pull/29) 合入 `0.0.4-dev`（2026-10-27，merge commit `fdc87ab`）；维护者验收通过，Issue #10 已关闭。
- 新增四方向 Continuous Cursor 功能，与单步方向键分别绑定；复用原方向键执行及 Continuous Delete 的长按重复机制，支持 Classic、Popup 和多功能栏。持续功能主键未另设长按内容时可直接按住重复，独立配置优先；保留默认布局及 UTF-16 退格行为。
- Classic 长按支持混合文本和功能的队列，提供次级弹窗新增、删除、编辑与默认项选择，并兼容旧布局。普通预览和完整队列共用 Popup 绘制，左右选择在两端停住、不再循环；Classic 与自定义 Popup 配置分别保留。长按后的取消只依据相对激活触点下移超过 32dp，移除基于按键底部的判断，持续功能生命周期保持原有实现。
- 自动生成的 item 直径为浮窗高度的 62.5%，左右相接；浮窗高度不变，两端各留出“浮窗高度与 item 高度之差的一半”。横向选择以 item 队列为边界，两端留白不计入；超出屏幕仍保持原位裁剪，不自动平移或缩小。
- 验证：队列实现通过 212 项 JVM、49 项工具测试及 debug/测试包编译；API 35/ARM64 专项按类汇总 54 项通过（预览测试位置修正后补跑 11/11）。早期持续光标专项的过时预置断言已按维护者确认更新，配置类补跑 11/11 通过；原始失败记录保留。各轮恢复校验成功并删除备份。最终 item 尺寸及留白由维护者人工验收，按要求未重跑自动测试；该阶段执行的 lint 被 136 项 `NewApi` 错误阻断。详见[队列验证记录](docs/testing.md#2026-10-27-classic-长按混合队列与共享预览)及[持续光标验证记录](docs/testing.md#2026-10-25-连续光标控制10)。

## 0.0.3

Android `versionName = 0.0.3`、`versionCode = 3`。已签名候选发布包由维护者构建并确认验证通过。发布摘要见 [Release Notes](docs/releases/RELEASE_NOTES_0.0.3.md)，开发周期目标与剩余范围见 [归档计划](docs/archive/0.0.3-development-plan.md)。

### 新增与改进

- 新增 IPA 初始化键盘，刷新 QWERTY、注音、假名、韩文、西里尔字母、阿拉伯字母键盘及颜文字配置。IPA 页包含 Popup 绑定，并默认只开启 IPA 引擎；更新已有安装不重新初始化或覆盖用户配置，可通过 JSON 导入所需预置。
- 将 `minSdk` 从 35 降至 26，以便通过安装阶段并收集运行故障；最低适配 API 仍为 35。API 26 与鸿蒙实机运行未验证，不能将此声明理解为低版本运行兼容承诺。
- 按页引擎状态绑定（#22）已通过 [PR #26](https://github.com/PantingEYEs/IPA_Board/pull/26) 合入 `0.0.3-dev`（2026-10-24，merge commit `5c6ee29`）：Keyboard Management → Page Settings 新增 Choose Engines，以 Engine Management 相同名称和功能粒度保存完整开关配置。进入绑定页时应用，可开启原先关闭的功能；未绑定页保持当前状态，空选择明确全部关闭，同页重绘不覆盖手动调整。支持 Save/Cancel 和 Clear Binding，绑定随页面重命名、跨组使用及 JSON 导入/导出保留。
- Remote Keyboard Mode 期间暂停页绑定，不替换恢复快照或覆盖手动开关；退出时先恢复原配置，再应用当前绑定页，未绑定则保留恢复结果。页级开关变更保留预输入并拒绝旧引擎回复，全部候选引擎关闭时仍可字面提交；存储失败提供提示并尽力回滚。
- 计算器括号与科学计算扩展（#18）已通过 [PR #25](https://github.com/PantingEYEs/IPA_Board/pull/25) 合入 `0.0.3-dev`（2026-10-24，merge commit `5b2fd2c`）：`()`、`[]`、`{}` 采用相同分组规则并支持混合嵌套，`(1+2)/3` 正确得到 `1`；无效算式清理旧计算候选，保留字面输入。
- 计算器新增二次及嵌套根式、最简根式候选、分母有理化、`e/π/φ/i` 和复数四则；支持 `^`、`pow()`、后缀 `%`/`!`、`perm()`、`comb()`、强制指定底数的 `log(x,b)`。一般提供小数与精确式，含 φ 时另保留符号常数形式；相同文本仍可独立选择，虚部系数统一加括号并将 i 放在末尾，选中后可继续运算。
- 新增 `sin/cos/tan/asin/acos/atan` 与 `°` 角度输入；角度或 tan 斜率结果提供角度、弧度、斜率各自的小数/精确式六项，反推角度取主值。无定义的换算项显示不可替换预输入的 `Undefined`，sin/cos 等消去角度后恢复普通数值候选。
- 新增仅接受和输出实数的 `rand(a,b)`：端点顺序不限，参数可空，默认 `[0,1)`，单个参数与零构成区间，相同端点直接返回；窄区间自动增加精度以避免舍入越界。同一预输入的异步候选刷新不重新抽取，编辑、关闭计算或结束会话后清空样本；含 rand 的算式仅提供一个实数结果，样本不持久化。
- 可编辑多功能栏（#9）已通过 [PR #24](https://github.com/PantingEYEs/IPA_Board/pull/24) 合入 `0.0.3-dev`（2026-10-24，merge commit `2930370`）：Shortcut Management 新增与输入法共用布局的交互预览，允许将六个固定入口分别绑定为现有功能或文本；保留 status、候选栏与入口位置。设置即时持久化，预览点击仅编辑；运行时更新保留预输入及界面状态，Continuous Delete 沿用按住重复删除，松手、取消或移出时停止。
- 浮窗多功能操作（#20）已通过 [PR #21](https://github.com/PantingEYEs/IPA_Board/pull/21) 合入 `0.0.3-dev`（2026-10-24，merge commit `8f1a8ea`）：每个按键独立选择 Classic / Popup，保留两套绑定配置。Popup 与经典长按共用执行和取消语义，支持自定义四边形、圆形项目及严格图层；按键设置内提供图形编辑、拖移缩放、四种形变约束与撤回/重做，保存/取消/重置分别提供一次性 Undo。浮窗超出屏幕时保持原位裁剪，布局 JSON 保留完整配置。
- 浮窗编辑器支持选中后直接拖移边界，保留项目与基准点位置并支持撤回/重做；Pointer Location 可叠加显示在 Popup 上；编辑器与输入时的 Popup item 均取消圆形边缘线，保留反色反馈。
- Remote Keyboard Mode（#4 Phase 1）已通过 [PR #19](https://github.com/PantingEYEs/IPA_Board/pull/19) 合入 `0.0.3-dev`（2026-10-23，merge commit `21d909a`）：启用时原子保存全部引擎开关并关闭，退出时恢复原配置；允许模式期间手动重新启用引擎，恢复记录跨应用重启保留，切换不丢失预输入。提供按键状态、存储失败提示和受诊断开关控制的固定错误码；标志统一为 `⌁`，多功能栏默认入口位于 status 右侧、全半角键左侧，本阶段不包含内置远程连接或传输，#4 保持开放，后续继续 Phase 2–3。
- 修复 Caps Lock 与临时 Shift 无法区分的问题（#11）：渲染直接读取已有三态，锁定时显示加粗的 `Caps Lock •`，临时 Shift 保持 `Shift •`，关闭后恢复；无障碍状态与按键预览同步，沿用页组颜色，不改变切换和输入逻辑。最终 197 项完整设备回归通过，见 [验证记录](docs/testing.md#2026-10-20-caps-lock-状态指示11)。
- Emoji 浏览与触摸改进已通过 PR #13 合入 `0.0.3-dev`：常用与所有官方分类组成连续分区列表，以官方类别名分隔；取消 All，菜单选分类改为跳转，滚动同步 status 与菜单选中项。常用更新保持当前可视位置，空常用区和较短的最后分类仍可定位。
- 修复快速滚动触摸区域覆盖 Emoji 最右列、导致条目无法点击的问题（#3）。保留普通纵向滚动、网格复用及点击与拖动区分；拖动和取消触摸不插入 Emoji，回收后的单元格按当前条目提交。
- 新增[英文 PR 写作规范](docs/pull-request-guidelines.md)，统一标题命名、正文结构、验收与验证记录要求，并在 `AGENTS.md` 中关联。PR 草稿与已提交描述的本地副本统一存放于 `docs/pull-requests/`，该目录由 Git 忽略，规范本身纳入版本管理。
- 修复输入法内分类与页组菜单抢占编辑器焦点、重启输入会话并退回键盘的问题；返回键先关闭菜单，再返回键盘。修复生命周期诊断事件被静默过滤及 IME 本地日志未初始化的问题。
- 更新管理页回归用例以匹配当前分页与固定预览结构；回归工具按设备实际默认模式区分 app-op 配置和使用记录，保留严格回滚验证。

- 新增可由自定义按键进入的只读引擎仪表盘（#8），默认键面符号为 ◷，列出全部已接入功能的配置及实时后端状态；提供滚动、主设置入口和返回键盘，不添加默认入口。状态由引擎服务独立上报，不依赖日志开关，不因查看而启动引擎。
- 修复同一输入框收起并重新打开键盘后候选消失的问题（#1）：在输入视图启动或重启时重新激活组合控制器，避免输入会话仍在但候选被拒绝。
- **Engine Management 日志查看与导出**：Engine Management 诊断控制区新增日志文件大小（`diagnostics.log`）实时显示，并新增用户主动触发的“Export Log”（导出日志）与“Clear Log”（清空日志）功能。
- **输入法生命周期诊断监控**：在输入法核心生命周期回调（`onStartInput`、`onStartInputView`、`onFinishInputView`、`onFinishInput`、`onUpdateSelection`）中增加固定事件追踪，便于定位输入会话重启与状态脱节；遵守诊断总开关，不记录输入内容。
- **页面分组外观绑定与 7 目标调色器**：页面分组（Page Group）外观配置新增对**按键预览浮窗颜色**（背景色与符号色）、**指针位置颜色**（轨迹线、坐标线、准星）及**指针位置差值/反转混合模式**（`Apply Difference Blending for Pointer Location`）的绑定与持久化保存。管理页（Group Settings）调色组件升级为 7 选项下拉菜单，支持对 7 种 Target 进行独立的 HSL 颜色自定义。
- **指针位置差值混合模式**：开启“Apply Difference Blending for Pointer Location”后，轨迹线与坐标线在经过不同颜色区域（如按键浮窗、按键表面）时自动应用 `BlendMode.DIFFERENCE` 进行颜色取反反转，确保高对比度可见性。
- **管理页与输入法弹窗 UI 重构**：统一页面选择（Page Selector）与分组选择（Group Selector）Spinner 的外观与 Padding 样式；颜文字与键盘页组切换菜单升级为自研下滑式 `PopupWindow`，带有圆角底色与选中标记（Checkmark）。
- **触摸轨迹与指针位置调试叠加层（Pointer Location Overlay）**：键盘组配置新增 `Show Pointer Location` 开关，支持在输入法视图及预览浮窗上实时绘制 Hairline 轨迹线、全屏坐标轴线及高精准星，并完整记录 ACTION_MOVE 历史触控采样点（Historical Touch Sampling Points）。
- **实验接入 IPA_Engine**：支持 ARM64 的 IPA → 中英日文字候选及独立开关；新增资源管理页，可从仓库分别更新 DEX/JNI 引擎和预先编译的压缩二进制词典。更新先校验与隔离验证，失败保留旧资源，成功切换后拒绝旧候选并移除旧词典。

### 验证与文档

- 版本名改为 `0.0.3`，保留 `versionCode = 3`；新增发布说明，归档开发计划和已完成的 #20 本地草稿，保留未完成目标及历史验证范围。
- 本轮 debug 与未签名 release 构建通过；204 项 JVM 结果、49 项主机工具测试、93 项引擎资源及测试登记校验通过。完整 `lintRelease` 因 `minSdk=26` 下的 137 项 `NewApi` 错误失败，另有 277 条警告，未屏蔽。维护者随后构建已签名候选包并确认验证通过；本轮未另行执行自动化设备回归，详见[发布准备记录](docs/testing.md#2026-10-25-003-发布准备)。
- #22 已合并并关闭：204 项 JVM、49 项工作流工具测试、编译、资源及测试登记校验通过；lint 0 Error、277 条既有 Warning。Android 15 / API 35 / ARM64 临时模拟器最终 page-engines 专项 36/36 通过；首轮 1 项界面同步失败保留记录，修正测试的无动画分页同步后通过，未放宽断言或等待预算。两轮均恢复并校验原软件及私有数据，删除备份；未执行完整设备套件、其他 API/ABI、实体设备或签名 release 验证。同步修订旧的“全局关闭优先/页面允许列表”规划，采用确认的完整状态绑定合同，详见[验证记录](docs/testing.md#2026-10-24-按页完整引擎状态绑定22)。
- #18 已合并并关闭：最终实现通过 201 项 JVM 测试、编译及 lint（0 Error、277 条既有 Warning）；工作流工具 49 项、测试登记和引擎资源校验通过。Android 15 / API 35 / ARM64 独立临时模拟器最终 calculator 专项 32/32 通过，原软件及私有数据恢复校验成功并删除备份。此前阶段的窗口等待超时保留记录，不标为已修复；未运行本次完整设备套件、其他 API/ABI、实体设备或签名 release 验证。详细分期结果与限制见[验证记录](docs/testing.md#2026-10-24-实数-rand-与稳定随机候选)。
- #9 已合并并关闭：128 项 JVM、49 项流程工具测试及编译、资源校验通过；lint 0 Error、277 Warning。Android 15 / API 35 / ARM64 临时模拟器专项 32/32 通过；两轮完整回归各执行 45 类、251 项，各 250 项通过、1 项失败，均为既有用例等待输入法窗口超时，两轮失败用例不同，新增 7 项用例均通过。按用户决定保留失败记录，窗口问题另行调查，不将完整回归标为通过；各轮恢复原软件与私有数据并校验、删除备份。详情及未测范围见[验证记录](docs/testing.md#2026-10-24-多功能栏共享预览与绑定9)。
- 用户确认初步功能验收通过并关闭 #20，长期稳定性留待日常试用继续观察。
- #20 实现通过 128 项 JVM、49 项流程工具测试及 Android 15 / API 35 / ARM64 临时模拟器的 43 类、240 项完整设备回归；编译、lint 和资源校验通过。各轮测试后均恢复并校验原软件与私有数据，删除备份；后续拖移、Pointer Location 和无描边调整另经 49 项专项验证，未重复完整回归；失败调查和未测范围见[验证记录](docs/testing.md#2026-10-24-浮窗多功能操作20)。
- #20 回归发现共用预输入退格按 UTF-16 单元删除，可能切断 Emoji 代理对；按用户决定暂不修复。Popup 回归比较其与经典长按的行为一致性，不将此缺陷标为解决，见[已知限制](docs/popup-multifunctional-actions.md#已知的共用功能缺陷)。
- #4 Phase 1 初始实现通过 117 项 JVM、49 项流程工具测试及 Android 15 / API 35 / ARM64 模拟器专项 50 项、完整 216 项设备回归。`⌁` 默认入口调整后重新通过编译、117 项 JVM、lint 及扩展后的专项 56 项；未重复完整回归。各轮测试后恢复原软件与私有数据并校验、删除备份。范围及未测项见 [验证记录](docs/testing.md#2026-10-23-远程键盘模式-phase-1-4)。
- 明确 Issue 分期开发约定：同一版本允许同一 Issue 多个 PR，默认沿用自动生成的分支名；合并并清理旧分支后，可从当期目标开发分支重新创建同名分支。分期 PR 明确本次范围并使用 `Refs`，整个 Issue 完成前不关闭；同步到 Issue/PR 规范、开发计划和 `AGENTS.md`。
- 新增 [GitHub Issue 写作规范](.github/ISSUE_GUIDELINES.md)，统一英文标题、缺陷与功能请求结构、证据区分及验收条件，并在 `AGENTS.md` 中要求创建或编辑 Issue 时遵守；新增 Bug、Feature 和 PR 模板的空白占位文件，模板正文尚未配置。
- PR #13 最终实现通过 117 项 JVM 测试、49 项流程工具测试及 Android 15 / API 35 / ARM64 专用模拟器的 195 项完整 debug 设备回归（35 类，0 失败、0 跳过）；lint 0 Error、269 项既有 Warning。设备测试后已恢复并校验原软件与私有数据，删除备份。详情与未测范围见 [测试记录](docs/testing.md#2026-10-20-emoji-连续分区与分类导航)。
- 按当前源码校正文档：补充 Emoji 连续分类、管理页分页与日志边界，更新开发计划和引擎开关/资源更新说明，修复相对链接；旧混输方案归档，删除过时的 Issue #1 评论草稿，新增 [文档索引](docs/README.md)。历史发布说明与测试失败记录保留原有范围。

## 0.0.2（2026-10-08）

Android `versionName = 0.0.2`、`versionCode = 2`；正式标签为 `v0.0.2`。

### 新增与改进

- 新增 Page Group 的创建、命名、删除、查看和重排，同一页面可属于多个组。键盘颜色、高度、字号与格线开关绑定页组；旧配置迁入 0 号组，空组使用临时默认模板。
- 长按触发时间可在 200–2000 毫秒间调整并自动保存，适用于所有键盘页；未设置时沿用系统默认值。初始化配置改为从资源目录枚举并使用正常导入流程，更新不覆盖既有配置。
- 统一管理页黑灰样式，按键编辑通过预览点击；修复 Clear Keys 撤销、快捷粘贴关闭后的旧回调和按键编辑动作按钮被裁切的问题，候选触摸尺寸随键盘几何变化。
- 英文升级为 LatinIME，支持补全、拼写纠错和短上下文下一词预测；新增中文词组续写、日文下一词候选。混输分段保留数字、标点、Emoji 和已有中日文字。
- 中文转换新增注音，支持带调／无调、前置轻声及简繁候选，与拼音共用中文转换开关，既有注音页面可直接使用。
- Engine Management 提供独立、持久化的功能开关与官方最新版本元数据查询；全部候选引擎关闭或某个引擎失败时仍可原样上屏。默认关闭的离线 Multilingual E5 参考光标前后文异步重排，失败时保留普通候选。
- 新增默认关闭的全角／半角互换，支持功能键及快捷键绑定；行内计算模式也默认关闭。剪贴板粘贴保持原文。
- 剪贴板采用两列等大卡片和省略预览，长文及敏感内容仍完整粘贴；新增与颜文字一致的 ⇅ 倒序入口，翻转整个显示序列。刷新保留方向，重新打开恢复正常顺序；排序不修改历史或固定状态，删除撤销按当前方向恢复，容量淘汰后取消无效 Undo。
- 新增默认关闭的 Debug diagnostics，统一记录固定加载阶段与错误码，不记录输入、候选、剪贴板、短信或私人配置；关闭日志仍保留失败提示和输入回退。详见 [错误诊断说明](docs/diagnostics.md)。

### 验证与当前范围

- 建立分层回归套件和保护工具：设备测试前备份 IPA Board 安装与私有数据，测试后恢复、校验并删除备份；故障时保留恢复入口。0.0.1 历史失败对应的现行合同已完成审计并纳入回归。
- 版本号调整前的功能回归（2026-10-08）：105 项 JVM 单元测试、47 项流程工具主机测试及 API 35 / ARM64 专用模拟器的 174 项完整 debug 设备回归通过，备份回滚校验完成；lint 无错误，引擎资源校验通过。`0.0.2` release 编译及 lint 已通过，签名 release APK 已手动构建；该签名包的设备运行和升级验证尚未完成。详细范围和报告见 [测试记录](docs/testing.md)。这些结果不代表其他 API/ABI、16KB 页设备或广泛编辑器兼容性已通过。

尚无运行时引擎安装／替换、无分隔整串跨语言分词或持久化个性学习；原生依赖来源与分发限制见 [引擎说明](docs/engine-integration.md)。

## 0.0.1（2026-10-01）

首次公开版本，正式标签为 `v0.0.1`。

### 功能

- 自定义 IPA 文本与功能键，支持布局新建、重命名、删除、清空/撤销、JSON 导入/导出及键盘页排序。
- 长按文本与功能键、多项循环选择、持续退格、左右滑动动作，以及 Shift/Ctrl 快捷键设置。
- 离线中文简繁体、英文和日文逐词混合候选，候选展开、原样上屏和切页保留组合输入。
- Emoji 分类面板、常用表情和从 Unicode 官方来源手动更新目录。
- 颜文字管理与输入面板，支持标签、搜索、批量操作、使用频率排序和 JSON 导入/导出。
- 本地剪贴板历史、固定项及快捷粘贴时间/次数设置。
- 可选短信验证码 Broadcast 模式，本地提取并复制；AutoFill 入口仅启动 SMS Retriever，接收处理尚未完成。
- 输入法行内四则计算，以 ∑ 候选输出结果。
- 应用名称与启动图标统一为 IPA Board，设置页拆分为独立管理入口。

### 兼容性与已知限制

- 最低 Android 15（API 35），原生引擎支持 arm64-v8a / x86_64。
- 首次混合输入需要后台部署词库；尚无整串跨语言自动分词与持久化个性学习。
- Mozc 库为 4KB 对齐，16KB 页设备兼容性尚未验证。
- 剪贴板历史保存于本地，敏感标记不阻止保存，系统备份规则尚未排除这部分数据。
- 计算器仅支持基础四则运算，不支持括号或科学计算。
- 组合原生依赖包含 GPL 代码，对外分发前需落实相应源码与许可材料，见 [引擎说明](docs/engine-integration.md)。

### 版本信息

- Android versionName：0.0.1。
- Android versionCode：1。
- 正式标签：`v0.0.1`。
