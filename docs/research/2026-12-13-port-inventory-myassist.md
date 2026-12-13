# MyAssist → myfit port inventory
Repo: `C:/Users/mikkato/AppData/Local/Temp/myassist` (read-only scan, 2026-12-13). All paths relative to repo root unless noted.

## 0. Module map (settings.gradle.kts)
`rootProject.name = "MyAssist"`. Modules: `:app`, `:core:{model,data,documents,rag,rag-native,files,models,skills,export,migration,media,mcp,mail,calendar,device,report,ui,inference,agent,web,sandbox,sensors}`, `:feature:{summary,mcp,chat,library,files,skills,settings,scanner}`.
KMP pattern: `core/{model,data,inference,agent,sensors,...}` use `kotlin.multiplatform` + AGP plugin `com.android.kotlin.multiplatform.library` (`android-kmp-library` alias) with custom `jvmSharedMain`/`jvmSharedTest` source sets (`jvmSharedMain.dependsOn(commonMain)`; androidMain/jvmMain depend on jvmSharedMain). `jvmToolchain(21)`. Feature modules are plain `com.android.library` + `org.jetbrains.kotlin.plugin.compose`.

## 1. feature/scanner (barcode scanner)
Files (`feature/scanner/src/main/kotlin/ru/myassist/scanner/`):
- `ScannerScreen.kt` (409 lines) — fullscreen QR/barcode scanner Composable.
- `CodeAnalyzer.kt` — zxing-cpp decode layer.
- `MarkingCodeParser.kt` — offline "Честный ЗНАК" (GIS MT) GS1 DataMatrix parser.
- `ScannerAccess.kt` — permission helpers + feature gate const.
- `DocScannerScreen.kt` (388 lines) — document scanner (A4 frame, explicit shutter, `captureHighRes()` to `filesDir/photos/scan-*.jpg`).
- `src/main/AndroidManifest.xml` — `uses-permission CAMERA`, `uses-feature android.hardware.camera required=false`.
- Tests: `src/test/kotlin/ru/myassist/scanner/{CodeAnalyzerTest.kt (96 L), MarkingCodeParserTest.kt (129 L)}` (plain JUnit4, pure JVM — parser/analyzer logic has no Android deps).
- `build.gradle.kts` — `android.library` + `kotlin.compose`; `namespace="ru.myassist.scanner"`, `compileSdk=37`, `compileSdkMinor=2`, `minSdk=31`, JVM 17; deps: `:core:model`, `:core:ui`, core-ktx, activity-compose, compose BOM + ui/graphics/material3, coroutines core+android, **camera-core, camera-camera2, camera-lifecycle, camera-view (NO camera-video)**, **zxing-cpp-android**, junit, tooling.

