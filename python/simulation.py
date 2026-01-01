"""Game tick execution and simulation logic."""

from __future__ import annotations

from typing import TYPE_CHECKING

from actions import Action, ActionType, get_legal_actions
from config import CellType, Config
from pathfinding import astar

if TYPE_CHECKING:
    from world import WorldState


def execute_bot_action(state: WorldState, action: Action) -> None:
    """
    Execute a bot action, mutating the state in place.
    """
    bx, by = state.bot_pos

    if action.type == ActionType.MOVE:
        if action.direction is None:
            return
        dx, dy = action.direction
        nx, ny = bx + dx, by + dy
        if state.is_walkable(nx, ny):
            state.bot_pos = (nx, ny)

    elif action.type == ActionType.PLACE_BLOCK:
        if action.direction is None:
            return
        if state.bot_inventory <= 0:
            return
        dx, dy = action.direction
        nx, ny = bx + dx, by + dy
        if state.in_bounds(nx, ny) and state.get_cell(nx, ny) == CellType.AIR:
            if (nx, ny) != state.exit_pos and (nx, ny) != state.pursuer_pos:
                state.set_cell(nx, ny, CellType.SOLID)
                state.bot_inventory -= 1

    elif action.type == ActionType.WAIT:
        pass  # Do nothing


def execute_pursuer_tick(state: WorldState, config: Config, fast: bool = False) -> None:
    """
    Execute one tick of pursuer movement.
    
    Args:
        fast: If True, use simple greedy movement toward bot (no A*).
              Much faster for MCTS rollouts.
    """
    # If currently mining, continue
    if state.pursuer_mining is not None:
        target_pos, ticks_spent = state.pursuer_mining
        ticks_spent += 1

        if ticks_spent >= config.timing.break_block_cost:
            # Mining complete - break the block and move there
            tx, ty = target_pos
            state.set_cell(tx, ty, CellType.AIR)
            state.pursuer_pos = target_pos
            state.pursuer_mining = None
        else:
            # Still mining
            state.pursuer_mining = (target_pos, ticks_spent)
        return

    if fast:
        # Fast mode: greedy movement toward bot (no pathfinding)
        px, py = state.pursuer_pos
        bx, by = state.bot_pos
        
        # Try to move in the direction that reduces distance most
        best_move = None
        best_dist = abs(px - bx) + abs(py - by)
        
        for dx, dy in [(0, -1), (0, 1), (-1, 0), (1, 0)]:
            nx, ny = px + dx, py + dy
            if not state.in_bounds(nx, ny):
                continue
            
            cell = state.get_cell(nx, ny)
            new_dist = abs(nx - bx) + abs(ny - by)
            
            # Prefer walkable cells, but will mine if needed
            if cell == CellType.SOLID:
                # Would need to mine - less preferred
                if best_move is None or new_dist < best_dist - 2:
                    best_move = (nx, ny, True)  # True = needs mining
                    best_dist = new_dist
            elif new_dist < best_dist:
                best_move = (nx, ny, False)
                best_dist = new_dist
        
        if best_move:
            nx, ny, needs_mining = best_move
            if needs_mining:
                state.pursuer_mining = ((nx, ny), 1)
            else:
                state.pursuer_pos = (nx, ny)
        return

    # Full A* pathfinding mode
    path = astar(
        state,
        state.pursuer_pos,
        state.bot_pos,
        break_cost=config.timing.break_block_cost,
    )

    if path is None or len(path) == 0:
        # No path or already at target
        return

    next_pos = path[0]
    nx, ny = next_pos
    cell = state.get_cell(nx, ny)

    if cell == CellType.SOLID:
        # Start mining
        state.pursuer_mining = (next_pos, 1)
    else:
        # Move normally
        state.pursuer_pos = next_pos


