#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""A mutation pass over the rule: changes one thing at a time in a copy, and asks whether the tests notice.

    python3 -I mutate.py [rule.py exact.py lines.py score.py plan.py] [--at-once N] [--every N]

A change is one comparison turned to its neighbour, one number moved by one, one "and" made "or" (or back), one "not" taken
away, one sum made a difference. What survives is printed with its line: a test that is missing, or a change that changes
nothing. The files themselves are never touched. --every N takes each N-th change alone."""

import ast
import concurrent.futures
import copy
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
LAB = os.path.dirname(HERE)
OTHER = {ast.Lt: ast.LtE, ast.LtE: ast.Lt, ast.Gt: ast.GtE, ast.GtE: ast.Gt, ast.Eq: ast.NotEq, ast.NotEq: ast.Eq,
         ast.In: ast.NotIn, ast.NotIn: ast.In, ast.Add: ast.Sub, ast.Sub: ast.Add, ast.Mult: ast.Add, ast.And: ast.Or,
         ast.Or: ast.And, ast.Is: ast.IsNot, ast.IsNot: ast.Is}


def changes(tree):
    """(line, what, a tree with that one change)"""
    for place, node in enumerate(ast.walk(tree)):
        def changed(act, place=place):
            new = copy.deepcopy(tree)
            act(next(other for at, other in enumerate(ast.walk(new)) if at == place))
            return new
        if isinstance(node, ast.Compare) and type(node.ops[0]) in OTHER:
            new = OTHER[type(node.ops[0])]
            yield node.lineno, f"{type(node.ops[0]).__name__} made {new.__name__}", \
                changed(lambda other, new=new: other.ops.__setitem__(0, new()))
        elif isinstance(node, (ast.BoolOp, ast.BinOp)) and type(node.op) in OTHER:
            new = OTHER[type(node.op)]
            yield node.lineno, f"{type(node.op).__name__} made {new.__name__}", \
                changed(lambda other, new=new: setattr(other, "op", new()))
        elif isinstance(node, ast.Constant) and type(node.value) in (int, float):
            yield node.lineno, f"{node.value} made {node.value + 1}", \
                changed(lambda other: setattr(other, "value", other.value + 1))
        elif isinstance(node, ast.UnaryOp) and isinstance(node.op, ast.Not):
            yield node.lineno, "not taken away", changed(lambda other: (setattr(other, "op", ast.UAdd()), setattr(
                other, "operand", ast.Call(ast.Name("bool", ast.Load()), [other.operand], []))))


def survives(name, tree):
    with tempfile.TemporaryDirectory(prefix="network-check-mutant-") as folder:
        for part in ("classifier", "modes"):
            shutil.copytree(os.path.join(LAB, part), os.path.join(folder, part), ignore=shutil.ignore_patterns("__pycache__"))
        for part in os.listdir(LAB):
            if part.endswith(".py"):
                shutil.copy(os.path.join(LAB, part), folder)
        with open(os.path.join(folder, "classifier", name), "w", encoding="utf-8") as file:
            file.write(ast.unparse(ast.fix_missing_locations(tree)))
        try:
            return subprocess.run([sys.executable, "-I", os.path.join(folder, "classifier", "test_classifier.py"), "-f"],
                                  capture_output=True, timeout=120).returncode == 0
        except subprocess.TimeoutExpired:
            return False


def main():
    words, options = sys.argv[1:], {"--at-once": 4, "--every": 1}
    for option in options:
        if option in words:
            place = words.index(option)
            options[option] = int(words[place + 1])
            del words[place:place + 2]
    for name in words or ["rule.py", "exact.py"]:
        with open(os.path.join(HERE, name), encoding="utf-8") as file:
            source = file.read()
        found = list(changes(ast.parse(source)))[::options["--every"]]
        with concurrent.futures.ThreadPoolExecutor(options["--at-once"]) as pool:
            alive = list(pool.map(lambda change, name=name: survives(name, change[2]), found))
        print(f"{name}: {len(found)} changes, {alive.count(False)} noticed")
        text = source.splitlines()
        for (line, what, _), stands in zip(found, alive):
            if stands:
                print(f"  line {line}: {what}: {text[line - 1].strip()}")


if __name__ == "__main__":
    main()