Gradle aliases (gradle/libs.versions.toml):
```toml
camera = "1.5.1"                      # androidx.camera:camera-{core,camera2,lifecycle,view} version.ref=camera
zb   = "3.2.1"                        # zxing
camera-core = { module = "androidx.camera:camera-core", version.ref = "camera" }
camera-camera2 = { module = "androidx.camera:camera-camera2", version.ref = "camera" }
camera-lifecycle = { module = "androidx.camera:camera-lifecycle", version.ref = "camera" }
camera-view = { module = "androidx.camera:camera-view", version.ref = "camera" }
zxing-cpp-android = { module = "io.github.zxing-cpp:android", version.ref = "zb" }
```
ADR-003 notes (no standalone ADR file; referenced in libs.versions.toml comment line 25, feature/scanner/build.gradle.kts, manifest, and `docs/swarm/2026-12-07/scanner-docs-roulette-faces.md` §"Сканер-каркас" + `media-sensors.md` risk #1):
- Offline scanner: CameraX 1.5.1 + zxing-cpp 3.2.1, Apache-2.0, pinned.
- CameraX deliberately without `camera-video` module (adding it needs owner sign-off — media-sensors.md risk 1).
- Decoding fully on-device ("кадр никуда не отправляется"); no network.
- Camera not mandatory: `uses-feature required=false`; menu item just disabled without camera.
- Fork gate: `const val SCANNER_ENABLED: Boolean = true` in `ScannerAccess.kt:26` (replaced donor `ProductFlags.SCANNER_ENABLED`).
- minSdk: module `minSdk = 31`, `compileSdk = 37` (+`compileSdkMinor = 2`), Java/JVM 17. App manifest bans cleartext; scanner needs only CAMERA permission.

Callback API shape (quoted signatures):
```kotlin
// ScannerScreen.kt:89
@Composable
fun ScannerScreen(
    onClose: () -> Unit,
    onDecoded: (ScanHit) -> Unit,
    modifier: Modifier = Modifier,
)

// DocScannerScreen.kt:75
@Composable
fun DocScannerScreen(
    onClose: () -> Unit,
    onCaptured: (File) -> Unit,
    modifier: Modifier = Modifier,
)

// CodeAnalyzer.kt:10
data class ScanHit(
    val text: String,
    val formatLabel: String,
    val box: Rect,               // androidx.compose.ui.geometry.Rect, normalized 0..1 in preview space
)

// CodeAnalyzer.kt:25 — annotation sent to chat/LLM
fun scanAnnotation(hit: ScanHit): String

// CodeAnalyzer.kt:97 / :110 — decode entry points (call off main thread)
fun decodeImageProxy(proxy: androidx.camera.core.ImageProxy): List<ScanHit>
fun decodeBitmap(bitmap: android.graphics.Bitmap): List<ScanHit>

// ScannerAccess.kt
fun scannerAccessGranted(granted: Boolean): Boolean = granted
fun hasCameraPermission(context: android.content.Context): Boolean
const val SCANNER_ENABLED: Boolean = true
```
Report flow: `ScannerScreen` confirms a code on **two identical detections in consecutive frames** (`lastCandidate == hit.text`), freezes frame (`previewView.bitmap` stop-frame), plays a one-shot sweep animation, then `LaunchedEffect(resultShown) { delay(RESULT_HOLD_MS /*900*/); onDecoded(f) }`. Host wiring (`app/src/main/kotlin/ru/myassist/MainScreen.kt:2321-2324`): `onDecoded = { hit -> pendingScanCode = ru.myassist.scanner.scanAnnotation(hit) }` — annotation lands in pending text → chat, screen auto-closes.

CodeAnalyzer internals: `typealias ZxFormat = BarcodeReader.Format`; `formatLabel(format): String`; `internal val scannerFormats` = QR/MicroQR/rMQR/DataMatrix/Aztec/PDF417/Code128/39/93/Codabar/ITF/EAN-8/13/UPC-A/E; reader = `BarcodeReader(Options(formats, tryHarder=true, tryRotate=true, tryDownscale=true))` lazy singleton; RuntimeException from zxing on broken buffers → empty list (frame skipped); box normalized against rotated (display) frame dims; `frameBoxToPreviewRect(box, frameAspect, viewAspect)` reprojects into `PreviewView` FILL_CENTER coords.

ScannerScreen pipeline details: single `ResolutionSelector` (RATIO_4_3_FALLBACK_AUTO_STRATEGY) shared by Preview+ImageAnalysis so FOV matches; `ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST`; decode on dedicated single-thread daemon executor `"scanner-decode"` + `AtomicBoolean` in-flight guard (analyzer callback on main does only a cheap check; state publication back via `ContextCompat.getMainExecutor`).

MarkingCodeParser: `data class MarkingCode(gtin, serial, keyId, cryptoTailLong, cryptoTailShort, mrcKopecks, gtinChecksumOk, tailKind: TailKind{LONG,SHORT,NONE}, warnings)` with `codeId` ("01"+gtin+"21"+serial) and `looksLikeMarkingCode`; `sealed interface MarkingParseResult { Parsed(code) | PlainGtin(gtin14,kind,checksumOk) | Unknown(reason) }`; `fun parseMarkingCode(raw: String): MarkingParseResult`. Handles GS1 AIs 01/21/8005/91/93/92, GS=ASCII 29; crypto tail never printed into annotations (GIS MT rule: codes not storable/forwardable).

## 2. core/inference (OpenAI-compatible endpoint stack)
KMP module (`jvmSharedMain` only code), `jvmToolchain(21)`, deps: `:core:model`, coroutines-core, `org.json:json` (framework org.json at Android runtime). No Retrofit/OkHttp — **hand-rolled `java.net.HttpURLConnection`**.

### EndpointConfig.kt
```kotlin
data class EndpointConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 300_000,
    val temperature: Double = 0.3,
    val maxTokens: Int = 4_096,
    val reasoningEffort: String? = null,
    val enableThinking: Boolean? = null,        // chat_template_kwargs.enable_thinking (Qwen3 hybrid)
    val contextWindow: Int = DEFAULT_CONTEXT_WINDOW,   // single source of fallback cap
    val capabilities: EngineCapabilities = EngineCapabilities(),
) {
    val apiBase: String get() = EndpointUrl.normalize(baseUrl)
    val configured: Boolean get() = EndpointUrl.isUsable(baseUrl)
    companion object { const val DEFAULT_CONTEXT_WINDOW = 32_768 }
}
```
API key kept in Keystore ciphertext (`SecretCipher`), decrypted only per-request.

### EndpointUrl.kt
`object EndpointUrl` — `normalize(raw): String` (adds `https://` if schemeless; strips trailing `/chat/completions|/completions|/embeddings|/models`; collapses `//`; adds `/v1` only when path empty, dedupes `/v1/v1`; keeps gateway prefix), `chatCompletions(raw)`, `models(raw)`, `isUsable(raw): Boolean`, `isPlainHttpAllowed(raw): Boolean` (http:// only for localhost/127.0.0.1/10.0.2.2/192.168.*/10.*).

### HttpTransport.kt
```kotlin
class HttpTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 300_000,
    private val maxRedirects: Int = 3,
    private val userAgent: String = "MyAssist/0.3 (Android)",
) {
    suspend fun post(url: String, apiKey: String, body: String, accept: String = "application/json"): HttpResponse
    suspend fun get(url: String, apiKey: String, accept: String = "application/json"): HttpResponse
}
class HttpResponse(status, headers, ..., errorText) : AutoCloseable {
    val isSuccess: Boolean; fun header(name: String): String?
    fun input(): InputStream; suspend fun text(limit: Int = 200_000): String
}
```
Manual redirects without leaking `Authorization` to foreign host; cleartext-HTTP gate (second enforcement layer besides manifest); corporate TLS trust-all via `ru.myassist.model.TlsPolicy` (owner policy 2026-12-04, over `CorporateTls`); network faults mapped to `InferenceError.{Network,Protocol,Auth,RateLimit(retryAfter),Server,BadRequest}`.

### ChatEngine.kt
```kotlin
data class EngineCapabilities(val toolCalling: Boolean = false, val vision: Boolean = false,
                              val jsonMode: Boolean = false, val probed: Boolean = false)
interface ChatEngine {
    val id: String; val title: String; val kind: EngineKind
    val contextLimit: Int; val capabilities: EngineCapabilities
    val vmKey: String get() = id       // must change on endpoint/key change (P-4)
    fun stream(request: ChatRequest): Flow<EngineEvent>
}
```
`RemoteChatEngine(config, reasoning=ReasoningMode.BALANCED) : ChatEngine`: `contextLimit = config.contextWindow.takeIf { it > 0 } ?: EndpointConfig.DEFAULT_CONTEXT_WINDOW`; streams via `channelFlow` + `RemoteChatClient.chat(..., onDelta = { trySend(EngineEvent.Token(it)) })`; deep-thinking only when `ReasoningMode.DEEP` (`enableThinking`), else disabled (first-token 1–4s fix).

### ConnectionProbe.kt (probe flow: models → generation → tool calling → JSON mode)
```kotlin
data class ProbeStage(val name: String, val ok: Boolean, val detail: String)
data class ProbeReport(
    val models: List<String> = emptyList(),
    val catalog: List<RemoteModel> = emptyList(),
    val model: String = "", val generation: Boolean = false,
    val toolCalling: Boolean = false, val jsonMode: Boolean = false,
    val latencyMs: Long = 0, val contextTokens: Int = 0,
    val stages: List<ProbeStage> = emptyList(), val error: String? = null,
) { val ok: Boolean get() = generation
    fun capabilities(): EngineCapabilities
    fun summary(): String }

data class ModelChoice(val model: String, val fallback: Boolean, val requested: String)
fun resolveModel(requested: String, available: List<String>): ModelChoice

class ConnectionProbe(private val transport: HttpTransport = HttpTransport()) {
    suspend fun run(config: EndpointConfig,
                    onStage: (suspend (String) -> Unit)? = null): ProbeReport
}
```
Token budgets: `GENERATION_TOKENS=512, TOOL_TOKENS=256, JSON_TOKENS=512`. Generation probe: system «Отвечай одним словом.» + user «Ответь словом: работает», temp 0. Tool probe: declares dummy `ma_ping` function, checks `result.toolCalls.any { it.name == "ma_ping" }`. JSON probe: `responseFormatJson=true`, validates `JSONObject(content)`. `finishReason == "length"` → "модель израсходовала бюджет на рассуждение". Missing requested model → probe first available with `fallback=true` stage note.

### ModelCatalog.kt — model list + context extraction
```kotlin
data class RemoteModel(val id: String, val mode: String = "", val inputTokens: Int = 0,
                       val outputTokens: Int = 0, val reasoning: Boolean = false) {
    val chatCapable: Boolean      // drops mode=embedding|rerank
    fun modelInfo(): ModelInfo
}
class ModelCatalog(private val transport: HttpTransport) {
    suspend fun list(config: EndpointConfig): List<String>
    suspend fun models(config: EndpointConfig): List<RemoteModel>
    companion object { fun parse(body: String): List<String>
                       fun parseModels(body: String): List<RemoteModel> }
}
```
Accepts `{"data":[…]}` or `{"models":[…]}`; `id` fallback `name`; context via `firstPositive(item, CONTEXT_KEYS)`. 401/403→Auth, 404→Protocol, 429→RateLimit(Retry-After).

### ModelInfo.kt — context keys + regulator cap
```kotlin
data class ModelInfo(val id: String, val contextTokens: Int = 0,
                     val paramsLabel: String = "", val typeLabel: String = "диалог")

private val MODEL_INFO_CONTEXT_KEYS = listOf(
    "context_length", "max_model_len", "context_window", "context",
    "max_context_length", "max_input_tokens", "n_ctx")
private val REASONING_KEYS = listOf("reasoning", "supports_reasoning", "thinking")
fun parseModelInfo(id: String, meta: Map<String,String> = emptyMap()): ModelInfo
    // sizes from id suffixes: TOTAL_SIZE_RE \b(\d+(?:\.\d+)?)b\b ; ACTIVE_SIZE_RE -a(\d+...)b\b
fun contextLimitFor(selectedId: String, models: List<RemoteModel>, fallback: Int): Int =
    models.firstOrNull { it.id == selectedId.trim() }?.inputTokens?.takeIf { it > 0 } ?: fallback
fun clampContextToCap(previous: Int, cap: Int, defaultCap: Int): Int =
    previous.coerceAtMost(cap.takeIf { it > 0 } ?: defaultCap).coerceAtLeast(0)
```
W6 fix: cap taken from the **confirmed selected** model, not first in list.

### Context trimming (chat history → window)
Owner module: `feature/chat/src/main/kotlin/ru/myassist/chat/ChatContext.kt` (single arithmetic; token estimator = `DocTokens.estimate` from `:core:documents`, ~3.2 chars/token):
```kotlin
object ChatContext {
    private const val PER_MESSAGE_TOKENS = 4
    private const val REQUEST_OVERHEAD_TOKENS = 16
    fun estimatePrompt(systemPrompt: String, messages: List<ChatMessage>): Int
    fun replyReserveTokens(contextLimit: Int): Int =
        minOf(contextLimit / 4, 2_048).coerceAtLeast(256)
    fun trimHistory(history: List<ChatMessage>, systemPrompt: String,
                    currentTokens: Int, contextLimit: Int): List<ChatMessage>
        // keeps tail of history that fits: limit - replyReserve - system - current - overhead;
        // always keeps >=1 last message
    fun agentHistoryChars(contextWindow: Int): Int =
        DocTokens.tokensToChars((contextWindow * 0.6).toInt()).coerceAtLeast(8_000)
}
```
Callers: `ChatViewModel.kt:1092` (both plain-chat and agent branches now use window-aware trim — B6), `app/AgentWeb.kt:122` (`trimHistory`) and `:156` (`agentHistoryChars(config.contextWindow)`); `contextLimitFor`/`clampContextToCap` used in `app/SettingsHost.kt:313,322` on model confirm; UI meter `ChatViewModel.state.contextLimit` re-read per send via `contextLimitProvider` (MainScreen.kt:1625 → `current.contextLimit`). `outputBudget(): Int = (engine.contextLimit / 4).coerceIn(1_024, 16_384)` (ChatViewModel.kt:1766).

## 3. core/mcp
Plain android.library (namespace `ru.myassist.mcp`, compileSdk 37/minSdk 31, JVM 17). Deps: coroutines-core, `:core:data` (SqlDb + SecretCipher), tests: junit + `org.json:json` + `org.xerial:sqlite-jdbc:3.41.2.2`. Files: `McpClient.kt`, `McpModels.kt`, `McpRepository.kt`, `McpChatTools.kt`, `GatewayClient.kt` (all `core/mcp/src/main/kotlin/ru/myassist/mcp/`).

- **Transport: Streamable HTTP JSON-RPC 2.0 over raw `HttpURLConnection` POST** — `Accept: application/json, text/event-stream`; handles both plain JSON and SSE-wrapped bodies (`parseMcpBody`); `Mcp-Session-Id` header captured/replayed; protocolVersion `"2025-06-18"`, clientInfo name `ma-agent` v0.4. Flow: `initialize()` → `notify("notifications/initialized")` → `listTools(): Result<List<McpTool>>` → `callTool(toolName, arguments: JSONObject): Result<String>`. Timeouts connect 10s/read 60s; response body bounded at `MAX_RESPONSE_BYTES = 8 MiB` (throws on overflow via `readBoundedText`).
- **Config shape** `data class McpServer(id, name, url, token, username, enabled, toolsCache, authScheme /*"bearer"|"oauth"*/, chatReadToolsOnly, exposedToChat)`; auth: non-blank `username` → HTTP Basic (`username:token`), else `"${authHeader(authScheme)} $token"`. `toString()` masks token (`maskToken`: first 4 chars + «…»). `slug()` / `qualifiedToolName(tool)` → `mcp_<slug>_<tool>` ≤64 chars, `[A-Za-z0-9_-]`.
- **Persistence**: NOT Room/DB — `McpRepository(context)` stores JSON array in SharedPreferences `"ma_mcp"/"servers"`; OAuth/plain tokens encrypted with `SecretCipher` (Android Keystore) under prefix `enc:v1:` before persist, decrypted on read; failed decrypt keeps ciphertext (never overwrites with empty). `toolsCache` = cached `tools/list` JSON refreshed by «Проверить» button so chat spec() never hits network.
- **Chat registration**: `class McpChatTools(servers: () -> List<McpServer>)` — `definitions(): JSONArray` builds OpenAI `tools` specs from cache (read-only tools only; `looksWriteLike` heuristic filter unless `chatReadToolsOnly` literal whitelist), `hasTools(): Boolean`, `suspend fun execute(qualifiedName, arguments): String` routes back to `McpClient`. Instantiated in `app/src/main/kotlin/ru/myassist/ToolRegistryFactory.kt:93` and merged into `feature/chat/ToolRegistry.kt` spec+dispatch `when`.

## 4. core/sensors + core/data + app shell
- **Storage: raw SQLite, no Room/SQLDelight.** `core/data/src/androidMain/kotlin/AgentDb.kt` (411 lines) — `class AgentDb(context) : SQLiteOpenHelper(..., VERSION)` (VERSION currently 16), WAL via `onConfigure.enableWriteAheadLogging()`. Migration pattern: versioned schema objects `object XxxSchemaVNN { val statements: List<String> }` in `jvmSharedMain` (idempotent `IF NOT EXISTS` SQL), called from both `onCreate` and `onUpgrade { if (oldVersion < NN) }`, host-tested against real SQLite (`org.xerial:sqlite-jdbc` in tests). Existing: RagSchemaV10/V11, TelemostSchemaV12, ToolAuditSchemaV13, CodeSkillSchemaV14, NotesSchemaV15, DocScanSchemaV16. FTS4 used (FTS5 banned by v11 precedent). Settings: `SettingsRepository`/`SettingsKv` (SharedPreferences KV); secrets: `SecretCipher`/`SecretCodec` (Keystore).
- **DI: no framework.** Manual composition root `class AppContainer(private val app: Application)` in `app/src/main/kotlin/ru/myassist/AgentApp.kt:234` (lazy singletons). No Hilt/Koin/@Inject anywhere (verified by grep).
- **Navigation: no androidx.navigation.** Single-Activity Compose (`MainActivity` → `setContent`), tab state + full-screen overlays via `Saver`-backed bits in `app/src/main/kotlin/ru/myassist/Overlays.kt` (e.g. `scannerOpen`, `docScanOpen`) rendered by `MainScreen.kt`.
- **core/sensors**: KMP, jvmSharedMain = pure-Kotlin metrology (NoiseMeter, AWeighting, Leq, Fft, SpectrumScale, CompassEngine, Barometer, ElevationSource, GnssSatellites, GeoMath, SensorCsvFormat, SensorInterpret, SensorLogPurge, SettlementCache, `SensorTools.kt` = agent tool defs), androidMain thin wrappers (AndroidSensorHost/SensorManager, AudioCapture, GnssSatelliteSource, VendorLight, SensorLogService=FGS). Pattern for porting sensor-backed features (e.g. step/heart data): ports in jvmShared + androidMain impls, JVM-tested.
- **core/ui** (`core/ui/src/main/kotlin/ru/myassist/ui/`, android.library + compose + haze): `MaTheme.kt` (`fun MaTheme(...)` at :530; palettes `MaPalettes.{light,dark,amoled}` owned by `:core:model` → `MaColorScheme`), `MaColorScheme`, `MaGlass.kt` (haze glassmorphism `hazeEffect`; RenderEffect safe since minSdk 31), `MaContour.kt`, `MaConfirm.kt`, `MaOverlayScreen.kt`, `MaShell.kt`, `MaSection.kt`, `MaIcons.kt` (icon set), `MaLogo.kt`, `MaText.kt` (typography scale `MaText.meta` etc.), `MaWindowSize.kt`.

## 5. Build system (exact versions)
- Gradle wrapper **9.8.2** (`gradle/wrapper/gradle-wrapper.properties`).
- AGP **9.5.1**; Kotlin **2.4.21**; compose-multiplatform **1.12.2** (desktop port pin, unused by Android app); Compose BOM **2026.09.00**; material3 pinned **1.5.0-rc01** (expressive API); haze 1.6.10; core-ktx 1.19.1; activity-compose 1.13.0; lifecycle 2.11.0; coroutines 1.11.0; junit 4.13.2; workManager 2.11.0; documentfile 1.1.0; org.json 20240303; vosk 0.3.75; pdfbox-android 2.0.27.0; poi 5.4.1; camera 1.5.1; zxing-cpp zb 3.2.1; androidx-test ext-junit 1.2.1 / runner 1.6.2; sqlite-jdbc 3.41.2.2 (tests only); test toolchain `jvmToolchain(21)`, app/library JVM target 17.
- app/build.gradle.kts: `namespace="ru.myassist"`, `applicationId="ru.myassist"`, **minSdk 31, targetSdk 36, compileSdk 37 (+compileSdkMinor 2)**, versionCode 11 / versionName 0.3.8, `abiFilters arm64-v8a` (override `-PmaAbis=...`), buildTypes debug/release + custom `check`, signing via `tools/.secrets/keystore.properties`, `buildConfig=true`, `testInstrumentationRunner="androidx.test.runner.AndroidJUnitRunner"`.
- gradle.properties: `-Xmx3g`, parallel, caching, `android.useAndroidX=true`, `android.nonTransitiveRClass=true`.
- Repos: google + mavenCentral + **jitpack.io** (only needed for sherpa-onnx; not needed by scanner/inference/mcp).
- Test stack: JUnit4 host tests (`withHostTest {}` in KMP modules; plain `src/test` in android-lib modules), `kotlinx-coroutines-test`, instrumented: `androidx.compose.ui:ui-test-junit4` + `androidx.test.ext:junit` + `androidx.test:runner`; real-SQLite JVM tests via sqlite-jdbc; `tests/golden` data dir.

## Port notes for myfit
- Scanner module is self-contained: only `:core:model` + `:core:ui` coupling (`MaIcons`, `MaText`), trivially swappable; `ScanHit`/`scanAnnotation`/`decodeImageProxy` port 1-1.
- Inference stack is source-set-pure (`jvmSharedMain`, deps: coroutines-core + org.json only) — directly reusable for a calorie-AI/LLM endpoint with zero Android imports.
- McpClient/Repository carry `android.util.Base64`/`Log`/Context deps (androidMain-flavored) — need light abstraction if reused.
- Storage: expect a hand-rolled SQLiteOpenHelper + versioned schema-statement objects, not Room — myfit TЗ should mirror the `XxxSchemaVNN.statements` pattern.
