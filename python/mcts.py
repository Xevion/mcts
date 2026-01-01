"""Monte Carlo Tree Search implementation."""

from __future__ import annotations

import math
import random
import time
from dataclasses import dataclass, field
from typing import TYPE_CHECKING

from actions import Action, get_legal_actions
from config import Config
from simulation import simulate_to_terminal, step

if TYPE_CHECKING:
    from world import WorldState


@dataclass
class MCTSNode:
    """A node in the MCTS tree."""

    state: WorldState
    parent: MCTSNode | None = None
    parent_action: Action | None = None  # Action that led to this node
    children: dict[Action, MCTSNode] = field(default_factory=dict)
    visits: int = 0
    wins: float = 0.0  # Cumulative score (not just win/loss)
    untried_actions: list[Action] | None = None

    def __post_init__(self):
        if self.untried_actions is None:
            self.untried_actions = get_legal_actions(self.state)

    @property
    def is_fully_expanded(self) -> bool:
        return self.untried_actions is None or len(self.untried_actions) == 0

    @property
    def is_terminal(self) -> bool:
        return self.state.is_terminal()

    @property
    def win_rate(self) -> float:
        if self.visits == 0:
            return 0.0
        return self.wins / self.visits

    def ucb1(self, exploration: float) -> float:
        """
        Upper Confidence Bound for Trees.
        Returns infinity for unvisited nodes to ensure exploration.
        """
        if self.visits == 0:
            return float("inf")
        if self.parent is None or self.parent.visits == 0:
            return self.win_rate

        exploitation = self.win_rate
        exploration_term = exploration * math.sqrt(
            math.log(self.parent.visits) / self.visits
        )
        return exploitation + exploration_term


@dataclass
class MCTSResult:
    """Result of an MCTS search."""

    best_action: Action
    root: MCTSNode
    iterations: int
    elapsed_ms: float

    def get_action_stats(self) -> list[tuple[Action, int, float, float]]:
        """
        Returns stats for each action tried from root.
        List of (action, visits, win_rate, ucb_score).
        """
        stats = []
        for action, child in self.root.children.items():
            stats.append((
                action,
                child.visits,
                child.win_rate,
                child.ucb1(1.41),  # Use standard exploration constant for display
            ))
        # Sort by visits descending
        stats.sort(key=lambda x: x[1], reverse=True)
        return stats


def select(node: MCTSNode, exploration: float) -> MCTSNode:
    """
    Select a leaf node using UCB1.
    Traverses down the tree, always picking the child with highest UCB1 score.
    """
    while not node.is_terminal and node.is_fully_expanded:
        if not node.children:
            break
        # Select child with highest UCB1
        node = max(node.children.values(), key=lambda n: n.ucb1(exploration))
    return node


def expand(node: MCTSNode, config: Config) -> MCTSNode:
    """
    Expand the node by adding a child for one untried action.
    Returns the new child node.
    """
    if node.is_terminal or not node.untried_actions:
        return node

    # Pick a random untried action
    action = random.choice(node.untried_actions)
    node.untried_actions.remove(action)

    # Create child state
    child_state = step(node.state, action, config)
    child = MCTSNode(state=child_state, parent=node, parent_action=action)
    node.children[action] = child

    return child


def simulate(node: MCTSNode, config: Config) -> float:
    """
    Simulate a random playout from this node and return the result.
    Returns a score from 0.0 to 1.0.
    
    Uses fast=True for evaluation during rollouts (Manhattan distance instead of A*)
    for significant performance improvement.
    """
    if node.is_terminal:
        return node.state.get_outcome_score(fast=True)

    final_state = simulate_to_terminal(
        node.state,
        config,
        max_depth=config.mcts.rollout_depth,
    )
    return final_state.get_outcome_score(fast=True)


def backpropagate(node: MCTSNode | None, result: float) -> None:
    """
    Backpropagate the result up the tree.
    """
    while node is not None:
        node.visits += 1
        node.wins += result
        node = node.parent


def mcts_search(
    state: WorldState,
    config: Config,
    iterations: int | None = None,
    time_limit_ms: float | None = None,
) -> MCTSResult:
    """
    Run MCTS from the given state.
    
    Either iterations or time_limit_ms should be specified.
    If both are specified, stops when either limit is reached.
    If neither is specified, uses config.mcts.iterations.
    """
    if iterations is None and time_limit_ms is None:
        iterations = config.mcts.iterations

    root = MCTSNode(state=state)
    exploration = config.mcts.exploration_constant

    start_time = time.perf_counter()
    iteration_count = 0

    while True:
        # Check stopping conditions
        if iterations is not None and iteration_count >= iterations:
            break
        if time_limit_ms is not None:
            elapsed = (time.perf_counter() - start_time) * 1000
            if elapsed >= time_limit_ms:
                break

        # MCTS iteration: Select -> Expand -> Simulate -> Backpropagate
        leaf = select(root, exploration)

        if not leaf.is_terminal:
            leaf = expand(leaf, config)

        result = simulate(leaf, config)
        backpropagate(leaf, result)

        iteration_count += 1

    # Select best action (highest visit count is more robust than highest win rate)
    if not root.children:
        # No children expanded - return a random legal action
        actions = get_legal_actions(state)
        best_action = random.choice(actions) if actions else Action(type=ActionType.WAIT)
    else:
        best_action = max(root.children.keys(), key=lambda a: root.children[a].visits)

    elapsed_ms = (time.perf_counter() - start_time) * 1000

    return MCTSResult(
        best_action=best_action,
        root=root,
        iterations=iteration_count,
        elapsed_ms=elapsed_ms,
    )


# Need to import ActionType for the fallback case
from actions import ActionType
