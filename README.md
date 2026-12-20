# NotePad HD —— 安卓平板本地文本编辑器

对标 **Notepad++** 核心体验的纯本地、离线文本编辑器，专为安卓平板（横屏大屏 + 外接键盘）设计。无账号、无云同步、无广告、无 AI、无插件系统。

---

## 第一部分：项目整体架构说明

```
┌─────────────────────────────────────────────────────────────┐
│                     UI 层 (Jetpack Compose + Material3)      │
│  AppRoot 主布局 │ TabBar 标签栏 │ FindBar 查找栏 │ EditorView │
│  FileBrowserPanel 文件树 │ SettingsPanel 设置 │ SearchResults│
└───────────────┬─────────────────────────────────────────────┘
                │ 观察状态 / 发送意图
┌───────────────▼─────────────────────────────────────────────┐
│                  MainViewModel (状态中枢)                     │
│  标签管理 │ 搜索编排 │ 保存/另存为 │ 设置持久化 │ 快捷键分发    │
└───────┬───────────────┬───────────────┬─────────────────────┘
        │               │               │
┌───────▼─────┐ ┌───────▼────────┐ ┌────▼──────────┐
│ text 文本层  │ │ search 搜索层   │ │ data 数据层    │
│ 编码检测     │ │ 文档内查找替换  │ │ 模型/设置存储 │
│ 行索引索引   │ │ Find in Files  │ │ 最近文件      │
│ 双模式加载   │ │ 正则引擎        │ │               │
└───────┬─────┘ └────────────────┘ └───────────────┘
        │
┌───────▼──────────────────┐
│ highlight 语法高亮层      │  JSON/XML/HTML/JS/MD/INI/CSS
└──────────────────────────┘
```

**数据流**：文件来源（内部存储 / SAF Uri）→ `FileSourceProvider` 统一为随机字节源 → `EncodingDetector` 识别编码 → `LineIndex` 流式建立行偏移索引 → `DocumentModel` 按大小选择加载模式 → ViewModel 暴露状态 → Compose 渲染。

**依赖方向**：UI → ViewModel → (text / search / highlight / data)，下层不反向依赖上层。各模块可独立替换（例如换一个高亮实现只需改 `rulesFor`）。

---

## 第二部分：模块拆分

### 1. 文件管理器模块（`ui/screens/FileBrowserPanel.kt` + `text/FileSourceProvider.kt`）
- 内置目录树浏览，显示文件名 / 修改时间 / 大小，目录在前、按名称排序；支持返回上级与刷新。
- **多存储根**：启动时通过 `StorageManager.getStorageVolumes()` 枚举已挂载存储；检测到内部存储和 SD 卡等多个空间时，在文件树顶部显示可切换的根标签。点击标签直接进入对应存储根目录，SD 卡上的目录同样可以打开文件和执行「搜索」（Find in Files）。只有一个存储时保持原有界面。
- **SAF 文档访问**：`ACTION_OPEN_DOCUMENT` 打开单个文档、`ACTION_OPEN_DOCUMENT_TREE` 选目录（供 Find in Files）、`ACTION_CREATE_DOCUMENT` 另存为；获取 persistable 权限，重启后仍可访问。
- **内部存储权限**：Android 11+ 浏览 `/sdcard` 目录树需 `MANAGE_EXTERNAL_STORAGE`（"所有文件访问"）。首次进入若未授权，文件面板顶部显示红色授权入口跳转系统设置；也可完全走 SAF 路径（无需该权限）。
- 最近打开列表（SharedPreferences 持久化，最多 20 条）。
- **左侧文件夹栏可显示/隐藏**：工具栏菜单按钮或 **Ctrl+B** 切换，状态持久化，下次启动保持。
- 关键取舍：SAF 返回的 fd 若不可 seek（管道型），自动把文档流式复制进 `cacheDir/saf_staging` 再建索引——保证大文件分页与批量搜索对 SAF 同样可用，而不是砍掉功能。

### 2. 文本加载器模块（`text/`）
- `EncodingDetector`：BOM 优先 → 严格 UTF-8 探测 → GBK → ANSI 兜底；无 BOM 的 UTF-16 通过 0x00 分布推断。
- `LineIndex`：256KB 分块**流式**扫描，建立每行字节偏移 `LongArray`，UTF-16 按 2 字节识别换行；识别主导换行符（CR/LF/CRLF）。
- `DocumentModel`：**双模式**——
  - SMALL（<1MB）：全文内存 + TextField 完整编辑体验；
  - LARGE（≥1MB）：只留行索引 + 行级修改补丁，正文按需解码，LazyColumn 只渲染可见行；保存时逐行写临时文件后流式复制，**全程不整体读入内存**。