def step(state: WorldState, bot_action: Action, config: Config, fast: bool = False) -> WorldState:
    """
    Advance the game by one bot action (Option A: batch resolution).

    The bot executes its action (which may take multiple ticks),
    and the pursuer gets that many ticks of movement.

    Args:
        fast: If True, use fast pursuer movement (no A*). Use for MCTS rollouts.

    Returns a new WorldState (the input state is not modified).
    """
    new_state = state.copy()

    # Execute bot action
    execute_bot_action(new_state, bot_action)
    ticks_elapsed = bot_action.cost

    # Pursuer gets that many ticks
    for _ in range(ticks_elapsed):
        if new_state.is_terminal():
            break
        execute_pursuer_tick(new_state, config, fast=fast)

    new_state.tick += ticks_elapsed

    return new_state


def _distance_squared(a: tuple[int, int], b: tuple[int, int]) -> int:
    """Calculate squared distance between two points."""
    return (a[0] - b[0]) ** 2 + (a[1] - b[1]) ** 2


def _get_position_after_move(
    state: WorldState, action: Action
) -> tuple[int, int]:
    """Get the bot's position after taking an action (without executing it)."""
    if action.type == ActionType.MOVE and action.direction:
        dx, dy = action.direction
        return (state.bot_pos[0] + dx, state.bot_pos[1] + dy)
    return state.bot_pos


def simulate_to_terminal(
    state: WorldState,
    config: Config,
    max_depth: int | None = None,
) -> WorldState:
    """
    Simulate the game forward using a heuristic-guided rollout policy.
    Used for MCTS rollouts.
    
    The rollout policy biases toward:
    - Moving away from the pursuer
    - Moving toward the exit
    - Placing blocks when pursuer is close
    
    max_depth limits the number of bot actions (not ticks) to simulate.
    """
    import random

    current = state.copy()
    depth = 0

    while not current.is_terminal():
        if max_depth is not None and depth >= max_depth:
            break

        actions = get_legal_actions(current)
        if not actions:
            break

        # Score each action with a heuristic
        scored_actions: list[tuple[float, Action]] = []
        
        pursuer_dist_sq = _distance_squared(current.bot_pos, current.pursuer_pos)
        exit_dist_sq = _distance_squared(current.bot_pos, current.exit_pos)
        
        for action in actions:
            score = 0.0
            
            if action.type == ActionType.MOVE and action.direction:
                new_pos = _get_position_after_move(current, action)
                
                # Prefer moving away from pursuer
                new_pursuer_dist = _distance_squared(new_pos, current.pursuer_pos)
                if new_pursuer_dist > pursuer_dist_sq:
                    score += 2.0
                elif new_pursuer_dist < pursuer_dist_sq:
                    score -= 1.0
                
                # Prefer moving toward exit
                new_exit_dist = _distance_squared(new_pos, current.exit_pos)
                if new_exit_dist < exit_dist_sq:
                    score += 1.5
            
            elif action.type == ActionType.PLACE_BLOCK:
                # Placing blocks is good when pursuer is close
                if pursuer_dist_sq < 36:  # Within 6 tiles
                    score += 1.0
                    # Extra good if placing between us and pursuer
                    if action.direction:
                        dx, dy = action.direction
                        block_pos = (current.bot_pos[0] + dx, current.bot_pos[1] + dy)
                        # Check if block is roughly toward the pursuer
                        to_pursuer = (
                            current.pursuer_pos[0] - current.bot_pos[0],
                            current.pursuer_pos[1] - current.bot_pos[1],
                        )
                        if (dx * to_pursuer[0] > 0 or dy * to_pursuer[1] > 0):
                            score += 1.5
            
            elif action.type == ActionType.WAIT:
                score -= 0.5  # Slightly discourage waiting
            
            scored_actions.append((score, action))
        
        # Weighted random selection based on scores
        # Convert scores to weights (softmax-ish)
        min_score = min(s for s, _ in scored_actions)
        weights = [s - min_score + 0.1 for s, _ in scored_actions]  # Shift to positive
        total = sum(weights)
        weights = [w / total for w in weights]
        
        action = random.choices(
            [a for _, a in scored_actions],
            weights=weights,
            k=1
        )[0]
        
        current = step(current, action, config, fast=True)  # Use fast mode for rollouts
        depth += 1

    return current
