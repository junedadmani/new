package com.example

import android.content.ContextWrapper
import com.example.data.FileUtils
import com.example.data.network.LanSocketHelper
import com.example.data.network.LocalFileEngine
import com.example.data.network.SftpClientEngine
import com.example.data.network.SmbClientEngine
import com.example.data.network.SmbShareEnumerator
import com.example.model.AppColorPalette
import com.example.model.AppThemeMode
import com.example.model.FolderAnimationStyle
import com.example.model.FolderIconStyle
import com.example.model.NetworkConnection
import com.example.model.NetworkProtocol
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2GlobalCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files

class ExampleUnitTest {

    @Test
    fun `lan socket helper parses smb and unc host inputs`() {
        val smbParsed = LanSocketHelper.parseHostInput("smb://192.168.1.50:445/Public")
        assertEquals("192.168.1.50", smbParsed.host)
        assertEquals(445, smbParsed.extractedPort)
        assertEquals("Public", smbParsed.extractedShareOrPath)

        val uncParsed = LanSocketHelper.parseHostInput("\\\\192.168.1.25\\Media")
        assertEquals("192.168.1.25", uncParsed.host)
        assertNull(uncParsed.extractedPort)
        assertEquals("Media", uncParsed.extractedShareOrPath)

        val webdavParsed = LanSocketHelper.parseHostInput("http://nas.local:5005/dav")
        assertEquals("nas.local", webdavParsed.host)
        assertEquals(5005, webdavParsed.extractedPort)
        assertEquals("dav", webdavParsed.extractedShareOrPath)

        assertTrue(LanSocketHelper.isPrivateOrLanHost("192.168.1.50"))
        assertTrue(LanSocketHelper.isPrivateOrLanHost("10.0.0.8"))
        assertTrue(LanSocketHelper.isPrivateOrLanHost("172.16.0.5"))
        assertTrue(LanSocketHelper.isPrivateOrLanHost("nas.local"))
        assertFalse(LanSocketHelper.isPrivateOrLanHost("cloud.example.com"))
    }

    @Test
    fun `sanitize single name rejects path traversal`() {
        assertEquals("photo.jpg", FileUtils.sanitizeSingleName("  photo.jpg "))
        assertNull(FileUtils.sanitizeSingleName("../secret"))
        assertNull(FileUtils.sanitizeSingleName("a/b"))
        assertNull(FileUtils.sanitizeSingleName("a\\b"))
    }