### 3. 搜索模块（`search/SearchEngine.kt`）
- **搜索范围**：查找/替换可在「当前文档」与「所有打开的文档」间切换；后者遍历全部标签页汇总结果，点击结果即切换标签并定位到行。Find in Files 则为磁盘目录递归搜索。
- 当前文档查找：SMALL 全文扫描 / LARGE 逐行流式扫描，支持大小写、全字（`\b`）、正则；可上一个/下一个循环跳转并自动滚动。
- **查找历史**：查找过的文本自动记录（最多 20 条，SharedPreferences 持久化），输入框右侧下拉箭头可展开历史列表，点选即回填；Find in Files 同样记入历史。
- 替换：SMALL 走 `Regex.replace`（支持 `$1` 反向引用）；LARGE 逐行替换为行级补丁。
- **悬浮查找窗**（Notepad++「查找」对话框风格）：半透明卡片浮于界面最上层，**按住标题栏**即可拖拽到屏幕任意位置，位置跨开关保持；标题栏下有「查找 / 替换 / 在文件中查找」标签，主体左列为「查找内容（历史下拉）+ 搜索模式（普通/正则）+ 选项（区分大小写/全字匹配）」，右侧为「查找全部」按钮组（当前文档 / 所有打开的文档 / 在文件中查找 / 清空结果），底部为查找全部/上一个/下一个与匹配计数。Ctrl+F 打开后输入框自动聚焦。
- **Find in Files**：递归遍历普通目录或 SAF tree，对每个文本候选文件流式建索引并逐行匹配，输出「文件名 + 匹配预览」列表，点击条目打开对应文件并跳到对应行；可清空结果；结果数上限防止灾难性正则回溯卡死 UI。
- **查找全部横向分栏**：所有查找范围都会把主编辑区**上下一分为二**——上方正文、下方结果列表；中间分隔条可拖动调整比例。结果面板按 NPP「查找结果」样式：顶部「查找结果」标签 + 「找到 N 处 · M 个文件」摘要；**结果按文件分组——同一个文件只显示一个文件名分组头（📄 文件名 + 命中数），下面列出命中行**，不再每行重复文件名；结果行斑马纹与当前项高亮，**按此前约定仍不显示行/列值**（点击后到正文看行号），点击任一结果即定位并滚动到对应行；右侧带位置指示条，面板可单独关闭。
- **窗口尺寸与字号手势**（Pad 多指优化）：
  - 左侧文件树与右侧编辑区之间的**竖向分隔条**可左右拖动调整文件树宽度；编辑区与结果面板之间的**横向分隔条**可上下拖动调整高度。
  - 三个窗口（文件树 / 正文 / 结果）的**交点处有一个蓝色角落抓手**：左右拖动同时改变分隔宽度，上下拖动同时改变分隔高度，可一次性调整三窗布局。
  - 三个窗口**各自支持双指捏合缩放文字大小**（仅作用于本窗口，互不影响）：文件树、编辑正文、查找结果面板分别持有独立字号系数。单指滚动 / 点击仍正常，捏合只调字号。缩放回调用 `rememberUpdatedState` 读取最新字号系数，连续捏合时字号逐步累加，不会在几个固定值之间跳变。
  - 「提取」弹窗只展示该行完整内容，便于查看超长行。
  - 「选择」弹窗用于**触摸选取片段**：文本框中长按并拖动两端蓝色选择柄确定起止位置，下方「已选：…」实时回显选中内容，点「复制所选」只复制这一段（不是整行）。

### 4. 编辑器视图模块（`ui/components/EditorView.kt` + `highlight/`）
- 左侧固定行号栏（可开关）；Motif 配色贴近 Notepad++ 深色主题（关键字蓝、字符串橙、注释绿、数字紫）。
- 小文件：`VisualTransformation` 叠加语法高亮与搜索命中高亮，保留原生光标 / 选区 / 输入法 / 复制粘贴。
- 大文件：`LazyColumn` 逐行渲染，点击行进入单行编辑。
- 双指缩放字体；深浅主题；跳转行对话框。
- **正文长按操作**：短暂停留（长按）某行弹出「复制整行 / 提取 / 选择」菜单——复制整行写入剪贴板；提取弹出该行完整内容（方便超长行查看）；选择进入触摸选取对话框，可拖动选择柄只复制选中的一段文字。大文件正文行、小文件行号栏均可触发。
- **右侧细长位置指示条**：用轨道 + 滑块显示「当前浏览内容在整个文档中的大致位置与占比」，小文件按像素滚动、大文件按首可见行折算；点击轨道或拖动滑块可快速定位。**查找分栏出的结果面板同样带位置指示条**，结果上千条时也能把握进度。

