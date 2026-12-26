// SPDX-FileCopyrightText: 2026 The Beebslop contributors
// SPDX-FileCopyrightText: 2026 The Arcslop contributors
// SPDX-License-Identifier: BSD-3-Clause

package arcslop.host

import arcslop.archimedes.ArcModel
import arcslop.dap.DapServer
import java.io.DataInputStream
import java.io.File
import java.net.Socket
import java.nio.file.Files
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An editor's side of the Debug Adapter Protocol, over a real socket, on the real ROM. */
class EditorDebugTest {
    private val roms = Roms.load(File(System.getProperty("arcslop.romDirectory") ?: "../roms"))
    private val emulator by lazy {
        Emulator(
            newMachine = { roms.newMachine(ArcModel.A310, null, it) },
            cmosFile = null,
            soundEnabled = false,
            listener = object : Emulator.Listener {
                override fun frameReady(frameCount: Long) {}
            },
            paced = false,
        )
    }
    private var quit = false
    private val server by lazy { DapServer(0, EditorHost(emulator, close = { quit = true })) }
    private lateinit var socket: Socket
    private lateinit var input: DataInputStream
    private val events = ArrayDeque<String>()
    private var sequence = 0

    private fun connect() {
        emulator.start()
        server.start()
        socket = Socket("127.0.0.1", server.port).apply { soTimeout = 60_000 }
        input = DataInputStream(socket.getInputStream().buffered())
        assertTrue("\"supportsConfigurationDoneRequest\":true" in ask("initialize", "{\"adapterID\":\"arcslop\"}"))
    }

    @AfterTest
    fun stop() {
        server.close()
        emulator.stop()
    }

    private fun read(): String {
        val header = buildString { while (!endsWith("\r\n\r\n")) append(input.readByte().toInt().toChar()) }
        val body = ByteArray(header.substringAfter("Content-Length: ").trim().toInt())
        input.readFully(body)
        return body.decodeToString()
    }

    /** Sends a request; its response, with events before it kept for [event]. */
    private fun ask(command: String, arguments: String = "{}", succeeds: Boolean = true): String {
        val id = ++sequence
        val body = "{\"seq\":$id,\"type\":\"request\",\"command\":\"$command\",\"arguments\":$arguments}".encodeToByteArray()
        socket.getOutputStream().run {
            write("Content-Length: ${body.size}\r\n\r\n".encodeToByteArray() + body)
            flush()
        }
        while (true) {
            val message = read()
            if ("\"type\":\"event\"" in message) { events += message; continue }
            assertTrue("\"request_seq\":$id," in message, message)
            assertTrue("\"success\":$succeeds" in message, message)
            return message
        }
    }

    private fun event(name: String): String {
        while (true) {
            val message = events.removeFirstOrNull() ?: read()
            if ("\"event\":\"$name\"" in message) return message
            assertFalse("\"event\":\"continued\"" in message, "the editor resumed it itself: $message")
        }
    }

    private fun stopped(reason: String) = event("stopped").also { assertTrue("\"reason\":\"$reason\"" in it, it) }

    /** The line of the top frame. */
    private fun line(): Int = Regex("\"line\":(\\d+)").find(ask("stackTrace", "{\"threadId\":1}"))!!.groupValues[1].toInt()

    private fun value(expression: String): String =
        Regex("\"result\":\"((?:[^\"\\\\]|\\\\.)*)\"").find(ask("evaluate", "{\"expression\":\"$expression\"}"))!!.groupValues[1]