    @Test
    fun `smb share enumerator builds valid srvsvc pdus and parses level 1 stub`() {
        val bind = SmbShareEnumerator.buildSrvsvcBindPdu(1)
        assertEquals(72, bind.size)
        assertEquals(5, bind[0].toInt())
        assertEquals(11, bind[2].toInt()) // Bind PTYPE

        val req = SmbShareEnumerator.buildNetrShareEnumRequestPdu("192.168.29.191", 2)
        assertTrue(req.size > 48)
        assertEquals(0, req[2].toInt()) // Request PTYPE
        assertEquals(15, req[22].toInt()) // opnum 15

        // Build synthetic NetrShareEnum Level 1 response stub for 2 shares: Media (disk) & IPC$ (ipc)
        fun writeIntLe(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun align4(out: ByteArrayOutputStream) {
            val r = out.size() % 4
            if (r != 0) repeat(4 - r) { out.write(0) }
        }
        fun writeNdrStr(out: ByteArrayOutputStream, s: String) {
            align4(out)
            val bytes = (s + "\u0000").toByteArray(StandardCharsets.UTF_16LE)
            writeIntLe(out, s.length + 1)
            writeIntLe(out, 0)
            writeIntLe(out, s.length + 1)
            out.write(bytes)
            align4(out)
        }

        val stub = ByteArrayOutputStream()
        writeIntLe(stub, 1) // Level
        writeIntLe(stub, 1) // Switch
        writeIntLe(stub, 0x20000) // Container ptr
        writeIntLe(stub, 2) // EntriesRead
        writeIntLe(stub, 0x20004) // Buffer ptr
        writeIntLe(stub, 2) // Conformant MaxCount

        // Row 0: Media (type 0)
        writeIntLe(stub, 0x20008)
        writeIntLe(stub, 0)
        writeIntLe(stub, 0x2000C)

        // Row 1: IPC$ (type 0x80000003)
        writeIntLe(stub, 0x20010)
        writeIntLe(stub, -0x7FFFFFFD)
        writeIntLe(stub, 0) // null remark

        writeNdrStr(stub, "Media")
        writeNdrStr(stub, "NAS Media")
        writeNdrStr(stub, "IPC$")

        writeIntLe(stub, 2) // TotalEntries
        writeIntLe(stub, 0) // ResumeHandle ptr
        writeIntLe(stub, 0) // ReturnValue = NERR_Success

        val parsed = SmbShareEnumerator.parseNetrShareEnumLevel1Stub(stub.toByteArray())
        assertEquals(2, parsed.size)
        assertEquals("Media", parsed[0].name)
        assertTrue(parsed[0].isDiskShare)
        assertFalse(parsed[0].isSpecialShare)
        assertEquals("NAS Media", parsed[0].remark)

        assertEquals("IPC$", parsed[1].name)
        assertFalse(parsed[1].isDiskShare)
        assertTrue(parsed[1].isSpecialShare)
    }

    @Test
    fun `transfer progress computes byte and item fractions cleanly`() {
        val byteBased = com.example.model.TransferProgress(
            title = "Copying",
            detail = "movie.mp4",
            bytesTransferred = 512L,
            totalBytes = 1024L,
            speedBytesPerSec = 256L * 1024L,
            completedItems = 0,
            totalItems = 1
        )
        assertEquals(0.5f, byteBased.fraction, 0.0001f)
        assertEquals(50, byteBased.percent)
        assertEquals(256L * 1024L, byteBased.speedBytesPerSec)

        val itemFallback = com.example.model.TransferProgress(
            title = "Moving",
            detail = "empty_dir",
            bytesTransferred = 0L,
            totalBytes = 0L,
            completedItems = 2,
            totalItems = 4
        )
        assertEquals(0.5f, itemFallback.fraction, 0.0001f)
        assertEquals(50, itemFallback.percent)
    }

    @Test
    fun `transfer stream helper tracks byte deltas and aborts on cancel`() {
        val payload = ByteArray(150_000) { (it % 127).toByte() }
        val input = java.io.ByteArrayInputStream(payload)
        val output = ByteArrayOutputStream()
        val deltas = mutableListOf<Long>()
        val control = com.example.data.TransferControl()

        val copied = com.example.data.TransferStreamHelper.copyWithProgress(
            input = input,
            output = output,
            control = control,
            onBytesDelta = { deltas += it },
            bufferSize = 32 * 1024
        )
        assertEquals(payload.size.toLong(), copied)
        assertEquals(payload.size.toLong(), deltas.sum())
        assertTrue(output.toByteArray().contentEquals(payload))

        // Cancelling control must abort copyWithProgress with CancellationException
        val cancelControl = com.example.data.TransferControl()
        val partialOut = ByteArrayOutputStream()
        var aborted = false
        try {
            com.example.data.TransferStreamHelper.copyWithProgress(
                input = java.io.ByteArrayInputStream(payload),
                output = partialOut,
                control = cancelControl,
                onBytesDelta = { cancelControl.cancelAll() },
                bufferSize = 16 * 1024
            )
        } catch (_: kotlinx.coroutines.CancellationException) {
            aborted = true
        }
        assertTrue(aborted)
        assertTrue(partialOut.size() < payload.size)
    }

    @Test
    fun `smb client config enables smb3 dialects and 128-bit encryption ciphers`() {
        val dummyContext = ContextWrapper(null)
        val engine = SmbClientEngine(dummyContext)

        val encryptedBc = engine.buildSmbConfig(
            host = "nas.example.com",
            encryptData = true,
            useJceProvider = false
        )
        assertTrue(encryptedBc.isEncryptData)
        assertTrue(encryptedBc.supportedDialects.contains(SMB2Dialect.SMB_3_1_1))
        assertTrue(encryptedBc.supportedDialects.contains(SMB2Dialect.SMB_3_0_2))
        assertTrue(encryptedBc.supportedDialects.contains(SMB2Dialect.SMB_3_0))
        assertTrue(encryptedBc.clientCapabilities.contains(SMB2GlobalCapability.SMB2_GLOBAL_CAP_ENCRYPTION))
        val bcGcm = runCatching { encryptedBc.securityProvider.getCipher("AES/GCM/NoPadding") }.getOrNull()
        val bcCcm = runCatching { encryptedBc.securityProvider.getCipher("AES/CCM/NoPadding") }.getOrNull()

        val encryptedJce = engine.buildSmbConfig(
            host = "nas.example.com",
            encryptData = true,
            useJceProvider = true
        )
        assertTrue(encryptedJce.isEncryptData)
        assertTrue(encryptedJce.clientCapabilities.contains(SMB2GlobalCapability.SMB2_GLOBAL_CAP_ENCRYPTION))
        val jceGcm = runCatching { encryptedJce.securityProvider.getCipher("AES/GCM/NoPadding") }.getOrNull()
        val jceCcm = runCatching { encryptedJce.securityProvider.getCipher("AES/CCM/NoPadding") }.getOrNull()
        assertTrue(
            "Expected at least AES/GCM/NoPadding to be supported (bcGcm=$bcGcm, bcCcm=$bcCcm, jceGcm=$jceGcm, jceCcm=$jceCcm)",
            jceGcm != null || bcGcm != null
        )

        val unencrypted = engine.buildSmbConfig(
            host = "nas.example.com",
            encryptData = false,
            useJceProvider = false
        )
        assertFalse(unencrypted.isEncryptData)
    }

    @Test
    fun `sftp client config includes 128-bit aes ciphers and legacy kex fallbacks`() {
        val dummyContext = ContextWrapper(null)
        val config = SftpClientEngine(dummyContext).buildJschConfig()

        val c2s = config.getProperty("cipher.c2s")
        val s2c = config.getProperty("cipher.s2c")
        assertTrue(c2s.contains("aes128-gcm@openssh.com"))
        assertTrue(c2s.contains("aes128-ctr"))
        assertTrue(c2s.contains("aes128-cbc"))
        assertEquals(c2s, s2c)
        assertTrue(config.getProperty("kex").contains("diffie-hellman-group14-sha1"))
    }

    @Test
    fun `local file engine moves file and folder to trash and restores exact contents`() {
        val dummyContext = ContextWrapper(null)
        val engine = LocalFileEngine(dummyContext)
        val tempRoot = Files.createTempDirectory("skyfiles_trash_test").toFile()
        try {
            val workDir = File(tempRoot, "work").apply { mkdirs() }
            val trashDir = File(tempRoot, "trash").apply { mkdirs() }

            val srcFile = File(workDir, "notes.txt").apply {
                writeText("Important encrypted notes")
            }
            val trashFileTarget = File(trashDir, "item1_notes.txt")

            val movedSize = engine.moveLocalToTrashTarget(srcFile.absolutePath, trashFileTarget).getOrThrow()
            assertEquals("Important encrypted notes".length.toLong(), movedSize)
            assertFalse(srcFile.exists())
            assertTrue(trashFileTarget.exists())

            engine.restoreLocalFromTrashTarget(trashFileTarget, workDir.absolutePath, "notes.txt").getOrThrow()
            assertTrue(srcFile.exists())
            assertFalse(trashFileTarget.exists())
            assertEquals("Important encrypted notes", srcFile.readText())

            // Also verify directory tree trash + restore
            val subFolder = File(workDir, "project").apply { mkdirs() }
            val nestedFile = File(subFolder, "readme.md").apply { writeText("Hello folder trash") }
            val trashDirTarget = File(trashDir, "item2_project")

            val dirSize = engine.moveLocalToTrashTarget(subFolder.absolutePath, trashDirTarget).getOrThrow()
            assertEquals("Hello folder trash".length.toLong(), dirSize)
            assertFalse(subFolder.exists())
            assertTrue(File(trashDirTarget, "readme.md").exists())

            engine.restoreLocalFromTrashTarget(trashDirTarget, workDir.absolutePath, "project").getOrThrow()
            assertTrue(nestedFile.exists())
            assertEquals("Hello folder trash", nestedFile.readText())
            assertFalse(trashDirTarget.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    private fun safeUnitTestContext(): android.content.Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): android.content.Context = this
        override fun getSystemService(name: String): Any? = null
    }

    @Test
    fun `smb attempt matrix disables encryption for guest and keeps direct and multiprotocol compatibility`() {
        val engine = SmbClientEngine(safeUnitTestContext())
        val guestConn = NetworkConnection(
            name = "nn",
            protocol = NetworkProtocol.SMB,
            host = "192.168.29.4",
            port = 4445,
            shareOrPath = "",
            isAnonymous = true
        )
        val guestAttempts4445 = engine.buildAttemptMatrix(guestConn)
        assertTrue(guestAttempts4445.isNotEmpty())
        assertTrue("Guest SMB sessions must never require SMB encryption", guestAttempts4445.none { it.encryptData })
        assertTrue("Custom port 4445 should try permissive NTLM immediately", guestAttempts4445.first().usePermissiveNtlm)
        assertTrue(guestAttempts4445.any { it.smb2Only && it.usePermissiveNtlm })
        assertTrue(guestAttempts4445.any { it.multiProtocolNegotiate && !it.ntlmIntegrity })

        val guestAttempts445 = engine.buildAttemptMatrix(guestConn.copy(port = 445))
        assertTrue("Standard port 445 should try stock NTLM first", !guestAttempts445.first().usePermissiveNtlm && !guestAttempts445.first().smb2Only)

        assertEquals("192.168.29.4", LanSocketHelper.resolveHostAddress(safeUnitTestContext(), "192.168.29.4")?.hostAddress)

        val standard445Config = engine.buildSmbConfig(
            host = "192.168.29.10",
            encryptData = false
        )
        assertTrue(standard445Config.ntlmConfig.isIntegrityEnabled)
        assertTrue(standard445Config.supportedAuthenticators.any { it is com.hierynomus.smbj.auth.NtlmAuthenticator.Factory })

        val smb2Config = engine.buildSmbConfig(
            host = "192.168.29.4",
            encryptData = false,
            smb2Only = true,
            usePermissiveNtlm = true,
            ntlmIntegrity = false
        )
        assertEquals(setOf(SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2), smb2Config.supportedDialects)
        assertFalse(smb2Config.ntlmConfig.isIntegrityEnabled)
        assertTrue(smb2Config.supportedAuthenticators.any { it.name == "1.3.6.1.4.1.311.2.2.10" })

        val userConn = guestConn.copy(
            isAnonymous = false,
            username = "juned",
            password = "secret"
        )
        val userAttempts = engine.buildAttemptMatrix(userConn)
        assertTrue(userAttempts.any { it.encryptData && !it.usePermissiveNtlm })
        assertTrue(userAttempts.any { !it.encryptData && it.smb2Only && it.usePermissiveNtlm })
    }

    @Test
    fun `compat ntlm authenticator succeeds when server omits 128-bit encryption flag`() {
        val config = SmbClientEngine(safeUnitTestContext()).buildSmbConfig(
            host = "192.168.29.4",
            encryptData = false,
            smb2Only = true,
            usePermissiveNtlm = true
        )
        val auth = com.example.data.network.CompatNtlmAuthenticator()
        auth.init(config)
        val ctx = com.hierynomus.smbj.auth.AuthenticationContext.guest()
        val ctor = com.hierynomus.smbj.connection.ConnectionContext::class.java.declaredConstructors.first().apply {
            isAccessible = true
        }
        val connCtx = ctor.newInstance(
            java.util.UUID.randomUUID(),
            "192.168.29.4",
            4445,
            config
        ) as com.hierynomus.smbj.connection.ConnectionContext

        val step1 = auth.authenticate(ctx, null, connCtx)
        assertTrue(step1 != null && step1.negToken != null)

        // Build an NTLM Type 2 Challenge WITHOUT NTLMSSP_NEGOTIATE_128 (0x20000000)
        // Flags: UNICODE (0x1) | REQUEST_TARGET (0x4) | NTLM (0x200) | EXTENDED_SESSIONSECURITY (0x80000)
        val challengeBuf = com.hierynomus.protocol.commons.buffer.Buffer.PlainBuffer(
            com.hierynomus.protocol.commons.buffer.Endian.LE
        )
        challengeBuf.putRawBytes("NTLMSSP\u0000".toByteArray(StandardCharsets.US_ASCII))
        challengeBuf.putUInt32(2L) // Type 2 Challenge
        challengeBuf.putUInt16(0); challengeBuf.putUInt16(0); challengeBuf.putUInt32(48L) // TargetName empty
        challengeBuf.putUInt32(0x00080205L) // Deliberately omit NTLMSSP_NEGOTIATE_128
        challengeBuf.putRawBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)) // 8-byte ServerChallenge
        challengeBuf.putRawBytes(ByteArray(8)) // Reserved
        challengeBuf.putUInt16(0); challengeBuf.putUInt16(0); challengeBuf.putUInt32(48L) // TargetInfo empty

        val challengeBytes = challengeBuf.compactData
        val negTarg = com.hierynomus.spnego.NegTokenTarg().apply {
            responseToken = challengeBytes
        }
        val spnegoBuf = com.hierynomus.protocol.commons.buffer.Buffer.PlainBuffer(
            com.hierynomus.protocol.commons.buffer.Endian.LE
        )
        negTarg.write(spnegoBuf)

        val step2 = auth.authenticate(ctx, spnegoBuf.compactData, connCtx)
        assertTrue("Expected non-null NTLM AuthenticateResponse without 128-bit flag", step2 != null && step2.negToken != null)
        assertFalse(step2!!.negotiateFlags.contains(com.hierynomus.ntlm.messages.NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_128))

        // Also test non-guest user authentication when server omits 128-bit flag and sends raw NTLMSSP challenge
        val userAuth = com.example.data.network.CompatNtlmAuthenticator().apply { init(config) }
        val userCtx = com.hierynomus.smbj.auth.AuthenticationContext("juned", "secret".toCharArray(), null)
        val userStep1 = userAuth.authenticate(userCtx, null, connCtx)
        assertTrue(userStep1 != null && userStep1.negToken != null)

        val userStep2 = userAuth.authenticate(userCtx, challengeBytes, connCtx)
        assertTrue("Expected valid NTLMv2 user auth response without 128-bit flag", userStep2 != null && userStep2.negToken != null)
        assertFalse(userStep2!!.negotiateFlags.contains(com.hierynomus.ntlm.messages.NtlmNegotiateFlag.NTLMSSP_NEGOTIATE_128))
    }