### 5. 设置模块（`data/SettingsStore.kt` + `ui/screens/SettingsPanel.kt`）
- 默认编码、Tab 宽度、Tab 转空格、行号开关、主题、自动保存及间隔、搜索默认选项、语法高亮开关、字体大小、左侧栏显示状态；改动即时落盘并生效。

---

## 第三部分：完整源码工程结构

```
NotePadHD/
├── settings.gradle, build.gradle, gradle.properties, local.properties
├── app/
│   ├── build.gradle, proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── res/
│       │   ├── values/{strings,themes}.xml
│       │   ├── xml/（预留）
│       │   ├── drawable/（自绘矢量图标：folder/file/history/storage/save + launcher）
│       │   └── mipmap-anydpi-v26/ic_launcher.xml
│       └── java/com/example/notepadhd/
│           ├── MainActivity.kt              # 入口 + SAF 回调 + 键盘快捷键
│           ├── data/
│           │   ├── Models.kt                # 数据模型（编码/换行/文档引用/搜索/文件节点等）
│           │   └── SettingsStore.kt         # SharedPreferences 设置 + 最近文件
│           ├── text/
│           │   ├── EncodingDetector.kt      # 编码自动识别 + 随机字节源接口
│           │   ├── FileSourceProvider.kt    # 本地/SAF 随机访问统一抽象 + 流式写回
│           │   ├── LineIndex.kt             # 流式行偏移索引
│           │   └── DocumentModel.kt         # 双模式文档 + 撤销重做 + 保存/另存
│           ├── search/SearchEngine.kt       # 查找/替换/Find in Files/正则
│           ├── highlight/SyntaxHighlighter.kt# 零依赖语法高亮 + 配色
│           └── ui/
│               ├── theme/Theme.kt           # Material3 Notepad++ 配色
│               ├── MainViewModel.kt         # 状态中枢
│               ├── AppRoot.kt               # 横屏分栏主布局 + 对话框
│               ├── components/EditorView.kt # 双模式编辑器 + 右侧位置条
│               ├── components/ScrollbarIndicator.kt # 可点击/拖动的位置指示条（编辑器与结果面板共用）
│               └── screens/
│                   ├── FileBrowserPanel.kt  # 文件树/SAF/最近
│                   ├── SearchPanels.kt      # 悬浮查找窗/历史下拉/范围切换/结果列表/位置条
│                   └── SettingsPanel.kt     # 设置
└── README.md, TESTING.md
```

---

## 第四部分：关键代码片段

### 4.1 大文件加载（流式行索引 + 按需解码）
`text/LineIndex.kt` — 建立索引时只做一次流式扫描，正文永不整体进内存：

```kotlin
suspend fun build(source: RandomAccessByteSource, encoding: TextEncoding): LineIndex =
    withContext(Dispatchers.IO) {
        val starts = ArrayList<Long>(); val ends = ArrayList<Long>()
        val buf = ByteArray(256 * 1024)
        var cursor = 0L; var lineStart = 0L
        while (cursor < total) {
            val n = source.read(cursor, buf, 0, want)
            // 末尾 4 字节可能跨块组成换行符，留到下一轮（cursor 只前进 safe）
            val safe = if (n < want) n else (n - 4).coerceAtLeast(1)
            for (i in 0 until safe) {
                val b = buf[i].toInt() and 0xFF
                if (b == 0x0D) { /* 记录一行：ends += g; starts += lineStart */ }
                else if (b == 0x0A) { /* 同上，换行长度 1 */ }
            }
            cursor += safe
        }
        // UTF-16 以 2 字节 code unit 判定 0x0D/0x0A，避免 0A00 误判
    }

fun readLine(source: RandomAccessByteSource, line: Int): String {
    val len = contentLength(line)
    val buf = ByteArray(len)
    source.read(starts[line], buf, 0, len)          // O(1) 定位 + 一次小读取
    return String(buf, 0, len, encoding.charset)
}
```
`DocumentModel.save()` 对大文件逐行写临时文件，`writeFromTemp()` 再用 256KB 缓冲 `copyTo` 到目标——堆内存始终只占单行 + 一个缓冲。

