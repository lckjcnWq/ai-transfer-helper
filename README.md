# AuraTranslate 技术方案选型


## 1. 语音识别（ASR）选型

| 方案 | 优势 | 劣势 | 适用场景 | 最终选择 |
|------|------|------|---------|---------|
| **Android SpeechRecognizer** | • 零成本集成<br>• 系统级优化<br>• 高识别精度（GMS设备） | • 依赖 GMS<br>• 华为等国产机不可用<br>• 离线支持仅 API 33+ | 仅 GMS 设备 | 不选 |
| **Vosk** | • 集成简单（1行Gradle）<br>• 完全离线<br>• 流式识别 | • Small模型精度低（50-60%）<br>• Full模型太大（1.3GB+）<br>• 多语言需单独下载 | 精度要求不高的场景 | 不选 |
| **Whisper-base** | • 单模型99+语言<br>• 完全离线<br>• 模型较小（154MB） | • 中文精度仅70%<br>• 推理慢（2-3s/句）<br>• 自回归架构 | 欧洲语言为主 | 不选 |
| **Whisper-small** | • 99+语言支持<br>• 中文精度80%<br>• 完全离线 | • 推理较慢（3-5s/句）<br>• 模型358MB<br>• 自回归架构 | 多语言通用方案 | 部分采用 |
| **SenseVoice-Small** | • **中文精度97%（CER 3%）**<br>• **推理极快（<0.5s）**<br>• 非自回归架构<br>• 228MB | • 仅支持 zh/en/ja/ko/yue<br>• 不覆盖欧洲语言 | 中日韩语言 | 主引擎 |
| **SenseVoice + Whisper 双引擎** | • 中文97%，欧洲85-90%<br>• 速度快（中文<0.5s）<br>• 完全离线，国产机兼容<br>• 9语言全覆盖 | • 总模型587MB<br>• 双引擎切换逻辑复杂<br>• 内存占用较大 | **本项目最终方案** | **采用** |

**最终方案**：基于 **Sherpa-ONNX** 框架，采用 **SenseVoice（zh/en/ja/ko）+ Whisper-small（fr/de/ru/es/it）双引擎自动路由**

---

## 2. 翻译模型选型

| 方案 | 模型体积 | 推理延迟 | 离线能力 | GMS依赖 | 开源性 | 最终选择 |
|------|---------|---------|---------|--------|--------|---------|
| **MLKit Translation** | ~25MB/语言对 | <1s/句 | 离线 | 模型下载依赖GMS | 闭源SDK | 不选 |
| **NLLB-200 (llama.cpp)** | ~500MB (INT4) | 3-5s/句 | 离线 | 无 | 开源 | 不选 |
| **Opus-MT + ONNX Runtime** | **15-25MB/语言对** | **200-500ms/句** | **完全离线** | **零依赖** | **HuggingFace开源** | **采用** |

**最终方案**：
- 模型：**Helsinki-NLP Opus-MT**（HuggingFace开源）
- 推理引擎：**ONNX Runtime Android**（AAR引入，无需NDK）
- 量化：**INT8 动态量化**（optimum-cli + onnxruntime.quantization）


**亮点**：
- 展示模型转换、量化、部署全流程 ML 工程能力
- 完全脱离 Google 生态，华为等国产机零风险
- 推理性能优于 MLKit（ARM NEON 加速）

---

## 3. 性能优化目标

| 性能指标 | 目标值 | 当前实现 | 优化手段 |
|---------|--------|---------|---------|
| **冷启动时间** | <2s | 达标 | • App Startup DAG 调度<br>• 延迟加载 ONNX Runtime<br>• 模型懒加载 |
| **ASR识别延迟（中英日韩）** | **<0.5s** | **<0.5s** | • SenseVoice 非自回归架构<br>• 70ms/10s音频<br>• 单线程录音+缓存解码 |
| **ASR识别延迟（欧洲语言）** | <5s | 3-5s | • Whisper-small 自回归架构<br>• INT8 量化 |
| **内存峰值（常用中英）** | <400MB | ~380MB | • SenseVoice 懒加载<br>• 单翻译模型常驻<br>• Whisper 不加载 |
| **内存峰值（最坏情况）** | <800MB | ~780MB | • 双引擎同时加载（极少发生）<br>• 懒加载策略 |
| **APK 体积（不含模型）** | <30MB | ~25MB | • R8 混淆<br>• 资源缩减<br>• Sherpa-ONNX AAR ~15MB |
| **UI 滚动帧率** | >55 FPS | 达标 | • RecyclerView + DiffUtil<br>• ViewBinding 零反射<br>• 主线程零阻塞 |

