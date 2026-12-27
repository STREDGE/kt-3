"""Index the literal maps in Levels.kt without starting Gradle or modifying the project."""
import argparse
from pathlib import Path
import re
from textwrap import dedent


SOURCE = Path(__file__).resolve().parents[1] / "core/src/main/kotlin/kt3/Levels.kt"


def levels():
    source = SOURCE.read_text(encoding="utf-8")
    blocks = list(re.finditer(r"(?m)^[ \t]*add\s*\{", source))
    if not blocks:
        raise SystemExit("В Levels.kt не найдены блоки add.")
    for i, block in enumerate(blocks):
        end = blocks[i + 1].start() if i + 1 < len(blocks) else len(source)
        text = source[block.end():end]
        line = source.count("\n", 0, block.start()) + 1
        name = re.search(r'(?m)^\s*name\s*=\s*"([^"]+)"', text)
        grid = re.search(r'(?s)\bmap\s*=\s*"""(.*?)"""', text)
        if not name or not grid:
            raise SystemExit(f"Проверь формат разметки в Levels.kt:{line}")
        rows = [r for r in dedent(grid[1]).splitlines() if r.strip()]
        if len(rows) < 18 or len(rows[0]) < 32 or any(len(r) != len(rows[0]) for r in rows):
            raise SystemExit(f"Проверь размеры карты в Levels.kt:{line}")
        legend = re.findall(r"(?m)^[ \t]*('[^']' to .+)$", text[grid.end():])
        yield i, line, name[1], rows, legend


def main():
    parser = argparse.ArgumentParser(description="Список карт или схема выбранного уровня с координатами.")
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--index", type=int, help="Индекс в Levels.all с нуля")
    group.add_argument("--map", type=int, nargs=2, metavar=("CHAPTER", "NUMBER"), help="Глава и номер с единицы")
    group.add_argument("--name", help="Фрагмент русского названия")
    args = parser.parse_args()
    matches = 0
    for i, line, name, rows, legend in levels():
        number = [i // 30 + 1, i % 30 + 1]
        if args.index is not None and i != args.index:
            continue
        if args.map and args.map != number:
            continue
        if args.name and args.name.casefold() not in name.casefold():
            continue
        matches += 1
        width = len(rows[0])
        print(f"{number[0]}.{number[1]:02}  {name}  {width}×{len(rows)}  Levels.kt:{line}  "
              f"index={i}  level_{i+1:02}.png  L{i:02}.lay")
        if args.index is None and not args.map and not args.name:
            continue
        for divisor in (10, 1):
            print("    " + "".join(str(x // divisor % 10) for x in range(width)))
        for y, row in enumerate(rows):
            print(f"{y:3} {row}")
        for item in legend:
            print(item)
    if not matches:
        parser.error("Карта не найдена. Запусти без параметров для просмотра списка.")


if __name__ == "__main__":
    main()
