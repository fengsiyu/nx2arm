package com.nx.android.input.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import com.nx.android.R
import com.nx.android.core.ui.theme.NxPalette
import com.nx.android.input.GamepadScan
import com.nx.android.input.PadRemap

/** 一个游戏键在界面上怎么称呼（A/B/X/Y 用 NS 的位置名，玩家在王国之泪里看到的就是这套）。 */
private fun targetName(target: String): String = when (target) {
    "a" -> "A"; "b" -> "B"; "x" -> "X"; "y" -> "Y"
    "l" -> "L"; "r" -> "R"; "zl" -> "ZL"; "zr" -> "ZR"
    "ls" -> "L3"; "rs" -> "R3"
    "plus" -> "+"; "minus" -> "−"
    "up" -> "↑"; "down" -> "↓"; "left" -> "←"; "right" -> "→"
    else -> target
}

/**
 * 物理键来源怎么称呼：按它对应的 Android keyCode 报出物理位置（下/右/左/上）。
 * 不用写死 a/b/x/y 的位置词——同一 source 名在「按位置 / 按印字」下对应的物理键是相反的，
 * 用 keyCodeOf(source, labels) 反查当前面键模式下的真实物理位置，两种模式都不会标反。
 */
private fun sourceName(source: String, labels: Boolean): String {
    if (source in PadRemap.TARGETS) {
        val pos = when (PadRemap.keyCodeOf(source, labels)) {
            KeyEvent.KEYCODE_BUTTON_A -> "下"
            KeyEvent.KEYCODE_BUTTON_B -> "右"
            KeyEvent.KEYCODE_BUTTON_X -> "左"
            KeyEvent.KEYCODE_BUTTON_Y -> "上"
            else -> null
        }
        if (pos != null) return pos
    }
    return when (source) {
        "l" -> "L"; "r" -> "R"; "zl" -> "ZL"; "zr" -> "ZR"
        "ls" -> "L3"; "rs" -> "R3"
        "plus" -> "+"; "minus" -> "−"
        "up" -> "↑"; "down" -> "↓"; "left" -> "←"; "right" -> "→"
        else -> source.removePrefix("key:").toIntOrNull()
            ?.let { runCatching { KeyEvent.keyCodeToString(it) }.getOrNull()?.removePrefix("KEYCODE_") }
            ?: source
    }
}

/**
 * 物理手柄 / 蓝牙遥控器的逐键改键面板。
 *
 * 开着的时候游戏页把物理按键喂给 [onRegisterCapture] 注册的回调，不送进游戏，所以按一下就能抓到
 * 这个键；改完立刻生效，不用重启游戏、也不用重建运行库。配置存在 App 自己的目录里，按手柄分开
 * 记（也支持「全部手柄通用」），不随数据包走。
 */
