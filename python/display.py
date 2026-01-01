"""Terminal display using curses."""

from __future__ import annotations

import curses
from typing import TYPE_CHECKING

from config import CellType
from pathfinding import get_path_cost

if TYPE_CHECKING:
    from mcts import MCTSResult
    from world import WorldState


# Display characters
CHAR_AIR = "."
CHAR_SOLID = "#"
CHAR_EXIT = "E"
CHAR_BOT = "B"
CHAR_PURSUER = "P"
CHAR_BOTH = "X"  # If bot and pursuer overlap (game over)


def render_grid(state: WorldState) -> list[str]:
    """Render the grid as a list of strings."""
    lines = []
    for y in range(state.grid.shape[0]):
        row = ""
        for x in range(state.grid.shape[1]):
            pos = (x, y)

            # Check for entities first
            if pos == state.bot_pos and pos == state.pursuer_pos:
                row += CHAR_BOTH
            elif pos == state.bot_pos:
                row += CHAR_BOT
            elif pos == state.pursuer_pos:
                row += CHAR_PURSUER
            else:
                # Render cell type
                cell = state.get_cell(x, y)
                if cell == CellType.SOLID:
                    row += CHAR_SOLID
                elif cell == CellType.EXIT:
                    row += CHAR_EXIT
                else:
                    row += CHAR_AIR

            row += " "  # Spacing between cells
        lines.append(row.rstrip())
    return lines


def render_stats(state: WorldState, mcts_result: MCTSResult | None = None) -> list[str]:
    """Render game stats as a list of strings."""
    lines = []

    # Basic stats
    lines.append(f"Tick: {state.tick}/{state.max_ticks}")
    lines.append(f"Bot inventory: {state.bot_inventory} blocks")
    lines.append(f"Bot position: {state.bot_pos}")
    lines.append(f"Pursuer position: {state.pursuer_pos}")

    # Path cost for pursuer
    path_cost = get_path_cost(state)
    if path_cost is not None:
        lines.append(f"Pursuer path cost: {path_cost:.0f} ticks")
    else:
        lines.append("Pursuer path cost: No path!")

    # Game status
    if state.bot_won():
        lines.append("STATUS: BOT ESCAPED!")
    elif state.bot_lost():
        lines.append("STATUS: BOT CAUGHT!")
    elif state.bot_survived():
        lines.append("STATUS: BOT SURVIVED!")
    else:
        lines.append("STATUS: In progress")

    # MCTS stats if available
    if mcts_result is not None:
        lines.append("")
        lines.append(f"MCTS: {mcts_result.iterations} iterations, {mcts_result.elapsed_ms:.1f}ms")
        lines.append(f"Selected: {mcts_result.best_action}")

    return lines


def render_action_table(mcts_result: MCTSResult | None, max_actions: int = 8) -> list[str]:
    """Render the MCTS action statistics table."""
    lines = []

    if mcts_result is None:
        lines.append("No MCTS data yet")
        return lines

    lines.append("Action          Visits    Win Rate    UCB Score")
    lines.append("-" * 50)

    stats = mcts_result.get_action_stats()
    for i, (action, visits, win_rate, ucb) in enumerate(stats[:max_actions]):
        action_str = str(action).ljust(14)
        visits_str = str(visits).rjust(6)
        win_rate_str = f"{win_rate:.2f}".rjust(8)
        ucb_str = f"{ucb:.2f}".rjust(10)

        marker = " <-" if action == mcts_result.best_action else ""
        lines.append(f"{action_str} {visits_str}    {win_rate_str}    {ucb_str}{marker}")

    return lines


def render_controls() -> list[str]:
    """Render the control help text."""
    return [
        "[SPACE] Step  [R] Run to end  [+/-] MCTS iters  [Q] Quit",
    ]


