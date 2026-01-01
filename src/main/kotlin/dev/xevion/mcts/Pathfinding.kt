package dev.xevion.mcts

import java.util.PriorityQueue

/**
 * A* pathfinding for the pursuer.
 */
object Pathfinding {
    private data class Node(
        val pos: Position,
        val g: Int,
        val f: Int
    ) : Comparable<Node> {
        override fun compareTo(other: Node): Int = f.compareTo(other.f)
    }

    /**
     * Find path from start to goal.
     * Returns list of positions (excluding start, including goal), or null if no path.
     */
    fun astar(
        state: WorldState,
        start: Position,
        goal: Position,
        breakCost: Int = 3
    ): List<Position>? {
        val openSet = PriorityQueue<Node>()
        val cameFrom = mutableMapOf<Position, Position>()
        val gScore = mutableMapOf<Position, Int>()

        gScore[start] = 0
        openSet.add(Node(start, 0, start.manhattanDistance(goal)))

        while (openSet.isNotEmpty()) {
            val current = openSet.poll()

            if (current.pos == goal) {
                // Reconstruct path
                val path = mutableListOf<Position>()
                var pos: Position? = goal
                while (pos != null && pos != start) {
                    path.add(pos)
                    pos = cameFrom[pos]
                }
                path.reverse()
                return path
            }

            for (dir in Direction.ALL) {
                val neighbor = current.pos + dir
                if (!state.inBounds(neighbor)) continue

                val cell = state.getCell(neighbor)
                val moveCost = if (cell == CellType.SOLID) breakCost else 1
                val tentativeG = gScore[current.pos]!! + moveCost

                if (tentativeG < (gScore[neighbor] ?: Int.MAX_VALUE)) {
                    cameFrom[neighbor] = current.pos
                    gScore[neighbor] = tentativeG
                    val f = tentativeG + neighbor.manhattanDistance(goal)
                    openSet.add(Node(neighbor, tentativeG, f))
                }
            }
        }

        return null
    }

    /**
     * Get the path cost from pursuer to bot.
     */
    fun getPathCost(state: WorldState, breakCost: Int = 3): Int? {
        val path = astar(state, state.pursuerPos, state.botPos, breakCost) ?: return null

        var cost = 0
        for (pos in path) {
            cost += if (state.getCell(pos) == CellType.SOLID) breakCost else 1
        }
        return cost
    }
}
