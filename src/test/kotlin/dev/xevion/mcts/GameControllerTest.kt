package dev.xevion.mcts

import kotlinx.coroutines.test.runTest
import kotlin.test.*

/**
 * Test implementation of CommandSource.
 */
class TestCommandSource : CommandSource {
    private val queue = ArrayDeque<GameCommand>()
    var drainCount = 0
        private set
    
    fun queue(vararg commands: GameCommand) {
        commands.forEach { queue.addLast(it) }
    }
    
    override suspend fun receiveWithTimeout(timeoutMs: Long): GameCommand? {
        return queue.removeFirstOrNull()
    }
    
    override fun tryReceive(): GameCommand? {
        return queue.removeFirstOrNull()
    }
    
    override suspend fun drain() {
        drainCount++
        queue.clear()
    }
    
    fun pendingCount(): Int = queue.size
}

/**
 * Test implementation of GameRenderer.
 */
class TestRenderer : GameRenderer {
    private val snapshots = mutableListOf<GameSnapshot>()
    
    override fun render(snapshot: GameSnapshot) {
        snapshots.add(snapshot)
    }
    
    override fun clear() {}
    
    fun getSnapshots(): List<GameSnapshot> = snapshots.toList()
    fun lastSnapshot(): GameSnapshot? = snapshots.lastOrNull()
    fun messagesRendered(): List<String> = snapshots.map { it.message }
}

/**
 * Fake step executor that instantly advances the game tick.
 */
class FakeStepExecutor : StepExecutor {
    var executionCount = 0
        private set
    
    override fun execute(state: WorldState, config: Config, iterations: Int): Pair<WorldState, MCTSResult> {
        executionCount++
        val action = Action(ActionType.WAIT)
        val newState = state.copy()
        newState.tick += 1
        val fakeResult = MCTSResult(
            bestAction = action,
            root = MCTSNode(state),
            iterations = iterations,
            elapsedMs = 1
        )
        return newState to fakeResult
    }
}

class GameControllerTest {
    
    private lateinit var commandSource: TestCommandSource
    private lateinit var renderer: TestRenderer
    private lateinit var stepExecutor: FakeStepExecutor
    private lateinit var config: Config
    
    @BeforeTest
    fun setup() {
        commandSource = TestCommandSource()
        renderer = TestRenderer()
        stepExecutor = FakeStepExecutor()
        config = Config()
    }
    
    private fun createController(): GameController {
        return GameController(
            config = config,
            commandSource = commandSource,
            renderer = renderer,
            stepExecutor = stepExecutor,
            initialState = WorldState.create(config)
        )
    }
    
    @Test
    fun `Step command executes exactly one step`() = runTest {
        val controller = createController()
        val initialTick = controller.state.tick
        
        controller.processCommand(GameCommand.Step)
        
        assertEquals(1, controller.stepsExecuted)
        assertEquals(1, stepExecutor.executionCount)
        assertEquals(initialTick + 1, controller.state.tick)
        assertEquals(GamePhase.WAITING_FOR_INPUT, controller.phase)
    }
    
    @Test
    fun `two Step commands execute exactly two steps`() = runTest {
        val controller = createController()
        val initialTick = controller.state.tick
        
        controller.processCommand(GameCommand.Step)
        controller.processCommand(GameCommand.Step)
        
        assertEquals(2, controller.stepsExecuted)
        assertEquals(2, stepExecutor.executionCount)
        assertEquals(initialTick + 2, controller.state.tick)
    }
    
    @Test
    fun `Step drains pending commands`() = runTest {
        val controller = createController()
        
        // Queue extra commands that should be drained after step
        commandSource.queue(GameCommand.Step, GameCommand.Step, GameCommand.Step)
        
        controller.processCommand(GameCommand.Step)
        
        assertEquals(1, stepExecutor.executionCount, "Only the direct Step should execute")
        assertEquals(1, commandSource.drainCount, "drain() should have been called")
        assertEquals(0, commandSource.pendingCount(), "Pending commands should be cleared")
    }
    
    @Test
    fun `IncreaseIterations updates iteration count`() = runTest {
        val controller = createController()
        val initialIterations = controller.mctsIterations
        
        controller.processCommand(GameCommand.IncreaseIterations)
        
        assertEquals((initialIterations * 1.5).toInt(), controller.mctsIterations)
        assertEquals(0, stepExecutor.executionCount, "No step should be executed")
    }
    
    @Test
    fun `DecreaseIterations updates iteration count`() = runTest {
        val controller = createController()
        val initialIterations = controller.mctsIterations
        
        controller.processCommand(GameCommand.DecreaseIterations)
        
        assertEquals((initialIterations / 1.5).toInt(), controller.mctsIterations)
    }
    
    @Test
    fun `Quit command sets phase to GAME_OVER`() = runTest {
        val controller = createController()
        
        controller.processCommand(GameCommand.Quit)
        
        assertEquals(GamePhase.GAME_OVER, controller.phase)
        assertEquals(0, stepExecutor.executionCount)
        assertEquals("Quit", controller.message)
    }
    
    @Test
    fun `ToggleRun enters AUTO_RUNNING phase`() = runTest {
        val controller = createController()
        
        controller.processCommand(GameCommand.ToggleRun)
        
        assertEquals(GamePhase.AUTO_RUNNING, controller.phase)
        assertEquals("Running...", controller.message)
    }
    