class Display:
    """Curses-based terminal display."""

    def __init__(self, stdscr: curses.window):
        self.stdscr = stdscr
        curses.curs_set(0)  # Hide cursor
        self.stdscr.nodelay(False)  # Blocking input

        # Initialize colors if available
        if curses.has_colors():
            curses.start_color()
            curses.use_default_colors()
            curses.init_pair(1, curses.COLOR_GREEN, -1)  # Bot
            curses.init_pair(2, curses.COLOR_RED, -1)  # Pursuer
            curses.init_pair(3, curses.COLOR_YELLOW, -1)  # Exit
            curses.init_pair(4, curses.COLOR_CYAN, -1)  # Blocks
            curses.init_pair(5, curses.COLOR_MAGENTA, -1)  # Both (game over)

    def draw(
        self,
        state: WorldState,
        mcts_result: MCTSResult | None = None,
        mcts_iterations: int = 1000,
        message: str = "",
    ) -> None:
        """Draw the full display."""
        self.stdscr.clear()

        row = 0
        col = 0

        # Title
        title = f"MCTS Escape Demo (iterations: {mcts_iterations})"
        self.stdscr.addstr(row, col, title, curses.A_BOLD)
        row += 2

        # Grid
        grid_lines = render_grid(state)
        grid_start_row = row

        for i, line in enumerate(grid_lines):
            self._draw_grid_line(grid_start_row + i, col, line, state, i)
        row += len(grid_lines) + 1

        # Stats (to the right of grid)
        stats_col = len(grid_lines[0]) + 4 if grid_lines else 45
        stats_lines = render_stats(state, mcts_result)
        for i, line in enumerate(stats_lines):
            try:
                self.stdscr.addstr(grid_start_row + i, stats_col, line)
            except curses.error:
                pass  # Ignore if window too small

        # Action table
        self.stdscr.addstr(row, col, "MCTS Action Analysis:", curses.A_BOLD)
        row += 1

        table_lines = render_action_table(mcts_result)
        for line in table_lines:
            try:
                self.stdscr.addstr(row, col, line)
            except curses.error:
                pass
            row += 1

        row += 1

        # Message
        if message:
            try:
                self.stdscr.addstr(row, col, message, curses.A_BOLD)
            except curses.error:
                pass
            row += 1

        row += 1

        # Controls
        control_lines = render_controls()
        for line in control_lines:
            try:
                self.stdscr.addstr(row, col, line, curses.A_DIM)
            except curses.error:
                pass
            row += 1

        self.stdscr.refresh()

    def _draw_grid_line(
        self,
        row: int,
        col: int,
        line: str,
        state: WorldState,
        grid_y: int,
    ) -> None:
        """Draw a single grid line with colors."""
        x = col
        grid_x = 0

        for char in line:
            if char == " ":
                try:
                    self.stdscr.addch(row, x, " ")
                except curses.error:
                    pass
                x += 1
                continue

            pos = (grid_x, grid_y)
            color = 0

            if curses.has_colors():
                if char == CHAR_BOT:
                    color = curses.color_pair(1) | curses.A_BOLD
                elif char == CHAR_PURSUER:
                    color = curses.color_pair(2) | curses.A_BOLD
                elif char == CHAR_EXIT:
                    color = curses.color_pair(3) | curses.A_BOLD
                elif char == CHAR_SOLID:
                    color = curses.color_pair(4)
                elif char == CHAR_BOTH:
                    color = curses.color_pair(5) | curses.A_BOLD

            try:
                self.stdscr.addch(row, x, char, color)
            except curses.error:
                pass

            x += 1
            grid_x += 1

    def get_key(self) -> str:
        """Wait for and return a keypress."""
        try:
            return self.stdscr.getkey()
        except curses.error:
            return ""


def simple_display(
    state: WorldState,
    mcts_result: MCTSResult | None = None,
) -> str:
    """
    Non-curses display for debugging or simpler output.
    Returns a string representation.
    """
    lines = []

    lines.append("=" * 60)
    lines.append("")

    # Grid
    for line in render_grid(state):
        lines.append("  " + line)

    lines.append("")

    # Stats
    for line in render_stats(state, mcts_result):
        lines.append(line)

    lines.append("")

    # Action table
    for line in render_action_table(mcts_result):
        lines.append(line)

    lines.append("")
    lines.append("=" * 60)

    return "\n".join(lines)
