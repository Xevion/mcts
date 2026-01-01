"""World state representation and grid operations."""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Optional

import numpy as np

from config import CellType, Config, default_map, DIRECTIONS


@dataclass
class PendingAction:
    """
    Represents an action currently being executed.
    Used for future interleaved tick resolution.
    """

    action_type: str  # "move", "place", "break", "wait"
    direction: Optional[tuple[int, int]]
    ticks_remaining: int


@dataclass
class WorldState:
    """
    Immutable-ish representation of the game state.
    Use copy() to create a new instance for MCTS branching.
    """

    grid: np.ndarray
    bot_pos: tuple[int, int]
    pursuer_pos: tuple[int, int]
    bot_inventory: int
    tick: int
    exit_pos: tuple[int, int]
    max_ticks: int

    # For future interleaved action support
    bot_pending: Optional[PendingAction] = None
    pursuer_pending: Optional[PendingAction] = None

    # Track pursuer's mining progress (position being mined, ticks spent)
    pursuer_mining: Optional[tuple[tuple[int, int], int]] = None

    def copy(self) -> WorldState:
        """Create a deep copy for MCTS simulation."""
        return WorldState(
            grid=self.grid.copy(),
            bot_pos=self.bot_pos,
            pursuer_pos=self.pursuer_pos,
            bot_inventory=self.bot_inventory,
            tick=self.tick,
            exit_pos=self.exit_pos,
            max_ticks=self.max_ticks,
            bot_pending=self.bot_pending,
            pursuer_pending=self.pursuer_pending,
            pursuer_mining=self.pursuer_mining,
        )

    def in_bounds(self, x: int, y: int) -> bool:
        """Check if coordinates are within grid bounds."""
        return 0 <= x < self.grid.shape[1] and 0 <= y < self.grid.shape[0]

    def get_cell(self, x: int, y: int) -> int:
        """Get cell type at position. Returns SOLID if out of bounds."""
        if not self.in_bounds(x, y):
            return CellType.SOLID
        return int(self.grid[y, x])

    def set_cell(self, x: int, y: int, cell_type: int) -> None:
        """Set cell type at position."""
        if self.in_bounds(x, y):
            self.grid[y, x] = cell_type

    def is_walkable(self, x: int, y: int) -> bool:
        """Check if a cell can be walked through (air or exit)."""
        cell = self.get_cell(x, y)
        return cell == CellType.AIR or cell == CellType.EXIT

    def is_terminal(self) -> bool:
        """Check if the game has ended."""
        return self.bot_won() or self.bot_lost() or self.tick >= self.max_ticks

    def bot_won(self) -> bool:
        """Bot wins by reaching the exit."""
        return self.bot_pos == self.exit_pos

    def bot_lost(self) -> bool:
        """Bot loses if pursuer catches it (same position)."""
        return self.bot_pos == self.pursuer_pos

    def bot_survived(self) -> bool:
        """Bot survived if it reached max ticks without being caught."""
        return self.tick >= self.max_ticks and not self.bot_lost()

    def get_outcome_score(self, fast: bool = False) -> float:
        """
        Returns a score from 0.0 to 1.0 representing the outcome.
        1.0 = bot won (reached exit)
        0.0 = bot lost (caught)
        
        Args:
            fast: If True, use cheap Manhattan distance instead of A*.
                  Use fast=True during MCTS rollouts for performance.
        """
        if self.bot_won():
            return 1.0
        if self.bot_lost():
            return 0.0

        # Distance from bot to exit (lower is better)
        exit_dx = abs(self.bot_pos[0] - self.exit_pos[0])
        exit_dy = abs(self.bot_pos[1] - self.exit_pos[1])
        exit_distance = exit_dx + exit_dy  # Manhattan distance
        max_distance = self.grid.shape[0] + self.grid.shape[1]
        exit_score = 1.0 - (exit_distance / max_distance)

        # Distance from pursuer to bot
        pursuer_dx = abs(self.pursuer_pos[0] - self.bot_pos[0])
        pursuer_dy = abs(self.pursuer_pos[1] - self.bot_pos[1])
        pursuer_distance = pursuer_dx + pursuer_dy  # Manhattan distance
        
        if fast:
            # Fast mode: just use Manhattan distances (no A*)
            # Pursuer distance score - higher is better
            pursuer_score = min(pursuer_distance / 30.0, 1.0)
            
            # Simple "can we make it" heuristic
            margin = pursuer_distance - exit_distance
            margin_score = (margin + 15) / 30  # Normalize to 0-1ish
            margin_score = max(0.0, min(1.0, margin_score))
            
            score = (
                0.50 * exit_score +    # Get to the exit!
                0.35 * margin_score +  # Can we make it?
                0.15 * pursuer_score   # Stay away from pursuer
            )
        else:
            # Accurate mode: use A* for path cost
            from pathfinding import get_path_cost
            
            path_cost = get_path_cost(self)
            if path_cost is None:
                path_score = 1.0  # Pursuer blocked!
                margin_score = 1.0
            else:
                path_score = min(path_cost / 50.0, 1.0)
                margin = path_cost - exit_distance
                margin_score = (margin + 15) / 30
                margin_score = max(0.0, min(1.0, margin_score))
            
            score = (
                0.45 * exit_score +    # Get to the exit!
                0.35 * margin_score +  # Can we make it?
                0.20 * path_score      # Pursuer path cost (accounts for blocks)
            )

        # Keep in range [0.1, 0.9] to distinguish from win/loss
        return 0.1 + 0.8 * score


def parse_map(map_lines: list[str], config: Config) -> WorldState:
    """
    Parse a map from string representation into a WorldState.
    """
    height = len(map_lines)
    width = len(map_lines[0]) if map_lines else 0

    grid = np.zeros((height, width), dtype=np.int8)
    bot_pos = config.positions.bot_start
    pursuer_pos = config.positions.pursuer_start
    exit_pos = config.positions.exit_pos

    for y, row in enumerate(map_lines):
        for x, char in enumerate(row):
            if char == "#":
                grid[y, x] = CellType.SOLID
            elif char == "E":
                grid[y, x] = CellType.EXIT
                exit_pos = (x, y)
            elif char == "B":
                grid[y, x] = CellType.AIR
                bot_pos = (x, y)
            elif char == "P":
                grid[y, x] = CellType.AIR
                pursuer_pos = (x, y)
            else:
                grid[y, x] = CellType.AIR

    return WorldState(
        grid=grid,
        bot_pos=bot_pos,
        pursuer_pos=pursuer_pos,
        bot_inventory=config.bot.starting_inventory,
        tick=0,
        exit_pos=exit_pos,
        max_ticks=config.timing.max_ticks,
    )


def create_initial_state(config: Config) -> WorldState:
    """Create the initial world state from the default map."""
    return parse_map(default_map(), config)
