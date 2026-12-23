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
}