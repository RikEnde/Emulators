// SPDX-License-Identifier: BSD-3-Clause

package spectrum.host

import slop.dap.DapServer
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
    private val programs = File(System.getProperty("spectrum.programs"))
    private val emulator = Emulator(
        loadRom(null),
        sound = false,
        object : Emulator.Listener {
            override fun frameReady() {}
            override fun stopped(error: Throwable) {}
        },
    ).apply { typesWords = true }
    @Volatile private var quit = false
    private val server = DapServer(0, EditorHost(emulator) { quit = true })
    private lateinit var socket: Socket
    private lateinit var input: DataInputStream
    private val events = ArrayDeque<String>()
    private var sequence = 0

    /** Starts the emulator and connects. */
    private fun connect() {
        emulator.start()
        server.start()
        socket = Socket("127.0.0.1", server.port).apply { soTimeout = 60_000 }
        input = DataInputStream(socket.getInputStream().buffered())
        assertTrue("\"supportsConfigurationDoneRequest\":true" in ask("initialize", "{\"adapterID\":\"zx-spectrum\"}"))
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

    @Test
    fun debugsTheGreeting() {
        connect()
        val source = File(programs, "greeting.asm")
        val text = source.readLines()
        fun lineOf(code: String) = text.indexOfFirst { code in it } + 1
        val load = lineOf("LD A,(HL)")

        // On the label above it: it moves to the instruction.
        val set = launch(source, load - 1)
        assertEquals("loop", text[load - 2])
        assertTrue("\"verified\":true,\"line\":$load" in set, set)
        assertTrue("\"hitBreakpointIds\":[1]" in stopped("breakpoint"))
        assertEquals(load, line())
        assertEquals("\$800F (32783)", value("HL"))
        assertEquals("\$1601 (5633)", value("chanopen"))
        val stack = ask("stackTrace", "{\"threadId\":1}")
        assertTrue("\"name\":\"loop\"" in stack && "greeting.asm" in stack, stack)
        assertTrue("\"name\":\"message\"" in ask("variables", "{\"variablesReference\":3}"))
        val registers = ask("variables", "{\"variablesReference\":1}")
        assertTrue("\"name\":\"PC\",\"value\":\"\$8008\"" in registers, registers)
        val memory = ask("readMemory", "{\"memoryReference\":\"0x8008\",\"count\":2}")
        assertTrue(Base64.getEncoder().encodeToString(byteArrayOf(0x7E, 0xB7.toByte())) in memory, memory)

        for (next in listOf("OR A", "RET Z", "RST print", "INC HL")) {
            // The ROM has no source, so a step into the RST goes over it.
            ask(if (next == "INC HL") "stepIn" else "next", "{\"threadId\":1}")
            stopped("step")
            assertEquals(lineOf(next), line())
        }
        ask("continue", "{\"threadId\":1}")
        stopped("breakpoint")
        assertEquals("\$8010 (32784)", value("HL"))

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
    fun stepsBySourceLineIntoAndOutOfSubroutines() {
        val file = File(Files.createTempDirectory("zx-spectrum").toFile(), "steps.asm")
        file.writeText(" ORG \$8000\nmain LD B,1\n CALL more\n RET\nmore\n INC B\n LD C,2\n RET\n")
        try {
            connect()
            launch(file, extra = ",\"stopOnEntry\":true")
            stopped("entry")
            assertEquals(2, line())
            ask("next")
            stopped("step")
            assertEquals(3, line())
            assertEquals("$01 (1)", value("B"))
            ask("stepIn")
            stopped("step")
            assertEquals(6, line())
            val stack = ask("stackTrace", "{\"threadId\":1}")
            assertTrue(Regex("\"name\":\"more\".*\"name\":\"main\\+2\"").containsMatchIn(stack), stack)
            ask("next")
            stopped("step")
            assertEquals(7, line())
            ask("stepOut")
            stopped("step")
            assertEquals(4, line())
            assertEquals("$02 (2)", value("B"))
            assertEquals("$02 (2)", value("C"))
        } finally {
            file.parentFile.deleteRecursively()
        }
    }

    @Test
    fun mistakesAreReportedToTheEditor() {
        val file = File(Files.createTempDirectory("zx-spectrum").toFile(), "bad.asm")
        file.writeText(" ORG \$8000\n JP nowhere\n")
        try {
            connect()
            val failure = ask("launch", "{\"program\":\"${file.path}\"}", succeeds = false)
            assertTrue("bad.asm:2: No such label or constant: nowhere" in failure, failure)
            val basic = File(programs, "hello.bas").path
            assertTrue("Only assembler" in ask("launch", "{\"program\":\"$basic\"}", succeeds = false))
        } finally {
            file.parentFile.deleteRecursively()
        }
    }
}
