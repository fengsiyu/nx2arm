package com.nx.android.input

import android.view.KeyEvent
import org.json.JSONObject
import java.io.File

/**
 * 物理手柄 / 蓝牙遥控器的逐键重映射。
 *
 * 为什么放在 App 这一层，而不是改游戏运行库：游戏页的 [com.nx.android.game.GameActivity] 把
 * Android 的按键事件按原样送给宿主（`Native.key`），宿主的 `key_bit()` 是一张写死的静态表
 * （只留了一个「面键按位置 / 按印字」的开关）。在这里把按键翻译好再送下去，已经移植好的
 * 游戏数据包（包括用户的王国之泪）**不用重新构建运行库**，改键立刻生效。
 *
 * 与宿主保持同一套语义：来源 [sourceOf] 是「这个物理键在宿主出厂表里本来会变成哪个游戏键」，
 * 编码 [keyCodeOf] 是「这个游戏键要送哪个 Android keyCode 宿主才认得」——两张都跟宿主的
 * `front_android.c:key_bit()` 对齐，并跟着它的 `labels`（面键按位置 / 按印字）开关一起变。
 * 因此盖世小鸡超新星这类 XBOX / Switch 双模式手柄，在两种模式下都能正确改键：换模式后
 * 按同一个物理键，抓到的是它在该模式下实际触发的游戏键，不会张冠李戴。
 *
 * 映射表可以是「全局」（所有手柄共用）或「按设备」（PadProfileKey 的档案键，一只手柄一份），
 * 按设备优先、全局兜底。没写进表的物理键保持出厂行为；写成 [DISABLED] 的就是禁用。
 */
object PadRemap {

    /** 禁用标记：这个物理键按住也不发给游戏。 */
    const val DISABLED = "__disabled__"

    /** 宿主的 16 个游戏键，顺序与展示顺序一致（面键、肩键、扳机、摇杆、加减、十字键）。 */
    val TARGETS: List<String> = listOf(
        "a", "b", "x", "y",
        "l", "r", "zl", "zr",
        "ls", "rs",
        "plus", "minus",
        "up", "down", "left", "right",
    )

    /** 一个词是合法的目标吗（绑定表或禁用）。 */
    fun isValidTarget(target: String): Boolean = target == DISABLED || target in TARGETS

    /** 一个词是合法的物理键来源吗（出厂游戏键名，或 `key:<Android keyCode>` 兜底）。 */
    fun isKnownSource(source: String): Boolean =
        source in TARGETS || (source.startsWith("key:") && source.removePrefix("key:").toIntOrNull()?.let { it > 0 } == true)

    /** 非常规键（电视遥控器、键盘等）的来源编码。 */
    fun keySource(keyCode: Int): String = "key:$keyCode"

    /**
     * 一键校准用的面键顺序：让玩家按手柄上印刷的 A/B/X/Y 各一次，
     * 把每颗键实际发出的 [sourceOf] 指向同名的游戏键，得到「印刷 = 游戏提示」的映射。
     * 与手柄内部上报顺序、面键按位置/按印字都无关，因此不受固件错位影响。
     */
    val CALIBRATION_FACE: List<String> = listOf("a", "b", "x", "y")

