"""A* pathfinding for the pursuer."""

from __future__ import annotations

import heapq
from typing import TYPE_CHECKING

from config import CellType, DIRECTIONS

if TYPE_CHECKING:
    from world import WorldState


def heuristic(a: tuple[int, int], b: tuple[int, int]) -> float:
    """Manhattan distance heuristic."""
    return abs(a[0] - b[0]) + abs(a[1] - b[1])


def astar(
    state: WorldState,
    start: tuple[int, int],
    goal: tuple[int, int],
    break_cost: int = 3,
) -> list[tuple[int, int]] | None:
    """
    A* pathfinding from start to goal.
    
    Movement costs:
    - Moving into air/exit: 1
    - Mining through solid block: break_cost (default 3)
    
    Returns the path as a list of positions (excluding start, including goal),
    or None if no path exists.
    """
    # Priority queue: (f_score, counter, position)
    # Counter breaks ties to ensure consistent ordering
    counter = 0
    open_set: list[tuple[float, int, tuple[int, int]]] = [(0, counter, start)]
    
    came_from: dict[tuple[int, int], tuple[int, int]] = {}
    g_score: dict[tuple[int, int], float] = {start: 0}
    
    while open_set:
        _, _, current = heapq.heappop(open_set)
        
        if current == goal:
            # Reconstruct path
            path = []
            while current in came_from:
                path.append(current)
                current = came_from[current]
            path.reverse()
            return path
        
        cx, cy = current
        
        for _, (dx, dy) in DIRECTIONS.items():
            neighbor = (cx + dx, cy + dy)
            nx, ny = neighbor
            
            # Check bounds
            if not state.in_bounds(nx, ny):
                continue
            
            # Determine movement cost
            cell = state.get_cell(nx, ny)
            if cell == CellType.SOLID:
                move_cost = break_cost
            else:
                move_cost = 1
            
            tentative_g = g_score[current] + move_cost
            
            if neighbor not in g_score or tentative_g < g_score[neighbor]:
                came_from[neighbor] = current
                g_score[neighbor] = tentative_g
                f = tentative_g + heuristic(neighbor, goal)
                counter += 1
                heapq.heappush(open_set, (f, counter, neighbor))
    
    return None  # No path found


def get_path_to_target(
    state: WorldState,
    break_cost: int = 3,
) -> list[tuple[int, int]] | None:
    """
    Get the optimal path from pursuer to bot.
    Returns None if no path exists (shouldn't happen in normal gameplay).
    """
    return astar(state, state.pursuer_pos, state.bot_pos, break_cost)


def get_path_cost(
    state: WorldState,
    break_cost: int = 3,
) -> float | None:
    """
    Calculate the total cost for pursuer to reach the bot.
    Returns None if no path exists.
    """
    path = get_path_to_target(state, break_cost)
    if path is None:
        return None
    
    cost = 0.0
    current = state.pursuer_pos
    
    for next_pos in path:
        nx, ny = next_pos
        cell = state.get_cell(nx, ny)
        if cell == CellType.SOLID:
            cost += break_cost
        else:
            cost += 1
        current = next_pos
    
    return cost
