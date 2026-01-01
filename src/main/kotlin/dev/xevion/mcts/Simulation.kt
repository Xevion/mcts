package dev.xevion.mcts

import kotlin.random.Random

/**
 * Game simulation logic.
 */
object Simulation {
    /**
     * Execute a bot action, mutating state in place.
     */
    fun executeBotAction(state: WorldState, action: Action) {
        when (action.type) {
            ActionType.MOVE -> {
                val dir = action.direction ?: return
                val newPos = state.botPos + dir
                if (state.isWalkable(newPos)) {
                    state.botPos = newPos
                }
            }
            ActionType.PLACE_BLOCK -> {
                val dir = action.direction ?: return
                if (state.botInventory <= 0) return
                val targetPos = state.botPos + dir
                if (state.inBounds(targetPos) &&
                    state.getCell(targetPos) == CellType.AIR &&
                    targetPos != state.exitPos &&
                    targetPos != state.pursuerPos) {
                    state.setCell(targetPos, CellType.SOLID)
                    state.botInventory--
                }
            }
            ActionType.WAIT -> { /* Do nothing */ }
        }
    }

    /**
     * Execute one tick of pursuer movement.
     * @param fast If true, use greedy movement (no A*). Much faster for MCTS.
     */
    fun executePursuerTick(state: WorldState, config: Config, fast: Boolean = false) {
        // Continue mining if in progress
        state.pursuerMining?.let { (target, ticksSpent) ->
            val newTicks = ticksSpent + 1
            if (newTicks >= config.breakBlockCost) {
                state.setCell(target, CellType.AIR)
                state.pursuerPos = target
                state.pursuerMining = null
            } else {
                state.pursuerMining = target to newTicks
            }
            return
        }

        if (fast) {
            // Fast greedy movement toward bot
            val px = state.pursuerPos.x
            val py = state.pursuerPos.y
            val bx = state.botPos.x
            val by = state.botPos.y

            var bestMove: Triple<Position, Int, Boolean>? = null  // (pos, dist, needsMining)
            var bestDist = state.pursuerPos.manhattanDistance(state.botPos)

            for (dir in Direction.ALL) {
                val newPos = state.pursuerPos + dir
                if (!state.inBounds(newPos)) continue

                val cell = state.getCell(newPos)
                val newDist = newPos.manhattanDistance(state.botPos)

                if (cell == CellType.SOLID) {
                    // Would need to mine - less preferred
                    if (bestMove == null || newDist < bestDist - 2) {
                        bestMove = Triple(newPos, newDist, true)
                        bestDist = newDist
                    }
                } else if (newDist < bestDist) {
                    bestMove = Triple(newPos, newDist, false)
                    bestDist = newDist
                }
            }

            bestMove?.let { (pos, _, needsMining) ->
                if (needsMining) {
                    state.pursuerMining = pos to 1
                } else {
                    state.pursuerPos = pos
                }
            }
        } else {
            // Full A* pathfinding
            val path = Pathfinding.astar(
                state,
                state.pursuerPos,
                state.botPos,
                config.breakBlockCost
            )

            if (path.isNullOrEmpty()) return

            val nextPos = path[0]
            val cell = state.getCell(nextPos)

            if (cell == CellType.SOLID) {
                state.pursuerMining = nextPos to 1
            } else {
                state.pursuerPos = nextPos
            }
        }
    }

    /**
     * Advance the game by one bot action.
     * Bot executes action (may take multiple ticks), pursuer gets that many ticks.
     */
    fun step(state: WorldState, action: Action, config: Config, fast: Boolean = false): WorldState {
        val newState = state.copy()

        executeBotAction(newState, action)
        val ticksElapsed = action.cost

        repeat(ticksElapsed) {
            if (newState.isTerminal) return@repeat
            executePursuerTick(newState, config, fast)
        }

        newState.tick += ticksElapsed
        return newState
    }

    /**
     * Simulate forward using heuristic-guided rollout policy.
     * Used for MCTS rollouts.
     */
    fun simulateToTerminal(
        state: WorldState,
        config: Config,
        maxDepth: Int,
        random: Random = Random
    ): WorldState {
        var current = state.copy()
        var depth = 0

        while (!current.isTerminal && depth < maxDepth) {
            val actions = current.getLegalActions()
            if (actions.isEmpty()) break

            // Score each action with heuristic
            val pursuerDistSq = current.botPos.squaredDistance(current.pursuerPos)
            val exitDistSq = current.botPos.squaredDistance(current.exitPos)

            val scores = actions.map { action ->
                var score = 0.0

                when (action.type) {
                    ActionType.MOVE -> {
                        val dir = action.direction!!
                        val newPos = current.botPos + dir

                        // Prefer moving away from pursuer
                        val newPursuerDist = newPos.squaredDistance(current.pursuerPos)
                        if (newPursuerDist > pursuerDistSq) score += 2.0
                        else if (newPursuerDist < pursuerDistSq) score -= 1.0

                        // Prefer moving toward exit
                        val newExitDist = newPos.squaredDistance(current.exitPos)
                        if (newExitDist < exitDistSq) score += 1.5
                    }
                    ActionType.PLACE_BLOCK -> {
                        if (pursuerDistSq < 36) {  // Within 6 tiles
                            score += 1.0
                            // Extra good if placing toward pursuer
                            val dir = action.direction!!
                            val toPursuerX = current.pursuerPos.x - current.botPos.x
                            val toPursuerY = current.pursuerPos.y - current.botPos.y
                            if (dir.dx * toPursuerX > 0 || dir.dy * toPursuerY > 0) {
                                score += 1.5
                            }
                        }
                    }
                    ActionType.WAIT -> score -= 0.5
                }

                score
            }

            // Weighted random selection
            val minScore = scores.min()
            val weights = scores.map { it - minScore + 0.1 }
            val totalWeight = weights.sum()

            var r = random.nextDouble() * totalWeight
            var selectedIndex = 0
            for (i in weights.indices) {
                r -= weights[i]
                if (r <= 0) {
                    selectedIndex = i
                    break
                }
            }

            current = step(current, actions[selectedIndex], config, fast = true)
            depth++
        }

        return current
    }
}
