package app.droidhand.launcher.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.Locale

/**
 * 用合成的最小合法 NUP / NX / NSP 容器验证三个解析器的成功路径与常见边界。
 * 夹具全部在内存里拼出，不依赖真实游戏文件或密钥。
 */
class ContainerFixturesTest {

    private fun <T> withFile(name: String, bytes: ByteArray, block: (File) -> T): T {
        val dir = Files.createTempDirectory("droidhand-container-test").toFile()
        val f = File(dir, name).apply { writeBytes(bytes) }
        try {
            return block(f)
        } finally {
            dir.deleteRecursively()
        }
    }

    private val baseId = 0x0100ABCDEF120000L
    private val updateId = 0x0100ABCDEF120800L
    private val addonId = 0x0100ABCDEF121001L

    // ---- NUP ---------------------------------------------------------------

    @Test
    fun nupReadsBaseMetaTitleVersionPublisherIcon() {
        val png = ContainerFixtures.PNG
        val meta = ContainerFixtures.nupMeta(
            3 to png,
            4 to "1.2.3".toByteArray(Charsets.UTF_8),
            5 to "Test Game".toByteArray(Charsets.UTF_8),
            6 to "Test Publisher".toByteArray(Charsets.UTF_8),
        )
        val bytes = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, meta)
        ))
        withFile("game.nup", bytes) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertEquals(Nup.BASE, info.kind)
            assertEquals(0L, info.version)
            assertTrue(info.game)
            assertEquals("Test Game", info.name)
            assertEquals("1.2.3", info.versionText)
            assertEquals("Test Publisher", info.publisher)
            assertArrayEquals(png, info.icon)
            assertEquals("png", info.iconExt)
            assertEquals(1, info.parts.size)
            val part = info.parts[0]
            assertEquals(Nup.BASE, part.kind)
            assertEquals(baseId, part.titleId)
            assertEquals("1.0.0", part.versionText)
            assertEquals(meta.size.toLong(), part.size)
        }
    }

    @Test
    fun nupMergesBaseUpdateAndAddonParts() {
        val png = ContainerFixtures.PNG
        val baseMeta = ContainerFixtures.nupMeta(
            3 to png,
            4 to "1.0.0".toByteArray(Charsets.UTF_8),
            5 to "Game Title".toByteArray(Charsets.UTF_8),
        )
        val updateMeta = ContainerFixtures.nupMeta(
            4 to "2.3.1".toByteArray(Charsets.UTF_8),
        )
        val addonMeta = ContainerFixtures.nupMeta(
            5 to "DLC Pack".toByteArray(Charsets.UTF_8),
        )
        val bytes = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, baseMeta),
            ContainerFixtures.NupPkgSpec(Nup.UPDATE, updateId, 0x00020301L, updateMeta),
            ContainerFixtures.NupPkgSpec(Nup.ADDON, addonId, 0x00000000L, addonMeta),
        ))
        withFile("merge.nup", bytes) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertEquals(Nup.BASE, info.kind)
            assertTrue(info.game)
            assertEquals(0x00020301L, info.version)
            assertEquals("2.3.1", info.versionText)
            assertEquals("Game Title", info.name)
            assertArrayEquals(png, info.icon)
            assertEquals(3, info.parts.size)
            assertEquals(listOf(Nup.BASE, Nup.UPDATE, Nup.ADDON), info.parts.map { it.kind })
            assertEquals(listOf(baseId, updateId, addonId), info.parts.map { it.titleId })
            assertEquals(listOf("1.0.0", "2.3.1", "1.0.0"), info.parts.map { it.versionText })
            assertEquals(1, info.addonCount)
        }
    }

    @Test
    fun nupUpdateOnlyMasksTitleIdToBase() {
        val meta = ContainerFixtures.nupMeta(
            3 to ContainerFixtures.JPEG,
            4 to "2.0.0".toByteArray(Charsets.UTF_8),
            5 to "Update Title".toByteArray(Charsets.UTF_8),
        )
        val bytes = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.UPDATE, updateId, 0x00020000L, meta)
        ))
        withFile("update.nup", bytes) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertEquals(Nup.UPDATE, info.kind)
            assertTrue(info.game)
            assertEquals(0x00020000L, info.version)
            assertEquals("2.0.0", info.versionText)
            assertEquals("jpg", info.iconExt)
            assertEquals(1, info.parts.size)
            assertEquals(Nup.UPDATE, info.parts[0].kind)
            assertEquals(updateId, info.parts[0].titleId)
        }
    }

    @Test
    fun nupAddonOnlyIsNotGame() {
        val meta = ContainerFixtures.nupMeta(
            5 to "DLC Only".toByteArray(Charsets.UTF_8),
        )
        val bytes = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.ADDON, addonId, 0L, meta)
        ))
        withFile("dlc.nup", bytes) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("0100ABCDEF121001", info!!.titleId)
            assertEquals(Nup.ADDON, info.kind)
            assertFalse(info.game)
            assertEquals(1, info.addonCount)
        }
    }

    @Test
    fun nupReadsLocalizedNacp() {
        val nacp = ContainerFixtures.nacp16("中文标题", "中文发行商")
        val meta = ContainerFixtures.nupMeta(
            2 to nacp,
            3 to ContainerFixtures.PNG,
            4 to "3.0.0".toByteArray(Charsets.UTF_8),
            5 to "Fallback Name".toByteArray(Charsets.UTF_8),
        )
        val bytes = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, meta)
        ))
        withFile("nacp.nup", bytes) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("中文标题", info!!.name)
            assertEquals("中文发行商", info.publisher)
            assertEquals("3.0.0", info.versionText)
        }
    }

    @Test
    fun nupRejectsOverrunningTocAndMissingMeta() {
        val meta = ContainerFixtures.nupMeta(4 to "1.0.0".toByteArray(Charsets.UTF_8))
        val valid = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, meta)
        ))

        val badCount = valid.copyOf().also { ContainerFixtures.put32(it, 0x48, 0L) }
        withFile("badcount.nup", badCount) { f ->
            assertNull(Nup.read(f))
            assertTrue(Nup.lastError.orEmpty(), Nup.lastError.orEmpty().contains("toc"))
        }

        val badMeta = valid.copyOf().also {
            // 第 0 个包记录的 metaOffset 在 TOC 头 0x30 之后 + 0x20。
            ContainerFixtures.put64(it, 0x80 + 0x30 + 0x20, it.size.toLong() + 0x100)
        }
        withFile("badmeta.nup", badMeta) { f ->
            val info = Nup.read(f)
            // 包表仍合法，所以 read 会返回（仅缺元数据）；lastError 标出 no meta block。
            assertNotNull(Nup.lastError, info)
            assertTrue(Nup.lastError.orEmpty(), Nup.lastError.orEmpty().startsWith("no meta block"))
            val parsed = info!!
            assertNull(parsed.name)
            assertNull(parsed.icon)
        }
    }

    // ---- NSP ---------------------------------------------------------------

    private fun baseNspParts(): Triple<ByteArray, ByteArray, ByteArray> {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80), "meta.cnmt")
        val control = ContainerFixtures.ncaControl(
            baseId,
            ContainerFixtures.nacp16("NSP Game", "NSP Publisher", "1.2.3"),
            ContainerFixtures.JPEG,
        )
        val addonMeta = ContainerFixtures.ncaMeta(
            ContainerFixtures.cnmt(addonId, 0x00000100L, 0x82, related = baseId),
            "addon.cnmt",
        )
        return Triple(meta, control, addonMeta)
    }

    @Test
    fun nspReadsBaseNcaMetadata() {
        val (meta, control, _) = baseNspParts()
        val bytes = ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to control))
        withFile("game.nsp", bytes) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertTrue(info.game)
            assertEquals("NSP Game", info.name)
            assertEquals("NSP Publisher", info.publisher)
            assertEquals("1.2.3", info.versionText)
            assertNotNull(info.icon)
            assertEquals("jpg", info.iconExt)
            assertEquals(1, info.parts.size)
            assertEquals(Nup.BASE, info.parts[0].kind)
            assertEquals("0100ABCDEF120000", info.parts[0].titleId)
            assertEquals("1.2.3", info.parts[0].versionText)
            assertEquals(meta.size.toLong(), info.parts[0].size)
        }
    }

    @Test
    fun nspReadsBaseUpdateAndAddonNcas() {
        val (meta, control, addonMeta) = baseNspParts()
        val updateMeta = ContainerFixtures.ncaMeta(
            ContainerFixtures.cnmt(updateId, 0x00020001L, 0x81, related = baseId),
            "update.cnmt",
        )
        val bytes = ContainerFixtures.nsp(listOf(
            "meta.nca" to meta,
            "update.nca" to updateMeta,
            "addon.nca" to addonMeta,
            "control.nca" to control,
        ))
        withFile("bundle.nsp", bytes) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertTrue(info.game)
            assertEquals(3, info.parts.size)
            assertEquals(listOf(Nup.BASE, Nup.UPDATE, Nup.ADDON), info.parts.map { it.kind })
            assertEquals(listOf("0100ABCDEF120000", "0100ABCDEF120800", "0100ABCDEF121001"), info.parts.map { it.titleId })
            assertEquals(listOf("1.2.3", "2.0.1", "0.1.0"), info.parts.map { it.versionText })
            assertEquals(1, info.addonCount)
        }
    }

    @Test
    fun nspUpdateOnlyUsesRelatedOrMaskedBaseId() {
        val updateMetaRelated = ContainerFixtures.ncaMeta(
            ContainerFixtures.cnmt(updateId, 0x00020001L, 0x81, related = baseId),
            "update.cnmt",
        )
        val control = ContainerFixtures.ncaControl(
            baseId,
            ContainerFixtures.nacp16("Update Only", "Pub", "2.0.1"),
        )
        withFile("update.nsp", ContainerFixtures.nsp(listOf(
            "update.nca" to updateMetaRelated,
            "control.nca" to control,
        ))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertTrue(info.game)
            assertEquals("Update Only", info.name)
            assertEquals("2.0.1", info.versionText)
            assertEquals(1, info.parts.size)
            assertEquals(Nup.UPDATE, info.parts[0].kind)
        }

        // 没有 related 字段时，用 (updateId & -0x1000) 掩出本体 ID。
        val updateMetaNoRelated = ContainerFixtures.ncaMeta(
            ContainerFixtures.cnmt(updateId, 0x00020001L, 0x81, related = null),
            "update.cnmt",
        )
        withFile("update-norel.nsp", ContainerFixtures.nsp(listOf("update.nca" to updateMetaNoRelated))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertTrue(info.game)
            assertEquals("2.0.1", info.versionText)
            assertNull(info.name)
        }
    }

    @Test
    fun nspAddonOnlyIsNotGame() {
        val addonMeta = ContainerFixtures.ncaMeta(
            ContainerFixtures.cnmt(addonId, 0x00000100L, 0x82, related = baseId),
            "addon.cnmt",
        )
        withFile("dlc.nsp", ContainerFixtures.nsp(listOf("addon.nca" to addonMeta))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertFalse(info.game)
            assertEquals("0.1.0", info.versionText)
            assertNull(info.name)
            assertNull(info.publisher)
            assertNull(info.icon)
            assertEquals(1, info.parts.size)
            assertEquals(Nup.ADDON, info.parts[0].kind)
        }
    }

    @Test
    fun nspReadsControlSectionThroughHashLayers() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))
        val control = ContainerFixtures.ncaControl(
            baseId,
            ContainerFixtures.nacp16("Layered", "Layered Pub", "1.2.3"),
            ContainerFixtures.PNG,
            layered = true,
        )
        withFile("layered.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to control))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("Layered", info!!.name)
            assertEquals("Layered Pub", info.publisher)
            assertEquals("png", info.iconExt)
        }
    }

    @Test
    fun nspReadsControlSectionFromRomfs() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))

        // section 起点直接是 RomFS。
        val direct = ContainerFixtures.nca(
            2, baseId,
            listOf(
                "control.nacp" to ContainerFixtures.nacp16("RomFS Game", "RomFS Publisher", "1.4.0"),
                "icon_SimplifiedChinese.dat" to ContainerFixtures.PNG,
            ),
            romfs = true,
        )
        withFile("romfs.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to direct))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("RomFS Game", info!!.name)
            assertEquals("RomFS Publisher", info.publisher)
            assertEquals("1.4.0", info.versionText)
            assertNotNull(info.icon)
            assertEquals("png", info.iconExt)
            assertEquals("0100ABCDEF120000", info.titleId)
        }

        // IVFC hashData 里的 data level 指向 RomFS（layered RomFS 路径）。
        val ivfc = ContainerFixtures.nca(
            2, baseId,
            listOf(
                "control.nacp" to ContainerFixtures.nacp16("IVFC Game", "IVFC Publisher", "2.0.0"),
                "icon_AmericanEnglish.dat" to ContainerFixtures.JPEG,
            ),
            romfs = true,
            ivfc = true,
        )
        withFile("ivfc.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to ivfc))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("IVFC Game", info!!.name)
            assertEquals("IVFC Publisher", info.publisher)
            assertEquals("2.0.0", info.versionText)
            assertNotNull(info.icon)
            assertEquals("jpg", info.iconExt)
        }
    }

    @Test
    fun nspAcceptsNca2AndNca0Headers() {
        for (magic in listOf("NCA2", "NCA0")) {
            val meta = ContainerFixtures.ncaMeta(
                ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80),
                magic = magic,
            )
            val control = ContainerFixtures.nca(
                2, baseId,
                listOf(
                    "control.nacp" to ContainerFixtures.nacp16("$magic Game", "Pub", "1.0.0"),
                    "icon_AmericanEnglish.dat" to ContainerFixtures.PNG,
                ),
                magic = magic,
            )
            withFile("$magic.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to control))) { f ->
                val info = Nsp.read(f)
                assertNotNull("$magic: ${Nsp.lastError}", info)
                assertEquals("$magic Game", info!!.name)
                assertEquals("0100ABCDEF120000", info.titleId)
                assertEquals("1.0.0", info.versionText)
            }
        }
    }

    @Test
    fun nspReadsXciSecurePartition() {
        val (meta, control, _) = baseNspParts()
        val bytes = ContainerFixtures.xci(listOf("meta.nca" to meta, "control.nca" to control))
        withFile("game.xci", bytes) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertEquals("NSP Game", info.name)
            assertTrue(info.game)
        }
    }

    @Test
    fun nspRejectsTinyNcaAndBrokenSection() {
        val tiny = ContainerFixtures.nsp(listOf("tiny.nca" to ByteArray(0x100)))
        withFile("tiny.nsp", tiny) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no plain nca", Nsp.lastError)
        }

        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))
        // 破坏 section 0 的块范围（startBlk > endBlk），解析器应跳过该 section 并因无元数据返回 null。
        val broken = meta.copyOf().also {
            ContainerFixtures.put32(it, 0x240, 20L)
            ContainerFixtures.put32(it, 0x244, 10L)
        }
        withFile("broken.nsp", ContainerFixtures.nsp(listOf("meta.nca" to broken))) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no meta/control", Nsp.lastError)
        }

        withFile("truncated.nsp", "PFS0".toByteArray()) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no container table", Nsp.lastError)
        }
    }

    // ---- NX ----------------------------------------------------------------

    @Test
    fun nxReadsBaseCatalogMetadata() {
        val png = ContainerFixtures.PNG
        val bytes = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    platform = 1,
                    baseFlag = true,
                    name = "NX Game",
                    publisher = "NX Publisher",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010203L, display = "1.2.3")
                    ),
                    appIconRecord = 0,
                )
            ),
            media = listOf(ContainerFixtures.NxMediaSpec(1, png)),
        )
        withFile("game.nx", bytes) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertTrue(info.game)
            assertEquals(0x00010203L, info.version)
            assertEquals("1.2.3", info.versionText)
            assertEquals("NX Game", info.name)
            assertEquals("NX Publisher", info.publisher)
            assertEquals(1, info.platform)
            assertArrayEquals(png, info.icon)
            assertEquals("png", info.iconExt)
            assertEquals(1, info.parts.size)
            val p = info.parts[0]
            assertEquals(Nx.BASE, p.kind)
            assertEquals(0x00010203L, p.version)
            assertEquals("1.2.3", p.versionLabel)
            assertFalse(p.standalone)
        }
    }

    @Test
    fun nxReadsMultipleSnapshotsAndStandaloneUpdate() {
        val bytes = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    baseFlag = true,
                    name = "Multi Snap",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0"),
                        ContainerFixtures.NxSnapSpec(type = 3, version = 0x00020001L, display = "2.0.1"),
                        ContainerFixtures.NxSnapSpec(
                            type = 2, version = 0x00000100L, display = "0.1.0",
                            contentId = 0x0100ABCDEF121001L, addonContentIdFlag = true,
                        ),
                    ),
                    shownIndex = 1,
                )
            )
        )
        withFile("multi.nx", bytes) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertTrue(info.game)
            assertEquals(0x00020001L, info.version)
            assertEquals("2.0.1", info.versionText)
            assertEquals(3, info.parts.size)
            assertEquals(listOf(Nx.BASE, Nx.UPDATE, Nx.ADDON), info.parts.map { it.kind })
            assertFalse(info.parts[0].standalone)
            assertTrue(info.parts[1].standalone)
            assertEquals("2.0.1", info.parts[1].versionLabel)
            assertEquals(0x0100ABCDEF121001L, info.parts[2].contentId)
            assertEquals("0.1.0", info.parts[2].versionLabel)
            assertEquals(1, info.addonCount)
        }
    }

    @Test
    fun nxDlcOnlyIsNotGame() {
        val bytes = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    baseFlag = false,
                    name = "DLC Only",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(
                            type = 2, version = 0x00000100L,
                            contentId = 0x0100ABCDEF121001L, addonContentIdFlag = true,
                        )
                    ),
                )
            )
        )
        withFile("dlc.nx", bytes) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertFalse(info.game)
            assertEquals(0L, info.version)
            assertNull(info.versionText)
            assertEquals(1, info.parts.size)
            assertEquals(Nx.ADDON, info.parts[0].kind)
            assertEquals(1, info.addonCount)
        }
    }

    @Test
    fun nxFallsBackToLocalizedTitleIconAndNacpVersion() {
        val png = ContainerFixtures.PNG
        val nacp = ContainerFixtures.nacp16("Ignored", "Ignored", "3.4.5")
        val bytes = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    platform = 2,
                    baseFlag = true,
                    name = null,
                    publisher = null,
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = null)
                    ),
                    appIconRecord = null,
                    nacpRecord = 1,
                    localized = listOf(
                        ContainerFixtures.NxLocSpec(title = "Localized Title", iconRecord = 0)
                    ),
                )
            ),
            media = listOf(
                ContainerFixtures.NxMediaSpec(1, png),
                ContainerFixtures.NxMediaSpec(4, nacp),
            ),
        )
        withFile("fallback.nx", bytes) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Localized Title", info!!.name)
            assertNull(info.publisher)
            assertArrayEquals(png, info.icon)
            assertEquals("3.4.5", info.versionText)
            assertEquals(0x00010000L, info.version)
            assertEquals(2, info.platform)
        }
    }

    @Test
    fun nxRejectsBadHeadersAndCatalogHash() {
        val valid = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0")
                    ),
                )
            )
        )

        // 两页头都改成不支持的版本（1），CRC 重算后仍应判 unsupported version。
        val unsupported = valid.copyOf().also {
            ContainerFixtures.put16(it, 6, 1)
            ContainerFixtures.put16(it, 4096 + 6, 1)
            ContainerFixtures.refreshHeaderCrc(it, 0)
            ContainerFixtures.refreshHeaderCrc(it, 4096)
        }
        withFile("unsupported.nx", unsupported) { f ->
            assertNull(Nx.read(f))
            assertEquals("unsupported version", Nx.lastError)
        }

        // 两页头同代数但内容不同（第二页的目录哈希不同，CRC 仍自洽）→ header copies differ。
        val differ = valid.copyOf().also {
            it[4096 + 120] = (it[4096 + 120].toInt() xor 1).toByte()
            ContainerFixtures.refreshHeaderCrc(it, 4096)
        }
        withFile("differ.nx", differ) { f ->
            assertNull(Nx.read(f))
            assertEquals("header copies differ", Nx.lastError)
        }

        // 目录内容被改但头里的 sha256 未变 → catalog hash mismatch。
        val badHash = valid.copyOf().also {
            it[8192 + 200] = (it[8192 + 200].toInt() xor 1).toByte()
        }
        withFile("badhash.nx", badHash) { f ->
            assertNull(Nx.read(f))
            assertEquals("catalog hash mismatch", Nx.lastError)
        }

        // 两页头保留区被改（CRC 重算后各项约束失败）→ header invalid。
        val invalid = valid.copyOf().also {
            it[230] = 1
            it[4096 + 230] = 1
            ContainerFixtures.refreshHeaderCrc(it, 0)
            ContainerFixtures.refreshHeaderCrc(it, 4096)
        }
        withFile("invalid.nx", invalid) { f ->
            assertNull(Nx.read(f))
            assertEquals("header invalid", Nx.lastError)
        }
    }

    /** 改 Catalog 字节后同步两页头里的 sha256 与 CRC，确保失败来自被测字段本身。 */
    private fun mutateNxCatalog(bytes: ByteArray, block: (ByteBuffer, ByteArray) -> Unit): ByteArray {
        val out = bytes.copyOf()
        val hdr = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        val catOff = hdr.getLong(24).toInt()
        val catSize = hdr.getLong(32).toInt()
        val cat = out.copyOfRange(catOff, catOff + catSize)
        block(ByteBuffer.wrap(cat).order(ByteOrder.LITTLE_ENDIAN), cat)
        System.arraycopy(cat, 0, out, catOff, catSize)
        val digest = ContainerFixtures.sha256(cat)
        System.arraycopy(digest, 0, out, 120, 32)
        System.arraycopy(digest, 0, out, 4096 + 120, 32)
        ContainerFixtures.refreshHeaderCrc(out, 0)
        ContainerFixtures.refreshHeaderCrc(out, 4096)
        return out
    }

    @Test
    fun nxRejectsMalformedOversizedLengths() {
        val valid = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    name = "Huge Test",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0")
                    ),
                    appIconRecord = 0,
                )
            ),
            media = listOf(ContainerFixtures.NxMediaSpec(1, ContainerFixtures.PNG)),
        )

        // 快照展示版本字符串长度 = 0xFFFFFFFF：超过字符串上限，判 catalog string 而不是尝试分配巨型缓冲。
        val hugeStr = mutateNxCatalog(valid) { bb, _ ->
            val snapT = bb.getLong(64).toInt()
            bb.putInt(snapT + 28, -1)
        }
        withFile("huge-str.nx", hugeStr) { f ->
            assertNull(Nx.read(f))
            assertEquals("catalog string", Nx.lastError)
        }

        // Catalog 长度字段超上限（> 16 MiB）→ 头部校验直接判 invalid。
        val hugeCat = valid.copyOf().also {
            ContainerFixtures.put64(it, 32, (16L shl 20) + 1)
            ContainerFixtures.put64(it, 4096 + 32, (16L shl 20) + 1)
            ContainerFixtures.refreshHeaderCrc(it, 0)
            ContainerFixtures.refreshHeaderCrc(it, 4096)
        }
        withFile("huge-cat.nx", hugeCat) { f ->
            assertNull(Nx.read(f))
            assertEquals("header invalid", Nx.lastError)
        }

        // 快照范围起点 = 0xFFFFFFFF → snapshot range。
        val hugeSnap = mutateNxCatalog(valid) { bb, _ ->
            bb.putInt(128 + 20, -1)
        }
        withFile("huge-snap.nx", hugeSnap) { f ->
            assertNull(Nx.read(f))
            assertEquals("snapshot range", Nx.lastError)
        }

        // Media 记录声明 1 TiB 载荷：拒绝该记录但其余元数据仍可读出（不 OOM、不崩溃）。
        val hugeBlob = valid.copyOf().also {
            val bb = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
            val mediaOff = bb.getLong(40).toInt()
            val rec = mediaOff + 32
            val huge = 1L shl 40
            bb.putLong(rec + 4, huge)
            bb.putLong(rec + 12, huge)
        }
        withFile("huge-blob.nx", hugeBlob) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Huge Test", info!!.name)
            assertNull(info.icon)
        }
    }

    // ---- 边缘路径：NUP ----------------------------------------------------

    @Test
    fun nupHandlesShiftedRecordTypesAndZeroPadding() {
        val png = ContainerFixtures.PNG
        // 1d904e10 之前的打包器把所有 record 类型号写得小 1：0→NACP 扁平表, 2→icon, 3→version, 4→name, 5→publisher。
        val shifted = ContainerFixtures.concat(
            ContainerFixtures.nupRecord(0, "flat".toByteArray(Charsets.UTF_8)),
            ContainerFixtures.nupRecord(2, png),
            ContainerFixtures.nupRecord(3, "1.4.2".toByteArray(Charsets.UTF_8)),
            ContainerFixtures.nupRecord(4, "Shifted Title".toByteArray(Charsets.UTF_8)),
            ContainerFixtures.nupRecord(5, "Shifted Publisher".toByteArray(Charsets.UTF_8)),
            ByteArray(16), // 尾部零填充不应触发 shift 误判或越界
        )
        withFile("shifted.nup", ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, shifted)
        ))) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("Shifted Title", info!!.name)
            assertEquals("Shifted Publisher", info.publisher)
            assertEquals("1.4.2", info.versionText)
            assertArrayEquals(png, info.icon)
        }

        // 标准 record 后跟零填充：shift 仍为 0，字段照常读出。
        val padded = ContainerFixtures.concat(
            ContainerFixtures.nupMeta(
                3 to png,
                4 to "2.0.0".toByteArray(Charsets.UTF_8),
                5 to "Padded Title".toByteArray(Charsets.UTF_8),
            ),
            ByteArray(24),
        )
        withFile("padded.nup", ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, padded)
        ))) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("Padded Title", info!!.name)
            assertEquals("2.0.0", info.versionText)
            assertArrayEquals(png, info.icon)
        }
    }

    @Test
    fun nupIgnoresNonImageIconAndResyncsUnalignedRecords() {
        val meta = ContainerFixtures.nupMeta(
            3 to "not-an-image".toByteArray(Charsets.UTF_8),
            4 to ByteArray(8),
            5 to "No Icon Title".toByteArray(Charsets.UTF_8),
        )
        withFile("noicon.nup", ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, meta)
        ))) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("No Icon Title", info!!.name)
            assertNull(info.icon)
            assertNull(info.versionText)
            assertEquals(0L, info.version)
        }

        // record 块前面多一个垃圾字节：records() 逐字节重同步后仍应读出图标与标题。
        val late = ContainerFixtures.concat(
            byteArrayOf(0x7F),
            ContainerFixtures.nupMeta(
                3 to ContainerFixtures.PNG,
                5 to "Unaligned Title".toByteArray(Charsets.UTF_8),
            ),
        )
        withFile("late.nup", ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, late)
        ))) { f ->
            val info = Nup.read(f)
            assertNotNull(Nup.lastError, info)
            assertEquals("Unaligned Title", info!!.name)
            assertArrayEquals(ContainerFixtures.PNG, info.icon)
        }
    }

    @Test
    fun nupRejectsBadHeaderAndTocBounds() {
        val meta = ContainerFixtures.nupMeta(5 to "Title".toByteArray(Charsets.UTF_8))
        val valid = ContainerFixtures.nup(listOf(
            ContainerFixtures.NupPkgSpec(Nup.BASE, baseId, 0L, meta)
        ))

        withFile("short.nup", ByteArray(0x40)) { f ->
            assertNull(Nup.read(f))
            assertEquals("short", Nup.lastError)
        }
        withFile("magic.nup", valid.copyOf().also { it[2] = 'X'.code.toByte() }) { f ->
            assertNull(Nup.read(f))
            assertEquals("no magic", Nup.lastError)
        }
        withFile("tocoff.nup", valid.copyOf().also { ContainerFixtures.put64(it, 8, 0L) }) { f ->
            assertNull(Nup.read(f))
            assertTrue(Nup.lastError.orEmpty(), Nup.lastError.orEmpty().startsWith("toc"))
        }
        withFile("tocsize.nup", valid.copyOf().also { ContainerFixtures.put64(it, 0x10, it.size + 1L) }) { f ->
            assertNull(Nup.read(f))
            assertTrue(Nup.lastError.orEmpty(), Nup.lastError.orEmpty().startsWith("toc"))
        }
        withFile("count.nup", valid.copyOf().also { ContainerFixtures.put32(it, 0x48, 4097L) }) { f ->
            assertNull(Nup.read(f))
            assertTrue(Nup.lastError.orEmpty(), Nup.lastError.orEmpty().startsWith("toc"))
        }
        withFile("overrun.nup", valid.copyOf().also {
            // tocSize = 0x30 放不下 1 条 0x40 记录。
            ContainerFixtures.put64(it, 0x10, 0x30L)
        }) { f ->
            assertNull(Nup.read(f))
            assertEquals("toc metadata overruns toc/len", Nup.lastError)
        }
    }

    @Test
    fun nupNacpLocalizationAndDottedEdges() {
        assertNull(Nup.nacpLocalized(ByteArray(0x10), false))
        assertNull(Nup.nacpLocalized(ByteArray(0x300), false))
        assertNull(Nup.nacpLocalized(ByteArray(0x300), true))

        // 只手写槽 0（en-US）与槽 1（en-GB）。
        val d = ByteArray(0x600)
        fun putText(off: Int, s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            System.arraycopy(b, 0, d, off, b.size)
        }
        putText(0, "English Title")
        putText(0x200, "English Pub")
        putText(0x300, "British Title")
        putText(0x500, "British Pub")

        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals(listOf(0), Nup.localeSlots())
            assertEquals("English Title", Nup.nacpLocalized(d, false))
            assertEquals("English Pub", Nup.nacpLocalized(d, true))

            Locale.setDefault(Locale.UK)
            assertEquals(listOf(1, 0), Nup.localeSlots())
            assertEquals("British Title", Nup.nacpLocalized(d, false))
            assertEquals("British Pub", Nup.nacpLocalized(d, true))

            // 中文系统优先槽 14，但这里表只到槽 1：应回退到英文槽 0。
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
            assertEquals(listOf(14, 0), Nup.localeSlots())
            assertEquals("English Title", Nup.nacpLocalized(d, false))

            Locale.setDefault(Locale.TRADITIONAL_CHINESE)
            assertEquals(listOf(13, 0), Nup.localeSlots())
            Locale.setDefault(Locale.JAPAN)
            assertEquals(listOf(2, 0), Nup.localeSlots())
            Locale.setDefault(Locale.KOREA)
            assertEquals(listOf(12, 0), Nup.localeSlots())
            Locale.setDefault(Locale.CANADA_FRENCH)
            assertEquals(listOf(9, 0), Nup.localeSlots())
            Locale.setDefault(Locale.GERMANY)
            assertEquals(listOf(4, 0), Nup.localeSlots())
            Locale.setDefault(Locale.forLanguageTag("es-MX"))
            assertEquals(listOf(5, 0), Nup.localeSlots())
            Locale.setDefault(Locale.forLanguageTag("es-ES"))
            assertEquals(listOf(6, 0), Nup.localeSlots())
            Locale.setDefault(Locale.forLanguageTag("pt-BR"))
            assertEquals(listOf(15, 0), Nup.localeSlots())
            Locale.setDefault(Locale.forLanguageTag("pt-PT"))
            assertEquals(listOf(10, 0), Nup.localeSlots())
            Locale.setDefault(Locale.ROOT)
            assertEquals(listOf(0), Nup.localeSlots())
        } finally {
            Locale.setDefault(prev)
        }

        // 控制字符 / 纯数字标题应跳过。
        val bad = ByteArray(0x300).also {
            it[0] = 1
            it[1] = 'A'.code.toByte()
        }
        assertNull(Nup.nacpLocalized(bad, false))
        val digits = ByteArray(0x300).also { "12345".toByteArray().copyInto(it) }
        assertNull(Nup.nacpLocalized(digits, false))

        assertEquals("0.0.0", Nup.dotted(0L))
        assertEquals("2.0.1", Nup.dotted(0x00020001L))
        assertEquals("258.3.4", Nup.dotted(0x01020304L))
    }

    // ---- 边缘路径：NSP / XCI ----------------------------------------------

    @Test
    fun nspRejectsRetailEncryptedAndEmptyBundles() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))
        val retail = ContainerFixtures.nca(
            2, baseId,
            listOf(
                "control.nacp" to ContainerFixtures.nacp16("Encrypted", "Pub"),
                "icon_AmericanEnglish.dat" to ContainerFixtures.PNG,
            ),
            magic = "XXXX",
        )
        withFile("retail.nsp", ContainerFixtures.nsp(listOf("control.nca" to retail))) { f ->
            assertNull(Nsp.read(f))
            assertEquals("retail", Nsp.lastError)
        }
        // 明文 Meta + 加密 Control：仍整体放弃。
        withFile("mixed.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to retail))) { f ->
            assertNull(Nsp.read(f))
            assertEquals("retail", Nsp.lastError)
        }
        withFile("noca.nsp", ContainerFixtures.nsp(listOf("readme.txt" to "hi".toByteArray()))) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no nca", Nsp.lastError)
        }
    }

    @Test
    fun nspRejectsMalformedPfs0Tables() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))
        val valid = ContainerFixtures.nsp(listOf("meta.nca" to meta))

        fun rejects(name: String, bytes: ByteArray) {
            withFile(name, bytes) { f ->
                assertNull(name, Nsp.read(f))
                assertEquals(name, "no container table", Nsp.lastError)
            }
        }
        rejects("badmagic.nsp", valid.copyOf().also { it[0] = 'X'.code.toByte() })
        rejects("zerocount.nsp", valid.copyOf().also { ContainerFixtures.put32(it, 4, 0L) })
        rejects("bigcount.nsp", valid.copyOf().also { ContainerFixtures.put32(it, 4, 4097L) })
        rejects("zerostr.nsp", valid.copyOf().also { ContainerFixtures.put32(it, 8, 0L) })
        rejects("hugestr.nsp", valid.copyOf().also { ContainerFixtures.put32(it, 8, (1L shl 20) + 1) })
        // 4096 条记录的表远超这个几 KB 的文件长度。
        rejects("bigtable.nsp", valid.copyOf().also { ContainerFixtures.put32(it, 4, 4096L) })
        // 名字偏移落在字符串表之外 → 该条被跳过 → 空表。
        rejects("badname.nsp", valid.copyOf().also { ContainerFixtures.put32(it, 0x10 + 16, 0xFFFFL) })
        // 数据偏移越过文件尾。
        rejects("badoff.nsp", valid.copyOf().also { ContainerFixtures.put64(it, 0x10, valid.size.toLong() + 0x100) })
        // 数据长度越过文件尾。
        rejects("badsize.nsp", valid.copyOf().also { ContainerFixtures.put64(it, 0x18, 0x7FFFFFL) })
    }

    @Test
    fun nspControlFallsBackWhenIconOrNacpIsUnusable() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))

        // 图标不是图片：忽略图标，标题仍解析。
        val badIcon = ContainerFixtures.ncaControl(
            baseId,
            ContainerFixtures.nacp16("Bad Icon Game", "Pub", "1.0.0"),
            icon = "hello world".toByteArray(Charsets.UTF_8),
        )
        withFile("badicon.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to badIcon))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("Bad Icon Game", info!!.name)
            assertNull(info.icon)
            assertEquals("1.0.0", info.versionText)
        }

        // 未知语言的图标文件名：退回 icons.first()。
        val unknownLang = ContainerFixtures.ncaControl(
            baseId,
            ContainerFixtures.nacp16("Unknown Lang", "Pub"),
            icon = ContainerFixtures.PNG,
            iconName = "icon_Klingon.dat",
        )
        withFile("unknownlang.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to unknownLang))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("Unknown Lang", info!!.name)
            assertNotNull(info.icon)
            assertEquals("png", info.iconExt)
        }

        // 截断的 NACP（< 0x300）：标题/发行商/版本读不出，版本回退 CNMT 的 1.2.3。
        val shortNacp = ContainerFixtures.ncaControl(baseId, ByteArray(0x100))
        withFile("shortnacp.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to shortNacp))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertNull(info!!.name)
            assertNull(info.publisher)
            assertEquals("1.2.3", info.versionText)
        }

        // 版本字符串超出 4 段：视为无效，回退 CNMT 版本。
        val badVersion = ContainerFixtures.ncaControl(
            baseId,
            ContainerFixtures.nacp16("Bad Ver", "Pub", "1.2.3.4.5"),
        )
        withFile("badver.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to badVersion))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("Bad Ver", info!!.name)
            assertEquals("1.2.3", info.versionText)
        }
    }

    @Test
    fun nspPicksLocaleIconAndScansSectionAfterBrokenHashLayer() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))
        val control = ContainerFixtures.nca(
            2, baseId,
            listOf(
                "control.nacp" to ContainerFixtures.nacp16("Locale Icon", "Pub"),
                "icon_Japanese.dat" to ContainerFixtures.PNG,
                "icon_AmericanEnglish.dat" to ContainerFixtures.JPEG,
            ),
        )
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            withFile("icon-us.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to control))) { f ->
                val info = Nsp.read(f)
                assertNotNull(Nsp.lastError, info)
                assertNotNull(info!!.icon)
                assertEquals("jpg", info.iconExt)
            }
            Locale.setDefault(Locale.JAPAN)
            withFile("icon-jp.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to control))) { f ->
                val info = Nsp.read(f)
                assertNotNull(Nsp.lastError, info)
                assertNotNull(info!!.icon)
                assertEquals("png", info.iconExt)
            }
        } finally {
            Locale.setDefault(prev)
        }

        // hash layer 偏移损坏：跳过 hash 路径，靠 section 内 0x10 对齐扫描找到 0x200 处的 PFS0。
        val layered = ContainerFixtures.nca(
            2, baseId,
            listOf(
                "control.nacp" to ContainerFixtures.nacp16("Scan Fallback", "Pub", "3.0.0"),
                "icon_AmericanEnglish.dat" to ContainerFixtures.PNG,
            ),
            layered = true,
        ).copyOf().also { ContainerFixtures.put64(it, 0x408 + 0x28, 0x100000L) }
        withFile("scan.nsp", ContainerFixtures.nsp(listOf("meta.nca" to meta, "control.nca" to layered))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("Scan Fallback", info!!.name)
            assertEquals("3.0.0", info.versionText)
            assertNotNull(info.icon)
        }
    }

    @Test
    fun nspRomfsHandlesNestedCyclicAndTooDeepDirs() {
        val meta = ContainerFixtures.ncaMeta(ContainerFixtures.cnmt(baseId, 0x00010203L, 0x80))
        fun controlAt(depth: Int, cycle: Boolean, title: String, version: String): ByteArray {
            val fs = ContainerFixtures.romfsNested(
                depth, cycle,
                listOf(
                    "control.nacp" to ContainerFixtures.nacp16(title, "Pub", version),
                    "icon_AmericanEnglish.dat" to ContainerFixtures.PNG,
                ),
            )
            return ContainerFixtures.ncaWithSection(2, baseId, fs)
        }
        // 3 层嵌套 + 最深目录指回 root：防环后文件仍可读。
        withFile("nested.nsp", ContainerFixtures.nsp(listOf(
            "meta.nca" to meta, "control.nca" to controlAt(3, cycle = true, title = "Nested", version = "1.5.0")
        ))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertEquals("Nested", info!!.name)
            assertEquals("1.5.0", info.versionText)
            assertNotNull(info.icon)
        }
        // 10 层子目录超过 depth=8 上限：控制文件读不到，只剩 Meta 版本。
        withFile("deep.nsp", ContainerFixtures.nsp(listOf(
            "meta.nca" to meta, "control.nca" to controlAt(10, cycle = false, title = "Too Deep", version = "9.9.9")
        ))) { f ->
            val info = Nsp.read(f)
            assertNotNull(Nsp.lastError, info)
            assertNull(info!!.name)
            assertNull(info.icon)
            assertEquals("1.2.3", info.versionText)
        }
    }

    @Test
    fun nspXciRejectsMissingSecurePartitionAndBadHead() {
        val root = ContainerFixtures.hfs0(listOf("normal" to "not-a-secure-partition".toByteArray()))
        val noSecure = ByteArray(0x1000 + root.size).also {
            ContainerFixtures.writeAscii(it, 0x100, "HEAD")
            ContainerFixtures.put64(it, 0x130, 0x1000L)
            ContainerFixtures.put64(it, 0x138, root.size.toLong())
            System.arraycopy(root, 0, it, 0x1000, root.size)
        }
        withFile("nosecure.xci", noSecure) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no container table", Nsp.lastError)
        }
        // HEAD 魔数不在 0x100 / 0x1100：认不出 XCI。
        withFile("nohead.xci", noSecure.copyOf().also { it[0x100] = 'X'.code.toByte() }) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no container table", Nsp.lastError)
        }
        withFile("game.bin", noSecure) { f ->
            assertNull(Nsp.read(f))
            assertEquals("no container table", Nsp.lastError)
        }
    }

    // ---- 边缘路径：NX ------------------------------------------------------

    @Test
    fun nxFallsBackToOlderHeaderCopy() {
        val valid = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    name = "Header Fallback",
                    snaps = listOf(ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0")),
                )
            )
        )
        // 副本 A 代数更高但目录哈希不匹配 → 应退回副本 B。
        val badNewer = valid.copyOf().also {
            ContainerFixtures.put64(it, 216, 2L)
            it[120] = (it[120].toInt() xor 1).toByte()
            ContainerFixtures.refreshHeaderCrc(it, 0)
        }
        withFile("older-copy.nx", badNewer) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Header Fallback", info!!.name)
            assertEquals("0100ABCDEF120000", info.titleId)
        }
        // 副本 A 保留区损坏（CRC 也失效）→ 直接用副本 B。
        val badCrc = valid.copyOf().also { it[230] = 1 }
        withFile("bad-crc.nx", badCrc) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Header Fallback", info!!.name)
        }
    }

    @Test
    fun nxHandlesUnknownSnapsAddonFlagsAndVersionFallback() {
        val bytes = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    name = "Snap Edges",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00020301L, display = null),
                        ContainerFixtures.NxSnapSpec(type = 9, version = 0x00090000L, display = "9.0.0"),
                        ContainerFixtures.NxSnapSpec(type = 4, version = 0x00030000L, display = null),
                        ContainerFixtures.NxSnapSpec(
                            type = 2, version = 0x00000100L, display = null,
                            contentId = addonId, addonContentIdFlag = false,
                        ),
                    ),
                )
            )
        )
        withFile("snap-edges.nx", bytes) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertTrue(info!!.game)
            assertEquals(listOf(Nx.BASE, Nx.UPDATE, Nx.ADDON), info.parts.map { it.kind })
            // 未知类型 9 被跳过，不会抬高版本。
            assertEquals(0x00030000L, info.version)
            // 没有展示版本时退回 dotted(version)。
            assertEquals("3.0.0", info.versionText)
            // 未带 addon flag 时即使写了 contentId 也不采用。
            assertNull(info.parts[2].contentId)
            // type 4 是更新但非 standalone（只有 type 3 才是）。
            assertFalse(info.parts[1].standalone)
        }
    }

    @Test
    fun nxIgnoresBrokenOrInvalidMedia() {
        val base = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    name = "Media Edge",
                    snaps = listOf(ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0")),
                    appIconRecord = 0,
                )
            ),
            media = listOf(ContainerFixtures.NxMediaSpec(1, ContainerFixtures.PNG)),
        )
        // 载荷被改 → sha256 不匹配，图标丢弃但元数据照常。
        withFile("badsha.nx", base.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Media Edge", info!!.name)
            assertNull(info.icon)
        }
        // 记录类型既不是 1 也不是 2 → 跳过。
        withFile("badtype.nx", base.copyOf().also {
            val bb = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
            val rec = bb.getLong(40).toInt() + 32
            bb.putShort(rec, 7)
        }) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Media Edge", info!!.name)
            assertNull(info.icon)
        }
        // media count 为 0 / 超出 65535 → Media 区无效。
        for ((name, count) in listOf("zero.nx" to 0, "hugecount.nx" to 70000)) {
            withFile(name, base.copyOf().also {
                val bb = ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN)
                bb.putInt(bb.getLong(40).toInt() + 16, count)
            }) { f ->
                val info = Nx.read(f)
                assertNotNull(Nx.lastError, info)
                assertNull(info!!.icon)
                assertEquals("Media Edge", info.name)
            }
        }
        // 载荷不是图片（类型正确的记录）→ icon null。
        val notImage = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    name = "Not Image",
                    snaps = listOf(ContainerFixtures.NxSnapSpec(type = 0, version = 0L)),
                    appIconRecord = 0,
                )
            ),
            media = listOf(ContainerFixtures.NxMediaSpec(1, "plain text payload".toByteArray())),
        )
        withFile("notimage.nx", notImage) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Not Image", info!!.name)
            assertNull(info.icon)
        }
    }

    @Test
    fun nxCatalogBoundsFallbacksAndErrors() {
        val valid = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    name = null,
                    publisher = "Pub",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0"),
                        ContainerFixtures.NxSnapSpec(type = 3, version = 0x00020000L, display = "2.0.0"),
                    ),
                    shownIndex = 0,
                    localized = listOf(ContainerFixtures.NxLocSpec(title = "Localized Name")),
                )
            )
        )
        withFile("valid.nx", valid) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Localized Name", info!!.name)
            assertEquals("1.0.0", info.versionText)
        }
        // 指名快照越界 → 退回最新展示版本。
        val shownOut = mutateNxCatalog(valid) { bb, _ -> bb.putInt(128 + 68, 50) }
        withFile("shown.nx", shownOut) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("2.0.0", info!!.versionText)
        }
        // 应用的本地化范围越界 → 退回整张 localised 表。
        val locRange = mutateNxCatalog(valid) { bb, _ ->
            bb.putInt(128 + 48, 0)
            bb.putInt(128 + 52, 999)
        }
        withFile("locrange.nx", locRange) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("Localized Name", info!!.name)
        }
        // 字符串偏移越过池尾 → catalog string。
        val poolOver = mutateNxCatalog(valid) { bb, _ ->
            val poolSize = bb.getLong(104).toInt()
            bb.putInt(128 + 28, poolSize + 1)
            bb.putInt(128 + 32, 2)
        }
        withFile("pool.nx", poolOver) { f ->
            assertNull(Nx.read(f))
            assertEquals("catalog string", Nx.lastError)
        }
        // 目录魔数错 → bad catalog。
        val badMagic = mutateNxCatalog(valid) { _, cat -> cat[0] = 'X'.code.toByte() }
        withFile("catmagic.nx", badMagic) { f ->
            assertNull(Nx.read(f))
            assertEquals("bad catalog", Nx.lastError)
        }
        // 目录头版本错 → bad catalog header。
        val badHdr = mutateNxCatalog(valid) { bb, _ -> bb.putShort(4, 2) }
        withFile("cathdr.nx", badHdr) { f ->
            assertNull(Nx.read(f))
            assertEquals("bad catalog header", Nx.lastError)
        }
        // 应用数为 0 → catalog counts。
        val zeroApps = mutateNxCatalog(valid) { bb, _ -> bb.putInt(20, 0) }
        withFile("zeroapps.nx", zeroApps) { f ->
            assertNull(Nx.read(f))
            assertEquals("catalog counts", Nx.lastError)
        }
    }

    @Test
    fun nxRejectsShortBadMagicAndZeroAppId() {
        withFile("short.nx", ByteArray(4096 + 255)) { f ->
            assertNull(Nx.read(f))
            assertEquals("short", Nx.lastError)
        }
        withFile("nomagic.nx", ByteArray(8192)) { f ->
            assertNull(Nx.read(f))
            assertEquals("no magic", Nx.lastError)
        }
        val zeroApp = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = 0L,
                    snaps = listOf(ContainerFixtures.NxSnapSpec(type = 0, version = 0L)),
                )
            )
        )
        withFile("zeroid.nx", zeroApp) { f ->
            assertNull(Nx.read(f))
            assertEquals("no app id", Nx.lastError)
        }
    }

    @Test
    fun nxPicksFirstBaseAppAmongMultipleApps() {
        val dlcId = 0x0100ABCDEF121001L
        val bytes = ContainerFixtures.nx(
            apps = listOf(
                ContainerFixtures.NxAppSpec(
                    appId = dlcId,
                    baseFlag = false,
                    name = "DLC Entry",
                    snaps = listOf(
                        ContainerFixtures.NxSnapSpec(
                            type = 2, version = 0x00000100L,
                            contentId = dlcId, addonContentIdFlag = true,
                        )
                    ),
                ),
                ContainerFixtures.NxAppSpec(
                    appId = baseId,
                    baseFlag = true,
                    name = "Real Base",
                    snaps = listOf(ContainerFixtures.NxSnapSpec(type = 0, version = 0x00010000L, display = "1.0.0")),
                ),
            )
        )
        withFile("multi-app.nx", bytes) { f ->
            val info = Nx.read(f)
            assertNotNull(Nx.lastError, info)
            assertEquals("0100ABCDEF120000", info!!.titleId)
            assertEquals("Real Base", info.name)
            assertTrue(info.game)
            assertEquals(1, info.parts.size)
        }
    }

}