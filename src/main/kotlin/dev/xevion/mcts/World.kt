package dev.xevion.mcts

/**
 * World state representation.
 * Uses a mutable grid for performance, but copy() creates a deep copy.
 */
class WorldState private constructor(
    val grid: Array<IntArray>,  // 0=AIR, 1=SOLID, 2=EXIT
    var botPos: Position,
    var pursuerPos: Position,
    var botInventory: Int,
    var tick: Int,
    val exitPos: Position,
    val maxTicks: Int,
    var pursuerMining: Pair<Position, Int>? = null  // (target, ticksSpent)
) {
    val width: Int get() = grid[0].size
    val height: Int get() = grid.size

    fun copy(): WorldState = WorldState(
        grid = Array(height) { grid[it].copyOf() },
        botPos = botPos,
        pursuerPos = pursuerPos,
        botInventory = botInventory,
        tick = tick,
        exitPos = exitPos,
        maxTicks = maxTicks,
        pursuerMining = pursuerMining
    )

    fun inBounds(x: Int, y: Int): Boolean =
        x in 0 until width && y in 0 until height

    fun inBounds(pos: Position): Boolean = inBounds(pos.x, pos.y)

    fun getCell(x: Int, y: Int): CellType =
        if (!inBounds(x, y)) CellType.SOLID
        else CellType.entries[grid[y][x]]

    fun getCell(pos: Position): CellType = getCell(pos.x, pos.y)

    fun setCell(pos: Position, type: CellType) {
        if (inBounds(pos)) {
            grid[pos.y][pos.x] = type.ordinal
        }
    }

    fun isWalkable(pos: Position): Boolean {
        val cell = getCell(pos)
        return cell == CellType.AIR || cell == CellType.EXIT
    }

    val isTerminal: Boolean
        get() = botWon || botLost || tick >= maxTicks

    val botWon: Boolean
        get() = botPos == exitPos

    val botLost: Boolean
        get() = botPos == pursuerPos

    val botSurvived: Boolean
        get() = tick >= maxTicks && !botLost

    /**
     * Fast evaluation using Manhattan distance (no A*).
     * Returns score from 0.0 to 1.0.
     */
    fun getScore(): Double {
        if (botWon) return 1.0
        if (botLost) return 0.0

        val exitDistance = botPos.manhattanDistance(exitPos)
        val maxDistance = width + height
        val exitScore = 1.0 - (exitDistance.toDouble() / maxDistance)

        val pursuerDistance = pursuerPos.manhattanDistance(botPos)
        val pursuerScore = minOf(pursuerDistance / 30.0, 1.0)

        val margin = pursuerDistance - exitDistance
        val marginScore = ((margin + 15) / 30.0).coerceIn(0.0, 1.0)

        val score = 0.50 * exitScore + 0.35 * marginScore + 0.15 * pursuerScore
        return 0.1 + 0.8 * score
    }

    companion object {
        fun create(config: Config): WorldState {
            val map = listOf(
                "....................",
                "....................",
                ".................P..",
                "....#####...........",
                "....#...#...........",
                "....#...#...........",
                "....#.......#####...",
                "....#.......#.......",
                "....###.#...#.......",
                "........#...#.......",
                "........#####.......",
                "....................",
                "..B.................",
                "....................",
                "..................E."
            )

            val height = map.size
            val width = map[0].length
            val grid = Array(height) { IntArray(width) }

            var botPos = Position(2, 12)
            var pursuerPos = Position(17, 2)
            var exitPos = Position(18, 14)

            for (y in map.indices) {
                for (x in map[y].indices) {
                    when (map[y][x]) {
                        '#' -> grid[y][x] = CellType.SOLID.ordinal
                        'E' -> {
                            grid[y][x] = CellType.EXIT.ordinal
                            exitPos = Position(x, y)
                        }
                        'B' -> {
                            grid[y][x] = CellType.AIR.ordinal
                            botPos = Position(x, y)
                        }
                        'P' -> {
                            grid[y][x] = CellType.AIR.ordinal
                            pursuerPos = Position(x, y)
                        }
                        else -> grid[y][x] = CellType.AIR.ordinal
                    }
                }
            }

            return WorldState(
                grid = grid,
                botPos = botPos,
                pursuerPos = pursuerPos,
                botInventory = config.botStartInventory,
                tick = 0,
                exitPos = exitPos,
                maxTicks = config.maxTicks
            )
        }
    }
}

/**
 * Get all legal actions for the bot.
 */
fun WorldState.getLegalActions(): List<Action> {
    val actions = mutableListOf<Action>()

    // Movement
    for (dir in Direction.ALL) {
        val newPos = botPos + dir
        if (isWalkable(newPos)) {
            actions.add(Action(ActionType.MOVE, dir))
        }
    }

    // Place block
    if (botInventory > 0) {
        for (dir in Direction.ALL) {
            val targetPos = botPos + dir
            if (inBounds(targetPos) && 
                getCell(targetPos) == CellType.AIR &&
                targetPos != exitPos &&
                targetPos != pursuerPos) {
                actions.add(Action(ActionType.PLACE_BLOCK, dir))
            }
        }
    }

    // Wait is always legal
    actions.add(Action(ActionType.WAIT))

    return actions
}