@Composable
fun PadRemapScreen(
    store: PadRemap.Store,
    labels: Boolean,
    onRegisterCapture: (((KeyEvent) -> Boolean)?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val devices by GamepadScan.devices.collectAsState()
    var config by remember { mutableStateOf(store.load()) }
    /** null = 全部手柄通用；其余是 PadProfileKey */
    var scope by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf<String?>(null) }
    /** 校准中：还剩哪些印刷键要按（首元素即当前目标）；null = 普通单键抓键。 */
    var calibration by remember { mutableStateOf<List<String>?>(null) }
    var calibMap by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var notice by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var showPresets by remember { mutableStateOf(false) }
    val presetStore = remember(store) { store.presetStore() }
    var myPreset by remember { mutableStateOf(presetStore.load()) }

    /** 把一张表应用到当前作用域；「全部手柄」下会连同设备专属表一起重置，保证预设一定生效。 */
    fun applyPreset(table: Map<String, String>) {
        val updated = if (scope == null) PadRemap.Store.Config(global = table)
        else store.withScope(store.load(), scope, table)
        store.save(updated)
        config = updated
        notice = null
        showPresets = false
    }

    val bindings = store.scopeOf(config, scope)
    /** 这个作用域实际生效的表（按设备的没有绑定就回落全局） */
    val effective = store.bindingsOf(config, scope)

    // 面板打开时重扫一遍：手柄可能刚连上或刚换过模式（设备 id / 档案键会变）
    DisposableEffect(context) {
        GamepadScan.refreshNow(context)
        onDispose {}
    }

    /** 取消当前抓键 / 校准。 */
    fun cancelCapture() {
        capturing = null
        calibration = null
        calibMap = emptyMap()
    }

    BackHandler(enabled = true) {
        if (capturing != null) cancelCapture() else onClose()
    }

    // 抓键期间由 GameActivity 把物理按键送进来；非抓键期间面板本身吃掉物理键，不让它们进游戏
    DisposableEffect(capturing, scope, labels) {
        val target = capturing
        if (target == null) {
            onRegisterCapture(null)
            onDispose { onRegisterCapture(null) }
        } else {
            val activeScope = scope
            val calibQueue = calibration
            onRegisterCapture capture@{ event ->
                if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return@capture true
                if (PadRemap.isSystemKey(event.keyCode)) return@capture true
                val source = PadRemap.sourceOf(event.keyCode, labels)
                if (calibQueue != null) {
                    // 一键校准：把这颗印刷键的 source 指派给同名游戏键，依次抓完 CALIBRATION_FACE
                    val next = calibMap + (source to target)
                    val rest = calibQueue.drop(1)
                    calibMap = next
                    calibration = rest.ifEmpty { null }
                    capturing = rest.firstOrNull()
                    if (rest.isEmpty()) {
                        val updated = if (activeScope == null) PadRemap.Store.Config(global = next)
                        else store.withScope(store.load(), activeScope, next)
                        store.save(updated)
                        config = updated
                        presetStore.save(next)
                        myPreset = presetStore.load()
                        notice = context.getString(R.string.pad_remap_calib_done)
                    }
                    true
                } else {
                    val current = store.load()
                    val existing = store.scopeOf(current, activeScope)
                    val previous = existing[source]
                    val updated = store.withScope(current, activeScope, existing + (source to target))
                    store.save(updated)
                    config = updated
                    capturing = null
                    notice = if (previous != null && previous != target) {
                        context.getString(R.string.pad_remap_reassigned, sourceName(source, labels), targetName(previous), targetName(target))
                    } else {
                        context.getString(R.string.pad_remap_bound, sourceName(source, labels), targetName(target))
                    }
                    true
                }
            }
            onDispose { onRegisterCapture(null) }
        }
    }

    Box(
        modifier.fillMaxSize().background(NxPalette.Background),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().height(52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { if (capturing != null) cancelCapture() else onClose() }) {
                    Icon(
                        if (capturing != null) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close,
                        stringResource(R.string.common_close),
                        tint = Color.White,
                    )
                }
                Text(
                    stringResource(R.string.pad_remap_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = NxPalette.Brand,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showPresets = true }) {
                    Text(stringResource(R.string.pad_remap_preset), color = NxPalette.Brand)
                }
                TextButton(onClick = { confirmReset = true }) {
                    Text(stringResource(R.string.pad_remap_reset), color = NxPalette.Cream)
                }
            }
            Text(
                stringResource(
                    R.string.pad_remap_hint,
                    stringResource(if (labels) R.string.pad_layout_label else R.string.pad_layout_position),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = NxPalette.Cream.copy(alpha = 0.75f),
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            )

            // 作用域：全局 + 当前接着的每一只手柄
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScopeChip(
                    label = stringResource(R.string.pad_remap_global),
                    selected = scope == null,
                    onClick = { scope = null; notice = null },
                )
                devices.forEach { d ->
                    ScopeChip(
                        label = d.name,
                        selected = scope == d.profileKey,
                        onClick = { scope = d.profileKey; notice = null },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (scope != null && bindings.isEmpty()) {
                Text(
                    stringResource(R.string.pad_remap_inherit),
                    style = MaterialTheme.typography.bodySmall,
                    color = NxPalette.Cream.copy(alpha = 0.7f),
                )
            }
            if (scope == null && config.devices.isNotEmpty()) {
                Text(
                    stringResource(R.string.pad_remap_device_override),
                    style = MaterialTheme.typography.bodySmall,
                    color = NxPalette.Building,
                )
            }
            if (notice != null) {
                Text(
                    notice!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = NxPalette.Building,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                )
            }

            // 16 个游戏键，一行一个：目标键 ← 哪个物理键
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PadRemap.TARGETS.forEach { target ->
                    val boundSource = effective.entries.firstOrNull { it.value == target }?.key
                    val isCustom = boundSource != null && bindings.containsKey(boundSource)
                    Surface(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)),
                        color = NxPalette.Surface,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                targetName(target),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = NxPalette.Cream,
                                modifier = Modifier.width(36.dp),
                            )
                            Text(
                                "←",
                                color = NxPalette.Cream.copy(alpha = 0.6f),
                                modifier = Modifier.padding(end = 10.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (boundSource == null) stringResource(R.string.pad_remap_unbound)
                                    else sourceName(boundSource, labels),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isCustom) NxPalette.Brand else NxPalette.Cream,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (isCustom) {
                                    Text(
                                        stringResource(R.string.pad_remap_custom),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NxPalette.Cream.copy(alpha = 0.6f),
                                    )
                                }
                            }
                            if (boundSource != null) {
                                TextButton(onClick = {
                                    val current = store.load()
                                    val updated = store.withScope(current, scope, store.scopeOf(current, scope) - boundSource)
                                    store.save(updated)
                                    config = updated
                                    notice = context.getString(R.string.pad_remap_reset_one, targetName(target))
                                }) {
                                    Text(stringResource(R.string.pad_remap_clear), color = NxPalette.Cream.copy(alpha = 0.7f))
                                }
                                TextButton(onClick = {
                                    val current = store.load()
                                    val updated = store.withScope(
                                        current, scope, store.scopeOf(current, scope) + (boundSource to PadRemap.DISABLED),
                                    )
                                    store.save(updated)
                                    config = updated
                                    notice = context.getString(R.string.pad_remap_disabled, sourceName(boundSource, labels))
                                }) {
                                    Text(stringResource(R.string.pad_remap_disable), color = NxPalette.Cream.copy(alpha = 0.7f))
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            OutlinedButton(onClick = { capturing = target; notice = null }) {
                                Text(stringResource(R.string.pad_remap_bind))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.pad_remap_disable_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = NxPalette.Cream.copy(alpha = 0.65f),
                )
                val disabled = effective.entries.filter { it.value == PadRemap.DISABLED }.map { it.key }
                if (disabled.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.pad_remap_disabled_keys),
                        style = MaterialTheme.typography.labelMedium,
                        color = NxPalette.Building,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        disabled.forEach { source ->
                            OutlinedButton(onClick = {
                                val current = store.load()
                                val updated = store.withScope(current, scope, store.scopeOf(current, scope) - source)
                                store.save(updated)
                                config = updated
                                notice = context.getString(R.string.pad_remap_reset_one, sourceName(source, labels))
                            }) {
                                Text("${sourceName(source, labels)} ×")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        // 抓键覆盖层：提示玩家按一下物理键
        if (capturing != null) {
            Box(
                Modifier.fillMaxSize().background(Color(0xCC101318)).clickable {},
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = NxPalette.Surface,
                    modifier = Modifier.padding(24.dp).fillMaxWidth(),
                ) {
                    Column(
                        Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            if (calibration != null) stringResource(
                                R.string.pad_remap_calib_listening,
                                targetName(capturing!!),
                                PadRemap.CALIBRATION_FACE.size - calibration!!.size + 1,
                                PadRemap.CALIBRATION_FACE.size,
                            ) else stringResource(R.string.pad_remap_listening, targetName(capturing!!)),
                            style = MaterialTheme.typography.titleMedium,
                            color = NxPalette.Cream,
                        )
                        Text(
                            stringResource(
                                if (calibration != null) R.string.pad_remap_calib_hint
                                else R.string.pad_remap_listening_hint,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = NxPalette.Cream.copy(alpha = 0.7f),
                        )
                        Button(onClick = { cancelCapture() }) {
                            Text(stringResource(R.string.common_cancel))
                        }
                    }
                }
            }
        }

        if (confirmReset) {
            AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text(stringResource(R.string.pad_remap_reset)) },
                text = { Text(stringResource(if (scope == null) R.string.pad_remap_reset_confirm_all else R.string.pad_remap_reset_confirm)) },
                confirmButton = {
                    TextButton(onClick = {
                        // 「全部手柄」下必须连每只手柄的专属表一起清：运行时 bindingsOf 只要找到设备表就
                        // 直接用它、不回落全局，若只清 global，面板看着空了、游戏里却仍在用旧的设备表。
                        val updated = if (scope == null) PadRemap.Store.Config()
                        else store.load().copy(devices = store.load().devices - scope!!)
                        store.save(updated)
                        config = updated
                        notice = null
                        confirmReset = false
                    }) { Text(stringResource(R.string.common_ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.common_cancel)) }
                },
            )
        }

        if (showPresets) {
            val scopeLabel = if (scope == null) stringResource(R.string.pad_remap_global)
            else devices.firstOrNull { it.profileKey == scope }?.name ?: (scope ?: "")
            AlertDialog(
                onDismissRequest = { showPresets = false },
                title = { Text(stringResource(R.string.pad_remap_preset_title, scopeLabel)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            showPresets = false
                            notice = null
                            calibMap = emptyMap()
                            calibration = PadRemap.CALIBRATION_FACE
                            capturing = PadRemap.CALIBRATION_FACE.first()
                        }) {
                            Text(stringResource(R.string.pad_remap_calib_start))
                        }
                        Text(
                            stringResource(R.string.pad_remap_calib_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = NxPalette.Cream.copy(alpha = 0.7f),
                        )
                        TextButton(onClick = {
                            applyPreset(emptyMap())
                            notice = context.getString(R.string.pad_remap_preset_applied, context.getString(R.string.pad_remap_preset_clear))
                        }) {
                            Text(stringResource(R.string.pad_remap_preset_clear))
                        }
                        TextButton(onClick = {
                            presetStore.save(store.bindingsOf(config, scope))
                            myPreset = presetStore.load()
                            showPresets = false
                            notice = context.getString(R.string.pad_remap_preset_saved)
                        }) {
                            Text(stringResource(R.string.pad_remap_preset_save))
                        }
                        if (myPreset.isNotEmpty()) {
                            TextButton(onClick = {
                                applyPreset(myPreset)
                                notice = context.getString(R.string.pad_remap_preset_applied, context.getString(R.string.pad_remap_preset_apply))
                            }) {
                                Text(stringResource(R.string.pad_remap_preset_apply))
                            }
                            TextButton(onClick = {
                                presetStore.clear()
                                myPreset = emptyMap()
                                showPresets = false
                                notice = context.getString(R.string.pad_remap_preset_deleted)
                            }) {
                                Text(stringResource(R.string.pad_remap_preset_delete), color = NxPalette.Cream.copy(alpha = 0.7f))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPresets = false }) { Text(stringResource(R.string.common_close)) }
                },
            )
        }
    }
}

/** 游戏画面左缘的「改键」把手：和助手的把手并排，点一下进物理手柄 / 蓝牙遥控器改键面板。 */
@Composable
fun PadRemapEdgeBadge(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(26.dp)
            .height(58.dp)
            .clip(RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp))
            .background(Color(0xD91A1C20))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.SportsEsports,
            stringResource(R.string.pad_remap_title),
            modifier = Modifier.size(18.dp),
            tint = Color(0xFFD8DADE),
        )
    }
}

@Composable
private fun ScopeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) NxPalette.Brand else NxPalette.Surface,
        modifier = Modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) Color(0xFF14171C) else NxPalette.Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}