    @Test
    fun `ToggleRun drains pending commands`() = runTest {
        val controller = createController()
        commandSource.queue(GameCommand.Step, GameCommand.Step)
        
        controller.processCommand(GameCommand.ToggleRun)
        
        assertEquals(1, commandSource.drainCount)
        assertEquals(0, commandSource.pendingCount())
    }
    
    @Test
    fun `Pause is ignored when in WAITING_FOR_INPUT phase`() = runTest {
        val controller = createController()
        assertEquals(GamePhase.WAITING_FOR_INPUT, controller.phase)
        
        controller.processCommand(GameCommand.Pause)
        
        assertEquals(GamePhase.WAITING_FOR_INPUT, controller.phase)
        assertEquals(0, stepExecutor.executionCount)
    }
    
    @Test
    fun `executeStep shows Computing message`() = runTest {
        val controller = createController()
        
        controller.executeStep()
        
        val messages = renderer.messagesRendered()
        assertTrue(messages.contains("Computing..."), "Should have rendered 'Computing...' message")
    }
    
    @Test
    fun `executeStep transitions through COMPUTING_MCTS phase`() = runTest {
        val controller = createController()
        assertEquals(GamePhase.WAITING_FOR_INPUT, controller.phase)
        
        controller.executeStep()
        
        // After completion, should be back to WAITING_FOR_INPUT
        assertEquals(GamePhase.WAITING_FOR_INPUT, controller.phase)
        assertEquals(1, stepExecutor.executionCount)
    }
    
    @Test
    fun `commands are counted correctly`() = runTest {
        val controller = createController()
        
        controller.processCommand(GameCommand.IncreaseIterations)
        controller.processCommand(GameCommand.DecreaseIterations)
        controller.processCommand(GameCommand.Step)
        controller.processCommand(GameCommand.Quit)
        
        assertEquals(4, controller.commandsProcessed)
    }
    
    @Test
    fun `iteration bounds are respected`() = runTest {
        val controller = createController()
        
        // Try to go below minimum
        repeat(20) {
            controller.processCommand(GameCommand.DecreaseIterations)
        }
        assertTrue(controller.mctsIterations >= 50, "Iterations should not go below 50")
        
        // Try to go above maximum  
        repeat(50) {
            controller.processCommand(GameCommand.IncreaseIterations)
        }
        assertTrue(controller.mctsIterations <= 50000, "Iterations should not exceed 50000")
    }
}

/**
 * Tests for keyboard input parsing.
 */
class KeyboardInputTest {
    
    @Test
    fun `parseCommand returns commands for all valid keys regardless of phase`() {
        // parseCommand should NOT filter by phase for most commands
        // The controller handles phase-based behavior (draining during compute, etc.)
        
        val spaceEvent = FakeKeyboardEvent(" ")
        val rEvent = FakeKeyboardEvent("r")
        val qEvent = FakeKeyboardEvent("q")
        val plusEvent = FakeKeyboardEvent("+")
        val minusEvent = FakeKeyboardEvent("-")
        
        // All commands should be produced regardless of phase (except Pause which is phase-specific)
        assertEquals(GameCommand.Step, parseCommandTestable(spaceEvent))
        assertEquals(GameCommand.ToggleRun, parseCommandTestable(rEvent))
        assertEquals(GameCommand.Quit, parseCommandTestable(qEvent))
        assertEquals(GameCommand.IncreaseIterations, parseCommandTestable(plusEvent))
        assertEquals(GameCommand.DecreaseIterations, parseCommandTestable(minusEvent))
    }
    
    @Test
    fun `parseCommand returns Pause during auto-run for any key`() {
        val spaceEvent = FakeKeyboardEvent(" ")
        val rEvent = FakeKeyboardEvent("r")
        
        // During auto-run, any key becomes Pause
        assertEquals(GameCommand.Pause, parseCommandTestable(spaceEvent, isAutoRunning = true))
        assertEquals(GameCommand.Pause, parseCommandTestable(rEvent, isAutoRunning = true))
    }
    
    @Test
    fun `parseCommand returns Quit for q regardless of mode`() {
        val qEvent = FakeKeyboardEvent("q")
        val ctrlCEvent = FakeKeyboardEvent("c", ctrl = true)
        
        assertEquals(GameCommand.Quit, parseCommandTestable(qEvent))
        assertEquals(GameCommand.Quit, parseCommandTestable(qEvent, isAutoRunning = true))
        assertEquals(GameCommand.Quit, parseCommandTestable(ctrlCEvent))
        assertEquals(GameCommand.Quit, parseCommandTestable(ctrlCEvent, isAutoRunning = true))
    }
    
    @Test
    fun `parseCommand returns null for unknown keys`() {
        val unknownEvent = FakeKeyboardEvent("x")
        assertNull(parseCommandTestable(unknownEvent))
    }
}

/**
 * Fake keyboard event for testing parseCommand logic.
 */
data class FakeKeyboardEvent(
    val key: String,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false
)

/**
 * Testable version of parseCommand that doesn't depend on Mordant types.
 * Phase is simplified to just isAutoRunning since that's the only relevant state.
 */
fun parseCommandTestable(event: FakeKeyboardEvent, isAutoRunning: Boolean = false): GameCommand? {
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
