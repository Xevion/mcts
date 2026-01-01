package dev.xevion.mcts

import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Monte Carlo Tree Search implementation.
 */
class MCTSNode(
    val state: WorldState,
    val parent: MCTSNode? = null,
    val parentAction: Action? = null
) {
    val children = mutableMapOf<Action, MCTSNode>()
    var visits = 0
    var wins = 0.0
    var untriedActions: MutableList<Action>? = null

    val isFullyExpanded: Boolean
        get() = untriedActions?.isEmpty() ?: true

    val isTerminal: Boolean
        get() = state.isTerminal

    val winRate: Double
        get() = if (visits == 0) 0.0 else wins / visits

    fun ucb1(exploration: Double): Double {
        if (visits == 0) return Double.MAX_VALUE
        val parentVisits = parent?.visits ?: return winRate
        if (parentVisits == 0) return winRate

        return winRate + exploration * sqrt(ln(parentVisits.toDouble()) / visits)
    }

    fun initUntriedActions() {
        if (untriedActions == null) {
            untriedActions = state.getLegalActions().toMutableList()
        }
    }
}

data class MCTSResult(
    val bestAction: Action,
    val root: MCTSNode,
    val iterations: Int,
    val elapsedMs: Long
) {
    fun getActionStats(): List<ActionStat> {
        return root.children.map { (action, child) ->
            ActionStat(action, child.visits, child.winRate, child.ucb1(1.41))
        }.sortedByDescending { it.visits }
    }
}

data class ActionStat(
    val action: Action,
    val visits: Int,
    val winRate: Double,
    val ucbScore: Double
)

object MCTS {
    /**
     * Run MCTS search from the given state.
     */
    fun search(
        state: WorldState,
        config: Config,
        iterations: Int = config.mctsIterations,
        random: Random = Random
    ): MCTSResult {
        val root = MCTSNode(state)
        root.initUntriedActions()

        val startTime = System.currentTimeMillis()

        repeat(iterations) {
            // Select
            var node = select(root, config.mctsExploration)

            // Expand
            if (!node.isTerminal) {
                node.initUntriedActions()
                if (node.untriedActions?.isNotEmpty() == true) {
                    node = expand(node, config, random)
                }
            }

            // Simulate
            val result = simulate(node, config, random)

            // Backpropagate
            backpropagate(node, result)
        }

        val elapsedMs = System.currentTimeMillis() - startTime

        // Select best action by visit count
        val bestAction = if (root.children.isEmpty()) {
            state.getLegalActions().randomOrNull() ?: Action(ActionType.WAIT)
        } else {
            root.children.maxByOrNull { it.value.visits }?.key ?: Action(ActionType.WAIT)
        }

        return MCTSResult(bestAction, root, iterations, elapsedMs)
    }

    private fun select(node: MCTSNode, exploration: Double): MCTSNode {
        var current = node
        while (!current.isTerminal && current.isFullyExpanded) {
            if (current.children.isEmpty()) break
            current = current.children.values.maxByOrNull { it.ucb1(exploration) } ?: break
        }
        return current
    }

    private fun expand(node: MCTSNode, config: Config, random: Random): MCTSNode {
        val untried = node.untriedActions ?: return node
        if (untried.isEmpty()) return node

        val action = untried.removeAt(random.nextInt(untried.size))
        val childState = Simulation.step(node.state, action, config, fast = true)
        val child = MCTSNode(childState, node, action)
        node.children[action] = child
        return child
    }

    private fun simulate(node: MCTSNode, config: Config, random: Random): Double {
        if (node.isTerminal) {
            return node.state.getScore()
        }

        val finalState = Simulation.simulateToTerminal(
            node.state,
            config,
            config.rolloutDepth,
            random
        )
        return finalState.getScore()
    }

    private fun backpropagate(node: MCTSNode?, result: Double) {
        var current = node
        while (current != null) {
            current.visits++
            current.wins += result
            current = current.parent
        }
    }
}