    @Test
    fun `customization enums include expanded themes palettes icons and animations`() {
        assertTrue(AppThemeMode.entries.containsAll(listOf(AppThemeMode.WARM_PAPER, AppThemeMode.MIDNIGHT_SLATE)))
        assertTrue(
            AppColorPalette.entries.containsAll(
                listOf(
                    AppColorPalette.AMETHYST_VIOLET,
                    AppColorPalette.TEAL_GLACIER,
                    AppColorPalette.CRIMSON_RUBY,
                    AppColorPalette.MONOCHROME_GRAPHITE
                )
            )
        )
        assertTrue(
            FolderIconStyle.entries.containsAll(
                listOf(
                    FolderIconStyle.MAC_AQUA,
                    FolderIconStyle.PAPER_FOLIO,
                    FolderIconStyle.DUOTONE_SOFT,
                    FolderIconStyle.PIXEL_RETRO
                )
            )
        )
        assertTrue(
            FolderAnimationStyle.entries.containsAll(
                listOf(
                    FolderAnimationStyle.DECK_SWAP,
                    FolderAnimationStyle.CUBE_TURN,
                    FolderAnimationStyle.BOOK_FLIP,
                    FolderAnimationStyle.WARP_ZOOM,
                    FolderAnimationStyle.PARALLAX_GLIDE,
                    FolderAnimationStyle.ELASTIC_DROP,
                    FolderAnimationStyle.CROSS_DISSOLVE,
                    FolderAnimationStyle.INSTANT
                )
            )
        )
        val iconColors = com.example.model.AppIconColor.entries
        assertEquals(8, iconColors.size)
        assertEquals(8, iconColors.map { it.aliasClassName }.toSet().size)
        assertEquals(8, iconColors.map { it.resourceKey }.toSet().size)
    }

