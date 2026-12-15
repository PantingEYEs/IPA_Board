# 可关闭的错误诊断

Engine Management 底部的 **Debug diagnostics** 默认关闭，debug 和 release 均不自动开启。开启后向 Logcat 的 `IPABoardDiagnostics` 标签输出加载阶段与固定错误码；已初始化应用上下文的进程同时写入应用私有目录的 `diagnostics.log`，超过 512 KiB 时裁剪旧记录，不上传数据。管理页提供大小查看、主动导出和清空。关闭会立即停止本进程后续输出，并通过独立控制消息通知已绑定的引擎进程，包括正在加载但尚未回复的引擎；已有文件保留，直至用户清空。

诊断开关独立于各引擎功能开关。关闭日志不关闭词库或模型，也不取消输入回退。引擎失败时，状态栏显示语言与失败阶段，例如 `ZHUnavailable (schema selection)`；失败引擎不提供候选，其他引擎和原文提交仍可使用。E5 失败时保留原生候选。Rime/Mozc/LatinIME 保留进程级加载／查询熔断，需要进程重建才能重新尝试；关闭再打开语义引擎可以创建新的语义服务。IPA 按失败资源 generation 设置 5 秒退避，新 generation 可重新加载，不采用相同的永久熔断。

当前 `diagnostics.log` 只收集已调用 `AppDiagnostics.configure(context)` 的进程事件；普通独立引擎进程通过 Bundle 控制 Logcat 输出，并未全部汇总到该文件。大小显示、清空和导出针对现有本地文件，不代表所有后端日志。只读 [引擎仪表盘](engine-dashboard.md) 的状态上报独立于诊断输出。

## 记录范围

| 链路 | 可定位的阶段 |
| --- | --- |
| Rime | 原生库、C API/ABI、资源部署、运行时、方案编译、会话、方案选择、OpenCC、延迟加载的联想语料、查询 |
| Mozc | 数据部署与原子发布、JNI 运行时初始化、查询；JNI 内部加载库与初始化合并为 runtime initialization |
| LatinIME | 原生库、词典部署/发布、词典句柄、键盘映射、查询 |
| E5 | ONNX 环境、清单、目录/锁、模型重组/校验/发布、校准数据、分词器扩展与会话、模型会话、推理、清理 |
| IPA | 资源快照、DEX/JNI 加载、GraphEngine 接口、压缩词典打开、查询、资源更新及旧实例清理 |
| 引擎通信 | 绑定被拒绝或抛异常、请求/回复发送失败、服务断开/绑定失效/空绑定、候选或分数响应格式错误 |
| 剪贴板 | 键盘显示时的启动同步耗时（Clipboard Management 的同步开关默认开启） |
| 其他必要边界 | 布局存储回退、Emoji 安装目录回退与更新失败、颜文字读写、短信自动填充启动、最新版本元数据查询失败 |

事件使用固定的 `component/stage/outcome/kind` 枚举；显式测量事件另允许非负整数 `duration_ms`，例如 `SEMANTIC/MODEL/FAILURE/NATIVE_LINK`。不传入 Throwable、异常 message/stack trace、输入/上下文/候选/词向量、剪贴板/短信、私人配置、文件名/路径/URI、下载地址或响应内容。原生库自身的内部日志由其实现控制，此开关只控制本项目新增及替换的诊断输出。原生硬崩溃通过服务断开检测，不声称能在 Kotlin 中捕获 SIGSEGV。

正常加载记录 `START` / `READY`；查询、取消、无候选、不支持的输入、缺少可选安装文件、过期结果和关闭引擎都不作为错误。相同 component/stage/kind 的失败每进程每 60 秒最多输出一次，成功恢复后可再次报告；去重缓存限 128 项，关闭时清空。诊断 sink 自身失败不会改变业务结果。

IME 生命周期与预输入的显式 `trace` 每次产生一条固定的 `READY` 事件，例如 `IME/START_INPUT_VIEW/READY`。它不受阶段的自动 START/READY 包装开关影响，且仍遵守诊断总开关；不包含输入文字或编辑器信息。

