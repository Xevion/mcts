package dev.xevion.mcts

/**
 * Core types for the MCTS escape simulation.
 */

enum class CellType {
    AIR, SOLID, EXIT
}

enum class Direction(val dx: Int, val dy: Int) {
    NORTH(0, -1),
    SOUTH(0, 1),
    EAST(1, 0),
    WEST(-1, 0);

    companion object {
        val ALL = entries.toTypedArray()
    }
}

enum class ActionType {
    MOVE, PLACE_BLOCK, WAIT
}

data class Action(
    val type: ActionType,
    val direction: Direction? = null
) {
    val cost: Int
        get() = when (type) {
            ActionType.MOVE -> 1
            ActionType.PLACE_BLOCK -> 2
            ActionType.WAIT -> 1
        }

    override fun toString(): String = when (type) {
        ActionType.WAIT -> "WAIT"
        ActionType.MOVE -> "MOVE_${direction?.name ?: "?"}"
        ActionType.PLACE_BLOCK -> "PLACE_${direction?.name ?: "?"}"
    }
}

data class Position(val x: Int, val y: Int) {
    operator fun plus(dir: Direction) = Position(x + dir.dx, y + dir.dy)
    
    fun manhattanDistance(other: Position): Int =
        kotlin.math.abs(x - other.x) + kotlin.math.abs(y - other.y)
    
    fun squaredDistance(other: Position): Int {
        val dx = x - other.x
        val dy = y - other.y
        return dx * dx + dy * dy
    }
}

/**
 * Configuration for the simulation.
 */
data class Config(
    val gridWidth: Int = 20,
    val gridHeight: Int = 15,
    val maxTicks: Int = 100,
    val moveCost: Int = 1,
    val placeBlockCost: Int = 2,
    val breakBlockCost: Int = 3,
    val botStartInventory: Int = 8,
    val mctsIterations: Int = 1000,
    val mctsExploration: Double = 1.41,
    val rolloutDepth: Int = 15
)