    private fun launch(file: File, vararg lines: Int, extra: String = ""): String {
        ask("launch", "{\"program\":\"${file.path}\"$extra}")
        event("initialized")
        val result = ask(
            "setBreakpoints",
            "{\"source\":{\"path\":\"${file.canonicalPath}\"},\"breakpoints\":[${lines.joinToString(",") { "{\"line\":$it}" }}]}",
        )
        ask("configurationDone")
        return result
    }

    private fun source(name: String, text: String): File =
        File(Files.createTempDirectory("arcslop").toFile(), name).apply { writeText(text) }

    @Test
    fun debugsHello() {
        connect()
        val source = File("../programs/hello.asm")
        val text = source.readLines()
        fun lineOf(code: String) = text.indexOfFirst { code in it } + 1
        val loop = lineOf(".loop")

        val set = launch(source, loop)
        assertTrue("\"verified\":true,\"line\":$loop" in set, set)
        assertTrue("\"hitBreakpointIds\":[1]" in stopped("breakpoint"))
        assertEquals(loop, line())
        assertEquals("&00000031 (49)", value("R1"))
        assertTrue(value("greeting").endsWith("\\\"Hello fr\\\""), value("greeting"))
        val stack = ask("stackTrace", "{\"threadId\":1}")
        assertTrue("\"name\":\"loop\"" in stack && "hello.asm" in stack, stack)
        val scopes = ask("scopes", "{\"frameId\":1}")
        for ((name, reference) in listOf("Registers" to 1, "Labels" to 3)) {
            assertTrue("\"name\":\"$name\",\"variablesReference\":$reference" in scopes, scopes)
        }
        assertTrue("\"name\":\"greeting\"" in ask("variables", "{\"variablesReference\":3}"))
        assertTrue("\"name\":\"Z\"" in ask("variables", "{\"variablesReference\":2}"))
        val registers = ask("variables", "{\"variablesReference\":1}")
        assertTrue("\"name\":\"PC\",\"value\":\"&00008010\"" in registers, registers)
        val memory = ask("readMemory", "{\"memoryReference\":\"0x00008010\",\"count\":4}")
        // MOV R0, R1.
        assertTrue(Base64.getEncoder().encodeToString(byteArrayOf(0x01, 0x00, 0xA0.toByte(), 0xE1.toByte())) in memory, memory)

        ask("next", "{\"threadId\":1}")
        stopped("step")
        assertEquals(lineOf("\"OS_WriteC\""), line())
        // Into a SWI, which has no source: over it instead.
        ask("stepIn", "{\"threadId\":1}")
        stopped("step")
        assertEquals(lineOf("\"OS_WriteI\""), line())

        ask("continue", "{\"threadId\":1}")
        stopped("breakpoint")
        assertEquals("&00000032 (50)", value("R1"))

        // Without breakpoints it runs on, until paused.
        ask("setBreakpoints", "{\"source\":{\"path\":\"${source.canonicalPath}\"},\"breakpoints\":[]}")
        ask("continue", "{\"threadId\":1}")
        ask("pause", "{\"threadId\":1}")
        stopped("pause")
        ask("disconnect", "{\"terminateDebuggee\":true}")
        Thread.sleep(200)
        assertTrue(quit)
        assertFalse(emulator.paused, "it runs on")
    }

    @Test
    fun stepsBySourceLineIntoAndOutOfRoutines() {
        val file = source("steps.asm", ".main MOV R1, #1 : MOV R2, #2 : MOV R3, #3\n BL sub\n SWI \"OS_Exit\"\n.sub\n ADD R1, R1, #1\n MOV PC, R14\n")
        try {
            connect()
            launch(file, extra = ",\"stopOnEntry\":true")
            stopped("entry")
            assertEquals(1, line())
            ask("next")
            stopped("step")
            assertEquals(2, line(), "all of line 1 ran")
            assertEquals("&00000003 (3)", value("R3"))
            ask("stepIn")
            stopped("step")
            assertEquals(5, line())
            val stack = ask("stackTrace", "{\"threadId\":1}")
            assertTrue(Regex("\"name\":\"sub\".*\"name\":\"main\\+12\"").containsMatchIn(stack), stack)
            ask("stepOut")
            stopped("step")
            assertEquals(3, line())
            assertEquals("&00000002 (2)", value("R1"))
        } finally {
            file.parentFile.deleteRecursively()
        }
    }

    @Test
    fun mistakesAreReportedToTheEditor() {
        val file = source("bad.asm", " B nowhere\n")
        try {
            connect()
            val failure = ask("launch", "{\"program\":\"${file.path}\"}", succeeds = false)
            assertTrue("bad.asm:1: No such label or constant: nowhere" in failure, failure)
            assertTrue("Only assembler" in ask("launch", "{\"program\":\"../programs/hello.bas\"}", succeeds = false))
            assertTrue("needs a" in ask("launch", succeeds = false))
            ask("stackTrace", succeeds = false)
            ask("nonsense", succeeds = false)
        } finally {
            file.parentFile.deleteRecursively()
        }
    }
}