Clipboard Management 中的 **Sync clipboard when keyboard opens** 默认开启，在每次 `onStartInputView()` 完成输入状态初始化后尝试补读。Debug diagnostics 开启时，每次尝试记录一条 `CLIPBOARD/STARTUP_SYNC/READY duration_ms=<毫秒>`；耗时使用单调时钟，包含读取、已有去重/历史保存及快捷提示更新，不包含后续日志写入。此处 READY 表示尝试正常返回，空剪贴板、已有内容及沿用现有回退处理的访问拒绝也会产生耗时事件，不代表一定新增历史。

测量事件逐次记录，不经过失败事件的 60 秒去重；未被业务层处理的异常使用固定失败分类和耗时，保留原异常控制流。关闭日志后同步仍执行且不输出；关闭启动同步开关则既不补读也不产生该耗时事件。原有复制监听及面板补读不受此开关影响。当前不记录剪贴板文字、来源、指纹或异常细节，也不将启动补读视作 #15 所有可能原因已解决。

## 默认输入法切换调查（#78）

开启 **Debug diagnostics** 后，IME 创建、绑定、解绑、窗口显示／隐藏和销毁时会记录当前默认输入法类别、IPA Board 的启用状态、系统时间、单调时钟及进程 ID。服务存活期间也观察系统默认输入法选择的变化。日志仅记录固定类别和数值。窗口隐藏本身只能说明窗口不可见。

实机试用可以通过 `tools/regression.py run --serial DEVICE_SERIAL --no-build --ime-observation NEW_PRIVATE_DIRECTORY` 启动。它备份当前安装和私有数据，只覆盖安装调试 APK，不清空使用中的数据。出现 `IME observation ready` 后，在手机上开启诊断并通过系统界面选择 IPA Board。电脑每两秒只读采样默认项、IPA Board 是否启用以及进程 ID，仅保存变化到私有目录中的 `ime-state.jsonl`。短于采样间隔的变化可能漏记。

出现故障后，先导出应用日志并留存电脑记录，再在该目录创建 `finish` 文件来结束观察。工具随后恢复并校验原 APK 和私有数据并清理备份。系统输入法选择等临时状态沿用回归工具的内存保护。中断导致恢复未完成时，先按 [测试流程](testing.md) 查找并恢复待处理的备份。观察日志存放在仓库外。

只需长期观察系统选项时，运行 `tools/regression.py observe-ime NEW_PRIVATE_DIRECTORY --serial DEVICE_SERIAL`。这一模式通过 ADB 读取状态，无需安装诊断版或占用回归备份锁。有线连接中断时记录读取失败，重连后继续采样。在目录内创建 `finish` 或停止电脑端进程即可结束采样。应用侧的新日志字段仍需运行包含该诊断代码的版本。

## 维护和剔除

- `diagnostics/DiagnosticReporter.kt` 管理固定词汇、失败分类、嵌套阶段、限频和无副作用输出；`diagnostics/AppDiagnostics.kt` 是唯一 Logcat 适配器、模式入口及请求快照定义。
- 所有接入附近标注 `// DIAGNOSTICS:`。可用 `rg -n 'DIAGNOSTICS|AppDiagnostics|DebugDiagnosticsSettings' app/src/main` 查找，包括资源和管理页入口。
- 运行时停止：关闭 Debug diagnostics。编译时统一禁用：把 `AppDiagnostics.LOGGING_AVAILABLE` 改为 `false`，同时隐藏管理页入口；无需修改引擎代码。
- 删除可选日志实现：将中央适配器的 sink 替换为无操作，并删除管理页控件、文字和模式快照接入。阶段包装可逐处还原为原操作；保留错误码类型或改回固定失败状态，继续保留绑定隔离、原文/离线回退、文件事务和必要清理，不能把这些错误处理随日志一起删掉。
- 新增阶段用固定枚举，不添加任意字符串字段；不要在调用侧加入独立 `Log` 或 `printStackTrace`。网络错误继续使用离线回退，不把公网可用性作为回归成功条件。

JVM 回归检查关闭、嵌套定位、去重/恢复、异常分类、隐私及失败 sink。Android 合同验证独立持久化/进程快照、真实部署目录故障、服务绑定拒绝/失效回退和 UI 操作；实际引擎与 E5 成功链路由原有套件覆盖。设备运行遵守 [测试流程](testing.md)，通过外部备份保护执行，结束后验证回滚并删除备份。
