"""Main entry point for the MCTS escape demo."""

from __future__ import annotations

import curses
import sys

from config import Config
from display import Display, simple_display
from mcts import mcts_search, MCTSResult
from simulation import step
from world import create_initial_state, WorldState


def run_interactive(stdscr: curses.window) -> None:
    """Run the interactive demo with curses."""
    config = Config.default()
    state = create_initial_state(config)
    mcts_iterations = config.mcts.iterations

    display = Display(stdscr)
    mcts_result: MCTSResult | None = None
    message = "Press SPACE to compute and execute first move"

    while True:
        display.draw(state, mcts_result, mcts_iterations, message)

        key = display.get_key()

        if key.lower() == "q":
            break

        elif key == " ":
            # Single step: run MCTS and execute best action
            if state.is_terminal():
                message = "Game over! Press Q to quit or R to restart"
                continue

            message = "Computing..."
            display.draw(state, mcts_result, mcts_iterations, message)

            mcts_result = mcts_search(state, config, iterations=mcts_iterations)
            state = step(state, mcts_result.best_action, config)

            if state.is_terminal():
                if state.bot_won():
                    message = "Bot escaped! Press R to restart, Q to quit"
                elif state.bot_lost():
                    message = "Bot was caught! Press R to restart, Q to quit"
                else:
                    message = "Bot survived! Press R to restart, Q to quit"
            else:
                message = f"Executed: {mcts_result.best_action}"

        elif key.lower() == "r":
            # Run to end / Restart
            if state.is_terminal():
                # Restart
                state = create_initial_state(config)
                mcts_result = None
                message = "Restarted! Press SPACE to step"
            else:
                # Run to end
                message = "Running to completion..."
                display.draw(state, mcts_result, mcts_iterations, message)

                while not state.is_terminal():
                    mcts_result = mcts_search(state, config, iterations=mcts_iterations)
                    state = step(state, mcts_result.best_action, config)

                if state.bot_won():
                    message = "Bot escaped! Press R to restart, Q to quit"
                elif state.bot_lost():
                    message = "Bot was caught! Press R to restart, Q to quit"
                else:
                    message = "Bot survived! Press R to restart, Q to quit"

        elif key == "+":
            # Increase MCTS iterations
            mcts_iterations = min(mcts_iterations + 500, 10000)
            message = f"MCTS iterations: {mcts_iterations}"

        elif key == "-":
            # Decrease MCTS iterations
            mcts_iterations = max(mcts_iterations - 500, 100)
            message = f"MCTS iterations: {mcts_iterations}"


def run_simple() -> None:
    """Run a simple non-interactive demo (for testing/debugging)."""
    config = Config.default()
    state = create_initial_state(config)

    print("MCTS Escape Demo - Simple Mode")
    print("=" * 60)
    print()

    step_count = 0
    max_steps = 50

    while not state.is_terminal() and step_count < max_steps:
        print(f"\n--- Step {step_count + 1} ---")

        mcts_result = mcts_search(state, config, iterations=config.mcts.iterations)
        print(simple_display(state, mcts_result))

        state = step(state, mcts_result.best_action, config)
        step_count += 1

        if state.is_terminal():
            break

    print("\n" + "=" * 60)
    print("FINAL STATE:")
    print(simple_display(state, None))

    if state.bot_won():
        print("Result: BOT ESCAPED!")
    elif state.bot_lost():
        print("Result: BOT WAS CAUGHT!")
    elif state.bot_survived():
        print("Result: BOT SURVIVED!")
    else:
        print(f"Result: Stopped after {step_count} steps")


def main() -> None:
    """Main entry point."""
    if "--simple" in sys.argv:
        run_simple()
    else:
        try:
            curses.wrapper(run_interactive)
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
