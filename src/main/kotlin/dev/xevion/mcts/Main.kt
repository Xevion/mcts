package dev.xevion.mcts

import com.github.ajalt.mordant.animation.textAnimation
import com.github.ajalt.mordant.input.KeyboardEvent
import com.github.ajalt.mordant.input.coroutines.receiveKeyEventsFlow
import com.github.ajalt.mordant.terminal.Terminal
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/**
 * Main entry point for the MCTS escape demo.
 */
fun main(args: Array<String>) {
    val simple = "--simple" in args
    val benchmark = "--benchmark" in args
    
    if (benchmark) {
        runBenchmark()
    } else if (simple) {
        runSimple()
    } else {
        runInteractive()
    }
}

fun runBenchmark() {
    val config = Config()
    val state = WorldState.create(config)
    
    println("MCTS Benchmark (Kotlin)")
    println("=" .repeat(50))
    println()
    
    // Warmup
    println("Warming up JIT...")
    repeat(3) {
        MCTS.search(state, config, iterations = 500)
    }
    
    println()
    println("Running benchmarks...")
    println()
    
    for (iters in listOf(100, 500, 1000, 2000, 5000, 10000)) {
        // Run multiple times and average
        val times = mutableListOf<Long>()
        repeat(5) {
            val result = MCTS.search(state, config, iterations = iters)
            times.add(result.elapsedMs)
        }
        
        val avgMs = times.average()
        val msPerIter = avgMs / iters
        println("$iters iterations: ${String.format("%.1f", avgMs)}ms (${String.format("%.4f", msPerIter)}ms per iteration)")
    }
    
    println()
    println("Iterations per second at 1000 iters: ${String.format("%.0f", 1000.0 / MCTS.search(state, config, iterations = 1000).elapsedMs * 1000)}")
}

fun runSimple() {
    val config = Config()
    var state = WorldState.create(config)
    
    println("MCTS Escape Demo - Simple Mode (Kotlin)")
    println("=".repeat(60))
    println()
    
    var stepCount = 0
    val maxSteps = 50
    
    while (!state.isTerminal && stepCount < maxSteps) {
        println()
        println("--- Step ${stepCount + 1} ---")
        
        val result = MCTS.search(state, config)
        println(simpleDisplay(state, result))
        
        state = Simulation.step(state, result.bestAction, config)
        stepCount++
    }
    
    println()
    println("=".repeat(60))
    println("FINAL STATE:")
    println(simpleDisplay(state, null))
    
    val outcome = when {
        state.botWon -> "BOT ESCAPED!"
        state.botLost -> "BOT WAS CAUGHT!"
        state.botSurvived -> "BOT SURVIVED!"
        else -> "Stopped after $stepCount steps"
    }
    println("Result: $outcome")
}

/**
 * Parse a keyboard event into a game command.
 * 
 * Note: This does NOT filter by phase (except for auto-run → Pause).
 * Commands are always sent to the controller, which handles draining
 * during computation. This prevents race conditions where keys pressed
 * during brief phase transitions are silently dropped.
 */
private fun parseCommand(event: KeyboardEvent, isAutoRunning: Boolean): GameCommand? {
    // Quit always works
    if (event.key == "q" || event.key == "Q" || (event.key == "c" && event.ctrl)) {
        return GameCommand.Quit
    }
    
    // During auto-run, any key pauses
    if (isAutoRunning) {
        return GameCommand.Pause
    }
    
    return when (event.key) {
        " " -> GameCommand.Step
        "r", "R" -> GameCommand.ToggleRun
        "=", "+" -> GameCommand.IncreaseIterations
        "-", "_" -> GameCommand.DecreaseIterations
        else -> null
    }
}

/**
 * Terminal-based renderer using Mordant's text animation.
 */
private class TerminalRenderer(terminal: Terminal) : GameRenderer {
    private val animation = terminal.textAnimation<DisplayState> { renderDisplay(it) }
    
    override fun render(snapshot: GameSnapshot) {
        val displayState = DisplayState(
            worldState = snapshot.state,
            mctsResult = snapshot.mctsResult,
            mctsIterations = snapshot.mctsIterations,
            message = snapshot.message,
            isRunning = snapshot.phase == GamePhase.AUTO_RUNNING || snapshot.phase == GamePhase.COMPUTING_MCTS
        )
        animation.update(displayState)
    }
    
    override fun clear() {
        animation.clear()
    }
}

/**
 * Command source that reads from keyboard and filters based on current game phase.
 */
private class KeyboardCommandSource(
    private val channel: Channel<GameCommand>
) : CommandSource {
    override suspend fun receiveWithTimeout(timeoutMs: Long): GameCommand? {
        return withTimeoutOrNull(timeoutMs) { channel.receive() }
    }
    
    override fun tryReceive(): GameCommand? {
        return channel.tryReceive().getOrNull()
    }
    
    override suspend fun drain() {
        while (channel.tryReceive().isSuccess) { /* discard */ }
    }
}

fun runInteractive() = runBlocking {
    val terminal = Terminal()
    
    // Check if terminal is interactive
    if (!terminal.terminalInfo.interactive) {
        println("Error: Interactive mode requires a real terminal.")
        println("Try running with: ./gradlew installDist && ./build/install/mc-mcts/bin/mc-mcts")
        println("Or use simple mode: ./run simple")
        return@runBlocking
    }
    
    val config = Config()
    val renderer = TerminalRenderer(terminal)
    val commandChannel = Channel<GameCommand>(Channel.UNLIMITED)
    val commandSource = KeyboardCommandSource(commandChannel)
    
    val controller = GameController(config, commandSource, renderer)
    
    // Render initial display before entering raw mode for keyboard input
    renderer.render(controller.snapshot())
    
    // Launch keyboard event collector
    val keyboardJob = launch {
        terminal.receiveKeyEventsFlow().collect { event ->
            val isAutoRunning = controller.phase == GamePhase.AUTO_RUNNING
            val command = parseCommand(event, isAutoRunning)
            if (command != null) {
                commandChannel.send(command)
            }
        }
    }
    
    // Give terminal time to initialize, drain spurious events
    delay(100)
    commandSource.drain()
    
    try {
        controller.runLoop()
        
        // Wait briefly for user to see final state
        if (controller.state.isTerminal) {
            withTimeoutOrNull(5000) { commandChannel.receive() }
        }
    } finally {
        keyboardJob.cancel()
        renderer.clear()
        terminal.cursor.show()
    }
}