    @Test
    fun `file utils detects pdf media types and extension labels cleanly`() {
        assertTrue(FileUtils.isPdfFile("invoice.PDF", ""))
        assertTrue(FileUtils.isPdfFile("document_without_ext", "application/pdf"))
        assertFalse(FileUtils.isPdfFile("notes.txt", "text/plain"))

        assertTrue(FileUtils.isVideoFile("clip.mkv", ""))
        assertTrue(FileUtils.isAudioFile("track.flac", ""))
        assertTrue(FileUtils.isMediaFile("clip.mp4", ""))
        assertTrue(FileUtils.isMediaFile("song.opus", ""))
        assertTrue(FileUtils.isMediaFile("photo.heic", ""))
        assertFalse(FileUtils.isMediaFile("report.pdf", "application/pdf"))

        assertEquals("PDF", FileUtils.fileExtensionLabel("annual_report.pdf"))
        assertEquals("FILE", FileUtils.fileExtensionLabel("README"))
        assertEquals("MKV", FileUtils.fileExtensionLabel("movie.mkv"))

        assertEquals("Compact", com.example.model.ItemSizePreset.SMALL.displayName)
        assertEquals("Medium", com.example.model.ItemSizePreset.NORMAL.displayName)
        assertEquals("Large", com.example.model.ItemSizePreset.LARGE.displayName)
        assertEquals("Very Large", com.example.model.ItemSizePreset.EXTRA_LARGE.displayName)
    }

    @Test
    fun `smb config applies 2mb buffers and low-latency tcp_nodelay socket factory`() {
        val ctx = safeUnitTestContext()
        val socketFactory = LanSocketHelper.getSmbSocketFactory(ctx, "192.168.29.4")
        val socket = socketFactory.createSocket()
        try {
            assertTrue("SMB socket must disable Nagle algorithm", socket.tcpNoDelay)
            assertTrue("SMB socket must enable TCP keepAlive", socket.keepAlive)
        } finally {
            socket.close()
        }

        val engine = SmbClientEngine(ctx)
        val config = engine.buildSmbConfig(host = "192.168.29.4", encryptData = false, forBulkTransfer = true)
        assertEquals(2 * 1024 * 1024, config.readBufferSize)
        assertEquals(2 * 1024 * 1024, config.writeBufferSize)
        assertTrue(config.socketFactory != null)
    }

    @Test
    fun `combined mime type handles single same-family and mixed file selections`() {
        val img1 = com.example.model.FileEntry(
            id = "1", name = "a.jpg", path = "/a.jpg", isDirectory = false,
            sizeBytes = 100L, lastModifiedMs = 0L, mimeType = "image/jpeg",
            isHidden = false, isImage = true, sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )
        val img2 = com.example.model.FileEntry(
            id = "2", name = "b.png", path = "/b.png", isDirectory = false,
            sizeBytes = 200L, lastModifiedMs = 0L, mimeType = "image/png",
            isHidden = false, isImage = true, sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )
        val pdf = com.example.model.FileEntry(
            id = "3", name = "doc.pdf", path = "/doc.pdf", isDirectory = false,
            sizeBytes = 300L, lastModifiedMs = 0L, mimeType = "application/pdf",
            isHidden = false, isImage = false, sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )

        assertEquals("image/jpeg", com.example.data.ExternalAppLauncher.combinedMimeType(listOf(img1)))
        assertEquals("image/*", com.example.data.ExternalAppLauncher.combinedMimeType(listOf(img1, img2)))
        assertEquals("*/*", com.example.data.ExternalAppLauncher.combinedMimeType(listOf(img1, pdf)))
    }

    @Test
    fun `gpu folder transition engine resolves start mid and identity end transforms across all styles`() {
        val speeds = com.example.model.FolderAnimationSpeed.entries
        assertEquals(listOf(0.6f, 1.0f, 1.45f, 2.0f), speeds.map { it.durationScale })

        for (style in FolderAnimationStyle.entries) {
            for (forward in listOf(true, false)) {
                val outStart = com.example.ui.browser.computeFolderLayerTransform(
                    style = style, forward = forward, isIncoming = false,
                    progress = 0f, widthPx = 1080f, heightPx = 2400f
                )
                val inStart = com.example.ui.browser.computeFolderLayerTransform(
                    style = style, forward = forward, isIncoming = true,
                    progress = 0f, widthPx = 1080f, heightPx = 2400f
                )
                val outEnd = com.example.ui.browser.computeFolderLayerTransform(
                    style = style, forward = forward, isIncoming = false,
                    progress = 1f, widthPx = 1080f, heightPx = 2400f
                )
                val inEnd = com.example.ui.browser.computeFolderLayerTransform(
                    style = style, forward = forward, isIncoming = true,
                    progress = 1f, widthPx = 1080f, heightPx = 2400f
                )

                // Every incoming state must settle to exact identity at progress = 1f
                assertEquals(0f, inEnd.translationX, 0.001f)
                assertEquals(0f, inEnd.translationY, 0.001f)
                assertEquals(1f, inEnd.scaleX, 0.001f)
                assertEquals(1f, inEnd.scaleY, 0.001f)
                assertEquals(0f, inEnd.rotationX, 0.001f)
                assertEquals(0f, inEnd.rotationY, 0.001f)
                assertEquals(1f, inEnd.alpha, 0.001f)

                if (style != FolderAnimationStyle.INSTANT) {
                    // Frame 0 pre-warm contract: outgoing is fully visible and incoming is hidden
                    assertEquals(1f, outStart.alpha, 0.001f)
                    assertEquals(0f, inStart.alpha, 0.001f)
                    assertEquals(0f, outEnd.alpha, 0.001f)
                }
            }
        }
    }

