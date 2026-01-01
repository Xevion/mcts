package dev.xevion.mcts

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow

/**
 * Commands that can be issued to the game controller.
 */
sealed class GameCommand {
    data object Step : GameCommand()
    data object ToggleRun : GameCommand()
    data object IncreaseIterations : GameCommand()
    data object DecreaseIterations : GameCommand()
    data object Quit : GameCommand()
    data object Pause : GameCommand()
}

/**
 * Current phase of the game loop.
 */
enum class GamePhase {
    WAITING_FOR_INPUT,
    COMPUTING_MCTS,
    AUTO_RUNNING,
    GAME_OVER
}

/**
 * Snapshot of the current game state for display purposes.
 */
data class GameSnapshot(
    val state: WorldState,
    val mctsResult: MCTSResult?,
    val mctsIterations: Int,
    val message: String,
    val phase: GamePhase
)

/**
 * Interface for receiving input commands.
 * Abstracted to allow testing without real keyboard input.
 */
interface CommandSource {
    /** Receive the next command, suspending until available or timeout. Returns null on timeout. */
    suspend fun receiveWithTimeout(timeoutMs: Long): GameCommand?
    
    /** Try to receive a command without blocking. Returns null if none available. */
    fun tryReceive(): GameCommand?
    
    /** Discard all pending commands. */
    suspend fun drain()
}

/**
 * Interface for rendering game state.
 * Abstracted to allow testing without real terminal output.
 */
interface GameRenderer {
    fun render(snapshot: GameSnapshot)
    fun clear()
}

/**
 * Interface for executing game steps (MCTS + simulation).
 * Abstracted to allow fast testing without real MCTS computation.
 */
interface StepExecutor {
    /**
     * Execute one game step: run MCTS search and apply the best action.
     * Returns the new state and MCTS result.
     */
    fun execute(state: WorldState, config: Config, iterations: Int): Pair<WorldState, MCTSResult>
}

/**
 * Real implementation that runs actual MCTS search.
 */
class RealStepExecutor : StepExecutor {
    override fun execute(state: WorldState, config: Config, iterations: Int): Pair<WorldState, MCTSResult> {
        val updateConfig = config.copy(mctsIterations = iterations)
        val result = MCTS.search(state, updateConfig)
        val newState = Simulation.step(state, result.bestAction, updateConfig)
        return newState to result
    }
}

/**
 * Core game controller that manages the game loop.
 * Separated from terminal concerns for testability.
 */
class GameController(
    private val config: Config,
    private val commandSource: CommandSource,
    private val renderer: GameRenderer,
    private val stepExecutor: StepExecutor = RealStepExecutor(),
    initialState: WorldState = WorldState.create(config),
    private val inputTimeoutMs: Long = 100,
    private val autoRunDelayMs: Long = 150
) {
    var state: WorldState = initialState
        private set
    
    var mctsIterations: Int = config.mctsIterations
        private set
    
    var mctsResult: MCTSResult? = null
        private set
    
    var message: String = "Press SPACE to step, R to run"
        private set
    
    var phase: GamePhase = GamePhase.WAITING_FOR_INPUT
        private set
    
    // Counters for testing
    var stepsExecuted: Int = 0
        private set
    
    var commandsProcessed: Int = 0
        private set
    
    fun snapshot() = GameSnapshot(state, mctsResult, mctsIterations, message, phase)
    
    private fun updateDisplay() {
        renderer.render(snapshot())
    }
    
    /**
     * Run the game loop until completion or quit.
     * Returns true if the game reached a terminal state, false if quit early.
     */
    suspend fun runLoop(): Boolean {
        updateDisplay()
        
        while (phase != GamePhase.GAME_OVER) {
            when (phase) {
                GamePhase.WAITING_FOR_INPUT -> handleWaitingForInput()
                GamePhase.AUTO_RUNNING -> handleAutoRunning()
                GamePhase.COMPUTING_MCTS -> {
                    // Transient state - shouldn't stay here
                    phase = GamePhase.WAITING_FOR_INPUT
                }
                GamePhase.GAME_OVER -> break
            }
            
            // Check for quit after each iteration
            if (phase == GamePhase.GAME_OVER) break
        }
        
        // Final display
        updateDisplay()
        return state.isTerminal
    }
    
    private suspend fun handleWaitingForInput() {
        updateDisplay()
        
        val command = commandSource.receiveWithTimeout(inputTimeoutMs)
        if (command == null) {
            // Timeout - just loop
            return
        }
        
        processCommand(command)
    }
    
    /**
     * Process a single command. Exposed for testing.
     */
    suspend fun processCommand(command: GameCommand) {
        commandsProcessed++
        
        when (command) {
            GameCommand.Quit -> {
                phase = GamePhase.GAME_OVER
                message = "Quit"
            }
            
            GameCommand.Step -> {
                executeStep()
            }
            
            GameCommand.ToggleRun -> {
                phase = GamePhase.AUTO_RUNNING
                message = "Running..."
                commandSource.drain()
            }
            
            GameCommand.IncreaseIterations -> {
                mctsIterations = (mctsIterations * 1.5).toInt().coerceAtMost(50000)
                message = "MCTS iterations: $mctsIterations"
            }
            
            GameCommand.DecreaseIterations -> {
                mctsIterations = (mctsIterations / 1.5).toInt().coerceAtLeast(50)
                message = "MCTS iterations: $mctsIterations"
            }
            
            GameCommand.Pause -> {
                // Ignore pause when not running
            }
        }
    }
    
    private suspend fun handleAutoRunning() {
        updateDisplay()
        
        executeStep()
        
        if (phase == GamePhase.GAME_OVER) {
            return
        }
        
        // Brief delay between auto-steps
        delay(autoRunDelayMs)
        
        // Check if user wants to pause
        val pauseCommand = commandSource.tryReceive()
        if (pauseCommand != null) {
            commandSource.drain()
            
            if (pauseCommand == GameCommand.Quit) {
                phase = GamePhase.GAME_OVER
                message = "Quit"
            } else {
                phase = GamePhase.WAITING_FOR_INPUT
                message = "Paused"
            }
        }
    }
    
    /**
     * Execute a single game step (MCTS + simulation). Exposed for testing.
     */
    suspend fun executeStep() {
        phase = GamePhase.COMPUTING_MCTS
        message = "Computing..."
        updateDisplay()
        
        val (newState, result) = stepExecutor.execute(state, config, mctsIterations)
        state = newState
        mctsResult = result
        stepsExecuted++
        
        // Drain any commands that arrived during computation
        commandSource.drain()
        
        // Check for terminal state
        if (state.isTerminal) {
            phase = GamePhase.GAME_OVER
            message = getTerminalMessage(state)
        } else {
            phase = GamePhase.WAITING_FOR_INPUT
            message = ""
        }
    }
    
    companion object {
        fun getTerminalMessage(state: WorldState): String = when {
            state.botWon -> "VICTORY! Bot reached the exit!"
            state.botLost -> "DEFEAT! Bot was caught!"
            state.botSurvived -> "SURVIVED! Time ran out."
            else -> "Game ended"
        }
    }
}

/**
 * CommandSource backed by a Channel.
 */
class ChannelCommandSource(private val channel: Channel<GameCommand>) : CommandSource {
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