**关键优化策略**：
1. **懒加载双引擎**：多数用户只用中英，实际只加载 SenseVoice（~380MB），不加载 Whisper
2. **模型按需下载**：APK 不打包模型，首次使用时下载（HuggingFace 国内镜像）

---


## 4. 架构选型

| 架构层次 | 技术选择 | 职责 | 核心优势 |
|---------|---------|------|---------|
| **整体架构** | **Clean Architecture + MVVM** | • Domain 层纯 Kotlin<br>• Data 层封装框架<br>• UI 层 ViewModel 驱动 | • Domain 层可独立单元测试（JUnit）<br>• 职责边界清晰<br>• 换引擎只需替换 Data 层实现 |
| **UI 层** | • Activity/Fragment + XML<br>• **ViewModel**<br>• **StateFlow/SharedFlow** | • UI 状态管理<br>• 一次性副作用事件<br>• RecyclerView DiffUtil | • 单一 UiState 数据类<br>• 配置变化自动恢复<br>• 线程安全的响应式编程 |
| **Domain 层** | • **UseCase**<br>• Repository interfaces<br>• Entity classes | • 业务逻辑编排<br>• 纯 Kotlin（零 android.*）<br>• 领域模型定义 | • 可在 JUnit 环境直接单测<br>• 不依赖 Android 框架<br>• 未来迁移 KMM 零成本 |
| **Data 层** | • Repository implementations<br>• **Room Database**<br>• ML 引擎封装 | • ONNX Translation Engine<br>• Whisper Speech Manager<br>• Language Detector | • Flow 响应式持久化<br>• 协程挂起式 API<br>• 引擎实现可替换 |
| **依赖注入** | **Hilt** | • `@Singleton` 全局单例<br>• `@ViewModelScoped`<br>• `@ApplicationContext` | • 编译期依赖检查<br>• 零反射性能开销<br>• 测试友好（MockBean） |
| **异步编程** | **Kotlin Coroutines + Flow** | • 协程挂起式 API<br>• StateFlow 状态管理<br>• Flow 数据流 | • 结构化并发<br>• 自动取消<br>• 线程安全 |

**核心数据流**：
```
[用户输入] 
    ↓ 
[ViewModel] UiIntent 
    ↓ 
[UseCase] 业务编排（检测语言 + 翻译 + 持久化）
    ↓ 
[Repository] 调用 ML 引擎 + Room 存储
    ↓ 
[StateFlow] 状态变更通知
    ↓ 
[UI] RecyclerView DiffUtil 自动刷新
```

---

## 总结

| 维度 | 选型结果 | 核心优势 |
|------|---------|---------|
| **语音识别** | SenseVoice + Whisper 双引擎 | 中文 97% 精度 + <0.5s 推理 + 国产机兼容 |
| **翻译模型** | Opus-MT + ONNX Runtime | HuggingFace 开源 + 15-25MB + 200-500ms 推理 |
| **性能** | 冷启动<2s，内存<400MB | 懒加载 + INT8 量化 + 协程异步 |
| **UI 设计** | Soft Luxury Travel 风格 | 玻璃拟态 + 发光效果 + 高对比度 |
| **架构** | Clean Architecture + MVVM + Hilt | Domain 层可单测 + 引擎可替换 + 协程响应式 |

**设计总结**：
- HuggingFace 模型转换、量化、端侧部署全流程 ML 工程能力
- 完全脱离 Google 生态，华为等国产机零兼容风险
- Clean Architecture 分层 + 双引擎 StateFlow 封装
- 玻璃拟态 UI 设计 + 发光动画效果