### 4.2 Find in Files（目录递归 + 流式匹配）
`search/SearchEngine.kt`：

```kotlin
suspend fun findInFiles(context, directoryUri, directoryPath, query, options, maxResults): List<FileSearchHit> {
    val regex = buildRegex(query, options).getOrElse { return emptyList() }
    // SAF tree 与本地目录统一为"文件引用队列"
    if (directoryUri != null) scanSafTree(DocumentFile.fromTreeUri(...), regex, ...)
    else scanFileSystem(File(directoryPath), regex, ...)
}

private suspend fun scanOne(ref, regex, out) {
    val source = FileSourceProvider.open(ctx, ref)
    val detected = EncodingDetector.detect(source)
    val idx = LineIndex.build(source, detected.encoding)     // 流式，不全量读入
    for (i in 0 until idx.lineCount) {
        val line = idx.readLine(source, i)
        for (m in regex.findAll(line)) {
            out += FileSearchHit(ref, path, i + 1, m.range.first, preview, m.value)
            if (out.size >= maxResults) return                // 防卡死
        }
    }
}
```
结果条目 `jumpToHit()` → `openDocument(ref)` → `gotoLine(hit.lineNumber)`，实现「点击结果跳到文件+行」。

### 4.3 正则搜索（大小写/全字/正则语义）
```kotlin
suspend fun buildRegex(query: String, options: SearchOptions): Result<Regex> = runCatching {
    val body = if (options.regex) query else Regex.escape(query)   // 非正则按字面量
    val pattern = if (options.wholeWord) "\\b(?:$body)\\b" else body
    Regex(pattern, if (options.matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE))
}
// 非正则模式替换：$ 当字面量；正则模式保留 $1 反向引用
private fun normalizeReplacement(rep, options) =
    if (options.regex) rep else rep.replace("$", "\\$")
```

---

## 第五部分：build 配置、依赖清单

### 环境要求
- **新版 Android Studio**（Ladybug 2024.1+ 或更新），JDK 17，Android SDK Platform 34 + Build Tools。
- 也可命令行构建：`./gradlew assembleDebug`（需联网首次拉依赖）。
- `minSdk 30`（Android 11）/ `targetSdk 34` / `compileSdk 34`，Kotlin 2.0.21 + Compose BOM 2024.10.01。

### 依赖清单（`app/build.gradle`）
| 依赖 | 版本 | 用途 |
|---|---|---|
| androidx.compose:compose-bom | 2024.10.01 | Compose 统一版本 |
| androidx.activity:activity-compose | 1.9.2 | Activity + Compose 桥接 |
| androidx.lifecycle:lifecycle-viewmodel-compose | 2.8.6 | ViewModel |
| androidx.compose.material3:material3 | (BOM) | Material3 组件 |
| androidx.documentfile:documentfile | 1.0.1 | SAF tree 遍历 |
| androidx.exifinterface:exifinterface | 1.3.7 | 媒体查询辅助 |
| org.jetbrains.kotlinx:kotlinx-coroutines-android | 1.8.1 | 后台索引/搜索协程 |
| material-icons-core | (material3 传递) | 基础图标 |

**刻意不引入**：语法高亮库（自研，可控内存）、`material-icons-extended`（避免 dex 阶段类爆炸，图标改用自绘 vector）、任何网络 / AI / 云同步库。

### 构建命令（本机受限环境）
本机 4GB 地址空间 + seccomp `futimens` 限制，需：
```bash
LD_PRELOAD=~/.local/lib/libnoop_times.so ~/Android/gradle-8.9/bin/gradle :app:assembleDebug
```
普通开发机直接 Android Studio 或 `./gradlew assembleDebug` 即可。

---

## 第六部分：测试验证清单、已知局限

见 **TESTING.md**（逐项验收步骤 + 已知局限说明）。

---

## 扩展说明（预留，不实现）
- **自定义高亮**：在 `SyntaxHighlighter.rulesFor()` 增加分支或从设置读取用户规则 JSON 构造 `Rule` 列表即可，无需改动 UI。
- **插件系统**：需求明确不做；架构上 ViewModel 的「意图分发」处可预留命令注册点，当前保持简洁。