    @Test
    fun `dark, amoled, and liquid glass black color schemes provide high contrast readable text`() {
        for (palette in AppColorPalette.entries) {
            val amoledScheme = com.example.ui.theme.buildDarkScheme(palette, amoled = true)
            val darkScheme = com.example.ui.theme.buildDarkScheme(palette, amoled = false)
            val glassBlackScheme = com.example.ui.theme.buildLiquidGlassBlackScheme(palette)

            // AMOLED contract: Pure black background, distinct non-black surfaceContainerLow, pure white onSurface, bright onSurfaceVariant
            assertEquals(androidx.compose.ui.graphics.Color.Black, amoledScheme.background)
            assertEquals(androidx.compose.ui.graphics.Color.White, amoledScheme.onSurface)
            assertTrue("AMOLED onSurfaceVariant must be bright for readability on black", amoledScheme.onSurfaceVariant.red > 0.8f && amoledScheme.onSurfaceVariant.green > 0.8f)
            assertTrue("AMOLED surfaceContainerLow must be distinct from black", amoledScheme.surfaceContainerLow.red > 0.05f || amoledScheme.surfaceContainerLow.blue > 0.08f)

            // Liquid Glass Black contract: deep dark background, crisp white text, high contrast onSurfaceVariant
            assertEquals(androidx.compose.ui.graphics.Color.White, glassBlackScheme.onSurface)
            assertTrue("Glass black onSurfaceVariant must be bright", glassBlackScheme.onSurfaceVariant.red > 0.8f && glassBlackScheme.onSurfaceVariant.green > 0.8f)
            assertTrue("Glass black surface must have high opacity to prevent wash out", glassBlackScheme.surface.alpha > 0.90f)

            // Dark scheme contract: bright onSurface and readable onSurfaceVariant
            assertTrue("Dark onSurface must be near white", darkScheme.onSurface.red > 0.9f && darkScheme.onSurface.green > 0.9f)
            assertTrue("Dark onSurfaceVariant must have high contrast", darkScheme.onSurfaceVariant.red > 0.7f && darkScheme.onSurfaceVariant.green > 0.7f)
        }
    }

    @Test
    fun `file utils nextAvailableName increments clean copy suffix`() {
        val existing = setOf("report.pdf", "report (1).pdf", "Photos")
        assertEquals("report (2).pdf", FileUtils.nextAvailableName("report.pdf") { it in existing })
        assertEquals("Photos (1)", FileUtils.nextAvailableName("Photos") { it in existing })
        assertEquals("fresh.txt", FileUtils.nextAvailableName("fresh.txt") { it in existing })
    }

