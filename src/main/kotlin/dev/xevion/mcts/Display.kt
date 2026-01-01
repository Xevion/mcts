package dev.xevion.mcts

import com.github.ajalt.mordant.rendering.TextColors.*
import com.github.ajalt.mordant.rendering.TextStyles.*
import com.github.ajalt.mordant.terminal.Terminal

/**
 * State for the interactive display.
 */
data class DisplayState(
    val worldState: WorldState,
    val mctsResult: MCTSResult?,
    val mctsIterations: Int,
    val message: String = "",
    val isRunning: Boolean = false
)

/**
 * Renders the display state to a string for textAnimation.
 */
fun renderDisplay(display: DisplayState): String {
    val state = display.worldState
    val result = display.mctsResult
    val sb = StringBuilder()
    
    // Title
    sb.appendLine(bold("MCTS Escape Demo (Kotlin) - iterations: ${display.mctsIterations}"))
    sb.appendLine()
    
    // Grid
    for (y in 0 until state.height) {
        for (x in 0 until state.width) {
            val pos = Position(x, y)
            val char = when {
                pos == state.botPos && pos == state.pursuerPos -> (magenta + bold)("X")
                pos == state.botPos -> (green + bold)("B")
                pos == state.pursuerPos -> (red + bold)("P")
                state.getCell(pos) == CellType.EXIT -> (yellow + bold)("E")
                state.getCell(pos) == CellType.SOLID -> cyan("#")
                else -> gray(".")
            }
            sb.append("$char ")
        }
        sb.appendLine()
    }
    sb.appendLine()
    
    // Stats
    sb.appendLine("Tick: ${state.tick}/${state.maxTicks}")
    sb.appendLine("Bot inventory: ${state.botInventory} blocks")
    sb.appendLine("Bot position: (${state.botPos.x}, ${state.botPos.y})")
    sb.appendLine("Pursuer position: (${state.pursuerPos.x}, ${state.pursuerPos.y})")
    
    val pathCost = Pathfinding.getPathCost(state)
    sb.appendLine("Pursuer path cost: ${pathCost ?: "No path!"} ticks")
    
    val status = when {
        state.botWon -> (green + bold)("BOT ESCAPED!")
        state.botLost -> (red + bold)("BOT CAUGHT!")
        state.botSurvived -> (yellow + bold)("BOT SURVIVED!")
        else -> "In progress"
    }
    sb.appendLine("Status: $status")
    sb.appendLine()
    
    // MCTS stats
    if (result != null) {
        sb.appendLine("MCTS: ${result.iterations} iterations, ${result.elapsedMs}ms")
        sb.appendLine("Selected: ${bold(result.bestAction.toString())}")
        sb.appendLine()
        
        sb.appendLine(bold("Action          Visits    Win Rate    UCB Score"))
        sb.appendLine("-".repeat(55))
        
        for (stat in result.getActionStats().take(8)) {
            val marker = if (stat.action == result.bestAction) " ${green("<-")}" else ""
            sb.appendLine(
                "${stat.action.toString().padEnd(14)} ${stat.visits.toString().padStart(6)}    " +
                "${String.format("%.2f", stat.winRate).padStart(8)}    " +
                "${String.format("%.2f", stat.ucbScore).padStart(10)}$marker"
            )
        }
    } else {
        sb.appendLine("No MCTS data yet")
    }
    
    sb.appendLine()
    
    // Message
    if (display.message.isNotEmpty()) {
        sb.appendLine(bold(display.message))
        sb.appendLine()
    }
    
    // Controls
    val runStatus = if (display.isRunning) yellow("[RUNNING - Press any key to pause]") else ""
    sb.appendLine(dim("[SPACE] Step  [R] Run  [=/+] More iters  [-/_] Fewer iters  [Q] Quit  $runStatus"))
    
    return sb.toString()
}

/**
 * Simple display for non-interactive mode.
 */
fun simpleDisplay(state: WorldState, result: MCTSResult?): String {
    val sb = StringBuilder()
    
    sb.appendLine("=" .repeat(60))
    sb.appendLine()
    
    // Grid
    for (y in 0 until state.height) {
        sb.append("  ")
        for (x in 0 until state.width) {
            val pos = Position(x, y)
            val char = when {
                pos == state.botPos && pos == state.pursuerPos -> 'X'
                pos == state.botPos -> 'B'
                pos == state.pursuerPos -> 'P'
                state.getCell(pos) == CellType.EXIT -> 'E'
                state.getCell(pos) == CellType.SOLID -> '#'
                else -> '.'
            }
            sb.append("$char ")
        }
        sb.appendLine()
    }
    sb.appendLine()
    
    // Stats
    sb.appendLine("Tick: ${state.tick}/${state.maxTicks}")
    sb.appendLine("Bot inventory: ${state.botInventory} blocks")
    sb.appendLine("Bot position: (${state.botPos.x}, ${state.botPos.y})")
    sb.appendLine("Pursuer position: (${state.pursuerPos.x}, ${state.pursuerPos.y})")
    
    val pathCost = Pathfinding.getPathCost(state)
    sb.appendLine("Pursuer path cost: ${pathCost ?: "No path!"} ticks")
    
    val status = when {
        state.botWon -> "BOT ESCAPED!"
        state.botLost -> "BOT CAUGHT!"
        state.botSurvived -> "BOT SURVIVED!"
        else -> "In progress"
    }
    sb.appendLine("Status: $status")
    sb.appendLine()
    
    // MCTS stats
    if (result != null) {
        sb.appendLine("MCTS: ${result.iterations} iterations, ${result.elapsedMs}ms")
        sb.appendLine("Selected: ${result.bestAction}")
        sb.appendLine()
        
        sb.appendLine("Action          Visits    Win Rate    UCB Score")
        sb.appendLine("-".repeat(50))
        
        for (stat in result.getActionStats().take(8)) {
            val marker = if (stat.action == result.bestAction) " <-" else ""
            sb.appendLine(
                "${stat.action.toString().padEnd(14)} ${stat.visits.toString().padStart(6)}    " +
                "${String.format("%.2f", stat.winRate).padStart(8)}    " +
                "${String.format("%.2f", stat.ucbScore).padStart(10)}$marker"
            )
        }
    } else {
        sb.appendLine("No MCTS data yet")
    }
    
    sb.appendLine()
    sb.appendLine("=".repeat(60))
    
    return sb.toString()
}