    /**
     * 出厂表：这个 Android keyCode 在宿主里本来会变成哪个游戏键。
     *
     * 与 `front_android.c:key_bit()` 逐项对应：`labels` 决定四颗面键按位置还是按印字解释，
     * 其余按键两种模式一样。返回 null 表示宿主本来不认这个键。
     */
    fun factoryTarget(keyCode: Int, labels: Boolean): String? = when {
        labels && keyCode == KeyEvent.KEYCODE_BUTTON_A -> "a"
        labels && keyCode == KeyEvent.KEYCODE_BUTTON_B -> "b"
        labels && keyCode == KeyEvent.KEYCODE_BUTTON_X -> "x"
        labels && keyCode == KeyEvent.KEYCODE_BUTTON_Y -> "y"
        else -> when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> "b"
            KeyEvent.KEYCODE_BUTTON_B -> "a"
            KeyEvent.KEYCODE_BUTTON_X -> "y"
            KeyEvent.KEYCODE_BUTTON_Y -> "x"
            KeyEvent.KEYCODE_BUTTON_L1 -> "l"
            KeyEvent.KEYCODE_BUTTON_R1 -> "r"
            KeyEvent.KEYCODE_BUTTON_L2 -> "zl"
            KeyEvent.KEYCODE_BUTTON_R2 -> "zr"
            KeyEvent.KEYCODE_BUTTON_THUMBL -> "ls"
            KeyEvent.KEYCODE_BUTTON_THUMBR -> "rs"
            KeyEvent.KEYCODE_BUTTON_START -> "plus"
            KeyEvent.KEYCODE_BUTTON_SELECT -> "minus"
            KeyEvent.KEYCODE_DPAD_UP -> "up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "right"
            else -> null
        }
    }

    /**
     * 这个物理键在绑定表里的身份：优先宿主出厂表里的游戏键名（跨固件、跨模式稳定），
     * 宿主不认的键（遥控器的确认键、音量键、数字键……）退回 `key:<keyCode>`。
     */
    fun sourceOf(keyCode: Int, labels: Boolean): String =
        factoryTarget(keyCode, labels) ?: keySource(keyCode)

    /** 系统菜单键：宿主用它们开合暂停菜单，永远原样转发，不参与改键（否则玩家就回不了菜单了）。 */
    fun isSystemKey(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_BACK ||
        keyCode == KeyEvent.KEYCODE_BUTTON_MODE ||
        keyCode == KeyEvent.KEYCODE_MENU

    /**
     * 目标游戏键 → 送宿主的 Android keyCode（[factoryTarget] 的反函数）。
     *
     * 例如目标 `a`：按位置（labels=false）时宿主把 BUTTON_B 当 A，按印字（labels=true）
     * 时把 BUTTON_A 当 A，两张表各自对应。
     */
    fun keyCodeOf(target: String, labels: Boolean): Int = when (target) {
        "a" -> if (labels) KeyEvent.KEYCODE_BUTTON_A else KeyEvent.KEYCODE_BUTTON_B
        "b" -> if (labels) KeyEvent.KEYCODE_BUTTON_B else KeyEvent.KEYCODE_BUTTON_A
        "x" -> if (labels) KeyEvent.KEYCODE_BUTTON_X else KeyEvent.KEYCODE_BUTTON_Y
        "y" -> if (labels) KeyEvent.KEYCODE_BUTTON_Y else KeyEvent.KEYCODE_BUTTON_X
        "l" -> KeyEvent.KEYCODE_BUTTON_L1
        "r" -> KeyEvent.KEYCODE_BUTTON_R1
        "zl" -> KeyEvent.KEYCODE_BUTTON_L2
        "zr" -> KeyEvent.KEYCODE_BUTTON_R2
        "ls" -> KeyEvent.KEYCODE_BUTTON_THUMBL
        "rs" -> KeyEvent.KEYCODE_BUTTON_THUMBR
        "plus" -> KeyEvent.KEYCODE_BUTTON_START
        "minus" -> KeyEvent.KEYCODE_BUTTON_SELECT
        "up" -> KeyEvent.KEYCODE_DPAD_UP
        "down" -> KeyEvent.KEYCODE_DPAD_DOWN
        "left" -> KeyEvent.KEYCODE_DPAD_LEFT
        "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
        else -> 0
    }

    /**
     * 把一个按键事件翻译后送宿主：返回要送的 Android keyCode，null 表示这个键被禁用、就地吃掉。
     *
     * 只有表里明确改过的键才会被翻译；没改过的键（包括宿主不认、但文字输入要用的 ENTER / DEL
     * 等键）一律原样转发，保证不改变原有行为。系统菜单键也原样转发。
     */
    fun translate(keyCode: Int, bindings: Map<String, String>, labels: Boolean): Int? {
        if (isSystemKey(keyCode)) return keyCode
        val target = bindings[sourceOf(keyCode, labels)] ?: return keyCode
        if (target == DISABLED) return null
        return keyCodeOf(target, labels).takeIf { it != 0 } ?: keyCode
    }

    /** 主机当前生效的面键开关：数据包 settings.txt 的 labels= 优先，否则读 env.txt 写进来的环境变量。 */
    fun labelsOf(settingsFile: File?): Boolean {
        if (settingsFile != null && settingsFile.isFile) {
            val line = runCatching { settingsFile.readLines() }.getOrNull()
                ?.firstOrNull { it.trim().startsWith("labels=") }
            if (line != null) {
                val v = line.trim().removePrefix("labels=").trim().toIntOrNull()
                if (v != null) return v != 0
            }
        }
        val env = System.getenv("DM_PAD_LABEL") ?: System.getenv("DM_PAD_XBOX")
        return env?.toIntOrNull()?.let { it != 0 } == true
    }

    /** 绑定表的持久化：一份全局 + 一只手柄一份，存在 App 自己的目录（不进数据包）。 */
    class Store(private val file: File) {

        data class Config(
            val global: Map<String, String> = emptyMap(),
            val devices: Map<String, Map<String, String>> = emptyMap(),
        )

        private val backup: File get() = File(file.parentFile, file.name + ".bak")
        /** 每个按键事件都要查表，缓存一份在内存里（写的时候同步更新），避免每次读磁盘。 */
        @Volatile private var cached: Config? = null

        @Synchronized fun load(): Config {
            cached?.let { return it }
            val config = loadFromDisk()
            cached = config
            return config
        }

        @Synchronized fun save(config: Config) {
            runCatching { file.parentFile?.mkdirs() }
            val encoded = encode(config)
            runCatching { backup.writeText(encoded) }
            runCatching { file.writeText(encoded) }
            cached = config
        }

        private fun loadFromDisk(): Config {
            val raw = readTextOrNull(file) ?: return Config()
            val decoded = runCatching { decode(raw) }.getOrNull()
            if (decoded != null) return decoded
            val rawBackup = readTextOrNull(backup)
            val recovered = rawBackup?.let { runCatching { decode(it) }.getOrNull() }
            if (recovered != null) {
                runCatching { file.writeText(rawBackup) }
                return recovered
            }
            return Config()
        }

        /** 给某只手柄用的表：按设备的优先，没有就回落到全局。 */
        fun bindingsOf(config: Config, profileKey: String?): Map<String, String> {
            if (profileKey != null) config.devices[profileKey]?.let { return it }
            return config.global
        }

        /** 单独取某个作用域的表（scope 为 null 就是全局）。 */
        fun scopeOf(config: Config, scope: String?): Map<String, String> =
            if (scope == null) config.global else config.devices[scope].orEmpty()

        /** 写回某个作用域（传空表就是删掉这只设备的专属表，回落到全局）。 */
        fun withScope(config: Config, scope: String?, bindings: Map<String, String>): Config {
            val clean = clean(bindings)
            return if (scope == null) {
                config.copy(global = clean)
            } else {
                val devices = LinkedHashMap(config.devices)
                if (clean.isEmpty()) devices.remove(scope) else devices[scope] = clean
                config.copy(devices = devices)
            }
        }

        /** 过滤掉脏来源和脏目标，避免坏配置影响游戏。 */
        fun clean(bindings: Map<String, String>): Map<String, String> =
            bindings.toSortedMap().mapNotNull { (source, target) ->
                if (isKnownSource(source) && isValidTarget(target)) source to target else null
            }.toMap()

        fun encode(config: Config): String {
            val root = JSONObject().put("version", 1)
            val global = JSONObject(); clean(config.global).forEach { (k, v) -> global.put(k, v) }
            root.put("global", global)
            val devices = JSONObject()
            config.devices.toSortedMap().forEach { (key, bindings) ->
                val entry = JSONObject(); clean(bindings).forEach { (k, v) -> entry.put(k, v) }
                devices.put(key, entry)
            }
            root.put("devices", devices)
            return root.toString()
        }

        fun decode(raw: String): Config {
            val root = JSONObject(raw)
            require(root.optInt("version", -1) == 1) { "Unsupported pad remap schema" }
            fun readTable(obj: JSONObject?): Map<String, String> {
                if (obj == null) return emptyMap()
                val out = linkedMapOf<String, String>()
                for (key in obj.keys()) {
                    val value = obj.optString(key)
                    if (isKnownSource(key) && isValidTarget(value)) out[key] = value
                }
                return out
            }
            val devices = linkedMapOf<String, Map<String, String>>()
            val devObj = root.optJSONObject("devices")
            if (devObj != null) for (key in devObj.keys()) {
                val table = readTable(devObj.optJSONObject(key))
                if (table.isNotEmpty()) devices[key] = table
            }
            return Config(global = readTable(root.optJSONObject("global")), devices = devices)
        }

        private fun readTextOrNull(target: File): String? =
            if (!target.isFile) null else runCatching { target.readText() }.getOrNull()

        /** 与这份配置同目录下的「我的预设」存储。 */
        fun presetStore(): PresetStore = PresetStore(File(file.parentFile, "pad_remap_preset.json"))
    }

    /**
     * 用户自己保存的「一键预设」：把已经实测调好的一份改键存起来，换机 / 清数据 / 重装后
     * 一键恢复，不用再逐键抓一遍。存在 App 自己的目录，跟 [Store] 同样带 .bak 兜底。
     */
    class PresetStore(private val file: File) {
        private val backup: File get() = File(file.parentFile, file.name + ".bak")

        fun load(): Map<String, String> {
            val raw = readTextOrNull(file) ?: readTextOrNull(backup) ?: return emptyMap()
            return runCatching {
                val obj = JSONObject(raw)
                require(obj.optInt("version", -1) == 1)
                val table = obj.optJSONObject("bindings") ?: return@runCatching emptyMap()
                val out = linkedMapOf<String, String>()
                for (key in table.keys()) {
                    val value = table.optString(key)
                    if (isKnownSource(key) && isValidTarget(value)) out[key] = value
                }
                out
            }.getOrDefault(emptyMap())
        }

        fun save(bindings: Map<String, String>) {
            runCatching { file.parentFile?.mkdirs() }
            val obj = JSONObject().put("version", 1)
            val table = JSONObject()
            bindings.toSortedMap().forEach { (k, v) ->
                if (isKnownSource(k) && isValidTarget(v)) table.put(k, v)
            }
            obj.put("bindings", table)
            val encoded = obj.toString()
            runCatching { backup.writeText(encoded) }
            runCatching { file.writeText(encoded) }
        }

        fun clear() {
            runCatching { file.delete() }
            runCatching { backup.delete() }
        }

        private fun readTextOrNull(target: File): String? =
            if (!target.isFile) null else runCatching { target.readText() }.getOrNull()
    }
}