    @Test
    fun `local file engine copyOrMoveLocal respects Replace KeepBoth and Skip conflicts`() {
        val engine = LocalFileEngine(safeUnitTestContext())
        val tempRoot = Files.createTempDirectory("skyfiles_conflict_test").toFile()
        try {
            val srcDir = File(tempRoot, "src").apply { mkdirs() }
            val destDir = File(tempRoot, "dest").apply { mkdirs() }

            val srcFile = File(srcDir, "doc.txt").apply { writeText("new content") }
            val existingDest = File(destDir, "doc.txt").apply { writeText("old content") }

            var conflictPrompted = false
            kotlinx.coroutines.runBlocking {
                // 1. SKIP keeps existing untouched
                val skipped = engine.copyOrMoveLocal(
                    sourcePath = srcFile.absolutePath,
                    destDirPath = destDir.absolutePath,
                    move = false,
                    onConflict = { _, _ ->
                        conflictPrompted = true
                        com.example.model.ConflictResolution.SKIP
                    }
                ).getOrThrow()
                assertTrue(conflictPrompted)
                assertFalse(skipped)
                assertEquals("old content", existingDest.readText())

                // 2. KEEP_BOTH creates doc (1).txt
                val keptBoth = engine.copyOrMoveLocal(
                    sourcePath = srcFile.absolutePath,
                    destDirPath = destDir.absolutePath,
                    move = false,
                    onConflict = { _, _ -> com.example.model.ConflictResolution.KEEP_BOTH }
                ).getOrThrow()
                assertTrue(keptBoth)
                assertEquals("old content", existingDest.readText())
                assertEquals("new content", File(destDir, "doc (1).txt").readText())

                // 3. REPLACE overwrites existing file cleanly
                val replaced = engine.copyOrMoveLocal(
                    sourcePath = srcFile.absolutePath,
                    destDirPath = destDir.absolutePath,
                    move = false,
                    onConflict = { _, _ -> com.example.model.ConflictResolution.REPLACE }
                ).getOrThrow()
                assertTrue(replaced)
                assertEquals("new content", existingDest.readText())

                // 4. Same-folder copy MUST still invoke onConflict (src == existingDest) and KeepBoth creates duplicate
                var sameFolderConflictPrompted = false
                val duplicate = engine.copyOrMoveLocal(
                    sourcePath = srcFile.absolutePath,
                    destDirPath = srcDir.absolutePath,
                    move = false,
                    onConflict = { s, existing ->
                        sameFolderConflictPrompted = (s.canonicalFile == existing.canonicalFile)
                        com.example.model.ConflictResolution.KEEP_BOTH
                    }
                ).getOrThrow()
                assertTrue("Same-directory copy must trigger conflict callback", sameFolderConflictPrompted)
                assertTrue(duplicate)
                assertEquals("new content", File(srcDir, "doc (1).txt").readText())

                // 5. writeStreamToLocalDir with overwrite = true overwrites rather than silently renaming
                engine.writeStreamToLocalDir(
                    destDirPath = destDir.absolutePath,
                    fileName = "doc.txt",
                    inputStream = "overwritten stream".byteInputStream(),
                    overwrite = true
                ).getOrThrow()
                assertEquals("overwritten stream", existingDest.readText())
                assertFalse(File(destDir, "doc (2).txt").exists())

                // 6. writeStreamToLocalDir with overwrite = false creates doc (2).txt
                engine.writeStreamToLocalDir(
                    destDirPath = destDir.absolutePath,
                    fileName = "doc.txt",
                    inputStream = "unique stream".byteInputStream(),
                    overwrite = false
                ).getOrThrow()
                assertEquals("unique stream", File(destDir, "doc (2).txt").readText())
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `local file engine renameLocal refuses overwriting existing sibling file or folder`() {
        val engine = LocalFileEngine(safeUnitTestContext())
        val tempRoot = Files.createTempDirectory("skyfiles_rename_collision_test").toFile()
        try {
            val file1 = File(tempRoot, "1.mp4").apply { writeText("video one") }
            val file2 = File(tempRoot, "2.mp4").apply { writeText("video two") }

            kotlinx.coroutines.runBlocking {
                // Exact collision: renaming 2.mp4 -> 1.mp4 must FAIL and preserve 1.mp4 untouched
                val exactCollision = engine.renameLocal(file2.absolutePath, "1.mp4")
                assertTrue("Renaming to an existing file must fail", exactCollision.isFailure)
                assertTrue(file1.exists())
                assertTrue(file2.exists())
                assertEquals("video one", file1.readText())
                assertEquals("video two", file2.readText())

                // Case-insensitive collision: renaming 2.mp4 -> 1.MP4 must also FAIL
                val caseCollision = engine.renameLocal(file2.absolutePath, "1.MP4")
                assertTrue("Case-insensitive collision rename must fail", caseCollision.isFailure)
                assertEquals("video one", file1.readText())
                assertEquals("video two", file2.readText())

                // Case-only rename of itself when no sibling collides must succeed
                val solo = File(tempRoot, "note.txt").apply { writeText("solo note") }
                engine.renameLocal(solo.absolutePath, "Note.txt").getOrThrow()
                val renamedSolo = File(tempRoot, "Note.txt")
                assertTrue(renamedSolo.exists())
                assertEquals("solo note", renamedSolo.readText())

                // Normal non-conflicting rename succeeds
                engine.renameLocal(file2.absolutePath, "3.mp4").getOrThrow()
                assertFalse(file2.exists())
                assertEquals("video two", File(tempRoot, "3.mp4").readText())
                assertEquals("video one", file1.readText())
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `local file engine computeLocalRecursiveStats sums files and nested subfolders accurately`() {
        val engine = LocalFileEngine(safeUnitTestContext())
        val tempRoot = Files.createTempDirectory("skyfiles_recursive_stats_test").toFile()
        try {
            val rootFolder = File(tempRoot, "Media").apply { mkdirs() }
            val subA = File(rootFolder, "Movies").apply { mkdirs() }
            val subB = File(subA, "2026").apply { mkdirs() }
            val emptySub = File(rootFolder, "EmptySub").apply { mkdirs() }

            val f1 = File(rootFolder, "cover.jpg").apply { writeBytes(ByteArray(1200)) }
            val f2 = File(subA, "clip1.mp4").apply { writeBytes(ByteArray(4500)) }
            val f3 = File(subB, "clip2.mkv").apply { writeBytes(ByteArray(3300)) }

            kotlinx.coroutines.runBlocking {
                var progressBytes = 0L
                var progressFiles = 0
                var progressFolders = 0
                val stats = engine.computeLocalRecursiveStats(rootFolder.absolutePath) { dBytes, dFiles, dFolders ->
                    progressBytes += dBytes
                    progressFiles += dFiles
                    progressFolders += dFolders
                }
                assertEquals(9000L, stats.totalBytes)
                assertEquals(3, stats.fileCount)
                assertEquals(3, stats.subfolderCount) // Movies, 2026, EmptySub
                assertEquals(9000L, progressBytes)
                assertEquals(3, progressFiles)
                assertEquals(3, progressFolders)

                // Empty folder reports exact 0 bytes, 0 files, 0 subfolders
                val emptyStats = engine.computeLocalRecursiveStats(emptySub.absolutePath)
                assertEquals(0L, emptyStats.totalBytes)
                assertEquals(0, emptyStats.fileCount)
                assertEquals(0, emptyStats.subfolderCount)

                // Unused vars reference check
                assertEquals(1200L, f1.length())
                assertEquals(4500L, f2.length())
                assertEquals(3300L, f3.length())
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `file search engine ranks multi-token extension and subfolder matches accurately`() {
        val catVideo = com.example.model.FileEntry(
            id = "1", name = "cat_2026_clip.mp4", path = "/storage/Videos/cat_2026_clip.mp4",
            isDirectory = false, sizeBytes = 5000L, lastModifiedMs = 0L, mimeType = "video/mp4",
            isHidden = false, isImage = false, sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )
        val exactMatch = com.example.model.FileEntry(
            id = "2", name = "cat.jpg", path = "/storage/cat.jpg",
            isDirectory = false, sizeBytes = 1000L, lastModifiedMs = 0L, mimeType = "image/jpeg",
            isHidden = false, isImage = true, sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )
        val folderMatch = com.example.model.FileEntry(
            id = "3", name = "Videos", path = "/storage/Videos",
            isDirectory = true, sizeBytes = 0L, lastModifiedMs = 0L, mimeType = "vnd.android.document/directory",
            isHidden = false, isImage = false, sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )

        val multiTokenParsed = com.example.data.FileSearchEngine.parseQuery("cat 2026")
        assertTrue(com.example.data.FileSearchEngine.scoreEntry(catVideo, "Videos", multiTokenParsed, com.example.data.SearchCategory.ALL) != null)
        assertNull(com.example.data.FileSearchEngine.scoreEntry(exactMatch, "", multiTokenParsed, com.example.data.SearchCategory.ALL))

        val extParsed = com.example.data.FileSearchEngine.parseQuery(".mp4")
        assertTrue(com.example.data.FileSearchEngine.scoreEntry(catVideo, "Videos", extParsed, com.example.data.SearchCategory.VIDEOS) != null)
        assertNull(com.example.data.FileSearchEngine.scoreEntry(catVideo, "Videos", extParsed, com.example.data.SearchCategory.IMAGES))

        val exactScore = com.example.data.FileSearchEngine.scoreEntry(exactMatch, "", com.example.data.FileSearchEngine.parseQuery("cat"), com.example.data.SearchCategory.ALL)!!
        val partialScore = com.example.data.FileSearchEngine.scoreEntry(catVideo, "Videos", com.example.data.FileSearchEngine.parseQuery("cat"), com.example.data.SearchCategory.ALL)!!
        assertTrue("Exact stem match must rank higher than partial prefix match", exactScore > partialScore)
        assertTrue(com.example.data.FileSearchEngine.matchesCategory(folderMatch, com.example.data.SearchCategory.FOLDERS))
    }

    @Test
    fun `archive engine creates inspects and extracts zip and 7z archives cleanly`() {
        val tempRoot = Files.createTempDirectory("skyfiles_archive_test").toFile()
        try {
            val srcFolder = File(tempRoot, "ProjectDocs").apply { mkdirs() }
            val subFolder = File(srcFolder, "nested").apply { mkdirs() }
            File(srcFolder, "hello.txt").writeText("Hello SkyFiles Archive!")
            File(subFolder, "data.json").writeText("{\"ok\":true,\"items\":[1,2,3]}")

            for (format in com.example.data.ArchiveFormat.entries) {
                val archiveFile = File(tempRoot, "bundle.${format.extension}")
                com.example.data.ArchiveEngine.compressSources(
                    sources = listOf("ProjectDocs" to srcFolder),
                    destArchiveFile = archiveFile,
                    format = format
                ).getOrThrow()

                assertTrue("Archive ${archiveFile.name} must exist and be non-empty", archiveFile.exists() && archiveFile.length() > 0L)

                val inspection = com.example.data.ArchiveEngine.inspectArchive(archiveFile).getOrThrow()
                assertEquals(format, inspection.format)
                assertTrue(inspection.entries.any { it.fullPath == "ProjectDocs/hello.txt" })
                assertTrue(inspection.entries.any { it.fullPath == "ProjectDocs/nested/data.json" })

                val singleOut = File(tempRoot, "single_${format.extension}.json")
                com.example.data.ArchiveEngine.extractSingleEntryToFile(
                    archiveFile = archiveFile,
                    entryFullPath = "ProjectDocs/nested/data.json",
                    destFile = singleOut
                ).getOrThrow()
                assertEquals("{\"ok\":true,\"items\":[1,2,3]}", singleOut.readText())

                val extractDir = File(tempRoot, "out_${format.extension}")
                val count = com.example.data.ArchiveEngine.extractAll(archiveFile, extractDir).getOrThrow()
                assertEquals(2, count)
                assertEquals("Hello SkyFiles Archive!", File(extractDir, "ProjectDocs/hello.txt").readText())
                assertEquals("{\"ok\":true,\"items\":[1,2,3]}", File(extractDir, "ProjectDocs/nested/data.json").readText())
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun `scroll animation styles settle cleanly to identity and respect NONE`() {
        val styles = com.example.model.ScrollAnimationStyle.entries
        assertEquals(7, styles.size)
        assertTrue(styles.all { it.displayName.isNotBlank() && it.subtitle.isNotBlank() })

        // NONE must remain strict identity at every progress point
        for (p in listOf(0f, 0.25f, 0.5f, 1f)) {
            val t = com.example.ui.browser.computeScrollItemTransform(
                style = com.example.model.ScrollAnimationStyle.NONE,
                progress = p,
                index = 3,
                scrollingDown = true,
                density = 3f
            )
            assertEquals(0f, t.translationX, 0.0001f)
            assertEquals(0f, t.translationY, 0.0001f)
            assertEquals(1f, t.scaleX, 0.0001f)
            assertEquals(1f, t.scaleY, 0.0001f)
            assertEquals(0f, t.rotationX, 0.0001f)
            assertEquals(0f, t.rotationY, 0.0001f)
            assertEquals(1f, t.alpha, 0.0001f)
        }

        // All styles must settle to exact identity at progress = 1f and stay non-transparent at mid-progress
        for (style in styles) {
            for (down in listOf(true, false)) {
                val end = com.example.ui.browser.computeScrollItemTransform(
                    style = style,
                    progress = 1f,
                    index = 2,
                    scrollingDown = down,
                    density = 2.5f
                )
                assertEquals("translationX at end for $style", 0f, end.translationX, 0.0001f)
                assertEquals("translationY at end for $style", 0f, end.translationY, 0.0001f)
                assertEquals("scaleX at end for $style", 1f, end.scaleX, 0.0001f)
                assertEquals("scaleY at end for $style", 1f, end.scaleY, 0.0001f)
                assertEquals("rotationX at end for $style", 0f, end.rotationX, 0.0001f)
                assertEquals("rotationY at end for $style", 0f, end.rotationY, 0.0001f)
                assertEquals("alpha at end for $style", 1f, end.alpha, 0.0001f)

                val mid = com.example.ui.browser.computeScrollItemTransform(
                    style = style,
                    progress = 0.2f,
                    index = 1,
                    scrollingDown = down,
                    density = 2.5f
                )
                assertTrue("alpha must stay within (0, 1] for $style", mid.alpha > 0f && mid.alpha <= 1f)
                if (style != com.example.model.ScrollAnimationStyle.NONE) {
                    val hasMotion = mid.translationX != 0f || mid.translationY != 0f ||
                        mid.scaleX != 1f || mid.rotationX != 0f || mid.rotationY != 0f
                    assertTrue("Animated style $style should produce visible motion at progress 0.2", hasMotion)
                }
            }
        }
    }

    @Test
    fun `smb disconnect classifier detects closed shares and network resets accurately`() {
        assertTrue(
            SmbClientEngine.isShareOrConnectionError(
                com.hierynomus.smbj.common.SMBRuntimeException("DiskShare has already been closed")
            )
        )
        assertTrue(
            SmbClientEngine.isShareOrConnectionError(
                com.hierynomus.protocol.transport.TransportException("Cannot write packet as transport got disconnected")
            )
        )
        assertTrue(
            SmbClientEngine.isShareOrConnectionError(
                IllegalStateException("STATUS_NETWORK_NAME_DELETED (0xc00000c9)")
            )
        )
        assertTrue(
            SmbClientEngine.isShareOrConnectionError(
                IllegalStateException("STATUS_USER_SESSION_DELETED (0xc0000203)")
            )
        )
        assertTrue(
            SmbClientEngine.isShareOrConnectionError(
                java.net.SocketTimeoutException("Read timed out")
            )
        )
        assertFalse(
            SmbClientEngine.isShareOrConnectionError(
                IllegalStateException("STATUS_ACCESS_DENIED (0xc0000022)")
            )
        )
        assertFalse(
            SmbClientEngine.isShareOrConnectionError(
                kotlinx.coroutines.CancellationException("Cancelled by user")
            )
        )

        assertTrue(com.example.model.StorageSourceType.SMB.isRemoteNetwork)
        assertTrue(com.example.model.StorageSourceType.WEBDAV.isRemoteNetwork)
        assertTrue(com.example.model.StorageSourceType.FTP.isRemoteNetwork)
        assertTrue(com.example.model.StorageSourceType.SFTP.isRemoteNetwork)
        assertTrue(com.example.model.StorageSourceType.CLOUD_WEBDAV.isRemoteNetwork)
        assertFalse(com.example.model.StorageSourceType.LOCAL_PATH.isRemoteNetwork)
        assertFalse(com.example.model.StorageSourceType.SAF_TREE.isRemoteNetwork)
        assertFalse(com.example.model.StorageSourceType.CLOUD_SAF.isRemoteNetwork)

        // Delete permission/lock errors must surface directly rather than triggering disconnect retries
        assertFalse(
            SmbClientEngine.isShareOrConnectionError(
                IllegalStateException("STATUS_CANNOT_DELETE (0xc0000121)")
            )
        )
        assertFalse(
            SmbClientEngine.isShareOrConnectionError(
                IllegalStateException("STATUS_SHARING_VIOLATION (0xc0000043)")
            )
        )
        assertFalse(
            SmbClientEngine.isShareOrConnectionError(
                IllegalStateException("STATUS_DIRECTORY_NOT_EMPTY (0xc0000101)")
            )
        )
    }

    @Test
    fun `remote network storage bypasses trash while internal and saf storage support trash`() {
        val localSourceTypes = listOf(
            com.example.model.StorageSourceType.LOCAL_PATH,
            com.example.model.StorageSourceType.SAF_TREE,
            com.example.model.StorageSourceType.CLOUD_SAF
        )
        val networkSourceTypes = listOf(
            com.example.model.StorageSourceType.SMB,
            com.example.model.StorageSourceType.WEBDAV,
            com.example.model.StorageSourceType.FTP,
            com.example.model.StorageSourceType.SFTP,
            com.example.model.StorageSourceType.CLOUD_WEBDAV
        )
        assertEquals(
            com.example.model.StorageSourceType.entries.toSet(),
            (localSourceTypes + networkSourceTypes).toSet()
        )
        assertTrue(localSourceTypes.none { it.isRemoteNetwork })
        assertTrue(networkSourceTypes.all { it.isRemoteNetwork })
    }

    @Test
    fun `transfer notification manager suppresses updates for cancelled notification ids`() {
        val notifMgr = com.example.data.TransferNotificationManager(safeUnitTestContext())
        val firstId = notifMgr.nextNotificationId()
        val secondId = notifMgr.nextNotificationId()
        assertTrue(secondId > firstId)
        assertFalse(notifMgr.isCancelled(firstId))
        assertFalse(notifMgr.isCancelled(secondId))

        notifMgr.cancel(firstId)
        assertTrue("Cancelled notification ID must stay suppressed against late progress updates", notifMgr.isCancelled(firstId))
        assertFalse("Cancelling one notification ID must not suppress subsequent transfers", notifMgr.isCancelled(secondId))
    }

    @Test
    fun `dual panel source builder separates storages and favorites and picks distinct initial disks`() {
        val localVol = com.example.model.LocalStorageVolume(
            id = "internal",
            title = "Internal Storage",
            subtitle = "Phone",
            path = "/storage/emulated/0",
            sourceType = com.example.model.StorageSourceType.LOCAL_PATH,
            totalBytes = 1000L,
            usedBytes = 400L,
            freeBytes = 600L
        )
        val smbConn = NetworkConnection(
            id = 7L,
            name = "TrueNAS",
            protocol = NetworkProtocol.SMB,
            host = "192.168.1.50",
            port = 445,
            shareOrPath = "Media"
        )
        val fav = com.example.model.BookmarkShortcut(
            id = 3L,
            title = "Work Docs",
            subtitle = "Local",
            targetPath = "/storage/emulated/0/Documents",
            sourceType = com.example.model.StorageSourceType.LOCAL_PATH
        )

        val (storages, favorites) = com.example.ui.dual.buildAvailableDualPanelSources(
            localVolumes = listOf(localVol),
            cloudSafVolumes = emptyList(),
            networkConnections = listOf(smbConn),
            bookmarks = listOf(fav)
        )
        assertEquals(2, storages.size)
        assertEquals(1, favorites.size)

        val (pane1, pane2) = com.example.ui.dual.pickInitialDualPanelSources(storages, favorites)
        assertEquals("Internal Storage", pane1?.title)
        assertEquals("TrueNAS", pane2?.title)
        assertFalse(pane1!!.isSameTargetAs(pane2))

        // When user opens TrueNAS first, Panel 2 automatically selects Internal Storage as the distinct location
        val smbFirst = storages[1]
        val (netPane1, netPane2) = com.example.ui.dual.pickInitialDualPanelSources(storages, favorites, preferredPrimary = smbFirst)
        assertEquals("TrueNAS", netPane1?.title)
        assertEquals("Internal Storage", netPane2?.title)
        assertFalse(netPane1!!.isSameTargetAs(netPane2))

        val (single1, single2) = com.example.ui.dual.pickInitialDualPanelSources(listOf(localVol).let {
            com.example.ui.dual.buildAvailableDualPanelSources(it, emptyList(), emptyList(), emptyList()).first
        }, emptyList())
        assertEquals("Internal Storage", single1?.title)
        assertEquals("Internal Storage", single2?.title)

        assertEquals(0, com.example.ui.dual.pickInitialDualPanelPage(null))
        assertEquals(1, com.example.ui.dual.pickInitialDualPanelPage(pane1))
    }

    @Test
    fun `smb custom port 4445 uses 64kb single-credit buffers while 445 keeps 2mb bulk buffers`() {
        val engine = SmbClientEngine(safeUnitTestContext())
        assertTrue(engine.isCustomSmbPort(4445))
        assertFalse(engine.isCustomSmbPort(445))
        assertFalse(engine.isCustomSmbPort(139))

        val port4445Config = engine.buildSmbConfig(
            host = "192.168.29.4",
            encryptData = false,
            forBulkTransfer = true,
            port = 4445
        )
        assertEquals(64 * 1024, port4445Config.readBufferSize)
        assertEquals(64 * 1024, port4445Config.writeBufferSize)
        assertEquals(20_000L, port4445Config.transactTimeout)
        assertEquals(30_000, port4445Config.soTimeout)

        val port445Config = engine.buildSmbConfig(
            host = "192.168.1.50",
            encryptData = false,
            forBulkTransfer = true,
            port = 445
        )
        assertEquals(2 * 1024 * 1024, port445Config.readBufferSize)
        assertEquals(2 * 1024 * 1024, port445Config.writeBufferSize)
        assertEquals(45_000L, port445Config.transactTimeout)
        assertEquals(60_000, port445Config.soTimeout)
    }

    @Test
    fun `local media streamer serves range and suffix-range requests immediately`() {
        val payload = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toByteArray(StandardCharsets.UTF_8)
        val source = object : com.example.data.StreamDataSource {
            override val totalLength: Long = payload.size.toLong()
            override val mimeType: String = "video/mp4"
            override fun read(buffer: ByteArray, offset: Long, len: Int): Int {
                if (offset >= totalLength) return -1
                val avail = (totalLength - offset).toInt().coerceAtMost(len)
                System.arraycopy(payload, offset.toInt(), buffer, 0, avail)
                return avail
            }
            override fun close() = Unit
        }
        val url = com.example.data.LocalMediaStreamer.registerStream(source)
        try {
            // Explicit range 10-15 -> "ABCDEF"
            val conn1 = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn1.setRequestProperty("Range", "bytes=10-15")
            assertEquals(206, conn1.responseCode)
            assertEquals("bytes 10-15/36", conn1.getHeaderField("Content-Range"))
            assertEquals("close", conn1.getHeaderField("Connection"))
            assertEquals("ABCDEF", conn1.inputStream.bufferedReader().readText())
            conn1.disconnect()

            // Suffix range -4 -> "WXYZ"
            val conn2 = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn2.setRequestProperty("Range", "bytes=-4")
            assertEquals(206, conn2.responseCode)
            assertEquals("bytes 32-35/36", conn2.getHeaderField("Content-Range"))
            assertEquals("WXYZ", conn2.inputStream.bufferedReader().readText())
            conn2.disconnect()

            // Full 200 OK
            val conn3 = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            assertEquals(200, conn3.responseCode)
            assertEquals("bytes", conn3.getHeaderField("Accept-Ranges"))
            assertEquals(String(payload, StandardCharsets.UTF_8), conn3.inputStream.bufferedReader().readText())
            conn3.disconnect()
        } finally {
            com.example.data.LocalMediaStreamer.unregisterStream(url)
        }
    }
}
