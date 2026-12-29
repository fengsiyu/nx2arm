package com.nx.android.input

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 物理手柄 / 蓝牙遥控器改键的映射与持久化。 */
class PadRemapTest {

    @Test
    fun `factory target and key code are inverse in both layouts`() {
        for (labels in listOf(false, true)) {
            PadRemap.TARGETS.forEach { target ->
                assertEquals(target, PadRemap.factoryTarget(PadRemap.keyCodeOf(target, labels), labels))
            }
        }
    }

    @Test
    fun `xbox and switch face buttons follow the layout switch`() {
        // XBOX 模式（按印字）：ABXY 印字直接对应游戏的 ABXY
        assertEquals("a", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_A, true))
        assertEquals("b", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_B, true))
        assertEquals("x", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_X, true))
        assertEquals("y", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_Y, true))
        // Switch 模式（按位置）：下面那颗是 B、右边是 A、上面是 X、左边是 Y
        assertEquals("b", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_A, false))
        assertEquals("a", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_B, false))
        assertEquals("y", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_X, false))
        assertEquals("x", PadRemap.factoryTarget(KeyEvent.KEYCODE_BUTTON_Y, false))
    }

    @Test
    fun `translate applies rebinding only to bound keys`() {
        val bindings = mapOf("a" to "zl", "b" to PadRemap.DISABLED, "key:66" to "plus")
        // 按印字模式：BUTTON_A 的来源就是 a，改成 ZL 要送 BUTTON_L2
        assertEquals(KeyEvent.KEYCODE_BUTTON_L2, PadRemap.translate(KeyEvent.KEYCODE_BUTTON_A, bindings, true))
        // b 被禁用
        assertNull(PadRemap.translate(KeyEvent.KEYCODE_BUTTON_B, bindings, true))
        // 遥控器的 ENTER（宿主本来不认）绑到了 +，送 BUTTON_START
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, PadRemap.translate(KeyEvent.KEYCODE_ENTER, bindings, true))
        // 没改过的键原样转发（宿主自己的文字输入等逻辑还要用）
        assertEquals(KeyEvent.KEYCODE_DEL, PadRemap.translate(KeyEvent.KEYCODE_DEL, bindings, true))
        assertEquals(KeyEvent.KEYCODE_BUTTON_R1, PadRemap.translate(KeyEvent.KEYCODE_BUTTON_R1, bindings, true))
        // 系统菜单键永远原样转发，玩家才能开合暂停菜单
        assertEquals(KeyEvent.KEYCODE_BACK, PadRemap.translate(KeyEvent.KEYCODE_BACK, bindings, true))
    }

    @Test
    fun `layout switch changes which physical key is the source`() {
        val bindings = mapOf("a" to "x")
        // 按印字时 BUTTON_A 是来源 a
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, PadRemap.translate(KeyEvent.KEYCODE_BUTTON_A, bindings, true))
        // 按位置时 BUTTON_A 是来源 b，没绑，保持原样
        assertEquals(KeyEvent.KEYCODE_BUTTON_A, PadRemap.translate(KeyEvent.KEYCODE_BUTTON_A, bindings, false))
        // 按位置时 BUTTON_B 才是来源 a
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, PadRemap.translate(KeyEvent.KEYCODE_BUTTON_B, bindings, false))
    }

    @Test
    fun `store round trips scopes`() {
        val dir = createTempDir("pad-remap-test")
        val store = PadRemap.Store(File(dir, "pad_remap.json"))
        val config = PadRemap.Config(
            global = mapOf("a" to "b", "zl" to PadRemap.DISABLED),
            devices = mapOf("device:abc" to mapOf("b" to "a", "key:66" to "plus")),
        )
        store.save(config)
        val loaded = store.load()
        assertEquals(config, loaded)
        assertEquals(config.devices["device:abc"], store.bindingsOf(loaded, "device:abc"))
        assertEquals(config.global, store.bindingsOf(loaded, "device:other"))
        assertEquals(config.global, store.bindingsOf(loaded, null))
        dir.deleteRecursively()
    }

    @Test
    fun `clean and scope update keep only valid bindings`() {
        val store = PadRemap.Store(File(createTempDir("pad-remap-test"), "pad_remap.json"))
        assertEquals(mapOf("a" to "b"), store.clean(mapOf("a" to "b", "bad" to "x", "b" to "nope")))
        val withDevice = store.withScope(PadRemap.Config(global = mapOf("a" to "b")), "device:1", mapOf("x" to "y"))
        assertEquals(mapOf("a" to "b"), store.scopeOf(withDevice, null))
        assertEquals(mapOf("x" to "y"), store.scopeOf(withDevice, "device:1"))
        val removed = store.withScope(withDevice, "device:1", emptyMap())
        assertTrue(store.scopeOf(removed, "device:1").isEmpty())
    }

    @Test
    fun `decode drops dirty entries and rejects bad schema`() {
        val store = PadRemap.Store(File(createTempDir("pad-remap-test"), "pad_remap.json"))
        assertTrue(runCatching { store.decode("""{"version":99}""") }.isFailure)
        assertEquals(
            PadRemap.Config(
                global = mapOf("a" to "zl"),
                devices = mapOf("d" to mapOf("key:66" to PadRemap.DISABLED)),
            ),
            store.decode("""{"version":1,"global":{"a":"zl","bad":"x"},"devices":{"d":{"key:66":"__disabled__"}}}"""),
        )
    }

    @Test
    fun `calibration face order is the four face buttons`() {
        assertEquals(listOf("a", "b", "x", "y"), PadRemap.CALIBRATION_FACE)
        assertTrue(PadRemap.CALIBRATION_FACE.all(PadRemap::isValidTarget))
    }

    @Test
    fun `preset store round trips and clears`() {
        val dir = createTempDir("pad-remap-preset-test")
        val store = PadRemap.Store(File(dir, "pad_remap.json"))
        val preset = store.presetStore()
        assertTrue(preset.load().isEmpty())
        val bindings = mapOf("x" to "b", "b" to "x", "bad" to "nope")
        preset.save(bindings)
        assertEquals(mapOf("x" to "b", "b" to "x"), preset.load())
        preset.clear()
        assertTrue(preset.load().isEmpty())
        dir.deleteRecursively()
    }
}
