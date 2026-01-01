"""Action types and legal action generation for the bot."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum, auto
from typing import TYPE_CHECKING

from config import CellType, DIRECTIONS, DIRECTION_NAMES

if TYPE_CHECKING:
    from world import WorldState


class ActionType(Enum):
    MOVE = auto()
    PLACE_BLOCK = auto()
    WAIT = auto()


@dataclass(frozen=True)
class Action:
    """
    Represents an action the bot can take.
    Frozen for hashability (needed for MCTS node children dict).
    """

    type: ActionType
    direction: tuple[int, int] | None = None  # (dx, dy) for directional actions

    @property
    def cost(self) -> int:
        """Returns the tick cost of this action."""
        if self.type == ActionType.MOVE:
            return 1
        elif self.type == ActionType.PLACE_BLOCK:
            return 2
        elif self.type == ActionType.WAIT:
            return 1
        return 1

    def __str__(self) -> str:
        if self.type == ActionType.WAIT:
            return "WAIT"
        direction_name = DIRECTION_NAMES.get(self.direction, "?")
        if self.type == ActionType.MOVE:
            return f"MOVE_{direction_name}"
        elif self.type == ActionType.PLACE_BLOCK:
            return f"PLACE_{direction_name}"
        return f"{self.type.name}_{direction_name}"

    def __repr__(self) -> str:
        return str(self)


def get_legal_actions(state: WorldState) -> list[Action]:
    """
    Generate all legal actions for the bot in the current state.
    """
    actions: list[Action] = []
    bx, by = state.bot_pos

    # Movement actions
    for direction, (dx, dy) in DIRECTIONS.items():
        nx, ny = bx + dx, by + dy
        if state.is_walkable(nx, ny):
            actions.append(Action(ActionType.MOVE, (dx, dy)))

    # Place block actions (requires inventory and adjacent air cell)
    if state.bot_inventory > 0:
        for direction, (dx, dy) in DIRECTIONS.items():
            nx, ny = bx + dx, by + dy
            # Can only place in air cells that are in bounds
            if state.in_bounds(nx, ny) and state.get_cell(nx, ny) == CellType.AIR:
                # Don't place on the exit
                if (nx, ny) != state.exit_pos:
                    # Don't place on the pursuer (they'd be stuck but it's weird)
                    if (nx, ny) != state.pursuer_pos:
                        actions.append(Action(ActionType.PLACE_BLOCK, (dx, dy)))

    # Wait is always legal (useful when blocking a chokepoint)
    actions.append(Action(ActionType.WAIT, None))

    return actions


def action_from_string(s: str) -> Action | None:
    """Parse an action from its string representation."""
    s = s.upper().strip()

    if s == "WAIT":
        return Action(ActionType.WAIT, None)

    parts = s.split("_")
    if len(parts) != 2:
        return None

    action_str, direction_str = parts

    if direction_str not in DIRECTIONS:
        return None

    direction = DIRECTIONS[direction_str]

    if action_str == "MOVE":
        return Action(ActionType.MOVE, direction)
    elif action_str == "PLACE":
        return Action(ActionType.PLACE_BLOCK, direction)

    return None
