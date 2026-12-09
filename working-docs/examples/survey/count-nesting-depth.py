#!/usr/bin/env python3
"""
OQ328: how deep `count`, `exists`, and `sum` nest in the specs given on the command line.

For each file the script reports the deepest call to one of the three that sits inside the parentheses of another,
when that depth is 2 or more, with the line where the deepest call starts. Comments are ignored. The script reads
the text only: a call that names a shape whose own condition counts, such as `exists OpenFlag for this`, adds no
depth here, although the solver sees the shape's condition as nested.

Run from the root of the repository:
  python3 working-docs/examples/survey/count-nesting-depth.py examples/*/*.velle working-docs/examples/survey/*.velle
"""
import re, sys, glob
# Depth of nested count/exists/sum calls, by parentheses, ignoring comments.
AGG = re.compile(r'\b(count|exists|sum)\s*\(')
results = []
for path in sys.argv[1:]:
    text = "\n".join(line.split("--")[0] for line in open(path).read().splitlines())
    stack = []  # for each open paren: True if it opens an aggregate call
    depth_max, where = 0, None
    i = 0
    while i < len(text):
        m = AGG.match(text, i)
        if m and (i == 0 or not (text[i-1].isalnum() or text[i-1] == '_')):
            stack.append(True); i = m.end()
            d = sum(stack)
            if d > depth_max:
                depth_max, where = d, text.count("\n", 0, i) + 1
            continue
        c = text[i]
        if c == '(':
            stack.append(False)
        elif c == ')' and stack:
            stack.pop()
        elif c == '\n' and not stack:
            pass
        i += 1
    if depth_max >= 2:
        results.append((depth_max, path, where))
for depth, path, line in sorted(results, reverse=True):
    print(depth, f"{path}:{line}")
