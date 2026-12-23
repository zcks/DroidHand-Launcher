package app.droidhand.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArgsTest {

    @Test
    fun splitWordsKeepsQuotedTextTogether() {
        assertEquals(
            listOf("--es", "title", "Hello World"),
            Args.splitWords("--es title \"Hello World\""),
        )
        assertEquals(emptyList<String>(), Args.splitWords("   "))
    }

    @Test
    fun parsesSupportedExtraTypes() {
        val extras = Args.parse("--es title \"Hello World\" --ez flag --ei n 42 --el big 12345678901")
        assertEquals(
            listOf(
                Args.Extra('s', "title", "Hello World"),
                Args.Extra('z', "flag", "true"),
                Args.Extra('i', "n", "42"),
                Args.Extra('l', "big", "12345678901"),
            ),
            extras,
        )
    }

    @Test
    fun parsesInlineBooleanAndDoesNotSwallowNextSwitch() {
        val extras = Args.parse("--ez 开关=true --eb off=false --ez a --es b c")
        assertEquals(
            listOf(
                Args.Extra('z', "开关", "true"),
                Args.Extra('b', "off", "false"),
                Args.Extra('z', "a", "true"),
                Args.Extra('s', "b", "c"),
            ),
            extras,
        )
    }

    @Test
    fun dropsOwnKeysAndBareWords() {
        val extras = Args.parse("bare --es game /tmp/a.nsp --es add_game /tmp/b --es ok value")
        assertEquals(listOf(Args.Extra('s', "ok", "value")), extras)
        assertTrue(Args.parse("just words here").isEmpty())
    }

    @Test
    fun resolvePrefersGameArgsOverHostArgs() {
        assertEquals("--es a b", Args.resolve("--es a b", "--es host c"))
        assertEquals("--es host c", Args.resolve("", "--es host c"))
        assertEquals("--es host c", Args.resolve(null, "--es host c"))
        assertEquals("", Args.resolve(null, null))
    }
}