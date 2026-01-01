"""Configuration constants for the MCTS escape simulation."""

from dataclasses import dataclass
from typing import Optional


@dataclass
class GridConfig:
    """Grid dimensions and layout."""

    width: int = 20
    height: int = 15


@dataclass
class TimingConfig:
    """Tick costs for various actions."""

    max_ticks: int = 100
    move_cost: int = 1
    place_block_cost: int = 2
    break_block_cost: int = 3  # For pursuer mining through blocks


@dataclass
class PositionConfig:
    """Starting positions and exit location."""

    bot_start: tuple[int, int] = (2, 12)
    pursuer_start: tuple[int, int] = (17, 2)
    exit_pos: tuple[int, int] = (18, 14)


@dataclass
class BotConfig:
    """Bot-specific settings."""

    starting_inventory: int = 8


@dataclass
class MCTSConfig:
    """MCTS algorithm parameters."""

    iterations: int = 1000
    exploration_constant: float = 1.41  # UCB1 exploration (sqrt(2))
    rollout_depth: int = 15  # Max actions to simulate in rollout (shorter = faster, uses heuristic eval)


@dataclass
class Config:
    """Master configuration container."""

    grid: GridConfig
    timing: TimingConfig
    positions: PositionConfig
    bot: BotConfig
    mcts: MCTSConfig

    @classmethod
    def default(cls) -> "Config":
        return cls(
            grid=GridConfig(),
            timing=TimingConfig(),
            positions=PositionConfig(),
            bot=BotConfig(),
            mcts=MCTSConfig(),
        )


# Cell types for the grid
class CellType:
    AIR = 0
    SOLID = 1
    EXIT = 2


# Direction vectors (dx, dy) - using screen coordinates (y increases downward)
DIRECTIONS = {
    "N": (0, -1),
    "S": (0, 1),
    "E": (1, 0),
    "W": (-1, 0),
}

DIRECTION_NAMES = {v: k for k, v in DIRECTIONS.items()}


def default_map() -> list[str]:
    """
    Returns the default map layout as a list of strings.
    Legend: '.' = air, '#' = solid, 'E' = exit, 'B' = bot start, 'P' = pursuer start
    Bot and Pursuer positions are stored separately; their cells are treated as air.
    """
    return [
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
        "..................E.",
    ]
